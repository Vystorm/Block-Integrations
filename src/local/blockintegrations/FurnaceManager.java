package local.blockintegrations;

import local.blockintegrations.PluginFlags.Key;
import static local.blockintegrations.BlockIntegrations.flags;

import Vystorm.vystorm_core.schedule.TaskGroup;
import Vystorm.vystorm_core.lang.Lang;

import java.io.File;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.EnumMap;
import java.util.Set;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.Furnace;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.inventory.FurnaceBurnEvent;
import org.bukkit.event.inventory.FurnaceSmeltEvent;
import org.bukkit.event.inventory.FurnaceStartSmeltEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.FurnaceInventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import net.kyori.adventure.text.Component;

final class FurnaceManager implements Listener {
    /** Internal part of this class, see {@link FurnaceWeb}; made on first use (stateless, a second copy from a race does no harm). */
    private FurnaceWeb webPart;
    FurnaceWeb web() { FurnaceWeb h = webPart; if (h == null) webPart = h = new FurnaceWeb(this); return h; }
    /** Internal part of this class, see {@link FurnaceUpgrades}; made on first use (stateless, a second copy from a race does no harm). */
    private FurnaceUpgrades upgradesPart;
    FurnaceUpgrades upgrades() { FurnaceUpgrades h = upgradesPart; if (h == null) upgradesPart = h = new FurnaceUpgrades(this); return h; }
    /** Internal part of this class, see {@link FurnaceRewards}; made on first use (stateless, a second copy from a race does no harm). */
    private FurnaceRewards rewardsPart;
    FurnaceRewards rewards() { FurnaceRewards h = rewardsPart; if (h == null) rewardsPart = h = new FurnaceRewards(this); return h; }
    // Same entries as before the split, kept so callers that look them up by name still find them.
    private void loadPendingSkillExperience() { rewards().loadPendingSkillExperience(); }
    private void savePendingSkillExperience() { rewards().savePendingSkillExperience(); }
    /** Internal part of this class, see {@link FurnaceMenus}; made on first use (stateless, a second copy from a race does no harm). */
    private FurnaceMenus menusPart;
    FurnaceMenus menus() { FurnaceMenus h = menusPart; if (h == null) menusPart = h = new FurnaceMenus(this); return h; }
    /** Internal part of this class, see {@link FurnaceListener}; made on first use (stateless, a second copy from a race does no harm). */
    private FurnaceListener listenerPart;
    FurnaceListener listener() { FurnaceListener h = listenerPart; if (h == null) listenerPart = h = new FurnaceListener(this); return h; }
    void registerStorageDiagnostics() { pendingStore.registerDiagnostics(plugin.core().admin().diagnostics(), plugin.host()); indexStore.registerDiagnostics(plugin.core().admin().diagnostics(), plugin.host()); }

    final BlockIntegrations plugin;
    private final NamespacedKey fixedOwnerKey;
    final NamespacedKey experienceRemainderKey;
    final Map<FurnaceUpgrade, NamespacedKey> levelKeys =
            new EnumMap<>(FurnaceUpgrade.class);
    final Map<FurnaceUpgrade, List<Integer>> upgradeCosts =
            new EnumMap<>(FurnaceUpgrade.class);
    final Map<String, Double> pendingSkillExperience = new java.util.concurrent.ConcurrentHashMap<>();
    final FurnaceMetrics metrics = new FurnaceMetrics();
    private final Set<FurnaceSmeltEvent> pendingManagedSmelts =
            java.util.Collections.synchronizedSet(java.util.Collections.newSetFromMap(new IdentityHashMap<>()));
    private final Set<FurnaceSmeltEvent> pendingYieldBonuses =
            java.util.Collections.synchronizedSet(java.util.Collections.newSetFromMap(new IdentityHashMap<>()));
    /** Pending Vystorm Skills furnace XP ({@code pending-furnace-skill-xp.json}, Core VersionedStore). */
    final StateFile<PendingState> pendingStore;
    final File legacyPendingFile;
    /** Stored with the imported balance, so an unsuccessful archive cannot credit it again. */
    boolean legacyPendingImported;

