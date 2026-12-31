package dev.tako.publichealthdisplay;

import dev.tako.publichealthdisplay.bstats.Metrics;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffectType;

import java.util.*;

public final class HealthDisplayPlugin extends JavaPlugin implements Listener {
    private final Map<UUID, Bar> bars = new HashMap<>();
    private final Map<UUID, ScoreView> views = new HashMap<>();
    private int displayMode;
    private Hud hud;
    private Packs packs;
    private Settings settings;
    private Lang lang;
    private Sponsors sponsors;
    private Metrics metrics;
    private final java.util.concurrent.ExecutorService storageIO = java.util.concurrent.Executors.newSingleThreadExecutor(
            Thread.ofPlatform().name("PublicHealthDisplay-storage").factory());
    private double rangeSquared, height, critical;
    private float scale;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        try {
            configure();
        } catch (Exception e) {
            getLogger().log(java.util.logging.Level.SEVERE, lang == null ? e.getMessage() : lang.text("startup-error"), e);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getScheduler().runTaskTimer(this, this::tick, 1, 1);
        metrics = new Metrics(this, 36382);
    }

    private double read(String name, double fallback, double min, double max) {
        double value = getConfig().getDouble(name, fallback);
        return Double.isFinite(value) ? Math.clamp(value, min, max) : fallback;
    }

    private void configure() throws Exception {
        reloadConfig();
        importUnversionedConfig();
        var language = new Lang(this);
        var newSettings = new Settings(this, language, storageIO);
        var file = PackFiles.prepare(getDataFolder().toPath(), getFile().toPath());
        var newPacks = new Packs(this, language, file);
        boolean sendPack = !newPacks.samePack(packs);
        if (sendPack && packs != null) getServer().getOnlinePlayers().forEach(packs::remove);
        clear();
        lang = language;
        settings = newSettings;
        packs = newPacks;
        displayMode = getConfig().getInt("display-mode", 1);
        if (displayMode < 1 || displayMode > 3) {
            getLogger().warning(lang.text("mode-invalid"));
            displayMode = 1;
        }
        hud = Hud.read(getConfig());
        double range = read("range", 10, 0, 64);
        rangeSquared = range * range;
        height = read("height", 0.65, 0, 8);
        scale = (float) read("scale", 0.84, 0.1, 4);
        critical = read("critical-health", 4, 0, 2048);
        getServer().getOnlinePlayers().forEach(player -> connect(player, sendPack));
    }

    private void importUnversionedConfig() throws java.io.IOException {
        var old = getConfig();
        if (old.isSet("config-version")) return;
        var directory = getDataFolder().toPath();
        var config = directory.resolve("config.yml");
        org.bukkit.configuration.file.YamlConfiguration defaults;
        try (var stream = Objects.requireNonNull(getResource("config.yml"))) {
            defaults = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(
                    new java.io.InputStreamReader(stream, java.nio.charset.StandardCharsets.UTF_8));
        }
        for (String key : old.getKeys(true)) {
            if (old.isConfigurationSection(key) || key.equals("resource-pack.assume-loaded")) continue;
            defaults.set(key, old.get(key));
        }
        var backup = directory.resolve("config.pre-release.yml");
        if (java.nio.file.Files.notExists(backup)) java.nio.file.Files.copy(config, backup);
        var temporary = java.nio.file.Files.createTempFile(directory, "config", ".tmp");
        try {
            defaults.save(temporary.toFile());
            Storage.replace(temporary, config);
        } finally {
            java.nio.file.Files.deleteIfExists(temporary);
        }
        reloadConfig();
    }

