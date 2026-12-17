package local.blockintegrations;

import local.blockintegrations.PluginFlags.Key;
import static local.blockintegrations.BlockIntegrations.flags;

import Vystorm.vystorm_core._parsersDebuggerEtc.debugger.DebugMessages;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

/** The per-second work of {@link FuelMachines}: burning fuel, chunk loaders, mega torches, XP burners, hopper feeding and player mode. Server thread only unless a method says otherwise. */
final class FuelTicks {
    private final FuelMachines fm;

    FuelTicks(FuelMachines fm) { this.fm = fm; }

    /** Every second: chunk loaders hold or let go and burn, torches burn and the torch index follows. */
    void everySecond() {
        List<TorchIndex.Area> areas = new ArrayList<>();
        Set<BlockKey> present = new HashSet<>();
        List<Combo> machines = fm.combos.fuelCombos();
        for (Combo combo : machines) {
            present.add(combo.key);
            if (combo.type == ComboType.CHUNK_LOADER) fm.places.due(combo.key, combo.key, () -> loaderSecond(combo));
            else if (combo.type == ComboType.MEGA_TORCH) fm.places.due(combo.key, combo.key, () -> {
                TorchIndex.Area area = torchSecond(combo);
                if (area != null) fm.torchAreas.put(combo.key, area);
                else fm.torchAreas.remove(combo.key);
            });
        }
        // machines that vanished without a break event (older data, a removed world): let go of their chunks
        for (BlockKey loader : fm.tickets.loaders()) if (!present.contains(loader)) {
            fm.endPlayerMobs(loader, false);
            fm.tickets.release(loader);
        }
        // On Paper the torches above ran inline; on Folia this uses what their threads found last time.
        fm.torchAreas.keySet().retainAll(present);
        for (Combo combo : machines) {
            TorchIndex.Area area = combo.type == ComboType.MEGA_TORCH ? fm.torchAreas.get(combo.key) : null;
            if (area != null) areas.add(area);
        }
        synchronized (fm.torchLock) {
            if (!areas.equals(fm.lastAreas)) {
                fm.lastAreas = List.copyOf(areas);
                fm.torches.rebuild(areas);
            }
        }
    }

    private boolean hasFuel(BlockKey key, FuelMachines.State state) {
        return state.tank.left > 0.0D || FuelTank.stored(fm.fuelStore.contents(key), fm::xpValue) > 0.0D;
    }

    /** XP an item is worth as fuel: exactly its XP-burner value (0 = refused). */
    double xpValue(ItemStack item) {
        return XpBurner.value(fm.burner, item);
    }

    /** The chunk loader's XP store at a Capacity level. */
    int loaderCapacity(int level) {
        return XpCollector.capacity(fm.loaderBaseCapacity, fm.loaderCapacityPerLevel, level);
    }

    /** Whether the loader runs in player mode right now (unlocked, switched on, switch and caps allow it). */
    boolean playerModeActive(Combo combo, FuelMachines.State state) {
        return fm.playerModeOn && state.playerMode && fm.combos.effectiveLevel(combo, ComboUpgrade.DURATION) > 0;
    }

