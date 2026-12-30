package dev.tako.publichealthdisplay;

import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.logging.Level;

final class Settings {
    private static final class Session {
        volatile Preference value;
        volatile boolean failed;
    }

    private final Map<UUID, Session> sessions = new HashMap<>();
    private final HealthDisplayPlugin plugin;
    private final Lang lang;
    private final Storage backend;
    private final Preference defaults;
    private final ExecutorService io;
    private final NamespacedKey fancy, self, others;

    Settings(HealthDisplayPlugin plugin, Lang lang, ExecutorService io) {
        this.plugin = plugin;
        this.lang = lang;
        this.io = io;
        defaults = Preference.defaults(plugin.getConfig().getString("default-mode", "fancy"));
        backend = Storage.create(plugin.getDataFolder().toPath(), plugin.getConfig());
        fancy = new NamespacedKey(plugin, "use_font");
        self = new NamespacedKey(plugin, "share_health");
        others = new NamespacedKey(plugin, "show_others");
    }

    void connect(Player player) {
        UUID id = player.getUniqueId();
        var session = new Session();
        sessions.put(id, session);
        if (backend == null) {
            var data = player.getPersistentDataContainer();
            session.value = new Preference(data.getOrDefault(fancy, PersistentDataType.BOOLEAN, defaults.fancy()),
                    data.getOrDefault(self, PersistentDataType.BOOLEAN, defaults.self()),
                    data.getOrDefault(others, PersistentDataType.BOOLEAN, defaults.others()));
            return;
        }
        io.execute(() -> {
            try {
                session.value = backend.read(id);
            } catch (Exception error) {
                session.failed = true;
                plugin.getLogger().log(Level.WARNING, lang.text("storage-error") + " " + id, error);
            }
        });
    }

    void disconnect(Player player) { sessions.remove(player.getUniqueId()); }

    Preference get(Player player) {
        var session = sessions.get(player.getUniqueId());
        return session == null || session.value == null ? defaults : session.value;
    }

    void change(Player player, String command, String option) {
        UUID id = player.getUniqueId();
        var session = sessions.get(id);
        if (session == null || session.value == null || session.failed) {
            lang.send(player, session != null && session.failed ? "settings-error" : "settings-loading");
            return;
        }
        var value = session.value.change(command, option);
        String message = switch (command + " " + option) {
            case "mode fancy" -> "mode-fancy";
            case "mode nopack" -> "mode-nopack";
            case "toggle self" -> value.self() ? "self-on" : "self-off";
            default -> value.others() ? "others-on" : "others-off";
        };
        session.value = value;
        if (backend == null) {
            var data = player.getPersistentDataContainer();
            data.set(fancy, PersistentDataType.BOOLEAN, value.fancy());
            data.set(self, PersistentDataType.BOOLEAN, value.self());
            data.set(others, PersistentDataType.BOOLEAN, value.others());
            lang.send(player, message);
            return;
        }
        io.execute(() -> {
            String response = message;
            try {
                backend.write(id, value);
            } catch (Exception error) {
                response = "settings-error";
                plugin.getLogger().log(Level.WARNING, lang.text("storage-error") + " " + id, error);
            }
            String key = response;
            if (plugin.isEnabled()) {
                plugin.getServer().getScheduler().runTask(plugin, () -> {
                    if (player.isOnline()) lang.send(player, key);
                });
            }
        });
    }
}
