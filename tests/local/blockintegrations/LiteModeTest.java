package local.blockintegrations;

import java.util.UUID;
import java.util.logging.Logger;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginDescriptionFile;
import org.bukkit.plugin.PluginManager;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class LiteModeTest {
    @ParameterizedTest @NullSource @ValueSource(strings = {"0.64.99", "disabled"})
    void enablesWithMissingOldOrDisabledCore(String coreVersion) {
        assertThrows(ClassNotFoundException.class, () -> Class.forName("Vystorm.vystorm_core.API"));
        BlocksPlugin plugin = mock(BlocksPlugin.class, CALLS_REAL_METHODS);
        Server server = mock(Server.class);
        PluginManager plugins = mock(PluginManager.class);
        Logger log = mock(Logger.class);
        doReturn(server).when(plugin).getServer();
        doReturn(log).when(plugin).getLogger();
        when(server.getPluginManager()).thenReturn(plugins);
        if (coreVersion != null) {
            Plugin core = mock(Plugin.class);
            when(plugins.getPlugin("vystorm_core")).thenReturn(core);
            when(core.isEnabled()).thenReturn(!coreVersion.equals("disabled"));
            when(core.getDescription()).thenReturn(new PluginDescriptionFile("vystorm_core",
                    coreVersion.equals("disabled") ? "0.79.0" : coreVersion, "unused.Main"));
        }
        plugin.onEnable();
        assertNull(plugin.fullPlugin());
        verify(plugins).registerEvents(isA(LiteMode.class), same(plugin));
        verify(log).info(LiteMode.NOTICE);
        plugin.onDisable();
    }

    @Test void selectsFullModeFromTheCoreReleaseNumber() {
        assertFalse(BlocksPlugin.supports("0.64.99"));
        assertTrue(BlocksPlugin.supports("0.65.0"));
        assertTrue(BlocksPlugin.supports("0.79.0-Vystorm-Core-26.2"));
        assertTrue(BlocksPlugin.supports("0.100.0"));
        assertFalse(BlocksPlugin.supports("unknown"));
    }

    @Test void onlyJoiningOperatorsReceiveTheNotice() {
        Player player = mock(Player.class);
        PlayerJoinEvent join = mock(PlayerJoinEvent.class);
        when(join.getPlayer()).thenReturn(player);
        LiteMode mode = new LiteMode();
        mode.onJoin(join);
        verify(player, never()).sendMessage(LiteMode.NOTICE);
        when(player.isOp()).thenReturn(true);
        mode.onJoin(join);
        verify(player).sendMessage(LiteMode.NOTICE);
    }

    @Test void launchingRequiresAJumperOnAnAnchoredPadAndRespectsCooldown() {
        LiteMode mode = new LiteMode();
        Player player = mock(Player.class);
        World world = mock(World.class);
        Block feet = mock(Block.class), slime = mock(Block.class), anchor = mock(Block.class);
        Location from = new Location(world, 0, 61, 0);
        when(world.getBlockAt(from)).thenReturn(feet);
        when(feet.getRelative(0, 0, 0)).thenReturn(feet);
        when(feet.getRelative(0, -1, 0)).thenReturn(slime);
        when(slime.getWorld()).thenReturn(world);
        when(slime.getY()).thenReturn(60);
        when(slime.getType()).thenReturn(Material.SLIME_BLOCK);
        when(world.getMaxHeight()).thenReturn(256);
        when(world.isChunkLoaded(0, 0)).thenReturn(true);
        when(world.getBlockAt(0, 59, 0)).thenReturn(anchor);
        when(anchor.getType()).thenReturn(Material.REDSTONE_BLOCK);
        when(player.getUniqueId()).thenReturn(UUID.randomUUID());
        when(player.getEyeLocation()).thenReturn(from);
        when(player.getLocation()).thenReturn(from);
        when(player.getWorld()).thenReturn(world);
        when(player.hasPermission("blockintegrations.use")).thenReturn(true);
        var move = new PlayerMoveEvent(player, from, from.clone().add(0, 0.3, 0));
        when(player.isOnGround()).thenReturn(false, false, true, false);
        mode.onMove(move);
        mode.onMove(move);
        mode.onMove(move);
        mode.onMove(move);
        Vector expected = new Vector(0, 0.65, 1.7);
        verify(player).setVelocity(expected);

        when(player.getTicksLived()).thenReturn(20);
        when(player.isOnGround()).thenReturn(true, false);
        when(player.hasPermission("blockintegrations.use")).thenReturn(false);
        mode.onMove(move);
        mode.onMove(move);
        verify(player).setVelocity(expected);

        when(player.hasPermission("blockintegrations.use")).thenReturn(true);
        when(player.isOnGround()).thenReturn(true, false);
        mode.onMove(move);
        mode.onMove(move);
        verify(player, times(2)).setVelocity(expected);
    }
}
