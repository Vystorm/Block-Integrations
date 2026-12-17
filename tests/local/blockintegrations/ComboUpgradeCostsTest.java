package local.blockintegrations;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

class ComboUpgradeCostsTest {
    @Test
    void givenEveryUpgrade_whenDefaultsAreRead_thenTenRisingCostsExist() {
        for (ComboUpgrade upgrade : ComboUpgrade.values()) {
            List<Integer> costs = ComboUpgradeCosts.defaults(upgrade);
            assertEquals(10, costs.size(), upgrade.name());
            for (int i = 1; i < costs.size(); i++) assertEquals(true, costs.get(i) > costs.get(i - 1), upgrade.name());
        }
    }

    @Test
    void givenRangeDefaults_whenFirstAndLastAreRead_thenTheyMatchTheShippedTable() {
        assertEquals(50, ComboUpgradeCosts.defaults(ComboUpgrade.RANGE).getFirst());
        assertEquals(1050, ComboUpgradeCosts.defaults(ComboUpgrade.POWER).getLast());
    }

    @Test
    void givenALevelPastTheList_whenTheCostIsLookedUp_thenTheLastEntryIsUsed() {
        List<Integer> costs = List.of(5, 7, 9);
        assertEquals(5, ComboUpgradeCosts.at(costs, 0));
        assertEquals(9, ComboUpgradeCosts.at(costs, 2));
        assertEquals(9, ComboUpgradeCosts.at(costs, 12));
    }
}