    void loaderSecond(Combo combo) {
        BlockKey key = combo.key;
        FuelMachines.State state = fm.state(key);
        Block control = fm.combos.loadedBlock(key);
        if (control != null && !ComboType.CHUNK_LOADER.isControl(control.getType())) {
            fm.combos.valid(key); // removes it and spills
            return;
        }
        boolean complete = control == null || ComboType.CHUNK_LOADER.matches(control);
        String why = (!fm.loaderOn || !flags(fm.plugin).allowed(Key.CHUNK_LOADER, key)) ? "switched-off" : !complete ? "incomplete" : control != null && FuelListener.charged(control) ? "charged" : combo.owner() == null ? "no-owner" : state.paused ? "paused"
                : !hasFuel(key, state) ? "fuel" : null;
        if (why != null) {
            if (fm.tickets.holds(key)) {
                fm.endPlayerMobs(key, true);
                fm.tickets.release(key);
                fm.queueSave();
            }
            state.status = why;
            state.wanted = List.of();
            return;
        }
        int side = Math.min(state.side, fm.allowedSide(fm.combos.effectiveLevel(combo, ComboUpgrade.RANGE)));
        List<ChunkTickets.ChunkRef> wanted = ChunkTickets.square(key.worldId(), key.chunkX(), key.chunkZ(), side, state.skip);
        if (!wanted.equals(state.wanted) || !fm.tickets.holds(key)) {
            fm.tickets.request(key, wanted);
            state.wanted = wanted;
        }
        int held = fm.tickets.chunks(key).size();
        ChunkTickets.ChunkRef centre = new ChunkTickets.ChunkRef(key.worldId(), key.chunkX(), key.chunkZ());
        if (held == 0) {
            state.status = "capped";
            return;
        }
        if (!fm.tickets.placed(centre) || control == null) {
            state.status = "starting";
            return;
        }
        // the 10x price only while the mode can spawn at all (not in peaceful, not with monsters off on the server)
        boolean player = fm.playerModeActive(combo, state) && fm.playerModeOn && control.getWorld().getDifficulty() != org.bukkit.Difficulty.PEACEFUL
                && control.getWorld().getAllowMonsters();
        double perTick = FuelTank.perTick(held, FuelTank.efficiency(fm.combos.effectiveLevel(combo, ComboUpgrade.POWER), fm.efficiencyStep, fm.efficiencyFloor),
                player ? fm.playerModeFactor : 1.0D) * FuelTank.xpPerChunkTick(fm.xpPerChunkMinute);
        Inventory inventory = fm.fuelStore.inventory(key);
        if (!state.tank.consume(perTick * 20.0D, FuelTank.inventory(inventory, fm::xpValue, state.tank))) {
            fm.endPlayerMobs(key, true);
            fm.tickets.release(key);
            state.status = "fuel";
            state.wanted = List.of();
            DebugMessages.low("[FuelMachines] Chunk loader out of fuel at " + key.serialize());
        } else {
            state.status = held < wanted.size() ? "capped" : "running";
        }
        fm.queueSave();
    }

    TorchIndex.Area torchSecond(Combo combo) {
        BlockKey key = combo.key;
        FuelMachines.State state = fm.state(key);
        Block control = fm.combos.loadedBlock(key);
        if (control != null && !ComboType.MEGA_TORCH.isControl(control.getType())) {
            fm.combos.valid(key);
            return null;
        }
        if (!fm.torchOn || !flags(fm.plugin).allowed(Key.MEGA_TORCH, key)) {
            state.torchActive = false;
            return null;
        }
        if (control != null) {
            boolean complete = ComboType.MEGA_TORCH.matches(control);
            if (!complete) state.torchActive = false;
            else if (!fm.torchNeedsFuel) state.torchActive = true;
            else {
                state.torchActive = state.tank.consume(20.0D * FuelTank.xpPerChunkTick(fm.torchXpPerMinute), FuelTank.inventory(fm.fuelStore.inventory(key), fm::xpValue, state.tank));
                fm.queueSave();
            }
        } else if (!fm.torchNeedsFuel) {
            state.torchActive = true; // unloaded: the stored machine still counts (the chunks around it may be loaded)
        }
        return state.torchActive ? new TorchIndex.Area(key, fm.torchRadius(fm.combos.effectiveLevel(combo, ComboUpgrade.RANGE))) : null;
    }

    /** Check due cycles every tick so a Speed level can shorten a cycle by even one tick. */
    void burnerPass() {
        if (!fm.burnerOn) return;
        long now = ++fm.burnerTick;
        for (Combo combo : fm.combos.fuelCombos()) {
            if (combo.type != ComboType.XP_BURNER) continue;
            BlockKey key = combo.key;
            FuelMachines.State state = fm.state(key);
            if (now < state.nextCycle) continue;
            state.nextCycle = now + 5; // idle or unloaded machines only need occasional checks
            if (!fm.inputStore.hasItems(key)) continue;
            fm.places.due(key, key, () -> burnerCycle(combo, state, now));
        }
    }