    @Override
    public void onDisable() {
        if (metrics != null) metrics.shutdown();
        clear();
        if (sponsors != null) sponsors.close();
        storageIO.shutdown();
        try {
            storageIO.awaitTermination(5, java.util.concurrent.TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private void clear() {
        views.values().forEach(ScoreView::close);
        views.clear();
        bars.values().forEach(Bar::remove);
        bars.clear();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void join(PlayerJoinEvent event) {
        connect(event.getPlayer(), true);
    }

    private void connect(Player player, boolean sendPack) {
        if (displayMode != 3) {
            var previous = views.remove(player.getUniqueId());
            if (previous != null) previous.close();
            views.put(player.getUniqueId(), new ScoreView(player, displayMode));
        }
        settings.connect(player);
        if (sendPack) packs.offer(player);
    }

    @EventHandler
    public void quit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        settings.disconnect(player);
        var view = views.remove(player.getUniqueId());
        if (view != null) view.close();
        Bar bar = bars.remove(player.getUniqueId());
        if (bar != null) bar.remove();
    }

    private void tick() {
        var labels = new HashMap<UUID, Map<UUID, ScoreView.Label>>();
        Set<UUID> active = new HashSet<>();
        Set<Player> withFont = new HashSet<>();
        Set<Player> withoutFont = new HashSet<>();
        for (Player target : getServer().getOnlinePlayers()) {
            if (!visibleTarget(target)) continue;
            var owner = settings.get(target);
            if (!owner.self()) continue;
            Location feet = target.getLocation();
            withFont.clear();
            withoutFont.clear();
            // Start with the server's existing tracking set, including vanish restrictions.
            for (Player viewer : target.getTrackedBy()) {
                if (!inRange(viewer, target, feet, rangeSquared)) continue;
                var preference = settings.get(viewer);
                if (preference.canView(owner)) (preference.fancy() ? withFont : withoutFont).add(viewer);
            }
            if (withFont.isEmpty() && withoutFont.isEmpty()) continue;
            var bar = bars.computeIfAbsent(target.getUniqueId(), ignored -> new Bar(scale));
            var hearts = bar.sample(target, critical, hud);
            var plain = hud.plain(hearts);
            var frame = withFont.isEmpty() ? hearts : hud.build(hearts, target, org.bukkit.Bukkit.getCurrentTick());
            if (displayMode == 2) {
                frame = hud.topRow(frame);
                plain = hud.topRow(plain);
            }
            if (plain.icons().isEmpty()) withoutFont.clear();
            if (frame.icons().isEmpty()) withFont.clear();
            if (withFont.isEmpty() && withoutFont.isEmpty()) continue;
            active.add(target.getUniqueId());
            if (displayMode != 3) {
                for (Player viewer : withFont) addLabel(labels, viewer, target, frame, true);
                for (Player viewer : withoutFont) addLabel(labels, viewer, target, plain, false);
            } else bar.tick(target, feet, height, frame, plain, withFont, withoutFont);
        }
        views.forEach((id, view) -> view.update(labels.getOrDefault(id, Map.of())));
        bars.entrySet().removeIf(entry -> {
            if (active.contains(entry.getKey())) return false;
            entry.getValue().remove();
            return true;
        });
    }

    private static void addLabel(Map<UUID, Map<UUID, ScoreView.Label>> labels, Player viewer,
                                 Player target, Hearts.Frame frame, boolean packed) {
        labels.computeIfAbsent(viewer.getUniqueId(), ignored -> new HashMap<>())
                .put(target.getUniqueId(), new ScoreView.Label(target.getUniqueId(), target.getName(), frame, packed, target.displayName()));
    }

    static boolean visibleTarget(Player target) {
        return target.isValid() && !target.isDead() && target.getGameMode() != GameMode.SPECTATOR
                && !target.isInvisible() && !target.hasPotionEffect(PotionEffectType.INVISIBILITY);
    }

    static boolean inRange(Player viewer, Player target, Location feet, double rangeSquared) {
        return viewer != target && viewer.isOnline() && viewer.getWorld() == feet.getWorld()
                && viewer.getLocation().distanceSquared(feet) <= rangeSquared && viewer.canSee(target);
    }

    private static final Map<String, List<String>> OPTIONS = Map.of(
            "mode", List.of("fancy", "nopack"), "toggle", List.of("self", "others"));

    private static String permission(String action, String option) {
        return "publichealthdisplay." + action + (action.equals("toggle") ? "." + option : "");
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String action = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        if (action.equals("sponsors") && args.length == 1) {
            showSponsors(sender);
            return true;
        }
        if (action.equals("reload") && args.length == 1) {
            if (!sender.hasPermission("publichealthdisplay.reload")) {
                lang.send(sender, "no-permission");
            } else {
                try {
                    configure();
                    lang.send(sender, "reloaded");
                } catch (Exception e) {
                    getLogger().log(java.util.logging.Level.SEVERE, lang.text("reload-error"), e);
                    lang.send(sender, "reload-failed");
                }
            }
            return true;
        }
        String option = args.length == 2 ? args[1].toLowerCase(Locale.ROOT) : "";
        if (!OPTIONS.getOrDefault(action, List.of()).contains(option)) {
            lang.send(sender, "usage");
        } else if (sender instanceof Player player) {
            if (!player.hasPermission(permission(action, option))) lang.send(player, "no-permission");
            else settings.change(player, action, option);
        } else {
            lang.send(sender, "player-only");
        }
        return true;
    }

    private void showSponsors(CommandSender sender) {
        if (sponsors == null) sponsors = new Sponsors(getLogger());
        var scheduler = getServer().getScheduler();
        sponsors.fetch().thenAccept(names -> {
            if (!isEnabled()) return;
            scheduler.runTask(this, () -> {
                if (sender instanceof Player player && !player.isOnline()) return;
                if (names.isEmpty()) {
                    lang.send(sender, "sponsors-unavailable");
                    return;
                }
                lang.send(sender, "sponsors-title");
                for (String name : names) sender.sendMessage(net.kyori.adventure.text.Component.text(name));
            });
        });
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> choices = switch (args.length) {
            case 1 -> sender.hasPermission("publichealthdisplay.reload")
                    ? List.of("mode", "toggle", "sponsors", "reload") : List.of("mode", "toggle", "sponsors");
            case 2 -> OPTIONS.getOrDefault(args[0].toLowerCase(Locale.ROOT), List.of());
            default -> List.of();
        };
        if (choices.isEmpty()) return List.of();
        String typed = args[args.length - 1].toLowerCase(Locale.ROOT);
        return choices.stream().filter(s -> s.startsWith(typed)).filter(s -> {
            if (args.length == 2) return sender.hasPermission(permission(args[0].toLowerCase(Locale.ROOT), s));
            return s.equals("reload") || s.equals("sponsors") || OPTIONS.get(s).stream().anyMatch(o -> sender.hasPermission(permission(s, o)));
        }).toList();
    }
}
