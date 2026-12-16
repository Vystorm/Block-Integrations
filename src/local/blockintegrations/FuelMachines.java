package local.blockintegrations;

import local.blockintegrations.PluginFlags.Key;
import static local.blockintegrations.BlockIntegrations.flags;

import Vystorm.vystorm_core._parsersDebuggerEtc.debugger.DebugMessages;
import Vystorm.vystorm_core.compat.dialog.DialogBody;
import Vystorm.vystorm_core.compat.dialog.DialogButton;
import Vystorm.vystorm_core.lang.Lang;
import Vystorm.vystorm_core.schedule.TaskGroup;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.BoundingBox;

/**
 * The fuel machines of 2.51.0: the chunk loader (respawn anchor on crying obsidian), the XP burner (grindstone on a
 * lapis block) and the mega torch (lantern on a diamond block). The combos themselves (owner, upgrades, recognition)
 * live in {@link ComboManager}; this class keeps what they hold and do: the fuel and input inventories, the burning
 * fuel, the chunk tickets, the stored XP of the burners and the torch areas. Everything is saved in its own file
 * {@code fuel-machines.json}, so an older version that does not know these machines never rewrites it.
 */
final class FuelMachines implements Listener {
    /** Per machine; only the fields of its type are used. */
    static final class State {
        final FuelTank tank = new FuelTank();
        /** Chunk loader: chosen side of the square (1, 3, 5). */
        int side = 1;
        boolean paused;
        boolean playerMode;
        /** XP burner: stored points (fraction kept). */
        double xp;
        XpBurner.Progress progress;
        /** Chunk loader: offsets "dx,dz" left out because the owner may not build there. */
        Set<String> skip = new LinkedHashSet<>();
        long nextCycle;
        /** Last wanted chunk list (to skip unchanged requests). */
        List<ChunkTickets.ChunkRef> wanted = List.of();
        /** Mega torch: active at the last check (kept while its chunk is unloaded). */
        boolean torchActive;
        String status = "idle";
    }

    /** {@code fuel-machines.json}, schema 1. */
    record FileState(Map<String, Record> machines, Map<String, Map<Integer, String>> fuel, Map<String, Map<Integer, String>> input) {
        FileState {
            machines = machines == null ? Map.of() : Map.copyOf(machines);
            fuel = fuel == null ? Map.of() : Map.copyOf(fuel);
            input = input == null ? Map.of() : Map.copyOf(input);
        }

        static FileState empty() {
            return new FileState(Map.of(), Map.of(), Map.of());
        }
    }

    /** {@code storedXp}: XP in a loader or torch store (the first draft wrote fuel ticks as fuelLeft; those are ignored). */
    record Record(Double storedXp, String burning, Integer side, Boolean paused, Boolean playerMode, Double xp, List<String> skip, XpBurner.Progress progress) {
    }

    static final int STATE_SCHEMA = 1;
    static final double STORAGE_REACH = 10.0D;
    private static final BlockFace[] FEED_FACES = {BlockFace.UP, BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST};

    private final BlockIntegrations plugin;
    private final ComboManager combos;
    private final TaskGroup tasks;
    private final StateFile<FileState> file;
    private final HarvesterStorage fuelStore;
    private final HarvesterStorage inputStore;
    private final Map<BlockKey, State> states = new java.util.concurrent.ConcurrentHashMap<>();
    /** Mega torch areas as each torch's last check found them (Folia: the checks run on the torches' own threads). */
    private final Map<BlockKey, TorchIndex.Area> torchAreas = new java.util.concurrent.ConcurrentHashMap<>();
    /** Guards {@link #lastAreas} and the index rebuild, which torch checks on several threads may start (Folia). */
    private final Object torchLock = new Object();
    /** Folia: each machine's work runs on the thread of its chunk (inline on Paper, as before). */
    private final Places places;
    private final ChunkTickets tickets;
    private final TorchIndex torches = new TorchIndex();
    private final NamespacedKey spawnedTag;
    private final Random random = new Random();
    private volatile List<TorchIndex.Area> lastAreas = List.of();
    private final java.util.concurrent.atomic.AtomicBoolean saveQueued = new java.util.concurrent.atomic.AtomicBoolean();
    private long revision, written;

    // settings
    /** XP per chunk and minute (chunk loader) and per minute (mega torch with needs-fuel); fuel items are worth their XP-burner value. */
    private double xpPerChunkMinute, torchXpPerMinute;
    private int loaderBaseCapacity, loaderCapacityPerLevel;
    private boolean loaderOn, playerModeOn, burnerOn, torchOn;
    private int loaderMaxPerPlayer, loaderMaxSide, ticketsPerTick;
    private double efficiencyStep, efficiencyFloor;
    private boolean loaderParticles;
    private double playerModeFactor;
    private int playerModeUnlockCost, playerModePerPlayer, playerModeServerCap, playerModeMobsPerChunk, playerModeMaxMobs,
            playerModeAttempts, playerModeSpawnsPerPass;
    private long playerModeInterval;
    private Map<World.Environment, List<LoaderSpawns.Weighted>> playerModeMobs = Map.of();
    private XpBurner.Settings burner;
    private boolean burnerParticles;
    private long burnerTick;
    private int torchBaseRadius, torchRadiusPerLevel, torchMaxRadius, torchMaxPerPlayer;
    private boolean torchNeedsFuel, torchAnimals;
    private Set<String> torchReasons = TorchIndex.DEFAULT_REASONS;

    // counters for /bi status and the debug dump
    private volatile long torchBlocked, playerModeSpawned, playerModePasses, playerModeNanos, hopperFeeds, playerModeTorchSkips;
    /** Where the last player-mode mobs were spawned (debug dump). */
    private final java.util.concurrent.ConcurrentLinkedDeque<String> lastSpawns = new java.util.concurrent.ConcurrentLinkedDeque<>();

    FuelMachines(BlockIntegrations plugin, ComboManager combos, TaskGroup tasks) {
        this.plugin = plugin;
        this.combos = combos;
        this.tasks = tasks;
        this.places = new Places(tasks);
        this.spawnedTag = new NamespacedKey("blockintegrations", "loader-mob"); // the plugin's own namespace (also with a test stand-in)
        this.file = new StateFile<>(new File(plugin.getDataFolder(), "fuel-machines.json").toPath(), "BlockIntegrations/FuelMachines",
                FileState.class, STATE_SCHEMA, Map.of(), FileState::empty, plugin.core().data().files());
        HarvesterStorage.Inventories inventories = new HarvesterStorage.Inventories() {
            @Override public Inventory create(org.bukkit.inventory.InventoryHolder holder, int size, String title,
                    Vystorm.vystorm_core._uiMethods.autoGui.GuiCallbacks callbacks) {
                return plugin.core().gui().createInventory(plugin.host(), holder, null, size, title, callbacks);
            }

            @Override public void release(Inventory inventory) {
                plugin.core().gui().releaseInventory(inventory);
            }
        };
        this.fuelStore = new HarvesterStorage(inventories, this::mayUseStorage, this::queueSave, 9);
        this.inputStore = new HarvesterStorage(inventories, this::mayUseStorage, this::queueSave, 9);
        inputStore.configureInput(key -> {
            Combo combo = combos.combo(key);
            return XpBurner.slots(burner, combo == null ? 0 : combos.effectiveLevel(combo, ComboUpgrade.RANGE));
        }, item -> XpBurner.value(burner, item) > 0,
                (player, item) -> plugin.lang().send(player, "xp-burner.refused", "item", item.getType().name()));
        this.tickets = new ChunkTickets(new ChunkTickets.Server() {
            @Override public boolean add(ChunkTickets.ChunkRef chunk) {
                World world = Bukkit.getWorld(chunk.world());
                if (world == null || !plugin.isEnabled()) return false;
                world.addPluginChunkTicket(chunk.x(), chunk.z(), plugin.host());
                return true;
            }

            @Override public void remove(ChunkTickets.ChunkRef chunk) {
                World world = Bukkit.getWorld(chunk.world());
                if (world != null && plugin.isEnabled()) world.removePluginChunkTicket(chunk.x(), chunk.z(), plugin.host());
            }
        }, 200);
    }

    // ---------------------------------------------------------------------------------------------
    // life cycle

    void start() {
        loadSettings();
        load();
        plugin.getServer().getPluginManager().registerEvents(this, plugin.host());
        // a gameplay rule of this plugin on an allowed click: a loader's anchor is never charged (ADJUST)
        plugin.core().priority().stages().handle(plugin.host(), org.bukkit.event.player.PlayerInteractEvent.class,
                Vystorm.vystorm_core._coreMethods.eventRegulator.EventStage.ADJUST, this::onAnchorUse);
        // a broken diamond block or cauldron of a mega torch switches it off at once (OBSERVE: only after it really broke)
        plugin.core().priority().stages().handle(plugin.host(), org.bukkit.event.block.BlockBreakEvent.class,
                Vystorm.vystorm_core._coreMethods.eventRegulator.EventStage.OBSERVE, this::onTorchPartBreak);
        registerPreSpawn();
        tasks.timer(1L, 1L, () -> tickets.tick(ticketsPerTick));
        tasks.timer(40L, 20L, this::everySecond);
        tasks.timer(45L, 1L, this::burnerPass);
        tasks.timer(50L, ComboManager.HOPPER_PERIOD_TICKS, this::hopperPass);
        tasks.timer(60L, 40L, this::effects);
        tasks.timer(80L, 1L, this::playerModeTick);
        FuelMachinesDebug.registerIfAsked(plugin, this);
    }

    synchronized void recoverStorage(List<String> results) {
        if (!file.readOnly()) return;
        written = revision;
        file.recover(results, () -> states.isEmpty() && fuelStore.keysWithItems().isEmpty() && inputStore.keysWithItems().isEmpty(), state -> {
            var known = combos.fuelCombos().stream().map(c -> c.key).collect(java.util.stream.Collectors.toSet());
            state.machines().keySet().forEach(key -> {
                if (!known.contains(BlockKey.parse(key))) throw new IllegalArgumentException("unknown fuel machine");
            });
            HarvesterStorage.validate(new HarvesterStorage.State(state.fuel()), codec(), known);
            HarvesterStorage.validate(new HarvesterStorage.State(state.input()), codec(), known);
            load(state);
        });
    }

