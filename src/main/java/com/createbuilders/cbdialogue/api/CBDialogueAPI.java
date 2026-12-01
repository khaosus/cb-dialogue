package com.createbuilders.cbdialogue.api;

import com.createbuilders.cbdialogue.engine.Engine;
import com.createbuilders.cbdialogue.engine.Trees;
import com.createbuilders.cbdialogue.server.Sessions;
import com.google.gson.JsonObject;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Map;

/**
 * Everything a server mod needs. Call on the server thread.
 *
 * <h2>Show something you build yourself</h2>
 * <pre>{@code
 * DialogueView view = DialogueView.builder(Speaker.of(Component.literal("Hedda"), 0xFF5A3C, npc))
 *         .say(Component.literal("Ring the bell once. Once."))
 *         .choice(Component.literal("Which parts do you have?"))
 *         .choice(Choice.of(Component.literal("Goodbye.")).withKind(Choice.Kind.EXIT))
 *         .build();
 * CBDialogueAPI.show(player, view, (p, i) -> { ...; return false; });
 * }</pre>
 * Players with the mod get the dialogue screen; players without it get the same thing as clickable chat.
 *
 * <h2>Or run a dialogue tree</h2>
 * Trees come from datapacks (data/&lt;ns&gt;/cbdialogue/*.json) or {@link #registerTree}; open one with
 * {@link #openTree}. Add your own conditions, actions and currencies with {@link DialogueExtensions}.
 */
public final class CBDialogueAPI {
    private CBDialogueAPI() {}

    // ------------------------------------------------------------------ views

    /** Shows the view (replacing any open conversation). Returns the session id. */
    public static int show(ServerPlayer player, DialogueView view, DialogueHandler handler) {
        return Sessions.show(player, view, handler);
    }

    /**
     * Same, measuring the walk-away distance from {@code anchor} instead of the speaker entity (useful when the
     * portrait entity is client-side only, e.g. a fake player body, while the anchor is a real entity).
     */
    public static int show(ServerPlayer player, DialogueView view, DialogueHandler handler, @Nullable Entity anchor) {
        return Sessions.show(player, view, handler, anchor);
    }

    /** A short message in the open conversation ("You need 20 Spurs"); in chat if none is open on the screen. */
    public static void notice(ServerPlayer player, Component text) {
        Sessions.notice(player, text);
    }

    /** Ends the open conversation; {@code message} (may be empty) goes to chat. */
    public static void close(ServerPlayer player, Component message) {
        Sessions.close(player, DialogueHandler.CloseReason.SERVER, message);
        Engine.end(player);
    }

    public static boolean isOpen(ServerPlayer player) {
        return Sessions.get(player) != null;
    }

    /** True if the player's game has the dialogue screen (otherwise conversations are clickable chat). */
    public static boolean hasScreen(ServerPlayer player) {
        return Sessions.hasScreen(player);
    }

    // ------------------------------------------------------------------ trees

    /**
     * Opens a tree at its root.
     *
     * @param speakerEntity who is talking (%npc%, walk-away distance; also the portrait unless {@code speaker} names another entity); null for none
     * @param speaker       name plate, colour and portrait entity id; null = the tree's "@speaker", else the entity's name
     */
    public static boolean openTree(ServerPlayer player, ResourceLocation tree, @Nullable Entity speakerEntity, @Nullable DialogueView.Speaker speaker) {
        return Engine.open(player, tree, speakerEntity, speaker);
    }

    /** Picks answer {@code index} of the shown node for the player, as if they clicked it (bots, tests, scripted scenes). */
    public static void choose(ServerPlayer player, int index) {
        Engine.chooseFor(player, index);
    }

    /** The answers the player is shown in the open tree, as plain text (empty if none is open). */
    public static List<String> shownAnswers(ServerPlayer player) {
        return Engine.shownLabels(player);
    }

    @Nullable
    public static ResourceLocation openTreeOf(ServerPlayer player) {
        return Engine.openTree(player);
    }

    @Nullable
    public static String openNodeOf(ServerPlayer player) {
        return Engine.openNode(player);
    }

    /**
     * Registers (or replaces) a tree from code, e.g. one your mod keeps in its own config folder.
     * Survives /reload. Returns its problems (empty = fine); the tree is registered either way.
     */
    public static List<String> registerTree(ResourceLocation id, JsonObject json) {
        return Trees.register(id, json);
    }

    public static void unregisterTree(ResourceLocation id) {
        Trees.unregister(id);
    }

    public static boolean hasTree(ResourceLocation id) {
        return Trees.get(id) != null;
    }

    /** Every tree with problems (missing nodes, unknown conditions ...), by id. */
    public static Map<ResourceLocation, List<String>> problems() {
        return Trees.problems();
    }
}
