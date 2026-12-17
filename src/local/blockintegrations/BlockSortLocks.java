package local.blockintegrations;

import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.Chest;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Sorter slot locks and chest priorities of {@link BlockIntegrations}: the lock menu and the /bi sortlock and chestpriority commands. Server thread only. */
final class BlockSortLocks {
    private final BlockIntegrations b;

    BlockSortLocks(BlockIntegrations b) { this.b = b; }

    private boolean mayEditLocks(Player p) {
        return p.isOnline() && p.hasPermission(BlockCommands.USE) && b.on(Feature.SORT_LOCKS);
    }

    void openSorterLocks(Player player) {
        if (!mayEditLocks(player)) return;
        var data = player.getPersistentDataContainer();
        var locked = b.sortSlotLocks.read(data);
        var types = b.sortItemLocks.read(data);
        Inventory grid = b.core.gui().createInventory(b.host(), null, player.getUniqueId(), 36, b.lang.plain(player, "qol.locks"),
                new Vystorm.vystorm_core._uiMethods.autoGui.GuiCallbacks() {
                    @Override public void click(org.bukkit.event.inventory.InventoryClickEvent event) {
                        event.setCancelled(true);
                        if (!BlockIntegrations.normalMenuClick(event, player) || event.getClickedInventory() != b.core.compat().inventory().top(event.getView())) return;
                        int slot = event.getRawSlot();
                        var top = b.core.compat().inventory().top(event.getView());
                        b.uiTasks().entity(player, () -> {
                            if (mayEditLocks(player) && b.core.compat().inventory().top(player.getOpenInventory()) == top) b.sorterClick(player, slot);
                        });
                    }
                    @Override public void drag(org.bukkit.event.inventory.InventoryDragEvent event) { event.setCancelled(true); }
                });
        for (int slot = 9; slot <= 35; slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            grid.setItem(slot - 9, lockIcon(BlockIntegrations.isEmpty(stack) ? Material.LIGHT_GRAY_STAINED_GLASS_PANE : stack.getType(),
                    b.lang.component(player, "qol.slot", "slot", slot, "state", lockState(player, locked.contains(slot)))));
        }
        var held = player.getInventory().getItemInMainHand();
        grid.setItem(27, lockIcon(BlockIntegrations.isEmpty(held) ? Material.PAPER : held.getType(), b.lang.component(player, "qol.held",
                "state", lockState(player, !BlockIntegrations.isEmpty(held) && types.contains(held.getType())))));
        grid.setItem(31, lockIcon(Material.BARRIER, b.lang.component(player, "qol.clear-locks")));
        grid.setItem(35, lockIcon(Material.ARROW, b.lang.component(player, "dashboard.back")));
        player.openInventory(grid);
    }

    private Component lockState(Player p, boolean locked) {
        return b.lang.component(p, locked ? "qol.locked" : "qol.unlocked");
    }

    private ItemStack lockIcon(Material type, Component name) {
        ItemStack icon = new ItemStack(type);
        b.core.compat().platform().editMeta(icon, meta -> b.core.compat().platform().displayName(meta, name));
        return icon;
    }

    void sorterClick(Player p, int slot) {
        if (!mayEditLocks(p)) return;
        if (slot == 35) { b.menuCommand(p); return; }
        if (slot == 31) {
            b.confirm(p, "qol.clear-locks", b.lang.component(p, "qol.clear-question"), this::mayEditLocks, viewer -> {
                clearLocks(viewer, false);
                clearLocks(viewer, true);
                b.openSorterLocks(viewer);
            }, b::openSorterLocks);
            return;
        }
        if (slot < 0 || slot > 27) return;
        b.sortLockCommand(p, new String[]{"sortlock", slot == 27 ? "item" : Integer.toString(slot + 9)});
        b.openSorterLocks(p);
    }

    private void clearLocks(Player p, boolean items) {
        if (items) b.sortItemLocks.clear(p.getPersistentDataContainer());
        else b.sortSlotLocks.clear(p.getPersistentDataContainer());
        b.lang.send(p, items ? "sort-locks.items-cleared" : "sort-locks.cleared");
    }

    void sortLockCommand(Player player, String[] args) {
        if (b.off(player, Feature.SORT_LOCKS)) return;
        if (args.length == 2 && args[1].equalsIgnoreCase("item")) {
            ItemStack held = player.getInventory().getItemInMainHand();
            if (BlockIntegrations.isEmpty(held)) {
                b.lang.send(player, "sort-locks.hold-item");
                return;
            }
            boolean locked = b.sortItemLocks.toggle(player.getPersistentDataContainer(), held.getType());
            b.core.compat().platform().sendMessage(player, b.lang.component(player, locked ? "sort-locks.item-locked" : "sort-locks.item-unlocked")
                    .append(Component.translatable(held.getType().getTranslationKey())));
            return;
        }
        if (args.length == 2 && args[1].equalsIgnoreCase("items")) {
            Set<Material> items = b.sortItemLocks.read(player.getPersistentDataContainer());
            b.lang.send(player, items.isEmpty() ? "sort-locks.items-empty" : "sort-locks.items-title");
            for (Material item : items) b.core.compat().platform().sendMessage(player, Component.translatable(item.getTranslationKey()));
            return;
        }
        if (args.length == 2 && args[1].equalsIgnoreCase("clearitems")) {
            b.confirm(player, "qol.clear-locks", b.lang.component(player, "qol.clear-types"), this::mayEditLocks,
                    p -> clearLocks(p, true), p -> {});
            return;
        }
        if (args.length == 2 && args[1].equalsIgnoreCase("list")) {
            List<Integer> slots = new ArrayList<>(b.sortSlotLocks.read(player.getPersistentDataContainer()));
            if (slots.isEmpty()) {
                b.lang.send(player, "sort-locks.list-empty");
            } else {
                b.lang.send(player, "sort-locks.list", "slots", slots.stream()
                        .map(String::valueOf).collect(java.util.stream.Collectors.joining(", ")));
            }
            return;
        }
        if (args.length == 2 && args[1].equalsIgnoreCase("clear")) {
            b.confirm(player, "qol.clear-locks", b.lang.component(player, "qol.clear-slots"), this::mayEditLocks,
                    p -> clearLocks(p, false), p -> {});
            return;
        }
        if (args.length == 2) {
            try {
                int slot = Integer.parseInt(args[1]);
                boolean locked = b.sortSlotLocks.toggle(player.getPersistentDataContainer(), slot);
                b.lang.send(player, locked ? "sort-locks.locked" : "sort-locks.unlocked", "slot", slot);
            } catch (IllegalArgumentException invalid) {
                b.lang.send(player, "sort-locks.invalid");
            }
            return;
        }
        b.lang.send(player, "sort-locks.usage");
    }