    void reload() {
        fuelStore.closeAll();
        inputStore.closeAll();
        loadSettings();
        for (State state : states.values()) state.wanted = List.of();
    }

    void shutdown() {
        fuelStore.closeAll();
        inputStore.closeAll();
        // player-mode mobs keep their mark: the loader picks them up again after the restart
        tickets.releaseAll();
        write(snapshot());
    }

    private void loadSettings() {
        FileConfiguration config = plugin.getConfig();
        fuelStore.slots(config.getInt("chunk-loader.fuel-slots", 9));
        xpPerChunkMinute = bounded(config.getDouble("chunk-loader.xp-per-chunk-minute", 0.1D), 0.0001D, 1000.0D);
        loaderBaseCapacity = Math.max(1, Math.min(1_000_000, config.getInt("chunk-loader.capacity", 100)));
        loaderCapacityPerLevel = Math.max(0, Math.min(1_000_000, config.getInt("chunk-loader.capacity-per-level", 100)));
        loaderOn = BlockIntegrations.enabled(plugin, Feature.CHUNK_LOADER);
        playerModeOn = BlockIntegrations.enabled(plugin, Feature.CHUNK_LOADER_PLAYER_MODE);
        burnerOn = BlockIntegrations.enabled(plugin, Feature.XP_BURNER);
        torchOn = BlockIntegrations.enabled(plugin, Feature.MEGA_TORCH);
        loaderMaxPerPlayer = Math.max(0, Math.min(100, config.getInt("chunk-loader.max-per-player", 2)));
        loaderMaxSide = Math.max(1, Math.min(9, config.getInt("chunk-loader.max-range", 5))) | 1;
        tickets.cap(Math.max(0, Math.min(10_000, config.getInt("chunk-loader.server-chunk-cap", 200))));
        ticketsPerTick = Math.max(1, Math.min(64, config.getInt("chunk-loader.tickets-per-tick", 2)));
        efficiencyStep = bounded(config.getDouble("chunk-loader.efficiency-per-level", 0.04D), 0.0D, 0.1D);
        efficiencyFloor = bounded(config.getDouble("chunk-loader.efficiency-floor", 0.6D), 0.1D, 1.0D);
        loaderParticles = config.getBoolean("chunk-loader.play-particles", true);
        playerModeFactor = bounded(config.getDouble("chunk-loader.player-mode.fuel-factor", 10.0D), 1.0D, 1000.0D);
        playerModeUnlockCost = Math.max(0, Math.min(1_000_000, config.getInt("chunk-loader.player-mode.unlock-cost", 3000)));
        playerModePerPlayer = Math.max(0, Math.min(100, config.getInt("chunk-loader.player-mode.max-per-player", 1)));
        playerModeServerCap = Math.max(0, Math.min(1000, config.getInt("chunk-loader.player-mode.server-cap", 10)));
        playerModeMobsPerChunk = Math.max(0, Math.min(16, config.getInt("chunk-loader.player-mode.mobs-per-chunk", 3)));
        playerModeMaxMobs = Math.max(0, Math.min(200, config.getInt("chunk-loader.player-mode.max-mobs", 24)));
        playerModeAttempts = Math.max(1, Math.min(64, config.getInt("chunk-loader.player-mode.attempts-per-pass", 6)));
        playerModeSpawnsPerPass = Math.max(1, Math.min(16, config.getInt("chunk-loader.player-mode.spawns-per-pass", 2)));
        playerModeInterval = Math.max(10L, Math.min(1200L, config.getLong("chunk-loader.player-mode.interval-ticks", 40L)));
        playerModeMobs = LoaderSpawns.read(config.getConfigurationSection("chunk-loader.player-mode.mobs"));
        burner = new XpBurner.Settings(MaterialValues.read(config.getConfigurationSection("xp-burner.values"), XpBurner.DEFAULT_VALUES),
                bounded(config.getDouble("xp-burner.default-value", 0.0D), 0.0D, 10.0D),
                bounded(config.getDouble("xp-burner.enchantment-bonus-per-level", 0.25D), 0.0D, 10.0D),
                bounded(config.getDouble("xp-burner.enchantment-bonus-max", 3.0D), 0.0D, 100.0D),
                Math.max(1L, Math.min(1200L, config.getLong("xp-burner.cycle-ticks", 40L))),
                bounded(config.getDouble("xp-burner.xp-per-cycle", 1.28), 0.0001, 1_000_000),
                bounded(config.getDouble("xp-burner.xp-per-cycle-per-level", 1.28), 0, 1_000_000),
                Math.max(10, Math.min(1_000_000, config.getInt("xp-burner.capacity", 1000))),
                Math.max(0, Math.min(1_000_000, config.getInt("xp-burner.capacity-per-level", 1000))),
                HarvesterStorage.boundedSlots(Math.min(54, config.getInt("xp-burner.input-slots", 9))),
                Math.clamp(config.getInt("xp-burner.input-slots-per-level", 9), 0, 54));
        burnerParticles = config.getBoolean("xp-burner.play-particles", true);
        torchBaseRadius = Math.max(1, Math.min(128, config.getInt("mega-torch.radius", 32)));
        torchRadiusPerLevel = Math.max(0, Math.min(32, config.getInt("mega-torch.radius-per-level", 4)));
        torchMaxRadius = Math.max(torchBaseRadius, Math.min(128, config.getInt("mega-torch.max-radius", 64)));
        torchMaxPerPlayer = Math.max(0, Math.min(100, config.getInt("mega-torch.max-per-player", 3)));
        torchNeedsFuel = config.getBoolean("mega-torch.needs-fuel", false);
        torchXpPerMinute = bounded(config.getDouble("mega-torch.xp-per-minute", 0.1D), 0.0001D, 1000.0D);
        torchAnimals = config.getBoolean("mega-torch.block-animals", false);
        torchReasons = TorchIndex.reasons(config.getStringList("mega-torch.spawn-reasons"));
        if (plugin.lang() != null) {
            CommandSender console = Bukkit.getConsoleSender();
            fuelStore.title(plugin.lang().text(console, "fuel-machines.fuel-title"));
            inputStore.title(plugin.lang().text(console, "fuel-machines.input-title"));
        }
    }

    static boolean migrateParallel(FileConfiguration config) {
        boolean migrated = false;
        for (String suffix : List.of("", "-per-level")) {
            String old = "xp-burner.parallel" + suffix;
            if (!config.contains(old, true)) continue;
            String key = "xp-burner.xp-per-cycle" + suffix;
            if (!config.contains(key, true))
                config.set(key, 1.28 * Math.clamp(config.getInt(old, 1), suffix.isEmpty() ? 1 : 0, 64));
            config.set(old, null);
            migrated = true;
        }
        return migrated;
    }

    private static double bounded(double value, double min, double max) {
        return Double.isNaN(value) ? min : Math.max(min, Math.min(max, value));
    }

    // ---------------------------------------------------------------------------------------------
    // switches, limits and upgrade rules (asked by ComboManager)

    boolean featureOn(ComboType type) {
        return switch (type) {
            case CHUNK_LOADER -> loaderOn;
            case XP_BURNER -> burnerOn;
            case MEGA_TORCH -> torchOn;
            default -> true;
        };
    }

    /** Highest useful level of an upgrade path of a fuel machine, or {@code max} for everything else. */
    int levelCap(ComboType type, ComboUpgrade upgrade, int max) {
        if (type == ComboType.CHUNK_LOADER && upgrade == ComboUpgrade.RANGE) return Math.min(max, (loaderMaxSide - 1) / 2);
        if (type == ComboType.CHUNK_LOADER && upgrade == ComboUpgrade.POWER)
            return Math.min(max, efficiencyStep <= 0 ? 0 : (int) Math.ceil((1.0D - efficiencyFloor) / efficiencyStep - 1e-9));
        if (type == ComboType.CHUNK_LOADER && upgrade == ComboUpgrade.DURATION) return Math.min(max, 1);
        if (type == ComboType.MEGA_TORCH && upgrade == ComboUpgrade.RANGE)
            return Math.min(max, torchRadiusPerLevel <= 0 ? 0 : (torchMaxRadius - torchBaseRadius + torchRadiusPerLevel - 1) / torchRadiusPerLevel);
        if (type == ComboType.XP_BURNER && upgrade == ComboUpgrade.RANGE && burner != null)
            return Math.min(max, burner.slotsPerLevel() == 0 ? 0 : Math.max(0, Math.ceilDiv(46 - burner.baseSlots(), burner.slotsPerLevel())));
        return max;
    }

    /** The price of the player mode unlock; -1 for the usual cost list. */
    int specialCost(ComboType type, ComboUpgrade upgrade) {
        return type == ComboType.CHUNK_LOADER && upgrade == ComboUpgrade.DURATION ? playerModeUnlockCost : -1;
    }

    /** Value text of an upgrade level of a fuel machine (menus, web page). */
    String upgradeValue(String language, ComboType type, ComboUpgrade upgrade, int level) {
        Lang lang = plugin.lang();
        return switch (type) {
            case CHUNK_LOADER -> switch (upgrade) {
                case RANGE -> lang.plain(language, "combo.value.chunks", "side", allowedSide(level));
                case POWER -> lang.plain(language, "combo.value.fuel-percent", "percent",
                        Math.round(FuelTank.efficiency(level, efficiencyStep, efficiencyFloor) * 100.0D));
                case DURATION -> lang.plain(language, level > 0 ? "combo.value.unlocked" : "combo.value.locked");
                case COOLDOWN -> lang.plain(language, "combo.value.xp", "points", loaderCapacity(level));
                default -> "-";
            };
            case XP_BURNER -> switch (upgrade) {
                case POWER -> lang.plain(language, "combo.value.xp", "points", plugin.number(language, "%.2f", XpBurner.budget(burner, level)));
                case RANGE -> lang.plain(language, "xp-burner.slots", "slots", XpBurner.slots(burner, level));
                case COOLDOWN -> lang.plain(language, "combo.value.seconds", "value", plugin.number(language, "%.2f", cycleTicks(level) / 20.0D));
                case DURATION -> lang.plain(language, "combo.value.xp", "points", XpBurner.capacity(burner, level));
                default -> "-";
            };
            case MEGA_TORCH -> lang.plain(language, "combo.value.blocks", "blocks", torchRadius(level));
            default -> "-";
        };
    }

