package local.blockintegrations;

import Vystorm.vystorm_core.API;

import java.util.ArrayList;
import java.util.List;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.Container;
import org.bukkit.block.data.Ageable;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Directional;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

/**
 * Composter on a hay bale: harvests ripe crops around it, replants them with a seed from the harvest (or from its
 * container or storage) and puts the yield into a container touching the composter or hay bale, then into its own
 * storage (2.49.0, {@link HarvesterStorage}). Stays inside its own city and out of protected areas it does not stand
 * in ({@link MachineReach}).
 */
final class Harvester {
    static final int MAX_PER_RUN = 64;
    private static final BlockFace[] SIDES = {BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST, BlockFace.DOWN};

    private Harvester() {
    }

    /** Seed or crop item that replants a ripe crop; null for blocks that are not replanted crops. */
    static Material seed(Material crop) {
        return switch (crop) {
            case WHEAT -> Material.WHEAT_SEEDS;
            case CARROTS -> Material.CARROT;
            case POTATOES -> Material.POTATO;
            case BEETROOTS -> Material.BEETROOT_SEEDS;
            case NETHER_WART -> Material.NETHER_WART;
            case COCOA -> Material.COCOA_BEANS;
            default -> null;
        };
    }

    /** A replantable crop at its final growth stage. */
    static boolean ripe(BlockData data) {
        return seed(data.getMaterial()) != null && data instanceof Ageable age && age.getAge() >= age.getMaximumAge();
    }

    /** Removes one {@code seed} from the drops; true when one was found. */
    static boolean takeSeed(List<ItemStack> drops, Material seed) {
        for (ItemStack drop : drops) {
            if (drop != null && drop.getType() == seed && drop.getAmount() > 0) {
                drop.setAmount(drop.getAmount() - 1);
                return true;
            }
        }
        return false;
    }

    /** Melon or pumpkin grown by an attached stem pointing at it; a placed decoration block stays. */
    static boolean grownFruit(Block block) {
        Material stem = switch (block.getType()) {
            case MELON -> Material.ATTACHED_MELON_STEM;
            case PUMPKIN -> Material.ATTACHED_PUMPKIN_STEM;
            default -> null;
        };
        if (stem == null) return false;
        for (BlockFace face : new BlockFace[] {BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST}) {
            Block neighbour = block.getRelative(face);
            if (neighbour.getType() == stem && neighbour.getBlockData() instanceof Directional directional
                    && directional.getFacing() == face.getOppositeFace()) return true;
        }
        return false;
    }

    /** Sugar cane or bamboo segment standing on the same plant; the bottom segment keeps growing. */
    static boolean upperStalk(Block block) {
        Material type = block.getType();
        return (type == Material.SUGAR_CANE || type == Material.BAMBOO) && block.getRelative(BlockFace.DOWN).getType() == type;
    }

    /** No empty storage slot left; partly filled stacks do not count as room. */
    static boolean noFreeSlot(ItemStack[] contents) {
        if (contents == null || contents.length == 0) return false;
        for (ItemStack item : contents) {
            Material type = item == null ? Material.AIR : item.getType();
            if (type == Material.AIR || type == Material.CAVE_AIR || type == Material.VOID_AIR || item.getAmount() <= 0) return false;
        }
        return true;
    }

    /**
     * One harvesting pass; returns the number of harvested blocks, or -1 when paused because the touching container
     * has no free slot ({@code pauseWhenFull}), so the ripe crops wait instead of piling up as dropped items.
     * Main thread only.
     */
    static int run(API core, Block composter, int radius, boolean particles, boolean pauseWhenFull, HarvestProfile profile, Particles effects) {
        return run(core, composter, radius, particles, pauseWhenFull, profile, effects, null);
    }

