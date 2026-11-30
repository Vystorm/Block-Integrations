package local.blockintegrations;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import local.blockintegrations.PluginFlags.Key;
import org.bukkit.Location;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import Vystorm.vystorm_core.region.AreaFlag;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PluginFlagsTest {
    @Test void oldCoreNeedsNoRegistry() {
        var flags = PluginFlags.create(false, null);
        var at = mock(Location.class);
        var player = mock(Player.class);
        for (Key key : Key.values()) {
            assertTrue(flags.allowed(key, at));
            assertTrue(flags.allowed(key, player, at));
            assertTrue(flags.tell(key, player, at));
        }
    }

    @Test void everyBundleDescribesExactlyTheRegisteredFlags() throws Exception {
        Set<String> expected = Arrays.stream(Key.values()).flatMap(key -> Stream.of(key.id(), key.id() + "-desc"))
                .collect(Collectors.toSet());
        try (var files = Files.newDirectoryStream(Path.of("lang"), "*.yml")) {
            for (Path file : files) {
                var section = YamlConfiguration.loadConfiguration(file.toFile()).getConfigurationSection("area-flag");
                assertNotNull(section, file.toString());
                assertEquals(expected, section.getKeys(false), file.toString());
                for (String key : expected) assertFalse(section.getString(key, "").isBlank(), file + "/" + key);
            }
        }
    }

    @ParameterizedTest @EnumSource(Key.class)
    void registeredHandleReturnsItsOwnDenial(Key denied) {
        var plugin = mock(BlockIntegrations.class, RETURNS_DEEP_STUBS);
        var registry = plugin.core().area().flags();
        when(plugin.lang().ref(anyString())).thenAnswer(call -> call.getArgument(0));
        var player = mock(Player.class);
        var at = mock(Location.class);
        for (Key key : Key.values()) {
            var handle = mock(AreaFlag.class);
            String label = "area-flag." + key.id();
            when(registry.register(plugin, key.id(), key.playerAction ? AreaFlag.Kind.PLAYER : AreaFlag.Kind.WORLD,
                    label, label + "-desc")).thenReturn(handle);
            when(handle.allowed(at)).thenReturn(key != denied);
            when(handle.allowed(player, at)).thenReturn(key != denied);
            when(handle.allowedOrTell(player, at)).thenReturn(key != denied);
        }
        var flags = PluginFlags.create(true, plugin);
        for (Key key : Key.values()) {
            assertEquals(key != denied, flags.allowed(key, at));
            if (key.playerAction) {
                assertEquals(key != denied, flags.allowed(key, player, at));
                assertEquals(key != denied, flags.tell(key, player, at));
            }
        }
    }
}