    private static Block lookedAtLoadedBlock(Player player) {
        Location eye = player.getEyeLocation();
        org.bukkit.util.Vector direction = eye.getDirection();
        World world = eye.getWorld();
        for (int step = 0; step <= 30; step++) {
            Location sample = eye.clone().add(direction.clone().multiply(step * 0.2));
            int x = sample.getBlockX(), y = sample.getBlockY(), z = sample.getBlockZ();
            if (y < world.getMinHeight() || y >= world.getMaxHeight() || !Places.readable(world, x >> 4, z >> 4)) return null;
            Block block = world.getBlockAt(x, y, z);
            if (!block.getType().isAir()) return block;
        }
        return null;
    }

    void chestPriorityCommand(Player player, String[] args) {
        if (b.off(player, Feature.SORT_LOCKS)) return;
        if (args.length == 2 && args[1].equalsIgnoreCase("list")) {
            ChestPreferences.Preferences prefs = b.chestPriorities(player);
            String preferred = prefs.preferred().stream().map(ChestPriorityPanel::label)
                    .collect(java.util.stream.Collectors.joining(", "));
            b.lang.send(player, preferred.isEmpty() && prefs.overflow() == null ? "chest-priority.list-empty" : "chest-priority.list",
                    "chests", preferred.isEmpty() ? "-" : preferred, "overflow", prefs.overflow() == null ? "-" : ChestPriorityPanel.label(prefs.overflow()));
            return;
        }
        if (args.length == 2 && args[1].equalsIgnoreCase("clear")) {
            b.chestPreferences.write(player.getPersistentDataContainer(), ChestPreferences.Preferences.empty());
            b.lang.send(player, "chest-priority.cleared");
            return;
        }
        if (args.length != 2 || !(args[1].equalsIgnoreCase("add")
                || args[1].equalsIgnoreCase("overflow") || args[1].equalsIgnoreCase("remove"))) {
            b.lang.send(player, "chest-priority.usage");
            return;
        }
        Block target = b.lookedAtBlock(player);
        if (!b.priorityChest(target)) {
            b.lang.send(player, "chest-priority.look-at-chest");
            return;
        }
        ChestPreferences.Position position = new ChestPreferences.Position(target.getWorld().getUID(),
                target.getX(), target.getY(), target.getZ());
        ChestPreferences.Preferences current = b.chestPreferences.read(player.getPersistentDataContainer());
        try {
            ChestPreferences.Preferences updated;
            if (args[1].equalsIgnoreCase("add")) updated = ChestPreferences.add(current, position);
            else if (args[1].equalsIgnoreCase("overflow")) updated = ChestPreferences.setOverflow(current, position, player.isSneaking());
            else updated = ChestPreferences.remove(current, position);
            b.chestPreferences.write(player.getPersistentDataContainer(), updated);
            b.lang.send(player, args[1].equalsIgnoreCase("overflow") && updated.catchAll() ? "overflow-all" : "chest-priority." + args[1].toLowerCase(java.util.Locale.ROOT),
                    "chest", ChestPriorityPanel.label(position));
        } catch (IllegalArgumentException limit) {
            b.lang.send(player, "chest-priority.limit");
        }
    }

    /** The player's chest priorities as /bi chestpriority list shows them. */
    ChestPreferences.Preferences chestPriorities(Player player) {
        return b.chestPreferences.read(player.getPersistentDataContainer());
    }

    void writeChestPriorities(Player player, ChestPreferences.Preferences preferences) {
        b.chestPreferences.write(player.getPersistentDataContainer(), preferences);
    }

    /** A block /bi chestpriority accepts: a chest (trapped chests when configured) in a loaded chunk. */
    boolean priorityChest(Block block) {
        return block != null && Places.readable(block.getWorld(), block.getX() >> 4, block.getZ() >> 4)
                && BlockIntegrations.sorterOf(b).isAllowedChest(block.getType()) && block.getState() instanceof Chest;
    }

    /** The loaded block the player looks at within 6 blocks, as /bi chestpriority add uses it. */
    Block lookedAtBlock(Player player) {
        return lookedAtLoadedBlock(player);
    }

    /** False (and the off message sent) while sort-locks.enabled or blocks.enabled is off. */
    boolean chestPrioritiesOn(Player player) {
        return !b.off(player, Feature.SORT_LOCKS);
    }

    /** Opens the "Chest priorities" menu (screen, client mod or chest); falls back to the command's usage line. */
    void openChestPriorities(Player player) {
        if (!b.chestPrioritiesOn(player)) return;
        if (b.chestPriorityPanel == null || !b.chestPriorityPanel.open(player)) b.lang.send(player, "chest-priority.usage");
    }
}
