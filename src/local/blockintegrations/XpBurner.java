package local.blockintegrations;

import java.util.LinkedHashMap;
import java.util.Map;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BlockStateMeta;
import org.bukkit.inventory.meta.ItemMeta;

/** Prices and one-stack burn cycles for the grindstone on lapis. */
final class XpBurner {
    static final Map<String, Double> DEFAULT_VALUES = defaults();

    private static Map<String, Double> defaults() {
        var stream = java.util.Objects.requireNonNull(XpBurner.class.getResourceAsStream("/xp-burner-values.yml"));
        try (var reader = new java.io.InputStreamReader(stream, java.nio.charset.StandardCharsets.UTF_8)) {
            var yaml = new org.bukkit.configuration.file.YamlConfiguration();
            yaml.load(reader);
            Map<String, Double> values = new LinkedHashMap<>();
            for (String key : yaml.getKeys(false)) values.put(key, yaml.getDouble(key));
            return Map.copyOf(values);
        } catch (java.io.IOException | org.bukkit.configuration.InvalidConfigurationException failure) {
            throw new IllegalStateException("Cannot load xp-burner-values.yml", failure);
        }
    }

    record Settings(MaterialValues values, double defaultValue, double enchantBonusPerLevel, double enchantBonusMax,
            long baseCycleTicks, double baseBudget, double budgetPerLevel, int baseCapacity, int capacityPerLevel,
            int baseSlots, int slotsPerLevel) {}

    /** Work already spent on an unfinished item, in XP-equivalent units. */
    record Progress(int slot, String material, double price, double work) {
        double applied(int currentSlot, ItemStack item, double currentPrice) {
            return slot == currentSlot && item.getType().name().equals(material) && price == currentPrice
                    && work > 0 && work < price ? work : 0;
        }
    }

    private XpBurner() {}

    static double budget(Settings settings, int level) {
        return settings.baseBudget() + Math.max(0, level) * settings.budgetPerLevel();
    }

    static int slots(Settings settings, int level) {
        long total = settings.baseSlots() + (long) Math.max(0, level) * settings.slotsPerLevel();
        return HarvesterStorage.boundedSlots((int) Math.min(54, total));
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
        double base = settings.values().value(item.getType(), settings.defaultValue());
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

    static int first(Settings settings, ItemStack[] contents) {
        for (int i = 0; i < contents.length; i++) if (value(settings, contents[i]) > 0) return i;
        return -1;
    }

    private static int wholeItems(double work, double price) {
        return (int) Math.floor(Math.nextUp(work / price));
    }

    static double xpPerMinute(double price, int stackLimit, double budget, long ticks) {
        int count = Math.min(stackLimit, wholeItems(budget, price));
        double cycles = count == 0 ? Math.ceil(Math.nextDown(price / budget)) : 1;
        return Math.max(1, count) * price * 1200 / (ticks * cycles);
    }

    static void cycle(Settings settings, Inventory input, FuelMachines.State state, double budget, int capacity) {
        if (input == null || state.xp >= capacity) return;
        ItemStack[] contents = input.getContents();
        int slot = first(settings, contents);
        if (slot < 0) {
            state.progress = null;
            return;
        }
        ItemStack item = contents[slot];
        double price = value(settings, item);
        double work = budget + (state.progress == null ? 0 : state.progress.applied(slot, item, price));
        int stackSize = Math.min(item.getAmount(), item.getMaxStackSize());
        int take = Math.min(stackSize, wholeItems(work, price));
        if (take == 0) {
            state.progress = new Progress(slot, item.getType().name(), price, work);
            return;
        }
        state.progress = null;
        take = Math.min(take, (int) Math.ceil((capacity - state.xp) / price));
        state.xp = Math.min(capacity, state.xp + take * price);
        if (take == item.getAmount()) input.setItem(slot, null);
        else {
            item.setAmount(item.getAmount() - take);
            input.setItem(slot, item);
        }
    }

    /** Whole points that can be taken out of a fractional store. */
    static int whole(double stored) {
        return (int) Math.floor(Math.max(0.0D, stored) + 1e-9);
    }
}
