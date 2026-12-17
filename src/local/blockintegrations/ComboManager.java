package local.blockintegrations;

import local.blockintegrations.PluginFlags.Key;
import static local.blockintegrations.BlockIntegrations.flags;

import Vystorm.vystorm_core.schedule.TaskGroup;

import Vystorm.vystorm_core._parsersDebuggerEtc.debugger.DebugMessages;

import java.io.File;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.block.BlockPhysicsEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;
import net.kyori.adventure.text.Component;

final class ComboManager implements Listener {
    /** Internal part of this class, see {@link ComboRecognition}; made on first use (stateless, a second copy from a race does no harm). */
    private ComboRecognition recognitionPart;
    ComboRecognition recognition() { ComboRecognition h = recognitionPart; if (h == null) recognitionPart = h = new ComboRecognition(this); return h; }
    /** Internal part of this class, see {@link ComboUpgrades}; made on first use (stateless, a second copy from a race does no harm). */
    private ComboUpgrades upgradesPart;
    ComboUpgrades upgrades() { ComboUpgrades h = upgradesPart; if (h == null) upgradesPart = h = new ComboUpgrades(this); return h; }
    /** Internal part of this class, see {@link ComboSettings}; made on first use (stateless, a second copy from a race does no harm). */
    private ComboSettings settingsPart;
    ComboSettings settings() { ComboSettings h = settingsPart; if (h == null) settingsPart = h = new ComboSettings(this); return h; }
    /** Internal part of this class, see {@link ComboListener}; made on first use (stateless, a second copy from a race does no harm). */
    private ComboListener listenerPart;
    ComboListener listener() { ComboListener h = listenerPart; if (h == null) listenerPart = h = new ComboListener(this); return h; }
    /** Internal part of this class, see {@link ComboMenus}; made on first use (stateless, a second copy from a race does no harm). */
    private ComboMenus menusPart;
    ComboMenus menus() { ComboMenus h = menusPart; if (h == null) menusPart = h = new ComboMenus(this); return h; }
    /** Internal part of this class, see {@link ComboWeb}; made on first use (stateless, a second copy from a race does no harm). */
    private ComboWeb webPart;
    ComboWeb web() { ComboWeb h = webPart; if (h == null) webPart = h = new ComboWeb(this); return h; }
    /** Internal part of this class, see {@link ComboSaves}; made on first use (stateless, a second copy from a race does no harm). */
    private ComboSaves savesPart;
    ComboSaves saves() { ComboSaves h = savesPart; if (h == null) savesPart = h = new ComboSaves(this); return h; }
    /** Internal part of this class, see {@link ComboTicks}; made on first use (stateless, a second copy from a race does no harm). */
    private ComboTicks ticksPart;
    ComboTicks ticks() { ComboTicks h = ticksPart; if (h == null) ticksPart = h = new ComboTicks(this); return h; }
    /** Internal part of this class, see {@link ComboStorage}; made on first use (stateless, a second copy from a race does no harm). */
    private ComboStorage harvesterStorePart;
    ComboStorage harvesterStore() { ComboStorage h = harvesterStorePart; if (h == null) harvesterStorePart = h = new ComboStorage(this); return h; }
    /** Internal part of this class, see {@link ComboWarps}; made on first use (stateless, a second copy from a race does no harm). */
    private ComboWarps warpsPart;
    ComboWarps warps() { ComboWarps h = warpsPart; if (h == null) warpsPart = h = new ComboWarps(this); return h; }
    // Same entries as before the split, kept so callers that look them up by name still find them.
    private void loadSettings() { settings().loadSettings(); }
    private void openWarpDialog(Player player, Combo source, int requestedPage) { warps().openWarpDialog(player, source, requestedPage); }
    private void openSharePage(Player player, BlockKey key, int requestedPage) { warps().openSharePage(player, key, requestedPage); }
    private void openPublicConfirm(Player player, BlockKey key, boolean makePublic) { warps().openPublicConfirm(player, key, makePublic); }
    private Block findHealingAura(Player player) { return ticks().findHealingAura(player); }
    private long harvestCrops() { return ticks().harvestCrops(); }
    private void collectXp() { ticks().collectXp(); }
    private void loadCombos() { saves().loadCombos(); }
    void registerStorageDiagnostics() {
        store.registerDiagnostics(plugin.core().admin().diagnostics(), plugin.host());
        fuelMachines.registerDiagnostics();
    }

    final BlockIntegrations plugin;
    /** {@code combos.json} as Core VersionedStore (atomic writes, schema envelope). */
    final StateFile<CombosState> store;
    final Map<BlockKey, Combo> combos = new java.util.concurrent.ConcurrentHashMap<>();
    final Map<ComboUpgrade, List<Integer>> upgradeCosts =
            new EnumMap<>(ComboUpgrade.class);
    final Map<ComboType, Double> powerPerLevel = new EnumMap<>(ComboType.class);
    final Map<UUID, Long> lastDamageTick = new java.util.concurrent.ConcurrentHashMap<>();
    final Map<UUID, Long> lastHealTick = new java.util.concurrent.ConcurrentHashMap<>();

