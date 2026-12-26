package local.blockintegrations;

import local.blockintegrations.PluginFlags.Key;

import Vystorm.vystorm_core.API;
import Vystorm.vystorm_core.CoreApi;
import Vystorm.vystorm_core.lang.Lang;
import Vystorm.vystorm_core._parsersDebuggerEtc.debugger.DebugMessages;
import Vystorm.vystorm_core.compat.dialog.DialogButton;

import Vystorm.vystorm_core._uiMethods.menu.MenuCategory;
import Vystorm.vystorm_core._uiMethods.settings.ConfigSettings;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.block.Chest;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockFadeEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;

/**
 * Provides physical utility structures, attack towers and upgradable furnaces:
 * - light weighted (gold) pressure plate on copper: player inventory sorter
 * - heavy weighted (iron) pressure plate on copper: dropped-item vacuum
 * - slime block on redstone: directional launch pad (optionally a 3x3 slime field)
 * - ice on redstone: sprint booster
 * - white terracotta on copper on redstone: vertical launch with levitation
 * - honey block on redstone: heal aura
 */
public final class BlockIntegrations implements Listener {
    /** Internal part of this class, see {@link BlockSettings}; made on first use (stateless, a second copy from a race does no harm); private, so a mocked plugin still runs the real part. */
    private BlockSettings settingsValuesPart;
    private BlockSettings settingsValues() { BlockSettings h = settingsValuesPart; if (h == null) settingsValuesPart = h = new BlockSettings(this); return h; }
    // Same entries as before the split, kept so callers that look them up by name still find them.
    private void loadSettings() { settingsValues().loadSettings(); }
    private void registerSettings() { settingsValues().registerSettings(); }
    private void tryLaunch(Player player, Location jumpFrom) { launchPads().tryLaunch(player, jumpFrom); }
    private boolean hasItemsToSort(org.bukkit.inventory.PlayerInventory inventory, Set<Integer> lockedSlots, Set<Material> lockedItems) { return sorter().hasItemsToSort(inventory, lockedSlots, lockedItems); }
    /** Internal part of this class, see {@link BlockSortLocks}; made on first use (stateless, a second copy from a race does no harm); private, so a mocked plugin still runs the real part. */
    private BlockSortLocks sortLocksPart;
    private BlockSortLocks sortLocks() { BlockSortLocks h = sortLocksPart; if (h == null) sortLocksPart = h = new BlockSortLocks(this); return h; }
    /** Internal part of this class, see {@link BlockSorter}; made on first use (stateless, a second copy from a race does no harm); private, so a mocked plugin still runs the real part. */
    private BlockSorter sorterPart;
    private BlockSorter sorter() { BlockSorter h = sorterPart; if (h == null) sorterPart = h = new BlockSorter(this); return h; }
    /** The sorter part for the other parts (a static entry, so a mocked plugin still runs the real part). */
    static BlockSorter sorterOf(BlockIntegrations plugin) { return plugin.sorter(); }
    /** Internal part of this class, see {@link BlockWebParts}; made on first use (stateless, a second copy from a race does no harm); private, so a mocked plugin still runs the real part. */
    private BlockWebParts webPartsPart;
    private BlockWebParts webParts() { BlockWebParts h = webPartsPart; if (h == null) webPartsPart = h = new BlockWebParts(this); return h; }
    /** Internal part of this class, see {@link BlockLaunchPads}; made on first use (stateless, a second copy from a race does no harm); private, so a mocked plugin still runs the real part. */
    private BlockLaunchPads launchPadsPart;
    private BlockLaunchPads launchPads() { BlockLaunchPads h = launchPadsPart; if (h == null) launchPadsPart = h = new BlockLaunchPads(this); return h; }
    /** Internal part of this class, see {@link BlockRankings}; made on first use (stateless, a second copy from a race does no harm); private, so a mocked plugin still runs the real part. */
    private BlockRankings rankingsPartPart;
    private BlockRankings rankingsPart() { BlockRankings h = rankingsPartPart; if (h == null) rankingsPartPart = h = new BlockRankings(this); return h; }
    /** Internal part of this class, see {@link BlockCommandActions}; made on first use (stateless, a second copy from a race does no harm); private, so a mocked plugin still runs the real part. */
    private BlockCommandActions commandActionsPart;
    private BlockCommandActions commandActions() { BlockCommandActions h = commandActionsPart; if (h == null) commandActionsPart = h = new BlockCommandActions(this); return h; }
    /** Internal part of this class, see {@link BlockGuides}; made on first use (stateless, a second copy from a race does no harm); private, so a mocked plugin still runs the real part. */
    private BlockGuides guidesPart;
    private BlockGuides guides() { BlockGuides h = guidesPart; if (h == null) guidesPart = h = new BlockGuides(this); return h; }
    private final BlocksPlugin host;

