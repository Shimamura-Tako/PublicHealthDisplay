package dev.tako.publichealthdisplay;

import org.bukkit.entity.Player;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Set;
import java.util.UUID;

final class Packs {
    private final String url;
    private final byte[] hash;
    private final UUID id;
    private final String prompt;

    Packs(HealthDisplayPlugin plugin, Lang lang, Path output) throws IOException, NoSuchAlgorithmException {
        var config = plugin.getConfig();
        String configured = config.getString("resource-pack.url", "").strip();
        String checksum = config.getString("resource-pack.sha1", "").strip();
        byte[] digest = null;
        try {
            if (!configured.isEmpty()) {
                URI uri = URI.create(configured);
                if (uri.getHost() == null || !Set.of("http", "https").contains(uri.getScheme())
                        || configured.length() > 32767) throw new IllegalArgumentException();
                digest = checksum.isEmpty() ? MessageDigest.getInstance("SHA-1").digest(Files.readAllBytes(output))
                        : HexFormat.of().parseHex(checksum);
                if (digest.length != 20) throw new IllegalArgumentException();
            }
        } catch (IllegalArgumentException error) {
            plugin.getLogger().warning(lang.text("pack-invalid"));
            configured = "";
        }
        url = configured;
        hash = digest;
        id = hash == null ? null : UUID.nameUUIDFromBytes(hash);
        prompt = lang.text("pack-prompt");
    }

    void offer(Player player) {
        if (!url.isEmpty()) player.addResourcePack(id, url, hash, prompt, false);
    }

    void remove(Player player) {
        if (id != null) player.removeResourcePack(id);
    }

    boolean samePack(Packs other) {
        return other != null && java.util.Objects.equals(id, other.id) && url.equals(other.url);
    }
}
