package com.createbuilders.cbdialogue.engine;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Every loaded tree: from datapacks (data/&lt;namespace&gt;/cbdialogue/&lt;path&gt;.json, reloaded with /reload) and
 * registered by mods in code (kept across reloads). A mod's tree wins over a datapack tree of the same id.
 */
public final class Trees {
    private static final Logger LOG = LogUtils.getLogger();
    private static final Map<ResourceLocation, Tree> CODE = new ConcurrentHashMap<>();
    private static volatile Map<ResourceLocation, Tree> DATA = Map.of();

    private Trees() {}

    @Nullable
    public static Tree get(ResourceLocation id) {
        Tree t = CODE.get(id);
        return t != null ? t : DATA.get(id);
    }

    /** Parses and registers a tree from code. Returns its problems (empty = fine); it is registered either way. */
    public static List<String> register(ResourceLocation id, JsonObject json) {
        Tree t = Tree.parse(id, json);
        CODE.put(id, t);
        t.problems().forEach(p -> LOG.warn("[cbdialogue] {}", p));
        return t.problems();
    }

    public static void unregister(ResourceLocation id) {
        CODE.remove(id);
    }

    /** id -> problems, for every tree that has any. */
    public static Map<ResourceLocation, List<String>> problems() {
        Map<ResourceLocation, List<String>> out = new TreeMap<>();
        all().forEach((id, t) -> {
            if (!t.problems().isEmpty()) out.put(id, t.problems());
        });
        return out;
    }

    public static Map<ResourceLocation, Tree> all() {
        Map<ResourceLocation, Tree> out = new TreeMap<>(DATA);
        out.putAll(CODE);
        return Collections.unmodifiableMap(out);
    }

    /** Re-parses every tree registered from code (after a mod registers new conditions, say). */
    public static void reparseCode() {
        for (var e : Map.copyOf(CODE).entrySet()) CODE.put(e.getKey(), Tree.parse(e.getKey(), e.getValue().raw()));
    }

    /** data/&lt;ns&gt;/cbdialogue/**.json */
    public static final class Loader extends SimpleJsonResourceReloadListener {
        public Loader() {
            super(new com.google.gson.Gson(), "cbdialogue");
        }

        @Override
        protected void apply(Map<ResourceLocation, JsonElement> files, ResourceManager rm, ProfilerFiller profiler) {
            Map<ResourceLocation, Tree> out = new TreeMap<>();
            for (var e : files.entrySet()) {
                if (!e.getValue().isJsonObject()) {
                    LOG.warn("[cbdialogue] {}: a dialogue file must be a JSON object", e.getKey());
                    continue;
                }
                Tree t = Tree.parse(e.getKey(), e.getValue().getAsJsonObject());
                t.problems().forEach(p -> LOG.warn("[cbdialogue] {}", p));
                out.put(e.getKey(), t);
            }
            DATA = Map.copyOf(out);
            if (!out.isEmpty()) LOG.info("[cbdialogue] loaded {} dialogue tree(s) from datapacks", out.size());
        }
    }
}
