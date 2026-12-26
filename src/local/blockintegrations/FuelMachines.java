package local.blockintegrations;

import local.blockintegrations.PluginFlags.Key;
import static local.blockintegrations.BlockIntegrations.flags;

import Vystorm.vystorm_core.compat.dialog.DialogBody;
import Vystorm.vystorm_core.compat.dialog.DialogButton;
import Vystorm.vystorm_core.schedule.TaskGroup;

import java.io.File;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

/**
 * The fuel machines of 2.51.0: the chunk loader (respawn anchor on crying obsidian), the XP burner (grindstone on a
 * lapis block) and the mega torch (lantern on a diamond block). The combos themselves (owner, upgrades, recognition)
 * live in {@link ComboManager}; this class keeps what they hold and do: the fuel and input inventories, the burning
 * fuel, the chunk tickets, the stored XP of the burners and the torch areas. Everything is saved in its own file
 * {@code fuel-machines.json}, so an older version that does not know these machines never rewrites it.
 */
final class FuelMachines implements Listener {
    /** Internal part of this class, see {@link FuelSettings}; made on first use (stateless, a second copy from a race does no harm). */
    private FuelSettings settingsPart;
    FuelSettings settings() { FuelSettings h = settingsPart; if (h == null) settingsPart = h = new FuelSettings(this); return h; }
    /** Internal part of this class, see {@link FuelSaves}; made on first use (stateless, a second copy from a race does no harm). */
    private FuelSaves savesPart;
    FuelSaves saves() { FuelSaves h = savesPart; if (h == null) savesPart = h = new FuelSaves(this); return h; }
    /** Internal part of this class, see {@link FuelMenus}; made on first use (stateless, a second copy from a race does no harm). */
    private FuelMenus menusPart;
    FuelMenus menus() { FuelMenus h = menusPart; if (h == null) menusPart = h = new FuelMenus(this); return h; }
    /** Internal part of this class, see {@link FuelListener}; made on first use (stateless, a second copy from a race does no harm). */
    private FuelListener listenerPart;
    FuelListener listener() { FuelListener h = listenerPart; if (h == null) listenerPart = h = new FuelListener(this); return h; }
    /** Internal part of this class, see {@link FuelTicks}; made on first use (stateless, a second copy from a race does no harm). */
    private FuelTicks ticksPart;
    FuelTicks ticks() { FuelTicks h = ticksPart; if (h == null) ticksPart = h = new FuelTicks(this); return h; }
    // Same entries as before the split, kept so callers that look them up by name still find them.
    private void loaderSecond(Combo combo) { ticks().loaderSecond(combo); }
    private TorchIndex.Area torchSecond(Combo combo) { return ticks().torchSecond(combo); }
    private void hopperPass() { ticks().hopperPass(); }
    private void load() { saves().load(); }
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
    static final BlockFace[] FEED_FACES = {BlockFace.UP, BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST};

    final BlockIntegrations plugin;
    final ComboManager combos;
    final TaskGroup tasks;
    final StateFile<FileState> file;
    final HarvesterStorage fuelStore;
    final HarvesterStorage inputStore;
    final Map<BlockKey, State> states = new java.util.concurrent.ConcurrentHashMap<>();
    /** Mega torch areas as each torch's last check found them (Folia: the checks run on the torches' own threads). */
    final Map<BlockKey, TorchIndex.Area> torchAreas = new java.util.concurrent.ConcurrentHashMap<>();
    /** Guards {@link #lastAreas} and the index rebuild, which torch checks on several threads may start (Folia). */
    final Object torchLock = new Object();
    /** Folia: each machine's work runs on the thread of its chunk (inline on Paper, as before). */
    final Places places;
    final ChunkTickets tickets;
    final TorchIndex torches = new TorchIndex();
    final NamespacedKey spawnedTag;
    final Random random = new Random();
    volatile List<TorchIndex.Area> lastAreas = List.of();
    final java.util.concurrent.atomic.AtomicBoolean saveQueued = new java.util.concurrent.atomic.AtomicBoolean();
    long revision, written;

    // settings
    /** XP per chunk and minute (chunk loader) and per minute (mega torch with needs-fuel); fuel items are worth their XP-burner value. */
    double xpPerChunkMinute, torchXpPerMinute;
    int loaderBaseCapacity, loaderCapacityPerLevel;
    boolean loaderOn, playerModeOn, burnerOn, torchOn;
    int loaderMaxPerPlayer, loaderMaxSide, ticketsPerTick;
    double efficiencyStep, efficiencyFloor;
    boolean loaderParticles;
    double playerModeFactor;
    int playerModeUnlockCost, playerModePerPlayer, playerModeServerCap, playerModeMobsPerChunk, playerModeMaxMobs,
            playerModeAttempts, playerModeSpawnsPerPass;
    long playerModeInterval;
    Map<World.Environment, List<LoaderSpawns.Weighted>> playerModeMobs = Map.of();
    XpBurner.Settings burner;
    boolean burnerParticles;
    long burnerTick;
    int torchBaseRadius, torchRadiusPerLevel, torchMaxRadius, torchMaxPerPlayer;
    boolean torchNeedsFuel, torchAnimals;
    Set<String> torchReasons = TorchIndex.DEFAULT_REASONS;

