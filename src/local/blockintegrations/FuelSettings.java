package local.blockintegrations;

import static local.blockintegrations.BlockIntegrations.flags;

import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;

/** Reads the fuel machine settings of {@link FuelMachines} from config.yml. Server thread only. */
final class FuelSettings {
    private final FuelMachines fm;

    FuelSettings(FuelMachines fm) { this.fm = fm; }

    void loadSettings() {
        FileConfiguration config = fm.plugin.getConfig();
        fm.fuelStore.slots(config.getInt("chunk-loader.fuel-slots", 9));
        fm.xpPerChunkMinute = FuelMachines.bounded(config.getDouble("chunk-loader.xp-per-chunk-minute", 0.1D), 0.0001D, 1000.0D);
        fm.loaderBaseCapacity = Math.max(1, Math.min(1_000_000, config.getInt("chunk-loader.capacity", 100)));
        fm.loaderCapacityPerLevel = Math.max(0, Math.min(1_000_000, config.getInt("chunk-loader.capacity-per-level", 100)));
        fm.loaderOn = BlockIntegrations.enabled(fm.plugin, Feature.CHUNK_LOADER);
        fm.playerModeOn = BlockIntegrations.enabled(fm.plugin, Feature.CHUNK_LOADER_PLAYER_MODE);
        fm.burnerOn = BlockIntegrations.enabled(fm.plugin, Feature.XP_BURNER);
        fm.torchOn = BlockIntegrations.enabled(fm.plugin, Feature.MEGA_TORCH);
        fm.loaderMaxPerPlayer = Math.max(0, Math.min(100, config.getInt("chunk-loader.max-per-player", 2)));
        fm.loaderMaxSide = Math.max(1, Math.min(9, config.getInt("chunk-loader.max-range", 5))) | 1;
        fm.tickets.cap(Math.max(0, Math.min(10_000, config.getInt("chunk-loader.server-chunk-cap", 200))));
        fm.ticketsPerTick = Math.max(1, Math.min(64, config.getInt("chunk-loader.tickets-per-tick", 2)));
        fm.efficiencyStep = FuelMachines.bounded(config.getDouble("chunk-loader.efficiency-per-level", 0.04D), 0.0D, 0.1D);
        fm.efficiencyFloor = FuelMachines.bounded(config.getDouble("chunk-loader.efficiency-floor", 0.6D), 0.1D, 1.0D);
        fm.loaderParticles = config.getBoolean("chunk-loader.play-particles", true);
        fm.playerModeFactor = FuelMachines.bounded(config.getDouble("chunk-loader.player-mode.fuel-factor", 10.0D), 1.0D, 1000.0D);
        fm.playerModeUnlockCost = Math.max(0, Math.min(1_000_000, config.getInt("chunk-loader.player-mode.unlock-cost", 3000)));
        fm.playerModePerPlayer = Math.max(0, Math.min(100, config.getInt("chunk-loader.player-mode.max-per-player", 1)));
        fm.playerModeServerCap = Math.max(0, Math.min(1000, config.getInt("chunk-loader.player-mode.server-cap", 10)));
        fm.playerModeMobsPerChunk = Math.max(0, Math.min(16, config.getInt("chunk-loader.player-mode.mobs-per-chunk", 3)));
        fm.playerModeMaxMobs = Math.max(0, Math.min(200, config.getInt("chunk-loader.player-mode.max-mobs", 24)));
        fm.playerModeAttempts = Math.max(1, Math.min(64, config.getInt("chunk-loader.player-mode.attempts-per-pass", 6)));
        fm.playerModeSpawnsPerPass = Math.max(1, Math.min(16, config.getInt("chunk-loader.player-mode.spawns-per-pass", 2)));
        fm.playerModeInterval = Math.max(10L, Math.min(1200L, config.getLong("chunk-loader.player-mode.interval-ticks", 40L)));
        fm.playerModeMobs = LoaderSpawns.read(config.getConfigurationSection("chunk-loader.player-mode.mobs"));
        fm.burner = new XpBurner.Settings(MaterialValues.read(config.getConfigurationSection("xp-burner.values"), XpBurner.DEFAULT_VALUES),
                FuelMachines.bounded(config.getDouble("xp-burner.default-value", 0.0D), 0.0D, 10.0D),
                FuelMachines.bounded(config.getDouble("xp-burner.enchantment-bonus-per-level", 0.25D), 0.0D, 10.0D),
                FuelMachines.bounded(config.getDouble("xp-burner.enchantment-bonus-max", 3.0D), 0.0D, 100.0D),
                Math.max(1L, Math.min(1200L, config.getLong("xp-burner.cycle-ticks", 40L))),
                FuelMachines.bounded(config.getDouble("xp-burner.xp-per-cycle", 1.28), 0.0001, 1_000_000),
                FuelMachines.bounded(config.getDouble("xp-burner.xp-per-cycle-per-level", 1.28), 0, 1_000_000),
                Math.max(10, Math.min(1_000_000, config.getInt("xp-burner.capacity", 1000))),
                Math.max(0, Math.min(1_000_000, config.getInt("xp-burner.capacity-per-level", 1000))),
                HarvesterStorage.boundedSlots(Math.min(54, config.getInt("xp-burner.input-slots", 9))),
                Math.clamp(config.getInt("xp-burner.input-slots-per-level", 9), 0, 54));
        fm.burnerParticles = config.getBoolean("xp-burner.play-particles", true);
        fm.torchBaseRadius = Math.max(1, Math.min(128, config.getInt("mega-torch.radius", 32)));
        fm.torchRadiusPerLevel = Math.max(0, Math.min(32, config.getInt("mega-torch.radius-per-level", 4)));
        fm.torchMaxRadius = Math.max(fm.torchBaseRadius, Math.min(128, config.getInt("mega-torch.max-radius", 64)));
        fm.torchMaxPerPlayer = Math.max(0, Math.min(100, config.getInt("mega-torch.max-per-player", 3)));
        fm.torchNeedsFuel = config.getBoolean("mega-torch.needs-fuel", false);
        fm.torchXpPerMinute = FuelMachines.bounded(config.getDouble("mega-torch.xp-per-minute", 0.1D), 0.0001D, 1000.0D);
        fm.torchAnimals = config.getBoolean("mega-torch.block-animals", false);
        fm.torchReasons = TorchIndex.reasons(config.getStringList("mega-torch.spawn-reasons"));
        if (fm.plugin.lang() != null) {
            CommandSender console = Bukkit.getConsoleSender();
            fm.fuelStore.title(fm.plugin.lang().text(console, "fuel-machines.fuel-title"));
            fm.inputStore.title(fm.plugin.lang().text(console, "fuel-machines.input-title"));
        }
    }

    static boolean migrateParallel(FileConfiguration config) {
        boolean migrated = false;
        for (String suffix : List.of("", "-per-level")) {
            String old = "xp-burner.parallel" + suffix;
            if (!config.contains(old, true)) continue;
            String key = "xp-burner.xp-per-cycle" + suffix;
            if (!config.contains(key, true))
                config.set(key, 1.28 * Math.clamp(config.getInt(old, 1), suffix.isEmpty() ? 1 : 0, 64));
            config.set(old, null);
            migrated = true;
        }
        return migrated;
    }
}
