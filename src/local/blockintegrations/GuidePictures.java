package local.blockintegrations;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.bukkit.Material;

/**
 * Build pictures for the tutorial pages: flat-colour isometric drawings of the combos, towers and traps, made from the
 * same data the detection code uses ({@link ComboType#layout()}, the {@link TowerType} fields, {@link #TRAP_CORES}).
 * Each block is a cube, plate, head or button shape in its map colour ({@link GuideColors}); the three visible faces
 * use the map palette's own shade steps and the edges its darkest one. No textures, no anti-aliasing: every pixel is
 * a map colour byte, so the picture shows on map tiles without dithering. Layers are drawn pulled apart a little so a
 * hidden centre block stays visible, then together.
 *
 * <p>Pure Java, integer arithmetic only, no server needed. The animated {@code tutorial/*.gif} files in the jar are
 * written from these frames by the test-scoped generator ({@code ./gradlew guidePictures}); {@code
 * GuidePicturesTest} draws them again and compares the bytes, so a changed build cannot leave a wrong picture behind.
 */
final class GuidePictures {
    /** Core's tutorial screen shows the picture on 3 x 2 map tiles of 128 x 127 usable pixels. */
    static final int WIDTH = 384, HEIGHT = 254;
    /** Layer gap in 1/16 block while the build appears. */
    static final int GAP = 8;
    static final int STEP_MILLIS = 900, HOLD_APART_MILLIS = 2000, MOVE_MILLIS = 120, HOLD_TOGETHER_MILLIS = 2600;
    static final int MARGIN = 12;
    private static final int MAX_HALF_WIDTH = 48, SUB = 32;

    /** Trap cores of the floor trap pictures; {@code GuidePicturesTest} feeds each through {@link TrapStructure}. */
    static final Map<TrapStructure.Type, Material> TRAP_CORES = new EnumMap<>(Map.of(
            TrapStructure.Type.THROW, Material.PISTON,
            TrapStructure.Type.SLING, Material.SLIME_BLOCK,
            TrapStructure.Type.SPIKES, Material.IRON_BLOCK,
            TrapStructure.Type.TAR, Material.HONEY_BLOCK));
    static final Material TRAP_FRAME = Material.OBSIDIAN, TRAP_BUTTON = Material.STONE_BUTTON;

    private GuidePictures() {
    }

    /** Box of a block shape inside its cell, in 1/16 block: x0..x1, z0..z1, height (the button a little larger than in game). */
    enum Shape {
        CUBE(0, 16, 0, 16, 16), PLATE(1, 15, 1, 15, 1), HEAD(4, 12, 4, 12, 8), BUTTON(4, 12, 5, 11, 3), TABLE(0, 16, 0, 16, 12),
        /** Lantern and grindstone (2.51.0): smaller than a block. */
        GRINDSTONE(2, 14, 4, 12, 12),
        /** Chain and lightning rod (2.51.0): thin posts. */
        CHAIN(6, 10, 6, 10, 16), ROD(6, 10, 6, 10, 16);

        final int x0, x1, z0, z1, height;

        Shape(int x0, int x1, int z0, int z1, int height) {
            this.x0 = x0;
            this.x1 = x1;
            this.z0 = z0;
            this.z1 = z1;
            this.height = height;
        }

        static Shape of(Material material) {
            String name = material.name();
            if (name.endsWith("_PRESSURE_PLATE")) return PLATE;
            if (name.endsWith("_HEAD") || name.endsWith("_SKULL")) return HEAD;
            if (name.endsWith("_BUTTON")) return BUTTON;
            if (material == Material.ENCHANTING_TABLE) return TABLE;
            if (material == Material.GRINDSTONE) return GRINDSTONE;
            if (Chains.is(material)) return CHAIN;
            if (material == Material.LIGHTNING_ROD) return ROD;
            return CUBE;
        }
    }

    /** One block of a picture; y is the layer (0 = bottom). */
    record Cell(int x, int y, int z, Material material) {
    }

    /** One build shown in a picture: the blocks of each build step; {@code number} > 0 is drawn top left. */
    record Item(int number, List<List<Cell>> steps) {
        List<Cell> cells(int lastStep) {
            List<Cell> cells = new ArrayList<>();
            for (int i = 0; i <= lastStep; i++) cells.addAll(steps.get(i));
            return cells;
        }

