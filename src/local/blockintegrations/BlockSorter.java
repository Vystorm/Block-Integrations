package local.blockintegrations;

import Vystorm.vystorm_core.API;
import Vystorm.vystorm_core.compat.dialog.DialogButton;
import Vystorm.vystorm_core.compat.dialog.DialogRequest;

import Vystorm.vystorm_core.compat.dialog.DialogBody;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.Chest;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.inventory.DoubleChestInventory;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Chest sorter and vacuum of {@link BlockIntegrations}: sorting a player's items into nearby chests and sucking up dropped items. Server thread only unless a method says otherwise. */
final class BlockSorter {
    private final BlockIntegrations b;

    BlockSorter(BlockIntegrations b) { this.b = b; }

    /** The player's chest order, or none while sort-locks.enabled is off. */
    private ChestPreferences.Preferences chestOrder(Player player) {
        return b.on(Feature.SORT_LOCKS) ? b.chestPreferences.read(player.getPersistentDataContainer()) : new ChestPreferences.Preferences(List.of(), null);
    }

    void sortInventory(Player player, Block copperBlock, int effectiveRadius) {
        PlayerInventory playerInventory = player.getInventory();
        // sort-locks.enabled off: locks and chest order stay stored but are not applied
        boolean locks = b.on(Feature.SORT_LOCKS);
        Set<Integer> lockedSlots = locks ? b.sortSlotLocks.read(player.getPersistentDataContainer()) : Set.of();
        Set<Material> lockedItems = locks ? b.sortItemLocks.read(player.getPersistentDataContainer()) : Set.of();
        if (!hasItemsToSort(playerInventory, lockedSlots, lockedItems)) {
            if (b.showNothingMessage) b.lang.send(player, "sort-no-items");
            return;
        }

        List<BlockIntegrations.ChestTarget> targets = orderChestTargets(findNearbyChests(player.getUniqueId(), copperBlock, effectiveRadius),
                chestOrder(player));
        if (targets.isEmpty()) {
            sendNothingMessage(player);
            return;
        }

        int movedItems = 0;
        Set<String> usedChests = new HashSet<>();

        boolean matched = false;
        for (int slot = BlockIntegrations.FIRST_MAIN_INVENTORY_SLOT; slot <= BlockIntegrations.LAST_MAIN_INVENTORY_SLOT; slot++) {
            if (lockedSlots.contains(slot)) continue;
            ItemStack original = playerInventory.getItem(slot);
            if (!SortItemLocks.canSort(original, lockedItems)) continue;

            ItemStack remaining = original.clone();
            for (BlockIntegrations.ChestTarget target : targets) {
                if (!ChestAccess.allowed(player, target.inventory()) || !target.catchAll() && !containsSimilarItem(target.inventory(), remaining)) continue;

                matched = true;
                int before = remaining.getAmount();
                Map<Integer, ItemStack> leftovers = target.inventory().addItem(remaining.clone());
                remaining = combineLeftovers(leftovers);
                int after = BlockIntegrations.isEmpty(remaining) ? 0 : remaining.getAmount();

                if (after < before) {
                    movedItems += before - after;
                    usedChests.add(target.key());
                }
                if (after == 0) break;
            }

            playerInventory.setItem(slot, BlockIntegrations.isEmpty(remaining) ? null : remaining);
        }

        if (movedItems == 0) {
            if (b.showNothingMessage) b.lang.send(player, matched ? "sort-no-space" : "sorter.nothing");
            return;
        }

        b.core().compat().platform().sendActionBar(player, b.lang.component(player, "sorter.success", "moved", movedItems, "chests", usedChests.size()));
    }

