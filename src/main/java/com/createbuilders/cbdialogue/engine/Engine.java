package com.createbuilders.cbdialogue.engine;

import com.createbuilders.cbdialogue.api.DialogueContext;
import com.createbuilders.cbdialogue.api.DialogueEvent;
import com.createbuilders.cbdialogue.api.DialogueExtensions;
import com.createbuilders.cbdialogue.api.DialogueExtensions.ExtraOption;
import com.createbuilders.cbdialogue.api.DialogueHandler;
import com.createbuilders.cbdialogue.api.DialogueView;
import com.createbuilders.cbdialogue.api.DialogueView.Beat;
import com.createbuilders.cbdialogue.api.DialogueView.Choice;
import com.createbuilders.cbdialogue.api.DialogueView.Speaker;
import com.createbuilders.cbdialogue.server.Sessions;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.mojang.logging.LogUtils;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Item;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Runs dialogue trees: builds each node's view for the player (lines whose conditions hold, answers whose
 * conditions hold, known topics, answers other mods add), shows it, and carries out the answer picked.
 */
public final class Engine {
    private static final Logger LOG = LogUtils.getLogger();

    /** An answer as shown: from the tree, a topic, or a mod. Indices into this list are what the client sends. */
    record Shown(@Nullable Tree.OptionDef def, @Nullable Tree.Topic topic, @Nullable ExtraOption extra, String plainLabel) {}

    record Conv(Tree tree, String node, @Nullable Entity speakerEntity, Speaker speaker, List<Shown> shown) {}

    private static final Map<UUID, Conv> CONVS = new HashMap<>();

    private static final DialogueHandler HANDLER = new DialogueHandler() {
        @Override
        public boolean onChoice(ServerPlayer player, int index) {
            return choose(player, index);
        }

        @Override
        public void onClose(ServerPlayer player, CloseReason reason) {
            end(player);
        }
    };

    private Engine() {}

    /** Pseudo node counted each time a tree is opened ("visited": "@opened" also works in conditions). */
    public static final String OPENED = "@opened";

    // ------------------------------------------------------------------ opening

    /**
     * Opens a tree at its root for the player.
     *
     * @param speakerEntity the entity talking (portrait, distance check, %npc%); may be null
     * @param speaker       how the speaker is shown; null = the tree's "@speaker", else the entity's name
     * @return false if there is no such tree or an Open listener cancelled it
     */
    public static boolean open(ServerPlayer p, ResourceLocation treeId, @Nullable Entity speakerEntity, @Nullable Speaker speaker) {
        Tree tree = Trees.get(treeId);
        if (tree == null) {
            LOG.warn("[cbdialogue] no dialogue tree '{}'", treeId);
            return false;
        }
        if (NeoForge.EVENT_BUS.post(new DialogueEvent.Open(p, treeId, speakerEntity)).isCanceled()) return false;
        Speaker sv = speaker != null ? speaker : defaultSpeaker(tree, speakerEntity);
        PlayerData.visit(p, treeId + "/" + OPENED);   // @grab "once"; root itself may redirect elsewhere
        goTo(p, tree, "root", speakerEntity, sv, 0, false);
        return true;
    }

    private static Speaker defaultSpeaker(Tree tree, @Nullable Entity e) {
        Component name = tree.speakerName() != null ? Component.literal(tree.speakerName())
                : e != null ? e.getDisplayName() : Component.empty();
        return new Speaker(name, tree.speakerColor(), e == null ? -1 : e.getId());   // the entity is in the world: portrait = anchor
    }

