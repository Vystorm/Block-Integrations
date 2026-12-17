package local.blockintegrations;

import local.blockintegrations.PluginFlags.Key;
import static local.blockintegrations.BlockIntegrations.flags;

import Vystorm.vystorm_core.compat.dialog.DialogButton;

import Vystorm.vystorm_core._parsersDebuggerEtc.debugger.DebugMessages;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import Vystorm.vystorm_core.compat.dialog.DialogBody;
import net.kyori.adventure.text.Component;
import Vystorm.vystorm_core.lang.Lang;

/** Harvester storage and automatic vacuums of {@link ComboManager}: opening, saving, draining into hoppers. Server thread only unless a method says otherwise. */
final class ComboStorage {
    private final ComboManager m;

    ComboStorage(ComboManager m) { this.m = m; }

    /**
     * Plain right-click with an empty hand on a harvester's composter opens its storage. Vanilla gives that click no
     * meaning except on a full composter (it hands out bone meal), which stays vanilla; with an item in hand the click
     * composts as before, and sneaking keeps the upgrade menu.
     */
    boolean tryOpenStorageClick(PlayerInteractEvent event) {
        if (!m.tracking || !m.harvesterEnabled || event.getHand() != EquipmentSlot.HAND || event.getAction() != Action.RIGHT_CLICK_BLOCK) return false;
        Player player = event.getPlayer();
        Block block = event.getClickedBlock();
        if (block == null || player.isSneaking() || !VanillaClicks.empty(event.getItem()) || block.getType() != Material.COMPOSTER) return false;
        if (block.getBlockData() instanceof org.bukkit.block.data.Levelled level && level.getLevel() >= level.getMaximumLevel()) return false;
        Combo combo = m.combos.get(BlockKey.of(block));
        if (combo == null || combo.type != ComboType.HARVESTER || !player.hasPermission("blockintegrations.combos")) return false;
        if (!m.storage.enabled() && !m.storage.hasItems(combo.key)) return false;
        if (!flags(m.plugin).tell(Key.HARVESTER, player, block.getLocation())) return false;
        event.setCancelled(true);
        m.openStorage(player, combo.key);
        return true;
    }

    /** Owner, admin, or a player the owner shares all warp pads with (the plugin's one owner-wide share list). */
    boolean mayOpenStorage(Player player, Combo combo) {
        return player.hasPermission("blockintegrations.combos") && combo.type == ComboType.HARVESTER
                && HarvesterStorage.mayOpen(player.getUniqueId(), player.hasPermission(BlockIntegrations.ADMIN_PERMISSION), combo.owner(),
                combo.owner() == null ? java.util.Set.of() : m.warpGuests(combo.owner()));
    }

    /** Checked on every click and drag in the open storage: still allowed, still a harvester, still close by. */
    boolean mayUseStorage(Player player, BlockKey key) {
        Combo combo = m.combos.get(key);
        if (combo == null || !player.isOnline() || !m.mayOpenStorage(player, combo)) return false;
        Location at = player.getLocation();
        if (at.getWorld() == null || !key.worldId().equals(at.getWorld().getUID())) return false;
        return ComboDistances.distanceSquared(key, at.getX(), at.getY(), at.getZ()) <= ComboManager.STORAGE_REACH * ComboManager.STORAGE_REACH
                && flags(m.plugin).allowed(Key.HARVESTER, key);
    }

    /** Opens the shared storage inventory after checking machine, rights and distance. */
    void openStorage(Player player, BlockKey key) {
        Lang lang = m.plugin.lang();
        Combo combo = m.validCombo(key);
        if (combo == null || combo.type != ComboType.HARVESTER || !m.harvesterEnabled) {
            lang.send(player, "harvester-storage.unavailable");
            return;
        }
        if (!flags(m.plugin).tell(Key.HARVESTER, player, key)) return;
        if (!m.mayOpenStorage(player, combo)) {
            lang.send(player, "harvester-storage.no-access", "owner", ComboWarps.ownerName(combo.owner()));
            return;
        }
        if (!ChatLinks.near(m.plugin, player, key, "chat.too-far.combo")) return;
        if (m.storage.inventory(key) == null) {
            lang.send(player, "harvester-storage.unavailable");
            return;
        }
        m.tasks.entity(player, () -> {
            if (!player.isOnline() || m.validCombo(key) != combo || !m.mayOpenStorage(player, combo)) return;
            org.bukkit.inventory.Inventory inventory = m.storage.inventory(key);
            if (inventory == null) return;
            org.bukkit.inventory.InventoryView view = player.openInventory(inventory);
            if (view == null) return;
            try {
                PlatformAccess.title(view, lang.text(player, "harvester-storage.title", "name", m.name(player, ComboType.HARVESTER)));
            } catch (RuntimeException unsupported) {
                // the title stays in the server default language
            }
        });
    }

