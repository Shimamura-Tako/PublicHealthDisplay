package dev.tako.publichealthdisplay;

import net.kyori.adventure.text.TextComponent;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.tako.publichealthdisplay.Hearts.Kind.*;
import static dev.tako.publichealthdisplay.Hearts.*;

class HeartsTest {
    private Frame layout(double max, double hp, double gold) {
        return frame(new State(max, hp, gold, RED, false), 4, 0, false);
    }

    @Test void packedDisplayGroupsAlwaysAdvanceAndCoverEachRowOnce() {
        for (int count = 1; count <= 1024; count++) {
            var bar = new Frame(java.util.Collections.nCopies(count, new Icon(RED, 2, 0)), false, false);
            int size = bar.rowsPerGroup();
            assertTrue(size > 0);
            assertTrue(bar.groupCount() <= bar.rows());
            int seen = 0;
            for (int group = 0; group < bar.groupCount(); group++) {
                int bottom = group * size;
                int top = Math.min(bar.rows(), bottom + size);
                assertEquals(seen, bottom);
                assertTrue(top > bottom);
                for (int row = bottom; row < top; row++) {
                    assertTrue(bar.drop(row) >= 0 && bar.drop(row) <= 7);
                }
                seen = top;
            }
            assertEquals(bar.rows(), seen);
        }
        var single = layout(20, 20, 0);
        assertEquals(1, single.groupCount());
        assertEquals(0, single.drop(0));
        assertEquals(19, ((TextComponent) HeartText.render(single, true)).content().length());
    }

    @Test void fullAndPartial() {
        assertEquals(10, layout(20, 20, 0).icons().size());
        assertEquals(2, layout(40, 40, 0).rows());
        var row = layout(20, 12.1, 0).icons();
        assertEquals(2, row.get(5).points());
        assertEquals(1, row.get(6).points());
        assertEquals(0, row.get(7).points());
        assertEquals(1, layout(21, 21, 0).icons().get(10).points());
    }

    @Test void frozenWithThreeAndAHalfGold() {
        var bar = frame(new State(50, 50, 7, ICE, false), 4, 0, false);
        assertEquals(29, bar.icons().size());
        assertEquals(new Icon(ICE, 2, 0), bar.icons().get(24));
        assertEquals(new Icon(GOLD, 2, 0), bar.icons().get(25));
        assertEquals(new Icon(GOLD, 1, 0), bar.icons().get(28));
        String[] rows = ((TextComponent) HeartText.render(bar, true)).content().split("\n");
        assertEquals(3, rows.length);
        assertEquals(17, rows[0].length());
        assertEquals(19, rows[2].length());
        assertEquals(0xe100 + 10*80 + 10, rows[0].charAt(16));
        assertEquals(0xe100 + 9*80 + 7, rows[1].charAt(0));
    }

    @Test void absorptionStartsAfterMaxEvenWithMissingHp() {
        var icons = layout(21, 9, 3).icons();
        assertEquals(13, icons.size());
        assertEquals(new Icon(RED, 0, 0), icons.get(10));
        assertEquals(new Icon(GOLD, 2, 0), icons.get(11));
        assertEquals(new Icon(GOLD, 1, 0), icons.get(12));
    }

    @Test void effectPriority() {
        assertEquals(POISON, status(true, true, true));
        assertEquals(WITHER, status(false, true, true));
        assertEquals(ICE, status(false, false, true));
        assertEquals(RED, status(false, false, false));
    }

    @Test void regenerationRunsFromBottomLeft() {
        var a = new Animation();
        var state = new State(40, 22, 0, RED, true);
        for (int i = 0; i < 20; i++) {
            var icons = a.update(state, 4, i, false).icons();
            assertEquals(2, icons.get(i).lift());
            assertEquals(1, icons.stream().filter(icon -> icon.lift() > 0).count());
        }
        assertTrue(a.update(state, 4, 20, false).icons().stream().allMatch(i -> i.lift() == 0));
    }

    @Test void criticalHealthMovesIndividualIcons() {
        var state = new State(20, 3, 0, RED, false);
        var a = frame(state, 4, 1, false);
        var b = frame(state, 4, 2, false);
        assertNotEquals(a, b);
        assertTrue(a.icons().stream().map(Icon::lift).distinct().count() > 1);
        assertTrue(layout(20, 3, 4).icons().stream().allMatch(icon -> icon.lift() == 0));
    }

    @Test void hitFlashAndCache() {
        var a = new Animation();
        var start = new State(20, 20, 0, RED, false);
        var after = new State(20, 13, 0, RED, false);
        assertFalse(a.update(start, 4, 0, false).flash());
        for (int i = 1; i <= 21; i++) {
            Frame f = a.update(after, 4, i, false);
            assertEquals(i <= 20 && (21-i)/3 % 2 == 1, f.flash());
            if (f.flash()) {
                assertEquals(22, f.icons().get(6).tile(true));
                assertEquals(12, f.icons().get(7).tile(true));
                assertEquals(27, f.icons().get(0).tile(true));
            }
        }
        assertSame(a.update(after, 4, 23, false), a.update(after, 4, 24, false));
    }

    @Test void healingFlashesWithoutDamageAndKeepsRegenerationMotion() {
        var animation = new Animation();
        animation.update(new State(20, 11, 0, RED, false), 4, 0, false);
        var healed = new State(20, 14, 0, RED, true);
        for (int tick = 1; tick <= 12; tick++) {
            var frame = animation.update(healed, 4, tick, false);
            assertEquals(tick == 2 || tick >= 6 && tick <= 8, frame.flash());
            if (frame.flash()) {
                assertEquals(27, frame.icons().get(6).tile(true));
                assertEquals(11, frame.icons().get(7).tile(true));
                assertEquals(2, frame.icons().get(tick).lift());
            }
        }
    }

    @Test void fractionalHealthAndAbsorptionDoNotRestartBlink() {
        var animation = new Animation();
        animation.update(new State(20, 11.1, 0, RED, false), 4, 0, false);
        for (int tick = 1; tick <= 12; tick++) {
            assertFalse(animation.update(new State(20, 11.9, 4, RED, false), 4, tick, false).flash());
        }
    }

    @Test void noPackUsesNativeObjectsOrVanillaCharacters() {
        var frame = layout(20, 13, 3);
        var text = TagText.below(frame, false).format(0);
        assertEquals(12, text.getSiblings().size());
        assertFalse(text.getString().contains("publichealth:hearts"));
    }

    @Test void extremeAttributeValuesAreBounded() {
        assertEquals(1024, layout(1e12, 123, 1e12).icons().size());
        assertEquals(1, layout(0, 0, 0).icons().size());
    }
}