    /** One XP burner cycle, on the thread of its chunk. */
    private void burnerCycle(Combo combo, FuelMachines.State state, long now) {
        BlockKey key = combo.key;
        {
            Block control = fm.combos.loadedBlock(key);
            if (control == null || !ComboType.XP_BURNER.matches(control)) return;
            if (!flags(fm.plugin).allowed(Key.XP_BURNER, control.getLocation())) return;
            state.nextCycle = now + fm.cycleTicks(fm.combos.effectiveLevel(combo, ComboUpgrade.COOLDOWN));
            int capacity = XpBurner.capacity(fm.burner, fm.combos.effectiveLevel(combo, ComboUpgrade.DURATION));
            double before = state.xp;
            var previous = state.progress;
            XpBurner.cycle(fm.burner, fm.inputStore.inventory(key), state, XpBurner.budget(fm.burner, fm.combos.effectiveLevel(combo, ComboUpgrade.POWER)), capacity);
            state.status = state.xp >= capacity ? "full" : "running";
            if (state.xp != before || !java.util.Objects.equals(previous, state.progress)) {
                fm.queueSave();
                if (fm.burnerParticles) {
                    Location at = control.getLocation().add(0.5D, 1.0D, 0.5D);
                    fm.plugin.core().particle().spawn(Particle.ENCHANT, at, 4, 0.2D, 0.2D, 0.2D, 0.4D, null);
                    if (XpBurner.whole(state.xp) > XpBurner.whole(before))
                        control.getWorld().playSound(at, Sound.BLOCK_GRINDSTONE_USE, 0.25F, 1.4F);
                }
            }
        }
    }

    /** Every 8 ticks (hopper speed): a hopper pointing into a fuel machine hands over one accepted item. */
    void hopperPass() {
        for (Combo combo : fm.combos.fuelCombos()) {
            boolean usesFuel = combo.type == ComboType.CHUNK_LOADER && fm.loaderOn || combo.type == ComboType.MEGA_TORCH && fm.torchOn && fm.torchNeedsFuel;
            boolean usesInput = combo.type == ComboType.XP_BURNER && fm.burnerOn;
            if (!usesFuel && !usesInput) continue;
            fm.places.due(combo.key, combo.key, () -> {
                Block control = fm.combos.loadedBlock(combo.key);
                if (control == null || !combo.type.matches(control)) return;
                Key flag = usesInput ? Key.XP_BURNER : combo.type == ComboType.CHUNK_LOADER ? Key.CHUNK_LOADER : Key.MEGA_TORCH;
                if (!flags(fm.plugin).allowed(flag, control.getLocation())) return;
                if (feed(combo, control, usesFuel ? fm.fuelStore : fm.inputStore,
                        item -> XpBurner.value(fm.burner, item) > 0.0D)) {
                    fm.hopperFeeds++;
                    fm.queueSave();
                }
            });
        }
    }

    /**
     * One item from each unlocked hopper that points into the machine (from above or a side). A hopper in a protected
     * area the machine does not stand in, in another city, or where the city plugin denies the owner containers, gives
     * nothing (the same rules as the harvester's hoppers).
     */
    private boolean feed(Combo combo, Block control, HarvesterStorage store, java.util.function.Predicate<ItemStack> accept) {
        MachineReach reach = null;
        boolean moved = false;
        for (BlockFace face : FuelMachines.FEED_FACES) {
            Block spot = control.getRelative(face);
            if (!MachineHoppers.feedsInto(spot, face)) continue;
            if (spot.isBlockPowered() || spot.isBlockIndirectlyPowered()) continue;
            if (!(fm.plugin.core().compat().platform().getState(spot, false) instanceof org.bukkit.block.Hopper hopper)) continue;
            if (reach == null) reach = new MachineReach(fm.plugin.core().area().regions(), control.getLocation());
            var here = reach.at(spot.getLocation());
            if (!MachineReach.city(here).equals(reach.city()) || reach.shut(here)) continue;
            if (combo.owner() != null && !ChestAccess.cityAllows(combo.owner(), spot.getLocation())) continue;
            Inventory target = store.inventory(combo.key);
            if (target == null) return moved;
            if (Harvester.pullOne(hopper.getInventory(), target, accept)) moved = true;
        }
        return moved;
    }

