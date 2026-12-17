package local.blockintegrations;

import static local.blockintegrations.BlockIntegrations.flags;

import java.util.ArrayList;
import java.util.List;
import org.bukkit.configuration.file.FileConfiguration;

/** Reads {@link TowerManager}'s settings from config.yml into its fields. Server thread only. */
final class TowerSettings {
    private final TowerManager tm;

    TowerSettings(TowerManager tm) { this.tm = tm; }

    void loadSettings() {
        FileConfiguration config = tm.plugin.getConfig();
        tm.enabled = BlockIntegrations.enabled(tm.plugin, Feature.TOWERS);
        tm.pauseWhenLootFull = config.getBoolean("towers.pause-when-loot-full", true);
        tm.maximumUpgradeLevel = Math.max(1, Math.min(10,
                config.getInt("towers.upgrades.maximum-level", 10)));
        tm.attackTaskPeriod = Math.max(1L, Math.min(20L,
                config.getLong("towers.attack-task-period-ticks", 2L)));
        int lootRows = Math.max(1, Math.min(6,
                config.getInt("towers.loot.inventory-rows", 6)));
        tm.lootInventorySize = lootRows * 9;
        tm.lootCreditDurationTicks = Math.max(1L,
                config.getLong("towers.loot.kill-credit-duration-ticks", 200L));
        tm.captureNearbyPluginDrops = config.getBoolean(
                "towers.loot.capture-nearby-plugin-drops", true);
        tm.nearbyPluginDropRadius = tm.bounded(config.getDouble(
                "towers.loot.nearby-plugin-drop-radius", 2.0D), 0.5D, 5.0D);
        tm.dropLootWhenBroken = config.getBoolean(
                "towers.loot.drop-contents-when-broken", true);
        tm.maximumTowersPerPlayer = Math.max(0, config.getInt("towers.max-per-player", 8));
        tm.experienceRequiresPlayer = config.getBoolean("towers.experience.require-nearby-player", true);
        tm.experiencePlayerRadius = tm.bounded(config.getDouble("towers.experience.player-radius", 48.0D), 8.0D, 128.0D);
        tm.experienceFromSpawners = config.getBoolean("towers.experience.spawner-mobs", false);
        tm.lineOfSight = config.getBoolean("towers.targeting.line-of-sight", true);
        tm.ignoreNamedMobs = config.getBoolean("towers.targeting.ignore-named-mobs", true);
        tm.saveDelayTicks = Math.max(1L, Math.min(1200L, config.getLong("towers.save-delay-ticks", 100L)));

        for (TowerUpgrade upgrade : TowerUpgrade.values()) {
            List<Integer> costs = new ArrayList<>(config.getIntegerList(
                    "towers.upgrades." + upgrade.configKey + "-costs"));
            if (costs.isEmpty()) {
                costs = new ArrayList<>(TowerUpgradeCosts.defaults(upgrade));
            }
            costs.replaceAll(cost -> Math.max(0, cost));
            tm.upgradeCosts.put(upgrade, List.copyOf(costs));
        }

        for (TowerType type : TowerType.values()) {
            String path = "towers.types." + type.configKey + ".";
            tm.combatStats.put(type, new TowerCombatStats(
                    tm.positive(config.getDouble(path + "base-damage", type.defaultDamage), 0.1D),
                    tm.positive(config.getDouble(path + "damage-per-level", 2.0D), 0.0D),
                    tm.positive(config.getDouble(path + "base-range", type.defaultRange), 1.0D),
                    tm.positive(config.getDouble(path + "range-per-level", 1.5D), 0.0D),
                    Math.max(2, config.getInt(path + "base-cooldown-ticks", type.defaultCooldownTicks)),
                    tm.bounded(config.getDouble(path + "speed-multiplier-per-level", 0.86D), 0.25D, 1.0D),
                    tm.positive(config.getDouble(path + "area-radius", 3.0D), 0.5D),
                    Math.max(0, config.getInt(path + "fire-ticks", 60))));
        }
    }

}