    private static void goTo(ServerPlayer p, Tree tree, String nodeId, @Nullable Entity se, Speaker sv, int depth, boolean continued) {
        Tree.Node node = tree.nodes().get(nodeId);
        if (node == null) {
            LOG.warn("[cbdialogue] node '{}' not found in '{}'", nodeId, tree.id());
            end(p);
            Sessions.close(p, DialogueHandler.CloseReason.SERVER, Component.empty());
            return;
        }
        DialogueContext ctx = new DialogueContext(p, tree.id(), nodeId, se);
        if (depth < 8) {
            for (Tree.Redirect r : node.redirects()) {
                if (Rules.test(ctx, r.cond())) {
                    goTo(p, tree, r.to(), se, sv, depth + 1, continued);
                    return;
                }
            }
        }
        List<Beat> beats = new ArrayList<>();
        for (Tree.Line line : node.lines()) addLine(beats, line, ctx, tree, sv);
        PlayerData.visit(p, tree.id() + "/" + nodeId);
        // After the lines (a quest reward reads after what was said), before the answers (they may depend on it).
        NeoForge.EVENT_BUS.post(new DialogueEvent.NodeEnter(p, tree.id(), nodeId));

        List<Shown> shown = new ArrayList<>();
        List<Choice> choices = new ArrayList<>();
        for (Tree.OptionDef o : node.options()) {
            if (!Rules.test(ctx, o.cond())) continue;
            shown.add(new Shown(o, null, null, Texts.plain(o.label())));
            choices.add(choice(ctx, o, null));
        }
        boolean listTopics = node.topics() != null ? node.topics() : nodeId.equals("root");
        if (listTopics) {
            for (Tree.Topic t : tree.topics().values()) {
                if (t.node().equals(nodeId) || !DialogueExtensions.topics().knows(p, t.id())) continue;
                Component name = topicName(ctx, t);
                shown.add(new Shown(null, t, null, "Ask about: " + name.getString()));
                choices.add(topicChoice(ctx, t, name));
            }
        }
        for (DialogueExtensions.OptionSource src : DialogueExtensions.optionSources()) {
            try {
                for (ExtraOption x : src.options(ctx, listTopics)) {
                    shown.add(new Shown(null, null, x, x.label().getString()));
                    choices.add(new Choice(x.label(), x.kind(), null, true, null));
                }
            } catch (RuntimeException e) {
                LOG.error("[cbdialogue] an option source failed in {}", ctx.where(), e);
            }
        }

        double dist = se == null ? 0 : tree.maxDistance();
        DialogueView view = new DialogueView(sv, beats, choices, continued, dist);
        CONVS.put(p.getUUID(), new Conv(tree, nodeId, se, sv, List.copyOf(shown)));
        Sessions.show(p, view, HANDLER, se);
        if (choices.isEmpty()) end(p);   // a leaf: its lines are shown, nothing left to answer
    }

    /** Adds a line's beats; true if it added any (for first_of). */
    private static boolean addLine(List<Beat> out, Tree.Line line, DialogueContext ctx, Tree tree, Speaker sv) {
        if (!Rules.test(ctx, line.cond())) return false;
        if (line.firstOf() != null) {
            for (Tree.Line alt : line.firstOf()) if (addLine(out, alt, ctx, tree, sv)) return true;
            return false;
        }
        for (Tree.Text t : line.texts()) out.add(beat(t, ctx, tree, sv));
        return !line.texts().isEmpty();
    }

    private static Beat beat(Tree.Text t, DialogueContext ctx, Tree tree, Speaker sv) {
        if (tree.legacy() && t.value().isJsonPrimitive() && t.speaker() == null) {
            String s = t.value().getAsString();
            LegacyText.Prefixed pf = LegacyText.speakerPrefix(s);
            if (pf != null) {
                Speaker who = null;
                if (!pf.name().equalsIgnoreCase(sv.name().getString())) {
                    int color = pf.color() != null && pf.color().getColor() != null ? pf.color().getColor() : -1;
                    who = new Speaker(Component.literal(pf.name()), color, -1);
                }
                return new Beat(who, Texts.resolve(new JsonPrimitive(pf.rest()), ctx, false), t.kind() != null ? t.kind() : Beat.Kind.SPEECH);
            }
            if (t.kind() == null && LegacyText.startsGrey(s)) return new Beat(null, Texts.resolve(t.value(), ctx, true), Beat.Kind.NARRATION);
        }
        Speaker who = t.speaker() == null ? null : new Speaker(Component.literal(t.speaker()), t.speakerColor(), -1);
        return new Beat(who, Texts.resolve(t.value(), ctx, false), t.kind() != null ? t.kind() : Beat.Kind.SPEECH);
    }

