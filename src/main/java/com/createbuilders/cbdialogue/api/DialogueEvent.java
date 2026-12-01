package com.createbuilders.cbdialogue.api;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.ICancellableEvent;
import org.jetbrains.annotations.Nullable;

/** Dialogue tree events, posted on NeoForge.EVENT_BUS (server thread). */
public abstract class DialogueEvent extends Event {
    private final ServerPlayer player;
    private final ResourceLocation tree;

    protected DialogueEvent(ServerPlayer player, ResourceLocation tree) {
        this.player = player;
        this.tree = tree;
    }

    public ServerPlayer getPlayer() {
        return player;
    }

    public ResourceLocation getTree() {
        return tree;
    }

    /** A tree is about to open. Cancel to stop it. */
    public static class Open extends DialogueEvent implements ICancellableEvent {
        @Nullable private final Entity speaker;

        public Open(ServerPlayer player, ResourceLocation tree, @Nullable Entity speaker) {
            super(player, tree);
            this.speaker = speaker;
        }

        @Nullable
        public Entity getSpeaker() {
            return speaker;
        }
    }

    /** The player reached a node: its lines were just built, its answers are built next (so they see what you change here). */
    public static class NodeEnter extends DialogueEvent {
        private final String node;

        public NodeEnter(ServerPlayer player, ResourceLocation tree, String node) {
            super(player, tree);
            this.node = node;
        }

        public String getNode() {
            return node;
        }
    }

    /** The conversation in this tree ended (answer with nowhere to go, Esc, walked away, replaced). */
    public static class End extends DialogueEvent {
        public End(ServerPlayer player, ResourceLocation tree) {
            super(player, tree);
        }
    }
}