        List<Cell> all() {
            return cells(steps.size() - 1);
        }
    }

    /**
     * One animated picture: {@code file} is its path in the jar, items are shown one after the other; {@code gap} is how
     * far (1/16 block) the layers are pulled apart while the build appears (0 for flat builds such as the traps).
     */
    record Picture(String file, List<Item> items, int gap) {
        Picture(String file, List<Item> items) {
            this(file, items, GAP);
        }
    }

    /** One animation frame: map colour bytes, row by row, and how long it is shown. */
    record Frame(byte[] pixels, int delayMillis) {
    }

    /** Every picture of the tutorial, in page order. */
    static List<Picture> all() {
        return List.of(
                single("tutorial/sorter.gif", comboSteps(ComboType.SORTER, 0, 0)),
                single("tutorial/vacuum.gif", comboSteps(ComboType.VACUUM, 0, 0)),
                single("tutorial/launcher.gif", launcherSteps()),
                single("tutorial/booster.gif", comboSteps(ComboType.BOOSTER, 0, 0)),
                single("tutorial/float-lift-heal.gif", join(comboSteps(ComboType.FLOAT_LAUNCHER, 0, 0),
                        comboSteps(ComboType.HEAL, 2, -2))),
                single("tutorial/harvester.gif", comboSteps(ComboType.HARVESTER, 0, 0)),
                single("tutorial/warp-pad.gif", comboSteps(ComboType.WARP_PAD, 0, 0)),
                single("tutorial/xp-collector.gif", comboSteps(ComboType.XP_COLLECTOR, 0, 0)),
                single("tutorial/chunk-loader.gif", comboSteps(ComboType.CHUNK_LOADER, 0, 0)),
                single("tutorial/xp-burner.gif", comboSteps(ComboType.XP_BURNER, 0, 0)),
                single("tutorial/mega-torch.gif", comboSteps(ComboType.MEGA_TORCH, 0, 0)),
                single("tutorial/item-lift.gif", itemLiftSteps()),
                single("tutorial/mob-gripper.gif", comboSteps(ComboType.MOB_GRIPPER, 0, 0)),
                single("tutorial/tower-parts.gif", towerSteps(TowerType.ARCHER)),
                towers("tutorial/towers-starter.gif", TowerType.ZOMBIE_STARTER, TowerType.PLAYER_STARTER),
                towers("tutorial/towers-archer-cannon.gif", TowerType.ARCHER, TowerType.CANNON),
                towers("tutorial/towers-flame-piglin-dragon.gif", TowerType.FLAME, TowerType.PIGLIN, TowerType.DRAGON),
                new Picture("tutorial/traps.gif", List.of(new Item(0, trapSteps(TrapStructure.Type.THROW)),
                        new Item(0, trapSteps(TrapStructure.Type.SPIKES)), new Item(0, trapSteps(TrapStructure.Type.TAR))), 0),
                new Picture("tutorial/sling-trap.gif", List.of(new Item(0, trapSteps(TrapStructure.Type.SLING))), 0));
    }

    private static Picture single(String file, List<List<Cell>> steps) {
        return new Picture(file, List.of(new Item(0, steps)));
    }

    private static Picture towers(String file, TowerType... types) {
        List<Item> items = new ArrayList<>();
        for (int i = 0; i < types.length; i++) items.add(new Item(i + 1, towerSteps(types[i])));
        return new Picture(file, List.copyOf(items));
    }

    @SafeVarargs
    private static List<List<Cell>> join(List<List<Cell>>... parts) {
        List<List<Cell>> steps = new ArrayList<>();
        for (List<List<Cell>> part : parts) steps.addAll(part);
        return List.copyOf(steps);
    }

    /** A combo column from {@link ComboType#layout()} (top to bottom there), one step per block, bottom first. */
    static List<List<Cell>> comboSteps(ComboType type, int x, int z) {
        Material[] layout = type.layout();
        List<List<Cell>> steps = new ArrayList<>();
        for (int i = layout.length - 1; i >= 0; i--) steps.add(List.of(new Cell(x, layout.length - 1 - i, z, layout[i])));
        return List.copyOf(steps);
    }