    BlocksPlugin host() { return host; }

    BlockIntegrations(BlocksPlugin host) {
        this.host = host;
    }

    org.bukkit.configuration.file.FileConfiguration getConfig() { return host().getConfig(); }
    java.io.File getDataFolder() { return host().getDataFolder(); }
    java.util.logging.Logger getLogger() { return host().getLogger(); }
    org.bukkit.Server getServer() { return host().getServer(); }
    String getName() { return host().getName(); }
    boolean isEnabled() { return host().isEnabled(); }

    static final String ADMIN_PERMISSION = "blockintegrations.admin";
    /** Core sentinel for the dialog exit button; Core renders it as its localized "Close" label. */
    static final String CLOSE_LABEL = "Schlie\u00dfen";
    static final int FIRST_MAIN_INVENTORY_SLOT = 9;
    static final int LAST_MAIN_INVENTORY_SLOT = 35;

    static final Set<Material> BOOSTER_ICE_BLOCKS = Set.of(
            Material.ICE,
            Material.PACKED_ICE,
            Material.BLUE_ICE
    );

    private final Set<UUID> airbornePlayers = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final Map<UUID, Long> lastActivationTick = new java.util.concurrent.ConcurrentHashMap<>();
    final Map<UUID, Long> lastLaunchTick = new java.util.concurrent.ConcurrentHashMap<>();
    record BoosterCheck(BlockKey block, long tick, boolean allowed) {}
    final Map<UUID, BoosterCheck> boosterChecks = new java.util.concurrent.ConcurrentHashMap<>();
    final Map<UUID, Long> lastBoosterTick = new java.util.concurrent.ConcurrentHashMap<>();
    final Map<UUID, Long> lastFloatLaunchTick = new java.util.concurrent.ConcurrentHashMap<>();

    int sortRadius;
    long cooldownTicks;
    boolean includeTrappedChests;
    boolean showNothingMessage;

    private final Map<Player, Map<String, Long>> recentMachineSounds = java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

    void machineSound(String setting, Location at, Sound sound, float volume, float pitch) {
        if (!getConfig().getBoolean(setting, true)) return;
        long tick = Places.tick(this);
        for (Player listener : core().compat().platform().getNearbyPlayers(at, 16)) {
            Map<String, Long> recent = recentMachineSounds.computeIfAbsent(listener, ignored -> new java.util.concurrent.ConcurrentHashMap<>());
            Long previous = recent.get(setting);
            if (previous != null && tick >= previous && tick - previous < 20) continue;
            recent.put(setting, tick);
            listener.playSound(at, sound, volume, pitch);
        }
    }

    int vacuumRadius;
    long vacuumCooldownTicks;
    int harvestRadius;
    long harvestCooldownTicks;
    boolean harvestParticles;
    boolean harvestPauseWhenFull;
    long warpPadCooldownTicks;
    int xpCollectorRadius;

    boolean harvestPauseWhenFull() {
        return harvestPauseWhenFull;
    }

    boolean harvestParticles() {
        return harvestParticles;
    }
    boolean showVacuumNothingMessage;

    double launchVelocity;
    double launchMinimumUpwardVelocity;
    long launchCooldownTicks;
    boolean launchSound;

    double boosterVelocity;
    long boosterCooldownTicks;
    boolean boosterSound;
    boolean protectBoosterIce;

    double floatLaunchVelocity;
    int floatEffectDurationTicks;
    int floatEffectAmplifier;
    long floatLaunchCooldownTicks;
    boolean floatLaunchSound;
    API core;
    /** Menu follow-ups and the dashboard poll (Core task group, made on first use, closed in onDisable). */
    private Vystorm.vystorm_core.schedule.TaskGroup uiTasks;

    synchronized Vystorm.vystorm_core.schedule.TaskGroup uiTasks() {
        if (uiTasks == null) uiTasks = core().tasks().of(host(), "BlockIntegrations/ui");
        return uiTasks;
    }
    PluginFlags areaFlags = PluginFlags.NONE;

    static PluginFlags flags(BlockIntegrations plugin) {
        return plugin == null || plugin.areaFlags == null ? PluginFlags.NONE : plugin.areaFlags;
    }

