package com.createbuilders.cbdialogue.engine;

import com.createbuilders.cbdialogue.api.DialogueContext;
import com.createbuilders.cbdialogue.api.DialogueExtensions;
import com.createbuilders.cbdialogue.api.DialogueExtensions.Action;
import com.createbuilders.cbdialogue.api.DialogueExtensions.Condition;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.ReadOnlyScoreInfo;
import net.minecraft.world.scores.ScoreAccess;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * The conditions, actions and currencies every server gets. Other mods can replace any of them by
 * registering the same key (see {@link DialogueExtensions}).
 */
public final class BuiltIns {
    private BuiltIns() {}

    private static Condition cond(java.util.function.BiPredicate<DialogueContext, JsonElement> test) {
        return test::test;
    }

    private static Action act(java.util.function.BiConsumer<DialogueContext, JsonElement> run) {
        return run::accept;
    }

    public static void register() {
        // ------------------------------------------------------------ conditions
        DialogueExtensions.condition("tag", cond((c, v) -> Rules.strings(v).stream().allMatch(t -> c.player().getTags().contains(t))));
        DialogueExtensions.condition("advancement", cond((c, v) -> Rules.strings(v).stream().allMatch(a -> hasAdvancement(c.player(), a))));
        DialogueExtensions.condition("flag", new Condition() {
            @Override
            public boolean test(DialogueContext c, JsonElement v) {
                JsonObject o = v.getAsJsonObject();
                for (String k : o.keySet()) if (!o.get(k).getAsString().equals(PlayerData.flag(c.player(), k))) return false;
                return true;
            }

            @Override
            public List<String> validate(JsonElement v, String where) {
                return v.isJsonObject() ? List.of() : List.of(where + ": flag is {\"key\": \"value\"}");
            }
        });
        DialogueExtensions.condition("topic", cond((c, v) -> Rules.strings(v).stream().allMatch(t -> DialogueExtensions.topics().knows(c.player(), t))));
        DialogueExtensions.condition("no_topic", cond((c, v) -> Rules.strings(v).stream().noneMatch(t -> DialogueExtensions.topics().knows(c.player(), t))));
        DialogueExtensions.condition("visited", cond((c, v) -> Rules.strings(v).stream().allMatch(n ->
                PlayerData.visits(c.player(), n.contains("/") ? n : c.tree() + "/" + n) > 0)));
        DialogueExtensions.condition("score", new Condition() {
            @Override
            public boolean test(DialogueContext c, JsonElement v) {
                JsonObject o = v.getAsJsonObject();
                for (String obj : o.keySet()) {
                    int s = score(c.player(), obj);
                    JsonElement want = o.get(obj);
                    if (want.isJsonPrimitive()) {
                        if (s < want.getAsInt()) return false;
                    } else {
                        JsonObject r = want.getAsJsonObject();
                        if (r.has("min") && s < r.get("min").getAsInt()) return false;
                        if (r.has("max") && s > r.get("max").getAsInt()) return false;
                    }
                }
                return true;
            }

            @Override
            public List<String> validate(JsonElement v, String where) {
                return v.isJsonObject() ? List.of() : List.of(where + ": score is {\"objective\": min} or {\"objective\": {\"min\": a, \"max\": b}}");
            }
        });
        DialogueExtensions.condition("has", new Condition() {
            @Override
            public boolean test(DialogueContext c, JsonElement v) {
                ItemSpec s = ItemSpec.of(v);
                return s != null && count(c.player(), s.item()) >= s.count();
            }

            @Override
            public List<String> validate(JsonElement v, String where) {
                return ItemSpec.of(v) == null ? List.of(where + ": has is an item id or {\"item\": id, \"count\": n}") : List.of();
            }
        });
        DialogueExtensions.condition("permission", cond((c, v) -> c.player().hasPermissions(v.getAsInt())));
        DialogueExtensions.condition("xp_levels", cond((c, v) -> c.player().experienceLevel >= v.getAsInt()));
        DialogueExtensions.condition("dimension", cond((c, v) -> Rules.strings(v).contains(c.player().level().dimension().location().toString())));
        DialogueExtensions.condition("free_slots", cond((c, v) -> freeSlots(c.player()) >= v.getAsInt()));

        // ------------------------------------------------------------ actions
        DialogueExtensions.action("command", act((c, v) -> {   // as the server (admin-written trees only)
            var server = c.player().server;
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack()
                    .withEntity(c.player()).withPosition(c.player().position()).withLevel(c.player().serverLevel()).withSuppressedOutput(),
                    fill(c, v.getAsString()));
        }));
        DialogueExtensions.action("player_command", act((c, v) ->
                c.player().server.getCommands().performPrefixedCommand(c.player().createCommandSourceStack(), fill(c, v.getAsString()))));
        DialogueExtensions.action("message", act((c, v) -> c.player().sendSystemMessage(Texts.resolve(v, c, false))));
        DialogueExtensions.action("flag", act((c, v) -> {
            JsonObject o = v.getAsJsonObject();
            for (String k : o.keySet()) PlayerData.setFlag(c.player(), k, o.get(k).isJsonNull() ? null : o.get(k).getAsString());
        }));
        DialogueExtensions.action("topic", act((c, v) -> Rules.strings(v).forEach(t -> DialogueExtensions.topics().learn(c.player(), t))));
        DialogueExtensions.action("forget_topic", act((c, v) -> Rules.strings(v).forEach(t -> PlayerData.forget(c.player(), t))));
        DialogueExtensions.action("tag", act((c, v) -> Rules.strings(v).forEach(t -> c.player().addTag(t))));
        DialogueExtensions.action("untag", act((c, v) -> Rules.strings(v).forEach(t -> c.player().removeTag(t))));
        DialogueExtensions.action("score", act((c, v) -> {
            JsonObject o = v.getAsJsonObject();
            for (String obj : o.keySet()) {
                Objective objective = c.player().getScoreboard().getObjective(obj);
                if (objective == null) continue;
                ScoreAccess a = c.player().getScoreboard().getOrCreatePlayerScore(c.player(), objective);
                JsonElement e = o.get(obj);
                if (e.isJsonPrimitive()) a.add(e.getAsInt());
                else if (e.getAsJsonObject().has("set")) a.set(e.getAsJsonObject().get("set").getAsInt());
            }
        }));
        DialogueExtensions.action("give", new Action() {
            @Override
            public void run(DialogueContext c, JsonElement v) {
                ItemSpec s = ItemSpec.of(v);
                if (s == null) return;
                ItemStack st = new ItemStack(s.item(), s.count());
                if (!c.player().getInventory().add(st) && !st.isEmpty()) c.player().drop(st, false);
            }

            @Override
            public int slotsNeeded(JsonElement v) {
                ItemSpec s = ItemSpec.of(v);
                return s == null ? 0 : (int) Math.ceil(s.count() / (double) s.item().getDefaultMaxStackSize());
            }
        });
        DialogueExtensions.action("take", act((c, v) -> {
            ItemSpec s = ItemSpec.of(v);
            if (s != null) take(c.player(), s.item(), s.count());
        }));
        DialogueExtensions.action("sound", act((c, v) -> {
            ResourceLocation id = ResourceLocation.tryParse(v.getAsString());
            SoundEvent e = id == null ? null : BuiltInRegistries.SOUND_EVENT.get(id);
            if (e != null) c.player().playNotifySound(e, SoundSource.NEUTRAL, 1f, 1f);
        }));
        DialogueExtensions.action("xp_levels", act((c, v) -> c.player().giveExperienceLevels(v.getAsInt())));

