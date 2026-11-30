package local.blockintegrations;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Where a light grenade puts its torches (2.50.0). Pure: the world comes in through {@link Ground}.
 * <p>
 * The air space around the impact (air cells connected to the impact cell, within the radius and four blocks up or
 * down) is searched for floor spots: air with a solid top below and a block light under the threshold. Spots are taken
 * nearest first, each at least {@code spacing} blocks from every torch already chosen and outside the light that torch
 * will give (a torch lights 14 and loses one level per block of walking distance), so a few torches light the area
 * instead of a cluster at the impact.
 */
final class LightPlan {
    interface Ground {
        /** Plain air (not water, not a plant). */
        boolean air(int x, int y, int z);

        /** A torch can stand here: the block below has a solid top and is no machine. */
        boolean floor(int x, int y, int z);

        /** Block light (0 to 15) at this cell. */
        int light(int x, int y, int z);

        /** Protection allows a torch here. */
        boolean allowed(int x, int y, int z);
    }

    record Settings(int torches, int radius, int lightBelow, int spacing) {
        Settings {
            torches = Math.clamp(torches, 0, 64);
            radius = Math.clamp(radius, 1, 16);
            lightBelow = Math.clamp(lightBelow, 1, 15);
            spacing = Math.clamp(spacing, 1, 16);
        }
    }

    record Spot(int x, int y, int z) {}

    static final int HEIGHT = 4;
    static final int TORCH_LIGHT = 14;

    private LightPlan() {}

    static List<Spot> plan(Ground ground, int startX, int startY, int startZ, Settings settings) {
        if (settings.torches() == 0 || !ground.air(startX, startY, startZ)) return List.of();
        int r = settings.radius();
        Set<Long> seen = new HashSet<>();
        ArrayDeque<int[]> queue = new ArrayDeque<>();
        queue.add(new int[] {startX, startY, startZ});
        seen.add(key(startX, startY, startZ));
        List<Spot> candidates = new ArrayList<>();
        int[][] steps = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
        while (!queue.isEmpty()) {
            int[] c = queue.poll();
            if (ground.floor(c[0], c[1], c[2]) && ground.light(c[0], c[1], c[2]) < settings.lightBelow())
                candidates.add(new Spot(c[0], c[1], c[2]));
            for (int[] s : steps) {
                int x = c[0] + s[0], y = c[1] + s[1], z = c[2] + s[2];
                if (Math.abs(y - startY) > HEIGHT || !FillPlan.inRadius(x - startX, z - startZ, r)) continue;
                if (!seen.add(key(x, y, z)) || !ground.air(x, y, z)) continue;
                queue.add(new int[] {x, y, z});
            }
        }
        candidates.sort(Comparator.comparingInt((Spot s) -> d2(s, startX, startY, startZ)).thenComparingInt(s -> s.y()).thenComparingInt(s -> s.x()).thenComparingInt(s -> s.z()));
        List<Spot> chosen = new ArrayList<>();
        int lit = TORCH_LIGHT - settings.lightBelow(); // walking distance a torch keeps at or above the threshold
        for (Spot spot : candidates) {
            if (chosen.size() >= settings.torches()) break;
            boolean free = true;
            for (Spot torch : chosen) {
                int dx = spot.x() - torch.x(), dy = spot.y() - torch.y(), dz = spot.z() - torch.z();
                if (dx * dx + dy * dy + dz * dz < settings.spacing() * settings.spacing()
                        || Math.abs(dx) + Math.abs(dy) + Math.abs(dz) <= lit) { free = false; break; }
            }
            if (free && ground.allowed(spot.x(), spot.y(), spot.z())) chosen.add(spot);
        }
        return List.copyOf(chosen);
    }

    private static int d2(Spot s, int x, int y, int z) {
        int dx = s.x() - x, dy = s.y() - y, dz = s.z() - z;
        return dx * dx + dy * dy + dz * dz;
    }

    private static long key(int x, int y, int z) { return (((long) x & 0x3ffffff) << 38) | (((long) z & 0x3ffffff) << 12) | (y & 0xfff); }
}
