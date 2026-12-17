package local.blockintegrations;

import local.blockintegrations.PluginFlags.Key;
import static local.blockintegrations.BlockIntegrations.flags;

import java.util.ArrayList;
import java.util.List;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import Vystorm.vystorm_core._parsersDebuggerEtc.debugger.DebugMessages;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.event.EventPriority;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.BoundingBox;

/** World rules of {@link FuelMachines}: stage handlers for anchors and torch parts, switching machines off, and the mob spawn rules of mega torches and player mode. Server thread only unless a method says otherwise. */
final class FuelListener {
    private final FuelMachines fm;

    FuelListener(FuelMachines fm) { this.fm = fm; }

    /** Tells the player and refuses: a charged anchor (it could explode) or a lantern on a beacon's base. */
    boolean refuseForming(Player player, ComboType type, Block control) {
        String problem = FuelMachines.formingProblem(type, control);
        if (problem == null) return false;
        fm.plugin.lang().send(player, problem);
        return true;
    }

    static boolean charged(Block block) {
        return block.getBlockData() instanceof org.bukkit.block.data.type.RespawnAnchor anchor && anchor.getCharges() > 0;
    }

    /**
     * Stage ADJUST: right-clicks on a chunk loader's anchor never reach the anchor itself (no glowstone charge, no
     * respawn point, no explosion), in every dimension. Placing a block against it still works; the sneak click with
     * an empty main hand stays the machine menu (ComboManager, stage ACT).
     */
    void onAnchorUse(org.bukkit.event.player.PlayerInteractEvent event) {
        if (event.getAction() != org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK || event.getClickedBlock() == null) return;
        Block block = event.getClickedBlock();
        if (block.getType() != Material.RESPAWN_ANCHOR) return;
        Combo combo = fm.combos.combo(BlockKey.of(block));
        if (combo == null || combo.type != ComboType.CHUNK_LOADER) return;
        Player player = event.getPlayer();
        if (event.getHand() == org.bukkit.inventory.EquipmentSlot.HAND && player.isSneaking() && VanillaClicks.empty(player.getInventory().getItemInMainHand())) return;
        event.setUseInteractedBlock(org.bukkit.event.Event.Result.DENY);
        ItemStack item = event.getItem();
        if (item != null && item.getType() == Material.GLOWSTONE) {
            event.setUseItemInHand(org.bukkit.event.Event.Result.DENY);
            fm.plugin.lang().send(player, "chunk-loader.no-charge");
        }
    }

    /** The registered mega torch whose cauldron is this block, or null. */
    Combo torchAt(Block block) {
        Combo combo = fm.combos.combo(BlockKey.of(block));
        return combo != null && combo.type == ComboType.MEGA_TORCH ? combo : null;
    }

    /** Stage OBSERVE: a diamond block or the cauldron of a torch was broken. */
    void onTorchPartBreak(org.bukkit.event.block.BlockBreakEvent event) {
        Material type = event.getBlock().getType();
        if (type != Material.DIAMOND_BLOCK && !ComboType.isCauldron(type) || fm.lastAreas.isEmpty()) return;
        Block block = event.getBlock();
        for (int up = 0; up <= 2; up++) {
            Combo torch = torchAt(block.getRelative(0, up, 0));
            if (torch != null) switchOff(torch);
        }
        fm.tasks.region(block.getLocation(), fm::refreshTorches);
    }

    /** A torch that lost its lava or a diamond block stops now (index rebuilt at once). */
    void switchOff(Combo torch) {
        FuelMachines.State state = fm.state(torch.key);
        if (!state.torchActive) return;
        state.torchActive = false;
        fm.torchAreas.remove(torch.key);
        synchronized (fm.torchLock) {
            List<TorchIndex.Area> areas = new ArrayList<>();
            for (TorchIndex.Area area : fm.lastAreas) if (!area.key().equals(torch.key)) areas.add(area);
            fm.lastAreas = List.copyOf(areas);
            fm.torches.rebuild(areas);
        }
    }