    boolean enabled;
    int maximumLevel;
    double xpBoostPerLevel;
    FurnaceUpgradeStats stats;
    /** Core task group of this manager (deferred checks, XP delivery, batched saves); closed on shutdown. */
    final TaskGroup tasks;
    final java.util.concurrent.atomic.AtomicBoolean pendingSaveQueued = new java.util.concurrent.atomic.AtomicBoolean();
    /** Folia: start-up scan per chunk on the chunk's own thread (inline on Paper). */
    final Places places;
    /** Owned furnaces for the web page ({@code furnaces.json}); the furnace state itself stays in the block. */
    final FurnaceIndex index = new FurnaceIndex();
    final StateFile<FurnaceIndex.State> indexStore;
    final java.util.concurrent.atomic.AtomicBoolean indexSaveQueued = new java.util.concurrent.atomic.AtomicBoolean();

    FurnaceManager(BlockIntegrations plugin) {
        this.plugin = plugin;
        this.fixedOwnerKey = new NamespacedKey(plugin.host(), "furnace_fixed_owner");
        this.experienceRemainderKey = new NamespacedKey(plugin.host(),
                "furnace_experience_remainder");
        this.tasks = plugin.core().tasks().of(plugin.host(), "BlockIntegrations/FurnaceManager");
        this.places = new Places(tasks);
        this.pendingStore = new StateFile<>(new File(plugin.getDataFolder(), "pending-furnace-skill-xp.json").toPath(),
                "BlockIntegrations/FurnaceManager", PendingState.class, PENDING_SCHEMA, Map.of(), PendingState::empty, plugin.core().data().files());
        this.legacyPendingFile = new File(plugin.getDataFolder(),
                "pending-mcmmo-furnace-xp.yml");
        this.indexStore = new StateFile<>(new File(plugin.getDataFolder(), "furnaces.json").toPath(),
                "BlockIntegrations/FurnaceManager", FurnaceIndex.State.class, FurnaceIndex.SCHEMA, Map.of(), FurnaceIndex.State::empty, plugin.core().data().files());
        for (FurnaceUpgrade upgrade : FurnaceUpgrade.values()) {
            levelKeys.put(upgrade, new NamespacedKey(plugin.host(),
                    "furnace_" + upgrade.configKey + "_level"));
        }
    }

    /**
     * The other shared events go through Core's stages too: the sneak click on a furnace is the feature acting on an
     * allowed click (ACT); the owner tag for Skills and the index follow the final outcome (OBSERVE). None of the
     * handlers sees a cancelled event.
     */
    void handleSharedEvents(Vystorm.vystorm_core._coreMethods.eventRegulator.EventStages stages) {
        stages.handle(plugin.host(), PlayerInteractEvent.class, Vystorm.vystorm_core._coreMethods.eventRegulator.EventStage.ACT, this::onFurnaceInteract);
        stages.handle(plugin.host(), InventoryClickEvent.class, Vystorm.vystorm_core._coreMethods.eventRegulator.EventStage.OBSERVE, this::onFurnaceInventoryClick);
        stages.handle(plugin.host(), org.bukkit.event.entity.EntityExplodeEvent.class, Vystorm.vystorm_core._coreMethods.eventRegulator.EventStage.OBSERVE, this::onEntityExplode);
        stages.handle(plugin.host(), org.bukkit.event.block.BlockExplodeEvent.class, Vystorm.vystorm_core._coreMethods.eventRegulator.EventStage.OBSERVE, this::onBlockExplode);
        stages.handle(plugin.host(), InventoryOpenEvent.class, Vystorm.vystorm_core._coreMethods.eventRegulator.EventStage.FINISH, this::onFurnaceOpen);
    }
    void start() {
        loadSettings();
        rewards().loadPendingSkillExperience();
        listener().loadIndex();
        plugin.getServer().getPluginManager().registerEvents(this, plugin.host());
        handleBlockEvents(plugin.core().priority().stages());
        handleSharedEvents(plugin.core().priority().stages());
        tasks.later(20L, () -> tasks.eachPlayer(player -> rewards().deliverPendingSkillExperience(player.getUniqueId())));
        tasks.now(listener()::scanLoadedChunks);
    }