    Lang lang;
    private RadiusPreviewManager radiusPreviews;
    ComboManager comboManager;
    TowerManager towerManager;
    private TrapManager trapManager;
    private AnvilManager anvilManager;
    private UtilityUpgradeManager utilityUpgrades;
    /** Tower markers, loot toast and portable tooltips for the client mod (Core {@code web-client-ui}); null without it. */
    TowerClient client;
    FurnaceManager furnaceManager;
    private WorkstationManager workstationManager;
    /** Throwable grenades (2.50.0); null when they could not start. */
    private Grenades grenades;
    private PortableBlockData portableBlocks;
    SortSlotLocks sortSlotLocks;
    SortItemLocks sortItemLocks;
    ChestPreferences chestPreferences;
    /** Menu "Chest priorities" (2.47.0); null when Core refused the panel. */
    ChestPriorityPanel chestPriorityPanel;
    /** Optional web page (Vystorm Core 0.24.0+ with web enabled); {@code null} without it. */
    StructureWeb web;
    private MachineDashboard dashboard;
    /** The building guide screen with the build pictures (2.48.0); null when Core's screen API is missing. */
    GuideScreen guideScreen;
    /** Whether Core's tutorial of this plugin was registered (tutorial.enabled at start). */
    boolean tutorialRegistered;

    /** Placeholders through api.placeholders() require Core 0.65.0. */
    static final String MIN_CORE_VERSION = BlocksPlugin.MIN_CORE_VERSION;

    /** Every feature switch as read in loadSettings; null (= all on) until then and in tests that mock the plugin. */
    volatile Feature.Switches switches;
    /** The switches online players last got their command list for (null before the first registration). */
    private Feature.Switches commandSwitches;

    /** Whether a feature (and blocks.enabled) is on; static so managers holding a mocked plugin read the real field. */
    static boolean enabled(BlockIntegrations plugin, Feature feature) {
        Feature.Switches current = plugin == null ? null : plugin.switches;
        return current == null || current.on(feature);
    }

    boolean on(Feature feature) { return enabled(this, feature); }

    /** True (and the shared message sent) when the feature is off; names the needed switch when only that one is off. */
    boolean off(CommandSender sender, Feature feature) {
        if (on(feature)) return false;
        Feature.Switches current = switches;
        Feature missing = null;
        if (current != null && !current.off().contains(feature))
            missing = feature != Feature.BLOCKS && current.off().contains(Feature.BLOCKS) ? Feature.BLOCKS : feature.needs;
        if (missing != null) lang.send(sender, "feature-needs", "switch", missing.path, "name", lang.plain(sender, missing.label()));
        else lang.send(sender, "feature-off");
        return true;
    }

