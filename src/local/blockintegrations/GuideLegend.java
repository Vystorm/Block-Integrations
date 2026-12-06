package local.blockintegrations;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.bukkit.Material;

/**
 * The legend of a build picture (2.52.0): one row per block type of the build that a guide entry shows, with the
 * colour the picture draws it in, how many the build needs, and how to name it. Built from the very steps the picture
 * is drawn from ({@link GuidePictures#comboSteps}, {@link GuidePictures#towerSteps}, ...), and the swatch colour comes
 * from {@link GuideColors#shade}, so legend and picture cannot drift apart ({@code GuideLegendTest}).
 *
 * <p>Rows are in build order (bottom first, as the picture builds them). Blocks whose exact type does not matter, or
 * whose state does, carry an own {@link Label} in the plugin's languages ("any full copper block", "cauldron with
 * lava"); every other block is named by the game's own translation key, so the client shows it in the player's
 * language. Pure, no server needed.
 */
final class GuideLegend {
    private GuideLegend() {
    }

    /** Own names for blocks where the vanilla name would be wrong or too narrow. Text key: {@code guide.legend.label.<key>}. */
    enum Label {
        ANY_COPPER("any-copper", "ANY FULL COPPER BLOCK"), COPPER_OR_CHAIN("copper-or-chain", "COPPER BLOCK OR CHAIN"),
        ANY_ICE("any-ice", "ANY ICE"), ANCHOR_UNCHARGED("anchor-uncharged", "RESPAWN ANCHOR, UNCHARGED"),
        LAVA_CAULDRON("lava-cauldron", "CAULDRON WITH LAVA"), ANY_CHAIN("any-chain", "ANY CHAIN"),
        ANY_CONTAINER("any-container", "ANY CONTAINER"), ANY_BUTTON("any-button", "ANY BUTTON");

        final String key;
        /** English, for the key drawn into the tutorial pictures ({@link GuideKey}). */
        final String english;

        Label(String key, String english) {
            this.key = key;
            this.english = english;
        }

        String textKey() {
            return "guide.legend.label." + key;
        }
    }

    /** A short addition after the name. Text key: {@code guide.legend.note.<key>}. */
    enum Note {
        OPTIONAL("optional", "OPTIONAL FIELD"), HEAD("head", "HEAD"), PEDESTAL("pedestal", "PEDESTAL"),
        FOUNDATION("foundation", "FOUNDATION"), RING("ring", "RING");

        final String key;
        /** English, for the key drawn into the tutorial pictures ({@link GuideKey}). */
        final String english;

        Note(String key, String english) {
            this.key = key;
            this.english = english;
        }

        String textKey() {
            return "guide.legend.note." + key;
        }
    }

    /** One legend row; {@code label} and {@code note} may be null. */
    record Row(Material material, int count, Label label, Note note) {
        /** RGB of the swatch: the top face colour of the block in the picture. */
        int swatch() {
            return GuideColors.rgb(GuideColors.shade(material, GuideColors.SHADE_TOP));
        }

        /** Map colour byte of the swatch (the same byte the picture's top faces use). */
        int swatchByte() {
            return GuideColors.shade(material, GuideColors.SHADE_TOP);
        }

        /** The game's translation key of the block, for the client to translate. */
        String translationKey() {
            return "block.minecraft." + material.name().toLowerCase(Locale.ROOT);
        }

        /** English name, the fallback of {@link #translationKey()} (and the width estimate of the label). */
        String english() {
            return TowerType.friendly(material);
        }

        /** The item the screen draws as icon: the block itself, or a stand-in where the client has no flat picture. */
        Material icon() {
            return GuideLegend.icon(material);
        }
    }

    /** One build's legend; {@code number} > 0 when the build is that number in a shared picture. */
    record Legend(int number, List<Row> rows) {
        int blockCount() {
            return rows.stream().mapToInt(Row::count).sum();
        }
    }

    /** The legend of a guide entry, or null for entries without a picture. */
    static Legend of(GuideBook.Spec spec) {
        return switch (spec.kind()) {
            case COMBO -> new Legend(0, combo(spec.combo()));
            case TOWER_PARTS -> new Legend(0, rows(GuidePictures.towerSteps(TowerType.ARCHER),
                    (material, step) -> role(TowerType.ARCHER, material), material -> material == Material.COPPER_BLOCK ? Label.ANY_COPPER : null));
            case TOWER -> new Legend(GuideBook.pictureNumber(spec.tower()), tower(spec.tower()));
            case TRAP -> new Legend(0, rows(GuidePictures.trapSteps(spec.trap()), (m, s) -> null, GuideLegend::trapLabel));
            case ANVILS, FURNACES, WORKSTATIONS -> null;
        };
    }