        // ------------------------------------------------------------ currencies, topics
        DialogueExtensions.currency("xp_levels", new DialogueExtensions.Currency() {
            @Override
            public boolean take(ServerPlayer p, int amount) {
                if (p.experienceLevel < amount) return false;
                p.giveExperienceLevels(-amount);
                return true;
            }

            @Override
            public long balance(ServerPlayer p) {
                return p.experienceLevel;
            }

            @Override
            public Component format(int amount) {
                return Component.literal(amount + (amount == 1 ? " level" : " levels"));
            }
        });
        DialogueExtensions.topics(new DialogueExtensions.Topics() {
            @Override
            public boolean knows(ServerPlayer p, String topic) {
                return PlayerData.knows(p, topic);
            }

            @Override
            public void learn(ServerPlayer p, String topic) {
                PlayerData.learn(p, topic);
            }
        });
    }

    // ------------------------------------------------------------------ helpers

    private static final java.util.regex.Pattern PLACEHOLDER = java.util.regex.Pattern.compile("%([a-z0-9_]+)(?::([^%\\s]+))?%");

    /** %player%, %npc% and any registered placeholder (%name% or %name:argument%). Unknown ones stay as written. */
    public static String fill(DialogueContext c, String s) {
        if (s.indexOf('%') < 0) return s;
        java.util.regex.Matcher m = PLACEHOLDER.matcher(s);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            String name = m.group(1), arg = m.group(2), rep = null;
            if (arg == null && name.equals("player")) rep = c.player().getGameProfile().getName();
            else if (arg == null && name.equals("npc")) rep = c.speaker() == null ? null : c.speaker().getName().getString();
            else {
                DialogueExtensions.Placeholder p = DialogueExtensions.placeholder(name);
                if (p != null) {
                    try {
                        rep = p.fill(c, arg);
                    } catch (RuntimeException e) {
                        rep = null;
                    }
                }
            }
            m.appendReplacement(out, java.util.regex.Matcher.quoteReplacement(rep == null ? m.group() : rep));
        }
        m.appendTail(out);
        return out.toString();
    }

    public record ItemSpec(Item item, int count) {
        @Nullable
        static ItemSpec of(JsonElement v) {
            String id;
            int n = 1;
            if (v.isJsonPrimitive()) id = v.getAsString();
            else if (v.isJsonObject() && v.getAsJsonObject().has("item")) {
                id = v.getAsJsonObject().get("item").getAsString();
                if (v.getAsJsonObject().has("count")) n = v.getAsJsonObject().get("count").getAsInt();
            } else return null;
            ResourceLocation rl = ResourceLocation.tryParse(id);
            if (rl == null || !BuiltInRegistries.ITEM.containsKey(rl)) return null;
            Item item = BuiltInRegistries.ITEM.get(rl);
            return item == Items.AIR ? null : new ItemSpec(item, Math.max(1, n));
        }
    }

    public static int count(ServerPlayer p, Item item) {
        int n = 0;
        for (ItemStack s : p.getInventory().items) if (s.is(item)) n += s.getCount();
        for (ItemStack s : p.getInventory().offhand) if (s.is(item)) n += s.getCount();
        return n;
    }

    public static void take(ServerPlayer p, Item item, int count) {
        List<ItemStack> all = new ArrayList<>(p.getInventory().items);
        all.addAll(p.getInventory().offhand);
        for (ItemStack s : all) {
            if (count <= 0) break;
            if (!s.is(item)) continue;
            int t = Math.min(count, s.getCount());
            s.shrink(t);
            count -= t;
        }
        p.getInventory().setChanged();
    }

    public static int freeSlots(ServerPlayer p) {
        int free = 0;
        for (ItemStack s : p.getInventory().items) if (s.isEmpty()) free++;
        return free;
    }

    static boolean hasAdvancement(ServerPlayer p, String id) {
        ResourceLocation rl = ResourceLocation.tryParse(id);
        if (rl == null) return false;
        AdvancementHolder h = p.server.getAdvancements().get(rl);
        return h != null && p.getAdvancements().getOrStartProgress(h).isDone();
    }

    static int score(ServerPlayer p, String objective) {
        Objective o = p.getScoreboard().getObjective(objective);
        if (o == null) return 0;
        ReadOnlyScoreInfo i = p.getScoreboard().getPlayerScoreInfo(p, o);
        return i == null ? 0 : i.value();
    }
}