    int allowedSide(int rangeLevel) {
        return Math.min(loaderMaxSide, 1 + 2 * Math.max(0, rangeLevel));
    }

    long cycleTicks(int speedLevel) {
        return combos.cooldownFor(ComboType.XP_BURNER, speedLevel, burner.baseCycleTicks());
    }

    int torchRadius(int level) {
        return Math.min(torchMaxRadius, torchBaseRadius + Math.max(0, level) * torchRadiusPerLevel);
    }

    /** Admins are exempt; 0 = no limit. */
    boolean limitReached(Player player, ComboType type) {
        int max = limit(type);
        return overLimit(max, player.hasPermission(BlockIntegrations.ADMIN_PERMISSION), max <= 0 ? 0 : combos.countOwned(player.getUniqueId(), type));
    }

    /** A new machine would go over the limit: {@code max} 0 = no limit, admins are exempt. */
    static boolean overLimit(int max, boolean admin, long owned) {
        return max > 0 && !admin && owned >= max;
    }

    int limit(ComboType type) {
        return type == ComboType.CHUNK_LOADER ? loaderMaxPerPlayer : type == ComboType.MEGA_TORCH ? torchMaxPerPlayer : 0;
    }

    private State state(BlockKey key) {
        return states.computeIfAbsent(key, k -> new State());
    }

    // ---------------------------------------------------------------------------------------------
    // the passes

    /** Every second: chunk loaders hold or let go and burn, torches burn and the torch index follows. */
    private void everySecond() {
        List<TorchIndex.Area> areas = new ArrayList<>();
        Set<BlockKey> present = new HashSet<>();
        List<Combo> machines = combos.fuelCombos();
        for (Combo combo : machines) {
            present.add(combo.key);
            if (combo.type == ComboType.CHUNK_LOADER) places.due(combo.key, combo.key, () -> loaderSecond(combo));
            else if (combo.type == ComboType.MEGA_TORCH) places.due(combo.key, combo.key, () -> {
                TorchIndex.Area area = torchSecond(combo);
                if (area != null) torchAreas.put(combo.key, area);
                else torchAreas.remove(combo.key);
            });
        }
        // machines that vanished without a break event (older data, a removed world): let go of their chunks
        for (BlockKey loader : tickets.loaders()) if (!present.contains(loader)) {
            endPlayerMobs(loader, false);
            tickets.release(loader);
        }
        // On Paper the torches above ran inline; on Folia this uses what their threads found last time.
        torchAreas.keySet().retainAll(present);
        for (Combo combo : machines) {
            TorchIndex.Area area = combo.type == ComboType.MEGA_TORCH ? torchAreas.get(combo.key) : null;
            if (area != null) areas.add(area);
        }
        synchronized (torchLock) {
            if (!areas.equals(lastAreas)) {
                lastAreas = List.copyOf(areas);
                torches.rebuild(areas);
            }
        }
    }

    private boolean hasFuel(BlockKey key, State state) {
        return state.tank.left > 0.0D || FuelTank.stored(fuelStore.contents(key), this::xpValue) > 0.0D;
    }

    /** XP an item is worth as fuel: exactly its XP-burner value (0 = refused). */
    double xpValue(ItemStack item) {
        return XpBurner.value(burner, item);
    }

    /** The chunk loader's XP store at a Capacity level. */
    int loaderCapacity(int level) {
        return XpCollector.capacity(loaderBaseCapacity, loaderCapacityPerLevel, level);
    }

    /** Whether the loader runs in player mode right now (unlocked, switched on, switch and caps allow it). */
    boolean playerModeActive(Combo combo, State state) {
        return playerModeOn && state.playerMode && combos.effectiveLevel(combo, ComboUpgrade.DURATION) > 0;
    }

    private void loaderSecond(Combo combo) {
        BlockKey key = combo.key;
        State state = state(key);
        Block control = combos.loadedBlock(key);
        if (control != null && !ComboType.CHUNK_LOADER.isControl(control.getType())) {
            combos.valid(key); // removes it and spills
            return;
        }
        boolean complete = control == null || ComboType.CHUNK_LOADER.matches(control);
        String why = (!loaderOn || !flags(plugin).allowed(Key.CHUNK_LOADER, key)) ? "switched-off" : !complete ? "incomplete" : control != null && charged(control) ? "charged" : combo.owner() == null ? "no-owner" : state.paused ? "paused"
                : !hasFuel(key, state) ? "fuel" : null;
        if (why != null) {
            if (tickets.holds(key)) {
                endPlayerMobs(key, true);
                tickets.release(key);
                queueSave();
            }
            state.status = why;
            state.wanted = List.of();
            return;
        }
        int side = Math.min(state.side, allowedSide(combos.effectiveLevel(combo, ComboUpgrade.RANGE)));
        List<ChunkTickets.ChunkRef> wanted = ChunkTickets.square(key.worldId(), key.chunkX(), key.chunkZ(), side, state.skip);
        if (!wanted.equals(state.wanted) || !tickets.holds(key)) {
            tickets.request(key, wanted);
            state.wanted = wanted;
        }
        int held = tickets.chunks(key).size();
        ChunkTickets.ChunkRef centre = new ChunkTickets.ChunkRef(key.worldId(), key.chunkX(), key.chunkZ());
        if (held == 0) {
            state.status = "capped";
            return;
        }
        if (!tickets.placed(centre) || control == null) {
            state.status = "starting";
            return;
        }
        // the 10x price only while the mode can spawn at all (not in peaceful, not with monsters off on the server)
        boolean player = playerModeActive(combo, state) && playerModeOn && control.getWorld().getDifficulty() != org.bukkit.Difficulty.PEACEFUL
                && control.getWorld().getAllowMonsters();
        double perTick = FuelTank.perTick(held, FuelTank.efficiency(combos.effectiveLevel(combo, ComboUpgrade.POWER), efficiencyStep, efficiencyFloor),
                player ? playerModeFactor : 1.0D) * FuelTank.xpPerChunkTick(xpPerChunkMinute);
        Inventory inventory = fuelStore.inventory(key);
        if (!state.tank.consume(perTick * 20.0D, FuelTank.inventory(inventory, this::xpValue, state.tank))) {
            endPlayerMobs(key, true);
            tickets.release(key);
            state.status = "fuel";
            state.wanted = List.of();
            DebugMessages.low("[FuelMachines] Chunk loader out of fuel at " + key.serialize());
        } else {
            state.status = held < wanted.size() ? "capped" : "running";
        }
        queueSave();
    }

    private TorchIndex.Area torchSecond(Combo combo) {
        BlockKey key = combo.key;
        State state = state(key);
        Block control = combos.loadedBlock(key);
        if (control != null && !ComboType.MEGA_TORCH.isControl(control.getType())) {
            combos.valid(key);
            return null;
        }
        if (!torchOn || !flags(plugin).allowed(Key.MEGA_TORCH, key)) {
            state.torchActive = false;
            return null;
        }
        if (control != null) {
            boolean complete = ComboType.MEGA_TORCH.matches(control);
            if (!complete) state.torchActive = false;
            else if (!torchNeedsFuel) state.torchActive = true;
            else {
                state.torchActive = state.tank.consume(20.0D * FuelTank.xpPerChunkTick(torchXpPerMinute), FuelTank.inventory(fuelStore.inventory(key), this::xpValue, state.tank));
                queueSave();
            }
        } else if (!torchNeedsFuel) {
            state.torchActive = true; // unloaded: the stored machine still counts (the chunks around it may be loaded)
        }
        return state.torchActive ? new TorchIndex.Area(key, torchRadius(combos.effectiveLevel(combo, ComboUpgrade.RANGE))) : null;
    }

    /** Check due cycles every tick so a Speed level can shorten a cycle by even one tick. */
    private void burnerPass() {
        if (!burnerOn) return;
        long now = ++burnerTick;
        for (Combo combo : combos.fuelCombos()) {
            if (combo.type != ComboType.XP_BURNER) continue;
            BlockKey key = combo.key;
            State state = state(key);
            if (now < state.nextCycle) continue;
            state.nextCycle = now + 5; // idle or unloaded machines only need occasional checks
            if (!inputStore.hasItems(key)) continue;
            places.due(key, key, () -> burnerCycle(combo, state, now));
        }
    }

    /** One XP burner cycle, on the thread of its chunk. */
    private void burnerCycle(Combo combo, State state, long now) {
        BlockKey key = combo.key;
        {
            Block control = combos.loadedBlock(key);
            if (control == null || !ComboType.XP_BURNER.matches(control)) return;
            if (!flags(plugin).allowed(Key.XP_BURNER, control.getLocation())) return;
            state.nextCycle = now + cycleTicks(combos.effectiveLevel(combo, ComboUpgrade.COOLDOWN));
            int capacity = XpBurner.capacity(burner, combos.effectiveLevel(combo, ComboUpgrade.DURATION));
            double before = state.xp;
            var previous = state.progress;
            XpBurner.cycle(burner, inputStore.inventory(key), state, XpBurner.budget(burner, combos.effectiveLevel(combo, ComboUpgrade.POWER)), capacity);
            state.status = state.xp >= capacity ? "full" : "running";
            if (state.xp != before || !java.util.Objects.equals(previous, state.progress)) {
                queueSave();
                if (burnerParticles) {
                    Location at = control.getLocation().add(0.5D, 1.0D, 0.5D);
                    plugin.core().particle().spawn(Particle.ENCHANT, at, 4, 0.2D, 0.2D, 0.2D, 0.4D, null);
                    if (XpBurner.whole(state.xp) > XpBurner.whole(before))
                        control.getWorld().playSound(at, Sound.BLOCK_GRINDSTONE_USE, 0.25F, 1.4F);
                }
            }
        }
    }