    private static Choice choice(DialogueContext ctx, Tree.OptionDef o, @Nullable Component nameOverride) {
        Component label = nameOverride != null ? nameOverride : Texts.resolve(o.label(), ctx, false);
        Choice.Kind kind = o.kind() != null ? o.kind() : o.plainExit() ? Choice.Kind.EXIT : Choice.Kind.NORMAL;
        Component badge = o.cost() != null && o.cost().amount() > 0 ? costText(o.cost()) : null;
        if (badge != null && label.getString().contains(badge.getString())) badge = null;   // "Pay 20 Spurs" says it already
        DialogueExtensions.Look look = new DialogueExtensions.Look(kind, badge);
        for (DialogueExtensions.Decorator d : DialogueExtensions.decorators()) {
            try {
                d.decorate(ctx, o.raw(), look);
            } catch (RuntimeException e) {
                LOG.error("[cbdialogue] a decorator failed in {}", ctx.where(), e);
            }
        }
        Component hint = o.hint() != null ? Texts.resolve(o.hint(), ctx, false) : null;
        Choice c = new Choice(label, look.kind, look.badge, true, hint);
        long left = o.cooldownKey() == null ? 0 : PlayerData.readyAt(ctx.player(), o.cooldownKey()) - System.currentTimeMillis();
        if (left > 0) {
            c = c.withBadge(Component.literal(clock(left))).disabled(Component.literal("You can do that again in " + clock(left) + "."));
        }
        return c;
    }

    private static Choice topicChoice(DialogueContext ctx, Tree.Topic t, Component name) {
        JsonObject raw = t.raw().deepCopy();
        raw.addProperty("topic", t.id());
        DialogueExtensions.Look look = new DialogueExtensions.Look(Choice.Kind.TOPIC, null);
        for (DialogueExtensions.Decorator d : DialogueExtensions.decorators()) {
            try {
                d.decorate(ctx, raw, look);
            } catch (RuntimeException e) {
                LOG.error("[cbdialogue] a decorator failed in {}", ctx.where(), e);
            }
        }
        return new Choice(name, look.kind, look.badge, true, null);
    }