    /** Chain lift: barrel, three chains, a chest on top (2.51.0). */
    static List<List<Cell>> itemLiftSteps() {
        return List.of(List.of(new Cell(0, 0, 0, Material.BARREL)), List.of(new Cell(0, 1, 0, Chains.IRON)),
                List.of(new Cell(0, 2, 0, Chains.IRON)), List.of(new Cell(0, 3, 0, Chains.IRON)), List.of(new Cell(0, 4, 0, Material.CHEST)));
    }

    /** Launcher column, then the optional 3x3 slime field around its centre. */
    static List<List<Cell>> launcherSteps() {
        List<List<Cell>> steps = new ArrayList<>(comboSteps(ComboType.LAUNCHER, 1, 1));
        Material slime = ComboType.LAUNCHER.layout()[0];
        List<Cell> field = new ArrayList<>();
        for (int x = 0; x <= 2; x++) for (int z = 0; z <= 2; z++) if (x != 1 || z != 1) field.add(new Cell(x, 1, z, slime));
        steps.add(List.copyOf(field));
        return List.copyOf(steps);
    }

    /** Tower: foundation with the four ring blocks in a cross, then the pedestal, then the head. */
    static List<List<Cell>> towerSteps(TowerType type) {
        return List.of(
                List.of(new Cell(1, 0, 0, type.ring), new Cell(0, 0, 1, type.ring), new Cell(1, 0, 1, type.foundation),
                        new Cell(2, 0, 1, type.ring), new Cell(1, 0, 2, type.ring)),
                List.of(new Cell(1, 1, 1, type.pedestal)),
                List.of(new Cell(1, 2, 1, type.core)));
    }

    /** Floor trap: eight obsidian around the core (flat), then the core, then a button on top of the front corner block. */
    static List<List<Cell>> trapSteps(TrapStructure.Type type) {
        List<Cell> frame = new ArrayList<>();
        for (int x = 0; x <= 2; x++) for (int z = 0; z <= 2; z++) if (x != 1 || z != 1) frame.add(new Cell(x, 0, z, TRAP_FRAME));
        return List.of(List.copyOf(frame), List.of(new Cell(1, 0, 1, TRAP_CORES.get(type))),
                List.of(new Cell(2, 1, 2, TRAP_BUTTON)));
    }

    // ---------------------------------------------------------------- animation

    /**
     * All frames of a picture: each item builds step by step (layers pulled apart), holds, closes and holds again. A
     * picture without a gap holds its finished build for both hold times.
     */
    static List<Frame> frames(Picture picture) {
        return frames(picture, null);
    }

    /**
     * {@link #frames(Picture)} with real block textures (2.52.1); {@code textures} null or a block without faces keeps
     * the flat colours, so the frames are byte for byte the checked-in GIF without textures.
     */
    static List<Frame> frames(Picture picture, GuideTextures textures) {
        View view = fit(picture);
        int gap = picture.gap();
        List<Frame> frames = new ArrayList<>();
        for (Item item : picture.items()) {
            for (int step = 0; step < item.steps().size(); step++) {
                boolean last = step == item.steps().size() - 1;
                int delay = !last ? STEP_MILLIS : gap > 0 ? HOLD_APART_MILLIS : HOLD_APART_MILLIS + HOLD_TOGETHER_MILLIS;
                frames.add(new Frame(render(item.cells(step), view, gap, item.number(), MARGIN, textures), delay));
            }
            if (gap == 0) continue;
            frames.add(new Frame(render(item.all(), view, gap / 2, item.number(), MARGIN, textures), MOVE_MILLIS));
            frames.add(new Frame(render(item.all(), view, 0, item.number(), MARGIN, textures), HOLD_TOGETHER_MILLIS));
        }
        return List.copyOf(frames);
    }

    /** Scale and position shared by all frames of a picture (in 1/32 pixel). */
    record View(int halfWidth, int height, long originX, long originY) {
    }

    /** The largest even block size (at most {@link #MAX_HALF_WIDTH}) at which every item fits, centred. */
    static View fit(Picture picture) {
        return fit(picture, 0);
    }

