package local.blockintegrations;

import Vystorm.vystorm_core.schedule.TaskGroup;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;

/**
 * Where machine work runs (Folia, 2.56.0). Paper, Purpur and Spigot have one main thread: there every method here runs
 * the work at once, inline, exactly as the shared timers did before. On Folia a shared timer only decides which machines
 * are due and hands each one to the thread that owns its chunk; nothing is ever handed to a chunk that is not loaded (a
 * region task would load it).
 */
final class Places {
    private final TaskGroup tasks;
    /** Keys whose last handed-out work has not run yet (Folia only; on one main thread the work runs inline). */
    private final Set<Object> busy = ConcurrentHashMap.newKeySet();

    Places(TaskGroup tasks) { this.tasks = tasks; }

    /** True on Folia. */
    static boolean folia() { return TaskGroup.regionThreaded(); }

    /**
     * The server tick for cooldowns. Paper: the server's tick counter, as before. Folia has no tick counter for the
     * whole server (each region counts its own, and the global thread has none), so there it is wall-clock time in
     * 50 ms steps: the same for every thread, and as long as a tick on a server that keeps up.
     */
    static long tick(BlockIntegrations plugin) {
        if (folia()) return System.nanoTime() / 50_000_000L;
        return plugin.core().compat().platform().getCurrentTick();
    }

    /** True when this thread may touch the place: always on Paper's main thread; on Folia when its region owns it. */
    static boolean mine(Location at) { return !folia() || at != null && at.getWorld() != null && TaskGroup.owns(at); }

    /** True when this thread may touch the entity: always on Paper's main thread; on Folia when its region owns it. */
    static boolean mine(Entity entity) { return !folia() || entity != null && TaskGroup.owns(entity); }

    /** True when this thread may touch the block of the key (the chunk must be loaded for that anyway). */
    static boolean mine(BlockKey key) {
        if (!folia()) return true;
        World world = Bukkit.getWorld(key.worldId());
        return world != null && TaskGroup.owns(new Location(world, key.x(), key.y(), key.z()));
    }

    /** Whether the chunk of the key is loaded; safe from every thread. */
    /**
     * Whether blocks of this chunk may be read here: loaded, and on Folia also owned by the current thread (a chunk of
     * another region counts as not loaded). Paper: exactly {@code world.isChunkLoaded}.
     */
    static boolean readable(World world, int chunkX, int chunkZ) {
        if (!world.isChunkLoaded(chunkX, chunkZ)) return false;
        return !folia() || TaskGroup.owns(new Location(world, (chunkX << 4) + 8, 64, (chunkZ << 4) + 8));
    }

    /**
     * An entity search in a box. Paper, and Folia when this thread owns every chunk of the box: {@code normal}, the
     * same query as before. Folia when the box reaches into another region (that query would fail there): only the
     * entities of the readable chunks of the box, the others count as not there.
     */
    static <T extends Entity> java.util.Collection<T> nearby(Class<T> type, Location centre, double rx, double ry, double rz,
            java.util.function.Predicate<? super T> filter, java.util.function.Supplier<? extends java.util.Collection<T>> normal) {
        if (!folia()) return normal.get();
        World world = centre.getWorld();
        int minX = (int) Math.floor(centre.getX() - rx) >> 4, maxX = (int) Math.floor(centre.getX() + rx) >> 4;
        int minZ = (int) Math.floor(centre.getZ() - rz) >> 4, maxZ = (int) Math.floor(centre.getZ() + rz) >> 4;
        boolean all = true;
        for (int x = minX; x <= maxX && all; x++)
            for (int z = minZ; z <= maxZ && all; z++)
                all = TaskGroup.owns(new Location(world, (x << 4) + 8, 64, (z << 4) + 8));
        if (all) return normal.get();
        java.util.List<T> found = new java.util.ArrayList<>();
        for (int x = minX; x <= maxX; x++)
            for (int z = minZ; z <= maxZ; z++) {
                if (!readable(world, x, z)) continue;
                for (Entity entity : world.getChunkAt(x, z).getEntities()) {
                    if (!type.isInstance(entity)) continue;
                    Location at = entity.getLocation();
                    if (Math.abs(at.getX() - centre.getX()) > rx || Math.abs(at.getY() - centre.getY()) > ry
                            || Math.abs(at.getZ() - centre.getZ()) > rz) continue;
                    T typed = type.cast(entity);
                    if (filter == null || filter.test(typed)) found.add(typed);
                }
            }
        return found;
    }

    static boolean loaded(BlockKey key) {
        World world = Bukkit.getWorld(key.worldId());
        return world != null && world.isChunkLoaded(key.chunkX(), key.chunkZ());
    }

    /** Runs the work at once where this thread owns the place (always on Paper), else on the owner's next tick. */
    void at(Location at, Runnable work) {
        if (mine(at)) work.run();
        else tasks.region(at, work);
    }

    /** {@link #at(Location, Runnable)} for a block key; does nothing when its world is gone. */
    void at(BlockKey key, Runnable work) {
        if (!folia()) { work.run(); return; }
        World world = Bukkit.getWorld(key.worldId());
        if (world != null) at(new Location(world, key.x(), key.y(), key.z()), work);
    }

    /** {@link #at(Location, Runnable)} for a chunk (the caller checked that it is loaded). */
    void chunk(World world, int chunkX, int chunkZ, Runnable work) {
        if (!folia()) { work.run(); return; }
        at(new Location(world, (chunkX << 4) + 8, 64, (chunkZ << 4) + 8), work);
    }

    /**
     * Like {@link #at(BlockKey, Runnable)}, but on Folia only when the chunk is loaded and no earlier work for the same
     * {@code job} is still waiting, so a busy region never gets a pile of the same timer's work. On Paper: at once.
     */
    void due(Object job, BlockKey key, Runnable work) {
        if (!folia()) { work.run(); return; }
        if (!loaded(key) || !busy.add(job)) return;
        World world = Bukkit.getWorld(key.worldId());
        if (world == null) { busy.remove(job); return; }
        Location at = new Location(world, key.x(), key.y(), key.z());
        if (TaskGroup.owns(at)) {
            try { work.run(); } finally { busy.remove(job); }
            return;
        }
        Runnable once = () -> { try { work.run(); } finally { busy.remove(job); } };
        if (tasks.region(at, once) == null) busy.remove(job);
    }

    /**
     * Runs the work for every loaded chunk of every world: on Paper inline, as the start-up scans always did; on Folia
     * on each chunk's own thread (a chunk that unloads meanwhile is skipped). Folia loads no chunk before the plugin
     * starts except where players are, and those chunks also reach the plugins' chunk-load handlers.
     */
    void eachLoadedChunk(java.util.function.Consumer<org.bukkit.Chunk> work) {
        for (World world : Bukkit.getWorlds()) {
            org.bukkit.Chunk[] chunks;
            try { chunks = world.getLoadedChunks(); }
            catch (RuntimeException notHere) { continue; } // Folia may refuse the list off a region thread
            for (org.bukkit.Chunk chunk : chunks) {
                if (!folia()) { work.accept(chunk); continue; }
                int x = chunk.getX(), z = chunk.getZ();
                tasks.region(world, x, z, () -> { if (world.isChunkLoaded(x, z)) work.accept(world.getChunkAt(x, z)); });
            }
        }
    }

    /** Runs the work for an entity at once when this thread owns it (always on Paper), else on its next tick. */
    void entity(Entity entity, Runnable work) { tasks.runFor(entity, work); }
}