    private static Component topicName(DialogueContext ctx, Tree.Topic t) {
        if (t.label() != null) return Texts.resolve(t.label(), ctx, false);
        Component n = DialogueExtensions.topics().name(t.id());
        if (n != null) return n;
        String s = t.id().replace('_', ' ');
        return Component.literal(s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1));
    }

    // ------------------------------------------------------------------ answering

    /** @return true to keep the current view (the answer was refused) */
    static boolean choose(ServerPlayer p, int index) {
        Conv c = CONVS.get(p.getUUID());
        if (c == null || index < 0 || index >= c.shown().size()) return false;
        Shown s = c.shown().get(index);
        DialogueContext ctx = new DialogueContext(p, c.tree().id(), c.node(), c.speakerEntity());

        if (s.extra() != null) {
            if (s.extra().onChoose() != null) s.extra().onChoose().accept(ctx);
            if (s.extra().next() != null && CONVS.get(p.getUUID()) == c) {
                goTo(p, c.tree(), s.extra().next(), c.speakerEntity(), c.speaker(), 0, true);
            } else if (CONVS.get(p.getUUID()) == c) end(p);
            return false;
        }
        if (s.topic() != null) {
            goTo(p, c.tree(), s.topic().node(), c.speakerEntity(), c.speaker(), 0, true);
            return false;
        }
        Tree.OptionDef o = s.def();
        // The quest state may have changed since the answers were shown (no double hand-ins).
        if (!Rules.test(ctx, o.cond())) {
            Sessions.notice(p, note("That's no longer an option."));
            return true;
        }
        int need = Rules.slotsNeeded(o.actions());
        if (need > 0 && BuiltIns.freeSlots(p) < need) {
            Sessions.notice(p, note("Make room in your inventory for " + need + " item" + (need == 1 ? "" : "s") + " first."));
            return true;
        }
        if (o.cooldownKey() != null) {
            long left = PlayerData.readyAt(p, o.cooldownKey()) - System.currentTimeMillis();
            if (left > 0) {
                Sessions.notice(p, note("You can do that again in " + clock(left) + "."));
                return true;
            }
        }
        if (o.cost() != null && o.cost().amount() > 0) {
            if (!pay(p, o.cost())) {
                Sessions.notice(p, Component.literal("That costs ").append(costText(o.cost())).append(". ")
                        .append(Component.literal("You have " + balance(p, o.cost()) + ".")).withStyle(ChatFormatting.RED));
                return true;
            }
            Sessions.notice(p, Component.literal("Paid ").append(costText(o.cost())).append(".").withStyle(ChatFormatting.GRAY));
            LOG.info("[cbdialogue] {}: {} paid {} {} for '{}'", c.tree().id(), p.getGameProfile().getName(), o.cost().amount(),
                    o.cost().currency(), s.plainLabel());
        }
        if (o.cooldownKey() != null) PlayerData.setReadyAt(p, o.cooldownKey(), System.currentTimeMillis() + o.cooldownSeconds() * 1000L);
        if (o.command() != null) {
            try {   // the old "command": runs as the player, with their permissions
                p.server.getCommands().performPrefixedCommand(p.createCommandSourceStack(), BuiltIns.fill(ctx, o.command()));
            } catch (RuntimeException e) {
                LOG.error("[cbdialogue] answer command failed: {}", o.command(), e);
            }
        }
        Rules.run(ctx, o.actions());
        if (CONVS.get(p.getUUID()) != c) return false;   // an action opened something else
        if (o.next() == null || o.close()) {
            end(p);
            return false;
        }
        goTo(p, c.tree(), o.next(), c.speakerEntity(), c.speaker(), 0, true);
        return false;
    }

    private static boolean pay(ServerPlayer p, Tree.Cost cost) {
        if ("item".equals(cost.currency())) {
            BuiltIns.ItemSpec s = BuiltIns.ItemSpec.of(new JsonPrimitive(cost.item()));
            if (s == null || BuiltIns.count(p, s.item()) < cost.amount()) return false;
            BuiltIns.take(p, s.item(), cost.amount());
            return true;
        }
        DialogueExtensions.Currency cur = DialogueExtensions.currency(cost.currency());
        return cur != null && cur.take(p, cost.amount());
    }

    private static String balance(ServerPlayer p, Tree.Cost cost) {
        if ("item".equals(cost.currency())) {
            BuiltIns.ItemSpec s = BuiltIns.ItemSpec.of(new JsonPrimitive(cost.item()));
            return s == null ? "0" : String.valueOf(BuiltIns.count(p, s.item()));
        }
        DialogueExtensions.Currency cur = DialogueExtensions.currency(cost.currency());
        return cur == null ? "0" : cur.format((int) Math.min(Integer.MAX_VALUE, cur.balance(p))).getString();
    }

    static Component costText(Tree.Cost cost) {
        if ("item".equals(cost.currency())) {
            BuiltIns.ItemSpec s = BuiltIns.ItemSpec.of(new JsonPrimitive(cost.item()));
            Item item = s == null ? null : s.item();
            return item == null ? Component.literal(cost.amount() + "x " + cost.item())
                    : Component.literal(cost.amount() + "x ").append(item.getDescription());
        }
        DialogueExtensions.Currency cur = DialogueExtensions.currency(cost.currency());
        return cur != null ? cur.format(cost.amount()) : Component.literal(cost.amount() + " " + cost.currency());
    }

    private static Component note(String s) {
        return Component.literal(s).withStyle(ChatFormatting.GRAY);
    }

    static String clock(long millis) {
        long s = Math.max(1, (millis + 999) / 1000);
        if (s >= 3600) return String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60);
        return String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60);
    }

    // ------------------------------------------------------------------ state

    public static void end(ServerPlayer p) {
        Conv c = CONVS.remove(p.getUUID());
        if (c != null) NeoForge.EVENT_BUS.post(new DialogueEvent.End(p, c.tree().id()));
    }

    /** Ends the conversation and closes the screen. */
    public static void close(ServerPlayer p) {
        Sessions.close(p, DialogueHandler.CloseReason.SERVER, Component.empty());
        end(p);
    }

    /** Picks answer {@code index} for the player, as if they clicked it (for bots and tests). */
    public static void chooseFor(ServerPlayer p, int index) {
        Sessions.Open o = Sessions.get(p);
        if (o != null && CONVS.containsKey(p.getUUID())) Sessions.choose(p, 0, index);
        else choose(p, index);
    }

    /** The answers the player is being shown, as plain text (tree labels as written; topics "Ask about: X"). */
    public static List<String> shownLabels(ServerPlayer p) {
        Conv c = CONVS.get(p.getUUID());
        if (c == null) return List.of();
        List<String> out = new ArrayList<>();
        for (Shown s : c.shown()) out.add(s.def() != null ? rawLabel(s.def()) : s.plainLabel());
        return out;
    }

    private static String rawLabel(Tree.OptionDef o) {
        return o.label().isJsonPrimitive() ? o.label().getAsString() : Texts.plain(o.label());
    }

    @Nullable
    public static ResourceLocation openTree(ServerPlayer p) {
        Conv c = CONVS.get(p.getUUID());
        return c == null ? null : c.tree().id();
    }

    @Nullable
    public static String openNode(ServerPlayer p) {
        Conv c = CONVS.get(p.getUUID());
        return c == null ? null : c.node();
    }

    public static void logout(ServerPlayer p) {
        end(p);
    }

    public static void clear() {
        CONVS.clear();
    }
}
