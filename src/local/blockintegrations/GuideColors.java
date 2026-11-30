package local.blockintegrations;

import java.util.Map;
import org.bukkit.Material;

/**
 * Map colours of the blocks in the guide pictures ({@link GuidePictures}). Checked in so that pictures can be drawn
 * without a server: {@code BlockData.getMapColor()} needs the server registry, which unit tests must not touch.
 *
 * <p>Source of {@link #BASE}: a one-off dump of {@code Material.createBlockData().getMapColor()} on real servers
 * (Purpur 26.3, Paper 1.20.6 and Spigot 26.2 gave the same value for every block below, 2026-11-27). Heads, skulls and
 * buttons have no map colour in vanilla (the server answers colour 0); they are listed in {@link #CHOSEN} with a
 * palette colour picked by hand. The acceptance plugin ({@code integration/}, {@code PortabilityAcceptance}) compares
 * both lists with the live server values, and {@code GuidePicturesTest} checks {@link #BASE_RGB} against Bukkit's map
 * palette.
 */
final class GuideColors {
    private GuideColors() {
    }

    /** Vanilla map colour id (0..61) of each block the pictures use, as the server reports it. */
    static final Map<Material, Integer> BASE = Map.ofEntries(
            Map.entry(Material.LIGHT_WEIGHTED_PRESSURE_PLATE, 30),
            Map.entry(Material.HEAVY_WEIGHTED_PRESSURE_PLATE, 6),
            Map.entry(Material.COPPER_BLOCK, 15),
            Map.entry(Material.SLIME_BLOCK, 1),
            Map.entry(Material.REDSTONE_BLOCK, 4),
            Map.entry(Material.BLUE_ICE, 5),
            Map.entry(Material.WHITE_TERRACOTTA, 36),
            Map.entry(Material.HONEY_BLOCK, 15),
            Map.entry(Material.COMPOSTER, 13),
            Map.entry(Material.HAY_BLOCK, 18),
            Map.entry(Material.LODESTONE, 6),
            Map.entry(Material.CRYING_OBSIDIAN, 29),
            Map.entry(Material.ENCHANTING_TABLE, 28),
            Map.entry(Material.LAPIS_BLOCK, 32),
            Map.entry(Material.CRAFTING_TABLE, 13),
            Map.entry(Material.COBBLESTONE, 11),
            Map.entry(Material.OAK_PLANKS, 13),
            Map.entry(Material.BARREL, 13),
            Map.entry(Material.STONE, 11),
            Map.entry(Material.FLETCHING_TABLE, 13),
            Map.entry(Material.STONE_BRICKS, 11),
            Map.entry(Material.DISPENSER, 11),
            Map.entry(Material.BLAST_FURNACE, 11),
            Map.entry(Material.OBSIDIAN, 29),
            Map.entry(Material.MAGMA_BLOCK, 35),
            Map.entry(Material.NETHER_BRICKS, 35),
            Map.entry(Material.POLISHED_BLACKSTONE_BRICKS, 29),
            Map.entry(Material.SMITHING_TABLE, 13),
            Map.entry(Material.GOLD_BLOCK, 30),
            Map.entry(Material.RESPAWN_ANCHOR, 29),
            Map.entry(Material.PURPUR_BLOCK, 16),
            Map.entry(Material.END_STONE_BRICKS, 2),
            Map.entry(Material.PISTON, 11),
            Map.entry(Material.IRON_BLOCK, 6),
            // 2.51.0 fuel machines (checked like the others by the acceptance plugin)
            Map.entry(Material.GRINDSTONE, 6),
            Map.entry(Material.LAVA_CAULDRON, 11),
            Map.entry(Material.LIGHTNING_ROD, 15),
            Map.entry(Material.CHEST, 13),
            Map.entry(Material.DIAMOND_BLOCK, 31));

    /** Blocks without a vanilla map colour (the server answers 0) and the palette colour the pictures use instead. */
    static final Map<Material, Integer> CHOSEN = Map.ofEntries(
            Map.entry(Material.ZOMBIE_HEAD, 27),            // COLOR_GREEN
            Map.entry(Material.PLAYER_HEAD, 10),            // DIRT (brown hair)
            Map.entry(Material.SKELETON_SKULL, 14),         // QUARTZ (bone)
            Map.entry(Material.CREEPER_HEAD, 19),           // COLOR_LIGHT_GREEN
            Map.entry(Material.WITHER_SKELETON_SKULL, 59),  // DEEPSLATE (2.52.0; COLOR_GRAY was the edge colour of the blackstone below)
            Map.entry(Material.PIGLIN_HEAD, 20),            // COLOR_PINK
            Map.entry(Material.DRAGON_HEAD, 21),            // COLOR_GRAY
            Map.entry(Material.STONE_BUTTON, 26),           // COLOR_BROWN (2.52.0; STONE was the piston of the throw trap)
            Map.entry(Chains.IRON, 6));                     // METAL (chains have no map colour)

    /** Background (TERRACOTTA_LIGHT_BLUE, darkest shade) and the colour of the item number (SNOW, brightest). */
    static final int BACKGROUND = 39 * 4 + 3, NUMBER = 8 * 4 + 2;

    /** The four shade steps of a map colour id: byte = id * 4 + shade. */
    static final int SHADE_RIGHT = 0, SHADE_LEFT = 1, SHADE_TOP = 2, SHADE_EDGE = 3;
    private static final int[] SHADE_MULTIPLIER = {180, 220, 255, 135};