    /** Every 8 ticks (hopper speed): a hopper pointing into a fuel machine hands over one accepted item. */
    private void hopperPass() {
        for (Combo combo : combos.fuelCombos()) {
            boolean usesFuel = combo.type == ComboType.CHUNK_LOADER && loaderOn || combo.type == ComboType.MEGA_TORCH && torchOn && torchNeedsFuel;
            boolean usesInput = combo.type == ComboType.XP_BURNER && burnerOn;
            if (!usesFuel && !usesInput) continue;
            places.due(combo.key, combo.key, () -> {
                Block control = combos.loadedBlock(combo.key);
                if (control == null || !combo.type.matches(control)) return;
                Key flag = usesInput ? Key.XP_BURNER : combo.type == ComboType.CHUNK_LOADER ? Key.CHUNK_LOADER : Key.MEGA_TORCH;
                if (!flags(plugin).allowed(flag, control.getLocation())) return;
                if (feed(combo, control, usesFuel ? fuelStore : inputStore,
                        item -> XpBurner.value(burner, item) > 0.0D)) {
                    hopperFeeds++;
                    queueSave();
                }
            });
        }
    }

    /**
     * One item from each unlocked hopper that points into the machine (from above or a side). A hopper in a protected
     * area the machine does not stand in, in another city, or where the city plugin denies the owner containers, gives
     * nothing (the same rules as the harvester's hoppers).
     */
    private boolean feed(Combo combo, Block control, HarvesterStorage store, java.util.function.Predicate<ItemStack> accept) {
        MachineReach reach = null;
        boolean moved = false;
        for (BlockFace face : FEED_FACES) {
            Block spot = control.getRelative(face);
            if (!MachineHoppers.feedsInto(spot, face)) continue;
            if (spot.isBlockPowered() || spot.isBlockIndirectlyPowered()) continue;
            if (!(plugin.core().compat().platform().getState(spot, false) instanceof org.bukkit.block.Hopper hopper)) continue;
            if (reach == null) reach = new MachineReach(plugin.core().area().regions(), control.getLocation());
            var here = reach.at(spot.getLocation());
            if (!MachineReach.city(here).equals(reach.city()) || reach.shut(here)) continue;
            if (combo.owner() != null && !ChestAccess.cityAllows(combo.owner(), spot.getLocation())) continue;
            Inventory target = store.inventory(combo.key);
            if (target == null) return moved;
            if (Harvester.pullOne(hopper.getInventory(), target, accept)) moved = true;
        }
        return moved;
    }

    /** Every 2 seconds: a few portal particles over running chunk loaders (Core's particle budget). */
    private void effects() {
        if (!loaderParticles || !loaderOn) return;
        for (BlockKey key : tickets.loaders()) {
            State state = states.get(key);
            if (state == null || !"running".equals(state.status) && !"capped".equals(state.status)) continue;
            places.due(key, key, () -> {
                Block control = combos.loadedBlock(key);
                if (control == null) return;
                plugin.core().particle().spawn(Particle.REVERSE_PORTAL, control.getLocation().add(0.5D, 1.1D, 0.5D), 6, 0.25D, 0.2D, 0.25D, 0.01D, null);
            });
        }
    }

    // ---------------------------------------------------------------------------------------------
    // player mode

    private long playerModeClock;

    private void playerModeTick() {
        if (!playerModeOn || !loaderOn) return;
        if (++playerModeClock % playerModeInterval != 0) return;
        long start = System.nanoTime();
        for (BlockKey key : tickets.loaders()) {
            Combo combo = combos.combo(key);
            State state = states.get(key);
            if (combo == null || state == null || !playerModeActive(combo, state) || !"running".equals(state.status) && !"capped".equals(state.status)) continue;
            if (!flags(plugin).allowed(Key.CHUNK_LOADER, key)) continue;
            // A loader's chunks are loaded side by side, so they belong to the loader's region on Folia.
            places.due(key, key, () -> spawnPass(key, tickets.chunks(key)));
        }
        playerModeNanos += System.nanoTime() - start;
    }

    private void spawnPass(BlockKey key, List<ChunkTickets.ChunkRef> held) {
        World world = Bukkit.getWorld(key.worldId());
        if (world == null || held.isEmpty() || world.getDifficulty() == org.bukkit.Difficulty.PEACEFUL || !world.getAllowMonsters()) return;
        if (!mobSpawningRule(world)) return;
        List<LoaderSpawns.Weighted> list = playerModeMobs.getOrDefault(world.getEnvironment(), List.of());
        if (list.isEmpty()) return;
        List<ChunkTickets.ChunkRef> ready = new ArrayList<>();
        for (ChunkTickets.ChunkRef chunk : held) if (tickets.placed(chunk) && Places.readable(world, chunk.x(), chunk.z())) ready.add(chunk);
        if (ready.isEmpty()) return;
        playerModePasses++;
        int cap = LoaderSpawns.cap(ready.size(), playerModeMobsPerChunk, playerModeMaxMobs);
        int alive = hostilesIn(world, ready);
        if (alive >= cap) return;
        int spawned = 0;
        for (int attempt = 0; attempt < playerModeAttempts && spawned < playerModeSpawnsPerPass && alive + spawned < cap; attempt++) {
            ChunkTickets.ChunkRef chunk = ready.get(random.nextInt(ready.size()));
            Block feet = LoaderSpawns.spot(world, (chunk.x() << 4) + random.nextInt(16), (chunk.z() << 4) + random.nextInt(16), random);
            if (feet == null || !LoaderSpawns.dark(feet.getLightFromBlocks(), feet.getLightLevel(), random.nextInt(8))) continue;
            Location at = feet.getLocation().add(0.5D, 0.0D, 0.5D);
            if (LoaderSpawns.playerNear(world, at, 24.0D)) continue;
            if (coveringTorch(at) != null) { playerModeTorchSkips++; continue; }
            if (protectedArea(at)) continue;
            EntityType type = LoaderSpawns.pick(list, random.nextInt(Integer.MAX_VALUE));
            if (type == null) continue;
            String tag = key.serialize();
            Entity entity = LoaderSpawns.spawn(world, at, type, created -> {
                if (created instanceof LivingEntity living) living.setRemoveWhenFarAway(false);
                created.getPersistentDataContainer().set(spawnedTag, PersistentDataType.STRING, tag);
            });
            if (entity != null && entity.isValid()) {
                spawned++;
                playerModeSpawned++;
                if (lastSpawns.size() >= 32) lastSpawns.pollFirst();
                lastSpawns.add(at.getBlockX() + "," + at.getBlockY() + "," + at.getBlockZ());
            }
        }
    }

    /**
     * The mob spawning game rule (doMobSpawning, spawn_mobs on 26.x). Read by reflection: the string form is gone on
     * Spigot 26.x and the typed form differs between versions; when nothing answers, spawning counts as on.
     */
    private static boolean mobSpawningRule(World world) {
        for (String name : new String[] {"doMobSpawning", "spawn_mobs"}) {
            Object value = null;
            try {
                value = World.class.getMethod("getGameRuleValue", String.class).invoke(world, name);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError absent) {
                try {
                    Class<?> rules = Class.forName("org.bukkit.GameRule");
                    Object rule = rules.getMethod("getByName", String.class).invoke(null, name);
                    if (rule != null) value = World.class.getMethod("getGameRuleValue", rules).invoke(world, rule);
                } catch (ReflectiveOperationException | RuntimeException | LinkageError none) {
                    value = null;
                }
            }
            if (value != null && !String.valueOf(value).isBlank()) return !String.valueOf(value).equalsIgnoreCase("false");
        }
        return true;
    }

    /** Spawn and safe areas (Core regions, building denied) never get mobs from a loader. */
    private boolean protectedArea(Location at) {
        for (var region : plugin.core().area().regions().at(at)) if (MachineReach.guards(region)) return true;
        return false;
    }

    private int hostilesIn(World world, List<ChunkTickets.ChunkRef> chunks) {
        int minX = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (ChunkTickets.ChunkRef chunk : chunks) {
            minX = Math.min(minX, chunk.x()); maxX = Math.max(maxX, chunk.x());
            minZ = Math.min(minZ, chunk.z()); maxZ = Math.max(maxZ, chunk.z());
        }
        BoundingBox box = new BoundingBox(minX << 4, world.getMinHeight(), minZ << 4, (maxX + 1) << 4, world.getMaxHeight(), (maxZ + 1) << 4);
        int count = 0;
        java.util.function.Predicate<Entity> hostile = entity -> entity instanceof LivingEntity && MobKinds.hostile(entity.getType());
        Location middle = new Location(world, box.getCenterX(), box.getCenterY(), box.getCenterZ());
        for (Entity entity : Places.nearby(Entity.class, middle, box.getWidthX() / 2, box.getHeight() / 2, box.getWidthZ() / 2, hostile,
                () -> world.getNearbyEntities(box, hostile))) count++;
        return count;
    }

    /**
     * Mobs a loader spawned in player mode keep from despawning only while the mode runs: when it ends (fuel out,
     * switched off, broken) they get the normal despawn rules back, and vanilla removes them as soon as a real player is
     * far enough away. {@code loadedOnly}: only chunks that are loaded are looked at (never loads one).
     */
    private void endPlayerMobs(BlockKey loader, boolean loadedOnly) {
        World world = Bukkit.getWorld(loader.worldId());
        if (world == null) return;
        String tag = loader.serialize();
        for (ChunkTickets.ChunkRef ref : tickets.chunks(loader)) {
            if (!world.isChunkLoaded(ref.x(), ref.z())) continue;
            places.chunk(world, ref.x(), ref.z(), () -> {
                if (!world.isChunkLoaded(ref.x(), ref.z())) return;
                Chunk chunk = world.getChunkAt(ref.x(), ref.z());
                for (Entity entity : chunk.getEntities()) release(entity, tag);
            });
        }
    }

