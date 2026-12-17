package local.blockintegrations;

import static local.blockintegrations.BlockIntegrations.flags;

import Vystorm.vystorm_core._parsersDebuggerEtc.debugger.DebugMessages;

import java.util.Map;
import java.util.UUID;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

/** Loading and saving of {@link TowerManager}'s towers (towers state file). Server thread only unless a method says otherwise. */
final class TowerSaves {
    private final TowerManager tm;

    TowerSaves(TowerManager tm) { this.tm = tm; }

    void loadTowers() {
        loadTowers(tm.store.load());
    }

    void loadTowers(TowerManager.TowersState state) {
        tm.towers.clear();
        var encoder = tm.plugin.core().data().dataEncoder();
        for (Map.Entry<String, TowerManager.TowerRecord> saved : state.towers().entrySet()) {
            try {
                BlockKey key = BlockKey.parse(saved.getKey());
                TowerManager.TowerRecord record = saved.getValue();
                TowerType type = TowerType.byConfigKey(record.type() == null ? "" : record.type());
                if (type == null) {
                    throw new IllegalArgumentException("unknown type");
                }
                // Always up to 6 rows: if the loot chest was made smaller, older items are kept.
                ItemStack[] contents = new ItemStack[54];
                for (Map.Entry<Integer, String> slot : record.loot().entrySet()) {
                    if (slot.getKey() == null || slot.getKey() < 0 || slot.getKey() >= contents.length) continue;
                    ItemStack item = encoder.decodeItem(slot.getValue());
                    if (item != null && !item.getType().isAir() && item.getAmount() > 0) contents[slot.getKey()] = item;
                }
                Tower loaded = new Tower(key, type, record.damageLevel(), record.rangeLevel(), record.speedLevel(),
                        record.lootingLevel(), 10, record.storedExperience(), contents);
                if (record.owner() != null && !record.owner().isBlank()) loaded.owner(UUID.fromString(record.owner()));
                loaded.targetProfile = TowerControls.TargetProfile.load(record.targetProfile());
                loaded.redstoneMode = TowerControls.RedstoneMode.load(record.redstoneMode());
                loaded.controls.load(record.grants());
                tm.towers.put(key, loaded);
            } catch (RuntimeException exception) {
                DebugMessages.mid("[BlockIntegrations/TowerManager] Invalid tower entry in towers.json: " + saved.getKey());
            }
        }
    }

    void queueSave() {
        if (!tm.plugin.isEnabled() || !tm.saveQueued.compareAndSet(false, true)) {
            return;
        }
        // Batched (not after every kill); the file itself is written asynchronously.
        tm.tasks.later(tm.saveDelayTicks, () -> {
            tm.saveQueued.set(false);
            saveTowers(true);
        });
    }

    void saveTowers() {
        saveTowers(false);
    }

    /** Snapshot on the server thread (items are encoded here), file write asynchronously or directly. */
    void saveTowers(boolean async) {
        var encoder = tm.plugin.core().data().dataEncoder();
        Map<String, TowerManager.TowerRecord> records = new java.util.LinkedHashMap<>();
        for (Tower tower : tm.towers.values()) {
            Inventory openLoot = tm.lootInventories.get(tower.key);
            if (openLoot != null) {
                tower.setLootContents(openLoot.getContents());
            }
            Map<Integer, String> loot = new java.util.TreeMap<>();
            ItemStack[] contents = tower.lootContents(tm.loot().lootSize(tower));
            for (int slot = 0; slot < contents.length; slot++) {
                ItemStack item = contents[slot];
                if (item != null && !item.getType().isAir() && item.getAmount() > 0) {
                    loot.put(slot, encoder.encodeItem(item));
                }
            }
            records.put(tower.key.serialize(), new TowerManager.TowerRecord(tower.type.configKey,
                    tower.level(TowerUpgrade.DAMAGE), tower.level(TowerUpgrade.RANGE), tower.level(TowerUpgrade.SPEED),
                    tower.level(TowerUpgrade.LOOTING), tower.storedExperience(),
                    tower.owner() == null ? null : tower.owner().toString(), loot,
                    tower.targetProfile.name(), tower.redstoneMode.name(), tower.controls.snapshot()));
        }
        TowerManager.TowersState state = new TowerManager.TowersState(records);
        long revision = ++tm.nextSaveRevision;
        if (async && tm.plugin.isEnabled()) tm.tasks.async(() -> tm.persistSnapshot(revision, state));
        else tm.persistSnapshot(revision, state);
    }
}
