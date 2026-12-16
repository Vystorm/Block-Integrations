package local.blockintegrations;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * Last known player names of machine owners for the ranking blocks:machines (2.45.0). The plugin stores owners only by
 * UUID, so names are looked up once, a few per second on the server thread, outside the ranking source (which must
 * answer from memory); players who join are noted at once. Until a name is known the ranking shows the first eight
 * characters of the UUID, as the tower and furnace messages do. Nothing is saved.
 */
final class OwnerNames {
    private final Map<UUID, String> names = new ConcurrentHashMap<>();
    private final Deque<UUID> pending = new java.util.concurrent.ConcurrentLinkedDeque<>();
    private final Set<UUID> queued = ConcurrentHashMap.newKeySet();

    /** The known name, or null (then the UUID is queued for {@link #resolve}). */
    String name(UUID player) {
        if (player == null) return null;
        String known = names.get(player);
        if (known == null && queued.add(player)) pending.add(player);
        return known;
    }

    /** The known name, or the first eight characters of the UUID. */
    String nameOrShortId(UUID player) {
        String known = name(player);
        return known != null ? known : player.toString().substring(0, 8);
    }

    /** A player joined (or another source knows the name). */
    void seen(UUID player, String name) {
        if (player != null && name != null && !name.isBlank()) names.put(player, name);
    }

    /** Looks up at most {@code max} queued names; a lookup without answer is not asked again in this server run. */
    int resolve(int max, Function<UUID, String> lookup) {
        int done = 0;
        while (done < max && !pending.isEmpty()) {
            UUID player = pending.poll();
            done++;
            if (names.containsKey(player)) continue;
            String name;
            try { name = lookup.apply(player); } catch (RuntimeException failure) { name = null; }
            seen(player, name);
        }
        return done;
    }

    int pending() { return pending.size(); }
}
