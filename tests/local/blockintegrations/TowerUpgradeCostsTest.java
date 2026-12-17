package local.blockintegrations;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

class TowerUpgradeCostsTest {
    @Test
    void givenLooting_whenDefaultsAreRead_thenThreeStepsExist() {
        assertEquals(List.of(500, 1250, 2500), TowerUpgradeCosts.defaults(TowerUpgrade.LOOTING));
    }

    @Test
    void givenDamageRangeAndSpeed_whenDefaultsAreRead_thenTenStepsExist() {
        assertEquals(10, TowerUpgradeCosts.defaults(TowerUpgrade.DAMAGE).size());
        assertEquals(10, TowerUpgradeCosts.defaults(TowerUpgrade.RANGE).size());
        assertEquals(2300, TowerUpgradeCosts.defaults(TowerUpgrade.SPEED).getLast());
    }

    @Test
    void givenALevelPastTheList_whenTheCostIsLookedUp_thenTheLastEntryIsUsed() {
        assertEquals(1250, TowerUpgradeCosts.at(List.of(500, 1250), 7));
        assertEquals(500, TowerUpgradeCosts.at(List.of(500, 1250), 0));
    }
}
