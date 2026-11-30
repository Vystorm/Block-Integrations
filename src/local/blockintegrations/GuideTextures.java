package local.blockintegrations;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import javax.imageio.ImageIO;
import org.bukkit.Material;

/**
 * Real block textures for the guide pictures (2.52.1): the top, left (south) and right (east) face texture of every
 * block the pictures use, read from a {@code textures.zip} (a client jar's {@code assets/minecraft/blockstates},
 * {@code models/block} and {@code textures/block}, as Vystorm Snapshot writes it). Nothing of Mojang's is shipped with the
 * plugin; without such a zip the pictures stay flat-coloured.
 *
 * <p>The face textures come from the block's first blockstate variant and its model chain ({@code parent}, {@code #ref}
 * keys). Blocks whose model names only a particle texture (chests, heads: drawn by the game's entity renderer) get no
 * faces and keep their flat colour. Animated textures use their first frame. Pure apart from PNG decoding.
 */
final class GuideTextures {
    private static final String STATES = "assets/minecraft/blockstates/", MODELS = "assets/minecraft/models/", TEXTURES = "assets/minecraft/textures/";
    /** Texture keys tried per face, first found wins. */
    static final List<String> TOP = List.of("content", "up", "top", "end", "platform", "all", "texture", "round", "particle"),
            LEFT = List.of("front", "north", "south", "side", "all", "texture", "particle"),
            RIGHT = List.of("east", "side", "all", "texture", "particle");

    /** One square texture (first animation frame), ARGB, row by row; {@code size} pixels per side. */
    record Texture(int size, int[] argb) {
        /** The texel at block coordinates {@code u}, {@code v} in 1/16 block (0..16, v down). */
        int at(double u, double v) {
            int x = (int) Math.floor(u * size / 16.0), y = (int) Math.floor(v * size / 16.0);
            x = Math.max(0, Math.min(size - 1, x));
            y = Math.max(0, Math.min(size - 1, y));
            return argb[y * size + x];
        }
    }

    /** The three visible faces of a block in the isometric picture. */
    record Faces(Texture top, Texture left, Texture right) {
    }

    private final Map<Material, Faces> faces;
    private final String hash;

    GuideTextures(Map<Material, Faces> faces, String hash) {
        this.faces = Map.copyOf(faces);
        this.hash = hash;
    }

    /** Faces of a block, or null when it has none (the picture keeps its flat colour). */
    Faces of(Material material) {
        return faces.get(material);
    }

    /** SHA-1 of the source zip: rendered pictures are cached per texture set. */
    String hash() {
        return hash;
    }

    int size() {
        return faces.size();
    }

    /** Reads the faces of {@code materials} from a zip file. */
    static GuideTextures load(Path zip, Collection<Material> materials, String hash) throws IOException {
        try (ZipFile file = new ZipFile(zip.toFile())) {
            return load(name -> {
                ZipEntry entry = file.getEntry(name);
                if (entry == null || entry.isDirectory() || entry.getSize() > 4 * 1024 * 1024) return null;
                try (InputStream in = file.getInputStream(entry)) {
                    return in.readNBytes(4 * 1024 * 1024);
                } catch (IOException unreadable) {
                    return null;
                }
            }, materials, hash);
        }
    }

    /** Reads the faces of {@code materials}; {@code entries} answers a path in the zip with its bytes or null. */
    static GuideTextures load(Function<String, byte[]> entries, Collection<Material> materials, String hash) {
        Map<Material, Faces> out = new LinkedHashMap<>();
        Map<String, Texture> decoded = new HashMap<>();
        for (Material material : materials) {
            try {
                Map<String, String> textures = textures(entries, material.name().toLowerCase(Locale.ROOT));
                if (textures == null) continue;
                Texture top = pick(entries, decoded, textures, TOP), left = pick(entries, decoded, textures, LEFT),
                        right = pick(entries, decoded, textures, RIGHT);
                if (top != null && left != null && right != null) out.put(material, new Faces(top, left, right));
            } catch (RuntimeException broken) {
                // one broken model or picture: that block keeps its flat colour
            }
        }
        return new GuideTextures(out, hash);
    }

    private static Texture pick(Function<String, byte[]> entries, Map<String, Texture> decoded, Map<String, String> textures, List<String> keys) {
        for (String key : keys) {
            String path = textures.get(key);
            if (path == null) continue;
            Texture texture = decoded.computeIfAbsent(path, p -> texture(entries.apply(TEXTURES + p + ".png")));
            if (texture != null) return texture;
        }
        return null;
    }

