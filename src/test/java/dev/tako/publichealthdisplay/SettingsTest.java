package dev.tako.publichealthdisplay;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class SettingsTest {
    @TempDir Path root;

    @Test void independentPreferences() {
        var defaults = Preference.DEFAULT;
        assertTrue(defaults.fancy());
        assertTrue(defaults.self());
        assertTrue(defaults.others());
        var changed = defaults.change("toggle", "self").change("mode", "nopack").change("toggle", "others");
        assertEquals(new Preference(false, false, false), changed);
        assertEquals(defaults, changed.change("toggle", "others").change("toggle", "self").change("mode", "fancy"));
    }

    @Test void ownerAndViewerControlIndependentDirections() {
        var visible = Preference.DEFAULT;
        var hidden = visible.change("toggle", "self");
        var blind = visible.change("toggle", "others");
        assertTrue(visible.canView(visible));
        assertFalse(visible.canView(hidden));
        assertTrue(hidden.canView(visible));
        assertFalse(blind.canView(visible));
        assertTrue(visible.canView(blind));
    }

    @Test void defaultStyleAppliesOnlyToMissingSettings() throws Exception {
        var config = new YamlConfiguration();
        config.set("default-mode", "nopack");
        for (String type : new String[]{"json", "sqlite"}) {
            config.set("storage.type", type);
            var id = UUID.randomUUID();
            var store = Storage.create(root, config);
            assertEquals(new Preference(false, true, true), store.read(id));
            store.write(id, Preference.DEFAULT);
            assertEquals(Preference.DEFAULT, Storage.create(root, config).read(id));
        }
    }

    @Test void oldLocalViewFlagDoesNotHidePlayers() throws Exception {
        var config = new YamlConfiguration();
        var id = UUID.randomUUID();
        config.set("storage.type", "json");
        var path = Files.createDirectories(root.resolve("player_settings")).resolve(id + ".json");
        Files.writeString(path, "{\"fancy\":false,\"self\":false,\"others\":true}");
        assertEquals(new Preference(false, true, true), Storage.create(root, config).read(id));
        config.set("storage.type", "sqlite");
        try (var db = java.sql.DriverManager.getConnection("jdbc:sqlite:" + root.resolve("player_settings.db"));
             var statement = db.createStatement()) {
            statement.execute("CREATE TABLE phd_player_settings (uuid VARCHAR(36) PRIMARY KEY, fancy BOOLEAN NOT NULL, show_self BOOLEAN NOT NULL, show_others BOOLEAN NOT NULL)");
            statement.execute("INSERT INTO phd_player_settings VALUES ('" + id + "', 0, 0, 1)");
        }
        var store = Storage.create(root, config);
        assertEquals(new Preference(false, true, true), store.read(id));
        store.write(id, new Preference(false, false, true));
        assertFalse(store.read(id).self());
    }

    @Test void persistsJsonAndSqlite() throws Exception {
        var id = UUID.randomUUID();
        var config = new YamlConfiguration();
        assertNull(Storage.create(root, config));
        for (var type : new String[]{"json", "sqlite"}) {
            config.set("storage.type", type);
            var backend = Storage.create(root, config);
            assertEquals(Preference.DEFAULT, backend.read(id));
            var value = new Preference(false, true, false);
            backend.write(id, value);
            assertEquals(value, Storage.create(root, config).read(id));
            backend.write(id, Preference.DEFAULT);
            assertEquals(Preference.DEFAULT, Storage.create(root, config).read(id));
            assertEquals(Preference.DEFAULT, backend.read(UUID.randomUUID()));
        }
        assertTrue(Files.isRegularFile(root.resolve("player_settings/" + id + ".json")));
        assertTrue(Files.isRegularFile(root.resolve("player_settings.db")));
    }

    @Test void languageKeysMatch() throws Exception {
        var zh = YamlConfiguration.loadConfiguration(new java.io.InputStreamReader(
                getClass().getResourceAsStream("/lang/zh_cn.yml"), java.nio.charset.StandardCharsets.UTF_8));
        var en = YamlConfiguration.loadConfiguration(new java.io.InputStreamReader(
                getClass().getResourceAsStream("/lang/en_us.yml"), java.nio.charset.StandardCharsets.UTF_8));
        assertEquals(zh.getKeys(false), en.getKeys(false));
        assertTrue(zh.getString("usage").contains("mode fancy") || zh.getString("usage").contains("mode <fancy"));
        var config = YamlConfiguration.loadConfiguration(new java.io.InputStreamReader(
                getClass().getResourceAsStream("/config.yml"), java.nio.charset.StandardCharsets.UTF_8));
        assertEquals(1, config.getInt("config-version"));
        assertEquals("zh_cn", config.getString("lang"));
    }
}