    /** A harvester waits (dashboard "output full"): pausing is on and neither the touching container nor its storage has a free slot. */
    boolean harvesterWaiting(Combo combo, Block control) {
        if (!m.plugin.harvestPauseWhenFull()) return false;
        var outputs = Harvester.containers(m.plugin.core(), control);
        if (outputs.isEmpty() && !m.storage.enabled()) return false;
        boolean outputFull = outputs.stream().allMatch(inv -> TowerLootCapacity.isFull(inv.getStorageContents()));
        return outputFull && m.storage.full(combo.key);
    }

    HarvesterStorage.Codec codec() {
        var encoder = m.plugin.core().data().dataEncoder();
        return new HarvesterStorage.Codec() {
            @Override public String encode(ItemStack item) { return encoder.encodeItem(item); }
            @Override public ItemStack decode(String text) { return encoder.decodeItem(text); }
        };
    }

    void loadStorage() { loadStorage(m.storageFile.load()); }

    void loadStorage(HarvesterStorage.State state) {
        java.util.Set<BlockKey> harvesters = new java.util.HashSet<>();
        for (Combo combo : m.combos.values()) if (combo.type == ComboType.HARVESTER) harvesters.add(combo.key);
        int orphans = m.storage.load(state, codec(), harvesters);
        if (orphans > 0) m.plugin.getLogger().warning(orphans + " item stack(s) in harvester-storage.json belong to harvesters that no longer exist"
                + " (broken while an older version ran); they are left out.");
    }

    /** Batched: a click, a close or a harvest pass saves within two seconds; the file is written off the server thread. */
    void queueStorageSave() {
        if (!m.plugin.isEnabled() || !m.storageSaveQueued.compareAndSet(false, true)) return;
        m.tasks.later(40L, () -> {
            m.storageSaveQueued.set(false);
            saveStorage(true);
        });
    }

    /** Snapshot on the server thread (items are encoded here), the write itself asynchronously or at once. */
    void saveStorage(boolean async) {
        HarvesterStorage.State state = m.storage.snapshot(codec());
        long revision = ++m.storageRevision;
        if (async && m.plugin.isEnabled()) m.tasks.async(() -> m.writeStorage(revision, state));
        else m.writeStorage(revision, state);
    }

    /** The harvester is gone: its storage is closed for every viewer and drops at the composter, exactly once. */
    private void spillStorage(Combo combo) {
        if (combo.type != ComboType.HARVESTER) return;
        Block control = m.loadedControl(combo.key);
        if (control == null) return; // stays stored until the next start reports it
        List<ItemStack> items = m.storage.takeAll(combo.key);
        if (items.isEmpty()) return;
        Location at = control.getLocation().add(0.5D, 0.5D, 0.5D);
        for (ItemStack item : items) control.getWorld().dropItemNaturally(at, item);
        DebugMessages.low("[ComboManager] Harvester removed, dropped " + items.size() + " stored stack(s)");
    }

