package local.blockintegrations;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import Vystorm.vystorm_core.lang.Lang;
import java.io.File;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** A config.yml with a YAML error is never saved over, neither at start nor on /bi reload or from the settings menu. */
class BrokenFilesTest {
    /** A pre-2.44.0 config (combos.enabled: false) whose migration would save, with a YAML error in line 4. */
    static final String BROKEN = "combos:\n  enabled: false\n  upgrades: false\n broken here\nradius: 10\n";

    @TempDir Path folder;
    /** Core's YAML part (0.91.0): strict reads and refused saves over a broken config.yml. */
    final Vystorm.vystorm_core.config.YamlFilesInterface yaml = spy(new Vystorm.vystorm_core.config.YamlFilesInterface() {});
    final List<LogRecord> logged = new ArrayList<>();

    static YamlConfiguration bukkitLoad(File file) {
        YamlConfiguration config = new YamlConfiguration();
        try { config.load(file); } catch (Exception ignored) { }
        return config;
    }

    BlockIntegrations plugin(Lang lang) throws Exception {
        BlockIntegrations plugin = mock(BlockIntegrations.class, CALLS_REAL_METHODS);
        BlocksPlugin host = mock(BlocksPlugin.class);
        doReturn(host).when(plugin).host();
        FileConfiguration[] config = {null};
        File file = folder.resolve("config.yml").toFile();
        Logger logger = Logger.getAnonymousLogger();
        logger.setUseParentHandlers(false);
        logger.addHandler(new Handler() {
            @Override public void publish(LogRecord record) { logged.add(record); }
            @Override public void flush() { }
            @Override public void close() { }
        });
        doReturn(folder.toFile()).when(host).getDataFolder();
        doReturn(logger).when(host).getLogger();
        doAnswer(call -> { config[0] = bukkitLoad(file); return null; }).when(host).reloadConfig();
        doAnswer(call -> { if (config[0] == null) config[0] = bukkitLoad(file); return config[0]; }).when(host).getConfig();
        doAnswer(call -> { config[0].save(file); return null; }).when(host).saveConfig();
        Field field = BlockIntegrations.class.getDeclaredField("lang");
        field.setAccessible(true);
        field.set(plugin, lang);
        var core = mock(Vystorm.vystorm_core.API.class, RETURNS_DEEP_STUBS);
        when(core.data().yaml()).thenReturn(yaml);
        Field hub = BlockIntegrations.class.getDeclaredField("core");
        hub.setAccessible(true);
        hub.set(plugin, core);
        return plugin;
    }

    @Test void givenBrokenConfig_whenStartAndReloadReadIt_thenTheFileStaysAndTheReloadAnswerNamesLineAndColumn() throws Exception {
        Path file = folder.resolve("config.yml");
        Files.writeString(file, BROKEN, StandardCharsets.UTF_8);
        byte[] before = Files.readAllBytes(file);
        Lang lang = mock(Lang.class);
        BlockIntegrations plugin = plugin(lang);
        assertNotNull(BlockIntegrations.readConfig(yaml, plugin.host()));
        assertArrayEquals(before, Files.readAllBytes(file), "start changed config.yml");
        logged.clear();
        CommandSender admin = mock(CommandSender.class);
        plugin.reloadCommand(admin);
        verify(lang).send(eq(admin), eq("config-error"), eq("problem"), argThat(p -> p.toString().startsWith("line 4, column ")));
        verify(lang, never()).send(admin, "general.reloaded");
        verify(plugin.host(), never()).reloadConfig();
        verify(plugin.host(), never()).saveConfig();
        assertArrayEquals(before, Files.readAllBytes(file), "reload changed config.yml");
        assertEquals(1, logged.stream().filter(r -> r.getLevel() == Level.SEVERE).count());
        assertFalse(plugin.saveConfig(), "the settings menu does not save over it");
        verify(yaml).safeSave(plugin.host());
        verify(yaml, times(2)).safeReload(plugin.host());
        assertArrayEquals(before, Files.readAllBytes(file));
        for (String code : List.of("en", "de", "fr", "es", "it", "pt_br", "ru", "zh_cn", "nl", "pl", "id", "ja", "ko", "tr", "vi", "el"))
            assertTrue(YamlConfiguration.loadConfiguration(new File("lang/" + code + ".yml")).getString("config-error", "").contains("{problem}"), code);
    }

    @Test void givenValidOldConfig_whenRead_thenTheComboMigrationIsStillSaved() throws Exception {
        Path file = folder.resolve("config.yml");
        Files.writeString(file, "combos:\n  enabled: false\n  upgrades: false\n", StandardCharsets.UTF_8);
        assertNull(BlockIntegrations.readConfig(yaml, plugin(mock(Lang.class)).host()));
        assertTrue(YamlConfiguration.loadConfiguration(file.toFile()).contains(Feature.HEAL.path));
    }

    @Test void givenOldDefaultWarpDistances_whenRead_thenTheyAreRaisedOnceWithABackup() throws Exception {
        Path file = folder.resolve("config.yml");
        Files.writeString(file, "combos:\n  warp-pad:\n    base-distance: 256\n    distance-per-level: 128\n", StandardCharsets.UTF_8);
        assertNull(BlockIntegrations.readConfig(yaml, plugin(mock(Lang.class)).host()));
        YamlConfiguration saved = YamlConfiguration.loadConfiguration(file.toFile());
        assertEquals(1500, saved.getInt("combos.warp-pad.base-distance"));
        assertEquals(850, saved.getInt("combos.warp-pad.distance-per-level"));
        assertTrue(Files.readString(folder.resolve(WarpPadConfigUpgrade.BACKUP_NAME)).contains("base-distance: 256"));
        assertTrue(logged.stream().anyMatch(r -> r.getLevel() == Level.INFO && r.getMessage().contains("1500")));
    }
}