    /** The build steps of an entry, as its picture draws them (null without picture). */
    static List<List<GuidePictures.Cell>> steps(GuideBook.Spec spec) {
        return switch (spec.kind()) {
            case COMBO -> switch (spec.combo()) {
                case LAUNCHER -> GuidePictures.launcherSteps();
                case ITEM_LIFT -> GuidePictures.itemLiftSteps();
                default -> GuidePictures.comboSteps(spec.combo(), 0, 0);
            };
            case TOWER_PARTS -> GuidePictures.towerSteps(TowerType.ARCHER);
            case TOWER -> GuidePictures.towerSteps(spec.tower());
            case TRAP -> GuidePictures.trapSteps(spec.trap());
            case ANVILS, FURNACES, WORKSTATIONS -> null;
        };
    }

    static List<Row> combo(ComboType type) {
        return switch (type) {
            case LAUNCHER -> {
                List<List<GuidePictures.Cell>> steps = GuidePictures.launcherSteps();
                int field = steps.size() - 1; // the optional 3 x 3 slime field
                yield rows(steps, (m, s) -> s == field ? Note.OPTIONAL : null, m -> null);
            }
            case ITEM_LIFT -> rows(GuidePictures.itemLiftSteps(), (m, s) -> null, m -> comboLabel(type, m));
            default -> rows(GuidePictures.comboSteps(type, 0, 0), (m, s) -> null, m -> comboLabel(type, m));
        };
    }

    static List<Row> tower(TowerType type) {
        return rows(GuidePictures.towerSteps(type), (m, s) -> null,
                m -> type == TowerType.ARCHER && m == Material.COPPER_BLOCK ? Label.ANY_COPPER : null);
    }

    private interface PerCell<T> {
        T of(Material material, int step);
    }

    private interface PerMaterial<T> {
        T of(Material material);
    }

    /**
     * Rows of the cells of {@code steps}, in build order; the same block in a later step with another note (the
     * launcher's optional field) gets its own row.
     */
    private static List<Row> rows(List<List<GuidePictures.Cell>> steps, PerCell<Note> note,
                                  PerMaterial<Label> label) {
        Map<String, Row> rows = new LinkedHashMap<>();
        for (int step = 0; step < steps.size(); step++) {
            for (GuidePictures.Cell cell : steps.get(step)) {
                Material material = cell.material();
                Note n = note.of(material, step);
                String key = material.name() + "/" + (n == null ? "" : n.name());
                Row old = rows.get(key);
                rows.put(key, new Row(material, old == null ? 1 : old.count() + 1, label.of(material), n));
            }
        }
        return List.copyOf(rows.values());
    }

    static Label comboLabel(ComboType type, Material material) {
        if (material == Material.COPPER_BLOCK)
            return type == ComboType.FLOAT_LAUNCHER && FloatLauncherStructure.chainVariant ? Label.COPPER_OR_CHAIN : Label.ANY_COPPER;
        if (material == Material.BLUE_ICE && type == ComboType.BOOSTER) return Label.ANY_ICE;
        if (material == Material.RESPAWN_ANCHOR && type == ComboType.CHUNK_LOADER) return Label.ANCHOR_UNCHARGED;
        if (material == Material.LAVA_CAULDRON) return Label.LAVA_CAULDRON;
        if (Chains.is(material)) return Label.ANY_CHAIN;
        if (material == Material.CHEST && type == ComboType.ITEM_LIFT) return Label.ANY_CONTAINER;
        return null;
    }

    static Label trapLabel(Material material) {
        return material.name().endsWith("_BUTTON") ? Label.ANY_BUTTON : null;
    }

    /** The part of a tower a block is (for the "how a tower is built" entry). */
    static Note role(TowerType type, Material material) {
        if (material == type.core) return Note.HEAD;
        if (material == type.pedestal) return Note.PEDESTAL;
        if (material == type.foundation) return Note.FOUNDATION;
        if (material == type.ring) return Note.RING;
        return null;
    }

