package local.blockintegrations;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import javax.imageio.ImageIO;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Textured guide pictures (2.52.1) with a tiny texture set made in code: no Mojang file is in the repository.
 */
class GuideTexturesTest {
    static final int RED = 0xFFE01010, GREEN = 0xFFC0C0C0, BLUE = 0xFF1030E0, WHITE = 0xFFF0F0F0, YELLOW = 0xFFE0D010;

    /** A square PNG of one colour, or with {@code right} in its right half. */
    static byte[] png(int size, int height, int left, int right) {
        BufferedImage image = new BufferedImage(size, height, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < height; y++) for (int x = 0; x < size; x++) image.setRGB(x, y, x < size / 2 ? left : right);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            ImageIO.write(image, "png", out);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return out.toByteArray();
    }

    static byte[] text(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    /** blockstates, models and textures for: obsidian (cube_all), barrel (cube_bottom_top), chest (particle only), magma (animated). */
    static Map<String, byte[]> pack() {
        Map<String, byte[]> files = new HashMap<>();
        files.put("assets/minecraft/models/block/cube.json", text("{\"textures\":{\"particle\":\"#north\"}}"));
        files.put("assets/minecraft/models/block/cube_all.json", text("{\"parent\":\"block/cube\",\"textures\":{\"up\":\"#all\",\"north\":\"#all\",\"east\":\"#all\",\"south\":\"#all\",\"particle\":\"#all\"}}"));
        files.put("assets/minecraft/models/block/cube_bottom_top.json", text("{\"parent\":\"block/cube\",\"textures\":{\"up\":\"#top\",\"north\":\"#side\",\"east\":\"#side\",\"south\":\"#side\"}}"));
        files.put("assets/minecraft/blockstates/obsidian.json", text("{\"variants\":{\"\":{\"model\":\"minecraft:block/obsidian\"}}}"));
        files.put("assets/minecraft/models/block/obsidian.json", text("{\"parent\":\"minecraft:block/cube_all\",\"textures\":{\"all\":\"minecraft:block/obsidian\"}}"));
        files.put("assets/minecraft/textures/block/obsidian.png", png(16, 16, RED, BLUE));
        files.put("assets/minecraft/blockstates/barrel.json", text("{\"variants\":{\"facing=down,open=false\":{\"model\":\"minecraft:block/barrel\",\"x\":180},\"facing=up,open=false\":{\"model\":\"minecraft:block/barrel\"}}}"));
        files.put("assets/minecraft/models/block/barrel.json", text("{\"parent\":\"minecraft:block/cube_bottom_top\",\"textures\":{\"top\":\"minecraft:block/barrel_top\",\"side\":\"minecraft:block/barrel_side\"}}"));
        files.put("assets/minecraft/textures/block/barrel_top.png", png(16, 16, WHITE, WHITE));
        files.put("assets/minecraft/textures/block/barrel_side.png", png(16, 16, GREEN, GREEN));
        files.put("assets/minecraft/blockstates/chest.json", text("{\"variants\":{\"facing=north\":[{\"model\":\"minecraft:block/chest\"}]}}"));
        files.put("assets/minecraft/models/block/chest.json", text("{\"textures\":{\"particle\":\"minecraft:block/oak_planks\"}}"));
        files.put("assets/minecraft/blockstates/magma_block.json", text("{\"variants\":{\"\":{\"model\":\"minecraft:block/magma_block\"}}}"));
        files.put("assets/minecraft/models/block/magma_block.json", text("{\"parent\":\"minecraft:block/cube_all\",\"textures\":{\"all\":\"minecraft:block/magma\"}}"));
        // animated: 3 frames of 8 x 8, the first yellow
        BufferedImage tall = new BufferedImage(8, 24, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 24; y++) for (int x = 0; x < 8; x++) tall.setRGB(x, y, y < 8 ? YELLOW : RED);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            ImageIO.write(tall, "png", out);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        files.put("assets/minecraft/textures/block/magma.png", out.toByteArray());
        return files;
    }

    static GuideTextures textures() {
        Map<String, byte[]> files = pack();
        return GuideTextures.load(files::get, List.of(Material.OBSIDIAN, Material.BARREL, Material.CHEST, Material.MAGMA_BLOCK, Material.DIAMOND_BLOCK), "test");
    }

    @Test
    void givenModelChainsWhenLoadedThenFacesResolveThroughParentsAndRefs() {
        GuideTextures t = textures();
        GuideTextures.Faces obsidian = t.of(Material.OBSIDIAN), barrel = t.of(Material.BARREL);
        assertNotNull(obsidian);
        assertEquals(RED, obsidian.top().at(2, 8));
        assertEquals(BLUE, obsidian.top().at(14, 8));
        assertEquals(WHITE, barrel.top().at(8, 8), "cube_bottom_top: top from #top");
        assertEquals(GREEN, barrel.left().at(8, 8), "and the sides from #side");
        assertEquals(GREEN, barrel.right().at(8, 8));
    }

    @Test
    void givenParticleOnlyOrMissingBlockWhenLoadedThenNoFaces() {
        GuideTextures t = textures();
        assertNull(t.of(Material.CHEST), "chests are drawn by the entity renderer: flat colour");
        assertNull(t.of(Material.DIAMOND_BLOCK), "not in the zip");
        assertEquals(3, t.size());
    }

    @Test
    void givenAnimatedTextureWhenLoadedThenFirstFrameIsUsed() {
        GuideTextures.Texture magma = textures().of(Material.MAGMA_BLOCK).top();
        assertEquals(8, magma.size());
        assertEquals(YELLOW, magma.at(15.9, 15.9));
    }

    @Test
    void givenTexturedBlockWhenRenderedThenFacesShowTheirTextureLitPerFace() {
        GuideTextures t = textures();
        GuidePictures.Picture picture = new GuidePictures.Picture("t.gif", List.of(new GuidePictures.Item(0, List.of(List.of(new GuidePictures.Cell(0, 0, 0, Material.BARREL))))));
        GuidePictures.View view = GuidePictures.fit(picture);
        byte[] out = GuidePictures.render(picture.items().getFirst().all(), view, 0, 0, GuidePictures.MARGIN, t);
        // centre of the top face (x = z = 8, y = 16) is the white barrel top
        int top = colourAt(out, view, 8, 16, 8);
        assertNear(0xF0F0F0, GuideColors.rgb(top), 40);
        // middle of the left (south) face and of the right (east) face: the grey side, the left lit brighter than the right
        int left = colourAt(out, view, 8, 8, 16 - 1), right = colourAt(out, view, 16 - 1, 8, 8);
        int lg = GuideColors.rgb(left) >> 8 & 255, rg = GuideColors.rgb(right) >> 8 & 255;
        assertTrue(lg > rg, "left " + Integer.toHexString(GuideColors.rgb(left)) + " brighter than right " + Integer.toHexString(GuideColors.rgb(right)));
        assertNear((0xC0 * GuidePictures.LIGHT_LEFT / 256) * 0x010101, GuideColors.rgb(left), 24);
        assertNear((0xC0 * GuidePictures.LIGHT_RIGHT / 256) * 0x010101, GuideColors.rgb(right), 24);
    }

    @Test
    void givenSplitTextureWhenRenderedThenTopFaceUvFollowsTheXAxis() {
        GuideTextures t = textures();
        GuidePictures.Picture picture = new GuidePictures.Picture("t.gif", List.of(new GuidePictures.Item(0, List.of(List.of(new GuidePictures.Cell(0, 0, 0, Material.OBSIDIAN))))));
        GuidePictures.View view = GuidePictures.fit(picture);
        byte[] out = GuidePictures.render(picture.items().getFirst().all(), view, 0, 0, GuidePictures.MARGIN, t);
        // the obsidian texture is red for u < 8 and blue for u >= 8; on the top face u is the block x
        int low = GuideColors.rgb(colourAt(out, view, 3, 16, 8)), high = GuideColors.rgb(colourAt(out, view, 13, 16, 8));
        assertTrue((low >> 16 & 255) > (low & 255), "x = 3 is red: " + Integer.toHexString(low));
        assertTrue((high & 255) > (high >> 16 & 255), "x = 13 is blue: " + Integer.toHexString(high));
        // on the right (east) face u runs from +z to -z: z = 13 is u = 3 (red), z = 3 is u = 13 (blue)
        int nearSouth = GuideColors.rgb(colourAt(out, view, 16 - 1, 8, 13)), nearNorth = GuideColors.rgb(colourAt(out, view, 16 - 1, 8, 3));
        assertTrue((nearSouth >> 16 & 255) > (nearSouth & 255), Integer.toHexString(nearSouth));
        assertTrue((nearNorth & 255) > (nearNorth >> 16 & 255), Integer.toHexString(nearNorth));
    }

    @Test
    void givenNoTexturesWhenRenderedThenFramesEqualTheFlatPictures() {
        GuideTextures none = GuideTextures.load(name -> null, GuideTextureSource.materials(), "none");
        for (GuidePictures.Picture picture : List.of(GuidePictures.all().get(0), GuidePictures.all().get(16))) {
            List<GuidePictures.Frame> flat = GuidePictures.frames(picture), textured = GuidePictures.frames(picture, none);
            assertEquals(flat.size(), textured.size());
            for (int i = 0; i < flat.size(); i++) assertArrayEquals(flat.get(i).pixels(), textured.get(i).pixels());
        }
    }

    @Test
    void givenUniformColourWhenDitheredThenOnlyPaletteNeighboursAndNoSpillIntoUnmarkedPixels() {
        int w = 32, h = 8;
        int[] rgb = new int[w * h];
        byte[] out = new byte[w * h];
        java.util.Arrays.fill(out, (byte) GuideColors.BACKGROUND);
        for (int y = 0; y < h; y++) for (int x = 0; x < 16; x++) rgb[y * w + x] = 0x01000000 | 0x7A7A7A;
        GuideMapColours.dither(rgb, out, w, h);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int c = out[y * w + x] & 255;
            if (x >= 16) assertEquals(GuideColors.BACKGROUND, c, "unmarked pixel kept");
            else assertNear(0x7A7A7A, GuideColors.rgb(c), 30);
        }
        assertEquals(GuideColors.rgb(GuideMapColours.match(0x7f, 0xb2, 0x38)), GuideColors.rgb(1 * 4 + 2), "exact palette colour matches itself");
    }