    /** Re-checks every loaded torch's blocks now and rebuilds the index (no fuel is used here). */
    void refreshTorches() {
        List<TorchIndex.Area> areas = new ArrayList<>();
        for (Combo combo : fm.combos.fuelCombos()) {
            if (combo.type != ComboType.MEGA_TORCH) continue;
            FuelMachines.State state = fm.state(combo.key);
            Block control = fm.combos.loadedBlock(combo.key);
            if (control != null && !ComboType.MEGA_TORCH.matches(control)) state.torchActive = false;
            else if (control != null && fm.torchOn && !fm.torchNeedsFuel) state.torchActive = true;
            if (fm.torchOn && state.torchActive && flags(fm.plugin).allowed(Key.MEGA_TORCH, combo.key)) areas.add(new TorchIndex.Area(combo.key, fm.torchRadius(fm.combos.effectiveLevel(combo, ComboUpgrade.RANGE))));
        }
        synchronized (fm.torchLock) {
            if (!areas.equals(fm.lastAreas)) {
                fm.lastAreas = List.copyOf(areas);
                fm.torches.rebuild(areas);
            }
        }
    }

    void removed(Combo combo, Block control) {
        if (!combo.type.fuelMachine()) return;
        BlockKey key = combo.key;
        fm.endPlayerMobs(key, true);
        fm.tickets.release(key);
        FuelMachines.State state = fm.states.remove(key);
        List<ItemStack> items = new ArrayList<>(fm.fuelStore.takeAll(key));
        items.addAll(fm.inputStore.takeAll(key));
        if (control != null) {
            Location at = control.getLocation().add(0.5D, 0.5D, 0.5D);
            for (ItemStack item : items) control.getWorld().dropItemNaturally(at, item);
            int spill = state == null ? 0 : XpBurner.whole(state.xp) + XpBurner.whole(state.tank.left); // burner store, loader/torch store
            if (spill > 0) XpCollector.spillAt(control.getLocation().add(0.5D, 1.0D, 0.5D), spill);
        }
        fm.queueSave();
    }

    /**
     * The mob spawning game rule (doMobSpawning, spawn_mobs on 26.x). Read by reflection: the string form is gone on
     * Spigot 26.x and the typed form differs between versions; when nothing answers, spawning counts as on.
     */
    static boolean mobSpawningRule(World world) {
        for (String name : new String[] {"doMobSpawning", "spawn_mobs"}) {
            Object value = null;
            try {
                value = World.class.getMethod("getGameRuleValue", String.class).invoke(world, name);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError absent) {
                try {
                    Class<?> rules = Class.forName("org.bukkit.GameRule");
                    Object rule = rules.getMethod("getByName", String.class).invoke(null, name);
                    if (rule != null) value = World.class.getMethod("getGameRuleValue", rules).invoke(world, rule);
                } catch (ReflectiveOperationException | RuntimeException | LinkageError none) {
                    value = null;
                }
            }
            if (value != null && !String.valueOf(value).isBlank()) return !String.valueOf(value).equalsIgnoreCase("false");
        }
        return true;
    }

    /** Spawn and safe areas (Core regions, building denied) never get mobs from a loader. */
    boolean protectedArea(Location at) {
        for (var region : fm.plugin.core().area().regions().at(at)) if (MachineReach.guards(region)) return true;
        return false;
    }

    int hostilesIn(World world, List<ChunkTickets.ChunkRef> chunks) {
        int minX = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (ChunkTickets.ChunkRef chunk : chunks) {
            minX = Math.min(minX, chunk.x()); maxX = Math.max(maxX, chunk.x());
            minZ = Math.min(minZ, chunk.z()); maxZ = Math.max(maxZ, chunk.z());
        }
        BoundingBox box = new BoundingBox(minX << 4, world.getMinHeight(), minZ << 4, (maxX + 1) << 4, world.getMaxHeight(), (maxZ + 1) << 4);
        int count = 0;
        java.util.function.Predicate<Entity> hostile = entity -> entity instanceof LivingEntity && MobKinds.hostile(entity.getType());
        Location middle = new Location(world, box.getCenterX(), box.getCenterY(), box.getCenterZ());
        for (Entity entity : Places.nearby(Entity.class, middle, box.getWidthX() / 2, box.getHeight() / 2, box.getWidthZ() / 2, hostile,
                () -> world.getNearbyEntities(box, hostile))) count++;
        return count;
    }

