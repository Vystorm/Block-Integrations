package local.blockintegrations;

import java.util.Map;
import java.util.UUID;

/** Keys and sums of the skill XP furnaces keep for offline owners ("owner:discipline" -> XP). Any thread (reads the given map only). */
final class PendingSkillXp {
    private PendingSkillXp() {}

    /** Map key of one owner's pending XP in one discipline. */
    static String key(UUID owner, String discipline) {
        return owner + ":" + discipline;
    }

    /** All finite, positive pending XP of {@code owner}, capped at {@link Double#MAX_VALUE}. */
    static double total(Map<String, Double> pending, UUID owner) {
        String prefix = owner + ":";
        double total = 0.0D;
        for (var entry : pending.entrySet()) {
            if (entry.getKey().startsWith(prefix) && Double.isFinite(entry.getValue()) && entry.getValue() > 0.0D)
                total = Math.min(Double.MAX_VALUE, total + entry.getValue());
        }
        return total;
    }
}
