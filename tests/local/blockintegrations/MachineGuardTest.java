package local.blockintegrations;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import Vystorm.vystorm_core.lang.Lang;
import Vystorm.vystorm_core.schedule.TaskGroup;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedStatic;

/**
 * 2.56.0, combos.guard.enabled: the control block of a finished machine is left out of explosions and stops pistons and
 * water (Slimefun #4033/#2814-style dupes and losses: those fire no break event, so upgrades and storage got lost).
 */
class MachineGuardTest {
    @TempDir Path directory;

    private final UUID worldId = UUID.randomUUID();
    private final World world = mock(World.class);
    private final BlockIntegrations plugin = TestCore.plugin();

    MachineGuardTest() {
        when(plugin.getDataFolder()).thenAnswer(call -> directory.toFile());
        when(plugin.lang()).thenReturn(mock(Lang.class));
        when(world.getUID()).thenReturn(worldId);
        when(world.isChunkLoaded(anyInt(), anyInt())).thenReturn(true);
    }

    private interface Body { void run(ComboManager manager, Map<BlockKey, Combo> machines) throws Exception; }

    @SuppressWarnings("unchecked")
    private void withManager(Body body) throws Exception {
        TaskGroup tasks = mock(TaskGroup.class);
        try (MockedStatic<TaskGroup> groups = mockStatic(TaskGroup.class); MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class)) {
            groups.when(() -> TaskGroup.of(any(), anyString())).thenReturn(tasks);
            bukkit.when(() -> Bukkit.getWorld(worldId)).thenReturn(world);
            ComboManager manager = new ComboManager(plugin);
            var combosField = ComboManager.class.getDeclaredField("combos");
            combosField.setAccessible(true);
            body.run(manager, (Map<BlockKey, Combo>) combosField.get(manager));
        }
    }

    private Block block(int x, Material type) {
        Block block = mock(Block.class);
        when(block.getType()).thenReturn(type);
        when(block.getWorld()).thenReturn(world);
        when(block.getX()).thenReturn(x);
        when(block.getY()).thenReturn(64);
        when(block.getZ()).thenReturn(0);
        return block;
    }

    @Test void controlBlocksOfMachinesAreGuardedAndNothingElse() throws Exception {
        withManager((manager, machines) -> {
            Block composter = block(0, Material.COMPOSTER), hay = block(1, Material.HAY_BLOCK), replaced = block(2, Material.DIRT);
            machines.put(new BlockKey(worldId, 0, 64, 0), new Combo(new BlockKey(worldId, 0, 64, 0), ComboType.HARVESTER, Map.of(), 10));
            machines.put(new BlockKey(worldId, 2, 64, 0), new Combo(new BlockKey(worldId, 2, 64, 0), ComboType.HARVESTER, Map.of(), 10));
            assertTrue(manager.guarded(composter));
            assertFalse(manager.guarded(hay), "a block beside the machine is ordinary");
            assertFalse(manager.guarded(replaced), "a stale entry whose block is gone guards nothing");
            assertFalse(manager.guarded(null));

            List<Block> blast = new ArrayList<>(List.of(composter, hay, replaced));
            blast.removeIf(manager::guarded);
            assertEquals(List.of(hay, replaced), blast, "the explosion keeps everything but the machine");
        });
    }

    /** A column at x: blocks from y 64 upwards, wired so that getRelative and world.getBlockAt agree. */
    private Block[] column(int x, Material... bottomUp) {
        Block[] blocks = new Block[bottomUp.length];
        for (int i = 0; i < bottomUp.length; i++) {
            Block b = mock(Block.class);
            when(b.getType()).thenReturn(bottomUp[i]);
            when(b.getWorld()).thenReturn(world);
            when(b.getX()).thenReturn(x);
            when(b.getY()).thenReturn(64 + i);
            when(b.getZ()).thenReturn(0);
            when(world.getBlockAt(x, 64 + i, 0)).thenReturn(b);
            blocks[i] = b;
        }
        for (int i = 0; i < blocks.length; i++)
            for (int d = 1; d <= 2; d++) {
                Block below = i - d >= 0 ? blocks[i - d] : block(x, Material.STONE);
                when(blocks[i].getRelative(0, -d, 0)).thenReturn(below);
            }
        return blocks;
    }

    @Test void theWholeBuildIsGuardedNotWhatIsAroundIt() throws Exception {
        withManager((manager, machines) -> {
            // mega torch: lava cauldron on two diamond blocks, over a stone floor block
            Block[] torch = column(5, Material.STONE, Material.DIAMOND_BLOCK, Material.DIAMOND_BLOCK, Material.LAVA_CAULDRON);
            machines.put(new BlockKey(worldId, 5, 67, 0), new Combo(new BlockKey(worldId, 5, 67, 0), ComboType.MEGA_TORCH, Map.of(), 10));
            assertTrue(manager.guarded(torch[3]), "control block");
            assertTrue(manager.guarded(torch[2]), "upper diamond block");
            assertTrue(manager.guarded(torch[1]), "lower diamond block");
            assertFalse(manager.guarded(torch[0]), "the floor under the build is ordinary");
            // harvester: only two blocks high, so the block under the hay is ordinary
            Block[] harvester = column(7, Material.STONE, Material.HAY_BLOCK, Material.COMPOSTER);
            machines.put(new BlockKey(worldId, 7, 66, 0), new Combo(new BlockKey(worldId, 7, 66, 0), ComboType.HARVESTER, Map.of(), 10));
            assertTrue(manager.guarded(harvester[1]));
            assertFalse(manager.guarded(harvester[0]));
            // a broken build (the hay already replaced) guards nothing below
            Block[] broken = column(9, Material.DIRT, Material.COMPOSTER);
            machines.put(new BlockKey(worldId, 9, 65, 0), new Combo(new BlockKey(worldId, 9, 65, 0), ComboType.HARVESTER, Map.of(), 10));
            assertFalse(manager.guarded(broken[0]), "no longer part of a complete machine");
        });
    }

    @Test void switchedOffEverythingIsVanilla() throws Exception {
        withManager((manager, machines) -> {
            Block composter = block(0, Material.COMPOSTER);
            machines.put(new BlockKey(worldId, 0, 64, 0), new Combo(new BlockKey(worldId, 0, 64, 0), ComboType.HARVESTER, Map.of(), 10));
            var guard = ComboManager.class.getDeclaredField("guardEnabled");
            guard.setAccessible(true);
            guard.setBoolean(manager, false);
            assertFalse(manager.guarded(composter));
        });
        assertEquals("combos.guard.enabled", Feature.MACHINE_GUARD.path);
        assertTrue(Feature.Switches.read(new org.bukkit.configuration.file.YamlConfiguration()).on(Feature.MACHINE_GUARD), "on by default");
    }
}