    public void onEnable() {
        core = CoreApi.api().orElseThrow();
        core.admin().updates().spigot(host(), 139853);
        DebugMessages.mid("[BlockIntegrations] Connected to the Vystorm Core API");
        if (!core.compat().server().hasClass("org.bukkit.inventory.view.AnvilView"))
            getLogger().info("Native anvil enchantment bypass unavailable; enchantment upgrades require a valid vanilla result.");
        host().saveDefaultConfig();
        // Missing keys are added with their comments by Core's config editor (registered below); a config from before
        // 2.44.0 with combos.enabled: false keeps the heal block, harvester, warp pads and XP collector off.
        if (readConfig(core.data().yaml(), host()) != null) {
            getLogger().severe("Gameplay is suspended until config.yml is fixed and the plugin restarted.");
            getServer().getPluginManager().disablePlugin(host());
            return;
        }
        sortItemLocks = new SortItemLocks(new NamespacedKey(host(), "sort-locked-items"));
        sortSlotLocks = new SortSlotLocks(new NamespacedKey(host(), "sort-locked-slots"));
        chestPreferences = new ChestPreferences(new NamespacedKey(host(), "chest-preferences"));
        lang = core.lang().register(host());
        areaFlags = PluginFlags.create(CoreApi.has(CoreApi.Capability.AREA_FLAGS), this);
        lang.setLanguage(getConfig().getString("language", "auto"));
        syncTutorial();
        settingsValues().loadSettings();
        portableBlocks = new PortableBlockData(host(), lang);
        getServer().getPluginManager().registerEvents(this, host());
        // Core orders the handlers of the shared events; booster ice that may not melt is a protection
        core.priority().stages().handle(host(), BlockFadeEvent.class, Vystorm.vystorm_core._coreMethods.eventRegulator.EventStage.PROTECT, this::onBlockFade);
        radiusPreviews = new RadiusPreviewManager(this);
        radiusPreviews.start();
        comboManager = new ComboManager(this);
        comboManager.start();
        try {
            WarpPadMenuEntry.register(core.gui().playerMenu(), this, comboManager);
        } catch (RuntimeException failure) {
            // No player menu entry; /bi warppads share still works.
        }
        towerManager = new TowerManager(this);
        towerManager.start();
        trapManager = new TrapManager(this);
        trapManager.start();
        anvilManager = new AnvilManager(this);
        anvilManager.start();
        utilityUpgrades = new UtilityUpgradeManager(this);
        utilityUpgrades.start();
        furnaceManager = new FurnaceManager(this);
        furnaceManager.start();
        workstationManager = new WorkstationManager(this);
        workstationManager.start();
        try {
            grenades = new Grenades(this);
            grenades.start();
        } catch (RuntimeException | LinkageError failure) {
            grenades = null;
            getLogger().log(Level.WARNING, "Grenades unavailable", failure);
        }
        dashboard = new MachineDashboard(this);
        dashboard.start();
        try {
            guideScreen = new GuideScreen(this, core, lang);
        } catch (RuntimeException | LinkageError failure) {
            guideScreen = null; // the dialog guide still works
            DebugMessages.high("[BlockIntegrations] Guide screen unavailable: " + failure);
        }
        core.gui().registerMenu(host(), "blocks", lang.ref("menu.title"), Material.ANVIL,
                this::mayOpenGuide, this::openBlockGuideMenu, MenuCategory.BUILDING.group(),
                lang.ref("menu.description"));
        settingsValues().registerSettings();
        try { registerPlaceholders(core.placeholders()); }
        catch (RuntimeException failure) { getLogger().log(java.util.logging.Level.WARNING, "Placeholders not registered", failure); }
        for (Player online : Bukkit.getOnlinePlayers()) ownerNames.seen(online.getUniqueId(), online.getName());
        // owner names for blocks:machines: a few lookups per second, never inside the ranking source
        core.tasks().of(host(), "BlockIntegrations/Rankings").timer(20L, 20L,
                () -> ownerNames.resolve(4, id -> Bukkit.getOfflinePlayer(id).getName()));
        rankingsReady = true;
        rankingsPart().applyRankings();
        registerCommands();
        try {
            chestPriorityPanel = ChestPriorityPanel.register(this, core);
        } catch (RuntimeException failure) {
            chestPriorityPanel = null; // /bi chestpriority still works
            DebugMessages.high("[BlockIntegrations] Chest priorities menu unavailable: " + failure);
        }
        try {
            BlockConfigEditor.register(core.settings().config(), host(), lang, this::reloadAll);
            BlockConfigEditor.declareSwitches(core.settings().config(), host(), lang);
        } catch (RuntimeException failure) {
            DebugMessages.high("[BlockIntegrations] Config editor registration failed: " + failure);
        }
        if (on(Feature.WEB)) webParts().registerWeb();
        webParts().registerAdminModule();
        comboManager.registerStorageDiagnostics();
        towerManager.registerStorageDiagnostics();
        furnaceManager.registerStorageDiagnostics();
        core.data().migrationPreviews().register(host(), "legacy-combos",
                    getDataFolder().toPath().resolve("combos.yml"), LegacyComboPreview::convert);
        startClient();
        DebugMessages.mid("[BlockIntegrations] Enabled: sorter, vacuum, launcher, sprint booster, float lift, heal block, "
                + "seven attack towers with loot/XP and upgradable furnaces.");
    }

    public void onDisable() {
        if (dashboard != null) dashboard.stop();
        synchronized (this) { if (uiTasks != null) { uiTasks.close(); uiTasks = null; } }
        if (guideScreen != null) {
            try { guideScreen.shutdown(); } catch (RuntimeException ignored) { /* Core already stopped */ }
            guideScreen = null;
        }
        if (grenades != null) { grenades.shutdown(); grenades = null; }
        if (utilityUpgrades != null) utilityUpgrades.stop();
        if (anvilManager != null) anvilManager.shutdown();
        if (trapManager != null) trapManager.shutdown();
        if (radiusPreviews != null) {
            radiusPreviews.shutdown();
            radiusPreviews = null;
        }
        if (web != null) {
            web.shutdown();
            web = null;
        }
        if (comboManager != null) {
            comboManager.shutdown();
        }
        if (client != null) {
            try { client.shutdown(); } catch (RuntimeException ignored) { /* Core already stopped */ }
            client = null;
        }
        if (towerManager != null) {
            towerManager.shutdown();
        }
        if (furnaceManager != null) {
            furnaceManager.shutdown();
        }
        if (chestPriorityPanel != null) {
            try { chestPriorityPanel.close(); } catch (RuntimeException ignored) { /* Core already stopped */ }
            chestPriorityPanel = null;
        }
        if (core != null) {
            core.gui().unregisterMenus(host());
            core.dialogs().removeAll(host());
            DebugMessages.mid("[BlockIntegrations] Disabled.");
        }
    }

