package local.blockintegrations;

import java.util.List;

/** Upgrade cost tables of the combinations: the built-in defaults and the lookup by level. Any thread (no state). */
final class ComboUpgradeCosts {
    private ComboUpgradeCosts() {}

    /** Default XP cost per level when config.yml lists none for {@code upgrade}. */
    static List<Integer> defaults(ComboUpgrade upgrade) {
        return switch (upgrade) {
            case RANGE -> List.of(50, 75, 110, 150, 200, 275, 375, 500, 650, 850);
            case POWER -> List.of(75, 110, 160, 225, 300, 400, 525, 675, 850, 1050);
            case DURATION -> List.of(60, 90, 130, 180, 250, 335, 440, 570, 725, 900);
            case COOLDOWN -> List.of(50, 80, 120, 170, 230, 310, 410, 530, 675, 850);
        };
    }

    /** Cost of the next step from {@code currentLevel}; levels past the list cost as much as its last entry. */
    static int at(List<Integer> costs, int currentLevel) {
        return costs.get(Math.min(currentLevel, costs.size() - 1));
    }
}
