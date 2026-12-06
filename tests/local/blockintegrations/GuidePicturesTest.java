package local.blockintegrations;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import Vystorm.vystorm_core.screen.internal.MapImages;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.FaceAttachable.AttachedFace;
import org.bukkit.block.data.type.Piston;
import org.bukkit.block.data.type.Switch;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

/**
 * The tutorial pictures can never drift from the code: they are drawn again from the build data and compared byte
 * for byte with the shipped GIFs, every build in a picture is fed through the real detection code, every block must
 * show, and Core's own GIF reader must give exactly the drawn map colours (no dithering on the map tiles).
 */
class GuidePicturesTest {
    private static final String REGENERATE = " (run ./gradlew guidePictures and look at the pictures)";

    /** The plain pictures of the guide screen and their keyed copies for the tutorial pages (2.52.0, {@link GuideKey}). */
    static List<GuidePictures.Picture> everyPicture() {
        List<GuidePictures.Picture> all = new ArrayList<>(GuidePictures.all());
        all.addAll(GuideKey.all());
        return all;
    }

    /** The frames of a plain or keyed picture. */
    static List<GuidePictures.Frame> framesOf(GuidePictures.Picture picture) {
        if (!picture.file().startsWith("tutorial/key/")) return GuidePictures.frames(picture);
        String plain = picture.file().replace("tutorial/key/", "tutorial/");
        return GuideKey.frames(GuidePictures.all().stream().filter(p -> p.file().equals(plain)).findFirst().orElseThrow());
    }

    @Test
    void shippedGifsAreExactlyWhatTheCodeDraws() throws Exception {
        for (GuidePictures.Picture picture : everyPicture()) {
            Path file = Path.of(picture.file());
            assertTrue(Files.isRegularFile(file), picture.file() + " missing" + REGENERATE);
            byte[] expected = GifWriter.write(framesOf(picture), GuidePictures.WIDTH, GuidePictures.HEIGHT);
            assertArrayEquals(expected, Files.readAllBytes(file), picture.file() + " is not what the code draws" + REGENERATE);
        }
    }

    @Test
    void noStrayPictureFilesAndAllSmall() throws Exception {
        Set<String> drawn = everyPicture().stream().map(GuidePictures.Picture::file).collect(Collectors.toCollection(TreeSet::new));
        Set<String> shipped;
        try (Stream<Path> files = Files.walk(Path.of("tutorial"))) {
            shipped = files.filter(Files::isRegularFile).map(p -> p.toString().replace(java.io.File.separatorChar, '/')).collect(Collectors.toCollection(TreeSet::new));
        }
        assertEquals(drawn, shipped);
        long total = 0;
        for (String file : shipped) total += Files.size(Path.of(file));
        assertTrue(total < 300_000, "tutorial GIFs together " + total + " bytes");
    }

    @Test
    void coreReadsEveryGifAsExactlyTheDrawnMapColours() throws Exception {
        for (GuidePictures.Picture picture : everyPicture()) {
            List<GuidePictures.Frame> drawn = framesOf(picture);
            byte[] gif = GifWriter.write(drawn, GuidePictures.WIDTH, GuidePictures.HEIGHT);
            List<Integer> delays = new ArrayList<>();
            List<BufferedImage> frames = MapImages.gifFrames(new ByteArrayInputStream(gif), 200, delays);
            assertEquals(drawn.size(), frames.size(), picture.file());
            assertTrue(frames.size() <= 200, picture.file());
            for (int i = 0; i < frames.size(); i++) {
                BufferedImage frame = frames.get(i);
                assertEquals(GuidePictures.WIDTH, frame.getWidth(), picture.file());
                assertEquals(GuidePictures.HEIGHT, frame.getHeight(), picture.file());
                assertEquals(Math.max(50, drawn.get(i).delayMillis() / 10 * 10), delays.get(i), picture.file() + " delay " + i);
                // what Core puts on the 3 x 2 map tiles of the tutorial screen, with its dithering switched on
                byte[] onMap = MapImages.toMap(frame, GuidePictures.WIDTH, GuidePictures.HEIGHT, true);
                assertArrayEquals(drawn.get(i).pixels(), onMap, picture.file() + " frame " + i);
            }
        }
    }

    /**
     * Core maps RGB to map colours through a 32 x 32 x 32 lookup, which sends a few exact palette colours to a
     * neighbour; the pictures use only colours that come back as themselves ({@link GuideColors#kept}).
     */
    @Test
    void everyColourOfThePicturesComesBackFromCoreUnchanged() {
        Set<Integer> used = new TreeSet<>();
        for (GuidePictures.Picture picture : everyPicture())
            for (GuidePictures.Frame frame : framesOf(picture))
                for (byte b : frame.pixels()) used.add(b & 0xFF);
        List<String> changed = new ArrayList<>();
        for (int b : used) {
            int back = throughCore(b);
            if (back != b) changed.add(b + "->" + back);
        }
        assertEquals(List.of(), changed);
        // and the substitutes are exactly what Core would have made of the original shades
        GuideColors.KEPT.forEach((from, to) -> assertEquals((int) to, throughCore(from), "substitute for " + from));
    }

