package local.blockintegrations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 2.46.0: a config.yml that still holds the old default warp pad distances (256, +128 per level) gets the new ones
 * (1500, +850 per level) once, with a backup and a console line; distances an admin chose stay.
 */
class WarpPadConfigUpgradeTest {
    private static final String BASE = "combos.warp-pad.base-distance";
    private static final String PER_LEVEL = "combos.warp-pad.distance-per-level";
    @TempDir Path dir;

    private final List<String> log = new ArrayList<>();

    private Logger logger() {
        Logger logger = Logger.getAnonymousLogger();
        logger.setUseParentHandlers(false);
        logger.addHandler(new Handler() {
            @Override public void publish(LogRecord record) { log.add(record.getMessage()); }
            @Override public void flush() {}
            @Override public void close() {}
        });
        return logger;
    }

    private Path config(String base, String perLevel) throws Exception {
        Path file = dir.resolve("config.yml");
        Files.writeString(file, "# my server\ncombos:\n  warp-pad:\n    enabled: true\n    base-distance: " + base
                + "\n    distance-per-level: " + perLevel + "\n    cooldown-ticks: 100\n");
        return file;
    }

    private boolean run(Path file, YamlConfiguration yaml) {
        return WarpPadConfigUpgrade.run(dir, yaml, logger(), () -> {
            try { yaml.save(file.toFile()); } catch (java.io.IOException failure) { throw new java.io.UncheckedIOException(failure); }
        });
    }

    @Test
    void oldDefaultsAreReplacedWithABackupAndAConsoleLine() throws Exception {
        Path file = config("256", "128");
        String before = Files.readString(file);
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file.toFile());
        assertTrue(run(file, yaml));
        YamlConfiguration saved = YamlConfiguration.loadConfiguration(file.toFile());
        assertEquals(1500, saved.getInt(BASE));
        assertEquals(850, saved.getInt(PER_LEVEL));
        assertEquals(100, saved.getInt("combos.warp-pad.cooldown-ticks"), "other keys stay");
        Path backup = dir.resolve(WarpPadConfigUpgrade.BACKUP_NAME);
        assertTrue(Files.isRegularFile(backup), "backup made");
        assertEquals(before, Files.readString(backup), "the backup is the file as it was");
        assertEquals(1, log.size());
        assertTrue(log.get(0).contains("256") && log.get(0).contains("1500") && log.get(0).contains("128") && log.get(0).contains("850"), log.get(0));
        assertTrue(log.get(0).contains(WarpPadConfigUpgrade.BACKUP_NAME), log.get(0));
    }

    @Test
    void distancesAnAdminChoseStay() throws Exception {
        Path file = config("4000", "500");
        String before = Files.readString(file);
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file.toFile());
        assertFalse(run(file, yaml));
        assertEquals(before, Files.readString(file), "file untouched");
        assertFalse(Files.exists(dir.resolve(WarpPadConfigUpgrade.BACKUP_NAME)), "no backup needed");
        assertEquals(List.of(), log);
    }

    @Test
    void eachKeyIsJudgedOnItsOwn() throws Exception {
        Path file = config("1000", "128");
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file.toFile());
        assertTrue(run(file, yaml));
        YamlConfiguration saved = YamlConfiguration.loadConfiguration(file.toFile());
        assertEquals(1000, saved.getInt(BASE), "changed by the admin: kept");
        assertEquals(850, saved.getInt(PER_LEVEL), "still the old default: raised");
    }

    @Test
    void runsOnlyOnceSoAnAdminMayGoBackToTheOldValues() throws Exception {
        Path file = config("256", "128");
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file.toFile());
        assertTrue(run(file, yaml));
        Files.writeString(file, Files.readString(file).replace("1500", "256").replace("850", "128"));
        YamlConfiguration again = YamlConfiguration.loadConfiguration(file.toFile());
        assertFalse(run(file, again));
        assertEquals(256, YamlConfiguration.loadConfiguration(file.toFile()).getInt(BASE));
        assertTrue(Files.readString(dir.resolve(WarpPadConfigUpgrade.MARKER_NAME)).contains(WarpPadConfigUpgrade.MARKER));
    }

    @Test
    void aConfigWithoutTheKeysIsLeftAlone() throws Exception {
        Path file = dir.resolve("config.yml");
        Files.writeString(file, "language: auto\n");
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file.toFile());
        assertFalse(run(file, yaml));
        assertEquals("language: auto\n", Files.readString(file));
    }

    @Test
    void theOldConfigFrom2_43GetsTheNewDistances() throws Exception {
        Path file = dir.resolve("config.yml");
        Files.copy(Path.of("tests/resources/config-2.43.yml"), file);
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file.toFile());
        assertEquals(256, yaml.getInt(BASE), "test setup");
        assertTrue(run(file, yaml));
        assertEquals(1500, YamlConfiguration.loadConfiguration(file.toFile()).getInt(BASE));
    }

    @Test
    void thePackagedConfigAlreadyHoldsTheNewDefaults() {
        YamlConfiguration packaged = YamlConfiguration.loadConfiguration(new File("config.yml"));
        assertEquals(WarpPads.DEFAULT_BASE_DISTANCE, packaged.getInt(BASE));
        assertEquals(WarpPads.DEFAULT_DISTANCE_PER_LEVEL, packaged.getInt(PER_LEVEL));
        assertEquals(10_000, WarpPads.reach(packaged.getInt(BASE), packaged.getInt(PER_LEVEL), packaged.getInt("combos.upgrades.maximum-level")));
        assertTrue(packaged.getBoolean("combos.warp-pad.public.enabled"));
        assertEquals(3, packaged.getInt("combos.warp-pad.public.max-per-player"));
    }
}
