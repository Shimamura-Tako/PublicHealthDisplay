import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;

/** Run from project root with java tools/BuildPack.java <client-root> <AppleSkin jar> before packaging a changed font. */
public class BuildPack {
    private static final String[] TYPES = {"", "poisoned_", "withered_", "frozen_", "absorbing_"};
    private static final int TILES = 37;

    private static BufferedImage sprite(Path root, String name) throws IOException {
        var image = ImageIO.read(root.resolve(name + ".png").toFile());
        if (image.getWidth() != 9 || image.getHeight() != 9) throw new IOException(name);
        // Minecraft reads PNG samples directly. Java's grayscale ColorSpace would
        // otherwise convert the sample to sRGB, turning #282828 into #6e6e6e.
        if (image.getColorModel().getColorSpace().getType() != java.awt.color.ColorSpace.TYPE_GRAY) return image;
        var raw = new BufferedImage(9, 9, BufferedImage.TYPE_INT_ARGB);
        var raster = image.getRaster();
        for (int y = 0; y < 9; y++) {
            for (int x = 0; x < 9; x++) {
                int gray = raster.getSample(x, y, 0);
                int alpha = image.getColorModel().hasAlpha() ? raster.getSample(x, y, 1) : 255;
                raw.setRGB(x, y, (alpha << 24) | gray * 0x010101);
            }
        }
        return raw;
    }

    // Precompose layers so a half heart and its container share the same pixel grid.
    private static BufferedImage atlas(Path root) throws IOException {
        var image = new BufferedImage(TILES * 2 * 9, 9, BufferedImage.TYPE_INT_ARGB);
        var graphics = image.createGraphics();
        for (int mode = 0; mode < 2; mode++) {
            String suffix = mode == 1 ? "_hardcore" : "";
            for (int tile = 0; tile < TILES; tile++) {
                int x = (mode * TILES + tile) * 9;
                boolean flash = tile >= 11;
                graphics.drawImage(sprite(root, "container" + suffix + (flash ? "_blinking" : "")), x, 0, null);
                if (tile == 0 || tile == 11) continue;
                int index = tile < 22 ? (tile - 1) % 11 : tile < 27 ? (tile - 22) * 2 + 1 : tile - 27;
                String type = TYPES[index / 2] + (mode == 1 ? "hardcore_" : "");
                if (tile >= 11 && tile < 27) {
                    String old = tile < 22 && index % 2 == 1 ? "half" : "full";
                    graphics.drawImage(sprite(root, type + old + "_blinking"), x, 0, null);
                }
                if (tile < 11 || tile >= 22) {
                    graphics.drawImage(sprite(root, type + (index % 2 == 1 ? "half" : "full")), x, 0, null);
                }
            }
        }
        graphics.dispose();
        return image;
    }

    // BELOW_NAME uses the world's lightmap. Compensate only the colored pixels
    // in its own atlas, keeping the neutral outline, empty slots and alpha intact.
    private static BufferedImage belowAtlas(BufferedImage atlas) {
        var result = new BufferedImage(atlas.getWidth(), atlas.getHeight(), BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < atlas.getHeight(); y++) {
            for (int x = 0; x < atlas.getWidth(); x++) {
                int argb = atlas.getRGB(x, y);
                int red = argb >>> 16 & 255, green = argb >>> 8 & 255, blue = argb & 255;
                if (red != green || green != blue) {
                    argb = (argb & 0xff000000) | (brighten(red) << 16) | (brighten(green) << 8) | brighten(blue);
                }
                result.setRGB(x, y, argb);
            }
        }
        return result;
    }

    private static int brighten(int channel) {
        return Math.min(255, Math.round(channel * 1.10f));
    }

    private static String name(int id) {
        int tile = id % TILES;
        String prefix = id >= TILES ? "hardcore_" : "";
        if (tile == 0 || tile == 11) return prefix + (tile == 0 ? "empty" : "empty_blinking");
        int index = tile < 22 ? (tile - 1) % 11 : tile < 27 ? (tile - 22) * 2 + 1 : tile - 27;
        String type = TYPES[index / 2];
        String fill = index % 2 == 0 ? "full" : "half";
        String state = tile < 11 ? "" : tile < 22 ? "_blinking" : tile < 27 ? "_lost_half" : "_flash";
        return prefix + type + fill + state;
    }

    private static void providers(StringBuilder json, String folder, int base, int height) {
        for (int offset = -1; offset <= 2; offset++) {
            for (int row = 0; row < 8; row++) {
                int ascent = switch (folder) {
                    case "above" -> 20 + offset + row * 10;
                    case "below" -> 7 + offset - row * 10;
                    default -> 7 + offset - row;
                };
                for (int tile = 0; tile < TILES * 2; tile++) {
                    char glyph = (char)(base + ((offset + 1) * 8 + row) * 80 + tile);
                    json.append(",\n    {\"type\":\"bitmap\",\"file\":\"publichealth:font/")
                        .append(folder).append('/').append(name(tile)).append(".png\",\"height\":")
                        .append(height).append(",\"ascent\":").append(ascent)
                        .append(",\"chars\":[\"").append(glyph).append("\"]}");
                }
            }
        }
    }

    private static String metricName(int tile) {
        String[] fill = {"empty", "half", "full"};
        if (tile < 3) return "armor_" + fill[tile];
        int offset = tile - 3;
        String base = "food_" + fill[offset / 5 % 3] + (offset >= 15 ? "_hunger" : "");
        return base + (offset % 5 == 0 ? "" : "_saturation_" + offset % 5);
    }