    /**
     * Mobs a loader spawned in player mode keep from despawning only while the mode runs: when it ends (fuel out,
     * switched off, broken) they get the normal despawn rules back, and vanilla removes them as soon as a real player is
     * far enough away. {@code loadedOnly}: only chunks that are loaded are looked at (never loads one).
     */
    void endPlayerMobs(BlockKey loader, boolean loadedOnly) {
        World world = Bukkit.getWorld(loader.worldId());
        if (world == null) return;
        String tag = loader.serialize();
        for (ChunkTickets.ChunkRef ref : fm.tickets.chunks(loader)) {
            if (!world.isChunkLoaded(ref.x(), ref.z())) continue;
            fm.places.chunk(world, ref.x(), ref.z(), () -> {
                if (!world.isChunkLoaded(ref.x(), ref.z())) return;
                Chunk chunk = world.getChunkAt(ref.x(), ref.z());
                for (Entity entity : chunk.getEntities()) release(entity, tag);
            });
        }
    }

    void release(Entity entity, String tag) {
        String own = entity.getPersistentDataContainer().get(fm.spawnedTag, PersistentDataType.STRING);
        if (own == null || tag != null && !tag.equals(own)) return;
        entity.getPersistentDataContainer().remove(fm.spawnedTag);
        if (entity instanceof LivingEntity living) living.setRemoveWhenFarAway(true);
    }

    boolean blocksSpawn(Location at, String reason, EntityType type) {
        if (at == null || at.getWorld() == null || type == null) return false;
        if (!TorchIndex.blocks(fm.torchReasons, reason, MobKinds.hostile(type), MobKinds.animal(type), fm.torchAnimals)) return false;
        TorchIndex.Area area = fm.coveringTorch(at);
        if (area == null) return false;
        // a torch does not reach into a protected area it does not stand in (that area keeps its own spawn rules)
        Location origin = new Location(at.getWorld(), area.key().x() + 0.5D, area.key().y() + 0.5D, area.key().z() + 0.5D);
        if (new MachineReach(fm.plugin.core().area().regions(), origin).shut(at)) return false;
        fm.torchBlocked++;
        return true;
    }

    TorchIndex.Area coveringTorch(Location at) {
        return fm.torches.covering(at.getWorld().getUID(), at.getX(), at.getY(), at.getZ(),
                key -> flags(fm.plugin).allowed(Key.MEGA_TORCH, key));
    }

    /** Paper's PreCreatureSpawnEvent (before the mob exists), found by reflection so Spigot never links it. */
    void registerPreSpawn() {
        Class<? extends org.bukkit.event.Event> type;
        try {
            type = Class.forName("com.destroystokyo.paper.event.entity.PreCreatureSpawnEvent").asSubclass(org.bukkit.event.Event.class);
        } catch (ClassNotFoundException | LinkageError absent) {
            return;
        }
        try {
            java.lang.reflect.Method location = type.getMethod("getSpawnLocation"), entity = type.getMethod("getType"), reason = type.getMethod("getReason");
            fm.plugin.getServer().getPluginManager().registerEvent(type, fm, EventPriority.LOW, (listener, event) -> {
                if (!type.isInstance(event) || !fm.torchOn || fm.torches.size() == 0) return;
                try {
                    if (event instanceof org.bukkit.event.Cancellable cancellable && !cancellable.isCancelled()
                            && fm.blocksSpawn((Location) location.invoke(event), String.valueOf(reason.invoke(event)), (EntityType) entity.invoke(event)))
                        cancellable.setCancelled(true);
                } catch (ReflectiveOperationException ignored) {
                    // the normal spawn event still decides
                }
            }, fm.plugin.host(), true);
        } catch (NoSuchMethodException changed) {
            DebugMessages.mid("[FuelMachines] PreCreatureSpawnEvent has other methods; mega torches use the spawn event only");
        }
    }
}
