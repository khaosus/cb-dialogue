package com.createbuilders.cbdialogue.api;

import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * One step of a conversation, as the player sees it: who is talking, what they say (one or more beats),
 * and the answers the player can pick. Built on the server, at the moment it is shown, so every part of
 * it can depend on the player. Sent to the dialogue screen, or printed as clickable chat for players
 * without the mod.
 *
 * @param speaker   who is talking (beats can override it, e.g. a second character or narration)
 * @param beats     what is said, in order; the screen shows them one at a time, the chat prints them all
 * @param choices   the answers, in order; the index of a choice is what comes back to the server
 * @param continued true when this step continues the same conversation (the screen keeps its history
 *                  and plays no opening animation)
 * @param maxDistance the conversation ends when the player is further than this from the speaker entity
 *                  (blocks; 0 = never, also when there is no speaker entity)
 */
public record DialogueView(Speaker speaker, List<Beat> beats, List<Choice> choices, boolean continued, double maxDistance) {

    public DialogueView {
        beats = List.copyOf(beats);
        choices = List.copyOf(choices);
    }

    /**
     * @param name     shown on the name plate
     * @param color    accent colour of the name plate and panel edge (0xRRGGBB), or -1 for the default
     * @param entityId the speaker entity's network id, for the portrait and the distance check (-1 = none)
     */
    public record Speaker(Component name, int color, int entityId) {
        public static Speaker of(Component name) {
            return new Speaker(name, -1, -1);
        }

        public static Speaker of(Component name, int color, @Nullable Entity entity) {
            return new Speaker(name, color, entity == null ? -1 : entity.getId());
        }

        public static final Speaker NONE = new Speaker(Component.empty(), -1, -1);
    }

    /**
     * @param speaker null = the view's speaker
     * @param kind    SPEECH (the speaker talking), NARRATION (a description, no speaker), NOTE (a short
     *                system message, e.g. "You need 20 Spurs")
     */
    public record Beat(@Nullable Speaker speaker, Component text, Kind kind) {
        public enum Kind { SPEECH, NARRATION, NOTE }

        public static Beat say(Component text) {
            return new Beat(null, text, Kind.SPEECH);
        }

        public static Beat narrate(Component text) {
            return new Beat(null, text, Kind.NARRATION);
        }
    }

    /**
     * @param label   the answer, as the player says it
     * @param kind    NORMAL, QUEST (moves a quest along: highlighted, listed first), TOPIC (grouped under
     *                "Ask about..." when there are several), EXIT (ends the conversation: listed last)
     * @param badge   short text at the right edge: a price, "Daily", a cooldown (null = none)
     * @param enabled false = shown greyed out, can't be picked (hint says why)
     * @param hint    tooltip (null = none)
     */
    public record Choice(Component label, Kind kind, @Nullable Component badge, boolean enabled, @Nullable Component hint) {
        public enum Kind { NORMAL, QUEST, TOPIC, EXIT }

        public static Choice of(Component label) {
            return new Choice(label, Kind.NORMAL, null, true, null);
        }

        public Choice withKind(Kind k) {
            return new Choice(label, k, badge, enabled, hint);
        }

        public Choice withBadge(@Nullable Component b) {
            return new Choice(label, kind, b, enabled, hint);
        }

        public Choice disabled(@Nullable Component why) {
            return new Choice(label, kind, badge, false, why);
        }

        public Choice withHint(@Nullable Component h) {
            return new Choice(label, kind, badge, enabled, h);
        }
    }

    public static Builder builder(Speaker speaker) {
        return new Builder(speaker);
    }

    public static final class Builder {
        private final Speaker speaker;
        private final List<Beat> beats = new ArrayList<>();
        private final List<Choice> choices = new ArrayList<>();
        private boolean continued;
        private double maxDistance = 8;

        private Builder(Speaker speaker) {
            this.speaker = speaker;
        }

        public Builder say(Component text) {
            beats.add(Beat.say(text));
            return this;
        }

        public Builder narrate(Component text) {
            beats.add(Beat.narrate(text));
            return this;
        }

        public Builder beat(Beat b) {
            beats.add(b);
            return this;
        }

        public Builder choice(Choice c) {
            choices.add(c);
            return this;
        }

        public Builder choice(Component label) {
            return choice(Choice.of(label));
        }

        public Builder continued(boolean c) {
            continued = c;
            return this;
        }

        public Builder maxDistance(double d) {
            maxDistance = d;
            return this;
        }

        public DialogueView build() {
            return new DialogueView(speaker, beats, choices, continued, maxDistance);
        }
    }
}
