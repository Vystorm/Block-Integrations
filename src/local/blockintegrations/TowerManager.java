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
import java.util.Set;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.block.Block;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Item;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.PluginManager;
import org.bukkit.scheduler.BukkitTask;
import net.kyori.adventure.text.Component;

final class TowerManager implements Listener {
    /** Internal part of this class, see {@link TowerSettings}; made on first use (stateless, a second copy from a race does no harm). */
    private TowerSettings settingsPart;
    TowerSettings settings() { TowerSettings h = settingsPart; if (h == null) settingsPart = h = new TowerSettings(this); return h; }
    /** Internal part of this class, see {@link TowerSaves}; made on first use (stateless, a second copy from a race does no harm). */
    private TowerSaves savesPart;
    TowerSaves saves() { TowerSaves h = savesPart; if (h == null) savesPart = h = new TowerSaves(this); return h; }
    /** Internal part of this class, see {@link TowerScan}; made on first use (stateless, a second copy from a race does no harm). */
    private TowerScan scanPart;
    TowerScan scan() { TowerScan h = scanPart; if (h == null) scanPart = h = new TowerScan(this); return h; }
    /** Internal part of this class, see {@link TowerWeb}; made on first use (stateless, a second copy from a race does no harm). */
    private TowerWeb webPart;
    TowerWeb web() { TowerWeb h = webPart; if (h == null) webPart = h = new TowerWeb(this); return h; }
    /** Internal part of this class, see {@link TowerCommands}; made on first use (stateless, a second copy from a race does no harm). */
    private TowerCommands commandsPart;
    TowerCommands commands() { TowerCommands h = commandsPart; if (h == null) commandsPart = h = new TowerCommands(this); return h; }
    /** Internal part of this class, see {@link TowerMenus}; made on first use (stateless, a second copy from a race does no harm). */
    private TowerMenus menusPart;
    TowerMenus menus() { TowerMenus h = menusPart; if (h == null) menusPart = h = new TowerMenus(this); return h; }
    /** Internal part of this class, see {@link TowerLoot}; made on first use (stateless, a second copy from a race does no harm). */
    private TowerLoot lootPart;
    TowerLoot loot() { TowerLoot h = lootPart; if (h == null) lootPart = h = new TowerLoot(this); return h; }
    /** Internal part of this class, see {@link TowerCombat}; made on first use (stateless, a second copy from a race does no harm). */
    private TowerCombat combatPart;
    TowerCombat combat() { TowerCombat h = combatPart; if (h == null) combatPart = h = new TowerCombat(this); return h; }
    /** Internal part of this class, see {@link TowerListener}; made on first use (stateless, a second copy from a race does no harm). */
    private TowerListener listenerPart;
    TowerListener listener() { TowerListener h = listenerPart; if (h == null) listenerPart = h = new TowerListener(this); return h; }
    // Same entries as before the split, kept so callers that look them up by name still find them.
    private void loadSettings() { settings().loadSettings(); }
    private void loadTowers() { saves().loadTowers(); }
    private void saveTowers() { saves().saveTowers(); }
    void registerStorageDiagnostics() { store.registerDiagnostics(plugin.core().admin().diagnostics(), plugin.host()); }

    final BlockIntegrations plugin;
    final Map<BlockKey, Tower> towers = new java.util.concurrent.ConcurrentHashMap<>();
    final Map<BlockKey, Inventory> lootInventories = new java.util.concurrent.ConcurrentHashMap<>();
    final Map<UUID, TowerDamageCredit> towerDamageCredits = new java.util.concurrent.ConcurrentHashMap<>();
    final Set<UUID> towerDamageInProgress = java.util.concurrent.ConcurrentHashMap.newKeySet();
    final Map<TowerType, TowerCombatStats> combatStats = new EnumMap<>(TowerType.class);
    final Map<TowerUpgrade, List<Integer>> upgradeCosts = new EnumMap<>(TowerUpgrade.class);
    /** {@code towers.json} as Core VersionedStore (atomic writes, schema envelope). */
    final StateFile<TowersState> store;

