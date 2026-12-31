package dev.tako.publichealthdisplay;

import org.junit.jupiter.api.Test;
import static dev.tako.publichealthdisplay.Hearts.*;
import static org.junit.jupiter.api.Assertions.*;

class HudTest {
    private final Frame health = frame(new State(20, 15, 0, Kind.RED, false), 4, 1, false);

    @Test void belowNameShowsOnlyTheHighestVisibleMeter() {
        var all = new Hud(true, true, true, true, true, true);
        var extended = frame(new State(40, 35, 4, Kind.RED, false), 4, 1, false);
        var full = all.build(extended, 13, 5.5f, 7, false, 4);
        assertEquals(extended.icons().subList(0, 10), all.topRow(full).icons());
        assertEquals(all.topRow(full), all.topRow(all.plain(extended)));

        var food = new Hud(false, true, true, true, true, true);
        var meters = food.build(health, 13, 5.5f, 7, false, 4);
        assertEquals(meters.icons().subList(10, 20), food.topRow(meters).icons());
        var armor = new Hud(false, false, false, true, true, true);
        assertEquals(meters.icons().subList(0, 10), armor.topRow(armor.build(health, 13, 5.5f, 7, false, 4)).icons());
        assertTrue(armor.topRow(armor.build(health, 13, 5.5f, 0, false, 4)).icons().isEmpty());
    }

    @Test void orderAndPartialValues() {
        var hud = new Hud(true, true, true, true, true, true);
        var bar = hud.build(health, 13, 5.5f, 7, false, 4);
        assertEquals(3, bar.rows());
        assertEquals(new Icon(Kind.ARMOR, 1, 0), bar.icons().get(3));
        assertEquals(new Icon(Kind.FOOD, 1, 0), bar.icons().get(13));
        assertEquals(3, bar.icons().get(17).saturation());
        assertEquals(4, bar.icons().get(19).saturation());
        assertEquals(Kind.RED, bar.icons().get(20).kind());
        assertEquals(10, bar.icons().stream().filter(i -> i.kind() == Kind.FOOD).count());
    }

    @Test void zeroArmorRemovesTheWholeRow() {
        var hud = new Hud(true, true, true, true, true, true);
        var empty = hud.build(health, 20, 4, 0, false, 1);
        assertEquals(2, empty.rows());
        assertEquals(Kind.FOOD, empty.icons().getFirst().kind());
        assertEquals(3, hud.build(health, 20, 4, 1, false, 1).rows());
        var armorOnly = new Hud(false, false, false, true, true, true);
        assertTrue(armorOnly.build(health, 20, 4, 0, false, 1).icons().isEmpty());
    }

    @Test void plainShowsOnlyEnabledHeartsIncludingAbsorption() {
        var hearts = frame(new State(20, 15, 4, Kind.RED, false), 4, 1, false);
        var hud = new Hud(true, true, true, true, true, true);
        assertEquals(12, hud.plain(hearts).icons().size());
        assertEquals(Kind.GOLD, hud.plain(hearts).icons().getLast().kind());
        assertEquals(32, hud.build(hearts, 20, 4, 7, false, 1).icons().size());
        assertTrue(new Hud(false, true, true, true, true, true).plain(hearts).icons().isEmpty());
    }

    @Test void independentSwitches() {
        var onlySaturation = new Hud(false, false, true, false, false, false);
        var bar = onlySaturation.build(health, 20, 1, 20, false, 0);
        assertEquals(1, bar.rows());
        assertEquals(0, bar.icons().getLast().points());
        assertEquals(2, bar.icons().getLast().saturation());
        var food = new Hud(false, true, false, false, false, false).build(health, 20, 1, 20, true, 0);
        assertEquals(Kind.HUNGER, food.icons().getLast().kind());
        assertEquals(0, food.icons().getLast().saturation());
        var none = new Hud(false, false, false, false, false, false);
        assertTrue(none.build(health, 20, 1, 20, false, 0).icons().isEmpty());
    }

    @Test void saturationThresholdsMatchAppleSkin() {
        assertEquals(0, Hud.saturationIcon(0));
        assertEquals(1, Hud.saturationIcon(0.5f));
        assertEquals(2, Hud.saturationIcon(1));
        assertEquals(3, Hud.saturationIcon(1.5f));
        assertEquals(4, Hud.saturationIcon(2));
    }

    @Test void shakingAndFlashingAreIndependent() {
        var still = new Hud(true, true, false, false, false, false);
        var animation = new Animation();
        animation.update(new State(20, 20, 0, Kind.RED, false), 0, 0, false, false);
        for (int tick = 1; tick < 24; tick++) {
            var hearts = animation.update(new State(20, 3, 0, Kind.RED, false), 0, tick, false, false);
            var bar = still.build(hearts, 0, 0, 0, false, tick);
            assertFalse(bar.flash());
            assertTrue(bar.icons().stream().allMatch(icon -> icon.lift() == 0));
        }
        var shaking = new Hud(false, true, false, false, true, false);
        assertTrue(shaking.build(health, 0, 0, 0, false, 2).icons().stream().anyMatch(icon -> icon.lift() != 0));
    }
}