    void vacuumDroppedItems(Player player, Block copperBlock, int effectiveRadius) {
        List<Item> droppedItems = droppedItems(b.core(), copperBlock, effectiveRadius);

        if (droppedItems.isEmpty()) {
            sendVacuumNothingMessage(player);
            return;
        }

        List<BlockIntegrations.ChestTarget> targets = orderChestTargets(findNearbyChests(player.getUniqueId(), copperBlock, effectiveRadius),
                chestOrder(player));
        boolean usePlayerInventory = targets.isEmpty();
        int movedItems = 0;
        Set<String> usedChests = new HashSet<>();

        int total = droppedItems.stream().mapToInt(item -> item.getItemStack().getAmount()).sum();
        if (!usePlayerInventory)
            movedItems = moveIntoChests(droppedItems, targets, inventory -> ChestAccess.allowed(player, inventory), usedChests);
        if (usePlayerInventory || player.isSneaking()) {
            for (Item droppedItem : droppedItems) {
                if (!droppedItem.isValid()) continue;
                ItemStack original = droppedItem.getItemStack();
                if (BlockIntegrations.isEmpty(original)) continue;
                ItemStack remaining = addToMainInventory(player.getInventory(), original.clone());
                movedItems += settle(droppedItem, original, remaining);
            }
        }

        if (movedItems == 0) {
            if (b.showVacuumNothingMessage) b.core().compat().platform().sendActionBar(player, b.lang.component(player, "vacuum-result", "moved", 0, "left", total));
            return;
        }

        b.core().compat().platform().sendActionBar(player, b.lang.component(player, "vacuum-result", "moved", movedItems, "left", total - movedItems));
    }

    /**
     * Dropped items within the radius around the top of the copper block, nearest first. Items lying in a protected
     * area (spawn/safe with building denied) stay unless the plate stands in it. One bounded entity query.
     */
    static List<Item> droppedItems(API core, Block copperBlock, int effectiveRadius) {
        Location center = copperBlock.getLocation().add(0.5D, 1.0D, 0.5D);
        double radiusSquared = (double) effectiveRadius * effectiveRadius;
        List<Item> droppedItems = new ArrayList<>();
        MachineReach reach = null;
        for (org.bukkit.entity.Entity entity : Places.nearby(org.bukkit.entity.Entity.class, center, effectiveRadius, effectiveRadius, effectiveRadius,
                null, () -> copperBlock.getWorld().getNearbyEntities(center, effectiveRadius, effectiveRadius, effectiveRadius))) {
            if (!(entity instanceof Item item) || !item.isValid() || item.getLocation().distanceSquared(center) > radiusSquared) continue;
            if (item.getOwner() != null || item.getThrower() != null && item.getTicksLived() < 40) continue;
            if (reach == null) reach = new MachineReach(core.area().regions(), copperBlock.getLocation());
            if (!reach.shut(item.getLocation())) droppedItems.add(item);
        }
        droppedItems.sort(Comparator.comparingDouble(item -> item.getLocation().distanceSquared(center)));
        return droppedItems;
    }

    /**
     * Each dropped item goes into the targets in order, but only into chests that already hold a similar item and that
     * {@code allowed} accepts; what moved leaves the ground. Returns the number of items moved; {@code usedChests} (may
     * be null) collects the chests that got something.
     */
    static int moveIntoChests(List<Item> droppedItems, List<BlockIntegrations.ChestTarget> targets, java.util.function.Predicate<Inventory> allowed,
            Set<String> usedChests) {
        int movedItems = 0;
        for (Item droppedItem : droppedItems) {
            ItemStack original = droppedItem.getItemStack();
            if (BlockIntegrations.isEmpty(original)) continue;
            ItemStack remaining = original.clone();
            for (BlockIntegrations.ChestTarget target : targets) {
                if (!allowed.test(target.inventory()) || !target.catchAll() && !containsSimilarItem(target.inventory(), remaining)) continue;
                int before = remaining.getAmount();
                remaining = combineLeftovers(target.inventory().addItem(remaining.clone()));
                int after = BlockIntegrations.isEmpty(remaining) ? 0 : remaining.getAmount();
                if (after < before && usedChests != null) usedChests.add(target.key());
                if (after == 0) break;
            }
            movedItems += settle(droppedItem, original, remaining);
        }
        return movedItems;
    }

    /** Removes the item entity or leaves the rest on the ground; returns how many items moved. */
    private static int settle(Item droppedItem, ItemStack original, ItemStack remaining) {
        int remainingAmount = BlockIntegrations.isEmpty(remaining) ? 0 : remaining.getAmount();
        if (remainingAmount == 0) droppedItem.remove();
        else droppedItem.setItemStack(remaining);
        return original.getAmount() - remainingAmount;
    }