    /** combos.enabled: the upgrade menus and the effect of bought upgrades (stored levels stay). */
    boolean enabled;
    /** blocks.enabled: combos are recognised, tracked and keep their levels on the item when broken. */
    boolean tracking = true;
    boolean healEnabled = true;
    boolean harvesterEnabled = true;
    /** combos.guard.enabled (2.56.0). */
    boolean guardEnabled = true;
    int maximumLevel;
    int rangeBlocksPerLevel;
    int durationTicksPerLevel;
    double cooldownReductionPerLevel;
    long minimumCooldownTicks;
    double healAmount;
    int healAuraRadius;
    long healPulseCooldownTicks;
    long healDamageCooldownTicks;
    int healMinimumDistance;
    long healTaskPeriodTicks;
    boolean healParticles;
    boolean healSound;
    /** Core task group of this manager (heal aura, deferred block checks, batched saves); closed on shutdown. */
    final TaskGroup tasks;
    BukkitTask healTask;
    BukkitTask harvestTask;
    final Map<BlockKey, Long> nextHarvest = new java.util.concurrent.ConcurrentHashMap<>();
    final java.util.concurrent.atomic.AtomicBoolean saveQueued = new java.util.concurrent.atomic.AtomicBoolean();
    /** Folia: each machine's work runs on the thread of its chunk (inline on Paper, as before). */
    final Places places;
    BukkitTask xpTask;
    /** Places where players recently died and dropped XP: collectors leave those orbs alone. */
    final DeathOrbGuard deathOrbs = new DeathOrbGuard();
    /** XP collectors change often: their saves are batched with a delay. */
    final java.util.concurrent.atomic.AtomicBoolean xpSaveQueued = new java.util.concurrent.atomic.AtomicBoolean();
    /** Warp pad guests per owner: who may travel on that owner's pads. */
    final Map<UUID, java.util.Set<UUID>> warpGuests = new java.util.concurrent.ConcurrentHashMap<>();
    /** Server tick from which a player may warp again / sneak-open the travel dialog again. */
    final Map<UUID, Long> nextWarp = new java.util.concurrent.ConcurrentHashMap<>();
    private final Map<UUID, Long> nextWarpPrompt = new java.util.concurrent.ConcurrentHashMap<>();
    boolean warpPadsEnabled;
    int warpBaseDistance;
    int warpDistancePerLevel;
    int warpMaxPerPlayer;
    /** combos.warp-pad.public.enabled (2.46.0); off ignores stored public flags. */
    boolean warpPublicOn;
    /** Public pads per player, -1 = no cap (admins are exempt). */
    int warpPublicPerPlayer;
    boolean warpParticles;
    boolean xpCollectorsEnabled;
    int xpBaseCapacity;
    int xpCapacityPerLevel;
    double xpPlayerSafeRadius;
    boolean xpParticles;

    /** The harvesters' own inventories (2.49.0) and their file {@code harvester-storage.json}. */
    final HarvesterStorage storage;
    final StateFile<HarvesterStorage.State> storageFile;
    final java.util.concurrent.atomic.AtomicBoolean storageSaveQueued = new java.util.concurrent.atomic.AtomicBoolean();
    long storageRevision, storageWritten;
    BukkitTask drainTask;
    /** Rotating start of the hopper pass, so a long list is served fairly within its per-run bound. */
    int drainCursor;
    /** Hopper steps of harvester storages since start (for /bi status). */
    final java.util.concurrent.atomic.AtomicLong hopperMoves = new java.util.concurrent.atomic.AtomicLong();
    /** Automatic item vacuums (2.49.0). */
    final VacuumAutomation automation;

    ComboManager(BlockIntegrations plugin) {
        this.plugin = plugin;
        this.tasks = plugin.core().tasks().of(plugin.host(), "BlockIntegrations/ComboManager");
        this.places = new Places(tasks);
        this.store = new StateFile<>(new File(plugin.getDataFolder(), "combos.json").toPath(), "BlockIntegrations/ComboManager",
                CombosState.class, STATE_SCHEMA, Map.of(), CombosState::empty, plugin.core().data().files());
        this.storageFile = new StateFile<>(new File(plugin.getDataFolder(), "harvester-storage.json").toPath(), "BlockIntegrations/ComboManager",
                HarvesterStorage.State.class, HarvesterStorage.STATE_SCHEMA, Map.of(), HarvesterStorage.State::empty, plugin.core().data().files());
        this.storage = new HarvesterStorage(new HarvesterStorage.Inventories() {
            @Override public org.bukkit.inventory.Inventory create(org.bukkit.inventory.InventoryHolder holder, int size, String title,
                    Vystorm.vystorm_core._uiMethods.autoGui.GuiCallbacks callbacks) {
                return plugin.core().gui().createInventory(plugin.host(), holder, null, size, title, callbacks);
            }

            @Override public void release(org.bukkit.inventory.Inventory inventory) {
                plugin.core().gui().releaseInventory(inventory);
            }
        }, harvesterStore()::mayUseStorage, harvesterStore()::queueStorageSave, HarvesterStorage.DEFAULT_SLOTS);
        this.automation = new VacuumAutomation(plugin, this);
        this.fuelMachines = new FuelMachines(plugin, this, tasks);
        this.liftGripper = new LiftGripper(plugin, this, tasks);
    }

