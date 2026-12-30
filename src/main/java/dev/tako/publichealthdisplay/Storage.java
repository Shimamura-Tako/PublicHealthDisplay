package dev.tako.publichealthdisplay;

import com.google.gson.Gson;
import org.bukkit.configuration.file.FileConfiguration;

import java.io.IOException;
import java.nio.file.*;
import java.sql.*;
import java.util.Locale;
import java.util.UUID;

interface Storage {
    Preference read(UUID id) throws Exception;
    void write(UUID id, Preference value) throws Exception;

    static Storage create(Path root, FileConfiguration config) {
        var defaults = Preference.defaults(config.getString("default-mode", "fancy"));
        return switch (config.getString("storage.type", "pdc").toLowerCase(Locale.ROOT)) {
            case "pdc" -> null;
            case "json" -> new Json(root.resolve("player_settings"), defaults);
            case "sqlite" -> new Jdbc("jdbc:sqlite:" + root.resolve("player_settings.db").toAbsolutePath(), "", "", false, defaults);
            case "mysql" -> {
                String host = config.getString("storage.mysql.host", "localhost");
                int port = config.getInt("storage.mysql.port", 3306);
                String database = config.getString("storage.mysql.database", "publichealthdisplay");
                if (!host.matches("[a-zA-Z0-9_.-]+") || port < 1 || port > 65535 || !database.matches("[a-zA-Z0-9_-]+")) {
                    throw new IllegalArgumentException("storage.mysql");
                }
                yield new Jdbc("jdbc:mysql://" + host + ":" + port + "/" + database
                        + "?connectTimeout=5000&socketTimeout=5000",
                        config.getString("storage.mysql.username", "root"), config.getString("storage.mysql.password", ""), true, defaults);
            }
            default -> throw new IllegalArgumentException("storage.type");
        };
    }

    record Json(Path directory, Preference defaults) implements Storage {
        private static final Gson GSON = new Gson();
        private Path file(UUID id) { return directory.resolve(id + ".json"); }

        @Override public Preference read(UUID id) throws IOException {
            Files.createDirectories(directory);
            if (Files.notExists(file(id))) return defaults;
            var object = com.google.gson.JsonParser.parseString(Files.readString(file(id))).getAsJsonObject();
            return new Preference(object.has("fancy") ? object.get("fancy").getAsBoolean() : defaults.fancy(),
                    !object.has("shareHealth") || object.get("shareHealth").getAsBoolean(),
                    !object.has("others") || object.get("others").getAsBoolean());
        }

        @Override public void write(UUID id, Preference value) throws IOException {
            Files.createDirectories(directory);
            Path temporary = Files.createTempFile(directory, id.toString(), ".tmp");
            try {
                var data = new com.google.gson.JsonObject();
                data.addProperty("fancy", value.fancy());
                data.addProperty("shareHealth", value.self());
                data.addProperty("others", value.others());
                Files.writeString(temporary, GSON.toJson(data));
                replace(temporary, file(id));
            } finally {
                Files.deleteIfExists(temporary);
            }
        }
    }

    static void replace(Path temporary, Path output) throws IOException {
        try {
            Files.move(temporary, output, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(temporary, output, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    final class Jdbc implements Storage {
        private final String url, username, password;
        private final boolean mysql;
        private final Preference defaults;
        private boolean legacy;
        private boolean initialized;

        Jdbc(String url, String username, String password, boolean mysql, Preference defaults) {
            this.url = url;
            this.username = username;
            this.password = password;
            this.mysql = mysql;
            this.defaults = defaults;
        }

        private Connection connect() throws SQLException, ClassNotFoundException {
            Class.forName(mysql ? "com.mysql.cj.jdbc.Driver" : "org.sqlite.JDBC");
            Connection connection = mysql ? DriverManager.getConnection(url, username, password) : DriverManager.getConnection(url);
            if (!initialized) {
                try (var statement = connection.createStatement()) {
                    statement.executeUpdate("CREATE TABLE IF NOT EXISTS phd_player_settings ("
                            + "uuid VARCHAR(36) PRIMARY KEY, fancy BOOLEAN NOT NULL, share_health BOOLEAN NOT NULL, show_others BOOLEAN NOT NULL)");
                    boolean hasShare = false;
                    try (var columns = statement.executeQuery("SELECT * FROM phd_player_settings WHERE 1 = 0")) {
                        var meta = columns.getMetaData();
                        for (int i = 1; i <= meta.getColumnCount(); i++) {
                            String name = meta.getColumnName(i);
                            if (name.equalsIgnoreCase("share_health")) hasShare = true;
                            if (name.equalsIgnoreCase("show_self")) legacy = true;
                        }
                    }
                    if (!hasShare) {
                        statement.executeUpdate("ALTER TABLE phd_player_settings ADD COLUMN share_health BOOLEAN NOT NULL DEFAULT TRUE");
                    }
                    initialized = true;
                } catch (SQLException e) {
                    connection.close();
                    throw e;
                }
            }
            return connection;
        }

        @Override public Preference read(UUID id) throws Exception {
            try (var connection = connect(); var query = connection.prepareStatement(
                    "SELECT fancy, share_health, show_others FROM phd_player_settings WHERE uuid = ?")) {
                query.setString(1, id.toString());
                try (var result = query.executeQuery()) {
                    return result.next() ? new Preference(result.getBoolean(1), result.getBoolean(2), result.getBoolean(3))
                            : defaults;
                }
            }
        }

        @Override public void write(UUID id, Preference value) throws Exception {
            try (var connection = connect()) {
                // Older tables require the retired local-view flag on insert.
                String columns = legacy ? ", show_self) VALUES (?, ?, ?, ?, FALSE) " : ") VALUES (?, ?, ?, ?) ";
                String sql = "INSERT INTO phd_player_settings (uuid, fancy, share_health, show_others" + columns
                    + (mysql ? "ON DUPLICATE KEY UPDATE " : "ON CONFLICT(uuid) DO UPDATE SET ")
                    + "fancy = ?, share_health = ?, show_others = ?";
                try (var statement = connection.prepareStatement(sql)) {
                    statement.setString(1, id.toString());
                    for (int i : new int[]{2, 5}) {
                        statement.setBoolean(i, value.fancy());
                        statement.setBoolean(i + 1, value.self());
                        statement.setBoolean(i + 2, value.others());
                    }
                    statement.executeUpdate();
                }
            }
        }
    }
}