    private void startClient() {
        try {
            TowerClient started = new TowerClient(this);
            started.start();
            client = started;
        } catch (RuntimeException failure) {
            client = null;
            DebugMessages.high("[BlockIntegrations] Client-mod features unavailable: " + failure);
        }
    }

    /** Client-mod features, or {@code null} (not started, unit tests). */
    TowerClient client() {
        return client;
    }

    /** The grenades, or null (not started, unit tests). */
    Grenades grenades() {
        return grenades;
    }

    RadiusPreviewManager radiusPreviews() {
        return radiusPreviews;
    }

    public int enchantingTableTier(Block table) {
        return utilityUpgrades == null ? 0 : utilityUpgrades.tier(table, UtilityUpgrade.TABLE);
    }

    public API core() {
        return Objects.requireNonNull(core, "Vystorm Core API is not bound");
    }

    /**
     * {@code saveConfig()} for the settings menu and migrations through Core (0.91.0): a config.yml with a YAML error is
     * never saved over (the change stays active until the next restart). True when the file was written.
     */
    boolean saveConfig() { return core().data().yaml().safeSave(host()); }

    void dashboardCommand(Player player) { if (!off(player, Feature.DASHBOARD)) dashboard.open(player, 0); }

    /** Language bundle ({@code lang/<code>.yml}); {@code null} only in unit tests without a server. */
    public Lang lang() {
        return lang;
    }

    /** Number with the decimal separator of the viewer's language (e.g. {@code 1,5} in German, {@code 1.5} in English). */
    String number(CommandSender viewer, String format, double value) {
        return String.format(locale(viewer), format, value);
    }

    java.util.Locale locale(CommandSender viewer) {
        Lang bundle = lang();
        return locale(bundle == null ? "en" : bundle.language(viewer));
    }

    /** Number with the decimal separator of a language code (web page texts). */
    String number(String language, String format, double value) {
        return String.format(locale(language), format, value);
    }

    static java.util.Locale locale(String language) {
        return java.util.Locale.forLanguageTag((language == null ? "en" : language).replace('_', '-'));
    }

    TowerManager towerManager() {
        return towerManager;
    }

    FurnaceManager furnaceManager() {
        return furnaceManager;
    }

    ComboManager comboManager() {
        return comboManager;
    }

    // ---------------------------------------------------------------------------------------------
    // Optional web page

    void structuresChanged(UUID owner) { webParts().structuresChanged(owner); }
    boolean webAvailable() { return webParts().webAvailable(); }
    void addWebButton(List<DialogButton> buttons, Player player, String subPath) { webParts().addWebButton(buttons, player, subPath); }
    void openWeb(Player player, String subPath) { webParts().openWeb(player, subPath); }

    PortableBlockData portableBlocks() {
        return portableBlocks;
    }

    boolean mayOpenGuide(Player player) { return guides().mayOpenGuide(player); }
    GuideBook.Access guideAccess(Player player) { return guides().guideAccess(player); }
    void openBlockGuideMenu(Player player) { guides().openBlockGuideMenu(player); }
    void openGuide(Player player, String focus) { guides().openGuide(player, focus); }
    void openTutorial(Player player) { guides().openTutorial(player); }
    void openGuideHub(Player player, boolean fromScreen) { guides().openGuideHub(player, fromScreen); }
    List<Component> trapGuideLines(Player player) { return guides().trapGuideLines(player); }
    void openServerSettingsMenu(Player player) { settingsValues().openServerSettingsMenu(player); }

    /** Ids of the admin settings sections registered with Vystorm Core (texts: {@code settings.section.<id>.*}). */
    static final String[] SETTINGS_SECTIONS = {"blocks", "combos", "towers", "furnaces", "traps", "anvils", "fuel-machines"};