    /**
     * As above with the harvester's own inventory (2.49.0, null = none): the yield goes into the touching container
     * first, then into {@code storage}, and only the rest drops on top. With {@code pauseWhenFull} the pass waits only
     * when both have no free slot.
     */
    static int run(API core, Block composter, int radius, boolean particles, boolean pauseWhenFull, HarvestProfile profile, Particles effects,
            Inventory storage) {
        if (profile == HarvestProfile.PAUSED) return 0;
        World world = composter.getWorld();
        List<Inventory> outputs = containers(core, composter);
        if (storage != null) outputs.add(storage);
        if (pauseWhenFull && !outputs.isEmpty() && outputs.stream().allMatch(inv -> TowerLootCapacity.isFull(inv.getStorageContents()))) return -1;
        List<ItemStack> spill = new ArrayList<>();
        List<Unseeded> unseeded = new ArrayList<>();
        int harvested = 0;
        // Protected areas (spawn/safe with building denied) stay untouched unless the harvester stands in them.
        MachineReach reach = new MachineReach(core.area().regions(), composter.getLocation());
        var city = reach.city();
        // Highest first, so upper sugar cane segments go before the ones below them.
        for (int dy = 1; dy >= -2 && harvested < MAX_PER_RUN; dy--) {
            for (int dx = -radius; dx <= radius && harvested < MAX_PER_RUN; dx++) {
                for (int dz = -radius; dz <= radius && harvested < MAX_PER_RUN; dz++) {
                    int x = composter.getX() + dx, y = composter.getY() + dy, z = composter.getZ() + dz;
                    if (y < world.getMinHeight() || y >= world.getMaxHeight() || !Places.readable(world, x >> 4, z >> 4)) continue;
                    Block block = world.getBlockAt(x, y, z);
                    if (!profile.accepts(block.getType())) continue;
                    BlockData data = block.getBlockData();
                    boolean crop = ripe(data);
                    if (!crop && !grownFruit(block) && !upperStalk(block)) continue;
                    var here = reach.at(block.getLocation());
                    if (!MachineReach.city(here).equals(city) || reach.shut(here)) continue;
                    List<ItemStack> drops = new ArrayList<>(block.getDrops());
                    boolean seeded = crop && takeSeed(drops, seed(data.getMaterial()));
                    if (pauseWhenFull && !outputs.isEmpty() && !fits(drops, outputs)) continue;
                    if (seeded) replant(block, data);
                    else if (crop) { block.setType(Material.AIR, true); unseeded.add(new Unseeded(block, data)); }
                    else block.setType(Material.AIR, true);
                    List<ItemStack> rest = drops;
                    for (Inventory output : outputs) rest = deliver(rest, output, null);
                    spill.addAll(rest);
                    if (particles && harvested < 12) effects.spawn(block.getLocation().add(.5, .5, .5));
                    harvested++;
                }
            }
        }
        if (harvested == 0) return 0;
        // A crop whose own drops had no seed (wheat sometimes) takes one from this pass's yield or the container.
        for (Unseeded open : unseeded) {
            Material seed = seed(open.ripe().getMaterial());
            if (seed != null && (takeSeed(spill, seed) || outputs.stream().anyMatch(output -> takeOne(output, seed)))) {
                // Replant from the old block data so a cocoa pod keeps facing its log.
                if (open.block().getType().isAir()) replant(open.block(), open.ripe());
            }
        }
        Location dropAt = composter.getLocation().add(.5, 1.1, .5);
        for (ItemStack rest : spill) world.dropItem(dropAt, rest);
        effects.sound(world, dropAt);
        return harvested;
    }

    /** Simulate the complete crop before changing its block or inventories. */
    static boolean fits(List<ItemStack> drops, List<Inventory> outputs) {
        List<ItemStack> remaining = new ArrayList<>(drops);
        for (Inventory output : outputs) {
            ItemStack[] slots = output.getStorageContents().clone();
            List<ItemStack> next = new ArrayList<>();
            for (ItemStack drop : remaining) {
                int left = drop.getAmount();
                for (int i = 0; i < slots.length && left > 0; i++) {
                    ItemStack stack = slots[i];
                    if (HarvesterStorage.empty(stack) || !stack.isSimilar(drop)) continue;
                    int count = Math.min(left, Math.max(0, Math.min(output.getMaxStackSize(), stack.getMaxStackSize()) - stack.getAmount()));
                    if (count == 0) continue;
                    slots[i] = stack.clone();
                    slots[i].setAmount(stack.getAmount() + count);
                    left -= count;
                }
                for (int i = 0; i < slots.length && left > 0; i++) if (HarvesterStorage.empty(slots[i])) {
                    int count = Math.min(left, Math.min(output.getMaxStackSize(), drop.getMaxStackSize()));
                    slots[i] = drop.clone();
                    slots[i].setAmount(count);
                    left -= count;
                }
                if (left > 0) { ItemStack rest = drop.clone(); rest.setAmount(left); next.add(rest); }
            }
            if (next.isEmpty()) return true;
            remaining = next;
        }
        return remaining.isEmpty();
    }

    /** Waits: every place the yield could go has no free slot; with neither a container nor a storage it never waits. */
    static boolean waiting(Inventory output, Inventory storage) {
        if (output == null && storage == null) return false;
        return (output == null || TowerLootCapacity.isFull(output.getStorageContents())) && (storage == null || TowerLootCapacity.isFull(storage.getStorageContents()));
    }

