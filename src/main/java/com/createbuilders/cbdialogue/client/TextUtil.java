package com.createbuilders.cbdialogue.client;

import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Small helpers for revealing styled text a character at a time. */
final class TextUtil {
    private TextUtil() {}

    static String plain(FormattedText t) {
        StringBuilder sb = new StringBuilder();
        t.visit(s -> {
            sb.append(s);
            return Optional.empty();
        });
        return sb.toString();
    }

    static int length(FormattedText t) {
        return plain(t).length();
    }

    /** The first {@code n} characters of styled text, styles kept. */
    static FormattedText prefix(FormattedText t, int n) {
        if (n <= 0) return FormattedText.EMPTY;
        List<FormattedText> parts = new ArrayList<>();
        int[] left = {n};
        t.visit((style, s) -> {
            if (left[0] <= 0) return Optional.of(Boolean.TRUE);
            String piece = s.length() <= left[0] ? s : s.substring(0, left[0]);
            left[0] -= piece.length();
            parts.add(FormattedText.of(piece, style));
            return left[0] <= 0 ? Optional.of(Boolean.TRUE) : Optional.empty();
        }, Style.EMPTY);
        return FormattedText.composite(parts);
    }

    static boolean endsSentence(FormattedText t) {
        String s = plain(t).stripTrailing();
        if (s.isEmpty()) return false;
        char c = s.charAt(s.length() - 1);
        return c == '.' || c == '!' || c == '?' || c == '"' || c == '”' || c == ')' || c == '…' || c == ':';
    }
}