    /** Settings builder whose labels and descriptions are language references ({@code settings.option.<path>.*}). */
    final class LocalizedSettings {
        private final ConfigSettings settings = ConfigSettings.of(BlockIntegrations.this::getConfig, BlockIntegrations.this::saveConfig);

        private String label(String path) { return ref("settings.option." + path.replace('.', '-') + ".label"); }
        private String description(String path) { return ref("settings.option." + path.replace('.', '-') + ".description"); }

        LocalizedSettings toggle(String path) {
            settings.toggle(path, label(path), description(path));
            return this;
        }

        LocalizedSettings integer(String path, int min, int max, int step) {
            settings.integer(path, label(path), description(path), min, max, step);
            return this;
        }

        LocalizedSettings decimal(String path, double min, double max, double step) {
            settings.decimal(path, label(path), description(path), min, max, step);
            return this;
        }

        Vystorm.vystorm_core._uiMethods.settings.SettingsSection section(String id, java.util.function.Consumer<Player> reload) {
            return settings.section(id, ref("settings.section." + id + ".header"),
                    ref("settings.section." + id + ".description"), ADMIN_PERMISSION, reload);
        }
    }

    /** {@code {lang:blockintegrations:key}} reference, or the key itself without a bundle (unit tests). */
    private String ref(String key) {
        return lang == null ? key : lang.ref(key);
    }

    void syncTutorial() { guides().syncTutorial(); }

    /** Re-reads config.yml and applies it to all managers (used by /bi reload and the settings dialogs). */
    String reloadAll() { return reloadAll(null); }

    String reloadAll(List<String> recovery) {
        String problem = readConfig(core.data().yaml(), host());
        if (problem != null) return problem;
        if (lang != null) {
            lang.reload();
            boosterChecks.clear();
            areaFlags = PluginFlags.create(CoreApi.has(CoreApi.Capability.AREA_FLAGS), this);
            lang.setLanguage(getConfig().getString("language", "auto"));
        }
        settingsValues().loadSettings();
        syncTutorial();
        if (recovery != null) {
            if (towerManager != null) towerManager.recoverStorage(recovery);
            if (comboManager != null) comboManager.recoverStorage(recovery);
            if (anvilManager != null) anvilManager.recoverStorage(recovery);
            if (trapManager != null) trapManager.recoverStorage(recovery);
            if (furnaceManager != null) furnaceManager.recoverStorage(recovery);
        }
        if (towerManager != null) towerManager.reloadSettings();
        if (trapManager != null) trapManager.reloadSettings();
        if (anvilManager != null) anvilManager.reloadSettings();
        if (furnaceManager != null) furnaceManager.reloadSettings();
        if (workstationManager != null) workstationManager.reloadSettings();
        if (grenades != null) grenades.reloadSettings();
        if (comboManager != null) comboManager.reloadSettings();
        if (guideScreen != null) guideScreen.reloadTextures();
        applySwitches();
        return null;
    }

    /**
     * Start and reload read config.yml through here. A file with a YAML error is never saved over: it is reported and
     * left as it is (jar defaults at start, the last good settings on a reload). Returns the problem or null.
     */
    static String readConfig(Vystorm.vystorm_core.config.YamlFilesInterface yaml, JavaPlugin plugin) {
        String problem = yaml.safeReload(plugin);
        if (problem == null && FuelSettings.migrateParallel(plugin.getConfig())) {
            plugin.getLogger().warning("Migrated XP burner parallel settings to XP per cycle (1.28 XP per old unit).");
            plugin.saveConfig();
        }
        // a pasted config from before 2.44.0 with combos.enabled: false keeps the four combos it switched off
        if (problem == null && Feature.migrateComboGate(plugin.getConfig())) plugin.saveConfig();
        // 2.46.0: old default warp pad distances (256, +128) become 1500, +850 once, with a backup and a console line
        if (problem == null) WarpPadConfigUpgrade.run(plugin.getDataFolder().toPath(), plugin.getConfig(), plugin.getLogger(),
                () -> yaml.safeSave(plugin));
        return problem;
    }

    /**
     * After a reload: when a switch changed, online players get their command list again (the /bi tree asks the
     * switches at every completion, so it is not registered again); the web page is registered or removed.
     */
    private void applySwitches() {
        if (commandSwitches != null && !commandSwitches.equals(switches)) {
            commandSwitches = switches;
            try { core.command().refresh(); }
            catch (RuntimeException failure) { DebugMessages.high("[BlockIntegrations] command lists could not be sent again: " + failure); }
        }
        if (rankingsReady) rankingsPart().applyRankings();   // rankings.enabled applies without a restart
        if (commandSwitches == null) return;
        if (on(Feature.WEB) && web == null) webParts().registerWeb();
        else if (!on(Feature.WEB) && web != null) { web.shutdown(); web = null; }
    }