    /** Chain lift for items and mob gripper (2.51.0). */
    final LiftGripper liftGripper;

    LiftGripper liftGripper() {
        return liftGripper;
    }

    List<Combo> newCombos() {
        List<Combo> out = new ArrayList<>();
        for (Combo combo : combos.values()) if (combo.type.liftOrGripper()) out.add(combo);
        return out;
    }

    /** Chunk loader, XP burner and mega torch (2.51.0). */
    final FuelMachines fuelMachines;

    FuelMachines fuelMachines() {
        return fuelMachines;
    }

    /**
     * The other shared events go through Core's stages too: the sneak click on a combination is the feature acting on
     * an allowed click (ACT); damage and death are only noted (OBSERVE). None of the handlers sees a cancelled event.
     */
    void handleSharedEvents(Vystorm.vystorm_core._coreMethods.eventRegulator.EventStages stages) {
        stages.handle(plugin.host(), PlayerInteractEvent.class, Vystorm.vystorm_core._coreMethods.eventRegulator.EventStage.ACT, this::onComboInteract);
        stages.handle(plugin.host(), EntityDamageEvent.class, Vystorm.vystorm_core._coreMethods.eventRegulator.EventStage.OBSERVE, this::onPlayerDamaged);
        stages.handle(plugin.host(), org.bukkit.event.entity.PlayerDeathEvent.class, Vystorm.vystorm_core._coreMethods.eventRegulator.EventStage.OBSERVE, this::onPlayerDeath);
    }
    void start() {
        settings().loadSettings();
        saves().loadCombos();
        harvesterStore().loadStorage();
        plugin.getServer().getPluginManager().registerEvents(this, plugin.host());
        handleBlockEvents(plugin.core().priority().stages());
        handleSharedEvents(plugin.core().priority().stages());
        ticks().startHealTask();
        ticks().startHarvestTask();
        ticks().startXpTask();
        automation.start(tasks);
        fuelMachines.start();
        liftGripper.start();
    }

    void shutdown() {
        tasks.close();
        fuelMachines.shutdown();
        liftGripper.shutdown();
        healTask = null;
        // viewers are closed first, so nothing they hold on the cursor is counted twice; then written at once
        storage.closeAll();
        harvesterStore().saveStorage(false);
        saveCombos();
    }

    synchronized void recoverStorage(List<String> results) {
        store.recover(results, () -> combos.isEmpty() && warpGuests.isEmpty(), state -> {
            state.warpAccess().forEach((owner, guests) -> { UUID.fromString(owner); guests.forEach(UUID::fromString); });
            state.combos().forEach((key, record) -> {
                BlockKey.parse(key);
                if (ComboType.byConfigKey(record.type()) == null) throw new IllegalArgumentException("unknown combo");
                if (record.owner() != null && !record.owner().isBlank()) UUID.fromString(record.owner());
                if (record.guests() != null) record.guests().forEach(UUID::fromString);
            });
            saves().loadCombos(state);
        });
        if (storageFile.readOnly()) {
            storageWritten = storageRevision;
            storageFile.recover(results, () -> !store.readOnly() && storage.keysWithItems().isEmpty(), state -> {
                HarvesterStorage.validate(state, harvesterStore().codec(), combos.values().stream().filter(c -> c.type == ComboType.HARVESTER)
                        .map(c -> c.key).collect(java.util.stream.Collectors.toSet()));
                harvesterStore().loadStorage(state);
            });
        }
        fuelMachines.recoverStorage(results);
    }

    void reloadSettings() {
        // a new storage size applies to inventories created from now on: the open ones are closed and kept as stored
        storage.closeAll();
        settings().loadSettings();
        validateLoadedCombos();
        ticks().startHealTask();
        ticks().startHarvestTask();
        ticks().startXpTask();
        automation.reload(tasks);
        fuelMachines.reload();
        liftGripper.reload();
    }

    /** Warp pads and XP collectors are not registered while their switch is off (as before 2.44.0). */
    boolean typeEnabled(ComboType type) {
        return switch (type) {
            case WARP_PAD -> warpPadsEnabled;
            case XP_COLLECTOR -> xpCollectorsEnabled;
            default -> true;
        };
    }

