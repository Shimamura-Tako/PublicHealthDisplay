package dev.tako.publichealthdisplay;

import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

final class Lang {
    private final YamlConfiguration values;

    Lang(HealthDisplayPlugin plugin) throws IOException {
        String locale = plugin.getConfig().getString("lang", "zh_cn").toLowerCase(Locale.ROOT);
        for (var code : new String[]{"zh_cn", "en_us"}) {
            String file = "lang/" + code + ".yml";
            if (!plugin.getDataFolder().toPath().resolve(file).toFile().exists()) plugin.saveResource(file, false);
        }
        if (!locale.matches("[a-z0-9_-]+")) locale = "zh_cn";
        var selected = plugin.getDataFolder().toPath().resolve("lang/" + locale + ".yml").toFile();
        if (!selected.isFile()) selected = plugin.getDataFolder().toPath().resolve("lang/zh_cn.yml").toFile();
        values = YamlConfiguration.loadConfiguration(selected);
        String fallback = selected.getName().equals("en_us.yml") ? "en_us" : "zh_cn";
        try (var stream = plugin.getResource("lang/" + fallback + ".yml")) {
            values.setDefaults(YamlConfiguration.loadConfiguration(new InputStreamReader(stream, StandardCharsets.UTF_8)));
        }
    }

    String text(String key) { return values.getString(key, key); }

    void send(CommandSender sender, String key) {
        sender.sendMessage(text("prefix") + text(key));
    }
}