    private void release(Entity entity, String tag) {
        String own = entity.getPersistentDataContainer().get(spawnedTag, PersistentDataType.STRING);
        if (own == null || tag != null && !tag.equals(own)) return;
        entity.getPersistentDataContainer().remove(spawnedTag);
        if (entity instanceof LivingEntity living) living.setRemoveWhenFarAway(true);
    }

    /** Mobs of a loader that is no longer in player mode get the normal rules back when their chunk loads again. */
    @EventHandler
    public void onEntitiesLoad(EntitiesLoadEvent event) {
        for (Entity entity : event.getEntities()) {
            String own = entity.getPersistentDataContainer().get(spawnedTag, PersistentDataType.STRING);
            if (own == null) continue;
            BlockKey key;
            try {
                key = BlockKey.parse(own);
            } catch (RuntimeException broken) {
                release(entity, null);
                continue;
            }
            Combo combo = combos.combo(key);
            State state = states.get(key);
            if (combo == null || state == null || !playerModeActive(combo, state) || !tickets.holds(key)) release(entity, null);
        }
    }

    // ---------------------------------------------------------------------------------------------
    // mega torch

    /** Natural hostile spawns inside a torch area are cancelled (spawners, raids, eggs, commands and plugins are not). */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onCreatureSpawn(CreatureSpawnEvent event) {
        if (!torchOn || torches.size() == 0) return;
        if (blocksSpawn(event.getLocation(), event.getSpawnReason().name(), event.getEntityType())) event.setCancelled(true);
    }

    boolean blocksSpawn(Location at, String reason, EntityType type) {
        if (at == null || at.getWorld() == null || type == null) return false;
        if (!TorchIndex.blocks(torchReasons, reason, MobKinds.hostile(type), MobKinds.animal(type), torchAnimals)) return false;
        TorchIndex.Area area = coveringTorch(at);
        if (area == null) return false;
        // a torch does not reach into a protected area it does not stand in (that area keeps its own spawn rules)
        Location origin = new Location(at.getWorld(), area.key().x() + 0.5D, area.key().y() + 0.5D, area.key().z() + 0.5D);
        if (new MachineReach(plugin.core().area().regions(), origin).shut(at)) return false;
        torchBlocked++;
        return true;
    }

    private TorchIndex.Area coveringTorch(Location at) {
        return torches.covering(at.getWorld().getUID(), at.getX(), at.getY(), at.getZ(),
                key -> flags(plugin).allowed(Key.MEGA_TORCH, key));
    }

    /** Paper's PreCreatureSpawnEvent (before the mob exists), found by reflection so Spigot never links it. */
    private void registerPreSpawn() {
        Class<? extends org.bukkit.event.Event> type;
        try {
            type = Class.forName("com.destroystokyo.paper.event.entity.PreCreatureSpawnEvent").asSubclass(org.bukkit.event.Event.class);
        } catch (ClassNotFoundException | LinkageError absent) {
            return;
        }
        try {
            java.lang.reflect.Method location = type.getMethod("getSpawnLocation"), entity = type.getMethod("getType"), reason = type.getMethod("getReason");
            plugin.getServer().getPluginManager().registerEvent(type, this, EventPriority.LOW, (listener, event) -> {
                if (!type.isInstance(event) || !torchOn || torches.size() == 0) return;
                try {
                    if (event instanceof org.bukkit.event.Cancellable cancellable && !cancellable.isCancelled()
                            && blocksSpawn((Location) location.invoke(event), String.valueOf(reason.invoke(event)), (EntityType) entity.invoke(event)))
                        cancellable.setCancelled(true);
                } catch (ReflectiveOperationException ignored) {
                    // the normal spawn event still decides
                }
            }, plugin.host(), true);
        } catch (NoSuchMethodException changed) {
            DebugMessages.mid("[FuelMachines] PreCreatureSpawnEvent has other methods; mega torches use the spawn event only");
        }
    }

    // ---------------------------------------------------------------------------------------------
    // safety: a chunk loader's anchor never holds a charge, a mega torch never sits on a beacon pyramid

    /** Why this block cannot become a fuel machine now (a language key), or null. */
    static String formingProblem(ComboType type, Block control) {
        if (type == ComboType.CHUNK_LOADER && charged(control)) return "chunk-loader.charged";
        return null;
    }

    /** Tells the player and refuses: a charged anchor (it could explode) or a lantern on a beacon's base. */
    boolean refuseForming(Player player, ComboType type, Block control) {
        String problem = formingProblem(type, control);
        if (problem == null) return false;
        plugin.lang().send(player, problem);
        return true;
    }

    static boolean charged(Block block) {
        return block.getBlockData() instanceof org.bukkit.block.data.type.RespawnAnchor anchor && anchor.getCharges() > 0;
    }

    /**
     * Stage ADJUST: right-clicks on a chunk loader's anchor never reach the anchor itself (no glowstone charge, no
     * respawn point, no explosion), in every dimension. Placing a block against it still works; the sneak click with
     * an empty main hand stays the machine menu (ComboManager, stage ACT).
     */
    void onAnchorUse(org.bukkit.event.player.PlayerInteractEvent event) {
        if (event.getAction() != org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK || event.getClickedBlock() == null) return;
        Block block = event.getClickedBlock();
        if (block.getType() != Material.RESPAWN_ANCHOR) return;
        Combo combo = combos.combo(BlockKey.of(block));
        if (combo == null || combo.type != ComboType.CHUNK_LOADER) return;
        Player player = event.getPlayer();
        if (event.getHand() == org.bukkit.inventory.EquipmentSlot.HAND && player.isSneaking() && VanillaClicks.empty(player.getInventory().getItemInMainHand())) return;
        event.setUseInteractedBlock(org.bukkit.event.Event.Result.DENY);
        ItemStack item = event.getItem();
        if (item != null && item.getType() == Material.GLOWSTONE) {
            event.setUseItemInHand(org.bukkit.event.Event.Result.DENY);
            plugin.lang().send(player, "chunk-loader.no-charge");
        }
    }

    // ---- mega torch: lava cauldron on two diamond blocks (owner decision)

    /** The registered mega torch whose cauldron is this block, or null. */
    private Combo torchAt(Block block) {
        Combo combo = combos.combo(BlockKey.of(block));
        return combo != null && combo.type == ComboType.MEGA_TORCH ? combo : null;
    }

    /**
     * Only the owner, an admin or a player who may build there changes the lava of a mega torch (bucket in or out,
     * water or powder snow instead of lava); everybody else is refused. Dispensers and dripping lava are not players and
     * are not stopped: a torch emptied that way simply stops until lava is back.
     */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onCauldronChange(org.bukkit.event.block.CauldronLevelChangeEvent event) {
        Block block = event.getBlock();
        Combo torch = torchAt(block);
        if (BlockIntegrations.enabled(plugin, Feature.BLOCKS) && flags(plugin) != PluginFlags.NONE
                && torch == null && event.getEntity() instanceof Player builder && event.getNewState().getType() == Material.LAVA_CAULDRON
                && ComboType.MEGA_TORCH.matches(Material.LAVA_CAULDRON, block.getRelative(0, -1, 0).getType(), block.getRelative(0, -2, 0).getType())
                && !flags(plugin).tell(Key.COMBOS, builder, block.getLocation())) {
            event.setCancelled(true);
            return;
        }
        if (torch != null && event.getEntity() instanceof Player player && !mayChangeLava(player, torch, block)) {
            event.setCancelled(true);
            plugin.lang().send(player, "mega-torch.lava-protected");
        }
    }

    private boolean mayChangeLava(Player player, Combo torch, Block block) {
        return player.getUniqueId().equals(torch.owner()) || player.hasPermission(BlockIntegrations.ADMIN_PERMISSION)
                || BuildProbeEvent.mayBuild(player, block);
    }

    /** After the change: an existing torch follows its lava at once; a player who pours lava on two diamond blocks builds one. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCauldronChanged(org.bukkit.event.block.CauldronLevelChangeEvent event) {
        Block block = event.getBlock();
        Combo torch = torchAt(block);
        boolean known = torch != null;
        Player player = event.getEntity() instanceof Player p ? p : null;
        // no more lava: off in this same moment, not one tick later
        if (known && event.getNewState().getType() != Material.LAVA_CAULDRON) switchOff(torch);
        if (!known && (player == null || event.getNewState().getType() != Material.LAVA_CAULDRON)) return;
        tasks.region(block.getLocation(), () -> {
            if (!known && player.isOnline() && ComboType.MEGA_TORCH.matches(block)) combos.playerFormed(player, block);
            refreshTorches();
        });
    }

    /** Stage OBSERVE: a diamond block or the cauldron of a torch was broken. */
    void onTorchPartBreak(org.bukkit.event.block.BlockBreakEvent event) {
        Material type = event.getBlock().getType();
        if (type != Material.DIAMOND_BLOCK && !ComboType.isCauldron(type) || lastAreas.isEmpty()) return;
        Block block = event.getBlock();
        for (int up = 0; up <= 2; up++) {
            Combo torch = torchAt(block.getRelative(0, up, 0));
            if (torch != null) switchOff(torch);
        }
        tasks.region(block.getLocation(), this::refreshTorches);
    }

    /** A torch that lost its lava or a diamond block stops now (index rebuilt at once). */
    private void switchOff(Combo torch) {
        State state = state(torch.key);
        if (!state.torchActive) return;
        state.torchActive = false;
        torchAreas.remove(torch.key);
        synchronized (torchLock) {
            List<TorchIndex.Area> areas = new ArrayList<>();
            for (TorchIndex.Area area : lastAreas) if (!area.key().equals(torch.key)) areas.add(area);
            lastAreas = List.copyOf(areas);
            torches.rebuild(areas);
        }
    }

