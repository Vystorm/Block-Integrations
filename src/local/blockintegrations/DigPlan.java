package local.blockintegrations;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Which blocks a dig grenade takes (2.50.0), the mirror of {@link FillPlan}. Pure: the world comes in through
 * {@link Ground}.
 * <p>
 * The impact falls to the ground like a fill grenade. Every column within the radius (and one ring outside it, for the
 * step rule) is read from a common top eight blocks above the impact ground down to its first solid block; a column
 * still solid at that top is a wall and is left alone. Blocks are then taken one at a time from the highest column
 * near the impact (nearer first on ties), only when the block is diggable (a natural terrain block the thrower may
 * change, see the plugin's {@link Ground}), only down to one block below the lowest ground at the rim of the radius,
 * and only when the column does not end more than one block below a neighbour inside the radius (two at the rim).
 * So a knoll is flattened toward the level around it, flat ground gets a shallow bowl and a slope is cut in terraces
 * that never leave a cliff. Columns count only when they connect to the impact column.
 */
final class DigPlan {
    interface Ground {
        /** Air, water or a replaceable plant: not ground. */
        boolean open(int x, int y, int z);

        /** The solid block here may be taken: a natural block from the list, no liquid beside it, protection allows. */
        boolean diggable(int x, int y, int z);
    }

    record Settings(int blocks, int radius, int maxFall) {
        Settings {
            blocks = Math.clamp(blocks, 0, 256);
            radius = Math.clamp(radius, 1, 8);
            maxFall = Math.clamp(maxFall, 1, 64);
        }
    }

    record Removal(int x, int y, int z) {}

    record Result(List<Removal> removals, int groundX, int groundY, int groundZ) {}

    static final int HEADROOM = 8;
    private static final int[][] STRAIGHT = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    private DigPlan() {}

    static Result plan(Ground ground, int startX, int startY, int startZ, Settings settings) {
        int r = settings.radius();
        if (settings.blocks() == 0 || !ground.open(startX, startY, startZ)) return new Result(List.of(), startX, startY, startZ);
        int floorY = startY, fallen = 0;
        while (ground.open(startX, floorY - 1, startZ)) {
            if (++fallen > settings.maxFall()) return new Result(List.of(), startX, startY, startZ);
            floorY--;
        }
        int top = floorY + HEADROOM, outer = r + 1, size = 2 * outer + 1;
        int[] height = new int[size * size]; // y of the top solid block
        boolean[] known = new boolean[size * size];
        for (int dx = -outer; dx <= outer; dx++) for (int dz = -outer; dz <= outer; dz++) {
            int index = (dx + outer) * size + (dz + outer), x = startX + dx, z = startZ + dz;
            if (!ground.open(x, top, z)) continue;
            int y = top, lowest = floorY - settings.maxFall();
            while (y > lowest && ground.open(x, y - 1, z)) y--;
            if (y <= lowest) continue;
            height[index] = y - 1;
            known[index] = true;
        }
        boolean[] reach = new boolean[size * size];
        int centre = outer * size + outer;
        int[] queue = new int[size * size];
        int head = 0, tail = 0;
        reach[centre] = known[centre];
        if (reach[centre]) queue[tail++] = centre;
        while (head < tail) {
            int index = queue[head++], cx = index / size, cz = index % size;
            for (int[] d : STRAIGHT) {
                int nx = cx + d[0], nz = cz + d[1], next = nx * size + nz;
                if (nx < 0 || nz < 0 || nx >= size || nz >= size || reach[next] || !known[next]) continue;
                if (!FillPlan.inRadius(nx - outer, nz - outer, r)) continue;
                reach[next] = true;
                queue[tail++] = next;
            }
        }
        int rim = Integer.MAX_VALUE;
        for (int index = 0; index < size * size; index++) {
            if (!reach[index]) continue;
            int dx = index / size - outer, dz = index % size - outer;
            if (!FillPlan.inRadius(dx, dz, r - 1)) rim = Math.min(rim, height[index]);
        }
        if (rim == Integer.MAX_VALUE) rim = floorY - 1;
        int lowestTaken = rim; // the new top may be one below the rim's ground, no lower
        Map<Long, Boolean> diggable = new HashMap<>();
        List<Removal> removals = new ArrayList<>();
        for (int n = 0; n < settings.blocks(); n++) {
            int best = -1;
            for (int index = 0; index < size * size; index++) {
                if (!reach[index] || height[index] < lowestTaken || !stepOk(index, height, known, size, outer, r)) continue;
                if (best >= 0 && !higher(index, best, height, size, outer)) continue;
                int x = startX + index / size - outer, y = height[index], z = startZ + index % size - outer;
                long key = (((long) x & 0x3ffffff) << 38) | (((long) z & 0x3ffffff) << 12) | (y & 0xfff);
                if (!diggable.computeIfAbsent(key, k -> ground.diggable(x, y, z))) continue;
                best = index;
            }
            if (best < 0) break;
            removals.add(new Removal(startX + best / size - outer, height[best], startZ + best % size - outer));
            height[best]--;
        }
        return new Result(List.copyOf(removals), startX, floorY, startZ);
    }

    /** Taking the top block of this column leaves no step deeper than one (two toward the rim) to a known neighbour. */
    private static boolean stepOk(int index, int[] height, boolean[] known, int size, int outer, int r) {
        int cx = index / size, cz = index % size, after = height[index] - 1;
        for (int[] d : STRAIGHT) {
            int nx = cx + d[0], nz = cz + d[1];
            if (nx < 0 || nz < 0 || nx >= size || nz >= size) continue;
            int next = nx * size + nz;
            if (!known[next]) continue; // a wall or unknown ground: a cut next to a wall is fine
            int allowed = FillPlan.inRadius(nx - outer, nz - outer, r) ? 1 : 2;
            if (height[next] - after > allowed) return false;
        }
        return true;
    }

    private static boolean higher(int a, int b, int[] height, int size, int outer) {
        if (height[a] != height[b]) return height[a] > height[b];
        int ax = a / size - outer, az = a % size - outer, bx = b / size - outer, bz = b % size - outer;
        int da = ax * ax + az * az, db = bx * bx + bz * bz;
        if (da != db) return da < db;
        int ha = a * 0x9E3779B1, hb = b * 0x9E3779B1;
        return ((ha ^ (ha >>> 15)) & 0x7fffffff) < ((hb ^ (hb >>> 15)) & 0x7fffffff);
    }
}