    void shutdown() {
        tasks.close();
        metrics.clear();
        pendingManagedSmelts.clear();
        pendingYieldBonuses.clear();
        pendingSaveQueued.set(false);
        rewards().savePendingSkillExperience();
        indexStore.save(index.save());
    }

    void recoverStorage(List<String> results) {
        indexStore.recover(results, () -> index.size() == 0, state -> {
            FurnaceIndex validated = new FurnaceIndex();
            validated.load(state);
            if (validated.size() != state.furnaces().size()) throw new IllegalArgumentException("invalid furnace entry");
            index.load(state);
        });
        pendingStore.recover(results, pendingSkillExperience::isEmpty, state -> {
            state.pending().forEach((key, points) -> {
                UUID.fromString(key.substring(0, key.indexOf(':')));
                if (points == null || !Double.isFinite(points) || points < 0) throw new IllegalArgumentException("invalid XP balance");
            });
            pendingSkillExperience.putAll(state.pending());
            legacyPendingImported = state.legacyImported();
        });
    }

    void reloadSettings() {
        loadSettings();
    }

    /** Upgraded furnaces with an owner in the index (never loads chunks). */
    int furnaceCount() {
        return index.upgradedCount();
    }

    int maximumLevel() {
        return maximumLevel;
    }

    void sendGuide(CommandSender sender) {
        guideLines(sender).forEach(line -> plugin.core().compat().platform().sendMessage(sender, line));
    }

    List<Component> guideLines(CommandSender viewer) {
        Lang lang = plugin.lang();
        List<Component> lines = new ArrayList<>(lang.lines(viewer, "furnace.guide.intro"));
        lines.add(lang.component(viewer, "furnace.guide.paths", "max", maximumLevel));
        lines.addAll(lang.lines(viewer, "furnace.guide.outro"));
        return lines;
    }

    /**
     * Block break and place go through Core's stages, so Core decides when they run among all Vystorm plugins.
     * Both only set up or recheck the stored furnace once the outcome is final: OBSERVE, never a cancelled event.
     */
    void handleBlockEvents(Vystorm.vystorm_core._coreMethods.eventRegulator.EventStages stages) {
        stages.handle(plugin.host(), BlockPlaceEvent.class, Vystorm.vystorm_core._coreMethods.eventRegulator.EventStage.OBSERVE, this::onFurnacePlace);
        stages.handle(plugin.host(), org.bukkit.event.block.BlockBreakEvent.class, Vystorm.vystorm_core._coreMethods.eventRegulator.EventStage.OBSERVE, this::onFurnaceBreak);
    }

    public void onFurnacePlace(BlockPlaceEvent event) { listener().onFurnacePlace(event); }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onFurnaceDrop(BlockDropItemEvent event) {
        if (event.isCancelled() || !(event.getBlockState() instanceof Furnace furnace)
                || !isFurnace(furnace.getType())) {
            return;
        }
        Map<String, Integer> levels = portableLevels(furnace);
        double experience = upgrades().portableRemainder(furnace);
        UUID owner = fixedOwner(furnace);
        boolean empty = experience == 0 && levels.values().stream().noneMatch(level -> level > 0);
        if (empty && (owner == null || owner.equals(event.getPlayer().getUniqueId()) && event.getPlayer().isSneaking())) return;
        for (org.bukkit.entity.Item dropped : event.getItems()) {
            ItemStack item = dropped.getItemStack();
            if (item == null || item.getType() != furnace.getType() || item.getAmount() != 1) {
                continue;
            }
            dropped.setItemStack(plugin.portableBlocks().write(item, event.getPlayer(), "furnace",
                    furnace.getType().name(), levels, owner, experience));
            return;
        }
    }