    /** Re-checks every loaded torch's blocks now and rebuilds the index (no fuel is used here). */
    void refreshTorches() {
        List<TorchIndex.Area> areas = new ArrayList<>();
        for (Combo combo : combos.fuelCombos()) {
            if (combo.type != ComboType.MEGA_TORCH) continue;
            State state = state(combo.key);
            Block control = combos.loadedBlock(combo.key);
            if (control != null && !ComboType.MEGA_TORCH.matches(control)) state.torchActive = false;
            else if (control != null && torchOn && !torchNeedsFuel) state.torchActive = true;
            if (torchOn && state.torchActive && flags(plugin).allowed(Key.MEGA_TORCH, combo.key)) areas.add(new TorchIndex.Area(combo.key, torchRadius(combos.effectiveLevel(combo, ComboUpgrade.RANGE))));
        }
        synchronized (torchLock) {
            if (!areas.equals(lastAreas)) {
                lastAreas = List.copyOf(areas);
                torches.rebuild(areas);
            }
        }
    }

    /** A dispenser does not charge a chunk loader's anchor with glowstone either. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onDispense(org.bukkit.event.block.BlockDispenseEvent event) {
        if (event.getItem().getType() != Material.GLOWSTONE) return;
        if (!(event.getBlock().getBlockData() instanceof org.bukkit.block.data.Directional facing)) return;
        Block target = event.getBlock().getRelative(facing.getFacing());
        if (target.getType() != Material.RESPAWN_ANCHOR) return;
        Combo combo = combos.combo(BlockKey.of(target));
        if (combo != null && combo.type == ComboType.CHUNK_LOADER) event.setCancelled(true);
    }

    // ---------------------------------------------------------------------------------------------
    // machine removed (break, explosion, piston): spill what it holds

    void removed(Combo combo, Block control) {
        if (!combo.type.fuelMachine()) return;
        BlockKey key = combo.key;
        endPlayerMobs(key, true);
        tickets.release(key);
        State state = states.remove(key);
        List<ItemStack> items = new ArrayList<>(fuelStore.takeAll(key));
        items.addAll(inputStore.takeAll(key));
        if (control != null) {
            Location at = control.getLocation().add(0.5D, 0.5D, 0.5D);
            for (ItemStack item : items) control.getWorld().dropItemNaturally(at, item);
            int spill = state == null ? 0 : XpBurner.whole(state.xp) + XpBurner.whole(state.tank.left); // burner store, loader/torch store
            if (spill > 0) XpCollector.spillAt(control.getLocation().add(0.5D, 1.0D, 0.5D), spill);
        }
        queueSave();
    }

    // ---------------------------------------------------------------------------------------------
    // menus (added to the combo menu of ComboManager)

    void addMenu(Player player, Combo combo, List<DialogBody> body, List<DialogButton> buttons) {
        Lang lang = plugin.lang();
        BlockKey key = combo.key;
        State state = state(key);
        boolean manage = combos.manages(player, combo);
        switch (combo.type) {
            case CHUNK_LOADER -> {
                int levelSide = allowedSide(combos.effectiveLevel(combo, ComboUpgrade.RANGE));
                int side = Math.min(state.side, levelSide);
                int held = tickets.chunks(key).size();
                body.add(DialogBody.plainMessage(lang.component(player, "chunk-loader.status." + state.status, "held", held, "wanted",
                        side * side - countSkipped(state, side))));
                body.add(DialogBody.plainMessage(fuelLine(player, combo, state, Math.max(1, held == 0 ? side * side : held))));
                if (playerModeOn && combos.effectiveLevel(combo, ComboUpgrade.DURATION) > 0)
                    body.add(DialogBody.plainMessage(lang.component(player, state.playerMode ? "chunk-loader.player-mode.line-on" : "chunk-loader.player-mode.line-off",
                            "factor", plugin.number(player, "%.0f", playerModeFactor))));
                body.add(DialogBody.plainMessage(lang.component(player, "chunk-loader.ticking-note")));
                if (!manage) {
                    body.add(DialogBody.plainMessage(lang.component(player, "fuel-machines.owner-only")));
                    break;
                }
                buttons.add(0, fuelButton(player, key));
                int capacity = loaderCapacity(combos.effectiveLevel(combo, ComboUpgrade.COOLDOWN));
                body.add(DialogBody.plainMessage(lang.component(player, "chunk-loader.xp-line", "xp", plugin.number(player, "%.1f", state.tank.left),
                        "capacity", capacity)));
                if (state.tank.left < capacity - 1) {
                    buttons.add(1, new DialogButton(lang.component(player, "chunk-loader.deposit-level"),
                            lang.component(player, "chunk-loader.deposit-tooltip"), (p, r) -> deposit(p, key, false)));
                    buttons.add(2, new DialogButton(lang.component(player, "chunk-loader.deposit-all"),
                            lang.component(player, "chunk-loader.deposit-tooltip"), (p, r) -> deposit(p, key, true)));
                }
                int next = nextSide(side, levelSide);
                buttons.add(1, new DialogButton(lang.component(player, "chunk-loader.range-button", "side", side, "next", next),
                        lang.component(player, "chunk-loader.range-tooltip", "max", levelSide), (p, r) -> { setRange(p, key, next); combos.reopen(p, key); }));
                buttons.add(2, new DialogButton(lang.component(player, state.paused ? "chunk-loader.turn-on" : "chunk-loader.turn-off"),
                        (p, r) -> { setPaused(p, key, !state(key).paused); combos.reopen(p, key); }));
                if (playerModeOn && combos.effectiveLevel(combo, ComboUpgrade.DURATION) > 0)
                    buttons.add(3, new DialogButton(lang.component(player, state.playerMode ? "chunk-loader.player-mode.turn-off" : "chunk-loader.player-mode.turn-on"),
                            lang.component(player, "chunk-loader.player-mode.tooltip", "factor", plugin.number(player, "%.0f", playerModeFactor),
                                    "max", playerModePerPlayer <= 0 ? "∞" : Integer.toString(playerModePerPlayer)),
                            (p, r) -> { setPlayerMode(p, key, !state(key).playerMode); combos.reopen(p, key); }));
            }
            case XP_BURNER -> {
                int capacity = XpBurner.capacity(burner, combos.effectiveLevel(combo, ComboUpgrade.DURATION));
                body.add(DialogBody.plainMessage(lang.component(player, "xp-burner.stored", "stored", XpBurner.whole(state.xp),
                        "fraction", plugin.number(player, "%.2f", state.xp), "capacity", capacity)));
                body.add(DialogBody.plainMessage(lang.component(player, "xp-burner.slots", "slots", inputStore.sizeFor(key))));
                var contents = inputStore.contents(key);
                int current = XpBurner.first(burner, contents);
                if (current >= 0) {
                    ItemStack item = contents[current];
                    double price = XpBurner.value(burner, item);
                    double progress = state.progress == null ? 0 : state.progress.applied(current, item, price);
                    double rate = state.xp >= capacity ? 0 : XpBurner.xpPerMinute(price, Math.min(item.getAmount(), item.getMaxStackSize()),
                            XpBurner.budget(burner, combos.effectiveLevel(combo, ComboUpgrade.POWER)),
                            cycleTicks(combos.effectiveLevel(combo, ComboUpgrade.COOLDOWN)));
                    body.add(DialogBody.plainMessage(lang.component(player, "xp-burner.rate", "item", item.getType().name(),
                            "percent", (int) (progress * 100 / price), "rate", plugin.number(player, "%.2f", rate))));
                }
                var refused = new LinkedHashSet<String>();
                for (ItemStack item : contents) if (!HarvesterStorage.empty(item) && XpBurner.value(burner, item) <= 0)
                    refused.add(item.getType().name());
                if (!refused.isEmpty()) body.add(DialogBody.plainMessage(lang.component(player, "xp-burner.refused", "item", String.join(", ", refused))));
                if (state.xp >= capacity) body.add(DialogBody.plainMessage(lang.component(player, "xp-burner.full")));
                buttons.add(0, new DialogButton(lang.component(player, "combo.xp-collector.dialog.take-level"), (p, r) -> takeXp(p, key, false)));
                buttons.add(1, new DialogButton(lang.component(player, "combo.xp-collector.dialog.take-all", "stored", XpBurner.whole(state.xp)),
                        (p, r) -> takeXp(p, key, true)));
                if (manage) {
                    buttons.add(0, new DialogButton(lang.component(player, "xp-burner.input-button", "used", inputStore.used(key), "slots", inputStore.sizeFor(key)),
                            lang.component(player, "xp-burner.input-tooltip"), (p, r) -> openStore(p, key, inputStore)));
                } else {
                    body.add(DialogBody.plainMessage(lang.component(player, "xp-burner.take-owner-only")));
                }
            }
            case MEGA_TORCH -> {
                int radius = torchRadius(combos.effectiveLevel(combo, ComboUpgrade.RANGE));
                body.add(DialogBody.plainMessage(lang.component(player, state.torchActive ? "mega-torch.active" : "mega-torch.inactive", "radius", radius)));
                body.add(DialogBody.plainMessage(lang.component(player, "mega-torch.note")));
                if (torchNeedsFuel) {
                    body.add(DialogBody.plainMessage(torchFuelLine(player, key, state)));
                    if (manage) buttons.add(0, fuelButton(player, key));
                }
            }
            default -> { }
        }
    }

    private int countSkipped(State state, int side) {
        int radius = (side - 1) / 2, skipped = 0;
        for (String offset : state.skip) {
            String[] parts = offset.split(",");
            try {
                if (Math.abs(Integer.parseInt(parts[0])) <= radius && Math.abs(Integer.parseInt(parts[1])) <= radius) skipped++;
            } catch (RuntimeException broken) {
                // ignored
            }
        }
        return skipped;
    }

    static int nextSide(int side, int max) {
        int next = side + 2;
        return next > max ? 1 : next;
    }

    private DialogButton fuelButton(Player player, BlockKey key) {
        Lang lang = plugin.lang();
        return new DialogButton(lang.component(player, "fuel-machines.fuel-button", "used", fuelStore.used(key), "slots", fuelStore.sizeFor(key)),
                lang.component(player, "fuel-machines.fuel-tooltip"), (p, r) -> openStore(p, key, fuelStore));
    }

    private Component fuelLine(CommandSender viewer, Combo combo, State state, int chunks) {
        Lang lang = plugin.lang();
        double perTick = FuelTank.perTick(chunks, FuelTank.efficiency(combos.effectiveLevel(combo, ComboUpgrade.POWER), efficiencyStep, efficiencyFloor),
                playerModeActive(combo, state) ? playerModeFactor : 1.0D) * FuelTank.xpPerChunkTick(xpPerChunkMinute);
        long ticks = FuelTank.ticksLeft(state.tank.left, FuelTank.stored(fuelStore.contents(combo.key), this::xpValue), perTick);
        return lang.component(viewer, "fuel-machines.fuel-line", "time", duration(viewer, ticks), "chunks", chunks,
                "burning", state.tank.burning == null || state.tank.left <= 0 ? lang.plain(viewer, "fuel-machines.nothing")
                        : TowerType.friendly(state.tank.burning),
                "used", fuelStore.used(combo.key), "slots", fuelStore.sizeFor(combo.key));
    }

    private Component torchFuelLine(CommandSender viewer, BlockKey key, State state) {
        long ticks = FuelTank.ticksLeft(state.tank.left, FuelTank.stored(fuelStore.contents(key), this::xpValue), FuelTank.xpPerChunkTick(torchXpPerMinute));
        return plugin.lang().component(viewer, "fuel-machines.fuel-line", "time", duration(viewer, ticks), "chunks", 1,
                "burning", state.tank.burning == null || state.tank.left <= 0 ? plugin.lang().plain(viewer, "fuel-machines.nothing")
                        : TowerType.friendly(state.tank.burning),
                "used", fuelStore.used(key), "slots", fuelStore.sizeFor(key));
    }

    /** "1 h 12 min", "4 min 30 s", "-" for no fuel. */
    String duration(CommandSender viewer, long ticks) {
        Lang lang = plugin.lang();
        if (ticks <= 0) return lang.plain(viewer, "fuel-machines.time-none");
        long seconds = ticks / 20L;
        long hours = seconds / 3600L, minutes = seconds % 3600L / 60L;
        if (hours > 0) return lang.plain(viewer, "fuel-machines.time-hours", "hours", hours, "minutes", minutes);
        return lang.plain(viewer, "fuel-machines.time-minutes", "minutes", minutes, "seconds", seconds % 60L);
    }