    /**
     * Stand-in icons for blocks the client has no flat picture of (Core draws screen icons from the client's flat item
     * and block textures; these would show as paper): the plates show the block they are made of, the heads their mob's
     * spawn egg, the lava cauldron a lava bucket, the chest a chest minecart. {@code GuideLegendTest} checks every icon
     * against Core's sprite list.
     */
    static final Map<Material, Material> ICONS = Map.ofEntries(
            Map.entry(Material.LIGHT_WEIGHTED_PRESSURE_PLATE, Material.GOLD_BLOCK),
            Map.entry(Material.HEAVY_WEIGHTED_PRESSURE_PLATE, Material.IRON_BLOCK),
            Map.entry(Material.STONE_BUTTON, Material.STONE),
            Map.entry(Material.LAVA_CAULDRON, Material.LAVA_BUCKET),
            Map.entry(Material.CHEST, Material.CHEST_MINECART),
            Map.entry(Material.ZOMBIE_HEAD, Material.ZOMBIE_SPAWN_EGG),
            Map.entry(Material.SKELETON_SKULL, Material.SKELETON_SPAWN_EGG),
            Map.entry(Material.CREEPER_HEAD, Material.CREEPER_SPAWN_EGG),
            Map.entry(Material.WITHER_SKELETON_SKULL, Material.WITHER_SKELETON_SPAWN_EGG),
            Map.entry(Material.PIGLIN_HEAD, Material.PIGLIN_SPAWN_EGG),
            Map.entry(Material.DRAGON_HEAD, Material.ENDER_DRAGON_SPAWN_EGG));

    /**
     * The icon of a block: a stand-in from {@link #ICONS} or the block. The player head stays PLAYER_HEAD here; the
     * screen hands it to Core as an item stack ({@link #screenIcon}), which Core 0.71.0+ draws as the default face.
     */
    static Material icon(Material material) {
        return ICONS.getOrDefault(material, material);
    }

    /** What the screen passes to Core's icon widget (server only: an ItemStack needs the item registry). */
    static Object screenIcon(Object icon) {
        return icon == Material.PLAYER_HEAD ? new org.bukkit.inventory.ItemStack(Material.PLAYER_HEAD) : icon;
    }

    /** Every legend of the guide by entry id, in guide order (entries with a picture only). */
    static Map<String, Legend> all() {
        Map<String, Legend> out = new LinkedHashMap<>();
        for (GuideBook.Spec spec : GuideBook.SPECS) {
            Legend legend = of(spec);
            if (legend != null) out.put(spec.id(), legend);
        }
        return out;
    }

    /**
     * The text guide's line for a build without picture (dialog, chat; 2.52.0): "Blocks: 2× Diamond Block, 1× Cauldron
     * with lava". Vanilla names stay translatable (the client shows its language, flat texts get the English fallback).
     */
    static net.kyori.adventure.text.Component line(Vystorm.vystorm_core.lang.Lang lang, org.bukkit.command.CommandSender viewer, Legend legend) {
        net.kyori.adventure.text.Component blocks = net.kyori.adventure.text.Component.empty();
        for (int i = 0; i < legend.rows().size(); i++) {
            Row row = legend.rows().get(i);
            if (i > 0) blocks = blocks.append(net.kyori.adventure.text.Component.text(", "));
            blocks = blocks.append(net.kyori.adventure.text.Component.text(row.count() + "× "));
            blocks = blocks.append(row.label() != null ? net.kyori.adventure.text.Component.text(lang.plain(viewer, row.label().textKey()))
                    : net.kyori.adventure.text.Component.translatable(row.translationKey(), row.english()));
            if (row.note() != null) blocks = blocks.append(net.kyori.adventure.text.Component.text(" (" + lang.plain(viewer, row.note().textKey()) + ")"));
        }
        return lang.component(viewer, "guide.legend.line", "blocks", blocks);
    }

    /** The legend of a combo, tower or trap type. */
    static Legend of(ComboType type) {
        return new Legend(0, combo(type));
    }

    static Legend of(TowerType type) {
        return new Legend(0, tower(type));
    }

    static Legend of(TrapStructure.Type type) {
        return new Legend(0, rows(GuidePictures.trapSteps(type), (m, s) -> null, GuideLegend::trapLabel));
    }

    /** The rows of a legend as plain English text ("2x Diamond Block"), for logs and tests. */
    static List<String> english(Legend legend) {
        List<String> out = new ArrayList<>();
        for (Row row : legend.rows()) out.add(row.count() + "x " + row.english());
        return out;
    }
}