    /**
     * One automatic vacuum run (2.49.0): the same items and chests as a jump on the plate, the owner's chest order and
     * city rights, but never a player's inventory and no message. Chests are only looked up when something lies
     * around; their positions are kept for a while ({@link VacuumAutomation.Chests}).
     */
    int vacuumAutomatic(Block copperBlock, int effectiveRadius, UUID owner, VacuumAutomation.Chests chests, long now) {
        if (owner == null || !CopperMaterials.isFullBuildingBlock(copperBlock.getType())) return 0;
        List<Item> droppedItems = droppedItems(b.core(), copperBlock, effectiveRadius);
        if (droppedItems.isEmpty()) return 0;
        List<BlockIntegrations.ChestTarget> targets;
        if (chests.fresh(now)) {
            targets = revalidate(chests.blocks, owner, copperBlock);
        } else {
            targets = findNearbyChests(owner, copperBlock, effectiveRadius);
            chests.store(targets.stream().map(BlockIntegrations.ChestTarget::block).toList(), now);
        }
        if (targets.isEmpty()) return 0;
        orderChestTargets(targets, ownerChestOrder(owner));
        World world = copperBlock.getWorld();
        return moveIntoChests(droppedItems, targets, inventory -> ChestAccess.allowed(owner, world, inventory), null);
    }

    private ChestPreferences.Preferences ownerChestOrder(UUID owner) {
        if (!b.on(Feature.SORT_LOCKS)) return new ChestPreferences.Preferences(List.of(), null);
        Player online = Bukkit.getPlayer(owner);
        if (online != null && Places.mine(online)) b.ownerChestOrders.put(owner, b.chestPreferences.read(online.getPersistentDataContainer()));
        return b.ownerChestOrders.getOrDefault(owner, new ChestPreferences.Preferences(List.of(), null));
    }

    /** The chests of an earlier scan that still qualify, with their distance to the copper block. */
    private List<BlockIntegrations.ChestTarget> revalidate(List<Block> blocks, UUID actor, Block origin) {
        MachineReach reach = new MachineReach(b.core().area().regions(), origin.getLocation());
        Map<String, BlockIntegrations.ChestTarget> unique = new HashMap<>();
        for (Block block : blocks) {
            int dx = block.getX() - origin.getX(), dy = block.getY() - origin.getY(), dz = block.getZ() - origin.getZ();
            BlockIntegrations.ChestTarget target = chestTarget(block, dx * dx + dy * dy + dz * dz, actor, reach);
            if (target != null) unique.merge(target.key(), target, (a, b) -> a.distanceSquared() <= b.distanceSquared() ? a : b);
        }
        List<BlockIntegrations.ChestTarget> targets = new ArrayList<>(unique.values());
        targets.sort(Comparator.comparingInt(BlockIntegrations.ChestTarget::distanceSquared).thenComparing(BlockIntegrations.ChestTarget::key));
        return targets;
    }

    private ItemStack addToMainInventory(PlayerInventory inventory, ItemStack original) {
        ItemStack remaining = original.clone();

        for (int slot = BlockIntegrations.FIRST_MAIN_INVENTORY_SLOT; slot <= BlockIntegrations.LAST_MAIN_INVENTORY_SLOT; slot++) {
            ItemStack existing = inventory.getItem(slot);
            if (BlockIntegrations.isEmpty(existing) || !existing.isSimilar(remaining)) continue;

            int maximum = Math.min(existing.getMaxStackSize(), inventory.getMaxStackSize());
            int free = Math.max(0, maximum - existing.getAmount());
            if (free == 0) continue;

            int moved = Math.min(free, remaining.getAmount());
            existing.setAmount(existing.getAmount() + moved);
            inventory.setItem(slot, existing);
            remaining.setAmount(remaining.getAmount() - moved);
            if (remaining.getAmount() == 0) return null;
        }

        for (int slot = BlockIntegrations.FIRST_MAIN_INVENTORY_SLOT; slot <= BlockIntegrations.LAST_MAIN_INVENTORY_SLOT; slot++) {
            if (!BlockIntegrations.isEmpty(inventory.getItem(slot))) continue;

            int maximum = Math.min(remaining.getMaxStackSize(), inventory.getMaxStackSize());
            int moved = Math.min(maximum, remaining.getAmount());
            ItemStack placed = remaining.clone();
            placed.setAmount(moved);
            inventory.setItem(slot, placed);
            remaining.setAmount(remaining.getAmount() - moved);
            if (remaining.getAmount() == 0) return null;
        }

        return remaining;
    }

