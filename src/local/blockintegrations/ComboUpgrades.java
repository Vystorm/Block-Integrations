package local.blockintegrations;

import local.blockintegrations.PluginFlags.Key;
import static local.blockintegrations.BlockIntegrations.flags;

import Vystorm.vystorm_core._parsersDebuggerEtc.debugger.DebugMessages;

import org.bukkit.Sound;
import org.bukkit.entity.Player;
import Vystorm.vystorm_core.lang.Lang;
import java.util.EnumMap;
import org.bukkit.GameMode;

/** Upgrade rules of {@link ComboManager}: costs, maximum levels, paying and applying an upgrade, harvest profiles and blueprints. Server thread only. */
final class ComboUpgrades {
    private final ComboManager m;

    ComboUpgrades(ComboManager m) { this.m = m; }

    /** Highest level of an upgrade path for a combo type (the fuel machines cap some paths, 2.51.0). */
    int maxLevel(ComboType type, ComboUpgrade upgrade) {
        if (type.liftOrGripper()) return m.liftGripper.levelCap(type, upgrade, m.maximumLevel);
        if (upgrade == ComboUpgrade.RANGE && !type.fuelMachine() && type != ComboType.WARP_PAD && type.supports(upgrade)) {
            int base = type == ComboType.HEAL ? m.healAuraRadius : m.plugin.comboBaseRange(type);
            return m.rangeBlocksPerLevel <= 0 ? 0 : Math.min(m.maximumLevel, Math.ceilDiv(32 - base, m.rangeBlocksPerLevel));
        }
        return type.fuelMachine() ? m.fuelMachines.levelCap(type, upgrade, m.maximumLevel) : m.maximumLevel;
    }

    /** XP price of the next level; the chunk loader's player mode has its own price (2.51.0). */
    int upgradeCost(ComboType type, ComboUpgrade upgrade, int currentLevel) {
        if (type == ComboType.BOOSTER && upgrade == ComboUpgrade.COOLDOWN) {
            long base = m.plugin.comboBaseCooldown(type);
            if (ComboScaling.cooldown(base, currentLevel, m.cooldownReductionPerLevel, m.minimumCooldownTicks)
                    == ComboScaling.cooldown(base, currentLevel + 1, m.cooldownReductionPerLevel, m.minimumCooldownTicks)) return 0;
        }
        int special = type.fuelMachine() ? m.fuelMachines.specialCost(type, upgrade) : -1;
        return special >= 0 ? special : upgradeCost(upgrade, currentLevel);
    }

    /** The level that counts now: 0 while combos.enabled (upgrades) is off. */
    int effectiveLevel(Combo combo, ComboUpgrade upgrade) {
        return m.enabled && combo.type.supports(upgrade) ? Math.min(combo.level(upgrade), m.maxLevel(combo.type, upgrade)) : 0;
    }

    long cooldownFor(ComboType type, int level, long baseTicks) {
        return ComboScaling.cooldown(baseTicks, level, m.cooldownReductionPerLevel, m.minimumCooldownTicks);
    }

    /**
     * Checks and applies a combo upgrade: permissions, complete combo (chunk loaded), supported path, max level, the
     * offer the player saw ({@code expectedLevel < 0} skips it) and the XP cost. Used by the upgrade dialog and the web
     * page (which additionally requires the builder or an admin); on success the player gets the chat confirmation.
     */
    UpgradeResult applyUpgrade(Player player, BlockKey key, ComboUpgrade upgrade, int expectedLevel, int expectedCost) {
        return m.applyUpgrade(player, key, upgrade, expectedLevel, expectedCost, true);
    }

