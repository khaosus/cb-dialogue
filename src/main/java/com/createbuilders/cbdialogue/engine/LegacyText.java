package com.createbuilders.cbdialogue.engine;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import org.jetbrains.annotations.Nullable;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * "§c[Hedda]§r Hello §7there" chat strings -> styled components, so the screen can wrap, reveal and
 * measure text without tripping over § codes.
 */
public final class LegacyText {
    private LegacyText() {}

    public static MutableComponent parse(String s) {
        MutableComponent out = Component.empty();
        Style style = Style.EMPTY;
        StringBuilder run = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '§' && i + 1 < s.length()) {
                ChatFormatting f = ChatFormatting.getByCode(Character.toLowerCase(s.charAt(i + 1)));
                if (f != null) {
                    if (run.length() > 0) {
                        out.append(Component.literal(run.toString()).withStyle(style));
                        run.setLength(0);
                    }
                    if (f == ChatFormatting.RESET) style = Style.EMPTY;
                    else if (f.isColor()) style = Style.EMPTY.withColor(f);   // a colour code resets bold/italic, as in chat
                    else style = style.applyFormat(f);
                    i++;
                    continue;
                }
            }
            run.append(c);
        }
        if (run.length() > 0) out.append(Component.literal(run.toString()).withStyle(style));
        return out;
    }

    /** "§c[Hedda]§r rest": name "Hedda", its colour code, and the rest. Null if the line has no [Name] prefix. */
    public record Prefixed(String name, @Nullable ChatFormatting color, String rest) {}

    private static final Pattern PREFIX = Pattern.compile("^((?:§[0-9a-fk-orA-FK-OR])*)\\[([^\\]]{1,40})\\]((?:§[rR])?)\\s*(.*)$", Pattern.DOTALL);

    @Nullable
    public static Prefixed speakerPrefix(String s) {
        Matcher m = PREFIX.matcher(s);
        if (!m.matches()) return null;
        ChatFormatting color = null;
        String codes = m.group(1);
        for (int i = 0; i + 1 < codes.length(); i += 2) {
            ChatFormatting f = ChatFormatting.getByCode(Character.toLowerCase(codes.charAt(i + 1)));
            if (f != null && f.isColor()) color = f;
        }
        return new Prefixed(m.group(2), color, m.group(4));
    }

    /** True for a line that starts grey (§7) and so reads as narration in legacy trees. */
    public static boolean startsGrey(String s) {
        return s.startsWith("§7") || s.startsWith("§o§7") || s.startsWith("§7§o");
    }

    public static String stripCodes(String s) {
        return s.replaceAll("§[0-9a-fk-orA-FK-OR]", "");
    }
}