    /** Every 2 seconds: a few portal particles over running chunk loaders (Core's particle budget). */
    void effects() {
        if (!fm.loaderParticles || !fm.loaderOn) return;
        for (BlockKey key : fm.tickets.loaders()) {
            FuelMachines.State state = fm.states.get(key);
            if (state == null || !"running".equals(state.status) && !"capped".equals(state.status)) continue;
            fm.places.due(key, key, () -> {
                Block control = fm.combos.loadedBlock(key);
                if (control == null) return;
                fm.plugin.core().particle().spawn(Particle.REVERSE_PORTAL, control.getLocation().add(0.5D, 1.1D, 0.5D), 6, 0.25D, 0.2D, 0.25D, 0.01D, null);
            });
        }
    }

    void playerModeTick() {
        if (!fm.playerModeOn || !fm.loaderOn) return;
        if (++fm.playerModeClock % fm.playerModeInterval != 0) return;
        long start = System.nanoTime();
        for (BlockKey key : fm.tickets.loaders()) {
            Combo combo = fm.combos.combo(key);
            FuelMachines.State state = fm.states.get(key);
            if (combo == null || state == null || !fm.playerModeActive(combo, state) || !"running".equals(state.status) && !"capped".equals(state.status)) continue;
            if (!flags(fm.plugin).allowed(Key.CHUNK_LOADER, key)) continue;
            // A loader's chunks are loaded side by side, so they belong to the loader's region on Folia.
            fm.places.due(key, key, () -> spawnPass(key, fm.tickets.chunks(key)));
        }
        fm.playerModeNanos += System.nanoTime() - start;
    }

    private void spawnPass(BlockKey key, List<ChunkTickets.ChunkRef> held) {
        World world = Bukkit.getWorld(key.worldId());
        if (world == null || held.isEmpty() || world.getDifficulty() == org.bukkit.Difficulty.PEACEFUL || !world.getAllowMonsters()) return;
        if (!FuelListener.mobSpawningRule(world)) return;
        List<LoaderSpawns.Weighted> list = fm.playerModeMobs.getOrDefault(world.getEnvironment(), List.of());
        if (list.isEmpty()) return;
        List<ChunkTickets.ChunkRef> ready = new ArrayList<>();
        for (ChunkTickets.ChunkRef chunk : held) if (fm.tickets.placed(chunk) && Places.readable(world, chunk.x(), chunk.z())) ready.add(chunk);
        if (ready.isEmpty()) return;
        fm.playerModePasses++;
        int cap = LoaderSpawns.cap(ready.size(), fm.playerModeMobsPerChunk, fm.playerModeMaxMobs);
        int alive = fm.hostilesIn(world, ready);
        if (alive >= cap) return;
        int spawned = 0;
        for (int attempt = 0; attempt < fm.playerModeAttempts && spawned < fm.playerModeSpawnsPerPass && alive + spawned < cap; attempt++) {
            ChunkTickets.ChunkRef chunk = ready.get(fm.random.nextInt(ready.size()));
            Block feet = LoaderSpawns.spot(world, (chunk.x() << 4) + fm.random.nextInt(16), (chunk.z() << 4) + fm.random.nextInt(16), fm.random);
            if (feet == null || !LoaderSpawns.dark(feet.getLightFromBlocks(), feet.getLightLevel(), fm.random.nextInt(8))) continue;
            Location at = feet.getLocation().add(0.5D, 0.0D, 0.5D);
            if (LoaderSpawns.playerNear(world, at, 24.0D)) continue;
            if (fm.coveringTorch(at) != null) { fm.playerModeTorchSkips++; continue; }
            if (fm.protectedArea(at)) continue;
            EntityType type = LoaderSpawns.pick(list, fm.random.nextInt(Integer.MAX_VALUE));
            if (type == null) continue;
            String tag = key.serialize();
            Entity entity = LoaderSpawns.spawn(world, at, type, created -> {
                if (created instanceof LivingEntity living) living.setRemoveWhenFarAway(false);
                created.getPersistentDataContainer().set(fm.spawnedTag, PersistentDataType.STRING, tag);
            });
            if (entity != null && entity.isValid()) {
                spawned++;
                fm.playerModeSpawned++;
                if (fm.lastSpawns.size() >= 32) fm.lastSpawns.pollFirst();
                fm.lastSpawns.add(at.getBlockX() + "," + at.getBlockY() + "," + at.getBlockZ());
            }
        }
    }
}