    /** Registers /blockintegrations; the subcommands of switched-off features are hidden from help and tab completion. */
    private void registerCommands() {
        commandSwitches = switches == null ? Feature.Switches.without() : switches;
        core.command().register(host(), lang, BlockCommands.spec(this));
    }

    // ---- ranking blocks:machines (2.45.0, Core 0.67.0) ----

    /** Last known names of machine owners (looked up outside the ranking source). */
    final OwnerNames ownerNames = new OwnerNames();
    /** Set once the placeholders are registered at start; reloads before that do not offer the ranking yet. */
    boolean rankingsReady, rankingsRefused;

    void registerPlaceholders(Vystorm.vystorm_core._advancedMethods.placeholderHandler.PlaceholderInterface registry) { rankingsPart().registerPlaceholders(registry); }

    static boolean normalMenuClick(org.bukkit.event.inventory.InventoryClickEvent event, Player player) {
        return !(event instanceof org.bukkit.event.inventory.InventoryCreativeEvent)
                && (event.getClick() == org.bukkit.event.inventory.ClickType.LEFT
                || event.getClick() == org.bukkit.event.inventory.ClickType.RIGHT);
    }

    // ---- /blockintegrations (tree in BlockCommands.spec, run by Vystorm Core) -----------------------------------

    void rootCommand(CommandSender sender) { commandActions().rootCommand(sender); }
    void menuCommand(Player player) { commandActions().menuCommand(player); }
    void webCommand(Player player, boolean guide) { commandActions().webCommand(player, guide); }
    void statusCommand(CommandSender sender) { commandActions().statusCommand(sender); }
    void trapsCommand(CommandSender sender) { commandActions().trapsCommand(sender); }
    void myCombosCommand(Player player, int page) { commandActions().myCombosCommand(player, page); }
    void combosCommand(CommandSender sender) { commandActions().combosCommand(sender); }
    void towersCommand(CommandSender sender, String[] args) { commandActions().towersCommand(sender, args); }
    void warpPadsCommand(Player player, String[] args) { commandActions().warpPadsCommand(player, args); }
    void workstationsCommand(CommandSender sender) { commandActions().workstationsCommand(sender); }
    void furnacesCommand(CommandSender sender) { commandActions().furnacesCommand(sender); }
    void reloadCommand(CommandSender sender) { commandActions().reloadCommand(sender); }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlayerMove(PlayerMoveEvent event) {
        Player player = event.getPlayer();
        UUID playerId = player.getUniqueId();

        if (!player.isOnGround()) {
            boolean firstAirborneMove = airbornePlayers.add(playerId);
            if (firstAirborneMove && event.getTo() != null
                    && event.getTo().getY() > event.getFrom().getY() + 0.01D) {
                if (on(Feature.LAUNCHER)) launchPads().tryLaunch(player, event.getFrom());
            }
            return;
        }

        if (on(Feature.BOOSTER)) launchPads().tryGroundBooster(event);

        // Walking over the plate does not count. A player must have been in the air.
        if (!airbornePlayers.remove(playerId)) return;
        if (!player.hasPermission("blockintegrations.use")) return;
        if (on(Feature.FLOAT_LIFT) && launchPads().tryFloatLaunch(player)) return;

        Block pressurePlate = launchPads().findPressurePlateAtFeet(player.getLocation(), Material.LIGHT_WEIGHTED_PRESSURE_PLATE);
        boolean vacuum = false;
        if (pressurePlate == null) {
            pressurePlate = launchPads().findPressurePlateAtFeet(player.getLocation(), Material.HEAVY_WEIGHTED_PRESSURE_PLATE);
            vacuum = pressurePlate != null;
        }
        if (pressurePlate == null) return;

        if (!on(vacuum ? Feature.VACUUM : Feature.SORTER)) return;
        Block copperBlock = pressurePlate.getRelative(0, -1, 0);
        if (!CopperMaterials.isFullBuildingBlock(copperBlock.getType())) return;

        long currentTick = Places.tick(this);
        Long previousTick = lastActivationTick.get(playerId);
        ComboType comboType = vacuum ? ComboType.VACUUM : ComboType.SORTER;
        long baseCooldown = vacuum ? vacuumCooldownTicks : cooldownTicks;
        long requiredCooldown = comboManager == null ? baseCooldown
                : comboManager.cooldown(pressurePlate, comboType, baseCooldown);
        if (previousTick != null && currentTick - previousTick < requiredCooldown) return;
        if (vacuum ? !flags(this).allowed(Key.VACUUM, pressurePlate.getLocation())
                : !flags(this).allowed(Key.SORTER, player, pressurePlate.getLocation())) return;
        lastActivationTick.put(playerId, currentTick);

        if (vacuum) {
            int effectiveRadius = comboManager == null ? vacuumRadius
                    : comboManager.range(pressurePlate, ComboType.VACUUM, vacuumRadius);
            sorter().vacuumDroppedItems(player, copperBlock, effectiveRadius);
        } else {
            int effectiveRadius = comboManager == null ? sortRadius
                    : comboManager.range(pressurePlate, ComboType.SORTER, sortRadius);
            sorter().sortInventory(player, copperBlock, effectiveRadius);
        }
    }