    /** Every 8 ticks: a hopper touching a harvester takes one item out of its storage, as from a chest above it. */
    void drainStorages() {
        if (!m.harvesterEnabled || !m.tracking) return;
        List<BlockKey> keys = m.storage.keysWithItems();
        if (keys.isEmpty()) return;
        int count = keys.size(), limit = Math.min(count, ComboManager.DRAIN_PER_RUN), start = Math.floorMod(m.drainCursor, count);
        m.drainCursor = start + limit;
        for (int i = 0; i < limit; i++) {
            Combo combo = m.combos.get(keys.get((start + i) % count));
            if (combo == null || combo.type != ComboType.HARVESTER) continue;
            m.places.due(combo.key, combo.key, () -> {
                Block control = m.loadedControl(combo.key);
                if (control == null || !ComboType.HARVESTER.matches(control)) return;
                if (!flags(m.plugin).allowed(Key.HARVESTER, control.getLocation())) return;
                if (drainInto(combo, control)) queueStorageSave();
            });
        }
    }

    /**
     * One item into each unlocked hopper beside the composter or beside/below the hay bale. A hopper in a protected
     * area the harvester does not stand in, in another city, or where the city plugin denies the owner containers gets
     * nothing. A powered hopper is locked, as in vanilla.
     */
    private boolean drainInto(Combo combo, Block control) {
        MachineReach reach = null;
        boolean moved = false;
        for (Block spot : Harvester.hopperSpots(control)) {
            if (!Places.readable(spot.getWorld(), spot.getX() >> 4, spot.getZ() >> 4) || spot.getType() != Material.HOPPER) continue;
            if (spot.isBlockPowered() || spot.isBlockIndirectlyPowered()) continue;
            if (!(m.plugin.core().compat().platform().getState(spot, false) instanceof org.bukkit.block.Hopper hopper)) continue;
            if (reach == null) reach = new MachineReach(m.plugin.core().area().regions(), control.getLocation());
            var here = reach.at(spot.getLocation());
            if (!MachineReach.city(here).equals(reach.city()) || reach.shut(here)) continue;
            if (combo.owner() != null && !ChestAccess.cityAllows(combo.owner(), spot.getLocation())) continue;
            org.bukkit.inventory.Inventory source = m.storage.inventory(combo.key);
            if (source == null) return moved;
            if (Harvester.pullOne(source, hopper.getInventory(), item -> true)) {
                m.hopperMoves.incrementAndGet();
                moved = true;
            }
        }
        return moved;
    }

    /** Vacuums switched to automatic (the automation keeps its own schedule). */
    List<Combo> automaticVacuums() {
        List<Combo> out = new ArrayList<>();
        for (Combo combo : m.combos.values()) if (combo.type == ComboType.VACUUM && combo.automatic()) out.add(combo);
        return out;
    }

    /** The loaded block at a key, or null (never loads a chunk). */
    Block loadedBlock(BlockKey key) {
        return m.loadedControl(key);
    }

    long automaticCount(UUID owner) {
        if (owner == null) return 0;
        return m.combos.values().stream().filter(c -> c.type == ComboType.VACUUM && c.automatic() && owner.equals(c.owner())).count();
    }

    /**
     * Owner or admin switches a vacuum's automatic mode; checks the switch, the machine and the per-player limit again.
     * Answers only refusals in chat; the menu shows the new state.
     */
    boolean setAutomatic(Player player, BlockKey key, boolean on) {
        Lang lang = m.plugin.lang();
        Combo combo = m.validCombo(key);
        if (combo == null || combo.type != ComboType.VACUUM) {
            lang.send(player, "combo.incomplete");
            return false;
        }
        if (!m.mayManage(player, combo)) {
            lang.send(player, "vacuum-auto.owner-only");
            return false;
        }
        if (combo.automatic() == on) return true;
        if (on && !m.automation.on()) {
            lang.send(player, "feature-off");
            return false;
        }
        if (on && combo.owner() == null) {
            // an automatic run acts for the owner (city rights, chest order): an ownerless vacuum is claimed first
            lang.send(player, "vacuum-auto.no-owner");
            return false;
        }
        if (on && m.automation.limitReached(player.hasPermission(BlockIntegrations.ADMIN_PERMISSION), m.automaticCount(combo.owner()))) {
            lang.send(player, "vacuum-auto.limit", "max", m.automation.maxPerPlayer());
            return false;
        }
        combo.automatic(on);
        m.automation.changed();
        m.queueSave();
        m.plugin.structuresChanged(combo.owner());
        return true;
    }