    private static int throughCore(int mapColour) {
        BufferedImage one = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
        one.setRGB(0, 0, 0xFF000000 | GuideColors.rgb(mapColour));
        return MapImages.toMap(one, 1, 1, true)[0] & 0xFF;
    }

    @Test
    @SuppressWarnings({"deprecation", "removal"})
    void colourTableIsTheMapPalette() {
        for (int id = 1; id < GuideColors.BASE_RGB.length; id++) for (int shade = 0; shade < 4; shade++) {
            int b = id * 4 + shade;
            assertEquals(org.bukkit.map.MapPalette.getColor((byte) b).getRGB() & 0xFFFFFF, GuideColors.rgb(b), "map colour " + b);
        }
        for (GuidePictures.Picture picture : GuidePictures.all())
            for (GuidePictures.Item item : picture.items())
                for (GuidePictures.Cell cell : item.all()) {
                    int id = GuideColors.id(cell.material());
                    assertTrue(id > 0 && id < GuideColors.BASE_RGB.length, cell.material().name());
                }
        for (Material chosen : GuideColors.CHOSEN.keySet())
            assertTrue(!GuideColors.BASE.containsKey(chosen), chosen.name());
    }

    @Test
    void everyBlockShowsInThePicture() {
        for (GuidePictures.Picture picture : GuidePictures.all()) {
            GuidePictures.View view = GuidePictures.fit(picture);
            for (GuidePictures.Item item : picture.items()) {
                // each block shows when its step appears ...
                for (int step = 0; step < item.steps().size(); step++)
                    for (GuidePictures.Cell cell : item.steps().get(step))
                        assertVisible(picture, view, item.cells(step), cell);
                // ... and in the finished build pulled apart (the centre of a tower foundation included); only the
                // launcher's redstone is covered by its optional slime field, the picture shows it one step earlier
                for (GuidePictures.Cell cell : item.all()) {
                    boolean coveredByField = picture.file().endsWith("launcher.gif") && cell.material() == Material.REDSTONE_BLOCK;
                    if (!coveredByField) assertVisible(picture, view, item.all(), cell);
                }
            }
        }
    }

    private static void assertVisible(GuidePictures.Picture picture, GuidePictures.View view, List<GuidePictures.Cell> cells, GuidePictures.Cell cell) {
        List<GuidePictures.Cell> without = new ArrayList<>(cells);
        without.remove(cell);
        byte[] with = GuidePictures.render(cells, view, picture.gap(), 0), not = GuidePictures.render(without, view, picture.gap(), 0);
        int changed = 0;
        for (int i = 0; i < with.length; i++) if (with[i] != not[i]) changed++;
        assertTrue(changed >= 40, picture.file() + ": " + cell + " shows only " + changed + " pixels");
    }

    // ---------------------------------------------------------------- pictures against the detection code

    @Test
    void everyComboPictureIsAcceptedByTheComboDetection() {
        for (ComboType type : ComboType.values()) {
            List<GuidePictures.Cell> column = GuidePictures.comboSteps(type, 0, 0).stream().flatMap(List::stream).toList();
            Material[] bottomUp = column.stream().map(GuidePictures.Cell::material).toArray(Material[]::new);
            int n = bottomUp.length;
            assertEquals(type.layout().length, n);
            assertTrue(type.matches(bottomUp[n - 1], bottomUp[n - 2], n > 2 ? bottomUp[n - 3] : Material.AIR), type.name());
            assertSame(type, java.util.Arrays.stream(ComboType.values())
                    .filter(t -> t.matches(bottomUp[n - 1], bottomUp[n - 2], n > 2 ? bottomUp[n - 3] : Material.AIR)).findFirst().orElse(null));
        }
        assertTrue(GuidePictures.all().stream().anyMatch(p -> p.file().endsWith("harvester.gif")));
    }

    @Test
    void launcherFieldPictureIsACompleteSlimeField() {
        Fixture world = new Fixture(GuidePictures.launcherSteps().stream().flatMap(List::stream).toList());
        assertTrue(SlimeFieldStructure.complete(world.block(1, 1, 1)));
        assertSame(world.block(1, 1, 1), SlimeFieldStructure.controlFor(world.block(0, 1, 0)));
    }

    @Test
    void everyTowerPictureIsAcceptedByTheTowerDetection() {
        for (TowerType type : TowerType.values()) {
            Fixture world = new Fixture(GuidePictures.towerSteps(type).stream().flatMap(List::stream).toList());
            assertSame(type, TowerType.detect(world.block(1, 2, 1)), type.name());
        }
        Set<TowerType> drawn = new TreeSet<>();
        for (GuidePictures.Picture picture : GuidePictures.all())
            for (GuidePictures.Item item : picture.items())
                for (TowerType type : TowerType.values())
                    if (item.all().equals(GuidePictures.towerSteps(type).stream().flatMap(List::stream).toList())) drawn.add(type);
        assertEquals(Set.of(TowerType.values()), drawn, "every tower has a picture");
    }

