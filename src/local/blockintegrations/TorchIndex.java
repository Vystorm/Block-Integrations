package local.blockintegrations;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Where mega torches (lantern on a diamond block, 2.51.0) keep natural hostile spawns away. A torch covers an upright
 * cylinder: everything within {@code radius} blocks horizontally and {@code radius} blocks up or down. The index maps
 * each chunk to the torches whose cylinder reaches into it, so a spawn event costs one map read and a few distance
 * checks; nothing scans the world. Rebuilt whenever a torch appears, goes, is upgraded or switches on or off.
 */
final class TorchIndex {
    /** One active torch area. */
    record Area(BlockKey key, int radius) {
        boolean covers(double x, double y, double z) {
            double dx = x - (key.x() + 0.5D), dz = z - (key.z() + 0.5D), dy = y - (key.y() + 0.5D);
            return dx * dx + dz * dz <= (double) radius * radius && Math.abs(dy) <= radius;
        }
    }

    /** Spawn reasons that count as natural by default (names of Bukkit's SpawnReason). */
    static final Set<String> DEFAULT_REASONS = Set.of("NATURAL", "JOCKEY");

    /** Replaced as a whole on every rebuild, so spawn checks on other threads (Folia) always read a finished index. */
    private volatile Map<UUID, Map<Long, List<Area>>> byWorld = new HashMap<>();
    private volatile int areas;

    void rebuild(Collection<Area> active) {
        Map<UUID, Map<Long, List<Area>>> built = new HashMap<>();
        int count = 0;
        for (Area area : active) {
            if (area.radius() <= 0) continue;
            count++;
            Map<Long, List<Area>> chunks = built.computeIfAbsent(area.key().worldId(), id -> new HashMap<>());
            int minX = (area.key().x() - area.radius()) >> 4, maxX = (area.key().x() + area.radius()) >> 4;
            int minZ = (area.key().z() - area.radius()) >> 4, maxZ = (area.key().z() + area.radius()) >> 4;
            for (int cx = minX; cx <= maxX; cx++)
                for (int cz = minZ; cz <= maxZ; cz++) chunks.computeIfAbsent(pack(cx, cz), k -> new ArrayList<>(1)).add(area);
        }
        byWorld = built;
        areas = count;
    }

    int size() {
        return areas;
    }

    /** The torch that covers this position, or null. */
    Area covering(UUID world, double x, double y, double z) {
        return covering(world, x, y, z, key -> true);
    }

    Area covering(UUID world, double x, double y, double z, java.util.function.Predicate<BlockKey> active) {
        Map<Long, List<Area>> chunks = byWorld.get(world);
        if (chunks == null) return null;
        List<Area> here = chunks.get(pack((int) Math.floor(x) >> 4, (int) Math.floor(z) >> 4));
        if (here == null) return null;
        for (Area area : here) if (area.covers(x, y, z) && active.test(area.key())) return area;
        return null;
    }

    static long pack(int chunkX, int chunkZ) {
        return ((long) chunkX << 32) ^ (chunkZ & 0xffffffffL);
    }

    /** The configured reasons, upper case; an empty list falls back to the defaults. */
    static Set<String> reasons(List<String> configured) {
        if (configured == null || configured.isEmpty()) return DEFAULT_REASONS;
        Set<String> out = new java.util.HashSet<>();
        for (String reason : configured) if (reason != null && !reason.isBlank()) out.add(reason.trim().toUpperCase(Locale.ROOT));
        return out.isEmpty() ? DEFAULT_REASONS : Set.copyOf(out);
    }

    /**
     * Whether a spawn is kept away: the reason counts as natural, and the mob is hostile (or animals are switched on
     * too). Never players, villagers or bosses: they do not spawn naturally with these reasons anyway.
     */
    static boolean blocks(Set<String> reasons, String reason, boolean hostile, boolean animal, boolean animalsToo) {
        if (reason == null || !reasons.contains(reason)) return false;
        return hostile || animalsToo && animal;
    }
}
