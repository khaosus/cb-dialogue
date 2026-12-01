package com.createbuilders.cbdialogue.api;

import net.minecraft.server.level.ServerPlayer;

/** What happens when the player answers or leaves. Always called on the server thread. */
public interface DialogueHandler {
    /**
     * The player picked choice {@code index} of the view they were shown (already checked to be enabled).
     * Show the next view from here to continue the conversation.
     *
     * @return true to keep the current view open (you refused the answer, e.g. with a notice);
     *         false to end the conversation, unless you showed a new view
     */
    boolean onChoice(ServerPlayer player, int index);

    /** The conversation ended without an answer (or was replaced). Default: nothing. */
    default void onClose(ServerPlayer player, CloseReason reason) {}

    enum CloseReason {
        /** Esc, or the screen's leave button. */
        PLAYER,
        /** Another dialogue was shown to the player. */
        REPLACED,
        /** The player walked away from the speaker, or it is gone. */
        DISTANCE,
        /** Logged out, died or changed dimension. */
        GONE,
        /** A mod or command closed it. */
        SERVER
    }
}
