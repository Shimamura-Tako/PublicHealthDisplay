package dev.tako.publichealthdisplay;

import java.io.IOException;
import java.nio.file.*;
import java.util.jar.JarFile;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

final class PackFiles {
    private static final String PREFIX = "resourcepack/";

    static Path prepare(Path root, Path pluginJar) throws IOException {
        Path folder = root.resolve("resourcepack");
        if (Files.notExists(folder)) extract(folder, pluginJar);
        else addMissingMetrics(folder, pluginJar);
        Path output = root.resolve("output");
        Files.createDirectories(output);
        Path file = output.resolve("output.zip");
        Path temporary = Files.createTempFile(output, "pack", ".tmp");
        try {
            try (var zip = new ZipOutputStream(Files.newOutputStream(temporary));
                 var paths = Files.walk(folder)) {
                for (Path path : paths.filter(p -> Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS)).sorted().toList()) {
                    var entry = new ZipEntry(folder.relativize(path).toString().replace('\\', '/'));
                    entry.setTime(0);
                    zip.putNextEntry(entry);
                    if (entry.getName().equals("assets/publichealth/font/tag.json") ||
                            entry.getName().equals("assets/publichealth/font/hearts.json")) {
                        writeFont(path, entry.getName(), pluginJar, zip);
                    } else {
                        Files.copy(path, zip);
                    }
                    zip.closeEntry();
                }
            }
            Storage.replace(temporary, file);
        } finally {
            Files.deleteIfExists(temporary);
        }
        return file;
    }

    // Existing installations keep their own PNGs and font definitions. Add
    // missing metric images only, and merge older font mappings in the output.
    private static void addMissingMetrics(Path folder, Path pluginJar) throws IOException {
        try (var jar = new JarFile(pluginJar.toFile())) {
            for (var entry : jar.stream().filter(e -> e.getName().startsWith(PREFIX + "assets/publichealth/textures/font/")
                    && e.getName().matches(".*/(food|armor)_[a-z0-9_]+\\.png")).toList()) {
                Path file = folder.resolve(entry.getName().substring(PREFIX.length()));
                if (Files.exists(file)) continue;
                Files.createDirectories(file.getParent());
                try (var input = jar.getInputStream(entry)) {
                    Files.copy(input, file);
                }
            }
        }
    }

    private static void writeFont(Path file, String path, Path pluginJar, ZipOutputStream zip) throws IOException {
        String original = Files.readString(file);
        if (original.contains("publichealth:font/above/armor_empty.png") ||
                original.contains("publichealth:font/display/armor_empty.png")) {
            zip.write(original.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return;
        }
        var json = com.google.gson.JsonParser.parseString(original).getAsJsonObject();
        var providers = json.getAsJsonArray("providers");
        try (var jar = new JarFile(pluginJar.toFile());
             var stream = jar.getInputStream(jar.getJarEntry(PREFIX + path));
             var reader = new java.io.InputStreamReader(stream, java.nio.charset.StandardCharsets.UTF_8)) {
            var template = com.google.gson.JsonParser.parseReader(reader).getAsJsonObject().getAsJsonArray("providers");
            for (var entry : template) {
                var provider = entry.getAsJsonObject();
                if (!provider.has("file")) continue;
                String name = provider.get("file").getAsString();
                if (name.contains("/food_") || name.contains("/armor_")) providers.add(entry);
            }
        }
        zip.write(json.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private static void extract(Path folder, Path pluginJar) throws IOException {
        Path temporary = Files.createTempDirectory(folder.getParent(), "resourcepack-");
        try (var jar = new JarFile(pluginJar.toFile())) {
            for (var entry : jar.stream().filter(e -> e.getName().startsWith(PREFIX) && !e.isDirectory()).toList()) {
                Path file = temporary.resolve(entry.getName().substring(PREFIX.length())).normalize();
                if (!file.startsWith(temporary)) throw new IOException(entry.getName());
                Files.createDirectories(file.getParent());
                try (var source = jar.getInputStream(entry)) {
                    Files.copy(source, file);
                }
            }
            if (!Files.isRegularFile(temporary.resolve("pack.mcmeta"))) throw new IOException("pack.mcmeta");
            Files.move(temporary, folder);
        } finally {
            if (Files.exists(temporary)) {
                try (var paths = Files.walk(temporary)) {
                    for (Path path : paths.sorted(java.util.Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
                }
            }
        }
    }
}
