package local.blockintegrations;

import org.bukkit.Material;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class UtilityUpgradeTest {
    @Test void onlyUpgradedHivesSendGuards() {
        assertEquals(0, UtilityUpgrade.guardRadius(0));
        assertEquals(6, UtilityUpgrade.guardRadius(1));
        assertEquals(12, UtilityUpgrade.guardRadius(2));
        assertSame(UtilityUpgrade.HIVE, UtilityUpgrade.forBlock(Material.BEE_NEST));
    }
    @Test void planterRecognizesOnlyPurchasedCrops() {
        assertNull(UtilityUpgrade.crop(0, Material.WHEAT_SEEDS));
        assertEquals(Material.WHEAT, UtilityUpgrade.crop(1, Material.WHEAT_SEEDS));
        assertNull(UtilityUpgrade.crop(1, Material.CARROT));
        assertEquals(Material.CARROTS, UtilityUpgrade.crop(2, Material.CARROT));
        assertNull(UtilityUpgrade.crop(2, Material.ARROW));
    }
    @Test void shelvesAndTierLimitThirdOffer() {
        assertEquals(30, UtilityUpgrade.offer(30, 0, 40));
        assertEquals(30, UtilityUpgrade.offer(30, 2, 0));
        assertEquals(50, UtilityUpgrade.offer(30, 1, 40));
        assertEquals(100, UtilityUpgrade.offer(30, 2, 40));
    }
    @Test void portableSpawnerRequiresTopTier() {
        assertFalse(UtilityUpgrade.portable(0));
        assertFalse(UtilityUpgrade.portable(1));
        assertTrue(UtilityUpgrade.portable(2));
    }
}