    boolean hasItemsToSort(PlayerInventory inventory, Set<Integer> lockedSlots, Set<Material> lockedItems) {
        for (int slot = BlockIntegrations.FIRST_MAIN_INVENTORY_SLOT; slot <= BlockIntegrations.LAST_MAIN_INVENTORY_SLOT; slot++) {
            if (!lockedSlots.contains(slot) && SortItemLocks.canSort(inventory.getItem(slot), lockedItems)) return true;
        }
        return false;
    }

    void confirm(Player player, String title, Component question, java.util.function.Predicate<Player> allowed,
                 java.util.function.Consumer<Player> yes, java.util.function.Consumer<Player> cancel) {
        if (!allowed.test(player)) return;
        b.core.dialogs().open(b.host(), player, new DialogRequest(b.lang.component(player, title),
                List.of(DialogBody.plainMessage(question)), List.of(),
                List.of(new DialogButton(b.lang.component(player, "chest-priority.menu.confirm-button"), (p, r) -> {
                    if (allowed.test(p)) yes.accept(p);
                }), new DialogButton(b.lang.component(player, "qol.cancel"), (p, r) -> cancel.accept(p))),
                p -> p.isOnline() && allowed.test(p), () -> {}));
    }

    private List<BlockIntegrations.ChestTarget> orderChestTargets(List<BlockIntegrations.ChestTarget> targets, ChestPreferences.Preferences preferences) {
        if (preferences.catchAll()) targets.replaceAll(target ->
                ChestPreferences.rank(target.key(), preferences) == ChestPreferences.MAX_PREFERRED + 1
                        ? new BlockIntegrations.ChestTarget(target.inventory(), target.distanceSquared(), target.key(), target.block(), true) : target);
        targets.sort(Comparator.comparingInt((BlockIntegrations.ChestTarget target) -> ChestPreferences.rank(target.key(), preferences))
                .thenComparingInt(BlockIntegrations.ChestTarget::distanceSquared).thenComparing(BlockIntegrations.ChestTarget::key));
        return targets;
    }

    /** Chests within the radius that {@code actor} may fill (player on the plate, or the owner of an automatic vacuum). */
    private List<BlockIntegrations.ChestTarget> findNearbyChests(UUID actor, Block origin, int searchRadius) {
        World world = origin.getWorld();
        int radiusSquared = searchRadius * searchRadius;
        Map<String, BlockIntegrations.ChestTarget> uniqueTargets = new HashMap<>();
        // Chests in a protected area the sorter or vacuum does not stand in are left out (one lookup per chest).
        MachineReach reach = new MachineReach(b.core().area().regions(), origin.getLocation());

        // 2.49.0: the chests of the loaded chunks in reach instead of every block of the sphere (a radius of 20 read
        // about 33,000 blocks per jump, up to 37 ms); the same chests come out.
        for (int chunkX = (origin.getX() - searchRadius) >> 4; chunkX <= (origin.getX() + searchRadius) >> 4; chunkX++) {
            for (int chunkZ = (origin.getZ() - searchRadius) >> 4; chunkZ <= (origin.getZ() + searchRadius) >> 4; chunkZ++) {
                if (!Places.readable(world, chunkX, chunkZ)) continue;
                for (org.bukkit.block.BlockState state : BukkitFeatures.chestStates(world.getChunkAt(chunkX, chunkZ))) {
                    int x = state.getX() - origin.getX(), y = state.getY() - origin.getY(), z = state.getZ() - origin.getZ();
                    int distanceSquared = x * x + y * y + z * z;
                    if (distanceSquared > radiusSquared) continue;
                    Block block = state.getBlock();
                    if (!isAllowedChest(block.getType())) continue;
                    BlockIntegrations.ChestTarget candidate = chestTarget(block, distanceSquared, actor, reach);
                    if (candidate == null) continue;
                    uniqueTargets.merge(candidate.key(), candidate,
                            (oldValue, newValue) -> oldValue.distanceSquared() <= newValue.distanceSquared()
                                    ? oldValue : newValue);
                }
            }
        }

        List<BlockIntegrations.ChestTarget> targets = new ArrayList<>(uniqueTargets.values());
        targets.sort(Comparator.comparingInt(BlockIntegrations.ChestTarget::distanceSquared).thenComparing(BlockIntegrations.ChestTarget::key));
        return targets;
    }