    boolean enabled;
    boolean pauseWhenLootFull;
    int maximumUpgradeLevel;
    long attackTaskPeriod;
    int lootInventorySize;
    long lootCreditDurationTicks;
    boolean captureNearbyPluginDrops;
    double nearbyPluginDropRadius;
    boolean dropLootWhenBroken;
    // Besitz, XP-Regeln und Zielauswahl (siehe config towers.*)
    int maximumTowersPerPlayer;
    boolean experienceRequiresPlayer;
    double experiencePlayerRadius;
    boolean experienceFromSpawners;
    boolean lineOfSight;
    boolean ignoreNamedMobs;
    long saveDelayTicks;
    /** Wer zuletzt einen Turmkopf gesetzt hat (für den Besitz bei der Erkennung). */
    final Map<BlockKey, UUID> recentPlacers = new java.util.concurrent.ConcurrentHashMap<>();
    final java.util.Set<BlockKey> lootFullNotices = java.util.concurrent.ConcurrentHashMap.newKeySet();
    final Map<BlockKey, ItemStack> rejectedLoot = new java.util.concurrent.ConcurrentHashMap<>();
    /** Core task group of this manager (attack loop, deferred block checks, batched saves); closed on shutdown. */
    final TaskGroup tasks;
    final TowerEffects effects;
    BukkitTask attackTask;
    final java.util.concurrent.atomic.AtomicBoolean saveQueued = new java.util.concurrent.atomic.AtomicBoolean();
    /** Folia: each tower attacks on the thread of its chunk (inline on Paper, as before). */
    final Places places;
    long nextSaveRevision;
    private long lastWrittenRevision;
    volatile long towerTick;
    private volatile long attackCycles;
    private final java.util.concurrent.atomic.AtomicLong attacksFired = new java.util.concurrent.atomic.AtomicLong();

    record TowerDamageCredit(BlockKey towerKey, long expiresAtTick) {
    }

    TowerManager(BlockIntegrations plugin) {
        this.plugin = plugin;
        this.tasks = plugin.core().tasks().of(plugin.host(), "BlockIntegrations/TowerManager");
        this.effects = new TowerEffects(plugin);
        this.places = new Places(tasks);
        this.store = new StateFile<>(new File(plugin.getDataFolder(), "towers.json").toPath(), "BlockIntegrations/TowerManager",
                TowersState.class, STATE_SCHEMA, STATE_MIGRATIONS, TowersState::empty, plugin.core().data().files());
    }

    /**
     * The other shared events go through Core's stages too. Explosions, pistons and fluids may not take a tower
     * apart (PROTECT); the sneak click on a tower is the feature acting on an allowed click (ACT); the kill credit
     * follows the final damage (OBSERVE). None of the handlers sees a cancelled event. Taking over the drops of a
     * tower kill stays a listener at MONITOR, see {@link #onEntityDeath}.
     */
    void handleSharedEvents(Vystorm.vystorm_core._coreMethods.eventRegulator.EventStages stages) {
        stages.handle(plugin.host(), org.bukkit.event.entity.EntityExplodeEvent.class, Vystorm.vystorm_core._coreMethods.eventRegulator.EventStage.PROTECT, this::onEntityExplode);
        stages.handle(plugin.host(), org.bukkit.event.block.BlockExplodeEvent.class, Vystorm.vystorm_core._coreMethods.eventRegulator.EventStage.PROTECT, this::onBlockExplode);
        stages.handle(plugin.host(), org.bukkit.event.block.BlockPistonExtendEvent.class, Vystorm.vystorm_core._coreMethods.eventRegulator.EventStage.PROTECT, this::onPistonExtend);
        stages.handle(plugin.host(), org.bukkit.event.block.BlockPistonRetractEvent.class, Vystorm.vystorm_core._coreMethods.eventRegulator.EventStage.PROTECT, this::onPistonRetract);
        stages.handle(plugin.host(), org.bukkit.event.block.BlockFromToEvent.class, Vystorm.vystorm_core._coreMethods.eventRegulator.EventStage.PROTECT, this::onFluid);
        stages.handle(plugin.host(), PlayerInteractEvent.class, Vystorm.vystorm_core._coreMethods.eventRegulator.EventStage.ACT, this::onTowerInteract);
        stages.handle(plugin.host(), EntityDamageEvent.class, Vystorm.vystorm_core._coreMethods.eventRegulator.EventStage.OBSERVE, this::onEntityDamaged);
        stages.handle(plugin.host(), EntityDeathEvent.class, Vystorm.vystorm_core._coreMethods.eventRegulator.EventStage.OBSERVE, true, this::onEntityDeath);
    }
    void start() {
        settings().loadSettings();
        saves().loadTowers();
        PluginManager pluginManager = plugin.getServer().getPluginManager();
        pluginManager.registerEvents(this, plugin.host());
        handleBlockEvents(plugin.core().priority().stages());
        handleSharedEvents(plugin.core().priority().stages());
        scan().scanLoadedChunks();
        combat().startAttackTask();
    }