    /** Touching container first, then the harvester's own inventory; returns what fits in neither (to be dropped). */
    static List<ItemStack> deliver(List<ItemStack> yield, Inventory output, Inventory storage) {
        List<ItemStack> rest = new ArrayList<>();
        for (ItemStack item : yield) {
            if (item == null || item.getAmount() <= 0) continue;
            java.util.Collection<ItemStack> left = output == null ? List.of(item) : output.addItem(item).values();
            if (storage != null && !left.isEmpty()) {
                List<ItemStack> next = new ArrayList<>();
                for (ItemStack piece : left) next.addAll(storage.addItem(piece).values());
                left = next;
            }
            for (ItemStack piece : left) if (piece != null && piece.getAmount() > 0) rest.add(piece);
        }
        return rest;
    }

    /** Removes one {@code seed} item from an inventory; false when there is none (or no inventory). */
    private static boolean takeOne(Inventory inventory, Material seed) {
        if (inventory == null) return false;
        ItemStack one = new ItemStack(seed);
        return inventory.containsAtLeast(one, 1) && inventory.removeItem(one).isEmpty();
    }

    /**
     * One hopper step (2.49.0): moves a single item from the harvester's storage into {@code hopper}, slot by slot as a
     * vanilla hopper pulls from a chest; {@code allow} may refuse a candidate (another plugin cancelled the move).
     * Returns whether an item moved.
     */
    static boolean pullOne(Inventory storage, Inventory hopper, java.util.function.Predicate<ItemStack> allow) {
        ItemStack[] contents = storage.getContents();
        for (int slot = 0; slot < contents.length; slot++) {
            ItemStack item = contents[slot];
            if (HarvesterStorage.empty(item)) continue;
            ItemStack one = item.clone();
            one.setAmount(1);
            if (!allow.test(one)) continue;
            if (!hopper.addItem(one).isEmpty()) continue;
            if (item.getAmount() <= 1) storage.setItem(slot, null);
            else {
                item.setAmount(item.getAmount() - 1);
                storage.setItem(slot, item);
            }
            return true;
        }
        return false;
    }

    /** Hoppers touching the harvester: beside the composter, beside or below the hay bale (where containers count). */
    static List<Block> hopperSpots(Block composter) {
        List<Block> spots = new ArrayList<>();
        Block hay = composter.getRelative(BlockFace.DOWN);
        for (Block base : new Block[] {composter, hay}) {
            for (BlockFace face : SIDES) {
                if (base == composter && face == BlockFace.DOWN) continue;
                spots.add(base.getRelative(face));
            }
        }
        return spots;
    }

    private record Unseeded(Block block, BlockData ripe) {
    }

    /** Same crop again at age 0. */
    private static void replant(Block block, BlockData ripe) {
        Ageable young = (Ageable) ripe.clone();
        young.setAge(0);
        block.setBlockData(young, true);
    }

    /** First container touching the composter (sides) or its hay bale (sides and below). */
    static List<Inventory> containers(API core, Block composter) {
        List<Inventory> outputs = new ArrayList<>();
        java.util.Set<Location> seen = new java.util.HashSet<>();
        Block hay = composter.getRelative(BlockFace.DOWN);
        for (Block base : new Block[] {composter, hay}) {
            for (BlockFace face : SIDES) {
                if (base == composter && face == BlockFace.DOWN) continue;
                if (!Places.readable(composter.getWorld(), (base.getX() + face.getModX()) >> 4, (base.getZ() + face.getModZ()) >> 4)) continue;
                Block neighbor = base.getRelative(face);
                if (neighbor != null && core.compat().platform().getState(neighbor, false) instanceof Container container) {
                    if (container instanceof org.bukkit.block.Chest chest && !ChestAccess.partnerLoaded(chest)) continue;
                    Inventory inventory = container.getInventory();
                    Location identity = inventory instanceof org.bukkit.inventory.DoubleChestInventory pair
                            ? pair.getLeftSide().getLocation() : neighbor.getLocation();
                    if (seen.add(identity)) outputs.add(inventory);
                }
            }
        }
        return outputs;
    }

    /** Particle and sound hook so the pass can run without Core or a server registry in tests. */
    interface Particles {
        void spawn(Location at);

        /** Once per pass that harvested something. */
        default void sound(World world, Location at) {
            world.playSound(at, Sound.BLOCK_COMPOSTER_FILL_SUCCESS, .7f, 1.1f);
        }

        static Particles core(BlockIntegrations plugin) {
            return new Particles() {
                public void spawn(Location at) { plugin.core().particle().spawn(Particle.HAPPY_VILLAGER, at, 3, .3, .3, .3, 0, null); }
                public void sound(World world, Location at) { plugin.machineSound("combos.harvester.play-sound", at, Sound.BLOCK_COMPOSTER_FILL_SUCCESS, .7f, 1.1f); }
            };
        }
    }
}
