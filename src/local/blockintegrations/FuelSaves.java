package local.blockintegrations;

import static local.blockintegrations.BlockIntegrations.flags;

import Vystorm.vystorm_core._parsersDebuggerEtc.debugger.DebugMessages;

import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;

/** Loading and saving the fuel machine state of {@link FuelMachines} (fuel-machines.json). Server thread only unless a method says otherwise. */
final class FuelSaves {
    private final FuelMachines fm;

    FuelSaves(FuelMachines fm) { this.fm = fm; }

    HarvesterStorage.Codec codec() {
        var encoder = fm.plugin.core().data().dataEncoder();
        return new HarvesterStorage.Codec() {
            @Override public String encode(ItemStack item) { return encoder.encodeItem(item); }
            @Override public ItemStack decode(String text) { return encoder.decodeItem(text); }
        };
    }

    void load() {
        load(fm.file.load());
    }

    void load(FuelMachines.FileState loaded) {
        fm.states.clear();
        Set<BlockKey> known = new HashSet<>();
        for (Combo combo : fm.combos.fuelCombos()) known.add(combo.key);
        for (Map.Entry<String, FuelMachines.Record> entry : loaded.machines().entrySet()) {
            try {
                BlockKey key = BlockKey.parse(entry.getKey());
                FuelMachines.Record record = entry.getValue();
                if (record == null) continue;
                FuelMachines.State state = fm.state(key);
                state.tank.left = record.storedXp() == null ? 0.0D : Math.max(0.0D, record.storedXp());
                state.tank.burning = record.burning() == null ? null : Material.getMaterial(record.burning());
                state.side = record.side() == null ? 1 : Math.max(1, record.side() | 1);
                state.paused = Boolean.TRUE.equals(record.paused());
                state.playerMode = Boolean.TRUE.equals(record.playerMode());
                state.xp = record.xp() == null ? 0.0D : Math.max(0.0D, record.xp());
                state.progress = record.progress();
                if (record.skip() != null) state.skip = new LinkedHashSet<>(record.skip());
            } catch (RuntimeException broken) {
                DebugMessages.mid("[BlockIntegrations/FuelMachines] Invalid entry in fuel-machines.json: " + entry.getKey());
            }
        }
        int orphans = fm.fuelStore.load(new HarvesterStorage.State(loaded.fuel()), codec(), known)
                + fm.inputStore.load(new HarvesterStorage.State(loaded.input()), codec(), known);
        if (orphans > 0) fm.plugin.getLogger().warning(orphans + " item stack(s) in fuel-machines.json belong to machines that no longer exist; they are left out.");
    }

    FuelMachines.FileState snapshot() {
        Map<String, FuelMachines.Record> machines = new java.util.TreeMap<>();
        for (Combo combo : fm.combos.fuelCombos()) {
            FuelMachines.State state = fm.states.get(combo.key);
            if (state == null) continue;
            machines.put(combo.key.serialize(), new FuelMachines.Record(state.tank.left > 0 ? state.tank.left : null,
                    state.tank.burning == null || state.tank.left <= 0 ? null : state.tank.burning.name(),
                    state.side > 1 ? state.side : null, state.paused ? Boolean.TRUE : null, state.playerMode ? Boolean.TRUE : null,
                    state.xp > 0 ? state.xp : null, state.skip.isEmpty() ? null : List.copyOf(state.skip), state.progress));
        }
        return new FuelMachines.FileState(machines, fm.fuelStore.snapshot(codec()).storage(), fm.inputStore.snapshot(codec()).storage());
    }

    void queueSave() {
        if (!fm.plugin.isEnabled() || !fm.saveQueued.compareAndSet(false, true)) return;
        fm.tasks.later(40L, () -> {
            fm.saveQueued.set(false);
            FuelMachines.FileState state = snapshot();
            long mine = ++fm.revision;
            fm.tasks.async(() -> fm.write(mine, state));
        });
    }
}
