package dev.tako.publichealthdisplay;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.numbers.FixedFormat;
import java.util.Optional;

final class TagText {
    static final int MAX_ROWS = 8;

    record Decorations(Component prefix, Component suffix, net.minecraft.ChatFormatting color) {}

    static Component trimPrefix(Component prefix) {
        String value = prefix.getString();
        int start = 0;
        while (start < value.length()) {
            int c = value.codePointAt(start);
            if (!Character.isWhitespace(c) && !Character.isSpaceChar(c)) break;
            start += Character.charCount(c);
        }
        if (start == 0) return prefix;
        if (start == value.length()) return Component.empty();
        var result = Component.empty();
        int[] remaining = {start};
        prefix.visit((style, part) -> {
            int skip = Math.min(part.length(), remaining[0]);
            if (skip < part.length()) result.append(Component.literal(part.substring(skip)).setStyle(style));
            remaining[0] -= skip;
            return Optional.empty();
        }, Style.EMPTY);
        return result;
    }

    static Component trimSuffix(Component suffix) {
        String value = suffix.getString();
        int end = value.length();
        while (end > 0) {
            int c = value.codePointBefore(end);
            if (!Character.isWhitespace(c) && !Character.isSpaceChar(c)) break;
            end -= Character.charCount(c);
        }
        if (end == value.length()) return suffix;
        if (end == 0) return Component.empty();
        var result = Component.empty();
        int[] remaining = {end};
        suffix.visit((style, part) -> {
            int length = Math.min(part.length(), remaining[0]);
            if (length > 0) result.append(Component.literal(part.substring(0, length)).setStyle(style));
            remaining[0] -= length;
            return remaining[0] == 0 ? Optional.of(true) : Optional.empty();
        }, Style.EMPTY);
        return result;
    }

    // Only reuse a decorated name if its profile name appears exactly once.
    // Chat-only aliases and unrelated tab text must not be appended as a second name.
    static Decorations decorations(Component display, String name) {
        if (display == null || name.isEmpty()) return null;
        String content = display.getString();
        int start = content.indexOf(name);
        if (start < 0 || start != content.lastIndexOf(name)) return null;
        int end = start + name.length();
        var prefix = Component.empty();
        var suffix = Component.empty();
        int[] cursor = {0};
        var color = new net.minecraft.ChatFormatting[1];
        display.visit((style, part) -> {
            int left = cursor[0];
            int right = left + part.length();
            if (left < start) prefix.append(Component.literal(part.substring(0, Math.min(part.length(), start - left))).setStyle(style));
            if (right > end) suffix.append(Component.literal(part.substring(Math.max(0, end - left))).setStyle(style));
            if (left <= start && right > start && style.getColor() != null) {
                for (var candidate : net.minecraft.ChatFormatting.values()) {
                    if (candidate.getColor() != null && candidate.getColor() == style.getColor().getValue()) color[0] = candidate;
                }
            }
            cursor[0] = right;
            return Optional.empty();
        }, Style.EMPTY);
        return new Decorations(prefix, suffix, color[0]);
    }

    static int width(Component component) {
        int[] pixels = {0};
        component.visit((style, content) -> {
            pixels[0] += width(content, style.isBold());
            return Optional.empty();
        }, Style.EMPTY);
        return pixels[0];
    }

    private static int width(String text, boolean bold) {
        int width = 0;
        for (int c : text.codePoints().toArray()) {
            width += switch (c) {
                case ' ', 'I', '[', ']', 't', '"', '(', ')', '{', '}', '*' -> 4;
                case '!', '.', ',', ':', ';', 'i', '|', '\'' -> 2;
                case 'l', '`' -> 3;
                case 'f', 'k', '<', '>' -> 5;
                case '@', '~' -> 7;
                default -> c > 255 ? 9 : 6;
            };
            if (bold) width++;
        }
        return width;
    }

    private static void move(StringBuilder text, int pixels) {
        while (pixels != 0) {
            int step = Math.clamp(pixels, -256, 256);
            text.append((char)(0xe100 + step));
            pixels -= step;
        }
    }

    // Each row returns to the original cursor. The client's name width stays unchanged.
    static Component above(Hearts.Frame frame, int nameWidth) {
        return rows(frame, nameWidth, true);
    }

    private static Component rows(Hearts.Frame frame, int nameWidth, boolean above) {
        var text = new StringBuilder();
        int count = Math.min(MAX_ROWS * Hearts.COLUMNS, frame.icons().size());
        int columns = Hearts.COLUMNS;
        int rows = Math.ceilDiv(count, columns);
        int width = 8 * Math.min(columns, count) + 1;
        // Font marks the background at each glyph's cursor, including its final
        // one-pixel advance. Balance both edges before rewinding to the name.
        int start = above ? Math.floorDiv(nameWidth - (width + 1), 2) : 0;
        for (int row = 0; row < rows; row++) {
            move(text, start);
            int end = Math.min(count, (row + 1) * columns);
            int advance = 0;
            for (int i = row * columns; i < end; i++) {
                var icon = frame.icons().get(i);
                int line = above ? row : rows - row - 1;
                int provider = (icon.lift() + 1) * 8 + line;
                int tile = icon.tile(frame.flash()) + (frame.hardcore() ? 37 : 0);
                if (advance != 0) move(text, -2);
                if (icon.metric()) text.appendCodePoint(HeartText.metricGlyph(icon, above ? 1 : 2, line));
                else text.append((char)((above ? 0xe300 : 0xed00) + provider * 80 + tile));
                advance += advance == 0 ? 10 : 8;
            }
            move(text, -start - advance);
        }
        if (!above) move(text, width - 4); // The client always adds a four-pixel space after the score.
        return Component.literal(text.toString()).withStyle(style -> Protocol.font(style).withColor(0xffffff)
                .withBold(false).withItalic(false));
    }

    static FixedFormat below(Hearts.Frame frame, boolean packed) {
        var text = Component.empty();
        if (packed) {
            text.append(rows(frame, 0, false));
        } else {
            for (var icon : frame.icons()) text.append(Protocol.plain(icon, frame.flash()));
        }
        return new FixedFormat(text);
    }
}
