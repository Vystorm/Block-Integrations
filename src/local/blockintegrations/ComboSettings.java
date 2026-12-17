package local.blockintegrations;

import static local.blockintegrations.BlockIntegrations.flags;

import java.util.ArrayList;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.FileConfiguration;

/** Reads {@link ComboManager}'s settings from config.yml into its fields. Server thread only. */
final class ComboSettings {
    private final ComboManager m;

    ComboSettings(ComboManager m) { this.m = m; }

    void loadSettings() {
        FileConfiguration config = m.plugin.getConfig();
        m.enabled = BlockIntegrations.enabled(m.plugin, Feature.COMBO_UPGRADES);
        m.tracking = BlockIntegrations.enabled(m.plugin, Feature.BLOCKS);
        m.healEnabled = BlockIntegrations.enabled(m.plugin, Feature.HEAL);
        m.harvesterEnabled = BlockIntegrations.enabled(m.plugin, Feature.HARVESTER);
        m.guardEnabled = BlockIntegrations.enabled(m.plugin, Feature.MACHINE_GUARD);
        m.storage.slots(config.getInt("combos.harvester.storage-slots", HarvesterStorage.DEFAULT_SLOTS));
        if (m.plugin.lang() != null) m.storage.title(m.plugin.lang().text(Bukkit.getConsoleSender(), "harvester-storage.title", "name",
                m.plugin.lang().plain(Bukkit.getConsoleSender(), ComboType.HARVESTER.nameKey())));
        m.maximumLevel = Math.max(1, Math.min(10,
                config.getInt("combos.upgrades.maximum-level", 10)));
        m.rangeBlocksPerLevel = Math.max(0, Math.min(5,
                config.getInt("combos.scaling.range-blocks-per-level", 1)));
        m.durationTicksPerLevel = Math.max(0, Math.min(200,
                config.getInt("combos.scaling.duration-ticks-per-level", 10)));
        m.cooldownReductionPerLevel = ComboManager.bounded(config.getDouble(
                "combos.scaling.cooldown-reduction-per-level", 0.05D), 0.0D, 0.1D);
        m.minimumCooldownTicks = Math.max(0L, config.getLong(
                "combos.scaling.minimum-cooldown-ticks", 5L));

        m.powerPerLevel.put(ComboType.LAUNCHER, ComboManager.bounded(config.getDouble(
                "combos.scaling.power-per-level.launcher", 0.08D), 0.0D, 1.0D));
        m.powerPerLevel.put(ComboType.BOOSTER, ComboManager.bounded(config.getDouble(
                "combos.scaling.power-per-level.booster", 0.05D), 0.0D, 1.0D));
        m.powerPerLevel.put(ComboType.FLOAT_LAUNCHER, ComboManager.bounded(config.getDouble(
                "combos.scaling.power-per-level.float-launcher", 0.08D), 0.0D, 1.0D));
        m.powerPerLevel.put(ComboType.HEAL, ComboManager.bounded(config.getDouble(
                "combos.scaling.power-per-level.heal", 0.50D), 0.0D, 4.0D));

        m.healAmount = ComboManager.bounded(config.getDouble("combos.heal.amount", 1.0D), 0.1D, 20.0D);
        m.healAuraRadius = Math.max(1, Math.min(32,
                config.getInt("combos.heal.aura-radius", 3)));
        m.healPulseCooldownTicks = Math.max(1L,
                config.getLong("combos.heal.pulse-cooldown-ticks", 60L));
        m.healDamageCooldownTicks = Math.max(0L,
                config.getLong("combos.heal.damage-cooldown-ticks", 100L));
        m.healMinimumDistance = Math.max(1, Math.min(64,
                config.getInt("combos.heal.minimum-distance", 10)));
        m.healTaskPeriodTicks = Math.max(1L, Math.min(20L,
                config.getLong("combos.heal.task-period-ticks", 5L)));
        m.healParticles = config.getBoolean("combos.heal.play-particles", true);
        m.healSound = config.getBoolean("combos.heal.play-sound", true);

        m.warpPadsEnabled = BlockIntegrations.enabled(m.plugin, Feature.WARP_PADS);
        m.warpBaseDistance = Math.max(8, Math.min(100_000, config.getInt("combos.warp-pad.base-distance", WarpPads.DEFAULT_BASE_DISTANCE)));
        m.warpDistancePerLevel = Math.max(0, Math.min(10_000, config.getInt("combos.warp-pad.distance-per-level", WarpPads.DEFAULT_DISTANCE_PER_LEVEL)));
        m.warpMaxPerPlayer = Math.max(0, Math.min(1000, config.getInt("combos.warp-pad.max-per-player", 10)));
        m.warpPublicOn = BlockIntegrations.enabled(m.plugin, Feature.WARP_PADS_PUBLIC);
        m.warpPublicPerPlayer = Math.max(-1, Math.min(1000, config.getInt("combos.warp-pad.public.max-per-player", WarpPads.DEFAULT_PUBLIC_PER_PLAYER)));
        m.warpParticles = config.getBoolean("combos.warp-pad.play-particles", true);
        m.xpCollectorsEnabled = BlockIntegrations.enabled(m.plugin, Feature.XP_COLLECTOR);
        m.xpBaseCapacity = Math.max(10, Math.min(1_000_000, config.getInt("combos.xp-collector.capacity", 1500)));
        m.xpCapacityPerLevel = Math.max(0, Math.min(1_000_000, config.getInt("combos.xp-collector.capacity-per-level", 1500)));
        m.xpPlayerSafeRadius = ComboManager.bounded(config.getDouble("combos.xp-collector.player-safe-radius", 3.0D), 0.0D, 16.0D);
        m.xpParticles = config.getBoolean("combos.xp-collector.play-particles", true);

        for (ComboUpgrade upgrade : ComboUpgrade.values()) {
            List<Integer> costs = new ArrayList<>(config.getIntegerList(
                    "combos.upgrades." + upgrade.configKey + "-costs"));
            if (costs.isEmpty()) {
                costs = new ArrayList<>(ComboUpgradeCosts.defaults(upgrade));
            }
            costs.replaceAll(cost -> Math.max(0, cost));
            m.upgradeCosts.put(upgrade, List.copyOf(costs));
        }
    }
}
