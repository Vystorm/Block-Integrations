package local.blockintegrations;

import local.blockintegrations.PluginFlags.Key;
import static local.blockintegrations.BlockIntegrations.flags;

import Vystorm.vystorm_core.schedule.TaskGroup;
import Vystorm.vystorm_core.compat.dialog.DialogButton;
import Vystorm.vystorm_core.compat.dialog.DialogRequest;

import Vystorm.vystorm_core._parsersDebuggerEtc.debugger.DebugMessages;

import java.io.File;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.block.Block;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.block.BlockPhysicsEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;
import Vystorm.vystorm_core.compat.dialog.DialogBody;
import net.kyori.adventure.text.Component;
import Vystorm.vystorm_core.lang.Lang;

final class ComboManager implements Listener {
    void registerStorageDiagnostics() {
        store.registerDiagnostics(plugin.core().admin().diagnostics(), plugin.host());
        fuelMachines.registerDiagnostics();
    }

    private final BlockIntegrations plugin;
    /** {@code combos.json} as Core VersionedStore (atomic writes, schema envelope). */
    private final StateFile<CombosState> store;
    private final Map<BlockKey, Combo> combos = new java.util.concurrent.ConcurrentHashMap<>();
    private final Map<ComboUpgrade, List<Integer>> upgradeCosts =
            new EnumMap<>(ComboUpgrade.class);
    private final Map<ComboType, Double> powerPerLevel = new EnumMap<>(ComboType.class);
    private final Map<UUID, Long> lastDamageTick = new java.util.concurrent.ConcurrentHashMap<>();
    private final Map<UUID, Long> lastHealTick = new java.util.concurrent.ConcurrentHashMap<>();

    /** combos.enabled: the upgrade menus and the effect of bought upgrades (stored levels stay). */
    private boolean enabled;
    /** blocks.enabled: combos are recognised, tracked and keep their levels on the item when broken. */
    private boolean tracking = true;
    private boolean healEnabled = true;
    private boolean harvesterEnabled = true;
    /** combos.guard.enabled (2.56.0). */
    private boolean guardEnabled = true;
    private int maximumLevel;
    private int rangeBlocksPerLevel;
    private int durationTicksPerLevel;
    private double cooldownReductionPerLevel;
    private long minimumCooldownTicks;
    private double healAmount;
    private int healAuraRadius;
    private long healPulseCooldownTicks;
    private long healDamageCooldownTicks;
    private int healMinimumDistance;
    private long healTaskPeriodTicks;
    private boolean healParticles;
    private boolean healSound;
    /** Core task group of this manager (heal aura, deferred block checks, batched saves); closed on shutdown. */
    private final TaskGroup tasks;
    private BukkitTask healTask;
    private BukkitTask harvestTask;
    private final Map<BlockKey, Long> nextHarvest = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.atomic.AtomicBoolean saveQueued = new java.util.concurrent.atomic.AtomicBoolean();
    /** Folia: each machine's work runs on the thread of its chunk (inline on Paper, as before). */
    private final Places places;
    private BukkitTask xpTask;
    /** Places where players recently died and dropped XP: collectors leave those orbs alone. */
    private final DeathOrbGuard deathOrbs = new DeathOrbGuard();
    /** XP collectors change often: their saves are batched with a delay. */
    private final java.util.concurrent.atomic.AtomicBoolean xpSaveQueued = new java.util.concurrent.atomic.AtomicBoolean();
    /** Warp pad guests per owner: who may travel on that owner's pads. */
    private final Map<UUID, java.util.Set<UUID>> warpGuests = new java.util.concurrent.ConcurrentHashMap<>();
    /** Server tick from which a player may warp again / sneak-open the travel dialog again. */
    private final Map<UUID, Long> nextWarp = new java.util.concurrent.ConcurrentHashMap<>();
    private final Map<UUID, Long> nextWarpPrompt = new java.util.concurrent.ConcurrentHashMap<>();
    private boolean warpPadsEnabled;
    private int warpBaseDistance;
    private int warpDistancePerLevel;
    private int warpMaxPerPlayer;
    /** combos.warp-pad.public.enabled (2.46.0); off ignores stored public flags. */
    private boolean warpPublicOn;
    /** Public pads per player, -1 = no cap (admins are exempt). */
    private int warpPublicPerPlayer;
    private boolean warpParticles;
    private boolean xpCollectorsEnabled;
    private int xpBaseCapacity;
    private int xpCapacityPerLevel;
    private double xpPlayerSafeRadius;
    private boolean xpParticles;

