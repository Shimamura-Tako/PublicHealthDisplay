package dev.tako.publichealthdisplay;

record Preference(boolean fancy, boolean self, boolean others) {
    static final Preference DEFAULT = new Preference(true, true, true);

    static Preference defaults(String mode) {
        return "nopack".equalsIgnoreCase(mode) ? new Preference(false, true, true) : DEFAULT;
    }

    boolean canView(Preference target) { return others && target.self; }

    Preference change(String command, String option) {
        return switch (command + " " + option) {
            case "mode fancy" -> new Preference(true, self, others);
            case "mode nopack" -> new Preference(false, self, others);
            case "toggle self" -> new Preference(fancy, !self, others);
            case "toggle others" -> new Preference(fancy, self, !others);
            default -> throw new IllegalArgumentException(option);
        };
    }
}