    // counters for /bi status and the debug dump
    volatile long torchBlocked, playerModeSpawned, playerModePasses, playerModeNanos, hopperFeeds, playerModeTorchSkips;
    /** Where the last player-mode mobs were spawned (debug dump). */
    final java.util.concurrent.ConcurrentLinkedDeque<String> lastSpawns = new java.util.concurrent.ConcurrentLinkedDeque<>();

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
        this.fuelStore = new HarvesterStorage(inventories, menus()::mayUseStorage, this::queueSave, 9);
        this.inputStore = new HarvesterStorage(inventories, menus()::mayUseStorage, this::queueSave, 9);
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
        settings().loadSettings();
        saves().load();
        plugin.getServer().getPluginManager().registerEvents(this, plugin.host());
        // a gameplay rule of this plugin on an allowed click: a loader's anchor is never charged (ADJUST)
        plugin.core().priority().stages().handle(plugin.host(), org.bukkit.event.player.PlayerInteractEvent.class,
                Vystorm.vystorm_core._coreMethods.eventRegulator.EventStage.ADJUST, this::onAnchorUse);
        // a broken diamond block or cauldron of a mega torch switches it off at once (OBSERVE: only after it really broke)
        plugin.core().priority().stages().handle(plugin.host(), org.bukkit.event.block.BlockBreakEvent.class,
                Vystorm.vystorm_core._coreMethods.eventRegulator.EventStage.OBSERVE, this::onTorchPartBreak);
        listener().registerPreSpawn();
        tasks.timer(1L, 1L, () -> tickets.tick(ticketsPerTick));
        tasks.timer(40L, 20L, ticks()::everySecond);
        tasks.timer(45L, 1L, ticks()::burnerPass);
        tasks.timer(50L, ComboManager.HOPPER_PERIOD_TICKS, ticks()::hopperPass);
        tasks.timer(60L, 40L, ticks()::effects);
        tasks.timer(80L, 1L, ticks()::playerModeTick);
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
            HarvesterStorage.validate(new HarvesterStorage.State(state.fuel()), saves().codec(), known);
            HarvesterStorage.validate(new HarvesterStorage.State(state.input()), saves().codec(), known);
            saves().load(state);
        });
    }

    void reload() {
        fuelStore.closeAll();
        inputStore.closeAll();
        settings().loadSettings();
        for (State state : states.values()) state.wanted = List.of();
    }

    void shutdown() {
        fuelStore.closeAll();
        inputStore.closeAll();
        // player-mode mobs keep their mark: the loader picks them up again after the restart
        tickets.releaseAll();
        write(saves().snapshot());
    }

    static double bounded(double value, double min, double max) {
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

    String upgradeValue(String language, ComboType type, ComboUpgrade upgrade, int level) { return menus().upgradeValue(language, type, upgrade, level); }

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

    State state(BlockKey key) {
        return states.computeIfAbsent(key, k -> new State());
    }

    // ---------------------------------------------------------------------------------------------
    // the passes

    double xpValue(ItemStack item) { return ticks().xpValue(item); }
    int loaderCapacity(int level) { return ticks().loaderCapacity(level); }
    boolean playerModeActive(Combo combo, State state) { return ticks().playerModeActive(combo, state); }

    // ---------------------------------------------------------------------------------------------
    // player mode

    long playerModeClock;

    boolean protectedArea(Location at) { return listener().protectedArea(at); }
    int hostilesIn(World world, List<ChunkTickets.ChunkRef> chunks) { return listener().hostilesIn(world, chunks); }
    void endPlayerMobs(BlockKey loader, boolean loadedOnly) { listener().endPlayerMobs(loader, loadedOnly); }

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
                listener().release(entity, null);
                continue;
            }
            Combo combo = combos.combo(key);
            State state = states.get(key);
            if (combo == null || state == null || !playerModeActive(combo, state) || !tickets.holds(key)) listener().release(entity, null);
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

    boolean blocksSpawn(Location at, String reason, EntityType type) { return listener().blocksSpawn(at, reason, type); }
    TorchIndex.Area coveringTorch(Location at) { return listener().coveringTorch(at); }

    // ---------------------------------------------------------------------------------------------
    // safety: a chunk loader's anchor never holds a charge, a mega torch never sits on a beacon pyramid

    /** Why this block cannot become a fuel machine now (a language key), or null. */
    static String formingProblem(ComboType type, Block control) {
        if (type == ComboType.CHUNK_LOADER && FuelListener.charged(control)) return "chunk-loader.charged";
        return null;
    }

    boolean refuseForming(Player player, ComboType type, Block control) { return listener().refuseForming(player, type, control); }
    void onAnchorUse(org.bukkit.event.player.PlayerInteractEvent event) { listener().onAnchorUse(event); }

    // ---- mega torch: lava cauldron on two diamond blocks (owner decision)

    /**
     * Only the owner, an admin or a player who may build there changes the lava of a mega torch (bucket in or out,
     * water or powder snow instead of lava); everybody else is refused. Dispensers and dripping lava are not players and
     * are not stopped: a torch emptied that way simply stops until lava is back.
     */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onCauldronChange(org.bukkit.event.block.CauldronLevelChangeEvent event) {
        Block block = event.getBlock();
        Combo torch = listener().torchAt(block);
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
                || plugin.core().priority().probe().mayPlace(player, block, block.getType());
    }

    /** After the change: an existing torch follows its lava at once; a player who pours lava on two diamond blocks builds one. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCauldronChanged(org.bukkit.event.block.CauldronLevelChangeEvent event) {
        Block block = event.getBlock();
        Combo torch = listener().torchAt(block);
        boolean known = torch != null;
        Player player = event.getEntity() instanceof Player p ? p : null;
        // no more lava: off in this same moment, not one tick later
        if (known && event.getNewState().getType() != Material.LAVA_CAULDRON) listener().switchOff(torch);
        if (!known && (player == null || event.getNewState().getType() != Material.LAVA_CAULDRON)) return;
        tasks.region(block.getLocation(), () -> {
            if (!known && player.isOnline() && ComboType.MEGA_TORCH.matches(block)) combos.playerFormed(player, block);
            refreshTorches();
        });
    }

    void onTorchPartBreak(org.bukkit.event.block.BlockBreakEvent event) { listener().onTorchPartBreak(event); }
    void refreshTorches() { listener().refreshTorches(); }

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

    void removed(Combo combo, Block control) { listener().removed(combo, control); }

    // ---------------------------------------------------------------------------------------------
    // menus (added to the combo menu of ComboManager)

    void addMenu(Player player, Combo combo, List<DialogBody> body, List<DialogButton> buttons) { menus().addMenu(player, combo, body, buttons); }
    int countSkipped(State state, int side) { return menus().countSkipped(state, side); }
    Component fuelLine(CommandSender viewer, Combo combo, State state, int chunks) { return menus().fuelLine(viewer, combo, state, chunks); }
    String duration(CommandSender viewer, long ticks) { return menus().duration(viewer, ticks); }
    boolean setRange(Player player, BlockKey key, int side) { return menus().setRange(player, key, side); }
    boolean setPaused(Player player, BlockKey key, boolean paused) { return menus().setPaused(player, key, paused); }
    boolean setPlayerMode(Player player, BlockKey key, boolean on) { return menus().setPlayerMode(player, key, on); }
    int playerModeCount(UUID owner) { return menus().playerModeCount(owner); }
    void deposit(Player player, BlockKey key, boolean all) { menus().deposit(player, key, all); }

    // ---------------------------------------------------------------------------------------------
    // dashboard, guide, radius preview

    String dashboardState(Combo combo) { return menus().dashboardState(combo); }
    List<Component> dashboardLines(CommandSender viewer, Combo combo) { return menus().dashboardLines(viewer, combo); }
    String guideNote(String language, ComboType type) { return menus().guideNote(language, type); }
    int torchRadiusOf(Combo combo) { return menus().torchRadiusOf(combo); }
    Component statusLine(CommandSender viewer) { return menus().statusLine(viewer); }

    // ---------------------------------------------------------------------------------------------
    // file

    void queueSave() { saves().queueSave(); }

    void write(FileState state) {
        write(++revision, state);
    }

    synchronized void write(long mine, FileState state) {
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
    void saveNow() { write(saves().snapshot()); }
    String counters() {
        return "torchBlocked=" + torchBlocked + " playerModeSpawned=" + playerModeSpawned + " playerModePasses=" + playerModePasses
                + " playerModeMillis=" + String.format(java.util.Locale.ROOT, "%.3f", playerModeNanos / 1e6) + " hopperFeeds=" + hopperFeeds
                + " torchSkips=" + playerModeTorchSkips + " lastSpawns=" + lastSpawns;
    }

    /** All XP points of a player (levels and progress), by the vanilla level formula. */
    static int playerPoints(Player player) {
        int level = player.getLevel();
        return XpPoints.totalPoints(level) + Math.round(player.getExp() * XpPoints.pointsOfLevel(level));
    }
}
