package local.blockintegrations;

import Vystorm.vystorm_core._coreMethods.eventRegulator.ProtectionProbe;
import local.blockintegrations.PluginFlags.Key;
import static local.blockintegrations.BlockIntegrations.flags;

import Vystorm.vystorm_core.lang.Lang;

import Vystorm.vystorm_core._parsersDebuggerEtc.debugger.DebugMessages;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.Furnace;
import org.bukkit.entity.Player;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.FurnaceInventory;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

/** Stage handlers of {@link FurnaceManager} and the furnace index they keep: placing, clicking, breaking and exploding furnaces, rechecks after chunk loads. Server thread only unless a method says otherwise. */
final class FurnaceListener {
    private final FurnaceManager fu;

    FurnaceListener(FurnaceManager fu) { this.fu = fu; }

    /** Stage OBSERVE, registered in {@link #handleBlockEvents}. */
    public void onFurnacePlace(BlockPlaceEvent event) {
        if (event instanceof ProtectionProbe) return; // test placement, nothing was placed
        if (event.isCancelled() || !event.canBuild()
                || !FurnaceManager.isFurnace(event.getBlockPlaced().getType())) {
            return;
        }
        Block block = event.getBlockPlaced();
        Player player = event.getPlayer();
        ItemStack sourceItem = event.getItemInHand().clone();
        Furnace furnace = fu.furnace(block);
        if (furnace == null || event.isCancelled()) {
            return;
        }
        PortableBlockData.State portable = fu.plugin.portableBlocks().read(sourceItem);
        if (portable != null && "furnace".equals(portable.kind())
                && portable.material() == block.getType()
                && portable.type().equals(block.getType().name())) {
            restorePortableFurnace(furnace, portable);
            return;
        }
        if (!fu.enabled || !player.hasPermission("blockintegrations.furnaces")) {
            return;
        }
        fu.setFixedOwner(furnace, player.getUniqueId());
        if (furnace.update(false, false)) {
            remember(furnace);
            var hint = new NamespacedKey(fu.plugin.host(), "furnace-hint");
            if (player.getPersistentDataContainer().has(hint, PersistentDataType.BYTE)) return;
            player.getPersistentDataContainer().set(hint, PersistentDataType.BYTE, (byte) 1);
            BlockKey key = BlockKey.of(block);
            Lang lang = fu.plugin.lang();
            fu.plugin.core().compat().platform().sendMessage(player, lang.component(player, "furnace.placed", "name", fu.furnaceName(player, block.getType()))
                    .append(fu.plugin.core().message().chat().button(lang.plain(player, "chat.upgrades"), lang.plain(player, "chat.upgrades-hover"),
                            p -> fu.openFurnaceFromChat(p, key))));
        }
    }

    /** Stage ACT, registered in handleSharedEvents. */
    public void onFurnaceInteract(PlayerInteractEvent event) {
        if (VanillaClicks.leaveToVanilla(event)) return; // sneak + hopper/block in hand: vanilla places it (2.47.0)
        if (!fu.enabled || event.getHand() != EquipmentSlot.HAND
                || event.getAction() != Action.RIGHT_CLICK_BLOCK
                || !event.getPlayer().isSneaking() || event.getClickedBlock() == null
                || !FurnaceManager.isFurnace(event.getClickedBlock().getType())) {
            return;
        }
        if (!flags(fu.plugin).tell(Key.FURNACE_UPGRADES, event.getPlayer(), event.getClickedBlock().getLocation())) return;
        event.setCancelled(true);
        Player player = event.getPlayer();
        if (!player.hasPermission("blockintegrations.furnaces")) {
            fu.plugin.lang().send(player, "furnace.no-use");
            return;
        }
        Furnace furnace = fu.furnace(event.getClickedBlock());
        if (furnace == null) {
            return;
        }

        UUID owner = fu.fixedOwner(furnace);
        if (owner == null) {
            owner = player.getUniqueId();
            fu.setFixedOwner(furnace, owner);
            // The block state is a snapshot: write the claim to the block, otherwise it is lost again.
            furnace.update(true, false);
            remember(furnace);
            if (owner.equals(player.getUniqueId())) {
                fu.plugin.lang().send(player, "furnace.claimed");
            }
        }
        if (!owner.equals(player.getUniqueId())
                && !player.hasPermission("blockintegrations.furnaces.manage-others")) {
            fu.plugin.lang().send(player, "furnace.owned-by", "owner", fu.ownerName(player, owner));
            return;
        }
        fu.ensureSkillsOwner(furnace);
        fu.openMenu(player, furnace);
    }

    /** Stage OBSERVE, registered in handleSharedEvents. */
    public void onFurnaceInventoryClick(InventoryClickEvent event) {
        Inventory top = fu.plugin.core().compat().inventory().top(event.getView());
        if (fu.plugin.core().gui().isManaged(top)) {
            return;
        }
        if (top instanceof FurnaceInventory furnaceInventory) {
            fu.ensureSkillsOwner(furnaceInventory.getHolder());
        }
    }

