package local.blockintegrations;

import java.util.function.ToDoubleFunction;
import org.bukkit.Material;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

/**
 * The XP store of the chunk loader and the mega torch (2.51.0, owner decision: the loader burns XP). Items in the fuel
 * slots are worth the same XP as in the XP burner ({@code xp-burner.values}, same refusals and enchantment bonus) and
 * are turned into XP one at a time, only when the store runs low; the owner can also put XP from his own bar in. The
 * machine then uses XP over time: {@code chunk-loader.xp-per-chunk-minute} for every chunk it holds (default 0.1 = one
 * coal per chunk and minute). Nothing comes out again except as orbs when the machine is broken, so items never turn
 * into more XP here than in the burner.
 */
final class FuelTank {
    /** Where the next item comes from (the fuel inventory on the server, a list in tests). */
    interface Source {
        /** Takes one accepted item and returns its XP value, or 0 when there is none left. */
        double takeOne();
    }

    /** XP points in the store. */
    double left;
    /** The type of the item burned last (for the menu), null when the XP came from a player's bar or nothing burns. */
    Material burning;

    /**
     * Uses {@code amount} XP. Burns as many items as needed; returns false (and empties {@link #left}) when the source
     * runs dry before the amount is covered.
     */
    boolean consume(double amount, Source source) {
        if (!(amount > 0.0D)) return true;
        while (left < amount) {
            double next = source.takeOne();
            if (!(next > 0.0D)) {
                left = 0.0D;
                burning = null;
                return false;
            }
            left += next;
        }
        left -= amount;
        return true;
    }

    /** Puts XP from a player's bar in, up to {@code capacity}; returns the points taken. */
    int deposit(int offered, int capacity) {
        int room = (int) Math.floor(Math.max(0.0D, capacity - left));
        int taken = Math.max(0, Math.min(offered, room));
        left += taken;
        return taken;
    }

    /** Chunk-ticks one game tick costs: chunks x efficiency x mode factor (player mode 10). */
    static double perTick(int chunks, double efficiency, double modeFactor) {
        return Math.max(0, chunks) * Math.max(0.0D, efficiency) * Math.max(0.0D, modeFactor);
    }

    /** XP per chunk and game tick for a rate per chunk and minute. */
    static double xpPerChunkTick(double xpPerChunkMinute) {
        return Math.max(0.0D, xpPerChunkMinute) / 1200.0D;
    }

    /** Efficiency multiplier of an Efficiency level: {@code 1 - level x step}, never below {@code floor}. */
    static double efficiency(int level, double step, double floor) {
        return Math.max(floor, 1.0D - Math.max(0, level) * Math.max(0.0D, step));
    }

    /** Game ticks the stored XP lasts at a rate in XP per tick (store plus everything in the slots); -1 when the rate is 0. */
    static long ticksLeft(double left, double inInventory, double perTick) {
        if (!(perTick > 0.0D)) return -1L;
        return (long) Math.floor((Math.max(0.0D, left) + Math.max(0.0D, inInventory)) / perTick + 1e-9);
    }

    /** Total XP value of the accepted items in an inventory. */
    static double stored(ItemStack[] contents, ToDoubleFunction<ItemStack> value) {
        double total = 0.0D;
        if (contents != null) for (ItemStack item : contents) {
            if (HarvesterStorage.empty(item)) continue;
            total += value.applyAsDouble(item) * item.getAmount();
        }
        return total;
    }

    /** A source over a live inventory: the first accepted item is taken; {@code burning} is updated on the tank. */
    static Source inventory(Inventory inventory, ToDoubleFunction<ItemStack> valueOf, FuelTank tank) {
        return () -> {
            if (inventory == null) return 0.0D;
            ItemStack[] contents = inventory.getContents();
            for (int slot = 0; slot < contents.length; slot++) {
                ItemStack item = contents[slot];
                if (HarvesterStorage.empty(item)) continue;
                double value = valueOf.applyAsDouble(item);
                if (!(value > 0.0D)) continue;
                tank.burning = item.getType();
                if (item.getAmount() <= 1) {
                    inventory.setItem(slot, null);
                } else {
                    item.setAmount(item.getAmount() - 1);
                    inventory.setItem(slot, item);
                }
                return value;
            }
            return 0.0D;
        };
    }
}
