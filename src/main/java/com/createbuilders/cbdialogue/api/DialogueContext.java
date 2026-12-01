package com.createbuilders.cbdialogue.api;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * Where a condition or action runs: which player, in which tree and node, talking to which entity
 * (null when the dialogue was opened by a command without a speaker).
 */
public record DialogueContext(ServerPlayer player, ResourceLocation tree, String node, @Nullable Entity speaker) {
    /** For log and problem messages: "ns:tree/node". */
    public String where() {
        return tree + "/" + node;
    }
}