    private static void metrics(StringBuilder json, String folder, int layer, int height) {
        for (int offset = -1; offset <= 1; offset++) {
            for (int row = 0; row < 8; row++) {
                int ascent = switch (folder) {
                    case "above" -> 20 + offset + row * 10;
                    case "below" -> 7 + offset - row * 10;
                    default -> 7 + offset - row;
                };
                for (int tile = 0; tile < 33; tile++) {
                    int glyph = 0xf0000 + layer * 1000 + ((offset + 1) * 8 + row) * 33 + tile;
                    json.append(",\n    {\"type\":\"bitmap\",\"file\":\"publichealth:font/")
                            .append(folder).append('/').append(metricName(tile)).append(".png\",\"height\":")
                            .append(height).append(",\"ascent\":").append(ascent)
                            .append(",\"chars\":[\"").appendCodePoint(glyph).append("\"]}");
                }
            }
        }
    }

    private static void makeMetrics(Path hud, Path textures, Path appleSkin) throws IOException {
        BufferedImage source;
        try (var jar = new java.util.zip.ZipFile(appleSkin.toFile())) {
            var entry = jar.getEntry("assets/appleskin/textures/icons.png");
            if (entry == null) throw new IOException("AppleSkin icons.png");
            try (var stream = jar.getInputStream(entry)) { source = ImageIO.read(stream); }
        }
        for (int tile = 0; tile < 33; tile++) {
            String name = metricName(tile);
            String base = name.split("_saturation_")[0];
            var icon = new BufferedImage(9, 9, BufferedImage.TYPE_INT_ARGB);
            var g = icon.createGraphics();
            if (tile >= 3) g.drawImage(sprite(hud, tile >= 18 ? "food_empty_hunger" : "food_empty"), 0, 0, null);
            g.drawImage(sprite(hud, base), 0, 0, null);
            int saturation = tile < 3 ? 0 : (tile - 3) % 5;
            if (saturation > 0) g.drawImage(source.getSubimage((saturation - 1) * 9, 0, 9, 9), 0, 0, null);
            g.dispose();
            var raised = new BufferedImage(9, 96, BufferedImage.TYPE_INT_ARGB);
            var graphics = raised.createGraphics();
            graphics.drawImage(icon, 0, 0, null);
            graphics.dispose();
            ImageIO.write(icon, "png", textures.resolve("display").resolve(name + ".png").toFile());
            ImageIO.write(raised, "png", textures.resolve("above").resolve(name + ".png").toFile());
            ImageIO.write(belowAtlas(icon), "png", textures.resolve("below").resolve(name + ".png").toFile());
        }
    }

    private static void makeFont(Path root) throws IOException {
        var hearts = new StringBuilder("{\"providers\":[{\"type\":\"space\",\"advances\":{\"\\ue0ff\":-2,\"\\ue0fe\":8}}");
        providers(hearts, "display", 0xe100, 9);
        metrics(hearts, "display", 0, 9);
        Files.writeString(root.resolve("hearts.json"), hearts.append("\n]}"));
        var tag = new StringBuilder("{\"providers\":[{\"type\":\"space\",\"advances\":{");
        for (int i = -256; i <= 256; i++) {
            if (i != -256) tag.append(',');
            tag.append('"').append((char)(0xe100 + i)).append("\":").append(i);
        }
        tag.append("}}");
        providers(tag, "above", 0xe300, 96);
        providers(tag, "below", 0xed00, 9);
        metrics(tag, "above", 1, 96);
        metrics(tag, "below", 2, 9);
        Files.writeString(root.resolve("tag.json"), tag.append("\n]}"));
    }

    public static void main(String[] args) throws IOException {
        Path root = Path.of(args[0]).resolve("assets/minecraft/textures/gui/sprites/hud/heart");
        Path pack = Path.of("resourcepack");
        Path assets = pack.resolve("assets/publichealth");
        Path textures = assets.resolve("textures/font");
        for (var folder : new String[]{"display", "above", "below"}) Files.createDirectories(textures.resolve(folder));
        Files.createDirectories(assets.resolve("font"));
        var atlas = atlas(root);
        var below = belowAtlas(atlas);
        for (int tile = 0; tile < TILES * 2; tile++) {
            var icon = atlas.getSubimage(tile * 9, 0, 9, 9);
            var padded = new BufferedImage(9, 96, BufferedImage.TYPE_INT_ARGB);
            var graphics = padded.createGraphics();
            graphics.drawImage(icon, 0, 0, null);
            graphics.dispose();
            var file = name(tile) + ".png";
            ImageIO.write(icon, "png", textures.resolve("display").resolve(file).toFile());
            ImageIO.write(padded, "png", textures.resolve("above").resolve(file).toFile());
            ImageIO.write(below.getSubimage(tile * 9, 0, 9, 9), "png", textures.resolve("below").resolve(file).toFile());
        }
        makeMetrics(root.getParent(), textures, Path.of(args[1]));
        makeFont(assets.resolve("font"));
        Files.writeString(pack.resolve("pack.mcmeta"), """
            {"pack":{"description":"PublicHealthDisplay","pack_format":32,"supported_formats":[32,75],"min_format":[32,0],"max_format":[75,0]}}
            """);
    }
}
