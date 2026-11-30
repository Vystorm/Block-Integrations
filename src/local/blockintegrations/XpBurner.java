package local.blockintegrations;

import java.util.LinkedHashMap;
import java.util.Map;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BlockStateMeta;
import org.bukkit.inventory.meta.ItemMeta;

/**
 * Grindstone on a lapis block (2.51.0): burns the items in its input one after another into XP points stored in the
 * block. Values come from {@code xp-burner.values} (XP points per item) and are deliberately low for bulk blocks and
 * crops, so a cobblestone or crop farm does not turn into an XP farm: points are kept as a fraction and add up. Every
 * cycle burns up to "Parallel" items; "Speed" shortens the cycle, "Capacity" raises the store. A full store pauses the
 * burner. Items the table does not know, and containers or bundles with something inside, are never burned.
 */
final class XpBurner {
    /**
     * Default XP points per item: kept at or below what vanilla gives for smelting the raw form or the ore of the same
     * thing (iron 0.5 against 0.7 for smelting raw iron, stone-like blocks 0.02 against 0.1 for smelting cobblestone).
     */
    static final Map<String, Double> DEFAULT_VALUES = defaults();

    private static Map<String, Double> defaults() {
        Map<String, Double> v = new LinkedHashMap<>();
        for (String bulk : new String[] {"cobblestone", "stone", "cobbled_deepslate", "deepslate", "andesite", "diorite", "granite",
                "tuff", "netherrack", "dirt", "sand", "red_sand", "gravel", "cactus", "sugar_cane", "carrot", "potato", "beetroot"})
            v.put(bulk, 0.02D);
        v.put("wheat", 0.03D);
        v.put("pumpkin", 0.03D);
        v.put("melon_slice", 0.01D);
        v.put("kelp", 0.01D);
        v.put("bamboo", 0.005D);
        v.put("*_log", 0.05D);
        v.put("*_planks", 0.01D);
        v.put("rotten_flesh", 0.05D);
        v.put("bone", 0.05D);
        v.put("string", 0.05D);
        v.put("spider_eye", 0.05D);
        v.put("gunpowder", 0.08D);
        v.put("ender_pearl", 0.3D);
        v.put("blaze_rod", 0.3D);
        v.put("coal", 0.1D);
        v.put("charcoal", 0.1D);
        v.put("coal_block", 0.9D);
        v.put("dried_kelp_block", 0.04D);
        v.put("blaze_powder", 0.15D);
        v.put("*_wood", 0.05D);
        v.put("*_stem", 0.05D);
        v.put("*_hyphae", 0.05D);
        v.put("stick", 0.005D);
        v.put("redstone_block", 1.8D);
        v.put("lapis_block", 1.35D);
        v.put("iron_block", 4.5D);
        v.put("gold_block", 6.3D);
        v.put("diamond_block", 7.2D);
        v.put("emerald_block", 7.2D);
        v.put("amethyst_shard", 0.1D);
        v.put("lapis_lazuli", 0.15D);
        v.put("quartz", 0.15D);
        v.put("redstone", 0.2D);
        v.put("copper_ingot", 0.4D);
        v.put("raw_copper", 0.4D);
        v.put("iron_ingot", 0.5D);
        v.put("raw_iron", 0.5D);
        v.put("gold_ingot", 0.7D);
        v.put("raw_gold", 0.7D);
        v.put("diamond", 0.8D);
        v.put("emerald", 0.8D);
        v.put("netherite_scrap", 1.5D);
        return java.util.Collections.unmodifiableMap(v);
    }

    /** Settings of all burners (config, read on start and reload). */
    record Settings(MaterialValues values, double defaultValue, double enchantBonusPerLevel, double enchantBonusMax,
            long baseCycleTicks, int baseParallel, int parallelPerLevel, int baseCapacity, int capacityPerLevel) {
    }

    private XpBurner() {
    }

    /** Items per cycle at a Parallel level. */
    static int parallel(Settings settings, int level) {
        return Math.max(1, settings.baseParallel() + Math.max(0, level) * Math.max(0, settings.parallelPerLevel()));
    }

    /** XP point store at a Capacity level. */
    static int capacity(Settings settings, int level) {
        return XpCollector.capacity(settings.baseCapacity(), settings.capacityPerLevel(), level);
    }

    /**
     * XP points one item of this stack is worth, 0 when it is refused: not in the table (and no default), or a
     * container or bundle with contents. Enchantments add {@code enchantBonusPerLevel} per level, at most
     * {@code enchantBonusMax}.
     */
    static double value(Settings settings, ItemStack item) {
        if (HarvesterStorage.empty(item)) return 0.0D;
        double base = settings.values().value(item.getType());
        if (!(base > 0.0D)) base = Math.max(0.0D, settings.defaultValue());
        if (!(base > 0.0D)) return 0.0D;
        if (hasContents(item)) return 0.0D;
        int levels = 0;
        try {
            for (int level : item.getEnchantments().values()) levels += Math.max(0, level);
        } catch (RuntimeException noMeta) {
            levels = 0;
        }
        if (levels > 0) base += Math.min(settings.enchantBonusMax(), levels * settings.enchantBonusPerLevel());
        return base;
    }

    /** A shulker box, chest, barrel ... item with something inside, or a bundle with items. */
    static boolean hasContents(ItemStack item) {
        if (!item.hasItemMeta()) return false;
        ItemMeta meta = item.getItemMeta();
        if (meta instanceof BlockStateMeta state && state.hasBlockState()
                && state.getBlockState() instanceof org.bukkit.inventory.InventoryHolder holder) {
            for (ItemStack inside : holder.getInventory().getContents()) if (!HarvesterStorage.empty(inside)) return true;
        }
        try {
            if (meta instanceof org.bukkit.inventory.meta.BundleMeta bundle && bundle.hasItems()) return true;
        } catch (LinkageError olderApi) {
            // no bundles on this server
        }
        return false;
    }

    /**
     * One cycle: burns up to {@code parallel} single items (first slot first) while the store has room; returns the
     * new stored amount. A full store burns nothing. The input is changed in place.
     */
    static double cycle(Settings settings, Inventory input, double stored, int parallel, int capacity) {
        if (input == null || stored >= capacity) return stored;
        int burnt = 0;
        ItemStack[] contents = input.getContents();
        for (int slot = 0; slot < contents.length && burnt < parallel; slot++) {
            ItemStack item = contents[slot];
            if (HarvesterStorage.empty(item)) continue;
            double each = value(settings, item);
            if (!(each > 0.0D)) continue;
            int take = Math.min(parallel - burnt, item.getAmount());
            for (int i = 0; i < take && stored < capacity; i++) {
                stored = Math.min(capacity, stored + each);
                burnt++;
                if (item.getAmount() <= 1) {
                    input.setItem(slot, null);
                    break;
                }
                item.setAmount(item.getAmount() - 1);
                input.setItem(slot, item);
            }
            if (stored >= capacity) break;
        }
        return stored;
    }

    /** Whole points that can be taken out of a fractional store. */
    static int whole(double stored) {
        return (int) Math.floor(Math.max(0.0D, stored) + 1e-9);
    }
}