    /** As above; {@code announce = false} skips the per-step chat line and sound (blueprints report once). */
    UpgradeResult applyUpgrade(Player player, BlockKey key, ComboUpgrade upgrade, int expectedLevel, int expectedCost, boolean announce) {
        Lang lang = m.plugin.lang();
        if (!player.hasPermission("blockintegrations.combos") || !player.hasPermission("blockintegrations.combos.upgrade"))
            return UpgradeResult.of(UpgradeResult.Outcome.NO_PERMISSION);
        if (m.store.readOnly()) {
            lang.send(player, "upgrade-storage");
            return UpgradeResult.of(UpgradeResult.Outcome.STORAGE);
        }
        Combo combo = m.validCombo(key);
        if (combo == null) return UpgradeResult.of(UpgradeResult.Outcome.GONE);
        if (!flags(m.plugin).tell(Key.COMBOS, player, key)) return UpgradeResult.of(UpgradeResult.Outcome.AREA_DENIED);
        if (!combo.type.supports(upgrade)) return UpgradeResult.of(UpgradeResult.Outcome.UNSUPPORTED);
        if (!m.warps().mayUpgradeWarpPad(player, combo)) return UpgradeResult.of(UpgradeResult.Outcome.NO_PERMISSION);
        int currentLevel = combo.level(upgrade);
        if (currentLevel >= m.maxLevel(combo.type, upgrade)) return new UpgradeResult(UpgradeResult.Outcome.MAXED, currentLevel, 0);
        int cost = m.upgradeCost(combo.type, upgrade, currentLevel);
        if (expectedLevel >= 0 && (currentLevel != expectedLevel || cost != expectedCost))
            return new UpgradeResult(UpgradeResult.Outcome.CHANGED, currentLevel, cost);
        if (!combo.upgrade(upgrade, m.maxLevel(combo.type, upgrade), () -> m.takeExperience(player, cost)))
            return new UpgradeResult(UpgradeResult.Outcome.NEED_XP, currentLevel, cost);
        m.queueSave();
        m.plugin.structuresChanged(combo.owner());
        DebugMessages.low("[ComboManager] Upgrade applied: " + combo.type.configKey
                + "/" + upgrade.configKey + " level=" + combo.level(upgrade));
        if (announce) {
            player.playSound(player.getLocation(), Sound.BLOCK_ANVIL_USE, 0.7F, 1.35F);
            lang.send(player, "upgrade.done", "upgrade", lang.plain(player, combo.type.upgradeNameKey(upgrade)),
                    "level", combo.level(upgrade), "cost", cost);
        }
        return new UpgradeResult(UpgradeResult.Outcome.DONE, combo.level(upgrade), cost);
    }

    /**
     * Machine groups in the dashboard: the owner pauses or resumes a harvester from anywhere. Same rights as the
     * profile dialog, but no distance check. Quiet (the group page reports the count).
     */
    boolean setHarvestProfileRemote(Player player, Combo combo, HarvestProfile profile) {
        if (combo == null || !m.menus().canEditHarvestProfile(player, combo)) return false;
        combo.harvestProfile(profile);
        m.queueSave();
        return true;
    }

    /** Recheck the actual machine, owner and distance when a dialog action arrives. */
    boolean setHarvestProfile(Player player, Combo combo, HarvestProfile profile) {
        if (!m.menus().canEditHarvestProfile(player, combo)) {
            m.plugin.lang().send(player, "harvest-profile.unavailable");
            return false;
        }
        if (!ChatLinks.near(m.plugin, player, combo.key, "chat.too-far.combo")) return false;
        combo.harvestProfile(profile);
        m.queueSave();
        m.plugin.lang().send(player, "harvest-profile.changed", "profile", m.plugin.lang().plain(player, profile.nameKey()));
        return true;
    }

    int upgradeCost(ComboUpgrade upgrade, int currentLevel) {
        return ComboUpgradeCosts.at(m.upgradeCosts.get(upgrade), currentLevel);
    }

    org.bukkit.NamespacedKey blueprintKey(ComboType type) {
        return new org.bukkit.NamespacedKey(m.plugin.host(), "blueprint-" + type.configKey);
    }

    ComboManager.ComboPrint blueprint(Player player, ComboType type) {
        String json = player.getPersistentDataContainer().get(blueprintKey(type), org.bukkit.persistence.PersistentDataType.STRING);
        if (json == null || json.length() > 2048) return null;
        try {
            ComboManager.ComboPrint print = new com.google.gson.Gson().fromJson(json, ComboManager.ComboPrint.class);
            if (print == null || print.type() != type || print.profile() == null || print.levels() == null
                    || print.levels().values().stream().anyMatch(rank -> rank == null || rank < 0 || rank > 10)) return null;
            return print;
        } catch (RuntimeException invalid) { return null; }
    }

