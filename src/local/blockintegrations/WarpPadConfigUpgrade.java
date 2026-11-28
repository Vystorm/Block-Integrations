package local.blockintegrations;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Logger;
import org.bukkit.configuration.ConfigurationSection;

/**
 * 2.46.0 raised the warp pad distances (256 blocks +128 per level became 1500 +850 per level, 10,000 at level 10). A
 * config.yml that still holds an old default gets the new one, once: each key on its own, values an admin chose stay.
 * Before the file is saved it is copied to {@link #BACKUP_NAME}, and the console says what changed. The marker line in
 * {@link #MARKER_NAME} keeps the update from running again, so an admin may set the old values back.
 */
final class WarpPadConfigUpgrade {
    static final String BASE = "combos.warp-pad.base-distance";
    static final String PER_LEVEL = "combos.warp-pad.distance-per-level";
    static final String MARKER = "warp-pad-distances-2.46.0";
    static final String MARKER_NAME = "config-updates.txt";
    static final String BACKUP_NAME = "config.yml.before-2.46.0";

    private WarpPadConfigUpgrade() {}

    /** Replaces old defaults in {@code config}; returns "key: old -> new" for each change. */
    static List<String> replaceOldDefaults(ConfigurationSection config) {
        List<String> changes = new ArrayList<>();
        replace(config, BASE, WarpPads.OLD_BASE_DISTANCE, WarpPads.DEFAULT_BASE_DISTANCE, changes);
        replace(config, PER_LEVEL, WarpPads.OLD_DISTANCE_PER_LEVEL, WarpPads.DEFAULT_DISTANCE_PER_LEVEL, changes);
        return changes;
    }

    private static boolean holdsOld(ConfigurationSection config, String path, int old) {
        return config.contains(path, true) && config.isInt(path) && config.getInt(path) == old;
    }

    private static void replace(ConfigurationSection config, String path, int old, int now, List<String> changes) {
        if (!config.contains(path, true) || !config.isInt(path) || config.getInt(path) != old) return;
        config.set(path, now);
        changes.add(path + ": " + old + " -> " + now);
    }

    /**
     * Runs the update once for the plugin folder {@code dataFolder}: nothing happens when the marker is there or the
     * file holds neither key. {@code save} writes {@code config} to config.yml. Returns whether a value changed.
     */
    static boolean run(Path dataFolder, ConfigurationSection config, Logger log, Runnable save) {
        Path marker = dataFolder.resolve(MARKER_NAME);
        try {
            if (Files.isRegularFile(marker) && Files.readAllLines(marker, StandardCharsets.UTF_8).contains(MARKER)) return false;
        } catch (IOException unreadable) {
            return false; // better no update than one that runs on every start
        }
        if (config == null || !config.contains(BASE, true) && !config.contains(PER_LEVEL, true)) return false;
        boolean old = holdsOld(config, BASE, WarpPads.OLD_BASE_DISTANCE) || holdsOld(config, PER_LEVEL, WarpPads.OLD_DISTANCE_PER_LEVEL);
        List<String> changes = List.of();
        if (old) {
            Path file = dataFolder.resolve("config.yml");
            Path backup = dataFolder.resolve(BACKUP_NAME);
            try {
                if (Files.isRegularFile(file) && !Files.exists(backup)) Files.copy(file, backup, StandardCopyOption.COPY_ATTRIBUTES);
            } catch (IOException failure) {
                log.warning("config.yml could not be copied to " + BACKUP_NAME + " (" + failure.getMessage()
                        + "); the warp pad distances stay as they are until the next start.");
                return false;
            }
            changes = replaceOldDefaults(config);
            save.run();
            log.info("Warp pads: the old default distances were raised to the 2.46.0 defaults (" + String.join(", ", changes)
                    + "; 10,000 blocks at level 10). The previous config.yml is in " + BACKUP_NAME + ".");
        }
        try {
            String header = Files.exists(marker) ? "" : "# One-time config.yml updates BlockIntegrations has done. Remove a line to run it again.\n";
            Files.writeString(marker, header + MARKER + "\n", StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException failure) {
            log.warning(MARKER_NAME + " could not be written: " + failure.getMessage());
        }
        return !changes.isEmpty();
    }
}
