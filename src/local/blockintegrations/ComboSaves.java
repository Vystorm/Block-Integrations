package local.blockintegrations;

import static local.blockintegrations.BlockIntegrations.flags;

import Vystorm.vystorm_core._parsersDebuggerEtc.debugger.DebugMessages;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Loading and saving of {@link ComboManager}'s machines (combos.yml state). Server thread only unless a method says otherwise. */
final class ComboSaves {
    private final ComboManager m;

    ComboSaves(ComboManager m) { this.m = m; }

    void loadCombos() {
        loadCombos(m.store.load());
    }

    void loadCombos(ComboManager.CombosState state) {
        m.combos.clear();
        m.warpGuests.clear();
        for (Map.Entry<String, List<String>> access : state.warpAccess().entrySet()) {
            try {
                java.util.Set<UUID> guests = new java.util.concurrent.CopyOnWriteArraySet<>();
                if (access.getValue() != null) for (String guest : access.getValue()) guests.add(UUID.fromString(guest));
                if (!guests.isEmpty()) m.warpGuests.put(UUID.fromString(access.getKey()), guests);
            } catch (RuntimeException exception) {
                DebugMessages.mid("[BlockIntegrations/ComboManager] Invalid warp pad access entry in combos.json: " + access.getKey());
            }
        }
        for (Map.Entry<String, ComboManager.ComboRecord> saved : state.combos().entrySet()) {
            try {
                BlockKey key = BlockKey.parse(saved.getKey());
                ComboManager.ComboRecord record = saved.getValue();
                ComboType type = ComboType.byConfigKey(record.type() == null ? "" : record.type());
                if (type == null) {
                    throw new IllegalArgumentException("unknown type");
                }
                Map<ComboUpgrade, Integer> levels = new EnumMap<>(ComboUpgrade.class);
                for (ComboUpgrade upgrade : ComboUpgrade.values()) {
                    levels.put(upgrade, record.levels().getOrDefault(upgrade.configKey, 0));
                }
                Combo loaded = new Combo(key, type, levels, 10);
                if (record.owner() != null && !record.owner().isBlank()) loaded.owner(UUID.fromString(record.owner()));
                if (type == ComboType.WARP_PAD) {
                    loaded.name(WarpPads.cleanName(record.name()));
                    loaded.publicPad(Boolean.TRUE.equals(record.publicPad()));
                    if (record.guests() != null) for (String guest : record.guests()) {
                        try { if (loaded.padGuests().size() < WarpPads.MAX_GUESTS) loaded.padGuests().add(UUID.fromString(guest)); }
                        catch (IllegalArgumentException invalid) {
                            DebugMessages.mid("[BlockIntegrations/ComboManager] Invalid warp pad guest in combos.json: " + saved.getKey());
                        }
                    }
                }
                if (type == ComboType.XP_COLLECTOR && record.xp() != null) loaded.storedXp(record.xp());
                if (type == ComboType.HARVESTER) loaded.harvestProfile(HarvestProfile.parse(record.harvestProfile()));
                if (type == ComboType.VACUUM) loaded.automatic(Boolean.TRUE.equals(record.automatic()));
                m.combos.put(key, loaded);
            } catch (RuntimeException exception) {
                DebugMessages.mid("[BlockIntegrations/ComboManager] Invalid combination entry in combos.json: " + saved.getKey());
            }
        }
    }

    void queueSave() {
        if (!m.plugin.isEnabled() || !m.saveQueued.compareAndSet(false, true)) {
            return;
        }
        m.tasks.now(() -> {
            m.saveQueued.set(false);
            m.saveCombos();
        });
    }

    void saveCombos() {
        Map<String, ComboManager.ComboRecord> records = new java.util.LinkedHashMap<>();
        for (Combo combo : m.combos.values()) {
            Map<String, Integer> levels = new java.util.TreeMap<>();
            for (ComboUpgrade upgrade : ComboUpgrade.values()) {
                if (combo.type.supports(upgrade)) {
                    levels.put(upgrade.configKey, combo.level(upgrade));
                }
            }
            records.put(combo.key.serialize(), new ComboManager.ComboRecord(combo.type.configKey,
                    combo.owner() == null ? null : combo.owner().toString(), levels, combo.name(),
                    combo.type == ComboType.XP_COLLECTOR ? Integer.valueOf(combo.storedXp()) : null,
                    combo.type == ComboType.HARVESTER ? combo.harvestProfile().key : null,
                    combo.type == ComboType.WARP_PAD && combo.publicPad() ? Boolean.TRUE : null,
                    combo.type == ComboType.WARP_PAD ? combo.padGuests().stream().map(UUID::toString).toList() : null,
                    combo.type == ComboType.VACUUM && combo.automatic() ? Boolean.TRUE : null));
        }
        Map<String, List<String>> access = new java.util.TreeMap<>();
        m.warpGuests.forEach((owner, guests) -> {
            if (!guests.isEmpty()) access.put(owner.toString(), guests.stream().map(UUID::toString).toList());
        });
        m.store.save(new ComboManager.CombosState(records, access));
    }
}
