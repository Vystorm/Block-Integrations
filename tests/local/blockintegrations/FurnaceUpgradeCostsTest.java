package local.blockintegrations;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

class FurnaceUpgradeCostsTest {
    @Test
    void givenXpBoost_whenDefaultsAreRead_thenFiveStepsExist() {
        assertEquals(List.of(250, 600, 1100, 1800, 2700), FurnaceUpgradeCosts.defaults(FurnaceUpgrade.XP_BOOST));
    }

    @Test
    void givenTheOtherUpgrades_whenDefaultsAreRead_thenTenStepsExist() {
        for (FurnaceUpgrade upgrade : FurnaceUpgrade.values())
            if (upgrade != FurnaceUpgrade.XP_BOOST) assertEquals(10, FurnaceUpgradeCosts.defaults(upgrade).size(), upgrade.name());
        assertEquals(5000, FurnaceUpgradeCosts.defaults(FurnaceUpgrade.MULTISMELT).getLast());
    }

    @Test
    void givenALevelPastTheList_whenTheCostIsLookedUp_thenTheLastEntryIsUsed() {
        assertEquals(3, FurnaceUpgradeCosts.at(List.of(1, 2, 3), 9));
        assertEquals(1, FurnaceUpgradeCosts.at(List.of(1, 2, 3), 0));
    }
}