    /** {@link #fit(Picture)} into the part of the picture right of {@code left} pixels (2.52.0: the tutorial key strip). */
    static View fit(Picture picture, int left) {
        for (int a = MAX_HALF_WIDTH; a >= 4; a -= 2) {
            int v = blockHeight(a);
            long minX = Long.MAX_VALUE, maxX = Long.MIN_VALUE, minY = Long.MAX_VALUE, maxY = Long.MIN_VALUE;
            View probe = new View(a, v, 0, 0);
            for (Item item : picture.items()) {
                for (Cell cell : item.all()) {
                    for (long[] corner : corners(cell, picture.gap(), probe)) {
                        minX = Math.min(minX, corner[0]);
                        maxX = Math.max(maxX, corner[0]);
                        minY = Math.min(minY, corner[1]);
                        maxY = Math.max(maxY, corner[1]);
                    }
                }
            }
            long w = maxX - minX, h = maxY - minY;
            if (w <= (long) (WIDTH - left - 2 * MARGIN) * SUB && h <= (long) (HEIGHT - 2 * MARGIN) * SUB) {
                long ox = (left + Math.floorDiv((long) (WIDTH - left) * SUB - w, 2 * SUB)) * SUB - minX;
                long oy = Math.floorDiv((long) HEIGHT * SUB - h, 2 * SUB) * SUB - minY;
                return new View(a, v, ox, oy);
            }
        }
        throw new IllegalStateException("Picture too large: " + picture.file());
    }

    /** Height of a block's side in pixels for a top of width 2a: about 1.125 a, always even. */
    static int blockHeight(int a) {
        return (a * 9 / 8) & ~1;
    }

    // ---------------------------------------------------------------- drawing

    /** Draws the cells: map colour bytes of {@link #WIDTH} x {@link #HEIGHT}, layers {@code gap}/16 block apart. */
    static byte[] render(List<Cell> cells, View view, int gap, int number) {
        return render(cells, view, gap, number, MARGIN);
    }

    /** {@link #render(List, View, int, int)} with the item number's left edge at {@code numberLeft}. */
    static byte[] render(List<Cell> cells, View view, int gap, int number, int numberLeft) {
        return render(cells, view, gap, number, numberLeft, null);
    }

    /**
     * {@link #render(List, View, int, int, int)} with real block textures where {@code textures} has faces for a block
     * (2.52.1): those faces are drawn in RGB with a fixed light per face and turned into map colours with a gentle dither
     * at the end; everything else is drawn exactly as without textures.
     */
    static byte[] render(List<Cell> cells, View view, int gap, int number, int numberLeft, GuideTextures textures) {
        byte[] out = new byte[WIDTH * HEIGHT];
        int[] rgb = textures == null ? null : new int[WIDTH * HEIGHT];
        Arrays.fill(out, (byte) GuideColors.BACKGROUND);
        List<Cell> sorted = new ArrayList<>(cells);
        sorted.sort(Comparator.comparingLong((Cell c) -> depth(c, gap, view)).thenComparingInt(Cell::y)
                .thenComparingInt(Cell::x).thenComparingInt(Cell::z));
        for (Cell cell : sorted) drawBlock(out, rgb, cell, view, gap, textures);
        if (rgb != null) GuideMapColours.dither(rgb, out, WIDTH, HEIGHT);
        if (number > 0) drawNumber(out, number, numberLeft);
        return out;
    }

    /** Distance towards the viewer of the box centre (the view direction is (1, a/v, 1)), scaled by 2v. */
    private static long depth(Cell cell, int gap, View view) {
        Shape s = Shape.of(cell.material());
        long x2 = cell.x() * 32L + s.x0 + s.x1, z2 = cell.z() * 32L + s.z0 + s.z1;
        long y2 = 2L * bottom(cell, gap) + s.height;
        return (x2 + z2) * view.height() + y2 * view.halfWidth();
    }

    private static int bottom(Cell cell, int gap) {
        return cell.y() * (16 + gap);
    }

    /** Screen position in 1/32 pixel of a point given in 1/16 block. */
    static long[] project(long x, long y, long z, View view) {
        return new long[] {view.originX() + (x - z) * view.halfWidth() * 2, view.originY() + (x + z) * view.halfWidth() - y * view.height() * 2};
    }

    private static List<long[]> corners(Cell cell, int gap, View view) {
        Shape s = Shape.of(cell.material());
        long x0 = cell.x() * 16L + s.x0, x1 = cell.x() * 16L + s.x1, z0 = cell.z() * 16L + s.z0, z1 = cell.z() * 16L + s.z1;
        long y0 = bottom(cell, gap), y1 = y0 + s.height;
        List<long[]> out = new ArrayList<>();
        for (long x : new long[] {x0, x1}) for (long y : new long[] {y0, y1}) for (long z : new long[] {z0, z1}) out.add(project(x, y, z, view));
        return out;
    }