    private boolean mayUseStorage(Player player, BlockKey key) {
        Combo combo = combos.combo(key);
        if (combo == null || !player.isOnline() || !mayOpen(player, combo)) return false;
        Location at = player.getLocation();
        if (at.getWorld() == null || !key.worldId().equals(at.getWorld().getUID())) return false;
        double dx = key.x() + 0.5D - at.getX(), dy = key.y() + 0.5D - at.getY(), dz = key.z() + 0.5D - at.getZ();
        return dx * dx + dy * dy + dz * dz <= STORAGE_REACH * STORAGE_REACH
                && (combo.type != ComboType.XP_BURNER || flags(plugin).allowed(Key.XP_BURNER, player, new Location(at.getWorld(), key.x(), key.y(), key.z())));
    }

    /** Owner, admin, or a player the owner shares all warp pads with (as the harvester storage). */
    private boolean mayOpen(Player player, Combo combo) {
        return player.hasPermission("blockintegrations.combos") && HarvesterStorage.mayOpen(player.getUniqueId(),
                player.hasPermission(BlockIntegrations.ADMIN_PERMISSION), combo.owner(),
                combo.owner() == null ? Set.of() : combos.warpGuests(combo.owner()));
    }

    private void openStore(Player player, BlockKey key, HarvesterStorage store) {
        Lang lang = plugin.lang();
        Combo combo = combos.valid(key);
        if (combo == null || !combo.type.fuelMachine()) {
            lang.send(player, "combo.incomplete");
            return;
        }
        if (combo.type == ComboType.XP_BURNER && !flags(plugin).tell(Key.XP_BURNER, player, key)) return;
        if (!mayOpen(player, combo)) {
            lang.send(player, "fuel-machines.owner-only");
            return;
        }
        if (!ChatLinks.near(plugin, player, key, "chat.too-far.combo")) return;
        tasks.entity(player, () -> {
            Inventory inventory = store.inventory(key);
            if (!player.isOnline() || inventory == null || combos.valid(key) != combo) return;
            org.bukkit.inventory.InventoryView view = player.openInventory(inventory);
            if (view == null) return;
            try {
                PlatformAccess.title(view, lang.text(player, store == fuelStore ? "fuel-machines.fuel-title" : "fuel-machines.input-title"));
            } catch (RuntimeException unsupported) {
                // the title stays in the server language
            }
        });
    }

    boolean setRange(Player player, BlockKey key, int side) {
        Combo combo = combos.valid(key);
        if (combo == null || combo.type != ComboType.CHUNK_LOADER || !combos.manages(player, combo)) return false;
        State state = state(key);
        int max = allowedSide(combos.effectiveLevel(combo, ComboUpgrade.RANGE));
        state.side = Math.max(1, Math.min(max, side | 1));
        state.skip = forbiddenChunks(player, key, state.side);
        state.wanted = List.of();
        if (!state.skip.isEmpty()) plugin.lang().send(player, "chunk-loader.skipped", "count", state.skip.size());
        queueSave();
        return true;
    }

