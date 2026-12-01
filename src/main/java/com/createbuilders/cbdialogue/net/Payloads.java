package com.createbuilders.cbdialogue.net;

import com.createbuilders.cbdialogue.CBDialogue;
import com.createbuilders.cbdialogue.api.DialogueView;
import com.createbuilders.cbdialogue.api.DialogueView.Beat;
import com.createbuilders.cbdialogue.api.DialogueView.Choice;
import com.createbuilders.cbdialogue.api.DialogueView.Speaker;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/**
 * The wire format. Channel names carry the protocol version (…_v1): a client that only knows another
 * version doesn't have the channel, so the server treats it as "no mod" and falls back to chat.
 * All registered optional(): players without the mod can join, and so can players with it on servers without it.
 */
public final class Payloads {
    private Payloads() {}

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(CBDialogue.MODID, path);
    }

    // ------------------------------------------------------------------ server -> client

    /** Open the screen (or continue it) with this view. */
    public record Show(int session, DialogueView view) implements CustomPacketPayload {
        public static final Type<Show> TYPE = new Type<>(id("show_v1"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Show> CODEC = StreamCodec.of(
                (buf, p) -> { buf.writeVarInt(p.session); writeView(buf, p.view); },
                buf -> new Show(buf.readVarInt(), readView(buf)));

        @Override
        public Type<Show> type() {
            return TYPE;
        }
    }

    /** Close the screen (session 0 = whatever is open), with an optional line to show in chat. */
    public record Close(int session, Component message) implements CustomPacketPayload {
        public static final Type<Close> TYPE = new Type<>(id("close_v1"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Close> CODEC = StreamCodec.of(
                (buf, p) -> { buf.writeVarInt(p.session); ComponentSerialization.STREAM_CODEC.encode(buf, p.message); },
                buf -> new Close(buf.readVarInt(), ComponentSerialization.STREAM_CODEC.decode(buf)));

        @Override
        public Type<Close> type() {
            return TYPE;
        }
    }

    /** A short message inside the open screen ("You need 20 Spurs"); the choices stay. */
    public record Notice(int session, Component text) implements CustomPacketPayload {
        public static final Type<Notice> TYPE = new Type<>(id("notice_v1"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Notice> CODEC = StreamCodec.of(
                (buf, p) -> { buf.writeVarInt(p.session); ComponentSerialization.STREAM_CODEC.encode(buf, p.text); },
                buf -> new Notice(buf.readVarInt(), ComponentSerialization.STREAM_CODEC.decode(buf)));

        @Override
        public Type<Notice> type() {
            return TYPE;
        }
    }

    // ------------------------------------------------------------------ client -> server

    public record Choose(int session, int index) implements CustomPacketPayload {
        public static final Type<Choose> TYPE = new Type<>(id("choose_v1"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Choose> CODEC = StreamCodec.of(
                (buf, p) -> { buf.writeVarInt(p.session); buf.writeVarInt(p.index); },
                buf -> new Choose(buf.readVarInt(), buf.readVarInt()));

        @Override
        public Type<Choose> type() {
            return TYPE;
        }
    }

    public record Leave(int session) implements CustomPacketPayload {
        public static final Type<Leave> TYPE = new Type<>(id("leave_v1"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Leave> CODEC = StreamCodec.of(
                (buf, p) -> buf.writeVarInt(p.session),
                buf -> new Leave(buf.readVarInt()));

        @Override
        public Type<Leave> type() {
            return TYPE;
        }
    }

    // ------------------------------------------------------------------ view encoding

    private static final int MAX_BEATS = 256, MAX_CHOICES = 256;

    static void writeView(RegistryFriendlyByteBuf buf, DialogueView v) {
        writeSpeaker(buf, v.speaker());
        buf.writeVarInt(v.beats().size());
        for (Beat b : v.beats()) {
            buf.writeBoolean(b.speaker() != null);
            if (b.speaker() != null) writeSpeaker(buf, b.speaker());
            ComponentSerialization.STREAM_CODEC.encode(buf, b.text());
            buf.writeEnum(b.kind());
        }
        buf.writeVarInt(v.choices().size());
        for (Choice c : v.choices()) {
            ComponentSerialization.STREAM_CODEC.encode(buf, c.label());
            buf.writeEnum(c.kind());
            ComponentSerialization.OPTIONAL_STREAM_CODEC.encode(buf, java.util.Optional.ofNullable(c.badge()));
            buf.writeBoolean(c.enabled());
            ComponentSerialization.OPTIONAL_STREAM_CODEC.encode(buf, java.util.Optional.ofNullable(c.hint()));
        }
        buf.writeBoolean(v.continued());
        buf.writeDouble(v.maxDistance());
    }

    static DialogueView readView(RegistryFriendlyByteBuf buf) {
        Speaker speaker = readSpeaker(buf);
        int nb = Math.min(buf.readVarInt(), MAX_BEATS);
        List<Beat> beats = new ArrayList<>(nb);
        for (int i = 0; i < nb; i++) {
            Speaker s = buf.readBoolean() ? readSpeaker(buf) : null;
            beats.add(new Beat(s, ComponentSerialization.STREAM_CODEC.decode(buf), buf.readEnum(Beat.Kind.class)));
        }
        int nc = Math.min(buf.readVarInt(), MAX_CHOICES);
        List<Choice> choices = new ArrayList<>(nc);
        for (int i = 0; i < nc; i++) {
            Component label = ComponentSerialization.STREAM_CODEC.decode(buf);
            Choice.Kind kind = buf.readEnum(Choice.Kind.class);
            Component badge = ComponentSerialization.OPTIONAL_STREAM_CODEC.decode(buf).orElse(null);
            boolean enabled = buf.readBoolean();
            Component hint = ComponentSerialization.OPTIONAL_STREAM_CODEC.decode(buf).orElse(null);
            choices.add(new Choice(label, kind, badge, enabled, hint));
        }
        return new DialogueView(speaker, beats, choices, buf.readBoolean(), buf.readDouble());
    }

    private static void writeSpeaker(RegistryFriendlyByteBuf buf, Speaker s) {
        ComponentSerialization.STREAM_CODEC.encode(buf, s.name());
        buf.writeInt(s.color());
        buf.writeVarInt(s.entityId() + 1);
    }

    private static Speaker readSpeaker(RegistryFriendlyByteBuf buf) {
        return new Speaker(ComponentSerialization.STREAM_CODEC.decode(buf), buf.readInt(), buf.readVarInt() - 1);
    }
}