    @Test
    void givenRenderedFramesWhenCachedThenReadBackUnchanged(@TempDir Path dir) throws IOException {
        GuidePictures.Picture picture = GuidePictures.all().get(10);
        List<GuidePictures.Frame> frames = GuidePictures.frames(picture, textures());
        List<GuidePictures.Frame> back = GuideTextureSource.read(GuideTextureSource.write(frames));
        assertEquals(frames.size(), back.size());
        for (int i = 0; i < frames.size(); i++) {
            assertArrayEquals(frames.get(i).pixels(), back.get(i).pixels());
            assertEquals(frames.get(i).delayMillis(), back.get(i).delayMillis());
        }
    }

    @Test
    void givenZipFileWhenLoadedThenSameAsFromEntries(@TempDir Path dir) throws IOException {
        Path zip = dir.resolve("textures.zip");
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(zip))) {
            for (Map.Entry<String, byte[]> e : pack().entrySet()) {
                out.putNextEntry(new ZipEntry(e.getKey()));
                out.write(e.getValue());
                out.closeEntry();
            }
        }
        GuideTextures t = GuideTextures.load(zip, List.of(Material.OBSIDIAN, Material.BARREL), GuideTextureSource.sha1(zip));
        assertEquals(2, t.size());
        assertEquals(40, t.hash().length());
    }

    @Test
    void givenServerVersionStringsWhenReadThenMojangVersionIds() {
        assertEquals("26.3", GuideVanillaTextures.minecraftVersion("26.3.build.2659-alpha"), "Purpur 26.3");
        assertEquals("26.2", GuideVanillaTextures.minecraftVersion("26.2-R0.1-SNAPSHOT"));
        assertEquals("1.20.6", GuideVanillaTextures.minecraftVersion("1.20.6-R0.1-SNAPSHOT"));
        assertNull(GuideVanillaTextures.minecraftVersion(" "));
    }

    /** The map colour at the projection of block point (x, y, z) in 1/16 block. */
    static int colourAt(byte[] out, GuidePictures.View view, long x, long y, long z) {
        long[] p = GuidePictures.project(x, y, z, view);
        int px = (int) Math.floorDiv(p[0], 32), py = (int) Math.floorDiv(p[1], 32);
        return out[py * GuidePictures.WIDTH + px] & 255;
    }

    static void assertNear(int want, int got, int tolerance) {
        for (int shift = 0; shift <= 16; shift += 8) {
            int a = want >> shift & 255, b = got >> shift & 255;
            assertTrue(Math.abs(a - b) <= tolerance, "want " + Integer.toHexString(want) + " got " + Integer.toHexString(got));
        }
    }
}