    /** The feature switch of a combo type (each combo has its own since 2.44.0). */
    boolean featureOn(ComboType type) {
        return switch (type) {
            case SORTER -> BlockIntegrations.enabled(plugin, Feature.SORTER);
            case VACUUM -> BlockIntegrations.enabled(plugin, Feature.VACUUM);
            case LAUNCHER -> BlockIntegrations.enabled(plugin, Feature.LAUNCHER);
            case BOOSTER -> BlockIntegrations.enabled(plugin, Feature.BOOSTER);
            case FLOAT_LAUNCHER -> BlockIntegrations.enabled(plugin, Feature.FLOAT_LIFT);
            case HEAL -> healEnabled;
            case HARVESTER -> harvesterEnabled;
            case WARP_PAD -> warpPadsEnabled;
            case XP_COLLECTOR -> xpCollectorsEnabled;
            case CHUNK_LOADER, XP_BURNER, MEGA_TORCH -> fuelMachines.featureOn(type);
            case ITEM_LIFT, MOB_GRIPPER -> liftGripper.featureOn(type);
        };
    }

    /** Combos whose menu holds more than upgrades (profiles, rename, stored XP): it opens without combos.enabled too. */
    static boolean ownMenu(ComboType type) {
        return type == ComboType.HARVESTER || type == ComboType.WARP_PAD || type == ComboType.XP_COLLECTOR || type.fuelMachine() || type == ComboType.ITEM_LIFT;
    }

    int maxLevel(ComboType type, ComboUpgrade upgrade) { return upgrades().maxLevel(type, upgrade); }
    int upgradeCost(ComboType type, ComboUpgrade upgrade, int currentLevel) { return upgrades().upgradeCost(type, upgrade, currentLevel); }

    // ---- small accessors for FuelMachines (2.51.0)

    List<Combo> fuelCombos() {
        List<Combo> out = new ArrayList<>();
        for (Combo combo : combos.values()) if (combo.type.fuelMachine()) out.add(combo);
        return out;
    }

    Combo valid(BlockKey key) {
        return validCombo(key);
    }

    boolean manages(Player player, Combo combo) {
        return mayManage(player, combo);
    }

    void reopen(Player player, BlockKey key) {
        Combo combo = validCombo(key);
        if (combo != null && player.isOnline()) openMenu(player, combo);
    }

    int effectiveLevel(Combo combo, ComboUpgrade upgrade) { return upgrades().effectiveLevel(combo, upgrade); }
    long cooldownFor(ComboType type, int level, long baseTicks) { return upgrades().cooldownFor(type, level, baseTicks); }

    long countOwned(UUID owner, ComboType type) {
        return combos.values().stream().filter(c -> c.type == type && owner.equals(c.owner())).count();
    }

    Combo debugRecognize(Block control, UUID owner) { return recognition().debugRecognize(control, owner); }
    void playerFormed(Player player, Block control) { recognition().playerFormed(player, control); }

    void debugSave() {
        saveCombos();
    }

    /** As {@link #ownMenu}, and the vacuum while automatic mode may be switched (2.49.0). */
    boolean hasOwnMenu(ComboType type) {
        return ownMenu(type) || type == ComboType.VACUUM && automation.on();
    }

    int maximumLevel() {
        return maximumLevel;
    }

    int comboCount() {
        return combos.size();
    }

    int range(Block control, ComboType type, int base) {
        return ComboScaling.range(base, level(control, type, ComboUpgrade.RANGE),
                rangeBlocksPerLevel);
    }

    double power(Block control, ComboType type, double base) {
        return ComboScaling.power(base, level(control, type, ComboUpgrade.POWER),
                powerPerLevel.getOrDefault(type, 0.0D));
    }

    int duration(Block control, ComboType type, int baseTicks) {
        return ComboScaling.duration(baseTicks, level(control, type, ComboUpgrade.DURATION),
                durationTicksPerLevel);
    }

    long cooldown(Block control, ComboType type, long baseTicks) {
        return ComboScaling.cooldown(baseTicks, level(control, type, ComboUpgrade.COOLDOWN),
                cooldownReductionPerLevel, minimumCooldownTicks);
    }

    void sendGuide(CommandSender sender) { menus().sendGuide(sender); }
    List<Component> guideLines(CommandSender viewer) { return menus().guideLines(viewer); }

    static final int MINE_LIMIT = 20;

    void sendOwnCombos(Player player, int requested) { menus().sendOwnCombos(player, requested); }

    /** Combos in {@code world} by distance to (x, y, z), then those in other worlds in their usual order. */
    static List<Combo> nearestFirst(List<Combo> combos, UUID world, double x, double y, double z) { return ComboDistances.nearestFirst(combos, world, x, y, z); }

    /** Coloured display name of a combination in the viewer's language. */
    Component name(CommandSender viewer, ComboType type) {
        return plugin.lang().component(viewer, type.nameKey()).colorIfAbsent(type.color);
    }