    /** Light of the textured faces in 1/256: top full, left and right like the flat pictures' shade steps. */
    static final int LIGHT_TOP = 256, LIGHT_LEFT = 220, LIGHT_RIGHT = 180;

    private static void drawBlock(byte[] out, int[] rgb, Cell cell, View view, int gap, GuideTextures textures) {
        Shape s = Shape.of(cell.material());
        long x0 = cell.x() * 16L + s.x0, x1 = cell.x() * 16L + s.x1, z0 = cell.z() * 16L + s.z0, z1 = cell.z() * 16L + s.z1;
        long y0 = bottom(cell, gap), y1 = y0 + s.height;
        long[][] top = {project(x0, y1, z0, view), project(x1, y1, z0, view), project(x1, y1, z1, view), project(x0, y1, z1, view)};
        long[][] left = {project(x0, y1, z1, view), project(x1, y1, z1, view), project(x1, y0, z1, view), project(x0, y0, z1, view)};
        long[][] right = {project(x1, y1, z0, view), project(x1, y1, z1, view), project(x1, y0, z1, view), project(x1, y0, z0, view)};
        Material m = cell.material();
        // thin posts (chains, lightning rods) keep their flat colour: their textures are mostly see-through strips
        GuideTextures.Faces faces = textures == null || s == Shape.CHAIN || s == Shape.ROD ? null : textures.of(m);
        if (faces != null) {
            long cx = cell.x() * 16L, cz = cell.z() * 16L;
            // each face: the texture's (u, v) in 1/16 block from the face's own two axes (Minecraft's block UVs)
            texture(rgb, left, view, faces.left(), LIGHT_LEFT, new long[] {cx, y0, z1}, new long[] {1, 0, 0}, new long[] {0, 1, 0},
                    (p, q) -> new double[] {p, 16 - q});
            texture(rgb, right, view, faces.right(), LIGHT_RIGHT, new long[] {x1, y0, cz}, new long[] {0, 0, 1}, new long[] {0, 1, 0},
                    (p, q) -> new double[] {16 - p, 16 - q});
            texture(rgb, top, view, faces.top(), LIGHT_TOP, new long[] {cx, y1, cz}, new long[] {1, 0, 0}, new long[] {0, 0, 1},
                    (p, q) -> new double[] {p, q});
            // a slightly darker rim on every face, so blocks of one kind side by side can still be counted
            for (long[][] face : new long[][][] {left, right, top}) shadeOutline(rgb, face);
            return;
        }
        fill(out, rgb, left, GuideColors.shade(m, GuideColors.SHADE_LEFT));
        fill(out, rgb, right, GuideColors.shade(m, GuideColors.SHADE_RIGHT));
        fill(out, rgb, top, GuideColors.shade(m, GuideColors.SHADE_TOP));
        drawEdges(out, rgb, cell, view, gap, GuideColors.edge(m));
    }

    /** Face coordinates (1/16 block along its two axes from its origin) to the texture's (u, v). */
    interface Uv {
        double[] at(double p, double q);
    }

    /**
     * Fills a face polygon with its texture: each pixel centre is projected back onto the face plane (origin plus p
     * times {@code axisP} plus q times {@code axisQ}, in 1/16 block), the texel there is lit by {@code light}/256 and
     * stored as a marked RGB pixel ({@code 0x01RRGGBB}). Texels under 25 % cover leave the pixel as it is (chains, rods).
     */
    private static void texture(int[] rgb, long[][] poly, View view, GuideTextures.Texture texture, int light,
                                long[] origin, long[] axisP, long[] axisQ, Uv uv) {
        long[] o = project(origin[0], origin[1], origin[2], view);
        long[] a = project(origin[0] + axisP[0], origin[1] + axisP[1], origin[2] + axisP[2], view);
        long[] b = project(origin[0] + axisQ[0], origin[1] + axisQ[1], origin[2] + axisQ[2], view);
        double ax = a[0] - o[0], ay = a[1] - o[1], bx = b[0] - o[0], by = b[1] - o[1];
        double det = ax * by - ay * bx;
        if (det == 0) return;
        forEachPixel(poly, (px, py, cx, cy) -> {
            double dx = cx - o[0], dy = cy - o[1];
            double p = (dx * by - dy * bx) / det, q = (ax * dy - ay * dx) / det;
            double[] t = uv.at(p, q);
            int texel = texture.at(t[0], t[1]);
            if ((texel >>> 24) < 64) return;
            int r = Math.min(255, (texel >> 16 & 255) * light / 256), g = Math.min(255, (texel >> 8 & 255) * light / 256),
                    bl = Math.min(255, (texel & 255) * light / 256);
            rgb[py * WIDTH + px] = 0x01000000 | r << 16 | g << 8 | bl;
        });
    }

