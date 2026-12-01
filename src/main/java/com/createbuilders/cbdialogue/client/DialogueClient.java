package com.createbuilders.cbdialogue.client;

import com.createbuilders.cbdialogue.api.DialogueView;
import com.createbuilders.cbdialogue.net.Payloads;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * The conversation on this client: the current view, everything said so far (history), and short
 * notices. Survives the screen being swapped out for chat: when chat closes, the dialogue comes back.
 */
public final class DialogueClient {
    /** One remembered line. choice = the player's own answer. */
    public record Entry(@Nullable DialogueView.Speaker speaker, Component text, DialogueView.Beat.Kind kind, boolean choice) {}

    public record Notice(Component text, long until) {}

    static int session;
    @Nullable static DialogueView view;
    static final List<Entry> history = new ArrayList<>();
    static final List<Notice> notices = new ArrayList<>();
    /** Waiting for the server's answer to a choice (rows are dimmed meanwhile). */
    static boolean waiting;
    @Nullable static DialogueScreen screen;
    /** Chat was opened from the dialogue: reopen it when chat closes. */
    static boolean returnFromChat;
    /** The current view's lines are already in history (they go in when the player answers). */
    static boolean beatsCommitted;

    private DialogueClient() {}

    static void show(int id, DialogueView v) {
        Minecraft mc = Minecraft.getInstance();
        boolean continuing = v.continued() && view != null && screen != null;
        if (!continuing) {
            history.clear();
            notices.clear();
        }
        session = id;
        view = v;
        waiting = false;
        beatsCommitted = false;
        if (continuing) {
            screen.load(v, true);
            if (mc.screen != screen && !(mc.screen instanceof ChatScreen && returnFromChat)) mc.setScreen(screen);
        } else {
            screen = new DialogueScreen();
            screen.load(v, false);
            if (mc.screen instanceof ChatScreen && returnFromChat) return;   // shown when chat closes
            mc.setScreen(screen);
        }
    }

    static void close(int id, Component message) {
        if (id != 0 && id != session) return;
        Minecraft mc = Minecraft.getInstance();
        if (!message.getString().isEmpty()) mc.gui.getChat().addMessage(message);
        DialogueScreen s = screen;
        clearState();
        if (s != null && mc.screen == s) mc.setScreen(null);
    }

    static void notice(int id, Component text) {
        if (id != session) return;
        waiting = false;
        notices.add(new Notice(text, System.currentTimeMillis() + 4500));
        history.add(new Entry(null, text, DialogueView.Beat.Kind.NOTE, false));
    }

    /** The player picked the choice at server index {@code index}. */
    static void choose(int index, Component label) {
        if (view == null || waiting) return;
        waiting = true;
        commitBeats();
        history.add(new Entry(null, label, DialogueView.Beat.Kind.SPEECH, true));
        PacketDistributor.sendToServer(new Payloads.Choose(session, index));
    }

    private static void commitBeats() {
        if (beatsCommitted || view == null) return;
        beatsCommitted = true;
        for (DialogueView.Beat b : view.beats())
            history.add(new Entry(b.speaker() != null ? b.speaker() : view.speaker(), b.text(), b.kind(), false));
    }

    /** Esc / Leave: tell the server and forget the conversation. */
    static void leave() {
        if (session != 0) PacketDistributor.sendToServer(new Payloads.Leave(session));
        clearState();
    }

    /** Opened on the next tick, like vanilla: opening it inside the key press would type the T into it. */
    @Nullable static String pendingChat;

    static void openChat(String initial) {
        pendingChat = initial;
    }

    static void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (pendingChat != null) {
            String initial = pendingChat;
            pendingChat = null;
            returnFromChat = true;
            mc.setScreen(new ChatScreen(initial));
            return;
        }
        if (returnFromChat && !(mc.screen instanceof ChatScreen)) {
            returnFromChat = false;
            if (screen != null && view != null && mc.screen == null) mc.setScreen(screen);
        }
        long now = System.currentTimeMillis();
        notices.removeIf(n -> n.until() < now);
    }

    static void reset() {
        clearState();
    }

    private static void clearState() {
        session = 0;
        view = null;
        screen = null;
        waiting = false;
        returnFromChat = false;
        pendingChat = null;
        history.clear();
        notices.clear();
    }
}
