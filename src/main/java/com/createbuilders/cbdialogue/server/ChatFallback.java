package com.createbuilders.cbdialogue.server;

import com.createbuilders.cbdialogue.api.DialogueView;
import com.createbuilders.cbdialogue.api.DialogueView.Beat;
import com.createbuilders.cbdialogue.api.DialogueView.Choice;
import com.createbuilders.cbdialogue.api.DialogueView.Speaker;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.server.level.ServerPlayer;

/**
 * The same conversation as clickable chat, for players without the mod (and for servers where nobody has
 * it). Every line is sent as a separate message so chat wraps it; answers run /cbdialogue choose.
 * Text is literal or vanilla-translated only, so it reads the same without the mod's language file.
 */
final class ChatFallback {
    private ChatFallback() {}

    static void print(ServerPlayer p, int session, DialogueView v) {
        for (Beat b : v.beats()) p.sendSystemMessage(beat(v, b));
        for (int i = 0; i < v.choices().size(); i++) p.sendSystemMessage(choice(session, i, v.choices().get(i)));
    }

    static MutableComponent beat(DialogueView v, Beat b) {
        Speaker s = b.speaker() != null ? b.speaker() : v.speaker();
        return switch (b.kind()) {
            case NARRATION -> b.text().copy().withStyle(st -> st.applyFormats(ChatFormatting.GRAY, ChatFormatting.ITALIC));
            case NOTE -> b.text().copy().withStyle(ChatFormatting.GRAY);
            case SPEECH -> {
                if (s.name().getString().isEmpty()) yield b.text().copy();
                Style nameStyle = s.color() >= 0 ? Style.EMPTY.withColor(TextColor.fromRgb(s.color())) : Style.EMPTY.withColor(ChatFormatting.YELLOW);
                yield Component.literal("[").append(s.name().copy()).append("] ").withStyle(nameStyle)
                        .append(b.text().copy().withStyle(st -> st.getColor() == null ? st.withColor(ChatFormatting.WHITE) : st));
            }
        };
    }

    static MutableComponent choice(int session, int index, Choice c) {
        MutableComponent label = switch (c.kind()) {
            case QUEST -> Component.literal("Quest: ").withStyle(ChatFormatting.GOLD).append(c.label().copy().withStyle(ChatFormatting.YELLOW));
            case TOPIC -> Component.literal("Ask about: ").withStyle(ChatFormatting.DARK_AQUA).append(c.label().copy().withStyle(ChatFormatting.AQUA));
            default -> c.label().copy().withStyle(ChatFormatting.AQUA);
        };
        if (c.badge() != null) label.append(Component.literal(" (").append(c.badge()).append(")").withStyle(ChatFormatting.YELLOW));
        if (!c.enabled()) label = Component.literal("").append(label.withStyle(ChatFormatting.DARK_GRAY, ChatFormatting.STRIKETHROUGH));
        MutableComponent line = Component.literal("  » ").withStyle(c.enabled() ? ChatFormatting.AQUA : ChatFormatting.DARK_GRAY).append(label);
        Component hover = c.hint() != null ? c.hint() : null;
        return line.withStyle(st -> {
            Style out = st.withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/cbdialogue choose " + session + " " + index));
            return hover != null ? out.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, hover)) : out;
        });
    }
}