    void shutdown() {
        effects.close();
        tasks.close();
        attackTask = null;
        loot().closeAndSyncLootInventories();
        saves().saveTowers();
    }

    synchronized void recoverStorage(List<String> results) {
        if (!store.readOnly()) return;
        lastWrittenRevision = nextSaveRevision;
        store.recover(results, () -> towers.isEmpty() && lootInventories.isEmpty(), state -> {
            for (var entry : state.towers().entrySet()) {
                BlockKey.parse(entry.getKey());
                TowerRecord record = entry.getValue();
                if (TowerType.byConfigKey(record.type()) == null) throw new IllegalArgumentException("unknown tower");
                if (record.owner() != null && !record.owner().isBlank()) UUID.fromString(record.owner());
                for (var slot : record.loot().entrySet())
                    if (slot.getKey() < 0 || slot.getKey() >= 54 || plugin.core().data().dataEncoder().decodeItem(slot.getValue()) == null)
                        throw new IllegalArgumentException("invalid tower loot");
            }
            saves().loadTowers(state);
        });
    }

    void reloadSettings() {
        loot().closeAndSyncLootInventories();
        settings().loadSettings();
        validateLoadedTowers();
        scan().scanLoadedChunks();
        combat().startAttackTask();
    }

    int towerCount() {
        return towers.size();
    }

    long attackCycles() {
        return attackCycles;
    }

    long attacksFired() {
        return attacksFired.get();
    }

    int maximumUpgradeLevel() {
        return maximumUpgradeLevel;
    }

    void sendTowerGuide(CommandSender sender) { commands().sendTowerGuide(sender); }
    List<Component> towerGuideLines(CommandSender viewer) { return commands().towerGuideLines(viewer); }

    /** Coloured tower name in the viewer's language. */
    Component name(CommandSender viewer, TowerType type) {
        return plugin.lang().component(viewer, type.nameKey()).colorIfAbsent(type.color);
    }

    String plainName(CommandSender viewer, TowerType type) {
        return plugin.lang().plain(viewer, type.nameKey());
    }

    Component structureLine(CommandSender viewer, TowerType type) { return commands().structureLine(viewer, type); }

    /**
     * Block break and place go through Core's stages, so Core decides when they run among all Vystorm plugins.
     * A tower of another owner denies its break first (PROTECT); the stored towers follow the final outcome in
     * OBSERVE. None of the handlers sees a cancelled event.
     */
    void handleBlockEvents(Vystorm.vystorm_core._coreMethods.eventRegulator.EventStages stages) {
        stages.handle(plugin.host(), BlockBreakEvent.class, Vystorm.vystorm_core._coreMethods.eventRegulator.EventStage.PROTECT, this::onBreakOthers);
        stages.handle(plugin.host(), BlockPlaceEvent.class, Vystorm.vystorm_core._coreMethods.eventRegulator.EventStage.ADJUST, listener()::checkHeadPlacement);
        stages.handle(plugin.host(), BlockPlaceEvent.class, Vystorm.vystorm_core._coreMethods.eventRegulator.EventStage.OBSERVE, this::onBlockPlace);
        stages.handle(plugin.host(), BlockBreakEvent.class, Vystorm.vystorm_core._coreMethods.eventRegulator.EventStage.OBSERVE, this::onBlockBreak);
    }