    /**
     * Block break and place go through Core's stages, so Core decides when they run among all Vystorm plugins.
     * A heal block too close to another one is refused in ADJUST (a rule of this plugin, not a protection); the stored
     * combinations follow the final outcome in OBSERVE. None of the handlers sees a cancelled event.
     */
    void handleBlockEvents(Vystorm.vystorm_core._coreMethods.eventRegulator.EventStages stages) {
        stages.handle(plugin.host(), BlockPlaceEvent.class, Vystorm.vystorm_core._coreMethods.eventRegulator.EventStage.ADJUST, this::onHealBlockPlace);
        stages.handle(plugin.host(), BlockPlaceEvent.class, Vystorm.vystorm_core._coreMethods.eventRegulator.EventStage.OBSERVE, this::onBlockPlace);
        stages.handle(plugin.host(), BlockBreakEvent.class, Vystorm.vystorm_core._coreMethods.eventRegulator.EventStage.OBSERVE, this::onBlockBreak);
        stages.handle(plugin.host(), BlockBreakEvent.class, Vystorm.vystorm_core._coreMethods.eventRegulator.EventStage.PROTECT, listener()::protectPortableDrop);
        // 2.46.0: a public warp pad belongs to its owner even though everybody may stand on it
        stages.handle(plugin.host(), BlockBreakEvent.class, Vystorm.vystorm_core._coreMethods.eventRegulator.EventStage.PROTECT, this::onPublicPadBreak);
        // 2.56.0: explosions, pistons and water fire no break or drop event; without this the machine would lose its
        // upgrades and its storage would stay behind at the old place
        var protect = Vystorm.vystorm_core._coreMethods.eventRegulator.EventStage.PROTECT;
        stages.handle(plugin.host(), org.bukkit.event.entity.EntityExplodeEvent.class, protect, event -> event.blockList().removeIf(this::guarded));
        stages.handle(plugin.host(), org.bukkit.event.block.BlockExplodeEvent.class, protect, event -> event.blockList().removeIf(this::guarded));
        stages.handle(plugin.host(), org.bukkit.event.block.BlockPistonExtendEvent.class, protect, event -> {
            if (event.getBlocks().stream().anyMatch(this::guarded)) event.setCancelled(true);
        });
        stages.handle(plugin.host(), org.bukkit.event.block.BlockPistonRetractEvent.class, protect, event -> {
            if (event.getBlocks().stream().anyMatch(this::guarded)) event.setCancelled(true);
        });
        stages.handle(plugin.host(), org.bukkit.event.block.BlockFromToEvent.class, protect, event -> {
            if (guarded(event.getToBlock())) event.setCancelled(true);
        });
        // the hay under a harvester burns: fire would take the machine apart without a break event as well
        stages.handle(plugin.host(), org.bukkit.event.block.BlockBurnEvent.class, protect, event -> {
            if (guarded(event.getBlock())) event.setCancelled(true);
        });
    }

    boolean guarded(Block block) { return recognition().guarded(block); }

    /** The tallest combo (mega torch, float launcher: three blocks). */
    static final int MAX_COMBO_HEIGHT = java.util.Arrays.stream(ComboType.values()).mapToInt(type -> type.height).max().orElse(3);

