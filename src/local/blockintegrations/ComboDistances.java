package local.blockintegrations;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Orders combinations by distance for the "my machines" list. Any thread (works on the given list only). */
final class ComboDistances {
    private ComboDistances() {}

    /** Combos in {@code world} by distance to (x, y, z), then those in other worlds in their usual order. */
    static List<Combo> nearestFirst(List<Combo> combos, UUID world, double x, double y, double z) {
        List<Combo> here = new ArrayList<>(), elsewhere = new ArrayList<>();
        for (Combo combo : combos) (world.equals(combo.key.worldId()) ? here : elsewhere).add(combo);
        here.sort(java.util.Comparator.comparingDouble(c -> distanceSquared(c.key, x, y, z)));
        here.addAll(elsewhere);
        return here;
    }

    /** Squared distance from (x, y, z) to the centre of the block {@code key}. */
    static double distanceSquared(BlockKey key, double x, double y, double z) {
        double dx = key.x() + 0.5D - x, dy = key.y() + 0.5D - y, dz = key.z() + 0.5D - z;
        return dx * dx + dy * dy + dz * dz;
    }
}