    /** A chest the actor may fill, or null: allowed type, outside foreign protected areas, all neighbours loaded. */
    private BlockIntegrations.ChestTarget chestTarget(Block block, int distanceSquared, UUID actor, MachineReach reach) {
        World world = block.getWorld();
        int blockX = block.getX(), blockZ = block.getZ();
        if (!Places.readable(world, blockX >> 4, blockZ >> 4)) return null;
        if (!isAllowedChest(block.getType()) || !(block.getState() instanceof Chest chest)) return null;
        if (reach.shut(block.getLocation())) return null;
        // A double chest may resolve its other half; do not let this access load a neighboring chunk.
        if (!ChestAccess.partnerLoaded(chest)) return null;
        Inventory inventory = chest.getInventory();
        if (!ChestAccess.allowed(actor, world, inventory)) return null;
        return new BlockIntegrations.ChestTarget(inventory, distanceSquared, inventoryKey(inventory, block), block);
    }

    boolean isAllowedChest(Material material) {
        return material == Material.CHEST || (b.includeTrappedChests && material == Material.TRAPPED_CHEST);
    }

    private static String inventoryKey(Inventory inventory, Block fallbackBlock) {
        if (inventory instanceof DoubleChestInventory doubleChest) {
            Location left = doubleChest.getLeftSide().getLocation();
            Location right = doubleChest.getRightSide().getLocation();
            String leftKey = locationKey(left, fallbackBlock);
            String rightKey = locationKey(right, fallbackBlock);
            return leftKey.compareTo(rightKey) <= 0 ? leftKey + "|" + rightKey : rightKey + "|" + leftKey;
        }
        return locationKey(inventory.getLocation(), fallbackBlock);
    }

    private static String locationKey(Location location, Block fallbackBlock) {
        if (location == null || location.getWorld() == null) {
            return fallbackBlock.getWorld().getUID() + ":" + fallbackBlock.getX() + ":"
                    + fallbackBlock.getY() + ":" + fallbackBlock.getZ();
        }
        return location.getWorld().getUID() + ":" + location.getBlockX() + ":"
                + location.getBlockY() + ":" + location.getBlockZ();
    }

    private static boolean containsSimilarItem(Inventory inventory, ItemStack candidate) {
        for (ItemStack existing : inventory.getStorageContents()) {
            if (!BlockIntegrations.isEmpty(existing) && existing.isSimilar(candidate)) return true;
        }
        return false;
    }

    private static ItemStack combineLeftovers(Map<Integer, ItemStack> leftovers) {
        if (leftovers.isEmpty()) return null;
        ItemStack combined = null;
        int total = 0;
        for (ItemStack leftover : leftovers.values()) {
            if (BlockIntegrations.isEmpty(leftover)) continue;
            if (combined == null) combined = leftover.clone();
            total += leftover.getAmount();
        }
        if (combined == null || total == 0) return null;
        combined.setAmount(total);
        return combined;
    }

    private void sendNothingMessage(Player player) {
        if (b.showNothingMessage) b.lang.send(player, "sorter.nothing");
    }

    private void sendVacuumNothingMessage(Player player) {
        if (b.showVacuumNothingMessage) b.lang.send(player, "vacuum.nothing");
    }
}
