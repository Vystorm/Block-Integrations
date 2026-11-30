package local.blockintegrations;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Where a fill grenade pours its blocks (2.50.0). Pure: the world comes in through {@link Ground}, the placements go
 * out as a list, so every case is a unit test.
 * <p>
 * The pour starts at the open cell the grenade reached and falls straight down to the ground there (the impact
 * column). Every column in the radius is read from one common top level down to its floor: the top is the impact
 * column's own open run (never higher than {@code maxRise + radius} above the impact ground), so a column covered by a
 * roof (a cave ceiling, a hill higher than the top) is a wall and the ground below a roof is never reached. Columns
 * count only when they connect to the impact column through other usable columns.
 * <p>
 * Blocks then come one at a time like loose material: each starts on the impact column (or, when that one is full,
 * on the lowest column with room, nearest first) and rolls to a lower neighbour while one exists (straight neighbours
 * when they are lower, diagonal ones when they are at least two lower), so holes fill first up to their rim, flat
 * ground rises as a mound with steps of one block and material leans against a slope at its foot. No column grows
 * higher than {@code maxRise} above the higher of the impact ground and the lowest ground at the rim of the radius.
 * Each column fills from its floor upward on solid support, so sand never falls and nothing floats. What finds no
 * room is counted as dropped.
 */
final class FillPlan {
    /** The world as the planner sees it. */
    interface Ground {
        /** Air, water or a replaceable plant (grass, flowers, one snow layer): a block may go here. */
        boolean open(int x, int y, int z);

        /** A block may go here now: protection allows it and no entity stands in the cell. Asked only for open cells. */
        boolean allowed(int x, int y, int z);
    }

    record Settings(int blocks, int radius, int maxRise, int maxFall) {
        Settings {
            blocks = Math.clamp(blocks, 0, 256);
            radius = Math.clamp(radius, 1, 8);
            maxRise = Math.clamp(maxRise, 1, 8);
            maxFall = Math.clamp(maxFall, 1, 64);
        }
    }

    /** One block to place; {@code top} marks the highest placement of its column (the grass layer). */
    record Placement(int x, int y, int z, boolean top) {}

    /** The placements in placing order (every column bottom-up), the blocks that found no room, and the impact ground. */
    record Result(List<Placement> placements, int dropped, int groundX, int groundY, int groundZ) {}

    private static final int[][] STRAIGHT = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private static final int[][] DIAGONAL = {{1, 1}, {1, -1}, {-1, 1}, {-1, -1}};

    private FillPlan() {}

    /** Items of the recipe around the TNT: what one grenade is made of. */
    static final int RECIPE_ITEMS = 8;

    /**
     * Items a grenade gives back for what it could not place: the unplaced share of its budget times the
     * {@link #RECIPE_ITEMS} that went into it, rounded down, so a grenade never returns more than it was made of
     * (32 budget, 16 unplaced: 4 back; nothing placed: 8 back).
     */
    static int returned(int unplaced, int budget) {
        if (budget <= 0 || unplaced <= 0) return 0;
        return (int) ((long) RECIPE_ITEMS * Math.min(unplaced, budget) / budget);
    }

    /** Circle test shared by every grenade: dx² + dz² ≤ r² + 1 gives round edges without single corner columns. */
    static boolean inRadius(int dx, int dz, int radius) { return dx * dx + dz * dz <= radius * radius + 1; }

