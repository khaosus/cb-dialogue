package com.createbuilders.cbdialogue.server;

import com.createbuilders.cbdialogue.api.DialogueHandler;
import com.createbuilders.cbdialogue.api.DialogueHandler.CloseReason;
import com.createbuilders.cbdialogue.api.DialogueView;
import com.createbuilders.cbdialogue.net.Payloads;
import com.mojang.logging.LogUtils;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** The conversation each player has open (at most one), on the screen or in chat. Server thread only. */
public final class Sessions {
    private static final Logger LOG = LogUtils.getLogger();

    /** anchor: the server-side entity the walk-away distance is measured from (may differ from the portrait entity). */
    public record Open(int id, DialogueView view, DialogueHandler handler, boolean screen, ResourceKey<Level> dimension,
                       @Nullable Entity anchor, double maxDistance) {}

    private static final Map<UUID, Open> OPEN = new HashMap<>();
    private static int nextId = 1;

    private Sessions() {}

    /** True if this player's client has the dialogue screen (the mod, same protocol version). */
    public static boolean hasScreen(ServerPlayer p) {
        if (p instanceof FakePlayer) return false;
        try {
            return p.connection != null && p.connection.hasChannel(Payloads.Show.TYPE);
        } catch (RuntimeException e) {
            return false;   // simulated players with a stand-in connection
        }
    }

    public static int show(ServerPlayer p, DialogueView view, DialogueHandler handler) {
        int sid = view.speaker().entityId();
        return show(p, view, handler, sid >= 0 ? p.level().getEntity(sid) : null);
    }

    /** @param anchor entity to measure the walk-away distance from (null = the speaker entity, if it is in the world) */
    public static int show(ServerPlayer p, DialogueView view, DialogueHandler handler, @Nullable Entity anchor) {
        Open old = OPEN.remove(p.getUUID());
        if (old != null && old.handler() != handler) safeClose(p, old, CloseReason.REPLACED);
        boolean screen = hasScreen(p);
        int id = nextId++;
        if (nextId == Integer.MAX_VALUE) nextId = 1;
        // Opened from further away (a command, a scripted scene): the limit is "no further than you were".
        double max = view.maxDistance();
        if (anchor != null && max > 0 && anchor.level() == p.level()) max = Math.max(max, Math.sqrt(anchor.distanceToSqr(p)) + 4);
        Open o = new Open(id, view, handler, screen, p.level().dimension(), anchor, max);
        OPEN.put(p.getUUID(), o);
        if (screen) PacketDistributor.sendToPlayer(p, new Payloads.Show(id, view));
        else {
            ChatFallback.print(p, id, view);
            if (view.choices().isEmpty()) OPEN.remove(p.getUUID());   // nothing to answer: printed and done
        }
        return id;
    }

    @Nullable
    public static Open get(ServerPlayer p) {
        return OPEN.get(p.getUUID());
    }

    /** The player picked a choice (from the screen, a chat click, or a mod acting for them). */
    public static void choose(ServerPlayer p, int session, int index) {
        Open o = OPEN.get(p.getUUID());
        if (o == null || (session != 0 && o.id() != session)) {
            if (session != 0) p.sendSystemMessage(Component.literal("That conversation has ended.").withStyle(ChatFormatting.GRAY));
            return;
        }
        if (index < 0 || index >= o.view().choices().size()) return;
        DialogueView.Choice c = o.view().choices().get(index);
        if (!c.enabled()) {
            if (c.hint() != null) notice(p, c.hint());
            return;
        }
        if (!o.screen()) p.sendSystemMessage(Component.literal("» ").append(c.label().copy()).withStyle(ChatFormatting.DARK_GRAY));
        boolean keep = false;
        try {
            keep = o.handler().onChoice(p, index);
        } catch (RuntimeException e) {
            LOG.error("[cbdialogue] a dialogue choice failed", e);
        }
        // The handler showed nothing new and didn't keep it: that answer ended the conversation.
        if (!keep && OPEN.get(p.getUUID()) == o) {
            OPEN.remove(p.getUUID());
            if (o.screen()) PacketDistributor.sendToPlayer(p, new Payloads.Close(o.id(), Component.empty()));
        }
    }

    /** Esc or the leave button on the screen. */
    public static void leave(ServerPlayer p, int session) {
        Open o = OPEN.get(p.getUUID());
        if (o == null || o.id() != session) return;
        OPEN.remove(p.getUUID());
        safeClose(p, o, CloseReason.PLAYER);
    }

    /** Ends the open conversation (if any). The message (may be empty) is shown in chat. */
    public static void close(ServerPlayer p, CloseReason reason, Component message) {
        Open o = OPEN.remove(p.getUUID());
        if (o == null) return;
        if (o.screen()) PacketDistributor.sendToPlayer(p, new Payloads.Close(o.id(), message));
        else if (!message.getString().isEmpty()) p.sendSystemMessage(message);
        safeClose(p, o, reason);
    }

    /** A short message inside the open conversation (in chat if it is a chat conversation or none is open). */
    public static void notice(ServerPlayer p, Component text) {
        Open o = OPEN.get(p.getUUID());
        if (o != null && o.screen()) PacketDistributor.sendToPlayer(p, new Payloads.Notice(o.id(), text));
        else p.sendSystemMessage(text);
    }

    private static void safeClose(ServerPlayer p, Open o, CloseReason reason) {
        try {
            o.handler().onClose(p, reason);
        } catch (RuntimeException e) {
            LOG.error("[cbdialogue] closing a dialogue failed", e);
        }
    }

    // ------------------------------------------------------------------ housekeeping

    /** Every 10 ticks: walked away, speaker gone, changed dimension, died. */
    public static void tick(MinecraftServer server) {
        if (OPEN.isEmpty()) return;
        for (var e : Map.copyOf(OPEN).entrySet()) {
            ServerPlayer p = server.getPlayerList().getPlayer(e.getKey());
            Open o = e.getValue();
            if (p == null) {
                OPEN.remove(e.getKey());
                continue;
            }
            if (!p.isAlive() || p.level().dimension() != o.dimension()) {
                close(p, CloseReason.GONE, Component.empty());
                continue;
            }
            double max = o.maxDistance();
            Entity s = o.anchor();
            if (s == null || max <= 0) continue;
            if (s.isRemoved() || s.level() != p.level()) close(p, CloseReason.DISTANCE, Component.empty());
            else if (s.distanceToSqr(p) > max * max)
                close(p, CloseReason.DISTANCE, Component.literal("You walked away from ").append(o.view().speaker().name()).append(".").withStyle(ChatFormatting.GRAY));
        }
    }

    public static void logout(ServerPlayer p) {
        Open o = OPEN.remove(p.getUUID());
        if (o != null) safeClose(p, o, CloseReason.GONE);
    }

    public static void clear() {
        OPEN.clear();
    }
}
