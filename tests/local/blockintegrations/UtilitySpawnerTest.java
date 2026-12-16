package local.blockintegrations;

import Vystorm.vystorm_core.API;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;
import org.bukkit.*;
import org.bukkit.block.*;
import org.bukkit.entity.*;
import org.bukkit.event.block.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BlockStateMeta;
import org.bukkit.persistence.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class UtilitySpawnerTest {
    final BlockIntegrations plugin = TestCore.context();
    final World world = mock(World.class);
    final Block block = mock(Block.class);
    final Player player = mock(Player.class);
    final CreatureSpawner source = mock(CreatureSpawner.class);
    final PersistentDataContainer saved = mock(PersistentDataContainer.class);
    final Location location = new Location(world, 3, 60, 2);
    final List<Runnable> nextTick = new ArrayList<>();
    UtilityUpgradeManager manager;

    @BeforeEach void setUp() {
        when(plugin.core()).thenReturn(mock(API.class, RETURNS_DEEP_STUBS));
        when(plugin.on(Feature.SPAWNER)).thenReturn(true);
        when(plugin.getLogger()).thenReturn(Logger.getAnonymousLogger());
        when(block.getWorld()).thenReturn(world);
        when(block.getLocation()).thenReturn(location);
        when(block.getType()).thenReturn(Material.SPAWNER);
        when(block.getState()).thenReturn(source);
        when(world.getUID()).thenReturn(UUID.randomUUID());
        when(world.isChunkLoaded(0, 0)).thenReturn(true);
        when(player.hasPermission("blockintegrations.spawners.pickup")).thenReturn(true);
        when(player.getGameMode()).thenReturn(GameMode.SURVIVAL);
        when(source.getPersistentDataContainer()).thenReturn(saved);
        when(saved.getOrDefault(any(), eq(PersistentDataType.INTEGER), eq(0))).thenReturn(2);
        when(source.getSpawnedType()).thenReturn(EntityType.SKELETON);
        when(source.getSpawnCount()).thenReturn(7);
        manager = spy(new UtilityUpgradeManager(plugin));
        doReturn(true).when(manager).region(location, location);
        doAnswer(call -> { nextTick.add(call.getArgument(1)); return null; }).when(manager.tasks).region(any(org.bukkit.Location.class), any(Runnable.class));
    }

    @Test void finalBreakDropsOneSnapshotAndPlacementRestoresItsMobSettingsAndUpgradeData() {
        BlockStateMeta meta = mock(BlockStateMeta.class);
        doAnswer(call -> { doReturn(call.getArgument(0)).when(meta).getBlockState(); return null; }).when(meta).setBlockState(any());
        when(meta.hasBlockState()).thenReturn(true);
        try (var stacks = mockConstruction(ItemStack.class, (stack, args) -> when(stack.getItemMeta()).thenReturn(meta))) {
            var broken = new BlockBreakEvent(block, player);
            manager.mine(broken);
            var duplicate = new BlockBreakEvent(block, player);
            manager.mine(duplicate);
            assertTrue(duplicate.isCancelled());
            assertFalse(broken.isDropItems());
            assertEquals(0, broken.getExpToDrop());
            assertEquals(1, nextTick.size());
            when(block.getType()).thenReturn(Material.AIR);
            manager.stop(); // normal shutdown between the break and the scheduled delivery
            nextTick.getFirst().run();
            var item = stacks.constructed().getFirst();
            verify(world).dropItemNaturally(location, item);
            verify(meta).setBlockState(source);
            verify(item).setItemMeta(meta);

            CreatureSpawner restored = mock(CreatureSpawner.class);
            PersistentDataContainer destination = mock(PersistentDataContainer.class);
            when(restored.getPersistentDataContainer()).thenReturn(destination);
            when(restored.update(false, false)).thenReturn(true);
            when(block.getType()).thenReturn(Material.SPAWNER);
            when(block.getState()).thenReturn(restored);
            BlockPlaceEvent place = mock(BlockPlaceEvent.class);
            when(place.canBuild()).thenReturn(true);
            when(place.getBlockPlaced()).thenReturn(block);
            when(place.getItemInHand()).thenReturn(item);
            when(place.getPlayer()).thenReturn(player);
            manager.place(place);
            verify(restored).setSpawnedType(EntityType.SKELETON);
            verify(restored).setSpawnCount(7);
            verify(saved).copyTo(destination, true);
            verify(restored).update(false, false);
        }
    }

    @Test void cancelledOrDeniedMiningProducesNoItem() {
        try (var ignored = mockStatic(UtilityUpgradeManager.class)) {
            var item = mock(ItemStack.class);
            ignored.when(() -> UtilityUpgradeManager.pack(source)).thenReturn(item);
            var event = new BlockBreakEvent(block, player);
            manager.mine(event);
            event.setCancelled(true);
            nextTick.getFirst().run();
            when(player.hasPermission("blockintegrations.spawners.pickup")).thenReturn(false);
            var denied = new BlockBreakEvent(block, player);
            manager.mine(denied);
            assertTrue(denied.isCancelled());
            assertEquals(1, nextTick.size());
            verify(world, never()).dropItemNaturally(any(), any());
        }
    }
}