    /** Base RGB of the vanilla map colours 0..61 (the map palette at full brightness; id 0 is transparent). */
    static final int[] BASE_RGB = {
            0x000000, 0x7fb238, 0xf7e9a3, 0xc7c7c7, 0xff0000, 0xa0a0ff, 0xa7a7a7, 0x007c00,
            0xffffff, 0xa4a8b8, 0x976d4d, 0x707070, 0x4040ff, 0x8f7748, 0xfffcf5, 0xd87f33,
            0xb24cd8, 0x6699d8, 0xe5e533, 0x7fcc19, 0xf27fa5, 0x4c4c4c, 0x999999, 0x4c7f99,
            0x7f3fb2, 0x334cb2, 0x664c33, 0x667f33, 0x993333, 0x191919, 0xfaee4d, 0x5cdbd5,
            0x4a80ff, 0x00d93a, 0x815631, 0x700200, 0xd1b1a1, 0x9f5224, 0x95576c, 0x706c8a,
            0xba8524, 0x677535, 0xa04d4e, 0x392923, 0x876b62, 0x575c5c, 0x7a4958, 0x4c3e5c,
            0x4c3223, 0x4c522a, 0x8e3c2e, 0x251610, 0xbd3031, 0x943f61, 0x5c191d, 0x167e86,
            0x3a8e8c, 0x562c3e, 0x14b485, 0x646464, 0xd8af93, 0x7fa796};

    /**
     * Picture-only colours for blocks whose real map colour cannot be told apart from the block they sit on (2.51.0): the
     * respawn anchor and the crying obsidian under it are both COLOR_BLACK, so the anchor is drawn in COLOR_PURPLE, the
     * colour of its glowing face; the mega torch's lava cauldron (STONE like a plain cauldron) is drawn COLOR_ORANGE as its
     * lava. {@link #BASE} keeps the real server value for the acceptance check.
     *
     * <p>2.52.0, legend beside the pictures: every block of one build must have its own colour, or two legend rows
     * would share a swatch. So the chest of the chain lift is drawn DIRT (the barrel below it stays WOOD), the zombie
     * tower's crafting table COLOR_BROWN (its planks stay WOOD), the recruit tower's stone COLOR_LIGHT_GRAY (its
     * cobblestone stays STONE), the cannon tower's blast furnace DEEPSLATE (its dispenser stays STONE; COLOR_GRAY is the obsidian edge) and the flame
     * tower's magma block COLOR_ORANGE, the colour of its glow (its nether bricks stay NETHER); the heal block's honey GOLD,
     * because the float lift's copper beside it in the same picture is COLOR_ORANGE. {@code GuideLegendTest}
     * checks that no build has two blocks of one colour.
     */
    static final Map<Material, Integer> PICTURE = Map.of(Material.RESPAWN_ANCHOR, 24, Material.LAVA_CAULDRON, 15,
            Material.CHEST, 10, Material.CRAFTING_TABLE, 26, Material.STONE, 22, Material.BLAST_FURNACE, 59, Material.MAGMA_BLOCK, 15, Material.HONEY_BLOCK, 30);

    /** Map colour id of a block in the pictures. */
    static int id(Material material) {
        Integer id = PICTURE.get(material);
        if (id == null) id = BASE.get(material);
        if (id == null) id = CHOSEN.get(material);
        if (id == null) throw new IllegalArgumentException("No guide picture colour for " + material.name());
        return id;
    }

    /** Map colour byte (0..255 as int) of a block face. */
    static int shade(Material material, int shade) {
        return kept(id(material) * 4 + shade);
    }

    /**
     * Map colours that Vystorm Core's GIF loader (a 32 x 32 x 32 RGB lookup) turns into a neighbouring palette colour,
     * and that neighbour. The pictures use the neighbour right away, so the map tiles show exactly the drawn picture
     * and Core's dithering has no error to spread. {@code GuidePicturesTest} checks both sides against Core.
     */
    static final Map<Integer, Integer> KEPT = Map.ofEntries(Map.entry(27, 182), Map.entry(44, 86), Map.entry(45, 238), Map.entry(46, 24),
            Map.entry(59, 89), Map.entry(84, 239), Map.entry(85, 236), Map.entry(87, 183), Map.entry(116, 117),
            // 2.52.0: edge of COLOR_LIGHT_GRAY and right face of COLOR_BROWN (recruit tower stone, zombie tower crafting table)
            Map.entry(91, 237), Map.entry(104, 194));

    /** The colour itself, or the neighbour Core would show instead ({@link #KEPT}). */
    static int kept(int mapColour) {
        return KEPT.getOrDefault(mapColour, mapColour);
    }

    /**
     * Edge colour of a block: its darkest shade, except for nearly black blocks (obsidian, blackstone), whose edges
     * would vanish; those get COLOR_GRAY so a frame of eight dark blocks still shows its single blocks.
     */
    static int edge(Material material) {
        int base = BASE_RGB[id(material)];
        int luma = ((base >> 16 & 0xFF) * 3 + (base >> 8 & 0xFF) * 6 + (base & 0xFF)) / 10;
        return luma < 48 ? kept(21 * 4 + SHADE_TOP) : shade(material, SHADE_EDGE);
    }

    /** RGB of a map colour byte, the same formula as the game's map palette: base * multiplier / 255. */
    static int rgb(int mapColour) {
        int base = BASE_RGB[mapColour >> 2], m = SHADE_MULTIPLIER[mapColour & 3];
        int r = (base >> 16 & 0xFF) * m / 255, g = (base >> 8 & 0xFF) * m / 255, b = (base & 0xFF) * m / 255;
        return r << 16 | g << 8 | b;
    }
}
