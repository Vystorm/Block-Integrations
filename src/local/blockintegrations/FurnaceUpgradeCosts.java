package local.blockintegrations;

import java.util.List;

/** Upgrade cost tables of the furnaces: the built-in defaults and the lookup by level. Any thread (no state). */
final class FurnaceUpgradeCosts {
    private FurnaceUpgradeCosts() {}

    /** Default XP cost per level when config.yml lists none for {@code upgrade}. */
    static List<Integer> defaults(FurnaceUpgrade upgrade) {
        return switch (upgrade) {
            case SPEED -> List.of(100, 175, 275, 400, 550,
                    750, 1000, 1300, 1650, 2050);
            case FUEL -> List.of(75, 125, 200, 300, 425,
                    575, 775, 1000, 1300, 1650);
            case YIELD -> List.of(150, 250, 375, 525, 700,
                    900, 1150, 1450, 1800, 2200);
            case MULTISMELT -> List.of(300, 500, 750, 1100, 1500,
                    2000, 2600, 3300, 4100, 5000);
            case XP_BOOST -> List.of(250, 600, 1100, 1800, 2700);
        };
    }

    /** Cost of the next step from {@code currentLevel}; levels past the list cost as much as its last entry. */
    static int at(List<Integer> costs, int currentLevel) {
        return costs.get(Math.min(currentLevel, costs.size() - 1));
    }
}