    /** The harvesters' own inventories (2.49.0) and their file {@code harvester-storage.json}. */
    private final HarvesterStorage storage;
    private final StateFile<HarvesterStorage.State> storageFile;
    private final java.util.concurrent.atomic.AtomicBoolean storageSaveQueued = new java.util.concurrent.atomic.AtomicBoolean();
    private long storageRevision, storageWritten;
    private BukkitTask drainTask;
    /** Rotating start of the hopper pass, so a long list is served fairly within its per-run bound. */
    private int drainCursor;
    /** Hopper steps of harvester storages since start (for /bi status). */
    private final java.util.concurrent.atomic.AtomicLong hopperMoves = new java.util.concurrent.atomic.AtomicLong();
    /** Automatic item vacuums (2.49.0). */
    private final VacuumAutomation automation;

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
        }, this::mayUseStorage, this::queueStorageSave, HarvesterStorage.DEFAULT_SLOTS);
        this.automation = new VacuumAutomation(plugin, this);
        this.fuelMachines = new FuelMachines(plugin, this, tasks);
        this.liftGripper = new LiftGripper(plugin, this, tasks);
    }

    /** Chain lift for items and mob gripper (2.51.0). */
    private final LiftGripper liftGripper;

    LiftGripper liftGripper() {
        return liftGripper;
    }

    List<Combo> newCombos() {
        List<Combo> out = new ArrayList<>();
        for (Combo combo : combos.values()) if (combo.type.liftOrGripper()) out.add(combo);
        return out;
    }

    /** Chunk loader, XP burner and mega torch (2.51.0). */
    private final FuelMachines fuelMachines;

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
        loadSettings();
        loadCombos();
        loadStorage();
        plugin.getServer().getPluginManager().registerEvents(this, plugin.host());
        handleBlockEvents(plugin.core().priority().stages());
        handleSharedEvents(plugin.core().priority().stages());
        startHealTask();
        startHarvestTask();
        startXpTask();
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
        saveStorage(false);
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
            loadCombos(state);
        });
        if (storageFile.readOnly()) {
            storageWritten = storageRevision;
            storageFile.recover(results, () -> !store.readOnly() && storage.keysWithItems().isEmpty(), state -> {
                HarvesterStorage.validate(state, codec(), combos.values().stream().filter(c -> c.type == ComboType.HARVESTER)
                        .map(c -> c.key).collect(java.util.stream.Collectors.toSet()));
                loadStorage(state);
            });
        }
        fuelMachines.recoverStorage(results);
    }

    void reloadSettings() {
        // a new storage size applies to inventories created from now on: the open ones are closed and kept as stored
        storage.closeAll();
        loadSettings();
        validateLoadedCombos();
        startHealTask();
        startHarvestTask();
        startXpTask();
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

    /** Highest level of an upgrade path for a combo type (the fuel machines cap some paths, 2.51.0). */
    int maxLevel(ComboType type, ComboUpgrade upgrade) {
        if (type.liftOrGripper()) return liftGripper.levelCap(type, upgrade, maximumLevel);
        if (upgrade == ComboUpgrade.RANGE && !type.fuelMachine() && type != ComboType.WARP_PAD && type.supports(upgrade)) {
            int base = type == ComboType.HEAL ? healAuraRadius : plugin.comboBaseRange(type);
            return rangeBlocksPerLevel <= 0 ? 0 : Math.min(maximumLevel, Math.ceilDiv(32 - base, rangeBlocksPerLevel));
        }
        return type.fuelMachine() ? fuelMachines.levelCap(type, upgrade, maximumLevel) : maximumLevel;
    }

    /** XP price of the next level; the chunk loader's player mode has its own price (2.51.0). */
    int upgradeCost(ComboType type, ComboUpgrade upgrade, int currentLevel) {
        if (type == ComboType.BOOSTER && upgrade == ComboUpgrade.COOLDOWN) {
            long base = plugin.comboBaseCooldown(type);
            if (ComboScaling.cooldown(base, currentLevel, cooldownReductionPerLevel, minimumCooldownTicks)
                    == ComboScaling.cooldown(base, currentLevel + 1, cooldownReductionPerLevel, minimumCooldownTicks)) return 0;
        }
        int special = type.fuelMachine() ? fuelMachines.specialCost(type, upgrade) : -1;
        return special >= 0 ? special : upgradeCost(upgrade, currentLevel);
    }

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

    /** The level that counts now: 0 while combos.enabled (upgrades) is off. */
    int effectiveLevel(Combo combo, ComboUpgrade upgrade) {
        return enabled && combo.type.supports(upgrade) ? Math.min(combo.level(upgrade), maxLevel(combo.type, upgrade)) : 0;
    }

    long cooldownFor(ComboType type, int level, long baseTicks) {
        return ComboScaling.cooldown(baseTicks, level, cooldownReductionPerLevel, minimumCooldownTicks);
    }

    long countOwned(UUID owner, ComboType type) {
        return combos.values().stream().filter(c -> c.type == type && owner.equals(c.owner())).count();
    }

    /** Test hook ({@link FuelMachinesDebug}): recognise a combo built with setblock and give it an owner. */
    Combo debugRecognize(Block control, UUID owner) {
        if (FuelMachines.formingProblem(ComboType.detect(control), control) != null) return null;
        Combo combo = recognize(control);
        if (combo != null && owner != null) combo.owner(owner);
        saveCombos();
        return combo;
    }

    /**
     * A player completed a combo without placing a block (2.51.0: lava poured into the cauldron of a mega torch). Same
     * rules as a placement: limit, owner, chat line. A torch that already exists keeps its owner and upgrades.
     */
    void playerFormed(Player player, Block control) {
        if (!tracking) return;
        ComboType detected = ComboType.detect(control);
        if (detected == null || !typeEnabled(detected)) return;
        BlockKey key = BlockKey.of(control);
        boolean created = !combos.containsKey(key);
        if (created && (detected.fuelMachine() && fuelMachines.limitReached(player, detected) || detected.liftOrGripper() && liftGripper.limitReached(player, detected))) {
            plugin.lang().send(player, "fuel-machines.limit", "name", plugin.lang().plain(player, detected.nameKey()), "max", detected.liftOrGripper() ? liftGripper.limit(detected) : fuelMachines.limit(detected));
            return;
        }
        Combo recognized = recognize(control);
        if (recognized == null) return;
        if (recognized.owner() == null) {
            recognized.owner(player.getUniqueId());
            queueSave();
            plugin.structuresChanged(player.getUniqueId());
        }
        if (created && featureOn(detected)) {
            Lang lang = plugin.lang();
            plugin.core().compat().platform().sendMessage(player, lang.component(player, "combo.recognized", "name", lang.plain(player, detected.nameKey()))
                    .append(plugin.core().message().chat().button(lang.plain(player, "chat.upgrades"), lang.plain(player, "chat.upgrades-hover"),
                            p -> openComboFromChat(p, key))));
        }
    }

    void debugSave() {
        saveCombos();
    }

    /** As {@link #ownMenu}, and the vacuum while automatic mode may be switched (2.49.0). */
    private boolean hasOwnMenu(ComboType type) {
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

    void sendGuide(CommandSender sender) {
        guideLines(sender).forEach(line -> plugin.core().compat().platform().sendMessage(sender, line));
    }

    List<Component> guideLines(CommandSender viewer) {
        Lang lang = plugin.lang();
        List<Component> lines = new ArrayList<>();
        lines.add(lang.component(viewer, "combo.guide.header"));
        lines.add(lang.component(viewer, "combo.guide.open"));
        for (ComboType type : ComboType.values()) {
            lines.add(lang.component(viewer, "combo.guide.structure", "name", name(viewer, type),
                    "structure", lang.component(viewer, "combo." + type.configKey + ".structure")));
            lines.add(GuideLegend.line(lang, viewer, GuideLegend.of(type)));
        }
        lines.add(lang.component(viewer, "combo.guide.paths", "max", maximumLevel));
        lines.add(lang.component(viewer, "combo.guide.float"));
        lines.add(lang.component(viewer, "combo.guide.heal",
                "seconds", decimal(viewer, healDamageCooldownTicks / 20.0D), "distance", healMinimumDistance));
        if (warpPadsEnabled) lines.add(lang.component(viewer, "combo.guide.warp"));
        if (xpCollectorsEnabled) lines.add(lang.component(viewer, "combo.guide.xp"));
        if (harvesterEnabled && storage.enabled()) lines.add(lang.component(viewer, "combo.guide.harvester-storage", "slots", storage.slots()));
        if (automation.on()) lines.add(lang.component(viewer, "combo.guide.vacuum-automatic",
                "seconds", decimal(viewer, automation.intervalTicks() / 20.0D),
                "max", automation.maxPerPlayer() <= 0 ? "∞" : Integer.toString(automation.maxPerPlayer())));
        return lines;
    }

    static final int MINE_LIMIT = 20;

    /** {@code /bi combos mine}: the player's own combos, nearest first in their world, then the other worlds. */
    void sendOwnCombos(Player player, int requested) {
        Lang lang = plugin.lang();
        Location at = player.getLocation();
        List<Combo> own = nearestFirst(combosOwnedBy(player.getUniqueId()), player.getWorld().getUID(), at.getX(), at.getY(), at.getZ());
        lang.send(player, "combo.mine.header", "count", own.size());
        if (own.isEmpty()) lang.send(player, "combo.mine.empty");
        ChatPage page = ChatPage.of(requested, own.size(), MINE_LIMIT);
        for (Combo combo : own.subList(page.from(), page.to())) {
            Location location = ChatLinks.location(combo.key);
            Component line;
            if (location != null && location.getWorld().equals(player.getWorld())) {
                line = lang.component(player, "combo.mine.entry-here", "name", name(player, combo.type),
                        "x", combo.key.x(), "y", combo.key.y(), "z", combo.key.z(),
                        "blocks", (int) Math.round(Math.sqrt(distanceSquared(combo.key, at.getX(), at.getY(), at.getZ()))));
            } else {
                line = lang.component(player, "combo.mine.entry-elsewhere", "name", name(player, combo.type),
                        "world", location == null ? "?" : location.getWorld().getName(),
                        "x", combo.key.x(), "y", combo.key.y(), "z", combo.key.z());
            }
            plugin.core().compat().platform().sendMessage(player, location == null ? line : line.append(Component.space()).append(plugin.core().message().chat().location(location)));
        }
        page.links(plugin, player, "/bi combos mine");
        lang.send(player, "combo.mine.hint");
    }

    /** Combos in {@code world} by distance to (x, y, z), then those in other worlds in their usual order. */
    static List<Combo> nearestFirst(List<Combo> combos, UUID world, double x, double y, double z) {
        List<Combo> here = new ArrayList<>(), elsewhere = new ArrayList<>();
        for (Combo combo : combos) (world.equals(combo.key.worldId()) ? here : elsewhere).add(combo);
        here.sort(java.util.Comparator.comparingDouble(c -> distanceSquared(c.key, x, y, z)));
        here.addAll(elsewhere);
        return here;
    }

    private static double distanceSquared(BlockKey key, double x, double y, double z) {
        double dx = key.x() + 0.5D - x, dy = key.y() + 0.5D - y, dz = key.z() + 0.5D - z;
        return dx * dx + dy * dy + dz * dz;
    }

    /** Coloured display name of a combination in the viewer's language. */
    private Component name(CommandSender viewer, ComboType type) {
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
        stages.handle(plugin.host(), BlockBreakEvent.class, Vystorm.vystorm_core._coreMethods.eventRegulator.EventStage.PROTECT, this::protectPortableDrop);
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

    /**
     * Any block of a registered, still complete combo while combos.guard.enabled is on (2.56.0): the control block and
     * the blocks under it that belong to the build (the hay under a harvester, the diamond blocks under a mega torch).
     * Losing a lower block breaks the machine just as surely as losing the top one.
     */
    boolean guarded(Block block) {
        if (!guardEnabled || !tracking || combos.isEmpty() || block == null) return false;
        Combo combo = combos.get(BlockKey.of(block));
        if (combo != null && combo.type.isControl(block.getType())) return true;
        World world = block.getWorld();
        if (world == null) return false;
        for (int above = 1; above < MAX_COMBO_HEIGHT; above++) {
            Combo over = combos.get(new BlockKey(world.getUID(), block.getX(), block.getY() + above, block.getZ()));
            if (over == null || over.type.height <= above) continue;
            Block control = world.getBlockAt(block.getX(), block.getY() + above, block.getZ());
            if (over.type.matches(control)) return true;
        }
        return false;
    }

    /** The tallest combo (mega torch, float launcher: three blocks). */
    static final int MAX_COMBO_HEIGHT = java.util.Arrays.stream(ComboType.values()).mapToInt(type -> type.height).max().orElse(3);

    private void protectPortableDrop(BlockBreakEvent event) {
        if (!tracking || event.isCancelled() || event.getPlayer().isSneaking()) return;
        Material type = event.getBlock().getType();
        if (!ComboType.BOOSTER.isControl(type)) return;
        Combo combo = combos.get(BlockKey.of(event.getBlock()));
        if (combo == null || !combo.type.isControl(type) || event.getPlayer().getInventory().getItemInMainHand()
                .containsEnchantment(org.bukkit.enchantments.Enchantment.SILK_TOUCH)) return;
        for (ComboUpgrade path : ComboUpgrade.values()) if (combo.level(path) > 0) {
            event.setCancelled(true);
            plugin.lang().send(event.getPlayer(), "break-upgraded");
            return;
        }
    }

    /** Stage ADJUST, registered in {@link #handleBlockEvents}. */
    public void onHealBlockPlace(BlockPlaceEvent event) {
        if (event instanceof BuildProbeEvent) return; // test placement, nothing was placed
        if (tracking && flags(plugin) != PluginFlags.NONE) {
            Block placed = event.getBlockPlaced();
            for (int up = 0; up <= 2; up++) {
                Block control = up == 0 ? placed : placed.getRelative(0, up, 0);
                ComboType type = ComboType.detect(control);
                if (type != null && up < type.height && typeEnabled(type) && !flags(plugin).tell(Key.COMBOS, event.getPlayer(), control.getLocation())) {
                    event.setCancelled(true);
                    return;
                }
            }
            PortableBlockData.State portable = plugin.portableBlocks().read(event.getItemInHand());
            if (portable != null && portable.kind().equals("combo") && !flags(plugin).tell(Key.COMBOS, event.getPlayer(), placed.getLocation())) {
                event.setCancelled(true);
                return;
            }
        }
        if (!healEnabled) {
            return;
        }
        Block control = completedHealControl(event.getBlockPlaced());
        if (control == null || !flags(plugin).allowed(Key.HEAL_BLOCK, control.getLocation()) || !hasNearbyHealBlock(control)) {
            return;
        }
        event.setCancelled(true);
        plugin.lang().send(event.getPlayer(), "combo.heal-too-close", "distance", healMinimumDistance);
    }

    /** Stage OBSERVE, registered in {@link #handleBlockEvents}. */
    public void onBlockPlace(BlockPlaceEvent event) {
        if (event instanceof BuildProbeEvent) return; // test placement, nothing was placed
        if (!tracking || event.isCancelled() || !event.canBuild()) {
            return;
        }
        ItemStack placedItem = event.getItemInHand().clone();
        UUID worldId = event.getBlockPlaced().getWorld().getUID();
        int x = event.getBlockPlaced().getX();
        int y = event.getBlockPlaced().getY();
        int z = event.getBlockPlaced().getZ();
        UUID playerId = event.getPlayer().getUniqueId();
        BlockKey placedKey = BlockKey.of(event.getBlockPlaced());
        Combo previous = combos.get(placedKey);
        Combo restored = restorePortable(event.getBlockPlaced(), placedItem);
        tasks.region(event.getBlockPlaced().getLocation(), () -> {
            World world = Bukkit.getWorld(worldId);
            Player player = Bukkit.getPlayer(playerId);
            if (event.isCancelled() || !event.canBuild()) {
                if (restored != null && combos.remove(placedKey, restored)) {
                    if (previous != null) combos.put(placedKey, previous);
                    queueSave();
                }
                return;
            }
            if (world == null) return;
            for (int up = 0; up <= 2; up++) {
                Block candidate = world.getBlockAt(x, y + up, z);
                ComboType detected = ComboType.detect(candidate);
                if (detected == null) {
                    continue;
                }
                BlockKey comboKey = BlockKey.of(candidate);
                boolean created = !combos.containsKey(comboKey);
                if (!typeEnabled(detected)) return;
                if (created && detected == ComboType.WARP_PAD && player != null && warpLimitReached(player)) {
                    plugin.lang().send(player, "combo.warp-pad.limit", "max", warpMaxPerPlayer);
                    return;
                }
                if (created && player != null && (detected.fuelMachine() && fuelMachines.limitReached(player, detected) || detected.liftOrGripper() && liftGripper.limitReached(player, detected))) {
                    plugin.lang().send(player, "fuel-machines.limit", "name", plugin.lang().plain(player, detected.nameKey()),
                            "max", detected.liftOrGripper() ? liftGripper.limit(detected) : fuelMachines.limit(detected));
                    return;
                }
                if (created && player != null && detected.fuelMachine() && fuelMachines.refuseForming(player, detected, candidate)) return;
                Combo recognized = recognize(candidate);
                if (recognized != null && recognized.owner() == null && player != null) {
                    // Built (or moved here) by this player: he owns it on the web page.
                    recognized.owner(playerId);
                    if (recognized == restored && restored.type == ComboType.WARP_PAD) reviewGuests(player, restored, placedItem);
                    queueSave();
                    plugin.structuresChanged(playerId);
                }
                // announced only while the combo works and its menu has something to offer
                if (created && player != null && featureOn(detected) && (enabled || hasOwnMenu(detected))) {
                    Lang lang = plugin.lang();
                    plugin.core().compat().platform().sendMessage(player, lang.component(player, "combo.recognized",
                                    "name", lang.plain(player, detected.nameKey()))
                            .append(plugin.core().message().chat().button(lang.plain(player, "chat.upgrades"),
                                    lang.plain(player, "chat.upgrades-hover"),
                                    p -> openComboFromChat(p, comboKey))));
                }
                return;
            }
        });
    }

    /** Stage OBSERVE, registered in {@link #handleBlockEvents}. */
    public void onBlockBreak(BlockBreakEvent event) {
        if (!tracking || event.isCancelled()) return;
        BlockKey key = BlockKey.of(event.getBlock());
        Combo broken = combos.get(key);
        if (broken == null) return;
        tasks.region(event.getBlock().getLocation(), () -> {
            if (!event.isCancelled() && combos.remove(key, broken)) {
                spillContents(broken);
                queueSave();
                plugin.structuresChanged(broken.owner());
            }
        });
    }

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
            spillContents(combo);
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

    private void reviewGuests(Player player, Combo pad, ItemStack item) {
        if (!player.getUniqueId().toString().equals(plugin.portableBlocks().setting(item, "sharing_owner"))) return;
        boolean makePublic = Boolean.parseBoolean(plugin.portableBlocks().setting(item, "pad_public"));
        String ids = plugin.portableBlocks().setting(item, "pad_guests");
        if (ids == null || ids.length() > WarpPads.MAX_GUESTS * 37) return;
        java.util.Set<UUID> guests = new java.util.LinkedHashSet<>();
        try { if (!ids.isEmpty()) for (String id : ids.split(",")) guests.add(UUID.fromString(id)); }
        catch (IllegalArgumentException invalid) { return; }
        if (guests.size() > WarpPads.MAX_GUESTS || guests.isEmpty() && !makePublic) return;
        List<String> details = new ArrayList<>(guests.stream().map(ComboManager::ownerName).toList());
        if (makePublic) details.add(plugin.lang().plain(player, "combo.warp-pad.public.now-public", "name", warpName(player, pad)));
        plugin.confirm(player, "combo.warp-pad.name", plugin.lang().component(player, "restore-sharing", "details", String.join(", ", details)),
                p -> validCombo(pad.key) == pad && p.getUniqueId().equals(pad.owner()) && p.hasPermission("blockintegrations.combos")
                        && pad.padGuests().isEmpty() && !pad.publicPad() && flags(plugin).allowed(Key.WARP_PADS, p, loadedControl(pad.key).getLocation()), p -> {
                    pad.padGuests().addAll(guests);
                    if (makePublic) setPadPublic(p, pad.key, true);
                    queueSave();
                }, p -> {});
    }

    private Combo restorePortable(Block control, ItemStack item) {
        PortableBlockData.State state = plugin.portableBlocks().read(item);
        if (state == null || !state.kind().equals("combo") || state.material() != control.getType()) return null;
        ComboType type = ComboType.byConfigKey(state.type());
        if (type == null || !type.isControl(control.getType())) return null;
        Map<ComboUpgrade, Integer> levels = new EnumMap<>(ComboUpgrade.class);
        for (ComboUpgrade upgrade : ComboUpgrade.values()) levels.put(upgrade, state.levels().getOrDefault(upgrade.configKey, 0));
        BlockKey key = BlockKey.of(control);
        Combo restored = new Combo(key, type, levels, 10);
        if (type == ComboType.HARVESTER) restored.harvestProfile(HarvestProfile.parse(plugin.portableBlocks().setting(item, "harvest_profile")));
        if (type == ComboType.WARP_PAD) restored.name(WarpPads.cleanName(plugin.portableBlocks().setting(item, "pad_name")));
        combos.put(key, restored);
        queueSave();
        DebugMessages.low("[ComboManager] Moved combination restored: " + type.configKey);
        return restored;
    }

    /* Stage OBSERVE, registered in handleSharedEvents */
    public void onPlayerDamaged(EntityDamageEvent event) {
        if (healEnabled && event.getEntity() instanceof Player player && event.getFinalDamage() > 0.0D) {
            lastDamageTick.put(player.getUniqueId(), (long) Places.tick(plugin));
        }
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        UUID playerId = event.getPlayer().getUniqueId();
        lastDamageTick.remove(playerId);
        lastHealTick.remove(playerId);
        nextWarp.remove(playerId);
        nextWarpPrompt.remove(playerId);
    }

    /* Stage ACT, registered in handleSharedEvents */
    public void onComboInteract(PlayerInteractEvent event) {
        if (VanillaClicks.leaveToVanilla(event)) return; // sneak + item in hand: vanilla places/uses it (2.47.0)
        if (tryOpenStorageClick(event)) return;
        if (!tracking || event.getHand() != EquipmentSlot.HAND
                || event.getAction() != Action.RIGHT_CLICK_BLOCK
                || !event.getPlayer().isSneaking() || event.getClickedBlock() == null) {
            return;
        }
        Block control = event.getClickedBlock();
        Combo registered = combos.get(BlockKey.of(control));
        if (registered == null && control.getType() == Material.SLIME_BLOCK) {
            control = SlimeFieldStructure.controlFor(control);
            if (control == null) return;
        }
        Player player = event.getPlayer();
        registered = combos.get(BlockKey.of(control));
        ComboType detected = registered == null ? null : registered.type;
        if (detected == null) {
            Material controlMaterial = control.getType();
            for (ComboType candidate : ComboType.values()) {
                if (candidate.isControl(controlMaterial)) {
                    detected = candidate;
                    break;
                }
            }
        }
        if (detected == null || !typeEnabled(detected)) return;
        // its own switch off, or combos.enabled off and the menu would only hold upgrades: the click stays vanilla
        if (!featureOn(detected) || !enabled && !hasOwnMenu(detected)) return;
        if (!player.hasPermission("blockintegrations.combos")) {
            if (registered != null || detected != ComboType.BOOSTER && !commonControl(detected)) {
                event.setCancelled(true);
                plugin.lang().send(player, "combo.no-use");
            }
            return;
        }
        if (!detected.matches(control)) {
            // Ice and slime blocks are common materials, so an unregistered candidate needs
            // a second structural clue before we label it as a machine attempt.
            if (registered == null && (detected == ComboType.BOOSTER || detected == ComboType.LAUNCHER || commonControl(detected))
                    && !MachineDiagnostics.hasComboEvidence(detected, control)) return;
            event.setCancelled(true);
            if (registered != null && registered.owner() != null
                    && !player.hasPermission(BlockIntegrations.ADMIN_PERMISSION)
                    && !player.getUniqueId().equals(registered.owner())) {
                plugin.lang().send(player, "combo.no-use");
                return;
            }
            sendMachineDiagnostic(player, detected, MachineDiagnostics.combo(detected, control));
            return;
        }
        if (registered == null && !flags(plugin).tell(Key.COMBOS, player, control.getLocation())) return;
        if (detected == ComboType.XP_BURNER && !flags(plugin).tell(Key.XP_BURNER, player, control.getLocation())) return;
        event.setCancelled(true);
        if (registered == null && detected == ComboType.WARP_PAD && warpLimitReached(player)) {
            plugin.lang().send(player, "combo.warp-pad.limit", "max", warpMaxPerPlayer);
            return;
        }
        if (registered == null && (detected.fuelMachine() && fuelMachines.limitReached(player, detected) || detected.liftOrGripper() && liftGripper.limitReached(player, detected))) {
            plugin.lang().send(player, "fuel-machines.limit", "name", plugin.lang().plain(player, detected.nameKey()),
                    "max", detected.liftOrGripper() ? liftGripper.limit(detected) : fuelMachines.limit(detected));
            return;
        }
        if (registered == null && detected.fuelMachine() && fuelMachines.refuseForming(player, detected, control)) return;
        Combo combo = recognize(control);
        if (combo != null && combo.owner() == null && !BuildProbeEvent.mayBuild(player, control)) {
            // Ownerless (built before 2.20.0, or an XP collector built before 2.29.0): only someone who could have built
            // it here takes it over, so nobody claims another player's collector (and its XP) by clicking it first.
            plugin.lang().send(player, "combo.claim-denied");
        } else if (combo != null && combo.owner() == null) {
            // Combos from before 2.20.0 have no builder: the first user takes them over (only for the web page).
            combo.owner(player.getUniqueId());
            queueSave();
            plugin.structuresChanged(player.getUniqueId());
            plugin.lang().send(player, "combo.claimed");
        }
        showRange(player, control, combo);
        openMenu(player, combo);
    }

    private void sendMachineDiagnostic(Player player, ComboType type, MachineDiagnostics.Report report) {
        Lang lang = plugin.lang();
        String machine = lang.plain(player, type.nameKey());
        if (report.state() == MachineDiagnostics.State.UNLOADED) {
            lang.send(player, "machine-diagnostic.unloaded", "machine", machine);
            return;
        }
        if (report.state() == MachineDiagnostics.State.COMPLETE) return;
        lang.send(player, "machine-diagnostic.header", "machine", machine);
        for (MachineDiagnostics.Finding finding : report.findings()) {
            lang.send(player, "machine-diagnostic.finding",
                    "part", lang.plain(player, "machine-diagnostic.part." + finding.part()),
                    "expected", MachineDiagnostics.materialName(player, finding.expected()),
                    "actual", MachineDiagnostics.materialName(player, finding.actual()),
                    "x", finding.x(), "y", finding.y(), "z", finding.z());
        }
    }

    /** Uses the exact effective radius that the utility/heal operation uses. */
    private void showRange(Player player, Block control, Combo combo) {
        if (combo == null || plugin.radiusPreviews() == null) return;
        double radius;
        Location center;
        switch (combo.type) {
            case HEAL -> {
                radius = range(control, ComboType.HEAL, healAuraRadius);
                center = control.getLocation().add(0.5D, 1.0D, 0.5D);
            }
            case XP_COLLECTOR -> {
                radius = range(control, ComboType.XP_COLLECTOR, plugin.comboBaseRange(ComboType.XP_COLLECTOR));
                center = control.getLocation().add(0.5D, 0.5D, 0.5D);
            }
            case HARVESTER -> {
                radius = range(control, ComboType.HARVESTER, plugin.comboBaseRange(ComboType.HARVESTER));
                center = control.getLocation().add(0.5D, 0.5D, 0.5D);
            }
            case MOB_GRIPPER -> {
                radius = liftGripper.gripperRadiusOf(combo);
                center = control.getLocation().add(0.5D, 0.5D, 0.5D);
            }
            case MEGA_TORCH -> {
                radius = fuelMachines.torchRadiusOf(combo);
                center = control.getLocation().add(0.5D, 0.5D, 0.5D);
            }
            case SORTER, VACUUM -> {
                Block origin = control.getRelative(0, -1, 0);
                radius = range(control, combo.type, plugin.comboBaseRange(combo.type));
                center = origin.getLocation().add(0.5D, 1.0D, 0.5D);
            }
            default -> { return; }
        }
        BlockKey key = combo.key;
        plugin.radiusPreviews().show(player, center, radius,
                viewer -> viewer.hasPermission("blockintegrations.combos") && validCombo(key) == combo);
    }

    private void upgradeCombo(Player player, BlockKey key, ComboUpgrade upgrade, int expectedLevel, int expectedCost) {
        Lang lang = plugin.lang();
        UpgradeResult result = applyUpgrade(player, key, upgrade, expectedLevel, expectedCost);
        Combo combo = combos.get(key);
        switch (result.outcome()) {
            case NO_PERMISSION -> lang.send(player, "combo.no-upgrade");
            case GONE -> {
                player.closeInventory();
                lang.send(player, "combo.incomplete");
            }
            case MAXED -> lang.send(player, "upgrade.maxed");
            case CHANGED -> {
                lang.send(player, "upgrade.offer-changed");
                if (combo != null) openMenu(player, combo);
            }
            case NEED_XP -> lang.send(player, "upgrade.need-xp", "cost", result.cost());
            case DONE -> {
                if (combo != null) openMenu(player, combo);
            }
            default -> { } // UNSUPPORTED: no button offers it
        }
    }

    /**
     * Checks and applies a combo upgrade: permissions, complete combo (chunk loaded), supported path, max level, the
     * offer the player saw ({@code expectedLevel < 0} skips it) and the XP cost. Used by the upgrade dialog and the web
     * page (which additionally requires the builder or an admin); on success the player gets the chat confirmation.
     */
    UpgradeResult applyUpgrade(Player player, BlockKey key, ComboUpgrade upgrade, int expectedLevel, int expectedCost) {
        return applyUpgrade(player, key, upgrade, expectedLevel, expectedCost, true);
    }

    /** As above; {@code announce = false} skips the per-step chat line and sound (blueprints report once). */
    UpgradeResult applyUpgrade(Player player, BlockKey key, ComboUpgrade upgrade, int expectedLevel, int expectedCost, boolean announce) {
        Lang lang = plugin.lang();
        if (!player.hasPermission("blockintegrations.combos") || !player.hasPermission("blockintegrations.combos.upgrade"))
            return UpgradeResult.of(UpgradeResult.Outcome.NO_PERMISSION);
        if (store.readOnly()) {
            lang.send(player, "upgrade-storage");
            return UpgradeResult.of(UpgradeResult.Outcome.STORAGE);
        }
        Combo combo = validCombo(key);
        if (combo == null) return UpgradeResult.of(UpgradeResult.Outcome.GONE);
        if (!flags(plugin).tell(Key.COMBOS, player, key)) return UpgradeResult.of(UpgradeResult.Outcome.AREA_DENIED);
        if (!combo.type.supports(upgrade)) return UpgradeResult.of(UpgradeResult.Outcome.UNSUPPORTED);
        if (!mayUpgradeWarpPad(player, combo)) return UpgradeResult.of(UpgradeResult.Outcome.NO_PERMISSION);
        int currentLevel = combo.level(upgrade);
        if (currentLevel >= maxLevel(combo.type, upgrade)) return new UpgradeResult(UpgradeResult.Outcome.MAXED, currentLevel, 0);
        int cost = upgradeCost(combo.type, upgrade, currentLevel);
        if (expectedLevel >= 0 && (currentLevel != expectedLevel || cost != expectedCost))
            return new UpgradeResult(UpgradeResult.Outcome.CHANGED, currentLevel, cost);
        if (!combo.upgrade(upgrade, maxLevel(combo.type, upgrade), () -> takeExperience(player, cost)))
            return new UpgradeResult(UpgradeResult.Outcome.NEED_XP, currentLevel, cost);
        queueSave();
        plugin.structuresChanged(combo.owner());
        DebugMessages.low("[ComboManager] Upgrade applied: " + combo.type.configKey
                + "/" + upgrade.configKey + " level=" + combo.level(upgrade));
        if (announce) {
            player.playSound(player.getLocation(), Sound.BLOCK_ANVIL_USE, 0.7F, 1.35F);
            lang.send(player, "upgrade.done", "upgrade", lang.plain(player, combo.type.upgradeNameKey(upgrade)),
                    "level", combo.level(upgrade), "cost", cost);
        }
        return new UpgradeResult(UpgradeResult.Outcome.DONE, combo.level(upgrade), cost);
    }

    /** Chat button: permissions, state and distance are checked on click. */
    private void openComboFromChat(Player player, BlockKey key) {
        if (!player.hasPermission("blockintegrations.combos")) {
            plugin.lang().send(player, "combo.no-use");
            return;
        }
        Combo combo = validCombo(key);
        if (combo == null) {
            plugin.lang().send(player, "combo.incomplete");
            return;
        }
        if (!featureOn(combo.type) || !enabled && !hasOwnMenu(combo.type)) { plugin.lang().send(player, "feature-off"); return; }
        if (ChatLinks.near(plugin, player, key, "chat.too-far.combo")) openMenu(player, combo);
    }

    private void openMenu(Player player, Combo combo) {
        Lang lang = plugin.lang();
        BlockKey key = combo.key;
        boolean slimeField = combo.type == ComboType.LAUNCHER && SlimeFieldStructure.complete(loadedControl(key));
        String title = lang.plain(player, slimeField ? "combo.slime-field.name" : combo.type.nameKey());
        List<DialogButton> buttons = new ArrayList<>();
        List<DialogBody> body = new ArrayList<>();
        body.add(DialogBody.plainMessage(lang.component(player, "combo.dialog.header", "name", title, "max", maximumLevel)));
        if (slimeField) body.add(DialogBody.plainMessage(lang.component(player, "combo.slime-field.info")));
        if (enabled) for (ComboUpgrade upgrade : ComboUpgrade.values()) if (combo.type.supports(upgrade)) { // combos.enabled: upgrades
            int top = maxLevel(combo.type, upgrade);
            if (top <= 0) continue; // a path this server's settings leave without levels (2.51.0)
            int shown = Math.min(combo.level(upgrade), top); int cost = shown >= top ? 0 : upgradeCost(combo.type, upgrade, shown);
            String upgradeName = lang.plain(player, combo.type.upgradeNameKey(upgrade));
            String value = upgradeValue(player, combo.type, upgrade, shown);
            body.add(DialogBody.plainMessage(shown >= top
                    ? lang.component(player, "combo.dialog.line-max", "upgrade", upgradeName, "level", shown, "max", top, "value", value)
                    : lang.component(player, "combo.dialog.line", "upgrade", upgradeName, "level", shown, "max", top, "value", value, "cost", cost)));
            if (shown < top && mayUpgradeWarpPad(player, combo)) {
                Component label = lang.component(player, "combo.dialog.button", "upgrade", upgradeName, "cost", cost);
                java.util.function.BiConsumer<Player, Vystorm.vystorm_core.compat.dialog.DialogResponseView> action =
                        (p, r) -> upgradeCombo(p, key, upgrade, shown, cost);
                buttons.add(new DialogButton(label, combo.type == ComboType.WARP_PAD && upgrade == ComboUpgrade.RANGE
                        ? lang.component(player, "combo.warp-pad.dialog.distance-tooltip",
                                "from", warpReachAt(shown), "to", warpReachAt(shown + 1), "max", warpReachAt(maximumLevel))
                        : upgrade == ComboUpgrade.RANGE && !combo.type.fuelMachine() && !combo.type.liftOrGripper() ? Component.text(upgradeValue(player, combo.type, upgrade, shown + 1)) : null, action));
            }
        }
        if (enabled && BlockIntegrations.enabled(plugin, Feature.BLUEPRINTS) && player.hasPermission("blockintegrations.combos.upgrade")) {
            ComboPrint mine = blueprintOf(combo);
            buttons.add(new DialogButton(lang.component(player, "blueprint.save"), lang.component(player, "blueprint.save-hover"),
                    (p, r) -> { p.getPersistentDataContainer().set(blueprintKey(mine.type()), org.bukkit.persistence.PersistentDataType.STRING, new com.google.gson.Gson().toJson(mine)); lang.send(p, "blueprint.saved"); }));
            ComboPrint print = blueprint(player, combo.type);
            if (print != null && print.type() == combo.type) {
                List<ComboUpgrade> steps = MachineBlueprints.steps(print.levels(), mine.levels());
                boolean profile = combo.type == ComboType.HARVESTER && print.profile() != combo.harvestProfile() && mayManage(player, combo);
                boolean automatic = combo.type == ComboType.VACUUM && print.automatic() != combo.automatic() && mayManage(player, combo)
                        && automation.on();
                if (!steps.isEmpty() || profile || automatic) {
                    long total = MachineBlueprints.cost(steps, mine.levels(), (u, l) -> upgradeCost(combo.type, u, l));
                    buttons.add(new DialogButton(lang.component(player, "blueprint.apply", "steps", steps.size(), "cost", total),
                            lang.component(player, "blueprint.apply-hover"), (p, r) -> applyBlueprint(p, key)));
                }
            }
        }
        if (combo.type == ComboType.HARVESTER) {
            body.add(DialogBody.plainMessage(lang.component(player, "harvest-profile.current",
                    "profile", lang.plain(player, combo.harvestProfile().nameKey()))));
            if (mayManage(player, combo)) buttons.add(new DialogButton(lang.component(player, "harvest-profile.open"),
                    (p, r) -> openHarvestProfiles(p, combo)));
            // 2.49.0: the harvester's own inventory, first in the menu
            if (storage.enabled() || storage.hasItems(key)) {
                int used = storage.used(key), slots = storage.sizeFor(key);
                body.add(DialogBody.plainMessage(lang.component(player, "harvester-storage.line", "used", used, "slots", slots)));
                if (mayOpenStorage(player, combo))
                    buttons.add(0, new DialogButton(lang.component(player, "harvester-storage.button", "used", used, "slots", slots),
                            lang.component(player, "harvester-storage.button-tooltip"), (p, r) -> openStorage(p, key)));
            }
        }
        if (combo.type == ComboType.VACUUM) addAutomaticLines(player, combo, body, buttons);
        if (combo.type.fuelMachine()) fuelMachines.addMenu(player, combo, body, buttons);
        if (combo.type.liftOrGripper()) liftGripper.addMenu(player, combo, body, buttons);
        if (combo.type == ComboType.WARP_PAD) {
            body.add(DialogBody.plainMessage(lang.component(player, "combo.warp-pad.dialog.name", "name", warpName(player, combo))));
            body.add(DialogBody.plainMessage(lang.component(player, "combo.warp-pad.dialog.use",
                    "guests", combo.owner() == null ? 0 : warpGuests(combo.owner()).size(), "pad_guests", combo.padGuests().size())));
            body.add(DialogBody.plainMessage(lang.component(player, !warpPublicOn && combo.publicPad() ? "combo.warp-pad.dialog.public-off"
                    : isPublic(combo) ? "combo.warp-pad.dialog.public-yes" : "combo.warp-pad.dialog.public-no",
                    "owner", ownerName(combo.owner()))));
            if (enabled && !mayUpgradeWarpPad(player, combo))
                body.add(DialogBody.plainMessage(lang.component(player, "combo.warp-pad.dialog.owner-upgrades")));
            if (mayManage(player, combo)) {
                buttons.add(new DialogButton(lang.component(player, "combo.warp-pad.dialog.rename"),
                        lang.component(player, "combo.warp-pad.dialog.rename-tooltip"), (p, r) -> promptRename(p, key)));
                if (warpPublicOn || combo.publicPad()) {
                    boolean makePublic = !combo.publicPad();
                    buttons.add(new DialogButton(lang.component(player, makePublic ? "combo.warp-pad.dialog.make-public" : "combo.warp-pad.dialog.make-private"),
                            lang.component(player, makePublic ? "combo.warp-pad.dialog.make-public-tooltip" : "combo.warp-pad.dialog.make-private-tooltip",
                                    "max", warpPublicPerPlayer < 0 ? "∞" : Integer.toString(warpPublicPerPlayer)),
                            (p, r) -> openPublicConfirm(p, key, makePublic)));
                }
                buttons.add(new DialogButton(lang.component(player, "combo.warp-pad.dialog.share"),
                        lang.component(player, "combo.warp-pad.dialog.share-tooltip"), (p, r) -> openSharePage(p, key, 0)));
            }
        }
        if (combo.type == ComboType.XP_COLLECTOR) {
            body.add(DialogBody.plainMessage(lang.component(player, "combo.xp-collector.dialog.stored",
                    "stored", combo.storedXp(), "capacity", xpCapacity(combo))));
            if (mayManage(player, combo) && combo.storedXp() > 0) {
                buttons.add(new DialogButton(lang.component(player, "combo.xp-collector.dialog.take-level"),
                        (p, r) -> takeXp(p, key, false)));
                buttons.add(new DialogButton(lang.component(player, "combo.xp-collector.dialog.take-all", "stored", combo.storedXp()),
                        (p, r) -> takeXp(p, key, true)));
            } else if (!mayManage(player, combo)) {
                body.add(DialogBody.plainMessage(lang.component(player, "combo.xp-collector.dialog.owner-only")));
            }
        }
        // the player's own chest order for sorters and vacuums (2.47.0; /bi chestpriority as a menu)
        if ((combo.type == ComboType.SORTER || combo.type == ComboType.VACUUM) && BlockIntegrations.enabled(plugin, Feature.SORT_LOCKS))
            buttons.add(new DialogButton(lang.component(player, "chest-priority.menu.button"),
                    lang.component(player, "chest-priority.menu.tooltip"), (p, r) -> plugin.openChestPriorities(p)));
        plugin.addWebButton(buttons, player, "combo/" + key.webId());
        buttons.add(PortableMenuButtons.back(plugin.core(), plugin::openBlockGuideMenu));
        buttons.add(PortableMenuButtons.home(plugin.core()));
        plugin.core().dialogs().open(plugin.host(), player, new DialogRequest(lang.component(player, "combo.dialog.title", "name", title),
                body, List.of(), buttons,
                p -> p.isOnline() && p.hasPermission("blockintegrations.combos") && validCombo(key) == combo
                        && (!slimeField || SlimeFieldStructure.complete(loadedControl(key))),
                () -> {}, BlockIntegrations.CLOSE_LABEL, 3));
    }

    private boolean canEditHarvestProfile(Player player, Combo combo) {
        return harvesterEnabled && player.isOnline()
                && player.hasPermission("blockintegrations.combos") && combo.type == ComboType.HARVESTER
                && validCombo(combo.key) == combo && mayManage(player, combo);
    }

    private void openHarvestProfiles(Player player, Combo combo) {
        if (!canEditHarvestProfile(player, combo)) {
            plugin.lang().send(player, "harvest-profile.unavailable");
            return;
        }
        if (!ChatLinks.near(plugin, player, combo.key, "chat.too-far.combo")) return;
        Lang lang = plugin.lang();
        List<DialogButton> buttons = new ArrayList<>();
        for (HarvestProfile profile : HarvestProfile.values()) {
            buttons.add(new DialogButton(lang.component(player, profile.nameKey()),
                    lang.component(player, "harvest-profile.details." + profile.key),
                    (p, r) -> {
                        if (setHarvestProfile(p, combo, profile)) openHarvestProfiles(p, combo);
                    }));
        }
        buttons.add(PortableMenuButtons.back(plugin.core(), p -> openComboFromChat(p, combo.key)));
        plugin.core().dialogs().open(plugin.host(), player, new DialogRequest(lang.component(player, "harvest-profile.title"),
                List.of(DialogBody.plainMessage(lang.component(player, "harvest-profile.current",
                                "profile", lang.plain(player, combo.harvestProfile().nameKey()))),
                        DialogBody.plainMessage(lang.component(player, "harvest-profile.help"))),
                List.of(), buttons, p -> canEditHarvestProfile(p, combo), () -> {}, BlockIntegrations.CLOSE_LABEL, 2));
    }

    /**
     * Machine groups in the dashboard: the owner pauses or resumes a harvester from anywhere. Same rights as the
     * profile dialog, but no distance check. Quiet (the group page reports the count).
     */
    boolean setHarvestProfileRemote(Player player, Combo combo, HarvestProfile profile) {
        if (combo == null || !canEditHarvestProfile(player, combo)) return false;
        combo.harvestProfile(profile);
        queueSave();
        return true;
    }

    /** Recheck the actual machine, owner and distance when a dialog action arrives. */
    boolean setHarvestProfile(Player player, Combo combo, HarvestProfile profile) {
        if (!canEditHarvestProfile(player, combo)) {
            plugin.lang().send(player, "harvest-profile.unavailable");
            return false;
        }
        if (!ChatLinks.near(plugin, player, combo.key, "chat.too-far.combo")) return false;
        combo.harvestProfile(profile);
        queueSave();
        plugin.lang().send(player, "harvest-profile.changed", "profile", plugin.lang().plain(player, profile.nameKey()));
        return true;
    }

    private String upgradeValue(CommandSender viewer, ComboType type, ComboUpgrade upgrade, int level) {
        return upgradeValue(plugin.lang().language(viewer), type, upgrade, level);
    }

    private String upgradeValue(String viewer, ComboType type, ComboUpgrade upgrade, int level) {
        Lang lang = plugin.lang();
        if (type.fuelMachine()) return fuelMachines.upgradeValue(viewer, type, upgrade, level);
        if (type.liftOrGripper()) return liftGripper.upgradeValue(viewer, type, upgrade, level);
        if (type == ComboType.WARP_PAD && upgrade == ComboUpgrade.RANGE)
            return lang.plain(viewer, "combo.value.blocks", "blocks", WarpPads.reach(warpBaseDistance, warpDistancePerLevel, level));
        if (type == ComboType.XP_COLLECTOR && upgrade == ComboUpgrade.POWER)
            return lang.plain(viewer, "combo.value.xp", "points", XpCollector.capacity(xpBaseCapacity, xpCapacityPerLevel, level));
        if (type == ComboType.HEAL) {
            return switch (upgrade) {
                case RANGE -> lang.plain(viewer, "combo.value.aura", "blocks", ComboScaling.range(healAuraRadius, level,
                        rangeBlocksPerLevel));
                case POWER -> lang.plain(viewer, "combo.value.hearts", "hearts", decimal(viewer, ComboScaling.power(healAmount, level,
                        powerPerLevel.getOrDefault(type, 0.0D)) / 2.0D));
                case COOLDOWN -> lang.plain(viewer, "combo.value.heal-cooldown",
                        "pulse", decimal(viewer, ComboScaling.cooldown(healPulseCooldownTicks, level,
                                cooldownReductionPerLevel, minimumCooldownTicks) / 20.0D),
                        "damage", decimal(viewer, ComboScaling.cooldown(healDamageCooldownTicks, level,
                                cooldownReductionPerLevel, minimumCooldownTicks) / 20.0D));
                case DURATION -> "-";
            };
        }
        return switch (upgrade) {
            case RANGE -> lang.plain(viewer, "combo.value.blocks", "blocks", ComboScaling.range(plugin.comboBaseRange(type), level,
                    rangeBlocksPerLevel));
            case POWER -> lang.plain(viewer, "combo.value.velocity", "value", decimal(viewer, ComboScaling.power(plugin.comboBasePower(type), level,
                    powerPerLevel.getOrDefault(type, 0.0D))));
            case DURATION -> lang.plain(viewer, "combo.value.seconds", "value", decimal(viewer, ComboScaling.duration(plugin.comboBaseDuration(type), level,
                    durationTicksPerLevel) / 20.0D));
            case COOLDOWN -> lang.plain(viewer, "combo.value.seconds", "value", decimal(viewer, ComboScaling.cooldown(plugin.comboBaseCooldown(type), level,
                    cooldownReductionPerLevel, minimumCooldownTicks) / 20.0D));
        };
    }

    private Combo recognize(Block control) {
        ComboType detected = ComboType.detect(control);
        BlockKey key = BlockKey.of(control);
        Combo existing = combos.get(key);
        if (detected != null && !typeEnabled(detected)) return null;
        if (detected == null) {
            if (existing != null && !existing.type.isControl(control.getType())) {
                combos.remove(key);
                spillContents(existing);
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

    private Combo validCombo(BlockKey key) {
        Combo combo = combos.get(key);
        Block control = loadedControl(key);
        if (combo == null || control == null || ComboType.detect(control) != combo.type) {
            if (combo != null && control != null && !combo.type.isControl(control.getType())) {
                combos.remove(key);
                spillContents(combo);
                queueSave();
                plugin.structuresChanged(combo.owner());
            }
            return null;
        }
        return combo;
    }

    private int level(Block control, ComboType expectedType, ComboUpgrade upgrade) {
        if (!enabled || !expectedType.supports(upgrade)) {
            return 0;
        }
        Combo combo = combos.get(BlockKey.of(control));
        if (combo == null || combo.type != expectedType || !expectedType.matches(control)) {
            return 0;
        }
        return Math.min(combo.level(upgrade), maxLevel(expectedType, upgrade));
    }

    /** Forgets machines whose control block is gone; each one is checked on the thread of its chunk. */
    private void validateLoadedCombos() {
        for (Combo combo : List.copyOf(combos.values())) {
            if (!Places.loaded(combo.key)) continue;
            places.at(combo.key, () -> {
                Block control = loadedControl(combo.key);
                if (control != null && !combo.type.isControl(control.getType()) && combos.remove(combo.key, combo)) {
                    spillContents(combo);
                    queueSave();
                }
            });
        }
    }

    /** {@code null} when not loaded, and on Folia also when another thread owns the chunk (it counts as unloaded there). */
    private Block loadedControl(BlockKey key) {
        World world = Bukkit.getWorld(key.worldId());
        if (world == null || !world.isChunkLoaded(key.chunkX(), key.chunkZ()) || !Places.mine(key)) {
            return null;
        }
        return world.getBlockAt(key.x(), key.y(), key.z());
    }

    private void loadSettings() {
        FileConfiguration config = plugin.getConfig();
        enabled = BlockIntegrations.enabled(plugin, Feature.COMBO_UPGRADES);
        tracking = BlockIntegrations.enabled(plugin, Feature.BLOCKS);
        healEnabled = BlockIntegrations.enabled(plugin, Feature.HEAL);
        harvesterEnabled = BlockIntegrations.enabled(plugin, Feature.HARVESTER);
        guardEnabled = BlockIntegrations.enabled(plugin, Feature.MACHINE_GUARD);
        storage.slots(config.getInt("combos.harvester.storage-slots", HarvesterStorage.DEFAULT_SLOTS));
        if (plugin.lang() != null) storage.title(plugin.lang().text(Bukkit.getConsoleSender(), "harvester-storage.title", "name",
                plugin.lang().plain(Bukkit.getConsoleSender(), ComboType.HARVESTER.nameKey())));
        maximumLevel = Math.max(1, Math.min(10,
                config.getInt("combos.upgrades.maximum-level", 10)));
        rangeBlocksPerLevel = Math.max(0, Math.min(5,
                config.getInt("combos.scaling.range-blocks-per-level", 1)));
        durationTicksPerLevel = Math.max(0, Math.min(200,
                config.getInt("combos.scaling.duration-ticks-per-level", 10)));
        cooldownReductionPerLevel = bounded(config.getDouble(
                "combos.scaling.cooldown-reduction-per-level", 0.05D), 0.0D, 0.1D);
        minimumCooldownTicks = Math.max(0L, config.getLong(
                "combos.scaling.minimum-cooldown-ticks", 5L));

        powerPerLevel.put(ComboType.LAUNCHER, bounded(config.getDouble(
                "combos.scaling.power-per-level.launcher", 0.08D), 0.0D, 1.0D));
        powerPerLevel.put(ComboType.BOOSTER, bounded(config.getDouble(
                "combos.scaling.power-per-level.booster", 0.05D), 0.0D, 1.0D));
        powerPerLevel.put(ComboType.FLOAT_LAUNCHER, bounded(config.getDouble(
                "combos.scaling.power-per-level.float-launcher", 0.08D), 0.0D, 1.0D));
        powerPerLevel.put(ComboType.HEAL, bounded(config.getDouble(
                "combos.scaling.power-per-level.heal", 0.50D), 0.0D, 4.0D));

        healAmount = bounded(config.getDouble("combos.heal.amount", 1.0D), 0.1D, 20.0D);
        healAuraRadius = Math.max(1, Math.min(32,
                config.getInt("combos.heal.aura-radius", 3)));
        healPulseCooldownTicks = Math.max(1L,
                config.getLong("combos.heal.pulse-cooldown-ticks", 60L));
        healDamageCooldownTicks = Math.max(0L,
                config.getLong("combos.heal.damage-cooldown-ticks", 100L));
        healMinimumDistance = Math.max(1, Math.min(64,
                config.getInt("combos.heal.minimum-distance", 10)));
        healTaskPeriodTicks = Math.max(1L, Math.min(20L,
                config.getLong("combos.heal.task-period-ticks", 5L)));
        healParticles = config.getBoolean("combos.heal.play-particles", true);
        healSound = config.getBoolean("combos.heal.play-sound", true);

        warpPadsEnabled = BlockIntegrations.enabled(plugin, Feature.WARP_PADS);
        warpBaseDistance = Math.max(8, Math.min(100_000, config.getInt("combos.warp-pad.base-distance", WarpPads.DEFAULT_BASE_DISTANCE)));
        warpDistancePerLevel = Math.max(0, Math.min(10_000, config.getInt("combos.warp-pad.distance-per-level", WarpPads.DEFAULT_DISTANCE_PER_LEVEL)));
        warpMaxPerPlayer = Math.max(0, Math.min(1000, config.getInt("combos.warp-pad.max-per-player", 10)));
        warpPublicOn = BlockIntegrations.enabled(plugin, Feature.WARP_PADS_PUBLIC);
        warpPublicPerPlayer = Math.max(-1, Math.min(1000, config.getInt("combos.warp-pad.public.max-per-player", WarpPads.DEFAULT_PUBLIC_PER_PLAYER)));
        warpParticles = config.getBoolean("combos.warp-pad.play-particles", true);
        xpCollectorsEnabled = BlockIntegrations.enabled(plugin, Feature.XP_COLLECTOR);
        xpBaseCapacity = Math.max(10, Math.min(1_000_000, config.getInt("combos.xp-collector.capacity", 1500)));
        xpCapacityPerLevel = Math.max(0, Math.min(1_000_000, config.getInt("combos.xp-collector.capacity-per-level", 1500)));
        xpPlayerSafeRadius = bounded(config.getDouble("combos.xp-collector.player-safe-radius", 3.0D), 0.0D, 16.0D);
        xpParticles = config.getBoolean("combos.xp-collector.play-particles", true);

        for (ComboUpgrade upgrade : ComboUpgrade.values()) {
            List<Integer> costs = new ArrayList<>(config.getIntegerList(
                    "combos.upgrades." + upgrade.configKey + "-costs"));
            if (costs.isEmpty()) {
                costs = new ArrayList<>(defaultCosts(upgrade));
            }
            costs.replaceAll(cost -> Math.max(0, cost));
            upgradeCosts.put(upgrade, List.copyOf(costs));
        }
    }

    private void startHarvestTask() {
        if (harvestTask != null) {
            harvestTask.cancel();
            harvestTask = null;
        }
        if (drainTask != null) {
            drainTask.cancel();
            drainTask = null;
        }
        nextHarvest.clear();
        if (harvesterEnabled) {
            scheduleHarvest(40L);
            drainTask = tasks.timer(HOPPER_PERIOD_TICKS, HOPPER_PERIOD_TICKS, this::drainStorages);
        }
    }

    /** Composter harvesters: one pass per combo whenever its (upgradable) cooldown has passed. */
    private void scheduleHarvest(long delay) {
        harvestTask = tasks.later(delay, () -> scheduleHarvest(harvestCrops()));
    }

    /**
     * One pass: each harvester whose cooldown is over harvests on the thread of its chunk. On Paper that is inline and
     * the next pass comes when the earliest cooldown ends; on Folia the harvesters report their cooldowns a tick later,
     * so the pass runs at least once a second, as it always did at the latest.
     */
    private long harvestCrops() {
        long now = Places.tick(plugin);
        java.util.concurrent.atomic.AtomicLong nextPass = new java.util.concurrent.atomic.AtomicLong(now + 20);
        for (Combo combo : List.copyOf(combos.values())) {
            if (combo.type != ComboType.HARVESTER) continue;
            Long due = nextHarvest.get(combo.key);
            if (due != null && now < due) { nextPass.accumulateAndGet(due, Math::min); continue; }
            places.due(combo.key, combo.key, () -> harvest(combo, now, nextPass));
        }
        nextHarvest.keySet().retainAll(combos.keySet());
        return nextPass.get() - now;
    }

    /** One harvester, on the thread of its chunk. */
    private void harvest(Combo combo, long now, java.util.concurrent.atomic.AtomicLong nextPass) {
        if (combos.get(combo.key) != combo) return;
        Block control = loadedControl(combo.key);
        // composter blown up or pushed away (no break event): forget the machine and drop its storage at once
        if (control != null && !ComboType.HARVESTER.isControl(control.getType())) {
            validCombo(combo.key);
            return;
        }
        if (combo.harvestProfile() == HarvestProfile.PAUSED) return;
        if (control == null || !ComboType.HARVESTER.matches(control)) return;
        if (!flags(plugin).allowed(Key.HARVESTER, control.getLocation())) return;
        long next = now + Math.max(1, cooldown(control, ComboType.HARVESTER, plugin.comboBaseCooldown(ComboType.HARVESTER)));
        nextHarvest.put(combo.key, next);
        nextPass.accumulateAndGet(next, Math::min);
        org.bukkit.inventory.Inventory own = storage.forHarvest(combo.key);
        int harvested = Harvester.run(plugin.core(), control, range(control, ComboType.HARVESTER, plugin.comboBaseRange(ComboType.HARVESTER)),
                plugin.harvestParticles(), plugin.harvestPauseWhenFull(), combo.harvestProfile(), Harvester.Particles.core(plugin), own);
        if (harvested > 0 && own != null) queueStorageSave();
    }

    private void startHealTask() {
        if (healTask != null) {
            healTask.cancel();
            healTask = null;
        }
        if (healEnabled) {
            healTask = tasks.timer(healTaskPeriodTicks, healTaskPeriodTicks, this::healPlayers);
        }
    }

    /** Each player on his own thread; heal blocks another thread owns are too far away to count there (Folia). */
    private void healPlayers() {
        tasks.eachPlayer(this::healPlayer);
    }

    private void healPlayer(Player player) {
        {
            if (player.isDead() || !player.hasPermission("blockintegrations.use")) {
                return;
            }
            Block control = findHealingAura(player);
            if (control == null) {
                return;
            }
            long currentTick = Places.tick(plugin);
            int cooldownLevel = level(control, ComboType.HEAL, ComboUpgrade.COOLDOWN);
            long damageCooldown = ComboScaling.cooldown(healDamageCooldownTicks,
                    cooldownLevel, cooldownReductionPerLevel, minimumCooldownTicks);
            Long damagedAt = lastDamageTick.get(player.getUniqueId());
            if (damagedAt != null && currentTick - damagedAt < damageCooldown) {
                return;
            }
            long pulseCooldown = ComboScaling.cooldown(healPulseCooldownTicks,
                    cooldownLevel, cooldownReductionPerLevel, minimumCooldownTicks);
            Long healedAt = lastHealTick.get(player.getUniqueId());
            if (healedAt != null && currentTick - healedAt < pulseCooldown) {
                return;
            }
            AttributeInstance maximumHealth = player.getAttribute(plugin.core().compat().server().attribute("max_health", "generic.max_health"));
            if (maximumHealth == null || player.getHealth() <= 0.0D
                    || player.getHealth() >= maximumHealth.getValue()) {
                return;
            }
            double amount = power(control, ComboType.HEAL, healAmount);
            player.setHealth(Math.min(maximumHealth.getValue(), player.getHealth() + amount));
            lastHealTick.put(player.getUniqueId(), currentTick);
            if (healParticles) {
                plugin.core().particle().spawn(Particle.HEART,
                        control.getLocation().add(0.5D, 1.15D, 0.5D),
                        3, 0.25D, 0.15D, 0.25D, 0.0D, null);
            }
            if (healSound) {
                player.playSound(player.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME,
                        0.45F, 1.55F);
            }
        }
    }

    private Block findHealingAura(Player player) {
        Block closest = null;
        double closestDistanceSquared = Double.MAX_VALUE;
        for (Combo combo : List.copyOf(combos.values())) {
            if (combo.type != ComboType.HEAL
                    || !combo.key.worldId().equals(player.getWorld().getUID())) {
                continue;
            }
            Block control = loadedControl(combo.key);
            if (control == null || !ComboType.HEAL.matches(control)) {
                continue;
            }
            int radius = range(control, ComboType.HEAL, healAuraRadius);
            double distanceSquared = player.getLocation().distanceSquared(
                    control.getLocation().add(0.5D, 1.0D, 0.5D));
            if (distanceSquared <= (double) radius * radius
                    && distanceSquared < closestDistanceSquared && flags(plugin).allowed(Key.HEAL_BLOCK, control.getLocation())) {
                closest = control;
                closestDistanceSquared = distanceSquared;
            }
        }
        return closest;
    }

    private Block completedHealControl(Block placed) {
        if (ComboType.HEAL.matches(placed)) {
            return placed;
        }
        Block above = placed.getRelative(0, 1, 0);
        return ComboType.HEAL.matches(above) ? above : null;
    }

    private boolean hasNearbyHealBlock(Block control) {
        BlockKey currentKey = BlockKey.of(control);
        for (Combo combo : combos.values()) {
            if (combo.type != ComboType.HEAL || combo.key.equals(currentKey)
                    || !combo.key.worldId().equals(currentKey.worldId())) {
                continue;
            }
            if (ComboScaling.tooClose(currentKey.x(), currentKey.y(), currentKey.z(),
                    combo.key.x(), combo.key.y(), combo.key.z(), healMinimumDistance)) {
                return true;
            }
        }

        World world = control.getWorld();
        int minimumSquared = healMinimumDistance * healMinimumDistance;
        for (int x = -healMinimumDistance + 1; x < healMinimumDistance; x++) {
            for (int y = -healMinimumDistance + 1; y < healMinimumDistance; y++) {
                int blockY = control.getY() + y;
                if (blockY < world.getMinHeight() || blockY >= world.getMaxHeight()) {
                    continue;
                }
                for (int z = -healMinimumDistance + 1; z < healMinimumDistance; z++) {
                    int distanceSquared = x * x + y * y + z * z;
                    if (distanceSquared == 0 || distanceSquared >= minimumSquared) {
                        continue;
                    }
                    int blockX = control.getX() + x;
                    int blockZ = control.getZ() + z;
                    if (!Places.readable(world, blockX >> 4, blockZ >> 4)) {
                        continue;
                    }
                    if (ComboType.HEAL.matches(world.getBlockAt(blockX, blockY, blockZ))) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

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

    private void loadCombos() {
        loadCombos(store.load());
    }

    private void loadCombos(CombosState state) {
        combos.clear();
        warpGuests.clear();
        for (Map.Entry<String, List<String>> access : state.warpAccess().entrySet()) {
            try {
                java.util.Set<UUID> guests = new java.util.concurrent.CopyOnWriteArraySet<>();
                if (access.getValue() != null) for (String guest : access.getValue()) guests.add(UUID.fromString(guest));
                if (!guests.isEmpty()) warpGuests.put(UUID.fromString(access.getKey()), guests);
            } catch (RuntimeException exception) {
                DebugMessages.mid("[BlockIntegrations/ComboManager] Invalid warp pad access entry in combos.json: " + access.getKey());
            }
        }
        for (Map.Entry<String, ComboRecord> saved : state.combos().entrySet()) {
            try {
                BlockKey key = BlockKey.parse(saved.getKey());
                ComboRecord record = saved.getValue();
                ComboType type = ComboType.byConfigKey(record.type() == null ? "" : record.type());
                if (type == null) {
                    throw new IllegalArgumentException("unknown type");
                }
                Map<ComboUpgrade, Integer> levels = new EnumMap<>(ComboUpgrade.class);
                for (ComboUpgrade upgrade : ComboUpgrade.values()) {
                    levels.put(upgrade, record.levels().getOrDefault(upgrade.configKey, 0));
                }
                Combo loaded = new Combo(key, type, levels, 10);
                if (record.owner() != null && !record.owner().isBlank()) loaded.owner(UUID.fromString(record.owner()));
                if (type == ComboType.WARP_PAD) {
                    loaded.name(WarpPads.cleanName(record.name()));
                    loaded.publicPad(Boolean.TRUE.equals(record.publicPad()));
                    if (record.guests() != null) for (String guest : record.guests()) {
                        try { if (loaded.padGuests().size() < WarpPads.MAX_GUESTS) loaded.padGuests().add(UUID.fromString(guest)); }
                        catch (IllegalArgumentException invalid) {
                            DebugMessages.mid("[BlockIntegrations/ComboManager] Invalid warp pad guest in combos.json: " + saved.getKey());
                        }
                    }
                }
                if (type == ComboType.XP_COLLECTOR && record.xp() != null) loaded.storedXp(record.xp());
                if (type == ComboType.HARVESTER) loaded.harvestProfile(HarvestProfile.parse(record.harvestProfile()));
                if (type == ComboType.VACUUM) loaded.automatic(Boolean.TRUE.equals(record.automatic()));
                combos.put(key, loaded);
            } catch (RuntimeException exception) {
                DebugMessages.mid("[BlockIntegrations/ComboManager] Invalid combination entry in combos.json: " + saved.getKey());
            }
        }
    }

    private void queueSave() {
        if (!plugin.isEnabled() || !saveQueued.compareAndSet(false, true)) {
            return;
        }
        tasks.now(() -> {
            saveQueued.set(false);
            saveCombos();
        });
    }

    private void saveCombos() {
        Map<String, ComboRecord> records = new java.util.LinkedHashMap<>();
        for (Combo combo : combos.values()) {
            Map<String, Integer> levels = new java.util.TreeMap<>();
            for (ComboUpgrade upgrade : ComboUpgrade.values()) {
                if (combo.type.supports(upgrade)) {
                    levels.put(upgrade.configKey, combo.level(upgrade));
                }
            }
            records.put(combo.key.serialize(), new ComboRecord(combo.type.configKey,
                    combo.owner() == null ? null : combo.owner().toString(), levels, combo.name(),
                    combo.type == ComboType.XP_COLLECTOR ? Integer.valueOf(combo.storedXp()) : null,
                    combo.type == ComboType.HARVESTER ? combo.harvestProfile().key : null,
                    combo.type == ComboType.WARP_PAD && combo.publicPad() ? Boolean.TRUE : null,
                    combo.type == ComboType.WARP_PAD ? combo.padGuests().stream().map(UUID::toString).toList() : null,
                    combo.type == ComboType.VACUUM && combo.automatic() ? Boolean.TRUE : null));
        }
        Map<String, List<String>> access = new java.util.TreeMap<>();
        warpGuests.forEach((owner, guests) -> {
            if (!guests.isEmpty()) access.put(owner.toString(), guests.stream().map(UUID::toString).toList());
        });
        store.save(new CombosState(records, access));
    }

    private int upgradeCost(ComboUpgrade upgrade, int currentLevel) {
        List<Integer> costs = upgradeCosts.get(upgrade);
        return costs.get(Math.min(currentLevel, costs.size() - 1));
    }

    private boolean takeExperience(Player player, int cost) {
        if (cost <= 0 || player.getGameMode() == GameMode.CREATIVE) {
            return true;
        }
        return plugin.core().player().withdrawExperience(player, cost);
    }

    private List<Integer> defaultCosts(ComboUpgrade upgrade) {
        return switch (upgrade) {
            case RANGE -> List.of(50, 75, 110, 150, 200, 275, 375, 500, 650, 850);
            case POWER -> List.of(75, 110, 160, 225, 300, 400, 525, 675, 850, 1050);
            case DURATION -> List.of(60, 90, 130, 180, 250, 335, 440, 570, 725, 900);
            case COOLDOWN -> List.of(50, 80, 120, 170, 230, 310, 410, 530, 675, 850);
        };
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

    private org.bukkit.NamespacedKey blueprintKey(ComboType type) {
        return new org.bukkit.NamespacedKey(plugin.host(), "blueprint-" + type.configKey);
    }

    private ComboPrint blueprint(Player player, ComboType type) {
        String json = player.getPersistentDataContainer().get(blueprintKey(type), org.bukkit.persistence.PersistentDataType.STRING);
        if (json == null || json.length() > 2048) return null;
        try {
            ComboPrint print = new com.google.gson.Gson().fromJson(json, ComboPrint.class);
            if (print == null || print.type() != type || print.profile() == null || print.levels() == null
                    || print.levels().values().stream().anyMatch(rank -> rank == null || rank < 0 || rank > 10)) return null;
            return print;
        } catch (RuntimeException invalid) { return null; }
    }

    private static ComboPrint blueprintOf(Combo combo) {
        EnumMap<ComboUpgrade, Integer> levels = new EnumMap<>(ComboUpgrade.class);
        for (ComboUpgrade upgrade : ComboUpgrade.values()) if (combo.type.supports(upgrade)) levels.put(upgrade, combo.level(upgrade));
        return new ComboPrint(combo.type, levels, combo.harvestProfile(), combo.type == ComboType.VACUUM && combo.automatic());
    }

    /** Raises this combo to the player's blueprint, one paid upgrade at a time, and copies the harvest profile. */
    private void applyBlueprint(Player player, BlockKey key) {
        applyBlueprint(player, key, -1);
    }

    private void applyBlueprint(Player player, BlockKey key, int approvedSteps) {
        Lang lang = plugin.lang();
        if (!enabled || !BlockIntegrations.enabled(plugin, Feature.BLUEPRINTS) || !player.hasPermission("blockintegrations.combos.upgrade")) return;
        Combo combo = validCombo(key);
        ComboPrint print = combo == null ? null : blueprint(player, combo.type);
        if (print == null || combo == null || print.type() != combo.type) { lang.send(player, "combo.incomplete"); return; }
        if (!flags(plugin).tell(Key.COMBOS, player, key)) return;
        int done = 0; long spent = 0; UpgradeResult last = null;
        var current = blueprintOf(combo).levels();
        var steps = MachineBlueprints.steps(print.levels(), current);
        int balance = player.getGameMode() == org.bukkit.GameMode.CREATIVE ? Integer.MAX_VALUE : FuelMachines.playerPoints(player);
        int affordable = MachineBlueprints.affordable(steps, current, (u, l) -> upgradeCost(combo.type, u, l), balance);
        if (approvedSteps < 0 && affordable < steps.size()) {
            if (affordable == 0) { lang.send(player, "upgrade.need-xp", "cost", upgradeCost(combo.type, steps.getFirst(), current.getOrDefault(steps.getFirst(), 0))); return; }
            var offeredSteps = steps.subList(0, affordable);
            long offeredCost = MachineBlueprints.cost(offeredSteps, current, (u, l) -> upgradeCost(combo.type, u, l));
            plugin.confirm(player, "blueprint-purchase", lang.component(player, "blueprint-partial", "count", affordable, "total", steps.size(), "cost", offeredCost),
                    p -> ChatLinks.near(plugin, p, key, "chat.too-far.combo"), p -> {
                        Combo live = validCombo(key);
                        if (live != combo || !print.equals(blueprint(p, combo.type)) || !current.equals(blueprintOf(combo).levels())
                                || MachineBlueprints.cost(offeredSteps, current, (u, l) -> upgradeCost(combo.type, u, l)) != offeredCost
                                || p.getGameMode() != org.bukkit.GameMode.CREATIVE && FuelMachines.playerPoints(p) < offeredCost) {
                            lang.send(p, "upgrade.offer-changed");
                            return;
                        }
                        applyBlueprint(p, key, affordable);
                    }, p -> {});
            return;
        }
        int limit = approvedSteps < 0 ? steps.size() : Math.min(approvedSteps, affordable);
        for (ComboUpgrade step : steps.subList(0, limit)) {
            last = applyUpgrade(player, key, step, -1, 0, false);
            if (!last.done()) break;
            done++; spent += last.cost();
        }
        if (done == steps.size() && (last == null || last.done()) && combo.type == ComboType.HARVESTER && mayManage(player, combo) && combo.harvestProfile() != print.profile()) {
            combo.harvestProfile(print.profile());
            queueSave();
        }
        if (done == steps.size() && (last == null || last.done()) && combo.type == ComboType.VACUUM && mayManage(player, combo) && automation.on() && combo.automatic() != print.automatic())
            setAutomatic(player, key, print.automatic());
        if (done > 0) player.playSound(player.getLocation(), Sound.BLOCK_ANVIL_USE, 0.7F, 1.35F);
        if (last == null || last.done()) lang.send(player, "blueprint.applied", "steps", done, "cost", spent);
        else if (last.outcome() == UpgradeResult.Outcome.NEED_XP) lang.send(player, "blueprint.partial", "steps", done, "cost", spent, "need", last.cost());
        else lang.send(player, "blueprint.stopped", "steps", done, "cost", spent);
        Combo after = validCombo(key);
        if (after != null) openMenu(player, after);
    }

    /** Owner or admin: renames warp pads and takes XP out of collectors. Ownerless combos are claimed on first use. */
    private boolean mayManage(Player player, Combo combo) {
        return player.hasPermission(BlockIntegrations.ADMIN_PERMISSION) || player.getUniqueId().equals(combo.owner());
    }

    /** Lodestones and enchanting tables are everyday blocks: no diagnostic without a second structural clue. */
    private static boolean commonControl(ComboType type) {
        return type == ComboType.WARP_PAD || type == ComboType.XP_COLLECTOR || type.fuelMachine() || type.liftOrGripper();
    }

    // ---------------------------------------------------------------------------------------------
    // XP collector

    private int xpCapacity(Combo combo) {
        return XpCollector.capacity(xpBaseCapacity, xpCapacityPerLevel, Math.min(maximumLevel, combo.level(ComboUpgrade.POWER)));
    }

    private void startXpTask() {
        if (xpTask != null) {
            xpTask.cancel();
            xpTask = null;
        }
        if (xpCollectorsEnabled) xpTask = tasks.timer(30L, 10L, this::collectXp);
    }

    /** Every half second: each complete, loaded collector pulls the orbs around it. */
    private void collectXp() {
        XpCollector.Particles effects = XpCollector.Particles.core(plugin, xpParticles);
        for (Combo combo : List.copyOf(combos.values())) {
            if (combo.type != ComboType.XP_COLLECTOR) continue;
            places.due(combo.key, combo.key, () -> {
                Block control = loadedControl(combo.key);
                if (control == null || !ComboType.XP_COLLECTOR.matches(control)) return;
                if (!flags(plugin).allowed(Key.XP_COLLECTOR, control.getLocation())) return;
                int before = combo.storedXp();
                int after = XpCollector.run(plugin.core(), control, range(control, ComboType.XP_COLLECTOR, plugin.comboBaseRange(ComboType.XP_COLLECTOR)),
                        before, xpCapacity(combo), xpPlayerSafeRadius, deathOrbs, effects);
                if (after != before) {
                    combo.storedXp(after);
                    queueXpSave();
                }
            });
        }
    }

    private void queueXpSave() {
        if (!plugin.isEnabled() || !xpSaveQueued.compareAndSet(false, true)) return;
        tasks.later(100L, () -> {
            xpSaveQueued.set(false);
            saveCombos();
        });
    }

    /** A player's death drop is his: XP collectors leave the orbs around the death place alone for a while. */
    /* Stage OBSERVE, registered in handleSharedEvents */
    public void onPlayerDeath(org.bukkit.event.entity.PlayerDeathEvent event) {
        if (event.getDroppedExp() <= 0) return;
        Location at = event.getEntity().getLocation();
        deathOrbs.died(at.getWorld().getUID(), at.getX(), at.getY(), at.getZ(), System.currentTimeMillis());
        tasks.region(at, () -> BukkitFeatures.markDeathOrbs(at));
    }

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

    /**
     * Plain right-click with an empty hand on a harvester's composter opens its storage. Vanilla gives that click no
     * meaning except on a full composter (it hands out bone meal), which stays vanilla; with an item in hand the click
     * composts as before, and sneaking keeps the upgrade menu.
     */
    private boolean tryOpenStorageClick(PlayerInteractEvent event) {
        if (!tracking || !harvesterEnabled || event.getHand() != EquipmentSlot.HAND || event.getAction() != Action.RIGHT_CLICK_BLOCK) return false;
        Player player = event.getPlayer();
        Block block = event.getClickedBlock();
        if (block == null || player.isSneaking() || !VanillaClicks.empty(event.getItem()) || block.getType() != Material.COMPOSTER) return false;
        if (block.getBlockData() instanceof org.bukkit.block.data.Levelled level && level.getLevel() >= level.getMaximumLevel()) return false;
        Combo combo = combos.get(BlockKey.of(block));
        if (combo == null || combo.type != ComboType.HARVESTER || !player.hasPermission("blockintegrations.combos")) return false;
        if (!storage.enabled() && !storage.hasItems(combo.key)) return false;
        if (!flags(plugin).tell(Key.HARVESTER, player, block.getLocation())) return false;
        event.setCancelled(true);
        openStorage(player, combo.key);
        return true;
    }

    /** Owner, admin, or a player the owner shares all warp pads with (the plugin's one owner-wide share list). */
    boolean mayOpenStorage(Player player, Combo combo) {
        return player.hasPermission("blockintegrations.combos") && combo.type == ComboType.HARVESTER
                && HarvesterStorage.mayOpen(player.getUniqueId(), player.hasPermission(BlockIntegrations.ADMIN_PERMISSION), combo.owner(),
                combo.owner() == null ? java.util.Set.of() : warpGuests(combo.owner()));
    }

    /** Checked on every click and drag in the open storage: still allowed, still a harvester, still close by. */
    private boolean mayUseStorage(Player player, BlockKey key) {
        Combo combo = combos.get(key);
        if (combo == null || !player.isOnline() || !mayOpenStorage(player, combo)) return false;
        Location at = player.getLocation();
        if (at.getWorld() == null || !key.worldId().equals(at.getWorld().getUID())) return false;
        return distanceSquared(key, at.getX(), at.getY(), at.getZ()) <= STORAGE_REACH * STORAGE_REACH
                && flags(plugin).allowed(Key.HARVESTER, key);
    }

    /** Opens the shared storage inventory after checking machine, rights and distance. */
    void openStorage(Player player, BlockKey key) {
        Lang lang = plugin.lang();
        Combo combo = validCombo(key);
        if (combo == null || combo.type != ComboType.HARVESTER || !harvesterEnabled) {
            lang.send(player, "harvester-storage.unavailable");
            return;
        }
        if (!flags(plugin).tell(Key.HARVESTER, player, key)) return;
        if (!mayOpenStorage(player, combo)) {
            lang.send(player, "harvester-storage.no-access", "owner", ownerName(combo.owner()));
            return;
        }
        if (!ChatLinks.near(plugin, player, key, "chat.too-far.combo")) return;
        if (storage.inventory(key) == null) {
            lang.send(player, "harvester-storage.unavailable");
            return;
        }
        tasks.entity(player, () -> {
            if (!player.isOnline() || validCombo(key) != combo || !mayOpenStorage(player, combo)) return;
            org.bukkit.inventory.Inventory inventory = storage.inventory(key);
            if (inventory == null) return;
            org.bukkit.inventory.InventoryView view = player.openInventory(inventory);
            if (view == null) return;
            try {
                PlatformAccess.title(view, lang.text(player, "harvester-storage.title", "name", name(player, ComboType.HARVESTER)));
            } catch (RuntimeException unsupported) {
                // the title stays in the server default language
            }
        });
    }

    /** A harvester waits (dashboard "output full"): pausing is on and neither the touching container nor its storage has a free slot. */
    boolean harvesterWaiting(Combo combo, Block control) {
        if (!plugin.harvestPauseWhenFull()) return false;
        var outputs = Harvester.containers(plugin.core(), control);
        if (outputs.isEmpty() && !storage.enabled()) return false;
        boolean outputFull = outputs.stream().allMatch(inv -> TowerLootCapacity.isFull(inv.getStorageContents()));
        return outputFull && storage.full(combo.key);
    }

    private HarvesterStorage.Codec codec() {
        var encoder = plugin.core().data().dataEncoder();
        return new HarvesterStorage.Codec() {
            @Override public String encode(ItemStack item) { return encoder.encodeItem(item); }
            @Override public ItemStack decode(String text) { return encoder.decodeItem(text); }
        };
    }

    private void loadStorage() { loadStorage(storageFile.load()); }

    private void loadStorage(HarvesterStorage.State state) {
        java.util.Set<BlockKey> harvesters = new java.util.HashSet<>();
        for (Combo combo : combos.values()) if (combo.type == ComboType.HARVESTER) harvesters.add(combo.key);
        int orphans = storage.load(state, codec(), harvesters);
        if (orphans > 0) plugin.getLogger().warning(orphans + " item stack(s) in harvester-storage.json belong to harvesters that no longer exist"
                + " (broken while an older version ran); they are left out.");
    }

    /** Batched: a click, a close or a harvest pass saves within two seconds; the file is written off the server thread. */
    private void queueStorageSave() {
        if (!plugin.isEnabled() || !storageSaveQueued.compareAndSet(false, true)) return;
        tasks.later(40L, () -> {
            storageSaveQueued.set(false);
            saveStorage(true);
        });
    }

    /** Snapshot on the server thread (items are encoded here), the write itself asynchronously or at once. */
    private void saveStorage(boolean async) {
        HarvesterStorage.State state = storage.snapshot(codec());
        long revision = ++storageRevision;
        if (async && plugin.isEnabled()) tasks.async(() -> writeStorage(revision, state));
        else writeStorage(revision, state);
    }

    /** An older snapshot written late never replaces a newer one (the shutdown snapshot is always the newest). */
    private synchronized void writeStorage(long revision, HarvesterStorage.State state) {
        if (revision <= storageWritten) return;
        storageWritten = revision;
        storageFile.save(state);
    }

    /** The harvester is gone: its storage is closed for every viewer and drops at the composter, exactly once. */
    private void spillStorage(Combo combo) {
        if (combo.type != ComboType.HARVESTER) return;
        Block control = loadedControl(combo.key);
        if (control == null) return; // stays stored until the next start reports it
        List<ItemStack> items = storage.takeAll(combo.key);
        if (items.isEmpty()) return;
        Location at = control.getLocation().add(0.5D, 0.5D, 0.5D);
        for (ItemStack item : items) control.getWorld().dropItemNaturally(at, item);
        DebugMessages.low("[ComboManager] Harvester removed, dropped " + items.size() + " stored stack(s)");
    }

    /** Every 8 ticks: a hopper touching a harvester takes one item out of its storage, as from a chest above it. */
    private void drainStorages() {
        if (!harvesterEnabled || !tracking) return;
        List<BlockKey> keys = storage.keysWithItems();
        if (keys.isEmpty()) return;
        int count = keys.size(), limit = Math.min(count, DRAIN_PER_RUN), start = Math.floorMod(drainCursor, count);
        drainCursor = start + limit;
        for (int i = 0; i < limit; i++) {
            Combo combo = combos.get(keys.get((start + i) % count));
            if (combo == null || combo.type != ComboType.HARVESTER) continue;
            places.due(combo.key, combo.key, () -> {
                Block control = loadedControl(combo.key);
                if (control == null || !ComboType.HARVESTER.matches(control)) return;
                if (!flags(plugin).allowed(Key.HARVESTER, control.getLocation())) return;
                if (drainInto(combo, control)) queueStorageSave();
            });
        }
    }

    /**
     * One item into each unlocked hopper beside the composter or beside/below the hay bale. A hopper in a protected
     * area the harvester does not stand in, in another city, or where the city plugin denies the owner containers gets
     * nothing. A powered hopper is locked, as in vanilla.
     */
    private boolean drainInto(Combo combo, Block control) {
        MachineReach reach = null;
        boolean moved = false;
        for (Block spot : Harvester.hopperSpots(control)) {
            if (!Places.readable(spot.getWorld(), spot.getX() >> 4, spot.getZ() >> 4) || spot.getType() != Material.HOPPER) continue;
            if (spot.isBlockPowered() || spot.isBlockIndirectlyPowered()) continue;
            if (!(plugin.core().compat().platform().getState(spot, false) instanceof org.bukkit.block.Hopper hopper)) continue;
            if (reach == null) reach = new MachineReach(plugin.core().area().regions(), control.getLocation());
            var here = reach.at(spot.getLocation());
            if (!MachineReach.city(here).equals(reach.city()) || reach.shut(here)) continue;
            if (combo.owner() != null && !ChestAccess.cityAllows(combo.owner(), spot.getLocation())) continue;
            org.bukkit.inventory.Inventory source = storage.inventory(combo.key);
            if (source == null) return moved;
            if (Harvester.pullOne(source, hopper.getInventory(), item -> true)) {
                hopperMoves.incrementAndGet();
                moved = true;
            }
        }
        return moved;
    }

    // ---------------------------------------------------------------------------------------------
    // Automatic item vacuum (2.49.0)

    /** Vacuums switched to automatic (the automation keeps its own schedule). */
    List<Combo> automaticVacuums() {
        List<Combo> out = new ArrayList<>();
        for (Combo combo : combos.values()) if (combo.type == ComboType.VACUUM && combo.automatic()) out.add(combo);
        return out;
    }

    /** The loaded block at a key, or null (never loads a chunk). */
    Block loadedBlock(BlockKey key) {
        return loadedControl(key);
    }

    long automaticCount(UUID owner) {
        if (owner == null) return 0;
        return combos.values().stream().filter(c -> c.type == ComboType.VACUUM && c.automatic() && owner.equals(c.owner())).count();
    }

    /**
     * Owner or admin switches a vacuum's automatic mode; checks the switch, the machine and the per-player limit again.
     * Answers only refusals in chat; the menu shows the new state.
     */
    boolean setAutomatic(Player player, BlockKey key, boolean on) {
        Lang lang = plugin.lang();
        Combo combo = validCombo(key);
        if (combo == null || combo.type != ComboType.VACUUM) {
            lang.send(player, "combo.incomplete");
            return false;
        }
        if (!mayManage(player, combo)) {
            lang.send(player, "vacuum-auto.owner-only");
            return false;
        }
        if (combo.automatic() == on) return true;
        if (on && !automation.on()) {
            lang.send(player, "feature-off");
            return false;
        }
        if (on && combo.owner() == null) {
            // an automatic run acts for the owner (city rights, chest order): an ownerless vacuum is claimed first
            lang.send(player, "vacuum-auto.no-owner");
            return false;
        }
        if (on && automation.limitReached(player.hasPermission(BlockIntegrations.ADMIN_PERMISSION), automaticCount(combo.owner()))) {
            lang.send(player, "vacuum-auto.limit", "max", automation.maxPerPlayer());
            return false;
        }
        combo.automatic(on);
        automation.changed();
        queueSave();
        plugin.structuresChanged(combo.owner());
        return true;
    }

    /** Menu lines of a vacuum's automatic mode. */
    private void addAutomaticLines(Player player, Combo combo, List<DialogBody> body, List<DialogButton> buttons) {
        Lang lang = plugin.lang();
        if (!automation.on()) {
            if (combo.automatic()) body.add(DialogBody.plainMessage(lang.component(player, "vacuum-auto.line-disabled")));
            return;
        }
        String seconds = decimal(player, automation.intervalTicks() / 20.0D);
        body.add(DialogBody.plainMessage(lang.component(player, combo.automatic() ? "vacuum-auto.line-on" : "vacuum-auto.line-off",
                "seconds", seconds)));
        if (combo.automatic()) body.add(DialogBody.plainMessage(lastRunLine(player, combo)));
        if (!mayManage(player, combo)) {
            body.add(DialogBody.plainMessage(lang.component(player, "vacuum-auto.owner-only")));
            return;
        }
        boolean turnOn = !combo.automatic();
        BlockKey key = combo.key;
        buttons.add(0, new DialogButton(lang.component(player, turnOn ? "vacuum-auto.turn-on" : "vacuum-auto.turn-off"),
                lang.component(player, "vacuum-auto.tooltip", "seconds", seconds,
                        "max", automation.maxPerPlayer() <= 0 ? "∞" : Integer.toString(automation.maxPerPlayer())),
                (p, r) -> {
                    setAutomatic(p, key, turnOn);
                    Combo after = validCombo(key);
                    if (after != null) openMenu(p, after);
                }));
    }

    /** "Last automatic run: 3 s ago, 12 items" or "none yet" (also for the dashboard). */
    Component lastRunLine(CommandSender viewer, Combo combo) {
        Lang lang = plugin.lang();
        if (combo.lastAutoRun() < 0) return lang.component(viewer, "vacuum-auto.never");
        Block control = loadedControl(combo.key);
        long now = control == null ? combo.lastAutoRun() : control.getWorld().getGameTime();
        long ago = Math.max(0L, (now - combo.lastAutoRun()) / 20L);
        return lang.component(viewer, "vacuum-auto.last", "ago", ago, "moved", combo.lastAutoMoved());
    }

    /** Extra dashboard detail lines: storage use of a harvester, the automatic state of a vacuum. */
    List<Component> dashboardLines(Player viewer, Combo combo) {
        Lang lang = plugin.lang();
        List<Component> lines = new ArrayList<>();
        if (combo.type == ComboType.HARVESTER && (storage.enabled() || storage.hasItems(combo.key)))
            lines.add(lang.component(viewer, "harvester-storage.line", "used", storage.used(combo.key), "slots", storage.sizeFor(combo.key)));
        if (combo.type == ComboType.VACUUM && combo.automatic()) {
            lines.add(lang.component(viewer, automation.on() ? "vacuum-auto.line-on" : "vacuum-auto.line-disabled",
                    "seconds", decimal(viewer, automation.intervalTicks() / 20.0D)));
            if (automation.on()) lines.add(lastRunLine(viewer, combo));
        }
        if (combo.type.fuelMachine()) lines.addAll(fuelMachines.dashboardLines(viewer, combo));
        if (combo.type.liftOrGripper()) lines.addAll(liftGripper.dashboardLines(viewer, combo));
        return lines;
    }

    /** A machine that is gone spills what it held on top of its block (nothing is lost): XP and the harvester storage. */
    private void spillContents(Combo combo) {
        spillStorage(combo);
        if (combo.type.fuelMachine()) fuelMachines.removed(combo, loadedControl(combo.key));
        if (combo.type.liftOrGripper()) liftGripper.removed(combo);
        if (combo.type != ComboType.XP_COLLECTOR || combo.storedXp() <= 0) return;
        Block control = loadedControl(combo.key);
        int stored = combo.storedXp();
        combo.storedXp(0);
        if (control == null) return;
        XpCollector.spillAt(control.getLocation().add(0.5D, 1.0D, 0.5D), stored);
        DebugMessages.low("[ComboManager] XP collector removed, spilled " + stored + " XP");
    }

    /** Menu button: one level (or everything) for the owner; checked again here on click. */
    private void takeXp(Player player, BlockKey key, boolean all) {
        Combo combo = validCombo(key);
        if (combo == null || combo.type != ComboType.XP_COLLECTOR) {
            plugin.lang().send(player, "combo.incomplete");
            return;
        }
        if (!flags(plugin).tell(Key.XP_COLLECTOR, player, key)) return;
        if (!mayManage(player, combo)) {
            plugin.lang().send(player, "combo.xp-collector.owner-only");
            return;
        }
        if (!ChatLinks.near(plugin, player, key, "chat.too-far.combo")) return;
        int wanted = all ? combo.storedXp() : XpCollector.pointsToNextLevel(player.getExpToLevel(), player.getExp());
        int payout = Math.min(combo.storedXp(), wanted);
        if (payout <= 0) {
            plugin.lang().send(player, "combo.xp-collector.empty");
            return;
        }
        combo.storedXp(combo.storedXp() - payout);
        plugin.core().player().giveExperience(player, payout);
        queueSave();
        player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.5F, 1.4F);
        plugin.lang().send(player, "combo.xp-collector.taken", "points", payout, "left", combo.storedXp());
        openMenu(player, combo);
    }

    // ---------------------------------------------------------------------------------------------
    // Warp pads

    /** The warp pad limit of a player, -1 for none (admins, or max-per-player 0). */
    int warpPadLimit(Player player) {
        return warpMaxPerPlayer <= 0 || player.hasPermission(BlockIntegrations.ADMIN_PERMISSION) ? -1 : warpMaxPerPlayer;
    }

    private boolean warpLimitReached(Player player) {
        if (warpMaxPerPlayer <= 0 || player.hasPermission(BlockIntegrations.ADMIN_PERMISSION)) return false;
        UUID id = player.getUniqueId();
        return combos.values().stream().filter(c -> c.type == ComboType.WARP_PAD && id.equals(c.owner())).count() >= warpMaxPerPlayer;
    }

    /** Pad name, or its coordinates when it has none. */
    String warpName(CommandSender viewer, Combo combo) {
        return combo.name() != null ? combo.name()
                : plugin.lang().plain(viewer, "combo.warp-pad.unnamed", "x", combo.key.x(), "y", combo.key.y(), "z", combo.key.z());
    }

    private void promptRename(Player player, BlockKey key) {
        Combo combo = validCombo(key);
        if (combo == null || combo.type != ComboType.WARP_PAD || !mayManage(player, combo)) {
            plugin.lang().send(player, "combo.warp-pad.not-yours");
            return;
        }
        Lang lang = plugin.lang();
        plugin.core().dialogs().prompt(plugin.host(), player, lang.ref("combo.warp-pad.rename.title"), lang.ref("combo.warp-pad.rename.question"),
                combo.name() == null ? "" : combo.name(), text -> rename(player, key, text), () -> {},
                p -> p.isOnline() && validCombo(key) == combo);
    }

    private void rename(Player player, BlockKey key, String text) {
        Combo combo = validCombo(key);
        if (combo == null || combo.type != ComboType.WARP_PAD || !mayManage(player, combo)) return;
        String name = WarpPads.cleanName(text);
        if (name == null) {
            plugin.lang().send(player, "combo.warp-pad.rename.invalid", "max", WarpPads.MAX_NAME_LENGTH);
            return;
        }
        combo.name(name);
        queueSave();
        plugin.structuresChanged(combo.owner());
        plugin.lang().send(player, "combo.warp-pad.rename.done", "name", name);
    }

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
        openWarpDialog(player, pad);
    }

    /** Public flag that counts: switch on, flag set, an owner (2.46.0). */
    boolean isPublic(Combo pad) {
        return pad.type == ComboType.WARP_PAD && WarpPads.effectivelyPublic(warpPublicOn, pad.publicPad(), pad.owner());
    }

    private WarpPads.Access access(Player player, Combo pad) {
        if (pad.type != ComboType.WARP_PAD) return WarpPads.Access.NONE;
        return WarpPads.access(player.getUniqueId(), pad.owner(), pad.owner() == null ? null : warpGuests.get(pad.owner()),
                pad.padGuests(), isPublic(pad));
    }

    private boolean mayTravel(Player player, Combo pad) {
        return access(player, pad) != WarpPads.Access.NONE;
    }

    /** Warp pads with an owner are upgraded by the owner or an admin only (2.46.0); other combos as before. */
    private boolean mayUpgradeWarpPad(Player player, Combo combo) {
        return combo.type != ComboType.WARP_PAD || combo.owner() == null || mayManage(player, combo);
    }

    private int warpReach(Combo pad) {
        return warpReachAt(pad.level(ComboUpgrade.RANGE));
    }

    private int warpReachAt(int level) {
        return WarpPads.reach(warpBaseDistance, warpDistancePerLevel, Math.min(level, maximumLevel));
    }

    private void openWarpDialog(Player player, Combo source) {
        openWarpDialog(player, source, 0);
    }

    /** The travel menu, {@link WarpPads#PAGE_SIZE} destinations per page; public pads carry a marker. */
    private void openWarpDialog(Player player, Combo source, int requestedPage) {
        Lang lang = plugin.lang();
        if (validCombo(source.key) != source) {
            lang.send(player, "combo.incomplete");
            return;
        }
        if (!mayTravel(player, source)) {
            lang.send(player, "combo.warp-pad.no-access");
            return;
        }
        int reach = warpReach(source);
        List<WarpPads.Destination<Combo>> targets = WarpPads.travelList(source.key, combos.values(), c -> c.key,
                c -> access(player, c), reach);
        if (targets.isEmpty()) {
            lang.send(player, "combo.warp-pad.no-destinations", "blocks", reach);
            return;
        }
        int page = WarpPads.clampPage(requestedPage, targets.size(), WarpPads.PAGE_SIZE);
        int pages = WarpPads.pages(targets.size(), WarpPads.PAGE_SIZE);
        List<DialogBody> body = new ArrayList<>();
        body.add(DialogBody.plainMessage(lang.component(player, "combo.warp-pad.travel.body",
                "name", warpName(player, source), "blocks", reach)));
        if (pages > 1) body.add(DialogBody.plainMessage(lang.component(player, "combo.warp-pad.travel.page",
                "page", page + 1, "pages", pages, "count", targets.size())));
        List<DialogButton> buttons = new ArrayList<>();
        BlockKey sourceKey = source.key;
        for (WarpPads.Destination<Combo> entry : WarpPads.page(targets, page, WarpPads.PAGE_SIZE)) {
            Combo target = entry.pad();
            BlockKey targetKey = target.key;
            String owner = switch (entry.access()) {
                case OWN -> lang.plain(player, "combo.warp-pad.travel.own");
                case SHARED_PAD -> lang.plain(player, "combo.warp-pad.travel.shared-pad", "owner", ownerName(target.owner()));
                case PUBLIC -> lang.plain(player, "combo.warp-pad.travel.public", "owner", ownerName(target.owner()));
                default -> lang.plain(player, "combo.warp-pad.travel.shared", "owner", ownerName(target.owner()));
            };
            int shortfall = (int) Math.ceil(entry.distance() - warpReach(target));
            buttons.add(new DialogButton(lang.component(player, entry.access() == WarpPads.Access.PUBLIC
                            ? "combo.warp-pad.travel.button-public" : "combo.warp-pad.travel.button",
                    "name", warpName(player, target), "distance", (int) Math.round(entry.distance())).append(shortfall > 0 ? Component.space().append(lang.component(player, "warp-one-way", "blocks", shortfall)) : Component.empty()),
                    lang.component(player, "combo.warp-pad.travel.tooltip", "owner", owner,
                            "x", targetKey.x(), "y", targetKey.y(), "z", targetKey.z())
                            .append(Component.newline()).append(lang.component(player, "combo.warp-pad.travel.reach-note", "blocks", reach)),
                    (p, r) -> warp(p, sourceKey, targetKey)));
        }
        if (page > 0) buttons.add(new DialogButton(lang.component(player, "dashboard.previous"),
                (p, r) -> openWarpDialog(p, source, page - 1)));
        if (page + 1 < pages) buttons.add(new DialogButton(lang.component(player, "dashboard.next"),
                (p, r) -> openWarpDialog(p, source, page + 1)));
        plugin.core().dialogs().open(plugin.host(), player, new DialogRequest(lang.component(player, "combo.warp-pad.travel.title"),
                body, List.of(), buttons, p -> p.isOnline() && validCombo(sourceKey) == source, () -> {},
                BlockIntegrations.CLOSE_LABEL, 2));
    }

    // ---- public pads (2.46.0)

    private int publicPadsOf(UUID owner) {
        if (owner == null) return 0;
        return (int) combos.values().stream().filter(c -> c.type == ComboType.WARP_PAD && owner.equals(c.owner()) && c.publicPad()).count();
    }

    /** Public pads on the server that count right now (placeholder warp_pads_public). */
    int publicWarpPadCount() {
        return (int) combos.values().stream().filter(this::isPublic).count();
    }

    private boolean mayManagePad(Player player, BlockKey key, Combo expected) {
        Combo combo = validCombo(key);
        return player.isOnline() && combo != null && combo == expected && combo.type == ComboType.WARP_PAD && mayManage(player, combo);
    }

    /** Confirm page of the public toggle: what it means, then Confirm or Back to the pad menu. */
    private void openPublicConfirm(Player player, BlockKey key, boolean makePublic) {
        Lang lang = plugin.lang();
        Combo combo = validCombo(key);
        if (combo == null || combo.type != ComboType.WARP_PAD || !mayManage(player, combo)) {
            lang.send(player, "combo.warp-pad.not-yours");
            return;
        }
        String name = warpName(player, combo);
        List<DialogBody> body = List.of(DialogBody.plainMessage(lang.component(player,
                makePublic ? "combo.warp-pad.public.confirm-public" : "combo.warp-pad.public.confirm-private",
                "name", name, "blocks", warpReach(combo))));
        List<DialogButton> buttons = List.of(
                new DialogButton(lang.component(player, makePublic ? "combo.warp-pad.public.confirm-public-button"
                        : "combo.warp-pad.public.confirm-private-button"), (p, r) -> {
                    setPadPublic(p, key, makePublic);
                    Combo after = validCombo(key);
                    if (after != null) openMenu(p, after);
                }),
                PortableMenuButtons.back(plugin.core(), p -> { Combo back = validCombo(key); if (back != null) openMenu(p, back); }));
        plugin.core().dialogs().open(plugin.host(), player, new DialogRequest(lang.component(player,
                makePublic ? "combo.warp-pad.public.confirm-public-title" : "combo.warp-pad.public.confirm-private-title"),
                body, List.of(), buttons, p -> mayManagePad(p, key, combo), () -> {}, BlockIntegrations.CLOSE_LABEL, 2));
    }

    /** Owner or admin sets the flag; checks switch, owner and cap again and answers in chat. */
    WarpPads.PublicResult setPadPublic(Player player, BlockKey key, boolean wanted) {
        Lang lang = plugin.lang();
        Combo combo = validCombo(key);
        if (combo == null || combo.type != ComboType.WARP_PAD) {
            lang.send(player, "combo.warp-pad.gone");
            return WarpPads.PublicResult.UNCHANGED;
        }
        if (wanted && combo.owner() == null) {
            lang.send(player, "combo.warp-pad.public.no-owner");
            return WarpPads.PublicResult.UNCHANGED;
        }
        WarpPads.PublicResult result = WarpPads.setPublic(player.getUniqueId().equals(combo.owner()),
                player.hasPermission(BlockIntegrations.ADMIN_PERMISSION), warpPublicOn, combo.publicPad(), wanted,
                publicPadsOf(combo.owner()), warpPublicPerPlayer);
        String name = warpName(player, combo);
        switch (result) {
            case MADE_PUBLIC -> { combo.publicPad(true); queueSave(); plugin.structuresChanged(combo.owner()); lang.send(player, "combo.warp-pad.public.now-public", "name", name); }
            case MADE_PRIVATE -> { combo.publicPad(false); queueSave(); plugin.structuresChanged(combo.owner()); lang.send(player, "combo.warp-pad.public.now-private", "name", name); }
            case NOT_YOURS -> lang.send(player, "combo.warp-pad.not-yours");
            case SWITCHED_OFF -> lang.send(player, "combo.warp-pad.public.switched-off");
            case CAP_REACHED -> lang.send(player, "combo.warp-pad.public.cap", "max", warpPublicPerPlayer);
            case UNCHANGED -> { }
        }
        return result;
    }

    /** Stage PROTECT: a public pad (lodestone or the crying obsidian under it) is broken only by its owner or an admin. */
    public void onPublicPadBreak(BlockBreakEvent event) {
        if (!warpPadsEnabled || !warpPublicOn || event.isCancelled()) return;
        Block block = event.getBlock();
        Combo pad = combos.get(BlockKey.of(block));
        if (pad == null || pad.type != ComboType.WARP_PAD) pad = block.getType() == Material.CRYING_OBSIDIAN
                ? combos.get(BlockKey.of(block.getRelative(0, 1, 0))) : null;
        if (pad == null || pad.type != ComboType.WARP_PAD) return;
        Player player = event.getPlayer();
        if (WarpPads.mayBreak(player.getUniqueId(), pad.owner(), player.hasPermission(BlockIntegrations.ADMIN_PERMISSION), isPublic(pad))) return;
        event.setCancelled(true);
        plugin.lang().send(player, "combo.warp-pad.public.protected", "owner", ownerName(pad.owner()));
    }

    // ---- share page (2.46.0)

    /** Players and their access: left button this pad only, right button all pads of the owner. */
    private void openSharePage(Player player, BlockKey key, int requestedPage) {
        Lang lang = plugin.lang();
        Combo combo = validCombo(key);
        if (combo == null || combo.type != ComboType.WARP_PAD || !mayManage(player, combo)) {
            lang.send(player, "combo.warp-pad.not-yours");
            return;
        }
        if (combo.owner() == null) {
            lang.send(player, "combo.warp-pad.public.no-owner");
            return;
        }
        UUID owner = combo.owner();
        Map<UUID, String> online = new java.util.LinkedHashMap<>();
        for (Player other : Bukkit.getOnlinePlayers()) online.put(other.getUniqueId(), other.getName());
        List<WarpPads.ShareRow> rows = WarpPads.shareRows(owner, online, warpGuests(owner), combo.padGuests(), ComboManager::storedName);
        int page = WarpPads.clampPage(requestedPage, rows.size(), WarpPads.SHARE_PAGE_SIZE);
        int pages = WarpPads.pages(rows.size(), WarpPads.SHARE_PAGE_SIZE);
        String name = warpName(player, combo);
        String ownerName = ownerName(owner);
        List<DialogBody> body = new ArrayList<>();
        body.add(DialogBody.plainMessage(lang.component(player, "combo.warp-pad.share-page.body", "name", name, "owner", ownerName)));
        if (rows.isEmpty()) body.add(DialogBody.plainMessage(lang.component(player, "combo.warp-pad.share-page.empty")));
        if (pages > 1) body.add(DialogBody.plainMessage(lang.component(player, "combo.warp-pad.travel.page",
                "page", page + 1, "pages", pages, "count", rows.size())));
        List<DialogButton> buttons = new ArrayList<>();
        for (WarpPads.ShareRow row : WarpPads.page(rows, page, WarpPads.SHARE_PAGE_SIZE)) {
            String shown = row.online() ? row.name() : lang.plain(player, "combo.warp-pad.share-page.offline", "player", row.name());
            UUID guest = row.player();
            String guestName = row.name();
            buttons.add(new DialogButton(lang.component(player, row.thisPad() ? "combo.warp-pad.share-page.pad-on" : "combo.warp-pad.share-page.pad-off",
                    "player", shown),
                    lang.component(player, row.thisPad() ? "combo.warp-pad.share-page.pad-on-tooltip" : "combo.warp-pad.share-page.pad-off-tooltip",
                            "player", guestName, "name", name),
                    (p, r) -> {
                        if (!mayManagePad(p, key, combo)) { lang.send(p, "combo.warp-pad.not-yours"); return; }
                        sendPadShareResult(p, guestName, name, sharePad(combo, guest, !combo.padGuests().contains(guest)));
                        openSharePage(p, key, page);
                    }));
            buttons.add(new DialogButton(lang.component(player, row.allPads() ? "combo.warp-pad.share-page.all-on" : "combo.warp-pad.share-page.all-off",
                    "player", shown),
                    lang.component(player, row.allPads() ? "combo.warp-pad.share-page.all-on-tooltip" : "combo.warp-pad.share-page.all-off-tooltip",
                            "player", guestName, "owner", ownerName),
                    (p, r) -> {
                        if (!mayManagePad(p, key, combo)) { lang.send(p, "combo.warp-pad.not-yours"); return; }
                        sendShareResult(p, guestName, shareWarpPads(owner, guest, !warpGuests(owner).contains(guest)));
                        openSharePage(p, key, page);
                    }));
        }
        if (page > 0) buttons.add(new DialogButton(lang.component(player, "dashboard.previous"), (p, r) -> openSharePage(p, key, page - 1)));
        if (page + 1 < pages) buttons.add(new DialogButton(lang.component(player, "dashboard.next"), (p, r) -> openSharePage(p, key, page + 1)));
        buttons.add(PortableMenuButtons.back(plugin.core(), p -> { Combo back = validCombo(key); if (back != null) openMenu(p, back); }));
        plugin.core().dialogs().open(plugin.host(), player, new DialogRequest(lang.component(player, "combo.warp-pad.share-page.title", "name", name),
                body, List.of(), buttons, p -> mayManagePad(p, key, combo), () -> {}, BlockIntegrations.CLOSE_LABEL, 2));
    }

    /** Lets {@code guest} travel to this one pad (or takes it back); at most {@link WarpPads#MAX_GUESTS} per pad. */
    WarpPads.ShareResult sharePad(Combo pad, UUID guest, boolean allow) {
        if (pad.owner() == null) return WarpPads.ShareResult.UNCHANGED;
        WarpPads.ShareResult result = WarpPads.share(pad.padGuests(), pad.owner(), guest, allow);
        if (result == WarpPads.ShareResult.ADDED || result == WarpPads.ShareResult.REMOVED) queueSave();
        return result;
    }

    private void sendPadShareResult(Player owner, String guestName, String padName, WarpPads.ShareResult result) {
        Lang lang = plugin.lang();
        switch (result) {
            case ADDED -> lang.send(owner, "combo.warp-pad.share.pad-added", "player", guestName, "name", padName);
            case REMOVED -> lang.send(owner, "combo.warp-pad.share.pad-removed", "player", guestName, "name", padName);
            case FULL -> lang.send(owner, "combo.warp-pad.share.pad-full", "max", WarpPads.MAX_GUESTS);
            case SELF -> lang.send(owner, "combo.warp-pad.share.self");
            case UNCHANGED -> lang.send(owner, "combo.warp-pad.share.unchanged", "player", guestName);
        }
    }

    /** Name the server remembers for an offline player, or null. */
    private static String storedName(UUID player) {
        return Bukkit.getOfflinePlayer(player).getName();
    }

    private static String ownerName(UUID owner) {
        if (owner == null) return "?";
        String name = Bukkit.getOfflinePlayer(owner).getName();
        return name == null ? owner.toString().substring(0, 8) : name;
    }

    /** Checks everything again on click, loads the target chunk without blocking and teleports on top of the pad. */
    private void warp(Player player, BlockKey sourceKey, BlockKey targetKey) {
        Lang lang = plugin.lang();
        Combo source = validCombo(sourceKey);
        Combo target = combos.get(targetKey);
        if (source == null || source.type != ComboType.WARP_PAD || target == null || target.type != ComboType.WARP_PAD) {
            lang.send(player, "combo.warp-pad.gone");
            return;
        }
        if (!WarpPads.standingOn(player.getLocation(), sourceKey)) {
            lang.send(player, "combo.warp-pad.stand-on-pad");
            return;
        }
        if (!player.hasPermission(WARP_PERMISSION) || !mayTravel(player, source) || !mayTravel(player, target)) {
            lang.send(player, "combo.warp-pad.no-access");
            return;
        }
        if (WarpPads.distance(sourceKey, targetKey) > warpReach(source)) {
            lang.send(player, "combo.warp-pad.too-far", "blocks", warpReach(source));
            return;
        }
        long now = Places.tick(plugin);
        Long ready = nextWarp.get(player.getUniqueId());
        if (ready != null && now < ready) {
            lang.send(player, "combo.warp-pad.cooldown", "seconds", decimal(player, (ready - now) / 20.0D));
            return;
        }
        World world = Bukkit.getWorld(targetKey.worldId());
        if (world == null) {
            lang.send(player, "combo.warp-pad.gone");
            return;
        }
        Block sourceBlock = loadedControl(sourceKey);
        if (sourceBlock == null || !flags(plugin).tell(Key.WARP_PADS, player, sourceBlock.getLocation())) return;
        long cooldown = cooldown(sourceBlock, ComboType.WARP_PAD, plugin.comboBaseCooldown(ComboType.WARP_PAD));
        UUID playerId = player.getUniqueId();
        long deadline = now + cooldown;
        nextWarp.put(playerId, deadline);
        plugin.core().compat().platform().getChunkAtAsync(world, targetKey.chunkX(), targetKey.chunkZ()).whenComplete((chunk, failure) -> {
            Runnable finish = () -> {
                if (!plugin.isEnabled() || !Long.valueOf(deadline).equals(nextWarp.get(playerId))) return;
                if (failure != null || chunk == null) {
                    nextWarp.remove(playerId, deadline);
                    Player traveler = Bukkit.getPlayer(playerId);
                    if (traveler != null) plugin.lang().send(traveler, "warp-failed");
                    return;
                }
                finishWarp(playerId, sourceKey, targetKey, deadline);
            };
            // The target pad is read on the thread of its chunk (Folia); on Paper on the main thread, as before.
            Location targetAt = new Location(world, targetKey.x(), targetKey.y(), targetKey.z());
            if (Places.folia() ? TaskGroup.owns(targetAt) : Bukkit.isPrimaryThread()) finish.run();
            else {
                try {
                    if (Places.folia()) tasks.region(targetAt, finish);
                    else tasks.now(finish);
                } catch (IllegalStateException disabled) {
                    // Plugin is shutting down.
                }
            }
        });
    }

    private void finishWarp(UUID playerId, BlockKey sourceKey, BlockKey targetKey, long deadline) {
        Player player = Bukkit.getPlayer(playerId);
        if (player == null || !player.isOnline()) return;
        Lang lang = plugin.lang();
        Combo target = validCombo(targetKey);
        Block pad = loadedControl(targetKey);
        if (target == null || pad == null || target.type != ComboType.WARP_PAD || !mayTravel(player, target)) {
            nextWarp.remove(playerId);
            lang.send(player, "combo.warp-pad.gone");
            return;
        }
        if (!passable(pad.getRelative(0, 1, 0)) || !passable(pad.getRelative(0, 2, 0))) {
            nextWarp.remove(playerId);
            lang.send(player, "combo.warp-pad.blocked", "name", warpName(player, target));
            return;
        }
        Location padTop = pad.getLocation().add(0.5D, 1.0D, 0.5D);
        // The traveller and the source pad belong to his thread (Folia); on Paper this runs at once.
        tasks.runFor(player, () -> departWarp(player, sourceKey, target, padTop, deadline));
    }

    private void departWarp(Player player, BlockKey sourceKey, Combo target, Location padTop, long deadline) {
        UUID playerId = player.getUniqueId();
        Lang lang = plugin.lang();
        if (!player.isOnline()) return;
        if (!WarpPads.standingOn(player.getLocation(), sourceKey)) {
            nextWarp.remove(playerId);
            lang.send(player, "combo.warp-pad.stand-on-pad");
            return;
        }
        Block sourceBlock = loadedControl(sourceKey);
        if (sourceBlock == null || !flags(plugin).allowed(Key.WARP_PADS, player, sourceBlock.getLocation())) {
            nextWarp.remove(playerId);
            return;
        }
        Location from = player.getLocation();
        Location to = padTop.clone();
        to.setYaw(from.getYaw());
        to.setPitch(from.getPitch());
        plugin.core().compat().platform().teleportAsync(player, to, PlayerTeleportEvent.TeleportCause.PLUGIN).whenComplete((moved, failure) -> {
            try {
                tasks.now(() -> {
                    Player arrived = Bukkit.getPlayer(playerId);
                    if (failure != null || !Boolean.TRUE.equals(moved)) {
                        if (!nextWarp.remove(playerId, deadline)) return;
                        if (arrived != null) lang.send(arrived, "warp-failed");
                        return;
                    }
                    if (arrived == null) return;
                    places.at(from, () -> effects(from));
                    places.at(to, () -> effects(to));
                    lang.send(arrived, "combo.warp-pad.arrived", "name", warpName(arrived, target));
                });
            } catch (IllegalStateException disabled) {
                // Plugin is shutting down: no effects.
            }
        });
    }

    private static boolean passable(Block block) {
        return WarpPads.passable(block.getType(), block.getType().isSolid());
    }

    private void effects(Location at) {
        World world = at.getWorld();
        if (world == null) return;
        world.playSound(at, Sound.ENTITY_ENDERMAN_TELEPORT, 0.6F, 1.2F);
        if (warpParticles)
            plugin.core().particle().spawn(Particle.REVERSE_PORTAL, at.clone().add(0.0D, 1.0D, 0.0D), 40, 0.3D, 0.6D, 0.3D, 0.05D, null);
    }

    static final String WARP_PERMISSION = "blockintegrations.warppads";

    boolean warpPadsEnabled() {
        return warpPadsEnabled;
    }

    List<Combo> warpPadsOwnedBy(UUID owner) {
        return combos.values().stream().filter(c -> c.type == ComboType.WARP_PAD && owner.equals(c.owner())).sorted(COMBO_ORDER).toList();
    }

    java.util.Set<UUID> warpGuests(UUID owner) {
        return java.util.Collections.unmodifiableSet(warpGuests.getOrDefault(owner, java.util.Set.of()));
    }

    /** Lets {@code guest} travel on all pads of {@code owner} (or takes it back). */
    WarpPads.ShareResult shareWarpPads(UUID owner, UUID guest, boolean allow) {
        java.util.Set<UUID> guests = warpGuests.computeIfAbsent(owner, id -> new java.util.concurrent.CopyOnWriteArraySet<>());
        WarpPads.ShareResult result = WarpPads.share(guests, owner, guest, allow);
        if (guests.isEmpty()) warpGuests.remove(owner);
        if (result == WarpPads.ShareResult.ADDED || result == WarpPads.ShareResult.REMOVED) queueSave();
        return result;
    }

    /** {@code /bi warppads [list|share NAME|unshare NAME]}; the player menu does the same without typing. */
    void warpCommand(Player player, String[] args) {
        Lang lang = plugin.lang();
        if (!warpPadsEnabled()) {
            lang.send(player, "feature-off");
            return;
        }
        String action = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "list";
        if ((action.equals("share") || action.equals("unshare")) && args.length > 2) {
            org.bukkit.OfflinePlayer guest = Bukkit.getPlayerExact(args[2]);
            if (guest == null) guest = plugin.core().compat().platform().getOfflinePlayerIfCached(args[2]);
            if (guest == null) {
                lang.send(player, "combo.warp-pad.share.unknown", "player", args[2]);
                return;
            }
            String name = guest.getName() == null ? args[2] : guest.getName();
            sendShareResult(player, name, shareWarpPads(player.getUniqueId(), guest.getUniqueId(), action.equals("share")));
            return;
        }
        if (!action.equals("list")) {
            lang.send(player, "combo.warp-pad.usage");
            return;
        }
        List<Combo> pads = warpPadsOwnedBy(player.getUniqueId());
        lang.send(player, "combo.warp-pad.list.header", "count", pads.size(),
                "max", warpMaxPerPlayer <= 0 ? "∞" : Integer.toString(warpMaxPerPlayer));
        if (pads.isEmpty()) lang.send(player, "combo.warp-pad.list.empty");
        for (Combo pad : pads) {
            Component line = lang.component(player, "combo.warp-pad.list.entry", "name", warpName(player, pad),
                    "blocks", warpReach(pad), "state", lang.plain(player, "combo.warp-pad.state." + state(pad)));
            Location location = ChatLinks.location(pad.key);
            plugin.core().compat().platform().sendMessage(player, location == null ? line : line.append(Component.space()).append(plugin.core().message().chat().location(location)));
            if (isPublic(pad)) lang.send(player, "combo.warp-pad.list.public");
            if (!pad.padGuests().isEmpty()) lang.send(player, "combo.warp-pad.list.pad-guests", "players",
                    String.join(", ", pad.padGuests().stream().map(ComboManager::ownerName).sorted().toList()));
        }
        List<String> guests = warpGuests(player.getUniqueId()).stream().map(ComboManager::ownerName).sorted().toList();
        if (guests.isEmpty()) lang.send(player, "combo.warp-pad.list.no-guests");
        else lang.send(player, "combo.warp-pad.list.guests", "players", String.join(", ", guests));
        lang.send(player, "combo.warp-pad.list.hint");
    }

    void sendShareResult(Player owner, String guestName, WarpPads.ShareResult result) {
        Lang lang = plugin.lang();
        switch (result) {
            case ADDED -> lang.send(owner, "combo.warp-pad.share.added", "player", guestName);
            case REMOVED -> lang.send(owner, "combo.warp-pad.share.removed", "player", guestName);
            case FULL -> lang.send(owner, "combo.warp-pad.share.full", "max", WarpPads.MAX_GUESTS);
            case SELF -> lang.send(owner, "combo.warp-pad.share.self");
            case UNCHANGED -> lang.send(owner, "combo.warp-pad.share.unchanged", "player", guestName);
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Web page (called by BlocksWeb on the server thread)

    private static final java.util.Comparator<Combo> COMBO_ORDER = java.util.Comparator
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

    com.google.gson.JsonObject webView(Combo combo, String language) {
        Lang lang = plugin.lang();
        Block control = loadedControl(combo.key);
        boolean slimeField = combo.type == ComboType.LAUNCHER && control != null && SlimeFieldStructure.complete(control);
        com.google.gson.JsonObject json = WebJson.structure("combo", combo.key, combo.type.configKey,
                lang.plain(language, slimeField ? "combo.slime-field.name" : combo.type.nameKey()), WebJson.hex(combo.type.color));
        json.addProperty("state", state(combo));
        if (combo.owner() != null) {
            String name = Bukkit.getOfflinePlayer(combo.owner()).getName();
            json.addProperty("owner", name == null ? combo.owner().toString().substring(0, 8) : name);
            json.addProperty("ownerId", combo.owner().toString());
        }
        com.google.gson.JsonArray upgrades = new com.google.gson.JsonArray();
        for (ComboUpgrade upgrade : ComboUpgrade.values()) {
            if (!combo.type.supports(upgrade)) continue;
            int top = maxLevel(combo.type, upgrade);
            if (top <= 0) continue;
            int level = Math.min(combo.level(upgrade), top);
            boolean maxed = level >= top;
            upgrades.add(WebJson.upgrade(upgrade.configKey, lang.plain(language, combo.type.upgradeNameKey(upgrade)), level, top,
                    upgradeValue(language, combo.type, upgrade, level),
                    maxed ? null : upgradeValue(language, combo.type, upgrade, level + 1),
                    maxed ? null : upgradeCost(combo.type, upgrade, level)));
        }
        json.add("upgrades", upgrades);
        if (combo.type == ComboType.HARVESTER && (storage.enabled() || storage.hasItems(combo.key))) {
            json.addProperty("storageUsed", storage.used(combo.key));
            json.addProperty("storageSlots", storage.sizeFor(combo.key));
        }
        if (combo.type == ComboType.VACUUM) json.addProperty("automatic", combo.automatic() && automation.on());
        return json;
    }

    /** Guide of all combos: layout, what they do and upgrade tables from the current settings. */
    com.google.gson.JsonObject webGuide(String language) {
        Lang lang = plugin.lang();
        com.google.gson.JsonObject guide = new com.google.gson.JsonObject();
        com.google.gson.JsonArray types = new com.google.gson.JsonArray();
        for (ComboType type : ComboType.values()) {
            com.google.gson.JsonObject json = new com.google.gson.JsonObject();
            json.addProperty("type", type.configKey);
            json.addProperty("name", lang.plain(language, type.nameKey()));
            json.addProperty("color", WebJson.hex(type.color));
            json.addProperty("description", lang.plain(language, "web.guide.combo." + type.configKey));
            json.addProperty("structure", lang.plain(language, "combo." + type.configKey + ".structure"));
            Material[] layout = type.layout();
            com.google.gson.JsonArray blocks = new com.google.gson.JsonArray();
            String[][] side = new String[layout.length][1];
            for (int i = 0; i < layout.length; i++) {
                String key = "b" + i;
                String name = CopperMaterials.isFullBuildingBlock(layout[i]) ? lang.plain(language, "tower.any-copper")
                        : ComboType.anyIce(layout[i]) ? lang.plain(language, "web.guide.any-ice") : TowerType.friendly(layout[i]);
                blocks.add(WebJson.block(key, layout[i], name));
                side[i][0] = key;
            }
            json.add("blocks", blocks);
            com.google.gson.JsonArray views = new com.google.gson.JsonArray();
            views.add(WebJson.view(lang.plain(language, "web.guide.view.side"), side));
            if (type == ComboType.LAUNCHER)
                views.add(WebJson.view(lang.plain(language, "web.guide.view.slime-field"),
                        new String[][] {{"b0", "b0", "b0"}, {"b0", "b0", "b0"}, {"b0", "b0", "b0"}}));
            json.add("views", views);
            com.google.gson.JsonArray upgrades = new com.google.gson.JsonArray();
            for (ComboUpgrade upgrade : ComboUpgrade.values()) {
                if (!type.supports(upgrade)) continue;
                int top = maxLevel(type, upgrade);
                if (top <= 0) continue;
                com.google.gson.JsonArray rows = new com.google.gson.JsonArray();
                for (int level = 0; level <= top; level++)
                    rows.add(WebJson.levelRow(level, upgradeValue(language, type, upgrade, level),
                            level >= top ? null : upgradeCost(type, upgrade, level)));
                upgrades.add(WebJson.upgradeTable(upgrade.configKey, lang.plain(language, type.upgradeNameKey(upgrade)), top, rows));
            }
            json.add("upgrades", upgrades);
            types.add(json);
        }
        guide.add("types", types);
        List<String> notes = new ArrayList<>();
        notes.add(lang.plain(language, "combo.guide.open"));
        notes.add(lang.plain(language, "combo.guide.paths", "max", maximumLevel));
        notes.add(lang.plain(language, "combo.slime-field.info"));
        notes.add(lang.plain(language, "combo.guide.float"));
        notes.add(lang.plain(language, "combo.guide.heal",
                "seconds", decimal(language, healDamageCooldownTicks / 20.0D), "distance", healMinimumDistance));
        if (warpPadsEnabled) notes.add(lang.plain(language, "combo.guide.warp"));
        if (xpCollectorsEnabled) notes.add(lang.plain(language, "combo.guide.xp"));
        if (harvesterEnabled && harvesterNote(language) != null) notes.add(harvesterNote(language));
        if (vacuumNote(language) != null) notes.add(vacuumNote(language));
        guide.add("notes", WebJson.strings(notes));
        return guide;
    }

    /** The note of the building guide that belongs to one combo type (2.48.0 picture guide), or null. */
    String guideNote(String language, ComboType type) {
        Lang lang = plugin.lang();
        return switch (type) {
            case LAUNCHER -> lang.plain(language, "combo.slime-field.info");
            case FLOAT_LAUNCHER -> lang.plain(language, "combo.guide.float");
            case HEAL -> lang.plain(language, "combo.guide.heal",
                    "seconds", decimal(language, healDamageCooldownTicks / 20.0D), "distance", healMinimumDistance);
            case WARP_PAD -> lang.plain(language, "combo.guide.warp");
            case XP_COLLECTOR -> lang.plain(language, "combo.guide.xp");
            case HARVESTER -> harvesterNote(language);
            case VACUUM -> vacuumNote(language);
            case CHUNK_LOADER, XP_BURNER, MEGA_TORCH -> fuelMachines.guideNote(language, type);
            case ITEM_LIFT, MOB_GRIPPER -> liftGripper.guideNote(language, type);
            default -> null;
        };
    }

    /** The harvester's storage with this server's size (2.49.0), or null while storage-slots is 0. */
    private String harvesterNote(String language) {
        return storage.enabled() ? plugin.lang().plain(language, "combo.guide.harvester-storage", "slots", storage.slots()) : null;
    }

    /** Automatic vacuums with this server's interval and limit (2.49.0), or null while switched off. */
    private String vacuumNote(String language) {
        if (!automation.on()) return null;
        return plugin.lang().plain(language, "combo.guide.vacuum-automatic", "seconds", decimal(language, automation.intervalTicks() / 20.0D),
                "max", automation.maxPerPlayer() <= 0 ? "∞" : Integer.toString(automation.maxPerPlayer()));
    }

    private String decimal(String language, double value) {
        return plugin.number(language, "%.1f", value);
    }

    private static double bounded(double value, double minimum, double maximum) {
        return Math.max(minimum, Math.min(maximum, value));
    }

    /** One decimal place with the viewer's decimal separator. */
    private String decimal(CommandSender viewer, double value) {
        return plugin.number(viewer, "%.1f", value);
    }
}
