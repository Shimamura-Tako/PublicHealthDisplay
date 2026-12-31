package dev.tako.publichealthdisplay;

import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffectType;
import java.util.ArrayList;
import java.util.Random;
import java.util.List;

import static dev.tako.publichealthdisplay.Hearts.*;

record Hud(boolean health, boolean hunger, boolean saturation, boolean armor, boolean shake, boolean flash) {
    static Hud read(FileConfiguration config) {
        return new Hud(config.getBoolean("display.health", true), config.getBoolean("display.hunger", true),
                config.getBoolean("display.saturation", true), config.getBoolean("display.armor", true),
                config.getBoolean("effects.shake", true), config.getBoolean("effects.flash", true));
    }

    Frame plain(Frame hearts) {
        return health ? hearts : new Frame(List.of(), false, hearts.hardcore());
    }

    // The below-name scoreboard has room for one row. Keep the first health
    // slots, or fall back to the highest enabled meter in HUD order.
    Frame topRow(Frame frame) {
        var icons = frame.icons();
        int start = 0;
        if (!health) {
            start = Math.max(0, icons.size() - COLUMNS);
        } else {
            while (start < icons.size() && icons.get(start).metric()) start++;
        }
        int end = Math.min(start + COLUMNS, icons.size());
        return new Frame(icons.subList(start, end), frame.flash(), frame.hardcore());
    }

    Frame build(Frame hearts, Player target, int tick) {
        var attribute = armor ? target.getAttribute(Protocol.armor()) : null;
        int protection = attribute == null ? 0 : (int) attribute.getValue();
        return build(hearts, target.getFoodLevel(), target.getSaturation(), protection,
                target.hasPotionEffect(PotionEffectType.HUNGER), tick);
    }

    Frame build(Frame hearts, int food, float saturationLevel, int protection, boolean hungry, int tick) {
        var icons = new ArrayList<Icon>();
        if (armor && protection > 0) {
            for (int i = 0; i < COLUMNS; i++) {
                icons.add(new Icon(Kind.ARMOR, Math.clamp(protection - 2 * i, 0, 2), 0));
            }
        }
        if (hunger || saturation) {
            int level = Math.clamp(food, 0, 20);
            boolean jitter = shake && hunger && saturationLevel <= 0 && tick % (level * 3 + 1) == 0;
            var random = new Random(tick * 312871);
            // The vanilla food meter fills from right to left.
            for (int i = COLUMNS - 1; i >= 0; i--) {
                int points = hunger ? Math.clamp(level - 2 * i, 0, 2) : 0;
                int overlay = saturation ? saturationIcon(saturationLevel - 2 * i) : 0;
                int lift = jitter ? random.nextInt(3) - 1 : 0;
                icons.add(new Icon(hungry && hunger ? Kind.HUNGER : Kind.FOOD, points, lift, 0, overlay));
            }
        }
        if (health) icons.addAll(hearts.icons());
        return new Frame(List.copyOf(icons), health && hearts.flash(), hearts.hardcore());
    }

    // AppleSkin uses four 9x9 outlines at x=0, 9, 18 and 27 in icons.png.
    static int saturationIcon(float points) {
        if (points <= 0) return 0;
        if (points <= 0.5f) return 1;
        if (points <= 1) return 2;
        if (points < 2) return 3;
        return 4;
    }
}
