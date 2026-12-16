package local.blockintegrations;

import local.blockintegrations.PluginFlags.Key;
import static local.blockintegrations.BlockIntegrations.flags;

import Vystorm.vystorm_core.schedule.TaskGroup;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.LongSupplier;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

/**
 * Automatic item vacuums (2.49.0): a vacuum whose owner switched it to automatic collects matching dropped items in its
 * radius by itself, into the same chests a jump on the plate would use (chest order, protection, city rules), never
 * into a player's inventory and without any chat line.
 *
 * <p>Cheap by construction: only vacuums in loaded chunks run; each run makes one bounded entity query and scans for
 * chests only when something lies around (the chest positions are kept for 30 seconds); runs are spread over the
 * interval by block position; each tick stops after {@link #MAX_RUNS_PER_TICK} runs or when its time budget is used up,
 * and the rest wait for the next tick. Counters go to {@code /bi status}.</p>
 */
final class VacuumAutomation {
    static final long MIN_INTERVAL_TICKS = 20L, MAX_INTERVAL_TICKS = 12_000L, DEFAULT_INTERVAL_TICKS = 100L;
    static final int DEFAULT_MAX_PER_PLAYER = 5;
    static final int MAX_RUNS_PER_TICK = 16;
    static final double DEFAULT_BUDGET_MILLIS = 2.0D;
    /** How long a vacuum keeps the chest positions of its last scan before it looks again. */
    static final long CHEST_CACHE_TICKS = 600L;
    /** The list of automatic vacuums is rebuilt at least this often (removed machines drop out). */
    static final long REBUILD_TICKS = 200L;

    /** Chest positions found by a vacuum's last scan, valid until {@code until} (server tick). */
    static final class Chests {
        long until = Long.MIN_VALUE;
        List<Block> blocks = List.of();

        boolean fresh(long now) {
            return now < until;
        }

        void store(List<Block> found, long now) {
            blocks = List.copyOf(found);
            until = now + CHEST_CACHE_TICKS;
        }
    }

    /** Due times per vacuum, spread over the interval by block position. Pure, for tests. */
    static final class Schedule {
        private final Map<BlockKey, Long> due = new HashMap<>();

        /** First run of a vacuum: somewhere within one interval from now, the same spot for the same block. */
        static long stagger(BlockKey key, long interval) {
            long mixed = key.x() * 73_856_093L ^ key.y() * 19_349_663L ^ key.z() * 83_492_791L ^ key.worldId().hashCode();
            return Math.floorMod(mixed, Math.max(1L, interval));
        }

        long dueOf(BlockKey key, long now, long interval) {
            return due.computeIfAbsent(key, k -> now + stagger(k, interval));
        }

        void ran(BlockKey key, long now, long interval) {
            due.put(key, now + interval);
        }

        void retain(Set<BlockKey> keys) {
            due.keySet().retainAll(keys);
        }

        void clear() {
            due.clear();
        }
    }

    /** The world-facing part of a run, replaceable in tests. */
    interface Runner {
        /** Moves matching dropped items into chests; returns how many items moved. */
        int run(Combo vacuum, Block plate, Chests chests, long now);
    }

    private final BlockIntegrations plugin;
    private final ComboManager combos;
    private final Schedule schedule = new Schedule();
    private final Map<BlockKey, Chests> chestCaches = new java.util.concurrent.ConcurrentHashMap<>();
    /** Folia: each run on the thread of the vacuum's chunk; inline on Paper (and in tests before start). */
    private Places places = new Places(null);
    private Runner runner;
    private LongSupplier clock = System::nanoTime;
    private LongSupplier ticks;
    private BukkitTask task;

    private boolean configured;
    private long intervalTicks = DEFAULT_INTERVAL_TICKS;
    private int maxPerPlayer = DEFAULT_MAX_PER_PLAYER;
    private double playerDistance;
    private long budgetNanos = (long) (DEFAULT_BUDGET_MILLIS * 1_000_000L);

    private List<Combo> active = List.of();
    private volatile boolean dirty = true;
    private long rebuiltAt = Long.MIN_VALUE;
    private int cursor;

    // counters for /bi status (since start)
    private volatile long runs, moved, deferred, noPlayer, unloaded, nanos, maxNanos;

    VacuumAutomation(BlockIntegrations plugin, ComboManager combos) {
        this.plugin = plugin;
        this.combos = combos;
        this.runner = (vacuum, plate, chests, now) -> plugin.vacuumAutomatic(plate.getRelative(0, -1, 0),
                combos.range(plate, ComboType.VACUUM, plugin.comboBaseRange(ComboType.VACUUM)), vacuum.owner(), chests, now);
        this.ticks = () -> Places.tick(plugin);
    }

    /** Tests: other runner, clock and tick source. */
    void replace(Runner runner, LongSupplier clock, LongSupplier ticks) {
        this.runner = runner;
        this.clock = clock;
        this.ticks = ticks;
    }

    /** vacuum.automatic.enabled (and vacuum.enabled, blocks.enabled). */
    boolean on() {
        return BlockIntegrations.enabled(plugin, Feature.VACUUM_AUTO);
    }

    long intervalTicks() {
        return intervalTicks;
    }

    int maxPerPlayer() {
        return maxPerPlayer;
    }

    double playerDistance() {
        return playerDistance;
    }

    long budgetNanos() {
        return budgetNanos;
    }