    public void onBlockPlace(BlockPlaceEvent event) { listener().onBlockPlace(event); }
    public void onBlockBreak(BlockBreakEvent event) { listener().onBlockBreak(event); }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onBlockDrop(BlockDropItemEvent event) {
        if (!enabled || event.isCancelled()) return;
        BlockKey key = BlockKey.of(event.getBlock());
        Tower tower = towers.get(key);
        if (tower == null || event.getBlockState().getType() != tower.type.core) return;
        Map<String, Integer> levels = new HashMap<>();
        for (TowerUpgrade upgrade : TowerUpgrade.values()) levels.put(upgrade.configKey, tower.level(upgrade));
        for (Item drop : event.getItems()) {
            ItemStack item = drop.getItemStack();
            if (item.getType() != tower.type.core || item.getAmount() != 1) continue;
            ItemStack portable = plugin.portableBlocks().write(item, event.getPlayer(), "tower", tower.type.configKey, levels, null, 0);
            plugin.portableBlocks().setting(portable, "tower_target", tower.targetProfile.name());
            plugin.portableBlocks().setting(portable, "tower_redstone", tower.redstoneMode.name());
            if (tower.owner() != null && !tower.controls.snapshot().isEmpty()) {
                plugin.portableBlocks().setting(portable, "sharing_owner", tower.owner().toString());
                plugin.portableBlocks().setting(portable, "tower_grants", new com.google.gson.Gson().toJson(tower.controls.snapshot()));
            }
            drop.setItemStack(portable);
            DebugMessages.low("[TowerManager] Tower upgrades stored on the item: " + tower.type.configKey);
            break;
        }
        // Loot and kill XP retain their configured, separate drops; never copy them into the head as well.
        removeTower(key);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onChunkLoad(ChunkLoadEvent event) {
        if (enabled) {
            Chunk chunk = event.getChunk();
            tasks.region(chunk.getWorld(), chunk.getX(), chunk.getZ(), () -> scan().scanChunk(chunk));
        }
    }

    public void onTowerInteract(PlayerInteractEvent event) { listener().onTowerInteract(event); }
    boolean canInspectIncomplete(Player player, Tower tower, Block core) { return menus().canInspectIncomplete(player, tower, core); }
    void sendMachineDiagnostic(Player player, TowerType type, MachineDiagnostics.Report report) { menus().sendMachineDiagnostic(player, type, report); }

    void attackTick() {
        towerTick += attackTaskPeriod;
        attackCycles++;
        towerDamageCredits.values().removeIf(credit -> towerTick > credit.expiresAtTick()
                || !towers.containsKey(credit.towerKey()));
        List<BlockKey> invalid = new ArrayList<>();
        long tick = towerTick, cycles = attackCycles;
        for (Tower tower : List.copyOf(towers.values())) {
            places.due(tower.key, tower.key, () -> {
                if (towers.get(tower.key) == tower) attackTick(tower, tick, cycles, invalid);
            });
        }
        for (BlockKey key : invalid) {
            removeTower(key);
        }
    }

    /**
     * One tower, on the thread of its chunk. A broken tower goes to {@code invalid} and is removed after the pass, as
     * always; on Folia the pass is long over when this runs, so it is removed at once.
     */
    void attackTick(Tower tower, long towerTick, long attackCycles, List<BlockKey> invalid) {
        Block core = loadedCore(tower.key);
        if (core == null) {
            return;
        }
        if (TowerType.detect(core) != tower.type) {
            if (core.getType() != tower.type.core) {
                if (Places.folia()) removeTower(tower.key);
                else invalid.add(tower.key);
            } else if (attackCycles % 20 == 0) // Unvollständiger Turm: sichtbarer Hinweis statt stiller Pause.
                plugin.core().particle().spawn(Particle.SMOKE, core.getLocation().add(0.5D, 1.0D, 0.5D), 4, 0.15D, 0.1D, 0.15D, 0.0D, null);
            return;
        }
        if (!combat().redstoneActive(tower, core)) return;
        if (towerTick < tower.nextAttackTick) {
            return;
        }
        if (!flags(plugin).allowed(Key.TOWERS, core.getLocation())) return;
        boolean blocked = loot().lootBlocked(tower);
        if (!blocked) lootFullNotices.remove(tower.key);
        if (pauseWhenLootFull && blocked) {
            loot().notifyLootFull(tower);
            return;
        }
        TowerCombatStats stats = combatStats.get(tower.type);
        double range = stats.range(activeLevel(tower, TowerUpgrade.RANGE));
        LivingEntity target = combat().findTarget(tower, core, range);
        if (target == null) {
            return;
        }
        combat().attack(tower, core, target, stats);
        attacksFired.incrementAndGet();
        tower.nextAttackTick = towerTick
                + stats.cooldownTicks(activeLevel(tower, TowerUpgrade.SPEED));
    }

    boolean mayManageControls(Player player, Tower tower) {
        return player.isOnline() && player.hasPermission("blockintegrations.towers") && towers.get(tower.key) == tower
                && validTower(tower.key) && near(player, tower.key) && !store.readOnly()
                && (player.hasPermission("blockintegrations.admin") || player.getUniqueId().equals(tower.owner()));
    }

    void openSharing(Player player, Tower tower) { menus().openSharing(player, tower); }

    /**
     * Keine benannten Mobs (Haustiere, Boss-/Eventmobs), keine neutralen Mobs, solange sie nicht angreifen, und nichts
     * in Arena-, Spawn- oder Schutzzonen oder in einer fremden Stadt.
     */
    /** SpawnDirector-Mobs tragen einen Namen ("[Lv. 5] Zombie", "[Elite] …"), sind aber normale Gegner – trotzdem angreifen. */
    static final org.bukkit.NamespacedKey DIRECTOR_MOB = org.bukkit.NamespacedKey.fromString("spawndirector:director_mob");
    static final org.bukkit.NamespacedKey DIRECTOR_SLOT = org.bukkit.NamespacedKey.fromString("spawndirector:structure_slot");

    public void onEntityDamaged(EntityDamageEvent event) { listener().onEntityDamaged(event); }
    public void onEntityDeath(EntityDeathEvent event) { listener().onEntityDeath(event); }
    void collectNearbyPluginDrops(BlockKey key, Location deathLocation) { loot().collectNearbyPluginDrops(key, deathLocation); }
    java.util.Collection<ItemStack> storeLoot(Tower tower, List<ItemStack> drops, boolean looting) { return loot().storeLoot(tower, drops, looting); }
    boolean waitingForLoot(Tower tower) { return loot().waitingForLoot(tower); }
    void openTowerFromChat(Player player, BlockKey key) { menus().openTowerFromChat(player, key); }

    /** Chat buttons replace the physical interaction only for owners and admins (no remote city access). */
    boolean ownsOrAdmin(Player player, Tower tower) {
        if (player.hasPermission("blockintegrations.admin") || player.getUniqueId().equals(tower.owner())) return true;
        plugin.lang().send(player, "tower.owned-by", "owner", ownerName(player, tower.owner()));
        return false;
    }

    boolean towerCommand(CommandSender sender, String[] args) { return commands().towerCommand(sender, args); }
    int pageCount(CommandSender sender, String owner, boolean nearby) { return commands().pageCount(sender, owner, nearby); }
    List<String> ownerNames() { return commands().ownerNames(); }

    // ---------------------------------------------------------------------------------------------
    // Web page (called by BlocksWeb on the server thread)

    /** Towers of one owner, sorted by world and position. */
    List<Tower> towersOwnedBy(UUID owner) {
        return towers.values().stream().filter(t -> owner.equals(t.owner())).sorted(TOWER_ORDER).toList();
    }

    List<Tower> allTowers() {
        return towers.values().stream().sorted(TOWER_ORDER).toList();
    }

    boolean ownershipGone(BlockKey key, UUID owner) {
        var entry = towers.get(key);
        return !store.readOnly() && (entry == null || !owner.equals(entry.owner()));
    }

    Tower tower(BlockKey key) {
        return towers.get(key);
    }

    int maximumTowersPerPlayer() {
        return maximumTowersPerPlayer;
    }

    static final java.util.Comparator<Tower> TOWER_ORDER = java.util.Comparator
            .<Tower, String>comparing(t -> t.key.worldId().toString())
            .thenComparingInt(t -> t.key.x()).thenComparingInt(t -> t.key.z()).thenComparingInt(t -> t.key.y());

    /**
     * Remote access from the web page: the owner or an admin, like the chat buttons (city members only get access
     * standing at the tower in game).
     */
    boolean webAccess(Player player, Tower tower) {
        return player.hasPermission(BlockIntegrations.ADMIN_PERMISSION) || player.getUniqueId().equals(tower.owner());
    }

    /** {@code active}, {@code incomplete} or {@code unloaded} (the chunk is never loaded for this). */
    String state(Tower tower) {
        Block core = loadedCore(tower.key);
        if (core == null) return "unloaded";
        return TowerType.detect(core) == tower.type ? "active" : "incomplete";
    }

    com.google.gson.JsonObject webView(Tower tower, String language) { return web().webView(tower, language); }
    com.google.gson.JsonArray lootItems(Tower tower) { return loot().lootItems(tower); }
    String lootBlocker(Player player, Tower tower) { return loot().lootBlocker(player, tower); }

    static boolean near(Player player, BlockKey key) {
        Location target = ChatLinks.location(key);
        return target != null && player.getWorld().equals(target.getWorld())
                && player.getLocation().distanceSquared(target.clone().add(0.5D, 0.5D, 0.5D))
                <= ChatLinks.REMOTE_RANGE * ChatLinks.REMOTE_RANGE;
    }

    /** Result of taking loot from the web page. */
    record LootTake(String blocker, boolean changed, int moved, boolean inventoryFull) {}

    LootTake takeLoot(Player player, BlockKey key, int slot, String material, int amount) { return loot().takeLoot(player, key, slot, material, amount); }
    com.google.gson.JsonObject webGuide(String language) { return web().webGuide(language); }

    String ownerName(String language, UUID owner) {
        if (owner == null) return plugin.lang().plain(language, "tower.nobody");
        String name = Bukkit.getOfflinePlayer(owner).getName();
        return name == null ? owner.toString().substring(0, 8) : name;
    }

    // ---------------------------------------------------------------------------------------------
    // Besitz und Zugriff

    /** Stadt (Core-Regionsregister), in der ein Block steht; leer in der Wildnis. */
    java.util.Optional<String> cityAt(Location location) {
        return plugin.core().area().regions().top(location, "city").map(r -> r.id());
    }

    /**
     * Wer einen Turm nutzen darf: Admins, der Erbauer, und in einer Stadt die Mitglieder mit Baurecht (die
     * CityClaim-Prüfung hat die Interaktion dann bereits zugelassen). Ein Turm ohne Besitzer (ältere Daten) geht an
     * den ersten berechtigten Nutzer über.
     */
    boolean mayUse(Player player, Tower tower, boolean message) {
        if (tower != null && player.hasPermission("blockintegrations.towers") && (tower.controls.allows(player.getUniqueId(), TowerControls.Right.LOOT)
                || tower.controls.allows(player.getUniqueId(), TowerControls.Right.UPGRADE))) return true;
        return mayAccess(player, tower, TowerControls.Right.USE, message);
    }

    boolean mayAccess(Player player, Tower tower, TowerControls.Right right, boolean message) {
        if (!player.hasPermission("blockintegrations.towers")) return false;
        if (tower == null) return false;
        if (player.hasPermission("blockintegrations.admin")) return true;
        UUID owner = tower.owner();
        if (owner == null) {
            tower.owner(player.getUniqueId());
            queueSave();
            plugin.structuresChanged(player.getUniqueId());
            plugin.lang().send(player, "tower.claimed");
            return true;
        }
        if (owner.equals(player.getUniqueId()) || tower.controls.allows(player.getUniqueId(), right)) return true;
        Block core = loadedCore(tower.key);
        if (core != null && cityAt(core.getLocation()).isPresent()
                && ChestAccess.cityMember(player.getUniqueId(), core.getLocation())) return true;
        if (message) plugin.lang().send(player, "tower.owned-by", "owner", ownerName(player, owner));
        return false;
    }

    String ownerName(CommandSender viewer, UUID owner) {
        if (owner == null) return plugin.lang().plain(viewer, "tower.nobody");
        String name = Bukkit.getOfflinePlayer(owner).getName();
        return name == null ? owner.toString().substring(0, 8) : name;
    }

    boolean eligiblePlayerNearby(Tower tower, Block core) { return combat().eligiblePlayerNearby(tower, core); }
    void showRange(Player player, Tower tower) { menus().showRange(player, tower); }

    // ---------------------------------------------------------------------------------------------
    // Schutz der Turmblöcke

    /** Kopf, Sockel, Fundament und Ring eines erkannten Turms. */
    boolean towerBlock(Block block) {
        UUID world = block.getWorld().getUID();
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) for (int dy = 0; dy <= 2; dy++) {
            if (Math.abs(dx) + Math.abs(dz) > 1 && dy != 2) continue;
            Tower tower = towers.get(new BlockKey(world, block.getX() + dx, block.getY() + dy, block.getZ() + dz));
            if (tower == null) continue;
            int rx = -dx, ry = -dy, rz = -dz; // Lage des Blocks relativ zum Kopf
            if (rx == 0 && rz == 0 && ry >= -2 && ry <= 0) return true;
            if (ry == -2 && Math.abs(rx) + Math.abs(rz) == 1) return true;
        }
        return false;
    }

