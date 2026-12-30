package dev.tako.publichealthdisplay;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;

final class HeartText {
    private static final Key FONT = Key.key("publichealth:hearts");
    private static final char BACK_TWO = '\ue0ff';

    static char glyph(Hearts.Icon icon, Hearts.Frame frame, int row) {
        int provider = (icon.lift() + 1) * 8 + frame.drop(row);
        return (char) (0xe100 + provider * 80 + (frame.hardcore() ? 37 : 0) + icon.tile(frame.flash()));
    }

    // A separate private-use range leaves all existing heart glyphs intact.
    static int metricGlyph(Hearts.Icon icon, int layer, int row) {
        return 0xf0000 + layer * 1000 + ((icon.lift() + 1) * 8 + row) * 33 + icon.metricIndex();
    }

    static String sprite(Hearts.Icon icon, boolean flash) {
        String name = icon.points() == 0 ? "container" :
                icon.kind().prefix + (icon.points() == 1 ? "half" : "full");
        return "hud/heart/" + name + (flash ? "_blinking" : "");
    }

    static Component render(Hearts.Frame frame, boolean packed) {
        return render(frame, packed, 0, frame.rows());
    }

    static Component render(Hearts.Frame frame, boolean packed, int bottom, int top) {
        TextComponent.Builder text = Component.text();
        StringBuilder pixels = new StringBuilder();
        for (int row = top - 1; row >= bottom; row--) {
            if (row < top - 1) {
                if (packed) pixels.append('\n');
                else text.append(Component.newline());
            }
            int start = row * Hearts.COLUMNS;
            int end = Math.min(frame.icons().size(), start + Hearts.COLUMNS);
            for (int i = start; i < end; i++) {
                Hearts.Icon icon = frame.icons().get(i);
                if (packed) {
                    if (i > start) pixels.append(BACK_TWO);
                    if (icon.metric()) pixels.appendCodePoint(metricGlyph(icon, 0, frame.drop(row)));
                    else pixels.append(glyph(icon, frame, row));
                } else {
                    text.append(io.papermc.paper.adventure.PaperAdventure.asAdventure(Protocol.plain(icon, frame.flash())));
                }
            }
        }
        // The top group may only have a partial row. Keep the left edge aligned.
        if (packed && bottom > 0 && top - bottom == 1) {
            int missing = Hearts.COLUMNS - (frame.icons().size() - bottom * Hearts.COLUMNS);
            if (missing > 0) pixels.append("\ue0fe".repeat(missing));
        }
        return packed ? Component.text(pixels.toString()).font(FONT) : text.build();
    }
}