    /** True when one more automatic vacuum of that owner would pass the limit; admins and limit 0 are never limited. */
    boolean limitReached(boolean admin, long ownedAutomatic) {
        return !admin && maxPerPlayer > 0 && ownedAutomatic >= maxPerPlayer;
    }

    void readSettings(ConfigurationSection config) {
        configured = true;
        intervalTicks = boundedInterval(config.getLong("vacuum.automatic.interval-ticks", DEFAULT_INTERVAL_TICKS));
        maxPerPlayer = Math.max(0, Math.min(1000, config.getInt("vacuum.automatic.max-per-player", DEFAULT_MAX_PER_PLAYER)));
        playerDistance = Math.max(0.0D, Math.min(256.0D, config.getDouble("vacuum.automatic.player-distance", 0.0D)));
        double millis = Math.max(0.1D, Math.min(20.0D, config.getDouble("vacuum.automatic.max-millis-per-tick", DEFAULT_BUDGET_MILLIS)));
        budgetNanos = (long) (millis * 1_000_000L);
    }

    static long boundedInterval(long configured) {
        return Math.max(MIN_INTERVAL_TICKS, Math.min(MAX_INTERVAL_TICKS, configured));
    }

    void start(TaskGroup tasks) {
        readSettings(plugin.getConfig());
        restart(tasks);
    }

    void reload(TaskGroup tasks) {
        readSettings(plugin.getConfig());
        restart(tasks);
    }

    private void restart(TaskGroup tasks) {
        if (task != null) {
            task.cancel();
            task = null;
        }
        schedule.clear();
        chestCaches.clear();
        dirty = true;
        places = new Places(tasks);
        // runs every tick while the switch is on; with nothing due a tick costs one map lookup per automatic vacuum
        task = tasks.timer(20L, 1L, this::tick);
    }

    /** A vacuum was switched (or a machine changed): the list is rebuilt on the next tick. */
    void changed() {
        dirty = true;
    }

    /** One server tick: the due vacuums run until the run cap or the time budget stops the rest. */
    void tick() {
        if (!on() || !configured) return;
        long now = ticks.getAsLong();
        if (dirty || now - rebuiltAt >= REBUILD_TICKS) rebuild(now);
        int count = active.size();
        if (count == 0) return;
        long start = clock.getAsLong();
        int ran = 0;
        int index = Math.floorMod(cursor, count);
        for (int step = 0; step < count; step++, index = (index + 1) % count) {
            Combo vacuum = active.get(index);
            if (!vacuum.automatic() || combos.combo(vacuum.key) != vacuum) continue;
            if (now < schedule.dueOf(vacuum.key, now, intervalTicks)) continue;
            if (ran >= MAX_RUNS_PER_TICK || clock.getAsLong() - start >= budgetNanos) {
                deferred++;
                cursor = index; // the next tick starts with the one that had to wait
                return;
            }
            schedule.ran(vacuum.key, now, intervalTicks);
            places.due(vacuum.key, vacuum.key, () -> runOne(vacuum, now));
            ran++;
        }
        cursor = index;
    }

    private void rebuild(long now) {
        active = new ArrayList<>(combos.automaticVacuums());
        active.sort(java.util.Comparator.comparing(c -> c.key.serialize()));
        Set<BlockKey> keys = new HashSet<>();
        for (Combo combo : active) keys.add(combo.key);
        schedule.retain(keys);
        chestCaches.keySet().retainAll(keys);
        dirty = false;
        rebuiltAt = now;
    }

    private void runOne(Combo vacuum, long now) {
        Block plate = combos.loadedBlock(vacuum.key);
        if (plate == null || !ComboType.VACUUM.matches(plate)) {
            unloaded++;
            return;
        }
        if (playerDistance > 0.0D && !playerNear(plate, playerDistance)) {
            noPlayer++;
            return;
        }
        long began = clock.getAsLong();
        if (!flags(plugin).allowed(Key.VACUUM, plate.getLocation())) return;
        int count;
        try {
            count = runner.run(vacuum, plate, chestCaches.computeIfAbsent(vacuum.key, k -> new Chests()), now);
        } catch (RuntimeException failure) {
            Vystorm.vystorm_core._parsersDebuggerEtc.debugger.DebugMessages.high("[BlockIntegrations] Automatic vacuum run failed at "
                    + vacuum.key.serialize() + ": " + failure);
            count = 0;
        }
        long spent = clock.getAsLong() - began;
        runs++;
        moved += count;
        nanos += spent;
        maxNanos = Math.max(maxNanos, spent);
        vacuum.autoRan(plate.getWorld().getGameTime(), count);
    }

    /** Any player of the vacuum's world within the distance (players only, no entity query). */
    static boolean playerNear(Block plate, double distance) {
        World world = plate.getWorld();
        Location center = plate.getLocation().add(0.5D, 0.5D, 0.5D);
        double limit = distance * distance;
        for (Player player : world.getPlayers()) if (player.getLocation().distanceSquared(center) <= limit) return true;
        return false;
    }

    int activeCount() {
        return active.size();
    }

    long runs() { return runs; }

    long moved() { return moved; }

    long deferred() { return deferred; }

    long skippedNoPlayer() { return noPlayer; }

    long skippedUnloaded() { return unloaded; }

    /** Average main-thread time of one run in microseconds. */
    long averageMicros() { return runs == 0 ? 0 : nanos / runs / 1000L; }

    long maxMicros() { return maxNanos / 1000L; }
}