    /**
     * Chunks of the square the loader may not hold: a protected spawn/safe area it does not stand in (Core regions),
     * or (asked while the owner is here, for chunks that are loaded) a place where the build probe says the player may
     * not build, e.g. someone else's claim. Unloaded chunks are only checked against the Core regions.
     */
    private Set<String> forbiddenChunks(Player player, BlockKey key, int side) {
        Set<String> skip = new LinkedHashSet<>();
        World world = Bukkit.getWorld(key.worldId());
        if (world == null) return skip;
        MachineReach reach = new MachineReach(plugin.core().area().regions(), new Location(world, key.x() + 0.5D, key.y(), key.z() + 0.5D));
        int radius = (side - 1) / 2;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                if (dx == 0 && dz == 0) continue;
                int cx = key.chunkX() + dx, cz = key.chunkZ() + dz;
                Location middle = new Location(world, (cx << 4) + 8.5D, key.y(), (cz << 4) + 8.5D);
                boolean denied = reach.shut(middle);
                if (!denied && Places.readable(world, cx, cz) && !player.hasPermission(BlockIntegrations.ADMIN_PERMISSION))
                    denied = !BuildProbeEvent.mayBuild(player, world.getBlockAt(middle));
                if (denied) skip.add(dx + "," + dz);
            }
        }
        return skip;
    }

    boolean setPaused(Player player, BlockKey key, boolean paused) {
        Combo combo = combos.valid(key);
        if (combo == null || combo.type != ComboType.CHUNK_LOADER || !combos.manages(player, combo)) return false;
        state(key).paused = paused;
        queueSave();
        return true;
    }

    boolean setPlayerMode(Player player, BlockKey key, boolean on) {
        Lang lang = plugin.lang();
        Combo combo = combos.valid(key);
        if (combo == null || combo.type != ComboType.CHUNK_LOADER || !combos.manages(player, combo)) return false;
        State state = state(key);
        if (state.playerMode == on) return true;
        if (on) {
            if (!playerModeOn || combos.effectiveLevel(combo, ComboUpgrade.DURATION) <= 0) { lang.send(player, "feature-off"); return false; }
            boolean admin = player.hasPermission(BlockIntegrations.ADMIN_PERMISSION);
            if (!admin && playerModePerPlayer > 0 && playerModeCount(combo.owner()) >= playerModePerPlayer) {
                lang.send(player, "chunk-loader.player-mode.limit", "max", playerModePerPlayer);
                return false;
            }
            if (playerModeServerCap > 0 && playerModeCount(null) >= playerModeServerCap) {
                lang.send(player, "chunk-loader.player-mode.server-cap", "max", playerModeServerCap);
                return false;
            }
        } else {
            endPlayerMobs(key, true);
        }
        state.playerMode = on;
        queueSave();
        return true;
    }

    /** Loaders in player mode of one owner, or of everybody ({@code owner == null}). */
    int playerModeCount(UUID owner) {
        int count = 0;
        for (Combo combo : combos.fuelCombos()) {
            if (combo.type != ComboType.CHUNK_LOADER || owner != null && !owner.equals(combo.owner())) continue;
            State state = states.get(combo.key);
            if (state != null && state.playerMode) count++;
        }
        return count;
    }

    /**
     * The owner puts XP from his own bar into the loader (one level or everything that fits). There is no way back: XP
     * in a loader is only burned, or spilled as orbs when the loader is broken.
     */
    void deposit(Player player, BlockKey key, boolean all) {
        Lang lang = plugin.lang();
        Combo combo = combos.valid(key);
        if (combo == null || combo.type != ComboType.CHUNK_LOADER) { lang.send(player, "combo.incomplete"); return; }
        if (!combos.manages(player, combo)) { lang.send(player, "fuel-machines.owner-only"); return; }
        if (!ChatLinks.near(plugin, player, key, "chat.too-far.combo")) return;
        State state = state(key);
        int have = playerPoints(player);
        int progress = Math.round(player.getExp() * pointsOfLevel(player.getLevel()));
        int wanted = all ? have : Math.min(have, progress > 0 ? progress : pointsOfLevel(player.getLevel() - 1));
        int taken = state.tank.deposit(wanted, loaderCapacity(combos.effectiveLevel(combo, ComboUpgrade.COOLDOWN)));
        if (taken <= 0) { lang.send(player, have <= 0 ? "chunk-loader.deposit-none" : "chunk-loader.deposit-full"); return; }
        if (!plugin.core().player().withdrawExperience(player, taken)) {
            state.tank.left -= taken;
            lang.send(player, "chunk-loader.deposit-none");
            return;
        }
        state.tank.burning = null;
        queueSave();
        player.playSound(player.getLocation(), Sound.BLOCK_RESPAWN_ANCHOR_CHARGE, 0.4F, 1.6F);
        lang.send(player, "chunk-loader.deposited", "points", taken, "stored", plugin.number(player, "%.1f", state.tank.left));
        combos.reopen(player, key);
    }

    /** All XP points of a player (levels and progress), by the vanilla level formula. */
    static int playerPoints(Player player) {
        int level = player.getLevel();
        return totalPoints(level) + Math.round(player.getExp() * pointsOfLevel(level));
    }

    /** Points from level {@code level} to the next one (vanilla formula). */
    static int pointsOfLevel(int level) {
        if (level < 0) return 0;
        if (level >= 30) return 112 + (level - 30) * 9;
        if (level >= 15) return 37 + (level - 15) * 5;
        return 7 + level * 2;
    }

    /** Points needed to reach {@code level} from zero. */
    static int totalPoints(int level) {
        int total = 0;
        for (int l = 0; l < level; l++) total += pointsOfLevel(l);
        return total;
    }

    private void takeXp(Player player, BlockKey key, boolean all) {
        Lang lang = plugin.lang();
        Combo combo = combos.valid(key);
        if (combo != null && combo.type == ComboType.XP_BURNER && !flags(plugin).tell(Key.XP_BURNER, player, key)) return;
        if (combo == null || combo.type != ComboType.XP_BURNER) { lang.send(player, "combo.incomplete"); return; }
        if (!combos.manages(player, combo)) { lang.send(player, "xp-burner.take-owner-only"); return; }
        if (!ChatLinks.near(plugin, player, key, "chat.too-far.combo")) return;
        State state = state(key);
        int stored = XpBurner.whole(state.xp);
        if (stored == 0) {
            lang.send(player, "xp-burner.nothing-to-take", "fraction", plugin.number(player, "%.2f", state.xp));
            return;
        }
        int wanted = all ? stored : XpCollector.pointsToNextLevel(player.getExpToLevel(), player.getExp());
        int payout = Math.min(stored, wanted);
        plugin.core().player().giveExperience(player, payout);
        state.xp = Math.max(0, state.xp - payout);
        queueSave();
        player.playSound(player.getLocation(), "minecraft:entity.player.levelup", 0.5F, 1.4F);
        lang.send(player, "combo.xp-collector.taken", "points", payout, "left", XpBurner.whole(state.xp));
        combos.reopen(player, key);
    }

    // ---------------------------------------------------------------------------------------------
    // dashboard, guide, radius preview

    /** Dashboard state of a complete fuel machine, or null for "ready". */
    String dashboardState(Combo combo) {
        State state = states.get(combo.key);
        return switch (combo.type) {
            case CHUNK_LOADER -> state == null || "fuel".equals(state.status) ? "fuel" : state.paused ? "paused" : null;
            case XP_BURNER -> state != null && "full".equals(state.status) ? "output" : null;
            case MEGA_TORCH -> torchNeedsFuel && (state == null || !state.torchActive) ? "fuel" : null;
            default -> null;
        };
    }

    List<Component> dashboardLines(CommandSender viewer, Combo combo) {
        Lang lang = plugin.lang();
        State state = states.get(combo.key);
        if (state == null) return List.of();
        return switch (combo.type) {
            case CHUNK_LOADER -> List.of(lang.component(viewer, "chunk-loader.status." + state.status, "held", tickets.chunks(combo.key).size(),
                    "wanted", state.side * state.side), fuelLine(viewer, combo, state, Math.max(1, tickets.chunks(combo.key).size())));
            case XP_BURNER -> List.of(lang.component(viewer, "xp-burner.stored", "stored", XpBurner.whole(state.xp),
                    "fraction", plugin.number(viewer, "%.2f", state.xp),
                    "capacity", XpBurner.capacity(burner, combos.effectiveLevel(combo, ComboUpgrade.DURATION))));
            case MEGA_TORCH -> List.of(lang.component(viewer, state.torchActive ? "mega-torch.active" : "mega-torch.inactive",
                    "radius", torchRadius(combos.effectiveLevel(combo, ComboUpgrade.RANGE))));
            default -> List.of();
        };
    }

    /** Guide notes with this server's numbers. */
    String guideNote(String language, ComboType type) {
        Lang lang = plugin.lang();
        return switch (type) {
            case CHUNK_LOADER -> lang.plain(language, "combo.guide.chunk-loader", "max", loaderMaxPerPlayer <= 0 ? "∞" : Integer.toString(loaderMaxPerPlayer),
                    "side", loaderMaxSide);
            case XP_BURNER -> lang.plain(language, "combo.guide.xp-burner");
            case MEGA_TORCH -> lang.plain(language, torchNeedsFuel ? "combo.guide.mega-torch-fuel" : "combo.guide.mega-torch",
                    "radius", torchBaseRadius, "max", torchMaxRadius);
            default -> null;
        };
    }

    int torchRadiusOf(Combo combo) {
        return torchRadius(combos.effectiveLevel(combo, ComboUpgrade.RANGE));
    }

    /** {@code /bi status} line. */
    Component statusLine(CommandSender viewer) {
        return plugin.lang().component(viewer, "fuel-machines.status", "chunks", tickets.heldChunks(), "cap", tickets.cap(),
                "pending", tickets.pendingTickets(), "torches", torches.size(), "blocked", torchBlocked, "spawned", playerModeSpawned);
    }

    // ---------------------------------------------------------------------------------------------
    // file

    private HarvesterStorage.Codec codec() {
        var encoder = plugin.core().data().dataEncoder();
        return new HarvesterStorage.Codec() {
            @Override public String encode(ItemStack item) { return encoder.encodeItem(item); }
            @Override public ItemStack decode(String text) { return encoder.decodeItem(text); }
        };
    }

    private void load() {
        load(file.load());
    }

    private void load(FileState loaded) {
        states.clear();
        Set<BlockKey> known = new HashSet<>();
        for (Combo combo : combos.fuelCombos()) known.add(combo.key);
        for (Map.Entry<String, Record> entry : loaded.machines().entrySet()) {
            try {
                BlockKey key = BlockKey.parse(entry.getKey());
                Record record = entry.getValue();
                if (record == null) continue;
                State state = state(key);
                state.tank.left = record.storedXp() == null ? 0.0D : Math.max(0.0D, record.storedXp());
                state.tank.burning = record.burning() == null ? null : Material.getMaterial(record.burning());
                state.side = record.side() == null ? 1 : Math.max(1, record.side() | 1);
                state.paused = Boolean.TRUE.equals(record.paused());
                state.playerMode = Boolean.TRUE.equals(record.playerMode());
                state.xp = record.xp() == null ? 0.0D : Math.max(0.0D, record.xp());
                state.progress = record.progress();
                if (record.skip() != null) state.skip = new LinkedHashSet<>(record.skip());
            } catch (RuntimeException broken) {
                DebugMessages.mid("[BlockIntegrations/FuelMachines] Invalid entry in fuel-machines.json: " + entry.getKey());
            }
        }
        int orphans = fuelStore.load(new HarvesterStorage.State(loaded.fuel()), codec(), known)
                + inputStore.load(new HarvesterStorage.State(loaded.input()), codec(), known);
        if (orphans > 0) plugin.getLogger().warning(orphans + " item stack(s) in fuel-machines.json belong to machines that no longer exist; they are left out.");
    }

    private FileState snapshot() {
        Map<String, Record> machines = new java.util.TreeMap<>();
        for (Combo combo : combos.fuelCombos()) {
            State state = states.get(combo.key);
            if (state == null) continue;
            machines.put(combo.key.serialize(), new Record(state.tank.left > 0 ? state.tank.left : null,
                    state.tank.burning == null || state.tank.left <= 0 ? null : state.tank.burning.name(),
                    state.side > 1 ? state.side : null, state.paused ? Boolean.TRUE : null, state.playerMode ? Boolean.TRUE : null,
                    state.xp > 0 ? state.xp : null, state.skip.isEmpty() ? null : List.copyOf(state.skip), state.progress));
        }
        return new FileState(machines, fuelStore.snapshot(codec()).storage(), inputStore.snapshot(codec()).storage());
    }

    private void queueSave() {
        if (!plugin.isEnabled() || !saveQueued.compareAndSet(false, true)) return;
        tasks.later(40L, () -> {
            saveQueued.set(false);
            FileState state = snapshot();
            long mine = ++revision;
            tasks.async(() -> write(mine, state));
        });
    }

    private void write(FileState state) {
        write(++revision, state);
    }

    private synchronized void write(long mine, FileState state) {
        if (mine <= written) return;
        written = mine;
        file.save(state);
    }

    void registerDiagnostics() {
        file.registerDiagnostics(plugin.core().admin().diagnostics(), plugin.host());
    }

    // ---------------------------------------------------------------------------------------------
    // debug hook (FuelMachinesDebug, only with -Dblockintegrations.fuelDebug=true)

    ChunkTickets tickets() { return tickets; }
    TorchIndex torches() { return torches; }
    State stateOf(BlockKey key) { return states.get(key); }
    State stateFor(BlockKey key) { return state(key); }
    HarvesterStorage fuelStore() { return fuelStore; }
    HarvesterStorage inputStore() { return inputStore; }
    XpBurner.Settings burnerSettings() { return burner; }
    void saveNow() { write(snapshot()); }
    String counters() {
        return "torchBlocked=" + torchBlocked + " playerModeSpawned=" + playerModeSpawned + " playerModePasses=" + playerModePasses
                + " playerModeMillis=" + String.format(java.util.Locale.ROOT, "%.3f", playerModeNanos / 1e6) + " hopperFeeds=" + hopperFeeds
                + " torchSkips=" + playerModeTorchSkips + " lastSpawns=" + lastSpawns;
    }
}
