package local.blockintegrations;

import static local.blockintegrations.FakeItems.stack;
import static org.junit.jupiter.api.Assertions.*;

import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

/** 2.51.0 chain lift (items), mob gripper and the chain variant of the float lift. */
class LiftGripperTest {
    @Test
    void chainsAreFoundByNameOnEveryVersion() {
        assertTrue(Chains.is(Chains.IRON));
        assertTrue(Chains.is(Material.valueOf("COPPER_CHAIN")));
        assertTrue(Chains.is(Material.valueOf("WAXED_OXIDIZED_COPPER_CHAIN")));
        assertFalse(Chains.is(Material.valueOf("LEGACY_COMMAND_CHAIN")), "not a block of today");
        assertFalse(Chains.is(Material.CHAIN_COMMAND_BLOCK));
        assertFalse(Chains.is(Material.IRON_BARS));
    }

    @Test
    void theLiftIsTheLowestChainOnABarrelAndTheGripperARodOnALodestone() {
        assertTrue(ComboType.ITEM_LIFT.matches(Chains.IRON, Material.BARREL, Material.AIR));
        assertFalse(ComboType.ITEM_LIFT.matches(Chains.IRON, Chains.IRON, Material.BARREL), "a chain above the lowest one is not the machine");
        assertFalse(ComboType.ITEM_LIFT.matches(Chains.IRON, Material.CHEST, Material.AIR));
        assertTrue(ComboType.MOB_GRIPPER.matches(Material.LIGHTNING_ROD, Material.LODESTONE, Material.AIR));
        assertFalse(ComboType.MOB_GRIPPER.matches(Material.LIGHTNING_ROD, Material.IRON_BLOCK, Material.AIR));
        assertEquals(ComboType.WARP_PAD, ComboType.byConfigKey("warp-pad"), "the warp pad is untouched");
        assertTrue(ComboType.WARP_PAD.matches(Material.LODESTONE, Material.CRYING_OBSIDIAN, Material.AIR));
    }

    @Test
    void theFloatLiftAcceptsAChainInsteadOfCopperWhileTheVariantIsOn() {
        boolean before = FloatLauncherStructure.chainVariant;
        try {
            FloatLauncherStructure.chainVariant = true;
            assertTrue(FloatLauncherStructure.matches(Material.WHITE_TERRACOTTA, Chains.IRON, Material.REDSTONE_BLOCK));
            assertTrue(FloatLauncherStructure.matches(Material.WHITE_TERRACOTTA, Material.COPPER_BLOCK, Material.REDSTONE_BLOCK));
            FloatLauncherStructure.chainVariant = false;
            assertFalse(FloatLauncherStructure.matches(Material.WHITE_TERRACOTTA, Chains.IRON, Material.REDSTONE_BLOCK));
            assertTrue(FloatLauncherStructure.matches(Material.WHITE_TERRACOTTA, Material.COPPER_BLOCK, Material.REDSTONE_BLOCK));
        } finally {
            FloatLauncherStructure.chainVariant = before;
        }
    }

    @Test
    void theColumnEndsAtTheFirstBlockThatIsNoChainOrAtTheMaximum() {
        Block[] column = new Block[8];
        Material[] types = {Chains.IRON, Chains.IRON, Material.valueOf("COPPER_CHAIN"), Material.CHEST, Material.AIR, Material.AIR, Material.AIR, Material.AIR};
        for (int i = column.length - 1; i >= 0; i--) {
            column[i] = Mockito.mock(Block.class);
            Mockito.when(column[i].getType()).thenReturn(types[i]);
            if (i + 1 < column.length) Mockito.when(column[i].getRelative(0, 1, 0)).thenReturn(column[i + 1]);
        }
        assertEquals(3, LiftGripper.columnHeight(column[0], 64), "copper chains count too, the chest ends it");
        assertEquals(2, LiftGripper.columnHeight(column[0], 2), "never above max-height");
    }

    @Test
    void onlyWhatFitsAtTheTopLeavesTheBarrelAndHigherColumnsTakeLonger() {
        ItemStack sample = stack(Material.WHEAT, 1);
        ItemStack[] top = {stack(Material.WHEAT, 60), stack(Material.STONE, 64), null};
        assertEquals(4 + 64, LiftGripper.room(top, sample));
        assertEquals(0, LiftGripper.room(new ItemStack[] {stack(Material.WHEAT, 64)}, sample), "full: the items wait in the barrel");
        assertEquals(20, LiftGripper.travelTicks(10, 2));
        assertEquals(128, LiftGripper.travelTicks(64, 2));
        assertEquals(1, LiftGripper.travelTicks(10, 0), "at least one tick");
    }

    @Test
    void theGripperPullsOnlyHostileMobsThatAreFree() {
        assertTrue(LiftGripper.pullable(true, false, false, false, false, false, false, false, false));
        assertFalse(LiftGripper.pullable(false, true, false, false, false, false, false, false, false), "animals only when switched on");
        assertTrue(LiftGripper.pullable(false, true, true, false, false, false, false, false, false));
        assertFalse(LiftGripper.pullable(true, false, false, true, false, false, false, false, false), "players and villagers");
        assertFalse(LiftGripper.pullable(true, false, false, false, true, false, false, false, false), "pets");
        assertFalse(LiftGripper.pullable(true, false, false, false, false, true, false, false, false), "named mobs");
        assertFalse(LiftGripper.pullable(true, false, false, false, false, false, true, false, false), "bosses");
        assertFalse(LiftGripper.pullable(true, false, false, false, false, false, false, true, false), "riding");
        assertFalse(LiftGripper.pullable(true, false, false, false, false, false, false, false, true), "on a lead");
    }

    @Test
    void thePullPointsAtTheGripperAndHardlyLifts() {
        Vector push = LiftGripper.pull(10, 64, 0, 0, 64, 0, 0.15, 0.1);
        assertEquals(-0.15, push.getX(), 1e-9);
        assertEquals(0.0, push.getY(), 1e-9);
        Vector up = LiftGripper.pull(0, 50, 0, 0, 64, 1, 0.5, 0.1);
        assertEquals(0.1, up.getY(), 1e-9, "a mob below is lifted at most max-upward");
        Vector down = LiftGripper.pull(0, 70, 0, 0, 64, 0, 0.15, 0.1);
        assertEquals(-0.15, down.getY(), 1e-9, "downward is not capped");
        assertEquals(0.0, LiftGripper.pull(1, 1, 1, 1, 1, 1, 0.15, 0.1).length(), 1e-9);
    }
}
