package local.blockintegrations;

import org.bukkit.Material;

enum UtilityUpgrade {
    HIVE(Feature.HIVE, 100), PLANTER(Feature.PLANTER, 100),
    TABLE(Feature.ENCHANTING, 250), SPAWNER(Feature.SPAWNER, 1000);

    final Feature feature;
    final int baseCost;
    static final int MAX_TIER = 2;

    UtilityUpgrade(Feature feature, int baseCost) {
        this.feature = feature;
        this.baseCost = baseCost;
    }

    int cost(int tier) { return baseCost * (tier + 1) * (tier + 1); }

    static UtilityUpgrade forBlock(Material type) {
        return switch (type) {
            case BEEHIVE, BEE_NEST -> HIVE;
            case DISPENSER -> PLANTER;
            case ENCHANTING_TABLE -> TABLE;
            case SPAWNER -> SPAWNER;
            default -> null;
        };
    }

    static int guardRadius(int tier) { return 6 * tier; }

    static Material crop(int tier, Material seed) {
        if (tier < 1) return null;
        return switch (seed) {
            case WHEAT_SEEDS -> Material.WHEAT;
            case CARROT -> tier >= 2 ? Material.CARROTS : null;
            case POTATO -> tier >= 2 ? Material.POTATOES : null;
            case BEETROOT_SEEDS -> tier >= 2 ? Material.BEETROOTS : null;
            default -> null;
        };
    }

    static int offer(int vanilla, int tier, int extraShelves) {
        if (tier == 0) return vanilla;
        return Math.max(vanilla, Math.min(tier == 1 ? 50 : 100, vanilla + extraShelves * 5));
    }

    static boolean portable(int tier) { return tier == MAX_TIER; }
}