    private static void drawEdges(byte[] out, int[] rgb, Cell cell, View view, int gap, int edge) {
        Shape s = Shape.of(cell.material());
        long x0 = cell.x() * 16L + s.x0, x1 = cell.x() * 16L + s.x1, z0 = cell.z() * 16L + s.z0, z1 = cell.z() * 16L + s.z1;
        long y0 = bottom(cell, gap), y1 = y0 + s.height;
        outline(out, rgb, new long[][] {project(x0, y1, z0, view), project(x1, y1, z0, view), project(x1, y1, z1, view), project(x0, y1, z1, view)}, edge);
        outline(out, rgb, new long[][] {project(x0, y1, z1, view), project(x1, y1, z1, view), project(x1, y0, z1, view), project(x0, y0, z1, view)}, edge);
        outline(out, rgb, new long[][] {project(x1, y1, z0, view), project(x1, y1, z1, view), project(x1, y0, z1, view), project(x1, y0, z0, view)}, edge);
    }

    /** Fills a convex polygon: every pixel whose centre lies inside or on an edge. */
    private static void fill(byte[] out, int[] rgb, long[][] poly, int colour) {
        forEachPixel(poly, (px, py, cx, cy) -> {
            out[py * WIDTH + px] = (byte) colour;
            if (rgb != null) rgb[py * WIDTH + px] = 0;
        });
    }

    /** A pixel inside a polygon: its column and row, and its centre in 1/32 pixel. */
    interface PixelAction {
        void at(int px, int py, long cx, long cy);
    }

    /** Runs {@code action} for every pixel whose centre lies inside or on an edge of a convex polygon. */
    private static void forEachPixel(long[][] poly, PixelAction action) {
        long minX = Long.MAX_VALUE, maxX = Long.MIN_VALUE, minY = Long.MAX_VALUE, maxY = Long.MIN_VALUE;
        for (long[] p : poly) {
            minX = Math.min(minX, p[0]);
            maxX = Math.max(maxX, p[0]);
            minY = Math.min(minY, p[1]);
            maxY = Math.max(maxY, p[1]);
        }
        long area = 0;
        for (int i = 0; i < poly.length; i++) {
            long[] a = poly[i], b = poly[(i + 1) % poly.length];
            area += a[0] * b[1] - b[0] * a[1];
        }
        if (area == 0) return;
        int px0 = (int) Math.max(0, Math.floorDiv(minX, SUB)), px1 = (int) Math.min(WIDTH - 1, Math.floorDiv(maxX, SUB));
        int py0 = (int) Math.max(0, Math.floorDiv(minY, SUB)), py1 = (int) Math.min(HEIGHT - 1, Math.floorDiv(maxY, SUB));
        for (int py = py0; py <= py1; py++) {
            long cy = py * (long) SUB + SUB / 2;
            for (int px = px0; px <= px1; px++) {
                long cx = px * (long) SUB + SUB / 2;
                boolean inside = true;
                for (int i = 0; i < poly.length && inside; i++) {
                    long[] a = poly[i], b = poly[(i + 1) % poly.length];
                    long side = (b[0] - a[0]) * (cy - a[1]) - (b[1] - a[1]) * (cx - a[0]);
                    inside = area > 0 ? side >= 0 : side <= 0;
                }
                if (inside) action.at(px, py, cx, cy);
            }
        }
    }