    private void restorePortableFurnace(Furnace furnace, PortableBlockData.State portable) {
        PersistentDataContainer data = furnace.getPersistentDataContainer();
        for (FurnaceUpgrade upgrade : FurnaceUpgrade.values()) {
            Integer stored = portable.levels().get(upgrade.configKey);
            data.set(fu.levelKeys.get(upgrade), PersistentDataType.INTEGER,
                    Math.clamp(stored == null ? 0 : stored, 0, upgrade.maximumLevel));
        }
        data.set(fu.experienceRemainderKey, PersistentDataType.DOUBLE, portable.experience());
        if (portable.owner() != null) {
            fu.setFixedOwner(furnace, portable.owner());
            fu.ensureSkillsOwner(furnace);
        }
        if (!furnace.update(false, false)) {
            DebugMessages.mid("[FurnaceManager] Could not restore a moved furnace.");
        } else {
            remember(furnace);
        }
    }

    /** Records an owned furnace (owner, type, levels) in the index; forgets it when it has no owner. */
    void remember(Furnace furnace) {
        if (furnace.getBlock() == null) return;
        BlockKey key = BlockKey.of(furnace.getBlock());
        UUID owner = fu.fixedOwner(furnace);
        if (owner == null) {
            forget(key);
            return;
        }
        FurnaceIndex.Entry previous = fu.index.get(key);
        if (fu.index.put(key, new FurnaceIndex.Entry(owner, furnace.getType(), fu.portableLevels(furnace)))) {
            queueIndexSave();
            if (previous != null && !previous.owner().equals(owner)) fu.plugin.structuresChanged(previous.owner());
        }
        fu.plugin.structuresChanged(owner);
    }

    void forget(BlockKey key) {
        FurnaceIndex.Entry removed = fu.index.remove(key);
        if (removed != null) {
            queueIndexSave();
            fu.plugin.structuresChanged(removed.owner());
        }
    }

    /** After a break/explosion: drop the entry if the block is no longer an owned furnace. */
    private void recheck(BlockKey key) {
        if (fu.index.get(key) == null) return;
        org.bukkit.World world = Bukkit.getWorld(key.worldId());
        if (world == null || !Places.readable(world, key.chunkX(), key.chunkZ())) return;
        Furnace furnace = fu.furnace(world.getBlockAt(key.x(), key.y(), key.z()));
        if (furnace == null || fu.fixedOwner(furnace) == null) forget(key);
        else remember(furnace);
    }

    /** Stage OBSERVE, registered in {@link #handleBlockEvents}. */
    public void onFurnaceBreak(org.bukkit.event.block.BlockBreakEvent event) {
        if (!FurnaceManager.isFurnace(event.getBlock().getType())) return;
        BlockKey key = BlockKey.of(event.getBlock());
        fu.metrics.remove(key);
        if (fu.index.get(key) != null) fu.tasks.region(event.getBlock().getLocation(), () -> recheck(key));
    }

    /** Stage OBSERVE, registered in handleSharedEvents. */
    public void onEntityExplode(org.bukkit.event.entity.EntityExplodeEvent event) {
        recheckLater(event.blockList());
    }

    /** Stage OBSERVE, registered in handleSharedEvents. */
    public void onBlockExplode(org.bukkit.event.block.BlockExplodeEvent event) {
        recheckLater(event.blockList());
    }

    private void recheckLater(List<Block> blocks) {
        List<BlockKey> keys = new ArrayList<>();
        for (Block block : blocks) {
            if (!FurnaceManager.isFurnace(block.getType())) continue;
            BlockKey key = BlockKey.of(block);
            fu.metrics.remove(key);
            if (fu.index.get(key) != null) keys.add(key);
        }
        if (!keys.isEmpty()) fu.tasks.region(blocks.get(0).getLocation(), () -> keys.forEach(this::recheck));
    }

    void scanLoadedChunks() {
        if (!fu.enabled) return;
        fu.places.eachLoadedChunk(this::scanChunk);
    }

    /** Indexes the owned furnaces of a loaded chunk (only furnace block entities are looked at). */
    void scanChunk(org.bukkit.Chunk chunk) {
        if (!chunk.isLoaded()) return;
        for (BlockState state : BukkitFeatures.furnaceStates(chunk)) {
            if (!(state instanceof Furnace furnace) || fu.fixedOwner(furnace) == null) continue;
            FurnaceIndex.Entry known = fu.index.get(BlockKey.of(furnace.getBlock()));
            if (known == null || !known.owner().equals(fu.fixedOwner(furnace)) || known.type() != furnace.getType()
                    || !known.levels().equals(fu.portableLevels(furnace))) remember(furnace);
        }
    }

    void loadIndex() {
        fu.index.load(fu.indexStore.load());
    }

    private void queueIndexSave() {
        if (!fu.plugin.isEnabled() || !fu.indexSaveQueued.compareAndSet(false, true)) return;
        fu.tasks.later(100L, () -> {
            fu.indexSaveQueued.set(false);
            if (fu.indexStore.readOnly()) return;
            FurnaceIndex.State state = fu.index.save();
            fu.tasks.async(() -> fu.indexStore.save(state));
        });
    }
}