    @Test
    void everyTrapPictureIsAcceptedByTheTrapDetection() {
        assertEquals(Set.of(TrapStructure.Type.values()), GuidePictures.TRAP_CORES.keySet());
        for (TrapStructure.Type type : TrapStructure.Type.values()) {
            Material core = GuidePictures.TRAP_CORES.get(type);
            assertEquals(type, TrapStructure.type(core));
            Fixture world = new Fixture(GuidePictures.trapSteps(type).stream().flatMap(List::stream).toList());
            Block coreBlock = world.block(1, 0, 1);
            Piston piston = mock(Piston.class);
            when(piston.getFacing()).thenReturn(BlockFace.UP);
            when(coreBlock.getBlockData()).thenReturn(piston);
            GuidePictures.Cell buttonCell = GuidePictures.trapSteps(type).getLast().getFirst();
            Block button = world.block(buttonCell.x(), buttonCell.y(), buttonCell.z());
            Switch data = mock(Switch.class);
            when(data.getAttachedFace()).thenReturn(AttachedFace.FLOOR);
            when(data.getFacing()).thenReturn(BlockFace.NORTH);
            when(button.getBlockData()).thenReturn(data);
            TrapStructure.Shape shape = TrapStructure.detect(coreBlock, BlockFace.UP);
            assertNotNull(shape, type.name());
            assertEquals(type, shape.type());
            assertEquals(8, shape.frame().size());
            assertSame(button, shape.button());
            assertSame(coreBlock, TrapStructure.fromButton(button).core());
        }
    }

    /** A mocked world holding exactly the given cells (y + 64), air elsewhere. */
    private static final class Fixture {
        final World world = mock(World.class);
        final Map<List<Integer>, Block> blocks = new HashMap<>();
        final Map<List<Integer>, Material> types = new HashMap<>();

        Fixture(List<GuidePictures.Cell> cells) {
            for (GuidePictures.Cell cell : cells) types.put(List.of(cell.x(), cell.y(), cell.z()), cell.material());
            when(world.getUID()).thenReturn(UUID.randomUUID());
            when(world.getMinHeight()).thenReturn(-64);
            when(world.getMaxHeight()).thenReturn(320);
            when(world.isChunkLoaded(anyInt(), anyInt())).thenReturn(true);
            when(world.getBlockAt(anyInt(), anyInt(), anyInt()))
                    .thenAnswer(c -> at(c.getArgument(0), c.getArgument(1), c.getArgument(2)));
        }

        Block block(int x, int y, int z) {
            return at(x, y + 64, z);
        }

        Block at(int x, int y, int z) {
            return blocks.computeIfAbsent(List.of(x, y, z), key -> {
                Block block = mock(Block.class);
                when(block.getWorld()).thenReturn(world);
                when(block.getX()).thenReturn(x);
                when(block.getY()).thenReturn(y);
                when(block.getZ()).thenReturn(z);
                when(block.getType()).thenReturn(types.getOrDefault(List.of(x, y - 64, z), Material.AIR));
                when(block.getRelative(anyInt(), anyInt(), anyInt()))
                        .thenAnswer(c -> at(x + (int) c.getArgument(0), y + (int) c.getArgument(1), z + (int) c.getArgument(2)));
                return block;
            });
        }
    }

    // ---------------------------------------------------------------- tutorial pages

    @Test
    void everyTutorialFileShowsThePicturesOnTheSamePages() throws Exception {
        List<String> files;
        try (var bundles = Files.list(Path.of("lang"))) {
            files = bundles.map(file -> file.getFileName().toString()).filter(name -> name.endsWith(".yml"))
                    .sorted().map(name -> name.equals("de.yml") ? "tutorial.yml" : "tutorial_" + name).toList();
        }
        List<String> reference = null;
        for (String file : files) {
            YamlConfiguration yaml = new YamlConfiguration();
            yaml.loadFromString(Files.readString(Path.of(file)));
            List<String> gifs = yaml.getMapList("pages").stream().map(page -> String.valueOf(page.get("gif"))).toList();
            if (reference == null) reference = gifs;
            assertEquals(reference, gifs, file + ": pages and their pictures must match tutorial.yml");
            for (String text : yaml.getMapList("pages").stream().map(page -> String.valueOf(page.get("text"))).toList())
                assertTrue(!text.contains("six") && !text.contains("sechs"), file + " still says six combos");
        }
        Set<String> referenced = reference.stream().filter(g -> !g.equals("null")).collect(Collectors.toCollection(TreeSet::new));
        Set<String> drawn = GuideKey.all().stream().map(GuidePictures.Picture::file).collect(Collectors.toCollection(TreeSet::new));
        assertEquals(drawn, referenced, "every keyed picture is on a page and every page picture exists (the tutorial shows the copies with the key)");
    }
}
