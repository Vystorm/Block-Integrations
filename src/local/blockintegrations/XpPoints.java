package local.blockintegrations;

/** Vanilla experience points per level, for paying machine upgrades in points. Any thread (no state). */
final class XpPoints {
    private XpPoints() {}

    /** Points from level {@code level} to the next one (vanilla formula). */
    static int pointsOfLevel(int level) {
        if (level < 0) return 0;
        if (level >= 30) return 112 + (level - 30) * 9;
        if (level >= 15) return 37 + (level - 15) * 5;
        return 7 + level * 2;
    }

    /** Points needed to reach {@code level} from zero. */
    static int totalPoints(int level) {
        int total = 0;
        for (int l = 0; l < level; l++) total += pointsOfLevel(l);
        return total;
    }
}
