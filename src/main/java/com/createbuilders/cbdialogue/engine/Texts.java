package com.createbuilders.cbdialogue.engine;

import com.createbuilders.cbdialogue.api.DialogueContext;
import com.google.gson.JsonElement;
import com.mojang.logging.LogUtils;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import org.slf4j.Logger;

/** Text in a tree (a string with § codes and %player%/%npc%, or a JSON text component) -> a component. */
public final class Texts {
    private static final Logger LOG = LogUtils.getLogger();

    private Texts() {}

    public static MutableComponent resolve(JsonElement v, DialogueContext ctx, boolean stripLeadingGrey) {
        if (v == null || v.isJsonNull()) return Component.empty();
        if (v.isJsonPrimitive()) {
            String s = BuiltIns.fill(ctx, v.getAsString());
            if (stripLeadingGrey && LegacyText.startsGrey(s)) s = s.replaceFirst("^(§o)?§7(§o)?", "");
            return LegacyText.parse(s);
        }
        try {
            MutableComponent c = Component.Serializer.fromJson(v, ctx.player().registryAccess());
            return c == null ? Component.empty() : c;
        } catch (RuntimeException e) {
            LOG.warn("[cbdialogue] bad text component in {}: {}", ctx.where(), v);
            return Component.literal(v.toString());
        }
    }

    /** Plain text of a label, for logs and the bot API. */
    public static String plain(JsonElement v) {
        if (v == null || v.isJsonNull()) return "";
        return v.isJsonPrimitive() ? LegacyText.stripCodes(v.getAsString()) : v.toString();
    }
}