    public void onHealBlockPlace(BlockPlaceEvent event) { listener().onHealBlockPlace(event); }
    public void onBlockPlace(BlockPlaceEvent event) { listener().onBlockPlace(event); }
    public void onBlockBreak(BlockBreakEvent event) { listener().onBlockBreak(event); }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onBlockDrop(BlockDropItemEvent event) {
        if (!tracking || event.isCancelled()) return;
        BlockKey key = BlockKey.of(event.getBlock());
        Combo combo = combos.get(key);
        if (combo == null || !combo.type.isControl(event.getBlockState().getType())) return;
        Map<String, Integer> levels = new HashMap<>();
        for (ComboUpgrade upgrade : ComboUpgrade.values()) {
            if (combo.type.supports(upgrade)) levels.put(upgrade.configKey, combo.level(upgrade));
        }
        for (var drop : event.getItems()) {
            ItemStack item = drop.getItemStack();
            if (item.getType() != event.getBlockState().getType() || item.getAmount() != 1) continue;
            ItemStack portable = plugin.portableBlocks().write(item, event.getPlayer(), "combo", combo.type.configKey, levels, null, 0);
            if (combo.type == ComboType.HARVESTER) plugin.portableBlocks().setting(portable, "harvest_profile", combo.harvestProfile().key);
            if (combo.type == ComboType.WARP_PAD) plugin.portableBlocks().setting(portable, "pad_name", combo.name());
            if (combo.type == ComboType.WARP_PAD && combo.owner() != null && (combo.publicPad() || !combo.padGuests().isEmpty())) {
                plugin.portableBlocks().setting(portable, "sharing_owner", combo.owner().toString());
                plugin.portableBlocks().setting(portable, "pad_guests", String.join(",", combo.padGuests().stream().map(UUID::toString).toList()));
                plugin.portableBlocks().setting(portable, "pad_public", Boolean.toString(combo.publicPad()));
            }
            drop.setItemStack(portable);
            DebugMessages.low("[ComboManager] Combination stored on the item: " + combo.type.configKey);
            break;
        }
        // BlockDropItemEvent confirms the block was broken, even if another plugin suppresses its drop.
        if (combos.remove(key, combo)) {
            harvesterStore().spillContents(combo);
            queueSave();
            plugin.structuresChanged(combo.owner());
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onControlPhysics(BlockPhysicsEvent event) {
        // Block physics fires constantly: leave before building a key unless it can be a sorter/vacuum plate (2.41.2).
        if (!tracking || combos.isEmpty()) return;
        Material type = event.getBlock().getType();
        if (!ComboType.SORTER.isControl(type) && !ComboType.VACUUM.isControl(type)) return;
        Combo combo = combos.get(BlockKey.of(event.getBlock()));
        if (tracking && combo != null && (combo.type == ComboType.SORTER || combo.type == ComboType.VACUUM)
                && combo.type.isControl(event.getBlock().getType()) && !combo.type.matches(event.getBlock())) {
            // Keep the main pressure plate when its support is removed; the incomplete combo is inactive.
            event.setCancelled(true);
        }
    }

    public void onPlayerDamaged(EntityDamageEvent event) { listener().onPlayerDamaged(event); }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        UUID playerId = event.getPlayer().getUniqueId();
        lastDamageTick.remove(playerId);
        lastHealTick.remove(playerId);
        nextWarp.remove(playerId);
        nextWarpPrompt.remove(playerId);
    }

    public void onComboInteract(PlayerInteractEvent event) { listener().onComboInteract(event); }
    UpgradeResult applyUpgrade(Player player, BlockKey key, ComboUpgrade upgrade, int expectedLevel, int expectedCost) { return upgrades().applyUpgrade(player, key, upgrade, expectedLevel, expectedCost); }
    UpgradeResult applyUpgrade(Player player, BlockKey key, ComboUpgrade upgrade, int expectedLevel, int expectedCost, boolean announce) { return upgrades().applyUpgrade(player, key, upgrade, expectedLevel, expectedCost, announce); }
    void openMenu(Player player, Combo combo) { menus().openMenu(player, combo); }
    boolean setHarvestProfileRemote(Player player, Combo combo, HarvestProfile profile) { return upgrades().setHarvestProfileRemote(player, combo, profile); }
    boolean setHarvestProfile(Player player, Combo combo, HarvestProfile profile) { return upgrades().setHarvestProfile(player, combo, profile); }
    String upgradeValue(CommandSender viewer, ComboType type, ComboUpgrade upgrade, int level) { return menus().upgradeValue(viewer, type, upgrade, level); }
    String upgradeValue(String viewer, ComboType type, ComboUpgrade upgrade, int level) { return menus().upgradeValue(viewer, type, upgrade, level); }

    Combo recognize(Block control) {
        ComboType detected = ComboType.detect(control);
        BlockKey key = BlockKey.of(control);
        Combo existing = combos.get(key);
        if (detected != null && !typeEnabled(detected)) return null;
        if (detected == null) {
            if (existing != null && !existing.type.isControl(control.getType())) {
                combos.remove(key);
                harvesterStore().spillContents(existing);
                queueSave();
                plugin.structuresChanged(existing.owner());
            }
            return null;
        }
        if (existing != null && existing.type == detected) {
            return existing;
        }
        Combo combo = new Combo(key, detected, Map.of(), 10);
        if (existing != null) combo.owner(existing.owner());
        combos.put(key, combo);
        queueSave();
        plugin.structuresChanged(combo.owner());
        return combo;
    }

    Combo validCombo(BlockKey key) { return recognition().validCombo(key); }
    int level(Block control, ComboType expectedType, ComboUpgrade upgrade) { return recognition().level(control, expectedType, upgrade); }

    /** Forgets machines whose control block is gone; each one is checked on the thread of its chunk. */
    private void validateLoadedCombos() {
        for (Combo combo : List.copyOf(combos.values())) {
            if (!Places.loaded(combo.key)) continue;
            places.at(combo.key, () -> {
                Block control = loadedControl(combo.key);
                if (control != null && !combo.type.isControl(control.getType()) && combos.remove(combo.key, combo)) {
                    harvesterStore().spillContents(combo);
                    queueSave();
                }
            });
        }
    }

    Block loadedControl(BlockKey key) { return recognition().loadedControl(key); }

    /** {@code combos.json}, schema 1: block combos by block key with builder and upgrade levels. */
    /**
     * {@code warpAccess} (2.29.0, owner UUID to guest UUIDs) is simply missing in older files; older versions ignore it.
     */
    record CombosState(Map<String, ComboRecord> combos, Map<String, List<String>> warpAccess) {
        CombosState {
            combos = combos == null ? Map.of() : Map.copyOf(combos);
            warpAccess = warpAccess == null ? Map.of() : Map.copyOf(warpAccess);
        }

        CombosState(Map<String, ComboRecord> combos) {
            this(combos, Map.of());
        }

        static CombosState empty() {
            return new CombosState(Map.of());
        }
    }

    /**
     * {@code name} (warp pad) and {@code xp} (XP collector) since 2.29.0; {@code null} in older entries. Since 2.46.0 a
     * warp pad may carry {@code publicPad} (true or missing) and {@code guests} (players of this pad only, missing when
     * none): private pads without own guests are written exactly as before, and older versions skip both keys.
     */
    record ComboRecord(String type, String owner, Map<String, Integer> levels, String name, Integer xp, String harvestProfile,
            Boolean publicPad, List<String> guests, Boolean automatic) {
        /** {@code automatic} (2.49.0): a vacuum in automatic mode carries {@code true}, every other entry leaves it out. */
        ComboRecord {
            levels = levels == null ? Map.of() : Map.copyOf(levels);
            guests = guests == null || guests.isEmpty() ? null : List.copyOf(guests);
            publicPad = Boolean.TRUE.equals(publicPad) ? Boolean.TRUE : null;
            automatic = Boolean.TRUE.equals(automatic) ? Boolean.TRUE : null;
        }

        ComboRecord(String type, String owner, Map<String, Integer> levels, String name, Integer xp, String harvestProfile,
                Boolean publicPad, List<String> guests) {
            this(type, owner, levels, name, xp, harvestProfile, publicPad, guests, null);
        }

        ComboRecord(String type, String owner, Map<String, Integer> levels, String name, Integer xp, String harvestProfile) {
            this(type, owner, levels, name, xp, harvestProfile, null, null);
        }

        ComboRecord(String type, String owner, Map<String, Integer> levels) {
            this(type, owner, levels, null, null);
        }

        ComboRecord(String type, String owner, Map<String, Integer> levels, String name, Integer xp) {
            this(type, owner, levels, name, xp, null);
        }
    }

    static final int STATE_SCHEMA = 1;

    void queueSave() { saves().queueSave(); }
    void saveCombos() { saves().saveCombos(); }

    boolean takeExperience(Player player, int cost) {
        if (cost <= 0 || player.getGameMode() == GameMode.CREATIVE) {
            return true;
        }
        return plugin.core().player().withdrawExperience(player, cost);
    }

    /**
     * A saved machine blueprint: the combo type, its upgrade levels, (harvesters) the harvest profile and (vacuums, 2.49.0)
     * the automatic mode. Applying it switches automatic mode only within the same rules as the menu button (owner or
     * admin, switch on, per-player limit). The harvester storage is contents, not setup, and is never copied.
     */
    record ComboPrint(ComboType type, EnumMap<ComboUpgrade, Integer> levels, HarvestProfile profile, boolean automatic) {
        ComboPrint(ComboType type, EnumMap<ComboUpgrade, Integer> levels, HarvestProfile profile) {
            this(type, levels, profile, false);
        }
    }

    /** Owner or admin: renames warp pads and takes XP out of collectors. Ownerless combos are claimed on first use. */
    boolean mayManage(Player player, Combo combo) {
        return player.hasPermission(BlockIntegrations.ADMIN_PERMISSION) || player.getUniqueId().equals(combo.owner());
    }

    /** Lodestones and enchanting tables are everyday blocks: no diagnostic without a second structural clue. */
    static boolean commonControl(ComboType type) {
        return type == ComboType.WARP_PAD || type == ComboType.XP_COLLECTOR || type.fuelMachine() || type.liftOrGripper();
    }

    // ---------------------------------------------------------------------------------------------
    // XP collector

    public void onPlayerDeath(org.bukkit.event.entity.PlayerDeathEvent event) { listener().onPlayerDeath(event); }

    // ---------------------------------------------------------------------------------------------
    // Harvester storage (2.49.0)

    /** Harvesters handled per hopper pass; the start rotates, so every harvester gets its turn. */
    static final int DRAIN_PER_RUN = 64;
    /** Vanilla hoppers move one item every 8 game ticks. */
    static final long HOPPER_PERIOD_TICKS = 8L;
    /** A viewer farther away than this from the composter can no longer move items (as with a chest). */
    static final double STORAGE_REACH = 10.0D;

    HarvesterStorage storage() {
        return storage;
    }

    VacuumAutomation automation() {
        return automation;
    }

    long hopperMoves() {
        return hopperMoves.get();
    }

    boolean mayOpenStorage(Player player, Combo combo) { return harvesterStore().mayOpenStorage(player, combo); }
    void openStorage(Player player, BlockKey key) { harvesterStore().openStorage(player, key); }
    boolean harvesterWaiting(Combo combo, Block control) { return harvesterStore().harvesterWaiting(combo, control); }

    /** An older snapshot written late never replaces a newer one (the shutdown snapshot is always the newest). */
    synchronized void writeStorage(long revision, HarvesterStorage.State state) {
        if (revision <= storageWritten) return;
        storageWritten = revision;
        storageFile.save(state);
    }

    // ---------------------------------------------------------------------------------------------
    // Automatic item vacuum (2.49.0)

    List<Combo> automaticVacuums() { return harvesterStore().automaticVacuums(); }
    Block loadedBlock(BlockKey key) { return harvesterStore().loadedBlock(key); }
    long automaticCount(UUID owner) { return harvesterStore().automaticCount(owner); }
    boolean setAutomatic(Player player, BlockKey key, boolean on) { return harvesterStore().setAutomatic(player, key, on); }
    Component lastRunLine(CommandSender viewer, Combo combo) { return harvesterStore().lastRunLine(viewer, combo); }
    List<Component> dashboardLines(Player viewer, Combo combo) { return harvesterStore().dashboardLines(viewer, combo); }

    // ---------------------------------------------------------------------------------------------
    // Warp pads

    int warpPadLimit(Player player) { return warps().warpPadLimit(player); }
    String warpName(CommandSender viewer, Combo combo) { return warps().warpName(viewer, combo); }

    /** Sneaking on top of a warp pad opens the travel dialog. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onWarpSneak(PlayerToggleSneakEvent event) {
        if (!warpPadsEnabled || !event.isSneaking()) return;
        Player player = event.getPlayer();
        if (player.isInsideVehicle() || player.isFlying() || !player.hasPermission(WARP_PERMISSION)) return;
        Block below = player.getLocation().getBlock().getRelative(0, -1, 0);
        Combo pad = combos.get(BlockKey.of(below));
        if (pad == null || pad.type != ComboType.WARP_PAD || !WarpPads.standingOn(player.getLocation(), pad.key)) return;
        long now = Places.tick(plugin);
        Long next = nextWarpPrompt.get(player.getUniqueId());
        if (next != null && now < next) return;
        if (!flags(plugin).allowed(Key.WARP_PADS, player, below.getLocation())) return;
        nextWarpPrompt.put(player.getUniqueId(), now + 20L);
        warps().openWarpDialog(player, pad);
    }

    boolean isPublic(Combo pad) { return warps().isPublic(pad); }

    // ---- public pads (2.46.0)

    int publicWarpPadCount() { return warps().publicWarpPadCount(); }
    WarpPads.PublicResult setPadPublic(Player player, BlockKey key, boolean wanted) { return warps().setPadPublic(player, key, wanted); }
    public void onPublicPadBreak(BlockBreakEvent event) { listener().onPublicPadBreak(event); }

    // ---- share page (2.46.0)

    WarpPads.ShareResult sharePad(Combo pad, UUID guest, boolean allow) { return warps().sharePad(pad, guest, allow); }

    static final String WARP_PERMISSION = "blockintegrations.warppads";

    boolean warpPadsEnabled() {
        return warpPadsEnabled;
    }

    List<Combo> warpPadsOwnedBy(UUID owner) { return warps().warpPadsOwnedBy(owner); }

    java.util.Set<UUID> warpGuests(UUID owner) {
        return java.util.Collections.unmodifiableSet(warpGuests.getOrDefault(owner, java.util.Set.of()));
    }

    WarpPads.ShareResult shareWarpPads(UUID owner, UUID guest, boolean allow) { return warps().shareWarpPads(owner, guest, allow); }
    void warpCommand(Player player, String[] args) { warps().warpCommand(player, args); }
    void sendShareResult(Player owner, String guestName, WarpPads.ShareResult result) { warps().sendShareResult(owner, guestName, result); }

    // ---------------------------------------------------------------------------------------------
    // Web page (called by BlocksWeb on the server thread)

    static final java.util.Comparator<Combo> COMBO_ORDER = java.util.Comparator
            .<Combo, String>comparing(c -> c.key.worldId().toString())
            .thenComparingInt(c -> c.key.x()).thenComparingInt(c -> c.key.z()).thenComparingInt(c -> c.key.y());

    List<Combo> combosOwnedBy(UUID owner) {
        return combos.values().stream().filter(c -> owner.equals(c.owner())).sorted(COMBO_ORDER).toList();
    }

    List<Combo> allCombos() {
        return combos.values().stream().sorted(COMBO_ORDER).toList();
    }

    boolean ownershipGone(BlockKey key, UUID owner) {
        var entry = combos.get(key);
        return !store.readOnly() && (entry == null || !owner.equals(entry.owner()));
    }

    Combo combo(BlockKey key) {
        return combos.get(key);
    }

    /** Remote upgrades from the web page: the builder or an admin (at the block itself every permitted player may). */
    boolean webAccess(Player player, Combo combo) {
        return player.hasPermission(BlockIntegrations.ADMIN_PERMISSION) || player.getUniqueId().equals(combo.owner());
    }

    /** {@code active}, {@code incomplete} or {@code unloaded} (never loads the chunk). */
    String state(Combo combo) {
        Block control = loadedControl(combo.key);
        if (control == null) return "unloaded";
        return ComboType.detect(control) == combo.type ? "active" : "incomplete";
    }

    com.google.gson.JsonObject webView(Combo combo, String language) { return web().webView(combo, language); }
    com.google.gson.JsonObject webGuide(String language) { return web().webGuide(language); }
    String guideNote(String language, ComboType type) { return web().guideNote(language, type); }

    String decimal(String language, double value) {
        return plugin.number(language, "%.1f", value);
    }

    static double bounded(double value, double minimum, double maximum) { return ConfigNumbers.bounded(value, minimum, maximum); }

    /** One decimal place with the viewer's decimal separator. */
    String decimal(CommandSender viewer, double value) {
        return plugin.number(viewer, "%.1f", value);
    }
}
