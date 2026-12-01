package com.createbuilders.cbdialogue.server;

import com.createbuilders.cbdialogue.CBDialogue;
import com.createbuilders.cbdialogue.api.CBDialogueAPI;
import com.createbuilders.cbdialogue.api.DialogueContext;
import com.createbuilders.cbdialogue.engine.Engine;
import com.createbuilders.cbdialogue.engine.PlayerData;
import com.createbuilders.cbdialogue.engine.Rules;
import com.createbuilders.cbdialogue.engine.Tree;
import com.createbuilders.cbdialogue.engine.Trees;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.common.util.FakePlayer;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * "@grab" on a tree: an entity bound to it (/cbdialogue bind) starts the conversation when a player walks within range,
 * as if they had right-clicked it.
 *
 * Bound entities are tracked as they enter and leave a level, so the 10-tick check only looks at those, never the world.
 * A player is grabbed once per approach: they must step back out past range + 2 first. Never mid-conversation, through
 * a wall, in the first 5 seconds after joining, or for fake players. "once" (default): only while the player has never
 * had this tree open.
 */
public final class Grabs {
    private static final class Watch {
        final Set<UUID> near = new HashSet<>();
        final Map<UUID, Long> last = new HashMap<>();
    }

    private static final Map<Entity, Watch> BOUND = new HashMap<>();

    private Grabs() {}

    /** An entity entered a level, or was just bound. */
    public static void track(Entity e) {
        if (!e.level().isClientSide() && e.getPersistentData().contains(CBDialogue.BIND_KEY)) BOUND.computeIfAbsent(e, k -> new Watch());
    }

    /** An entity left its level, or was unbound. */
    public static void untrack(Entity e) {
        BOUND.remove(e);
    }

    public static void clear() {
        BOUND.clear();
    }

    /** Every 10 ticks. */
    public static void tick() {
        if (BOUND.isEmpty()) return;
        long now = System.currentTimeMillis();
        for (Iterator<Map.Entry<Entity, Watch>> it = BOUND.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<Entity, Watch> en = it.next();
            Entity e = en.getKey();
            if (e.isRemoved()) {
                it.remove();
                continue;
            }
            ResourceLocation id = ResourceLocation.tryParse(e.getPersistentData().getString(CBDialogue.BIND_KEY));
            Tree tree = id == null ? null : Trees.get(id);
            if (tree == null || tree.grab() == null) continue;
            check(e, id, tree.grab(), en.getValue(), now);
        }
    }

    private static void check(Entity e, ResourceLocation id, Tree.Grab g, Watch w, long now) {
        double in2 = g.range() * g.range(), out2 = (g.range() + 2) * (g.range() + 2);
        Set<UUID> here = new HashSet<>();
        for (var pl : e.level().players()) {
            if (!(pl instanceof ServerPlayer p) || p instanceof FakePlayer || p.isSpectator() || !p.isAlive()) continue;
            here.add(p.getUUID());
            double d2 = p.distanceToSqr(e);
            if (d2 > out2) {
                w.near.remove(p.getUUID());
                continue;
            }
            if (d2 > in2 || w.near.contains(p.getUUID())) continue;
            if (p.tickCount < 100) continue;              // just joined: let the world load first
            w.near.add(p.getUUID());                      // this approach is used up, whatever happens next
            if (CBDialogueAPI.isOpen(p) || !p.hasLineOfSight(e)) continue;
            if (g.once()) {
                if (PlayerData.visits(p, id + "/" + Engine.OPENED) > 0) continue;
            } else {
                Long last = w.last.get(p.getUUID());
                if (last != null && now - last < g.cooldownMs()) continue;
            }
            if (g.cond() != null && !Rules.test(new DialogueContext(p, id, "root", e), g.cond())) continue;
            w.last.put(p.getUUID(), now);
            Engine.open(p, id, e, null);
        }
        w.near.retainAll(here);
    }
}
