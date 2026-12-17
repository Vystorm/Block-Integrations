package local.blockintegrations;

import java.util.List;

/** Upgrade cost tables of the towers: the built-in defaults and the lookup by level. Any thread (no state). */
final class TowerUpgradeCosts {
    private TowerUpgradeCosts() {}

    /** Default XP cost per level when config.yml lists none for {@code upgrade}. */
    static List<Integer> defaults(TowerUpgrade upgrade) {
        return switch (upgrade) {
            case DAMAGE -> List.of(100, 175, 275, 400, 550,
                    750, 1000, 1300, 1650, 2050);
            case RANGE -> List.of(75, 125, 200, 300, 425,
                    575, 775, 1000, 1300, 1650);
            case SPEED -> List.of(125, 200, 300, 425, 600,
                    825, 1100, 1450, 1850, 2300);
            case LOOTING -> List.of(500, 1250, 2500);
        };
    }

    /** Cost of the next step from {@code currentLevel}; levels past the list cost as much as its last entry. */
    static int at(List<Integer> costs, int currentLevel) {
        return costs.get(Math.min(currentLevel, costs.size() - 1));
    }
}