    /** Menu lines of a vacuum's automatic mode. */
    void addAutomaticLines(Player player, Combo combo, List<DialogBody> body, List<DialogButton> buttons) {
        Lang lang = m.plugin.lang();
        if (!m.automation.on()) {
            if (combo.automatic()) body.add(DialogBody.plainMessage(lang.component(player, "vacuum-auto.line-disabled")));
            return;
        }
        String seconds = m.decimal(player, m.automation.intervalTicks() / 20.0D);
        body.add(DialogBody.plainMessage(lang.component(player, combo.automatic() ? "vacuum-auto.line-on" : "vacuum-auto.line-off",
                "seconds", seconds)));
        if (combo.automatic()) body.add(DialogBody.plainMessage(m.lastRunLine(player, combo)));
        if (!m.mayManage(player, combo)) {
            body.add(DialogBody.plainMessage(lang.component(player, "vacuum-auto.owner-only")));
            return;
        }
        boolean turnOn = !combo.automatic();
        BlockKey key = combo.key;
        buttons.add(0, new DialogButton(lang.component(player, turnOn ? "vacuum-auto.turn-on" : "vacuum-auto.turn-off"),
                lang.component(player, "vacuum-auto.tooltip", "seconds", seconds,
                        "max", m.automation.maxPerPlayer() <= 0 ? "∞" : Integer.toString(m.automation.maxPerPlayer())),
                (p, r) -> {
                    m.setAutomatic(p, key, turnOn);
                    Combo after = m.validCombo(key);
                    if (after != null) m.openMenu(p, after);
                }));
    }

    /** "Last automatic run: 3 s ago, 12 items" or "none yet" (also for the dashboard). */
    Component lastRunLine(CommandSender viewer, Combo combo) {
        Lang lang = m.plugin.lang();
        if (combo.lastAutoRun() < 0) return lang.component(viewer, "vacuum-auto.never");
        Block control = m.loadedControl(combo.key);
        long now = control == null ? combo.lastAutoRun() : control.getWorld().getGameTime();
        long ago = Math.max(0L, (now - combo.lastAutoRun()) / 20L);
        return lang.component(viewer, "vacuum-auto.last", "ago", ago, "moved", combo.lastAutoMoved());
    }

    /** Extra dashboard detail lines: storage use of a harvester, the automatic state of a vacuum. */
    List<Component> dashboardLines(Player viewer, Combo combo) {
        Lang lang = m.plugin.lang();
        List<Component> lines = new ArrayList<>();
        if (combo.type == ComboType.HARVESTER && (m.storage.enabled() || m.storage.hasItems(combo.key)))
            lines.add(lang.component(viewer, "harvester-storage.line", "used", m.storage.used(combo.key), "slots", m.storage.sizeFor(combo.key)));
        if (combo.type == ComboType.VACUUM && combo.automatic()) {
            lines.add(lang.component(viewer, m.automation.on() ? "vacuum-auto.line-on" : "vacuum-auto.line-disabled",
                    "seconds", m.decimal(viewer, m.automation.intervalTicks() / 20.0D)));
            if (m.automation.on()) lines.add(m.lastRunLine(viewer, combo));
        }
        if (combo.type.fuelMachine()) lines.addAll(m.fuelMachines.dashboardLines(viewer, combo));
        if (combo.type.liftOrGripper()) lines.addAll(m.liftGripper.dashboardLines(viewer, combo));
        return lines;
    }

    /** A machine that is gone spills what it held on top of its block (nothing is lost): XP and the harvester storage. */
    void spillContents(Combo combo) {
        spillStorage(combo);
        if (combo.type.fuelMachine()) m.fuelMachines.removed(combo, m.loadedControl(combo.key));
        if (combo.type.liftOrGripper()) m.liftGripper.removed(combo);
        if (combo.type != ComboType.XP_COLLECTOR || combo.storedXp() <= 0) return;
        Block control = m.loadedControl(combo.key);
        int stored = combo.storedXp();
        combo.storedXp(0);
        if (control == null) return;
        XpCollector.spillAt(control.getLocation().add(0.5D, 1.0D, 0.5D), stored);
        DebugMessages.low("[ComboManager] XP collector removed, spilled " + stored + " XP");
    }
}
