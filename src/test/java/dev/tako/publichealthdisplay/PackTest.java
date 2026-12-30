package dev.tako.publichealthdisplay;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import java.util.zip.ZipEntry;

import static org.junit.jupiter.api.Assertions.*;
import static dev.tako.publichealthdisplay.Hearts.*;

class PackTest {
    @TempDir Path root;

    private Path template() throws IOException {
        Path jar = root.resolve("template.jar");
        Path resources = Path.of(java.net.URI.create(getClass().getResource("/resourcepack/pack.mcmeta").toExternalForm())).getParent();
        try (var zip = new ZipOutputStream(Files.newOutputStream(jar)); var files = Files.walk(resources)) {
            for (var path : files.filter(Files::isRegularFile).toList()) {
                zip.putNextEntry(new ZipEntry("resourcepack/" + resources.relativize(path).toString().replace('\\', '/')));
                Files.copy(path, zip);
                zip.closeEntry();
            }
        }
        return jar;
    }

    @Test void rebuildKeepsEditedTexturesAndCustomFiles() throws Exception {
        var jar = template();
        var output = PackFiles.prepare(root, jar);
        assertEquals(root.resolve("output/output.zip"), output);
        var icon = root.resolve("resourcepack/assets/publichealth/textures/font/display/full.png");
        var image = ImageIO.read(icon.toFile());
        image.setRGB(4, 4, 0xff123456);
        ImageIO.write(image, "png", icon.toFile());
        Files.writeString(root.resolve("resourcepack/custom.txt"), "test");
        PackFiles.prepare(root, jar);
        try (var zip = new ZipFile(output.toFile())) {
            assertNotNull(zip.getEntry("pack.mcmeta"));
            assertNotNull(zip.getEntry("custom.txt"));
            assertEquals(0xff123456, ImageIO.read(zip.getInputStream(zip.getEntry(
                    "assets/publichealth/textures/font/display/full.png"))).getRGB(4, 4));
            assertEquals(321, zip.stream().filter(e -> e.getName().endsWith(".png")).count());
        }
        assertEquals(0xff123456, ImageIO.read(icon.toFile()).getRGB(4, 4));
    }

    @Test void previousPackKeepsItsEditedFilesAndGetsMetricGlyphs() throws Exception {
        var jar = template();
        Path folder = root.resolve("resourcepack");
        Path font = folder.resolve("assets/publichealth/font/tag.json");
        Files.createDirectories(font.getParent());
        String custom = "{\"providers\":[{\"type\":\"space\",\"advances\":{\"a\":7}}]}";
        Files.writeString(font, custom);
        Path texture = folder.resolve("assets/publichealth/textures/font/above/food_full.png");
        Files.createDirectories(texture.getParent());
        var image = new java.awt.image.BufferedImage(9, 96, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        image.setRGB(3, 4, 0xffccddee);
        ImageIO.write(image, "png", texture.toFile());
        var output = PackFiles.prepare(root, jar);
        assertEquals(custom, Files.readString(font));
        assertEquals(0xffccddee, ImageIO.read(texture.toFile()).getRGB(3, 4));
        try (var zip = new ZipFile(output.toFile())) {
            var definition = new String(zip.getInputStream(zip.getEntry("assets/publichealth/font/tag.json"))
                    .readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(definition.contains("armor_full.png"));
            assertTrue(definition.contains("food_full_saturation_4.png"));
            assertTrue(definition.contains("\"a\":7"));
            assertNotNull(zip.getEntry("assets/publichealth/textures/font/display/food_empty.png"));
        }
    }

    @Test void glyphsAreIndependentAndFitTheNameBackground() throws Exception {
        var output = PackFiles.prepare(root, template());
        try (var zip = new ZipFile(output.toFile())) {
            for (var fontName : List.of("tag", "hearts")) {
                var font = JsonParser.parseString(new String(zip.getInputStream(zip.getEntry("assets/publichealth/font/"
                        + fontName + ".json")).readAllBytes(), StandardCharsets.UTF_8));
                var providers = font.getAsJsonObject().getAsJsonArray("providers");
                var advances = new HashMap<Integer, Integer>();
                var heights = new HashMap<Integer, Integer>();
                var sprites = new HashSet<String>();
                providers.get(0).getAsJsonObject().getAsJsonObject("advances").entrySet()
                        .forEach(e -> advances.put(e.getKey().codePointAt(0), e.getValue().getAsInt()));
                for (int i = 1; i < providers.size(); i++) {
                    var provider = providers.get(i).getAsJsonObject();
                    String texture = provider.get("file").getAsString().replace("publichealth:", "assets/publichealth/textures/");
                    assertNotNull(zip.getEntry(texture));
                    int ascent = provider.get("ascent").getAsInt();
                    int height = provider.get("height").getAsInt();
                    assertTrue(ascent <= height);
                    if (sprites.add(texture)) {
                        var image = ImageIO.read(zip.getInputStream(zip.getEntry(texture)));
                        assertEquals(9, image.getWidth());
                        assertEquals(height, image.getHeight());
                    }
                    String glyph = provider.getAsJsonArray("chars").get(0).getAsString();
                    assertEquals(1, glyph.codePointCount(0, glyph.length()));
                    assertNull(advances.put(glyph.codePointAt(0), 10));
                    heights.put(glyph.codePointAt(0), ascent);
                }
                assertEquals(fontName.equals("tag") ? 214 : 107, sprites.size());
                var full = frame(new State(20, 20, 0, Kind.RED, false), 4, 0, false);
                var hud = new Hud(true, true, true, true, true, true).build(full, 15, 6.5f, 13, false, 2);
                if (fontName.equals("hearts")) {
                    var text = ((net.kyori.adventure.text.TextComponent) HeartText.render(hud, true)).content();
                    assertEquals(3, text.lines().count());
                    assertTrue(text.codePoints().filter(c -> c != '\n').allMatch(advances::containsKey));
                    assertEquals(3160, heights.size());
                    continue;
                }
                String upper = TagText.above(hud, 87).getString();
                String lower = TagText.below(hud, true).format(0).getString();
                assertEquals(30, upper.codePoints().filter(heights::containsKey).count());
                assertEquals(30, lower.codePoints().filter(heights::containsKey).count());
                assertEquals(0, upper.codePoints().map(advances::get).sum());
                assertEquals(77, lower.codePoints().map(advances::get).sum());
                for (int hp : new int[]{5, 20, 40, 57, 160}) {
                    var bar = frame(new State(hp, hp, 0, Kind.ICE, false), 4, 0, false);
                    for (int nameWidth : new int[]{18, 30, 40, 81, 120}) {
                        String above = TagText.above(bar, nameWidth).getString();
                        String below = TagText.below(bar, true).format(0).getString();
                        int cursor = 0;
                        for (char glyph : above.toCharArray()) {
                            cursor += advances.get((int) glyph);
                            if (nameWidth >= 82) assertTrue(cursor >= 0 && cursor <= nameWidth);
                        }
                        assertEquals(0, cursor);
                        assertEquals(Math.min(10, bar.icons().size()), above.chars()
                                .filter(c -> heights.containsKey(c) && heights.get(c) == 20).count());
                        assertEquals(8 * Math.min(10, bar.icons().size()) - 3, below.chars().map(c -> advances.get(c)).sum());
                        assertEquals(bar.icons().size(), above.chars().filter(c -> heights.containsKey(c)).count());
                        assertEquals(bar.icons().size(), below.chars().filter(c -> heights.containsKey(c)).count());
                    }
                }
            }
        }
    }
}
