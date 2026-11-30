package local.blockintegrations;

import java.util.Locale;
import org.bukkit.Material;

/**
 * The throwable grenades (2.50.0): a snowball marked by its id in the item's persistent data, crafted from one TNT in
 * the middle and eight of {@link #ingredient} around it. {@link #material} is what a fill grenade pours (grass: dirt
 * with a grass block on top of each column) or what a seed grenade plants.
 */
enum GrenadeType {
    FILL_DIRT(Kind.FILL, Material.DIRT, Material.DIRT, "dirt", "dirt", "dirt", null),
    FILL_SAND(Kind.FILL, Material.SAND, Material.SAND, "sand", "sand", "sand", null),
    FILL_STONE(Kind.FILL, Material.STONE, Material.STONE, "stone", "stone", "stone", null),
    FILL_DEEPSLATE(Kind.FILL, Material.DEEPSLATE, Material.DEEPSLATE, "deepslate", "deepslate_top", "deepslate_top", null),
    FILL_GRASS(Kind.FILL, Material.GRASS_BLOCK, Material.DIRT, "grass_block_side", "grass_block_top", "dirt", null),
    DIG(Kind.DIG, Material.FLINT, Material.AIR, "gravel", "gravel", "gravel", null),
    GROWTH(Kind.GROWTH, Material.BONE_MEAL, Material.AIR, "moss_block", "moss_block", "moss_block", "dandelion"),
    SEED_WHEAT(Kind.SEED, Material.WHEAT_SEEDS, Material.WHEAT, "dirt", "farmland_moist", "dirt", "wheat_stage7"),
    SEED_CARROT(Kind.SEED, Material.CARROT, Material.CARROTS, "dirt", "farmland_moist", "dirt", "carrots_stage3"),
    SEED_POTATO(Kind.SEED, Material.POTATO, Material.POTATOES, "dirt", "farmland_moist", "dirt", "potatoes_stage3"),
    SEED_BEETROOT(Kind.SEED, Material.BEETROOT_SEEDS, Material.BEETROOTS, "dirt", "farmland_moist", "dirt", "beetroots_stage3"),
    LIGHT(Kind.LIGHT, Material.TORCH, Material.TORCH, "glowstone", "glowstone", "glowstone", "torch");

    /** What happens on impact; each kind has its own switch {@code grenades.<kind>.enabled}. */
    enum Kind {
        FILL, DIG, GROWTH, SEED, LIGHT;

        /** Config section below {@code grenades.}. */
        String section() { return this == SEED ? "seeds" : name().toLowerCase(Locale.ROOT); }

        Feature feature() {
            return switch (this) {
                case FILL -> Feature.GRENADES_FILL;
                case DIG -> Feature.GRENADES_DIG;
                case GROWTH -> Feature.GRENADES_GROWTH;
                case SEED -> Feature.GRENADES_SEEDS;
                case LIGHT -> Feature.GRENADES_LIGHT;
            };
        }
    }

    final Kind kind;
    final Material ingredient, material;
    /**
     * Vanilla block textures ({@code minecraft:block/<name>}) the item model refers to: sides, top, bottom and an
     * optional small plant on top (null for none). No texture of our own.
     */
    final String side, top, bottom, plant;

    GrenadeType(Kind kind, Material ingredient, Material material, String side, String top, String bottom, String plant) {
        this.kind = kind;
        this.ingredient = ingredient;
        this.material = material;
        this.side = side;
        this.top = top;
        this.bottom = bottom;
        this.plant = plant;
    }

    /** Stable id in the item data, the recipe key and the model: {@code fill_dirt}, {@code dig}, ... */
    String id() { return name().toLowerCase(Locale.ROOT); }

    /** Language key of the item name. */
    String nameKey() { return "grenade.name." + id().replace('_', '-'); }

    /** Language key of the lore lines (one text per kind). */
    String loreKey() { return "grenade.lore." + kind.section(); }

    static GrenadeType byId(String id) {
        if (id == null) return null;
        for (GrenadeType type : values()) if (type.id().equals(id)) return type;
        return null;
    }
}