    /** One pixel wide edges, each corner pulled half a pixel towards the middle of the face. */
    private static void outline(byte[] out, int[] rgb, long[][] poly, int colour) {
        long cx = 0, cy = 0;
        for (long[] p : poly) {
            cx += p[0];
            cy += p[1];
        }
        int[][] pixels = new int[poly.length][];
        for (int i = 0; i < poly.length; i++) {
            long x = poly[i][0], y = poly[i][1];
            x += Long.signum(cx - x * poly.length) * (SUB / 2);
            y += Long.signum(cy - y * poly.length) * (SUB / 2);
            pixels[i] = new int[] {(int) Math.floorDiv(x, SUB), (int) Math.floorDiv(y, SUB)};
        }
        for (int i = 0; i < pixels.length; i++) line(out, rgb, pixels[i], pixels[(i + 1) % pixels.length], colour);
    }

    /** Rim darkness of textured faces in 1/256. */
    static final int RIM = 190;

    /** Darkens the textured pixels on a face's outline (same pixels as {@link #outline}) to {@link #RIM}/256. */
    private static void shadeOutline(int[] rgb, long[][] poly) {
        long cx = 0, cy = 0;
        for (long[] p : poly) {
            cx += p[0];
            cy += p[1];
        }
        int[][] pixels = new int[poly.length][];
        for (int i = 0; i < poly.length; i++) {
            long x = poly[i][0] + Long.signum(cx - poly[i][0] * poly.length) * (SUB / 2);
            long y = poly[i][1] + Long.signum(cy - poly[i][1] * poly.length) * (SUB / 2);
            pixels[i] = new int[] {(int) Math.floorDiv(x, SUB), (int) Math.floorDiv(y, SUB)};
        }
        java.util.Set<Integer> done = new java.util.HashSet<>();
        for (int i = 0; i < pixels.length; i++) {
            int[] from = pixels[i], to = pixels[(i + 1) % pixels.length];
            int x = from[0], y = from[1], dx = Math.abs(to[0] - x), dy = -Math.abs(to[1] - y);
            int sx = x < to[0] ? 1 : -1, sy = y < to[1] ? 1 : -1, err = dx + dy;
            while (true) {
                int at = y * WIDTH + x;
                if (x >= 0 && x < WIDTH && y >= 0 && y < HEIGHT && (rgb[at] & 0x01000000) != 0 && done.add(at)) {
                    int c = rgb[at];
                    rgb[at] = 0x01000000 | ((c >> 16 & 255) * RIM / 256) << 16 | ((c >> 8 & 255) * RIM / 256) << 8 | (c & 255) * RIM / 256;
                }
                if (x == to[0] && y == to[1]) break;
                int e2 = 2 * err;
                if (e2 >= dy) {
                    err += dy;
                    x += sx;
                }
                if (e2 <= dx) {
                    err += dx;
                    y += sy;
                }
            }
        }
    }

    private static void line(byte[] out, int[] rgb, int[] from, int[] to, int colour) {
        int x = from[0], y = from[1], dx = Math.abs(to[0] - x), dy = -Math.abs(to[1] - y);
        int sx = x < to[0] ? 1 : -1, sy = y < to[1] ? 1 : -1, err = dx + dy;
        while (true) {
            if (x >= 0 && x < WIDTH && y >= 0 && y < HEIGHT) {
                out[y * WIDTH + x] = (byte) colour;
                if (rgb != null) rgb[y * WIDTH + x] = 0;
            }
            if (x == to[0] && y == to[1]) return;
            int e2 = 2 * err;
            if (e2 >= dy) {
                err += dy;
                x += sx;
            }
            if (e2 <= dx) {
                err += dx;
                y += sy;
            }
        }
    }

    /** 3 x 5 pixel digits, drawn 4 times enlarged in the top left corner. */
    private static final String[] DIGITS = {
            "111101101101111", "010110010010111", "111001111100111", "111001111001111", "101101111001001",
            "111100111001111", "111100111101111", "111001001001001", "111101111101111", "111101111001111"};

    private static void drawNumber(byte[] out, int number, int numberLeft) {
        String text = Integer.toString(number);
        int scale = 4, left = numberLeft;
        for (char c : text.toCharArray()) {
            String glyph = DIGITS[c - '0'];
            for (int row = 0; row < 5; row++) for (int col = 0; col < 3; col++) {
                if (glyph.charAt(row * 3 + col) != '1') continue;
                for (int y = 0; y < scale; y++) for (int x = 0; x < scale; x++)
                    out[(MARGIN + row * scale + y) * WIDTH + left + col * scale + x] = (byte) GuideColors.NUMBER;
            }
            left += 4 * scale;
        }
    }
}