    /* Stage PROTECT, registered in onEnable */
    public void onBlockFade(BlockFadeEvent event) {
        if (protectBoosterIce && on(Feature.BOOSTER) && event.getBlock().getType() == Material.ICE
                && event.getBlock().getRelative(0, -1, 0).getType() == Material.REDSTONE_BLOCK
                && flags(this).allowed(Key.BOOSTER, event.getBlock().getLocation())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        ownerNames.seen(event.getPlayer().getUniqueId(), event.getPlayer().getName());
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        UUID playerId = event.getPlayer().getUniqueId();
        airbornePlayers.remove(playerId);
        lastActivationTick.remove(playerId);
        lastLaunchTick.remove(playerId);
        lastBoosterTick.remove(playerId);
        boosterChecks.remove(playerId);
        lastFloatLaunchTick.remove(playerId);
    }

    /** Last known chest order of machine owners (read while they are online; automatic vacuums use it offline too). */
    final Map<UUID, ChestPreferences.Preferences> ownerChestOrders = new java.util.concurrent.ConcurrentHashMap<>();

    int vacuumAutomatic(Block copperBlock, int effectiveRadius, UUID owner, VacuumAutomation.Chests chests, long now) { return sorter().vacuumAutomatic(copperBlock, effectiveRadius, owner, chests, now); }
    void confirm(Player player, String title, Component question, java.util.function.Predicate<Player> allowed, java.util.function.Consumer<Player> yes, java.util.function.Consumer<Player> cancel) { sorter().confirm(player, title, question, allowed, yes, cancel); }
    void openSorterLocks(Player player) { sortLocks().openSorterLocks(player); }
    void sorterClick(Player p, int slot) { sortLocks().sorterClick(p, slot); }
    void sortLockCommand(Player player, String[] args) { sortLocks().sortLockCommand(player, args); }
    void chestPriorityCommand(Player player, String[] args) { sortLocks().chestPriorityCommand(player, args); }

    // ---- Chest priorities menu (2.47.0): the same rules as /bi chestpriority, used by ChestPriorityPanel ----------

    ChestPreferences.Preferences chestPriorities(Player player) { return sortLocks().chestPriorities(player); }
    void writeChestPriorities(Player player, ChestPreferences.Preferences preferences) { sortLocks().writeChestPriorities(player, preferences); }
    boolean priorityChest(Block block) { return sortLocks().priorityChest(block); }
    Block lookedAtBlock(Player player) { return sortLocks().lookedAtBlock(player); }
    boolean chestPrioritiesOn(Player player) { return sortLocks().chestPrioritiesOn(player); }
    void openChestPriorities(Player player) { sortLocks().openChestPriorities(player); }
    int comboBaseRange(ComboType type) { return settingsValues().comboBaseRange(type); }
    double comboBasePower(ComboType type) { return settingsValues().comboBasePower(type); }
    int comboBaseDuration(ComboType type) { return settingsValues().comboBaseDuration(type); }
    long comboBaseCooldown(ComboType type) { return settingsValues().comboBaseCooldown(type); }

    static boolean isEmpty(ItemStack item) {
        return HarvesterStorage.empty(item);
    }

    record ChestTarget(Inventory inventory, int distanceSquared, String key, Block block, boolean catchAll) {
        ChestTarget(Inventory inventory, int distanceSquared, String key, Block block) { this(inventory, distanceSquared, key, block, false); }
    }
}