    public void onEntityExplode(org.bukkit.event.entity.EntityExplodeEvent event) { listener().onEntityExplode(event); }
    public void onBlockExplode(org.bukkit.event.block.BlockExplodeEvent event) { listener().onBlockExplode(event); }
    public void onPistonExtend(org.bukkit.event.block.BlockPistonExtendEvent event) { listener().onPistonExtend(event); }
    public void onPistonRetract(org.bukkit.event.block.BlockPistonRetractEvent event) { listener().onPistonRetract(event); }
    public void onFluid(org.bukkit.event.block.BlockFromToEvent event) { listener().onFluid(event); }
    public void onBreakOthers(BlockBreakEvent event) { listener().onBreakOthers(event); }
    void openMenu(Player player, Tower tower) { menus().openMenu(player, tower); }
    UpgradeResult applyUpgrade(Player player, BlockKey key, TowerUpgrade upgrade, int expectedLevel, int expectedCost, boolean chat) { return menus().applyUpgrade(player, key, upgrade, expectedLevel, expectedCost, chat); }
    void upgradeSound(Player player) { menus().upgradeSound(player); }
    void lootSound(Player player) { menus().lootSound(player); }

    int activeLevel(Tower tower, TowerUpgrade upgrade) {
        return Math.min(tower.level(upgrade), maximumLevel(upgrade));
    }

