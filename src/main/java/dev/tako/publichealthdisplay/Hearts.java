package dev.tako.publichealthdisplay;

import java.util.List;
import java.util.ArrayList;

final class Hearts {
    static final int COLUMNS = 10;
    // 1.21.11 caps both max_health and max_absorption at 1024.
    static final int MAX_POINTS = 1024;

    enum Kind {
        RED(""), POISON("poisoned_"), WITHER("withered_"), ICE("frozen_"), GOLD("absorbing_"),
        ARMOR("armor_"), FOOD("food_"), HUNGER("food_");

        final String prefix;
        Kind(String prefix) { this.prefix = prefix; }

        static Kind status(boolean poisoned, boolean withered, boolean frozen) {
            if (poisoned) return POISON;
            if (withered) return WITHER;
            return frozen ? ICE : RED;
        }
    }

    record State(double max, double hp, double absorption, Kind kind, boolean regenerating) {}
    record Icon(Kind kind, int points, int lift, int old, int saturation) {
        Icon(Kind kind, int points, int lift, int old) { this(kind, points, lift, old, 0); }
        Icon(Kind kind, int points, int lift) { this(kind, points, lift, 0); }

        boolean metric() { return kind == Kind.ARMOR || kind == Kind.FOOD || kind == Kind.HUNGER; }

        int metricIndex() {
            if (kind == Kind.ARMOR) return points;
            return 3 + (kind == Kind.HUNGER ? 15 : 0) + points * 5 + saturation;
        }

        int spriteIndex() {
            return points == 0 ? 0 : 1 + 2 * kind.ordinal() + (2 - points);
        }

        int tile(boolean flash) {
            if (!flash) return spriteIndex();
            if (points == 0) return 11 + (old == 0 ? 0 : 1 + 2 * kind.ordinal() + (2 - old));
            if (points == 1 && old == 2) return 22 + kind.ordinal();
            return 26 + spriteIndex();
        }
    }

    record Frame(List<Icon> icons, boolean flash, boolean hardcore) {
        int rows() { return (icons.size() + COLUMNS - 1) / COLUMNS; }
        // A single row has no gap. Use the two-row spacing to keep the group size positive.
        int spacing() { return Math.clamp(12 - rows(), 3, 10); }
        int rowsPerGroup() { return spacing() == 10 ? 2 : 1 + 7 / (10 - spacing()); }
        int groupCount() { return Math.ceilDiv(rows(), rowsPerGroup()); }
        int drop(int row) { return row % rowsPerGroup() * (10 - spacing()); }
    }

    private static int points(double value) {
        return (int) Math.ceil(Math.clamp(value, 0, MAX_POINTS));
    }

    static Frame frame(State state, double critical, int tick, boolean flash) {
        return frame(state, critical, tick, flash, points(state.hp), false);
    }

    private static Frame frame(State state, double critical, int tick, boolean flash, int previous, boolean hardcore) {
        int health = points(state.hp);
        int max = Math.max(1, Math.max(points(state.max), Math.max(health, previous)));
        int absorption = points(state.absorption);
        int normalSlots = (max + 1) / 2;
        int slots = normalSlots + (absorption + 1) / 2;
        boolean shake = health + absorption <= critical;
        int bounce = state.regenerating ? Math.floorMod(tick, max + 5) : -1;
        var random = new java.util.Random(tick * 312871);
        List<Icon> icons = new ArrayList<>(slots);
        for (int i = slots - 1; i >= 0; i--) {
            boolean gold = i >= normalSlots;
            int left = gold ? absorption - 2 * (i - normalSlots) : health - 2 * i;
            int lift = shake ? -random.nextInt(2) : 0;
            if (!gold && i == bounce) lift += 2;
            Kind kind = gold && state.kind != Kind.WITHER ? Kind.GOLD : state.kind;
            int old = flash && !gold ? Math.clamp(previous - 2 * i, 0, 2) : 0;
            icons.add(new Icon(kind, Math.clamp(left, 0, 2), lift, old));
        }
        return new Frame(List.copyOf(icons.reversed()), flash, hardcore);
    }

    static final class Animation {
        private State previous;
        private int displayedHealth, lastChange, blinkUntil;
        private Frame cached;

        Frame update(State current, double critical, int tick, boolean hardcore) {
            return update(current, critical, tick, hardcore, true);
        }

        Frame update(State current, double critical, int tick, boolean hardcore, boolean flashing) {
            int hp = points(current.hp);
            boolean flash = flashing && blinkUntil > tick && (blinkUntil - tick) / 3 % 2 == 1;
            if (previous == null) {
                displayedHealth = hp;
                lastChange = tick;
            } else if (flashing && hp != points(previous.hp)) {
                // LocalPlayer starts its own timer on a health update, including healing.
                // The server's damage cooldown is independent of that timer.
                lastChange = tick;
                blinkUntil = tick + (hp < points(previous.hp) ? 20 : 10);
            }
            if (tick - lastChange > 20 || previous != null && current.max < previous.max) {
                displayedHealth = hp;
                lastChange = tick;
            }
            if (!current.equals(previous) || current.regenerating || hp + points(current.absorption) <= critical
                    || cached.flash != flash || cached.hardcore != hardcore || tick == lastChange) {
                cached = frame(current, critical, tick, flash, displayedHealth, hardcore);
            }
            previous = current;
            return cached;
        }
    }
}
