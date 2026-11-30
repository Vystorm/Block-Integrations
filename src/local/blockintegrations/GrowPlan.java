package local.blockintegrations;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.SplittableRandom;

/**
 * What a growth or seed grenade does (2.50.0). Pure: the plugin lists the targets it found, this picks them.
 * <p>
 * Growth: every crop, sapling or other plant that takes bone meal gets one bone-meal step, nearest first; then up to
 * {@code grassSpots} grass blocks get one (vanilla then grows grass and flowers around each, so they are kept at least
 * four blocks apart); then bare dirt beside grass turns to grass with the given chance. Each of these costs one of
 * the budget's applications. Seeds: the nearest empty farmland cells, one crop each, up to the budget.
 */
final class GrowPlan {
    enum Kind { PLANT, GRASS, DIRT }

    record Target(int x, int y, int z, Kind kind) {}

    record Settings(int applications, int grassSpots, double dirtChance) {
        Settings {
            applications = Math.clamp(applications, 0, 256);
            grassSpots = Math.clamp(grassSpots, 0, 64);
            dirtChance = Double.isFinite(dirtChance) ? Math.clamp(dirtChance, 0.0, 1.0) : 0.3;
        }
    }

    static final int GRASS_SPACING = 4;

    private GrowPlan() {}

    static List<Target> growth(List<Target> targets, int x, int y, int z, Settings settings, long seed) {
        List<Target> sorted = nearest(targets, x, y, z);
        List<Target> picked = new ArrayList<>();
        for (Target t : sorted) if (t.kind() == Kind.PLANT && picked.size() < settings.applications()) picked.add(t);
        List<Target> grass = new ArrayList<>();
        for (Target t : sorted) {
            if (t.kind() != Kind.GRASS || grass.size() >= settings.grassSpots() || picked.size() >= settings.applications()) continue;
            boolean apart = true;
            for (Target g : grass) if (Math.max(Math.abs(g.x() - t.x()), Math.abs(g.z() - t.z())) < GRASS_SPACING) { apart = false; break; }
            if (apart) { grass.add(t); picked.add(t); }
        }
        SplittableRandom random = new SplittableRandom(seed);
        for (Target t : sorted) {
            if (t.kind() != Kind.DIRT || picked.size() >= settings.applications()) continue;
            if (random.nextDouble() < settings.dirtChance()) picked.add(t);
        }
        return List.copyOf(picked);
    }

    /** The nearest {@code budget} cells (seed grenade: empty farmland). */
    static List<Target> seeds(List<Target> farmland, int x, int y, int z, int budget) {
        List<Target> sorted = nearest(farmland, x, y, z);
        return List.copyOf(sorted.subList(0, Math.min(Math.max(0, budget), sorted.size())));
    }

    private static List<Target> nearest(List<Target> targets, int x, int y, int z) {
        List<Target> sorted = new ArrayList<>(targets);
        sorted.sort(Comparator.comparingInt((Target t) -> (t.x() - x) * (t.x() - x) + (t.y() - y) * (t.y() - y) + (t.z() - z) * (t.z() - z))
                .thenComparingInt(Target::x).thenComparingInt(Target::y).thenComparingInt(Target::z));
        return sorted;
    }
}