    int maximumLevel(TowerUpgrade upgrade) {
        return Math.min(maximumUpgradeLevel, upgrade.maximumLevel);
    }

    boolean takeExperience(Player player, int cost) {
        if (cost <= 0 || player.getGameMode() == org.bukkit.GameMode.CREATIVE) {
            return true;
        }
        return plugin.core().player().withdrawExperience(player, cost);
    }

    int upgradeCost(TowerUpgrade upgrade, int currentLevel) {
        return TowerUpgradeCosts.at(upgradeCosts.get(upgrade), currentLevel);
    }

    Tower recognize(Block core) {
        return recognize(core, recentPlacers.get(BlockKey.of(core)));
    }

    Tower recognize(Block core, UUID placer) {
        TowerType detected = TowerType.detect(core);
        BlockKey key = BlockKey.of(core);
        Tower existing = towers.get(key);
        if (detected == null) {
            if (existing != null && core.getType() != existing.type.core) {
                removeTower(key);
            }
            return null;
        }
        if (existing != null && existing.type == detected) {
            return existing;
        }
        if (!flags(plugin).allowed(Key.TOWERS, core.getLocation())) return null;
        UUID owner = placer != null ? placer : recentPlacers.get(key);
        if (owner != null) {
            Player builder = Bukkit.getPlayer(owner);
            if (builder != null && !builder.hasPermission("blockintegrations.towers")) {
                plugin.lang().send(builder, "tower.no-build");
                return null;
            }
            long owned = towers.values().stream().filter(t -> owner.equals(t.owner())).count();
            if (maximumTowersPerPlayer > 0 && owned >= maximumTowersPerPlayer
                    && (builder == null || !builder.hasPermission("blockintegrations.admin"))) {
                if (builder != null) plugin.core().compat().platform().sendMessage(builder, plugin.lang().component(builder, "tower.limit",
                                "owned", owned, "max", maximumTowersPerPlayer)
                        .append(plugin.core().message().chat().command(plugin.lang().plain(builder, "tower.my-towers"),
                                plugin.lang().plain(builder, "tower.my-towers-hover"),
                                "/blockintegrations towers list")));
                return null;
            }
        }
        Tower tower = new Tower(key, detected, 0, 0, 0, maximumUpgradeLevel);
        tower.owner(owner);
        towers.put(key, tower);
        queueSave();
        plugin.structuresChanged(owner);
        return tower;
    }