    static Result plan(Ground ground, int startX, int startY, int startZ, Settings settings) {
        int budget = settings.blocks(), r = settings.radius();
        if (budget == 0) return new Result(List.of(), 0, startX, startY, startZ);
        if (!ground.open(startX, startY, startZ)) return new Result(List.of(), budget, startX, startY, startZ);
        int floorY = startY, fallen = 0;
        while (ground.open(startX, floorY - 1, startZ)) {
            if (++fallen > settings.maxFall()) return new Result(List.of(), budget, startX, startY, startZ);
            floorY--;
        }
        // the common top: the impact column's open run, bounded
        int limitTop = floorY + settings.maxRise() + r;
        int top = Math.max(startY, floorY);
        while (top < limitTop && ground.open(startX, top + 1, startZ)) top++;
        int size = 2 * r + 1;
        int[] floor = new int[size * size];
        boolean[] usable = new boolean[size * size];
        for (int dx = -r; dx <= r; dx++) for (int dz = -r; dz <= r; dz++) {
            if (!inRadius(dx, dz, r)) continue;
            int x = startX + dx, z = startZ + dz, index = (dx + r) * size + (dz + r);
            if (dx == 0 && dz == 0) { floor[index] = floorY; usable[index] = true; continue; }
            if (!ground.open(x, top, z)) continue; // a wall or a roof over this column
            int y = top, lowest = floorY - settings.maxFall();
            while (y > lowest && ground.open(x, y - 1, z)) y--;
            if (y <= lowest) continue; // no ground within reach (a ravine, the void)
            floor[index] = y;
            usable[index] = true;
        }
        // only columns connected to the impact column
        boolean[] reach = new boolean[size * size];
        int[] queue = new int[size * size];
        int head = 0, tail = 0, centre = r * size + r;
        reach[centre] = true;
        queue[tail++] = centre;
        while (head < tail) {
            int index = queue[head++], cx = index / size, cz = index % size;
            for (int[] d : STRAIGHT) {
                int nx = cx + d[0], nz = cz + d[1];
                if (nx < 0 || nz < 0 || nx >= size || nz >= size) continue;
                int next = nx * size + nz;
                if (!usable[next] || reach[next]) continue;
                reach[next] = true;
                queue[tail++] = next;
            }
        }
        // the rim: lowest ground among the reachable columns of the outer ring
        int rim = Integer.MAX_VALUE;
        for (int index = 0; index < size * size; index++) {
            if (!reach[index]) continue;
            int dx = index / size - r, dz = index % size - r;
            if (inRadius(dx, dz, r - 1)) continue;
            rim = Math.min(rim, floor[index]);
        }
        if (rim == Integer.MAX_VALUE) rim = floorY;
        int cap = Math.min(top, Math.max(floorY, rim) + settings.maxRise() - 1); // highest y a block may take
        int[] height = floor.clone();
        Map<Long, Boolean> allowed = new HashMap<>();
        List<Placement> placed = new ArrayList<>();
        int dropped = 0;
        for (int grain = 0; grain < budget; grain++) {
            int at = room(centre, height, reach, cap, r, size, startX, startZ, ground, allowed) ? centre : lowestWithRoom(height, reach, cap, r, size, startX, startZ, ground, allowed);
            if (at < 0) { dropped++; continue; }
            for (int step = 0; step < 4 * size; step++) {
                int best = -1;
                int cx = at / size, cz = at % size;
                for (int pass = 0; pass < 2; pass++) for (int[] d : pass == 0 ? STRAIGHT : DIAGONAL) {
                    int nx = cx + d[0], nz = cz + d[1];
                    if (nx < 0 || nz < 0 || nx >= size || nz >= size) continue;
                    int next = nx * size + nz;
                    if (!reach[next] || height[next] > height[at] - (pass == 0 ? 1 : 2)) continue;
                    if (!room(next, height, reach, cap, r, size, startX, startZ, ground, allowed)) continue;
                    if (best < 0 || better(next, best, height, r, size)) best = next;
                }
                if (best < 0) break;
                at = best;
            }
            int x = startX + at / size - r, z = startZ + at % size - r;
            placed.add(new Placement(x, height[at], z, false));
            height[at]++;
        }
        // placing order: every column bottom-up (already true per column), lowest first overall; mark each column's top
        placed.sort((a, b) -> a.y() != b.y() ? Integer.compare(a.y(), b.y()) : a.x() != b.x() ? Integer.compare(a.x(), b.x()) : Integer.compare(a.z(), b.z()));
        Map<Long, Integer> highest = new HashMap<>();
        for (Placement p : placed) highest.merge(column(p.x(), p.z()), p.y(), Math::max);
        List<Placement> marked = new ArrayList<>(placed.size());
        for (Placement p : placed) marked.add(new Placement(p.x(), p.y(), p.z(), highest.get(column(p.x(), p.z())) == p.y()));
        return new Result(List.copyOf(marked), dropped, startX, floorY, startZ);
    }

    private static long column(int x, int z) { return ((long) x << 32) ^ (z & 0xffffffffL); }

    private static boolean room(int index, int[] height, boolean[] reach, int cap, int r, int size, int sx, int sz,
                                Ground ground, Map<Long, Boolean> allowed) {
        if (!reach[index] || height[index] > cap) return false;
        int x = sx + index / size - r, y = height[index], z = sz + index % size - r;
        long key = (((long) x & 0x3ffffff) << 38) | (((long) z & 0x3ffffff) << 12) | (y & 0xfff);
        return allowed.computeIfAbsent(key, k -> ground.allowed(x, y, z));
    }

    private static int lowestWithRoom(int[] height, boolean[] reach, int cap, int r, int size, int sx, int sz,
                                      Ground ground, Map<Long, Boolean> allowed) {
        int best = -1;
        for (int index = 0; index < height.length; index++) {
            if (!room(index, height, reach, cap, r, size, sx, sz, ground, allowed)) continue;
            if (best < 0 || better(index, best, height, r, size)) best = index;
        }
        return best;
    }

    /** Lower first, then nearer to the impact, then a fixed scatter so ties do not all lean one way. */
    private static boolean better(int a, int b, int[] height, int r, int size) {
        if (height[a] != height[b]) return height[a] < height[b];
        int da = distance(a, r, size), db = distance(b, r, size);
        if (da != db) return da < db;
        return scatter(a) < scatter(b);
    }

    private static int distance(int index, int r, int size) {
        int dx = index / size - r, dz = index % size - r;
        return dx * dx + dz * dz;
    }

    private static int scatter(int index) {
        int h = index * 0x9E3779B1;
        return (h ^ (h >>> 15)) & 0x7fffffff;
    }
}