    public void onFurnaceInteract(PlayerInteractEvent event) { listener().onFurnaceInteract(event); }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onBurnOwnership(FurnaceBurnEvent event) {
        ensureManagedOwner(event.getBlock());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onFuelEfficiency(FurnaceBurnEvent event) {
        Furnace furnace = managedFurnace(event.getBlock());
        if (furnace == null) {
            return;
        }
        int level = level(furnace, FurnaceUpgrade.FUEL);
        if (level > 0) {
            event.setBurnTime(Math.max(1, (int) Math.round(
                    event.getBurnTime() * stats.fuelMultiplier(level))));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFuelMetrics(FurnaceBurnEvent event) {
        if (event.isBurning() && BukkitFeatures.consumesFuel(event) && managedFurnace(event.getBlock()) != null) {
            metrics.fuel(BlockKey.of(event.getBlock()));
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onSmeltOwnership(FurnaceSmeltEvent event) {
        ensureManagedOwner(event.getBlock());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onSmeltUpgrades(FurnaceSmeltEvent event) {
        Furnace furnace = managedFurnace(event.getBlock());
        if (furnace == null) {
            return;
        }
        pendingManagedSmelts.add(event);
        int additionalInputs = applyMultiSmelt(furnace, event);
        int level = level(furnace, FurnaceUpgrade.YIELD);
        boolean yieldBonus = level > 0 && ThreadLocalRandom.current().nextDouble() < stats.yieldChance(level)
                && canAddBonus(furnace, event.getResult());
        if (yieldBonus) {
            ItemStack result = event.getResult().clone();
            result.setAmount(result.getAmount() + 1);
            event.setResult(result);
            plugin.core().particle().spawn(Particle.HAPPY_VILLAGER,
                    event.getBlock().getLocation().add(0.5D, 1.0D, 0.5D),
                    5, 0.25D, 0.2D, 0.25D, 0.0D, null);
        }
        if (yieldBonus) pendingYieldBonuses.add(event);
        if (additionalInputs > 0) {
            plugin.core().particle().spawn(Particle.FLAME,
                    event.getBlock().getLocation().add(0.5D, 0.8D, 0.5D),
                    Math.min(20, additionalInputs * 2), 0.25D, 0.2D, 0.25D, 0.01D, null);
        }
        scheduleAdditionalExperience(furnace, event, additionalInputs);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onSmeltMetrics(FurnaceSmeltEvent event) {
        boolean managed = pendingManagedSmelts.remove(event);
        if (!managed || event.isCancelled()) {
            pendingYieldBonuses.remove(event);
            return;
        }
        boolean yieldBonus = pendingYieldBonuses.remove(event);
        ItemStack result = event.getResult();
        int outputItems = result == null || result.getType().isAir() ? 0 : result.getAmount();
        metrics.smelt(BlockKey.of(event.getBlock()), outputItems, yieldBonus);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onFastSmelt(FurnaceStartSmeltEvent event) {
        Furnace furnace = managedFurnace(event.getBlock());
        if (furnace == null) {
            return;
        }
        int level = level(furnace, FurnaceUpgrade.SPEED);
        if (level > 0) {
            event.setTotalCookTime(stats.cookTime(event.getTotalCookTime(), level));
        }
    }

    public void onFurnaceInventoryClick(InventoryClickEvent event) { listener().onFurnaceInventoryClick(event); }

    /** Stage FINISH (HIGHEST, skips cancelled events), registered in {@link #handleSharedEvents}. */
    public void onFurnaceOpen(InventoryOpenEvent event) {
        if (event.getInventory() instanceof FurnaceInventory furnaceInventory) {
            ensureSkillsOwner(furnaceInventory.getHolder());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerJoin(PlayerJoinEvent event) {
        UUID owner = event.getPlayer().getUniqueId();
        tasks.later(20L, () -> rewards().deliverPendingSkillExperience(owner));
    }

    void openFurnaceFromChat(Player player, BlockKey key) { menus().openFurnaceFromChat(player, key); }
    void openMenu(Player player, Furnace furnace) { menus().openMenu(player, furnace); }

    UpgradeResult applyUpgrade(Player player, BlockKey key, FurnaceUpgrade upgrade, int expectedLevel, int expectedCost) { return menus().applyUpgrade(player, key, upgrade, expectedLevel, expectedCost); }
    UpgradeResult applyUpgrade(Player player, BlockKey key, FurnaceUpgrade upgrade, int expectedLevel, int expectedCost, boolean announce) { return menus().applyUpgrade(player, key, upgrade, expectedLevel, expectedCost, announce); }

    double storedExperience(Furnace furnace) {
        Double remainder = furnace.getPersistentDataContainer().get(
                experienceRemainderKey, PersistentDataType.DOUBLE);
        return FurnaceStoredExperience.total(remainder == null ? 0.0D : remainder,
                furnace.getRecipesUsed());
    }

    int maximumLevel(FurnaceUpgrade upgrade) {
        return Math.min(maximumLevel, upgrade.maximumLevel);
    }

    private void loadSettings() {
        FileConfiguration config = plugin.getConfig();
        enabled = BlockIntegrations.enabled(plugin, Feature.FURNACES);
        maximumLevel = Math.max(1, Math.min(10,
                config.getInt("furnaces.upgrades.maximum-level", 10)));
        xpBoostPerLevel = bounded(config.getDouble(
                "furnaces.xp-boost-per-level", 0.20D), 0.0D, 2.0D);
        stats = new FurnaceUpgradeStats(
                bounded(config.getDouble("furnaces.speed-multiplier-per-level", 0.12D),
                        0.0D, 1.0D),
                bounded(config.getDouble("furnaces.fuel-efficiency-per-level", 0.10D),
                        0.0D, 2.0D),
                bounded(config.getDouble("furnaces.bonus-yield-chance-per-level", 0.025D),
                        0.0D, 1.0D));
        for (FurnaceUpgrade upgrade : FurnaceUpgrade.values()) {
            List<Integer> costs = new ArrayList<>(config.getIntegerList(
                    "furnaces.upgrades." + upgrade.configKey + "-costs"));
            if (costs.isEmpty()) {
                costs = new ArrayList<>(upgrades().defaultCosts(upgrade));
            }
            costs.replaceAll(cost -> Math.max(0, cost));
            upgradeCosts.put(upgrade, List.copyOf(costs));
        }
    }

    private void ensureManagedOwner(Block block) {
        Furnace furnace = managedFurnace(block);
        if (furnace != null) {
            ensureSkillsOwner(furnace);
            FurnaceIndex.Entry known = index.get(BlockKey.of(block));
            if (known == null || !known.owner().equals(fixedOwner(furnace)) || known.type() != furnace.getType()) listener().remember(furnace);
        }
    }

    private Furnace managedFurnace(Block block) {
        if (!enabled || !flags(plugin).allowed(Key.FURNACE_UPGRADES, block.getLocation())) {
            return null;
        }
        Furnace furnace = furnace(block);
        return furnace != null && fixedOwner(furnace) != null ? furnace : null;
    }

    /** {@code null} when not loaded, and on Folia also when another thread owns the chunk (it counts as unloaded there). */
    Furnace loadedFurnace(BlockKey key) {
        org.bukkit.World world = Bukkit.getWorld(key.worldId());
        if (world == null || !world.isChunkLoaded(key.chunkX(), key.chunkZ()) || !Places.mine(key)) {
            return null;
        }
        return furnace(world.getBlockAt(key.x(), key.y(), key.z()));
    }

    Furnace furnace(Block block) {
        if (block == null || !isFurnace(block.getType())) {
            return null;
        }
        BlockState state = block.getState();
        return state instanceof Furnace furnace ? furnace : null;
    }

    UUID fixedOwner(Furnace furnace) {
        String serialized = furnace.getPersistentDataContainer().get(
                fixedOwnerKey, PersistentDataType.STRING);
        if (serialized == null) {
            return null;
        }
        try {
            return UUID.fromString(serialized);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    void setFixedOwner(Furnace furnace, UUID owner) {
        furnace.getPersistentDataContainer().set(
                fixedOwnerKey, PersistentDataType.STRING, owner.toString());
        furnace.getPersistentDataContainer().set(
                SkillsBridge.OWNER_KEY, PersistentDataType.STRING, owner.toString());
    }

    void ensureSkillsOwner(Furnace furnace) {
        if (furnace == null) {
            return;
        }
        UUID fixed = fixedOwner(furnace);
        if (fixed == null) {
            return;
        }
        String current = furnace.getPersistentDataContainer().get(
                SkillsBridge.OWNER_KEY, PersistentDataType.STRING);
        if (!fixed.toString().equals(current)) {
            furnace.getPersistentDataContainer().set(
                    SkillsBridge.OWNER_KEY, PersistentDataType.STRING, fixed.toString());
            furnace.update(true, false);
        }
    }

    NamespacedKey blueprintKey(Material type) { return upgrades().blueprintKey(type); }
    EnumMap<FurnaceUpgrade, Integer> blueprint(Player player, Material type) { return upgrades().blueprint(player, type); }
    EnumMap<FurnaceUpgrade, Integer> blueprintLevels(Furnace furnace) { return upgrades().blueprintLevels(furnace); }
    void applyBlueprint(Player player, BlockKey key) { upgrades().applyBlueprint(player, key); }
    void applyBlueprint(Player player, BlockKey key, int approvedSteps) { upgrades().applyBlueprint(player, key, approvedSteps); }

    int level(Furnace furnace, FurnaceUpgrade upgrade) {
        Integer stored = furnace.getPersistentDataContainer().get(
                levelKeys.get(upgrade), PersistentDataType.INTEGER);
        return Math.max(0, Math.min(maximumLevel(upgrade), stored == null ? 0 : stored));
    }

    void setLevel(Furnace furnace, FurnaceUpgrade upgrade, int level) { upgrades().setLevel(furnace, upgrade, level); }
    Map<String, Integer> portableLevels(Furnace furnace) { return upgrades().portableLevels(furnace); }

    boolean canAddBonus(Furnace furnace, ItemStack eventResult) { return rewards().canAddBonus(furnace, eventResult); }
    int applyMultiSmelt(Furnace furnace, FurnaceSmeltEvent event) { return rewards().applyMultiSmelt(furnace, event); }
    void scheduleAdditionalExperience(Furnace furnace, FurnaceSmeltEvent event, int additionalInputs) { rewards().scheduleAdditionalExperience(furnace, event, additionalInputs); }

    /** Owner-wide pending skill XP; viewing this value never delivers or consumes it. */
    double queuedSkillExperience(UUID owner) {
        if (owner == null) return 0.0D;
        return PendingSkillXp.total(pendingSkillExperience, owner);
    }

    /** {@code pending-furnace-skill-xp.json}, schema 2: XP and an atomic legacy-import marker. */
    record PendingState(Map<String, Double> pending, boolean legacyImported) {
        PendingState(Map<String, Double> pending) { this(pending, false); }
        PendingState {
            pending = pending == null ? Map.of() : Map.copyOf(pending);
        }

        static PendingState empty() {
            return new PendingState(Map.of());
        }
    }

    static final int PENDING_SCHEMA = 2;

    int upgradeCost(FurnaceUpgrade upgrade, int currentLevel) { return upgrades().upgradeCost(upgrade, currentLevel); }

    boolean takeExperience(Player player, int cost) {
        if (cost <= 0 || player.getGameMode() == GameMode.CREATIVE) {
            return true;
        }
        return plugin.core().player().withdrawExperience(player, cost);
    }

    String ownerName(CommandSender viewer, UUID owner) {
        if (owner == null) {
            return plugin.lang().plain(viewer, "furnace.unknown-owner");
        }
        String name = Bukkit.getOfflinePlayer(owner).getName();
        return name == null || name.isBlank() ? owner.toString() : name;
    }

    // ---------------------------------------------------------------------------------------------
    // Furnace index (web page "My structures"; never loads chunks)

    public void onFurnaceBreak(org.bukkit.event.block.BlockBreakEvent event) { listener().onFurnaceBreak(event); }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFurnaceChunkUnload(org.bukkit.event.world.ChunkUnloadEvent event) {
        int chunkX = event.getChunk().getX();
        int chunkZ = event.getChunk().getZ();
        // Furnace metrics are transient and keyed by world/coordinates; remove the unloaded chunk's entries.
        UUID worldId = event.getWorld().getUID();
        metrics.removeChunk(worldId, chunkX, chunkZ);
    }

    public void onEntityExplode(org.bukkit.event.entity.EntityExplodeEvent event) { listener().onEntityExplode(event); }
    public void onBlockExplode(org.bukkit.event.block.BlockExplodeEvent event) { listener().onBlockExplode(event); }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onChunkLoad(org.bukkit.event.world.ChunkLoadEvent event) {
        if (!enabled) return;
        org.bukkit.Chunk chunk = event.getChunk();
        tasks.region(chunk.getWorld(), chunk.getX(), chunk.getZ(), () -> listener().scanChunk(chunk));
    }

    // ---------------------------------------------------------------------------------------------
    // Web page (called by BlocksWeb on the server thread)

    List<Map.Entry<BlockKey, FurnaceIndex.Entry>> furnacesOwnedBy(UUID owner) {
        return index.of(owner);
    }

    List<Map.Entry<BlockKey, FurnaceIndex.Entry>> allFurnaces() {
        return index.all();
    }

    boolean ownershipGone(BlockKey key, UUID owner) {
        var entry = index.get(key);
        return !indexStore.readOnly() && (entry == null || !owner.equals(entry.owner()));
    }

    FurnaceIndex.Entry indexed(BlockKey key) {
        return index.get(key);
    }

    /** Same rule as the upgrade dialog: the fixed owner, or {@code blockintegrations.furnaces.manage-others}. */
    boolean webAccess(Player player, UUID owner) {
        return player.getUniqueId().equals(owner) || player.hasPermission("blockintegrations.furnaces.manage-others");
    }

    com.google.gson.JsonObject webView(BlockKey key, FurnaceIndex.Entry entry, String language) { return web().webView(key, entry, language); }
    com.google.gson.JsonObject webGuide(String language) { return web().webGuide(language); }

    String ownerName(String language, UUID owner) {
        if (owner == null) return plugin.lang().plain(language, "furnace.unknown-owner");
        String name = Bukkit.getOfflinePlayer(owner).getName();
        return name == null || name.isBlank() ? owner.toString().substring(0, 8) : name;
    }

    static boolean isFurnace(Material material) {
        return material == Material.FURNACE || material == Material.BLAST_FURNACE
                || material == Material.SMOKER;
    }

    String furnaceName(CommandSender viewer, Material material) {
        return plugin.lang().plain(viewer, furnaceNameKey(material));
    }

    /** Language key of a furnace block name. */
    static String furnaceNameKey(Material material) {
        return switch (material) {
            case BLAST_FURNACE -> "furnace.name.blast-furnace";
            case SMOKER -> "furnace.name.smoker";
            default -> "furnace.name.furnace";
        };
    }

    private static double bounded(double value, double minimum, double maximum) {
        return Math.max(minimum, Math.min(maximum, value));
    }

    /** One decimal place with the viewer's decimal separator. */
    private String decimal(CommandSender viewer, double value) {
        return plugin.number(viewer, "%.1f", value);
    }

}