    /**
     * The resolved texture keys of a block's model ({@code key -> "block/stone"}), or null when the block has no
     * blockstate, no model, or only a particle texture.
     */
    static Map<String, String> textures(Function<String, byte[]> entries, String block) {
        JsonObject state = json(entries.apply(STATES + block + ".json"));
        if (state == null) return null;
        String model = model(state);
        if (model == null) return null;
        Map<String, String> raw = new HashMap<>();
        for (int depth = 0; model != null && depth < 16; depth++) {
            String path = strip(model);
            if (path.startsWith("builtin/")) break;
            JsonObject json = json(entries.apply(MODELS + path + ".json"));
            if (json == null) break;
            JsonObject textures = json.has("textures") && json.get("textures").isJsonObject() ? json.getAsJsonObject("textures") : null;
            if (textures != null)
                for (Map.Entry<String, JsonElement> e : textures.entrySet())
                    if (e.getValue().isJsonPrimitive()) raw.putIfAbsent(e.getKey(), e.getValue().getAsString());
            model = json.has("parent") && json.get("parent").isJsonPrimitive() ? json.get("parent").getAsString() : null;
        }
        Map<String, String> resolved = new HashMap<>();
        for (String key : raw.keySet()) {
            String value = raw.get(key);
            for (int hops = 0; value != null && value.startsWith("#") && hops < 16; hops++) value = raw.get(value.substring(1));
            if (value == null || value.startsWith("#")) continue;
            String path = strip(value);
            if (path.startsWith("block/")) resolved.put(key, path);
        }
        if (resolved.isEmpty() || resolved.keySet().equals(java.util.Set.of("particle"))) return null;
        return resolved;
    }

    /** The model of the first variant (the "" variant first), or of the first multipart part. */
    private static String model(JsonObject state) {
        JsonElement chosen = null;
        if (state.has("variants") && state.get("variants").isJsonObject()) {
            JsonObject variants = state.getAsJsonObject("variants");
            chosen = variants.has("") ? variants.get("") : variants.entrySet().stream().findFirst().map(Map.Entry::getValue).orElse(null);
        } else if (state.has("multipart") && state.get("multipart").isJsonArray() && !state.getAsJsonArray("multipart").isEmpty()) {
            JsonElement part = state.getAsJsonArray("multipart").get(0);
            chosen = part.isJsonObject() ? part.getAsJsonObject().get("apply") : null;
        }
        if (chosen != null && chosen.isJsonArray()) chosen = chosen.getAsJsonArray().isEmpty() ? null : chosen.getAsJsonArray().get(0);
        if (chosen == null || !chosen.isJsonObject()) return null;
        JsonElement model = chosen.getAsJsonObject().get("model");
        return model != null && model.isJsonPrimitive() ? model.getAsString() : null;
    }

    private static String strip(String id) {
        return id.startsWith("minecraft:") ? id.substring("minecraft:".length()) : id;
    }

    private static JsonObject json(byte[] bytes) {
        if (bytes == null) return null;
        try {
            JsonElement element = JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8));
            return element.isJsonObject() ? element.getAsJsonObject() : null;
        } catch (RuntimeException broken) {
            return null;
        }
    }

    /** A PNG as a square texture: the first frame of an animated (tall) texture. Null when it is no usable picture. */
    static Texture texture(byte[] png) {
        if (png == null) return null;
        try {
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(png));
            if (image == null) return null;
            int size = image.getWidth();
            if (size <= 0 || size > 512 || image.getHeight() < size) return null;
            int[] argb = new int[size * size];
            java.awt.image.ColorModel model = image.getColorModel();
            if (!(model instanceof java.awt.image.IndexColorModel) && model.getColorSpace().getType() == java.awt.color.ColorSpace.TYPE_GRAY) {
                // getRGB runs grey PNGs through a colour conversion that brightens them (stone came out #b9b9b9): read the samples
                java.awt.image.Raster raster = image.getRaster();
                int bands = raster.getNumBands(), max = (1 << model.getComponentSize(0)) - 1;
                for (int y = 0; y < size; y++) for (int x = 0; x < size; x++) {
                    int grey = raster.getSample(x, y, 0) * 255 / max;
                    int alpha = bands > 1 ? raster.getSample(x, y, 1) * 255 / ((1 << model.getComponentSize(1)) - 1) : 255;
                    argb[y * size + x] = alpha << 24 | grey << 16 | grey << 8 | grey;
                }
            } else {
                image.getRGB(0, 0, size, size, argb, 0, size);
            }
            return new Texture(size, argb);
        } catch (IOException | RuntimeException broken) {
            return null;
        }
    }
}