    static ComboManager.ComboPrint blueprintOf(Combo combo) {
        EnumMap<ComboUpgrade, Integer> levels = new EnumMap<>(ComboUpgrade.class);
        for (ComboUpgrade upgrade : ComboUpgrade.values()) if (combo.type.supports(upgrade)) levels.put(upgrade, combo.level(upgrade));
        return new ComboManager.ComboPrint(combo.type, levels, combo.harvestProfile(), combo.type == ComboType.VACUUM && combo.automatic());
    }

    /** Raises this combo to the player's blueprint, one paid upgrade at a time, and copies the harvest profile. */
    void applyBlueprint(Player player, BlockKey key) {
        applyBlueprint(player, key, -1);
    }

    void applyBlueprint(Player player, BlockKey key, int approvedSteps) {
        Lang lang = m.plugin.lang();
        if (!m.enabled || !BlockIntegrations.enabled(m.plugin, Feature.BLUEPRINTS) || !player.hasPermission("blockintegrations.combos.upgrade")) return;
        Combo combo = m.validCombo(key);
        ComboManager.ComboPrint print = combo == null ? null : blueprint(player, combo.type);
        if (print == null || combo == null || print.type() != combo.type) { lang.send(player, "combo.incomplete"); return; }
        if (!flags(m.plugin).tell(Key.COMBOS, player, key)) return;
        int done = 0; long spent = 0; UpgradeResult last = null;
        var current = blueprintOf(combo).levels();
        var steps = MachineBlueprints.steps(print.levels(), current);
        int balance = player.getGameMode() == org.bukkit.GameMode.CREATIVE ? Integer.MAX_VALUE : FuelMachines.playerPoints(player);
        int affordable = MachineBlueprints.affordable(steps, current, (u, l) -> m.upgradeCost(combo.type, u, l), balance);
        if (approvedSteps < 0 && affordable < steps.size()) {
            if (affordable == 0) { lang.send(player, "upgrade.need-xp", "cost", m.upgradeCost(combo.type, steps.getFirst(), current.getOrDefault(steps.getFirst(), 0))); return; }
            var offeredSteps = steps.subList(0, affordable);
            long offeredCost = MachineBlueprints.cost(offeredSteps, current, (u, l) -> m.upgradeCost(combo.type, u, l));
            m.plugin.confirm(player, "blueprint-purchase", lang.component(player, "blueprint-partial", "count", affordable, "total", steps.size(), "cost", offeredCost),
                    p -> ChatLinks.near(m.plugin, p, key, "chat.too-far.combo"), p -> {
                        Combo live = m.validCombo(key);
                        if (live != combo || !print.equals(blueprint(p, combo.type)) || !current.equals(blueprintOf(combo).levels())
                                || MachineBlueprints.cost(offeredSteps, current, (u, l) -> m.upgradeCost(combo.type, u, l)) != offeredCost
                                || p.getGameMode() != org.bukkit.GameMode.CREATIVE && FuelMachines.playerPoints(p) < offeredCost) {
                            lang.send(p, "upgrade.offer-changed");
                            return;
                        }
                        applyBlueprint(p, key, affordable);
                    }, p -> {});
            return;
        }
        int limit = approvedSteps < 0 ? steps.size() : Math.min(approvedSteps, affordable);
        for (ComboUpgrade step : steps.subList(0, limit)) {
            last = m.applyUpgrade(player, key, step, -1, 0, false);
            if (!last.done()) break;
            done++; spent += last.cost();
        }
        if (done == steps.size() && (last == null || last.done()) && combo.type == ComboType.HARVESTER && m.mayManage(player, combo) && combo.harvestProfile() != print.profile()) {
            combo.harvestProfile(print.profile());
            m.queueSave();
        }
        if (done == steps.size() && (last == null || last.done()) && combo.type == ComboType.VACUUM && m.mayManage(player, combo) && m.automation.on() && combo.automatic() != print.automatic())
            m.setAutomatic(player, key, print.automatic());
        if (done > 0) player.playSound(player.getLocation(), Sound.BLOCK_ANVIL_USE, 0.7F, 1.35F);
        if (last == null || last.done()) lang.send(player, "blueprint.applied", "steps", done, "cost", spent);
        else if (last.outcome() == UpgradeResult.Outcome.NEED_XP) lang.send(player, "blueprint.partial", "steps", done, "cost", spent, "need", last.cost());
        else lang.send(player, "blueprint.stopped", "steps", done, "cost", spent);
        Combo after = m.validCombo(key);
        if (after != null) m.openMenu(player, after);
    }
}
