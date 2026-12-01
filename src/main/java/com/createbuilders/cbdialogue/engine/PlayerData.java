package com.createbuilders.cbdialogue.engine;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;

/**
 * What dialogue remembers about a player: flags, known topics, answer cooldowns, visited nodes. Kept in
 * the player's own save (NeoForge persistent data, key "cbdialogue"), so it follows the player's file.
 */
public final class PlayerData {
    private static final String ROOT = "cbdialogue";

    private PlayerData() {}

    /** NeoForge copies only this part of a player's persistent data to the new player after death (or the End exit). */
    private static final String PERSISTED = "PlayerPersisted";

    private static CompoundTag root(ServerPlayer p) {
        CompoundTag data = p.getPersistentData();
        if (!data.contains(PERSISTED, Tag.TAG_COMPOUND)) data.put(PERSISTED, new CompoundTag());
        CompoundTag kept = data.getCompound(PERSISTED);
        if (!kept.contains(ROOT, Tag.TAG_COMPOUND)) {
            // Up to 1.0.5 it lived outside PlayerPersisted and was lost on death: move what is left.
            if (data.contains(ROOT, Tag.TAG_COMPOUND)) {
                kept.put(ROOT, data.getCompound(ROOT));
                data.remove(ROOT);
            } else {
                kept.put(ROOT, new CompoundTag());
            }
        }
        return kept.getCompound(ROOT);
    }

    private static CompoundTag sub(ServerPlayer p, String key) {
        CompoundTag r = root(p);
        if (!r.contains(key, Tag.TAG_COMPOUND)) r.put(key, new CompoundTag());
        return r.getCompound(key);
    }

    // flags: string values ("met_gary" -> "yes")
    public static String flag(ServerPlayer p, String key) {
        CompoundTag f = sub(p, "flags");
        return f.contains(key) ? f.getString(key) : null;
    }

    public static void setFlag(ServerPlayer p, String key, String value) {
        if (value == null || value.isEmpty()) sub(p, "flags").remove(key);
        else sub(p, "flags").putString(key, value);
    }

    // topics
    public static boolean knows(ServerPlayer p, String topic) {
        ListTag l = root(p).getList("topics", Tag.TAG_STRING);
        for (int i = 0; i < l.size(); i++) if (l.getString(i).equals(topic)) return true;
        return false;
    }

    public static void learn(ServerPlayer p, String topic) {
        if (knows(p, topic)) return;
        CompoundTag r = root(p);
        ListTag l = r.getList("topics", Tag.TAG_STRING);
        l.add(StringTag.valueOf(topic));
        r.put("topics", l);
    }

    public static void forget(ServerPlayer p, String topic) {
        CompoundTag r = root(p);
        ListTag l = r.getList("topics", Tag.TAG_STRING);
        l.removeIf(t -> t.getAsString().equals(topic));
        r.put("topics", l);
    }

    // cooldowns: epoch millis when the answer is ready again (wall clock: survives restarts and server moves)
    public static long readyAt(ServerPlayer p, String key) {
        return sub(p, "cooldowns").getLong(key);
    }

    public static void setReadyAt(ServerPlayer p, String key, long epochMillis) {
        sub(p, "cooldowns").putLong(key, epochMillis);
    }

    // visited: "ns:tree/node" -> times
    public static int visits(ServerPlayer p, String treeNode) {
        return sub(p, "visited").getInt(treeNode);
    }

    public static void visit(ServerPlayer p, String treeNode) {
        CompoundTag v = sub(p, "visited");
        v.putInt(treeNode, v.getInt(treeNode) + 1);
    }
}