    void scheduleScanAround(Block changedBlock) { scan().scheduleScanAround(changedBlock); }

    private void validateLoadedTowers() {
        for (Tower tower : List.copyOf(towers.values())) {
            if (!Places.loaded(tower.key)) continue;
            places.at(tower.key, () -> {
                Block core = loadedCore(tower.key);
                if (core != null && core.getType() != tower.type.core && towers.get(tower.key) == tower) {
                    removeTower(tower.key);
                }
            });
        }
    }

    Block loadedCore(BlockKey key) { return scan().loadedCore(key); }
    boolean validTower(BlockKey key) { return scan().validTower(key); }
    void removeTower(BlockKey key) { scan().removeTower(key); }

    /** {@code towers.json}, schema 1: towers by block key; loot slots hold Core-encoded items (Paper serialization). */
    record TowersState(Map<String, TowerRecord> towers) {
        TowersState {
            towers = towers == null ? Map.of() : Map.copyOf(towers);
        }

        static TowersState empty() {
            return new TowersState(Map.of());
        }
    }

    record TowerRecord(String type, int damageLevel, int rangeLevel, int speedLevel, int lootingLevel, int storedExperience,
                       String owner, Map<Integer, String> loot, String targetProfile, String redstoneMode, Map<String, Integer> grants) {
        TowerRecord(String type, int damageLevel, int rangeLevel, int speedLevel, int lootingLevel, int storedExperience,
                String owner, Map<Integer, String> loot) {
            this(type, damageLevel, rangeLevel, speedLevel, lootingLevel, storedExperience, owner, loot, null, null, Map.of());
        }
        TowerRecord {
            grants = grants == null ? Map.of() : java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap<>(grants));
            loot = loot == null ? Map.of() : Map.copyOf(loot);
        }
    }

    static final int STATE_SCHEMA = 2;
    // Additive fields default to legacy ALL/ALWAYS/no personal grants. Schema bump prevents older writers dropping controls.
    static final Map<Integer, java.util.function.UnaryOperator<com.google.gson.JsonObject>> STATE_MIGRATIONS = Map.of(2, value -> value);

    void queueSave() { saves().queueSave(); }

    /** A delayed async snapshot must not overwrite newer rights, loot, or the final shutdown snapshot. */
    synchronized void persistSnapshot(long revision, TowersState state) {
        if (revision <= lastWrittenRevision) return;
        lastWrittenRevision = revision;
        store.save(state);
    }

    double positive(double value, double minimum) { return ConfigNumbers.positive(value, minimum); }

    double bounded(double value, double minimum, double maximum) { return ConfigNumbers.bounded(value, minimum, maximum); }

    String oneDecimal(double value) { return ConfigNumbers.oneDecimal(value); }
}
