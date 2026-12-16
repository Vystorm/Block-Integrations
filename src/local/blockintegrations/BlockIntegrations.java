package local.blockintegrations;

import Vystorm.vystorm_core.compat.InventoryCompat;
import local.blockintegrations.PluginFlags.Key;

import Vystorm.vystorm_core.API;
import Vystorm.vystorm_core.CoreApi;
import Vystorm.vystorm_core.lang.Lang;
import Vystorm.vystorm_core._parsersDebuggerEtc.debugger.DebugMessages;
import Vystorm.vystorm_core.compat.dialog.DialogButton;
import Vystorm.vystorm_core.compat.dialog.DialogRequest;

import Vystorm.vystorm_core._uiMethods.menu.MenuCategory;
import Vystorm.vystorm_core._uiMethods.settings.ConfigSettings;
import Vystorm.vystorm_core.compat.dialog.DialogBody;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.Chest;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockFadeEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.DoubleChestInventory;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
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
    private static final int FIRST_MAIN_INVENTORY_SLOT = 9;
    private static final int LAST_MAIN_INVENTORY_SLOT = 35;

    private static final Set<Material> BOOSTER_ICE_BLOCKS = Set.of(
            Material.ICE,
            Material.PACKED_ICE,
            Material.BLUE_ICE
    );

    private final Set<UUID> airbornePlayers = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final Map<UUID, Long> lastActivationTick = new java.util.concurrent.ConcurrentHashMap<>();
    private final Map<UUID, Long> lastLaunchTick = new java.util.concurrent.ConcurrentHashMap<>();
    private record BoosterCheck(BlockKey block, long tick, boolean allowed) {}
    private final Map<UUID, BoosterCheck> boosterChecks = new java.util.concurrent.ConcurrentHashMap<>();
    private final Map<UUID, Long> lastBoosterTick = new java.util.concurrent.ConcurrentHashMap<>();
    private final Map<UUID, Long> lastFloatLaunchTick = new java.util.concurrent.ConcurrentHashMap<>();

    private int sortRadius;
    private long cooldownTicks;
    private boolean includeTrappedChests;
    private boolean showNothingMessage;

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

    private int vacuumRadius;
    private long vacuumCooldownTicks;
    private int harvestRadius;
    private long harvestCooldownTicks;
    private boolean harvestParticles;
    private boolean harvestPauseWhenFull;
    private long warpPadCooldownTicks;
    private int xpCollectorRadius;

    boolean harvestPauseWhenFull() {
        return harvestPauseWhenFull;
    }

    boolean harvestParticles() {
        return harvestParticles;
    }
    private boolean showVacuumNothingMessage;

    private double launchVelocity;
    private double launchMinimumUpwardVelocity;
    private long launchCooldownTicks;
    private boolean launchSound;

    private double boosterVelocity;
    private long boosterCooldownTicks;
    private boolean boosterSound;
    private boolean protectBoosterIce;

    private double floatLaunchVelocity;
    private int floatEffectDurationTicks;
    private int floatEffectAmplifier;
    private long floatLaunchCooldownTicks;
    private boolean floatLaunchSound;
    private API core;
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

    private Lang lang;
    private RadiusPreviewManager radiusPreviews;
    private ComboManager comboManager;
    private TowerManager towerManager;
    private TrapManager trapManager;
    private AnvilManager anvilManager;
    private UtilityUpgradeManager utilityUpgrades;
    /** Tower markers, loot toast and portable tooltips for the client mod (Core {@code web-client-ui}); null without it. */
    private TowerClient client;
    private FurnaceManager furnaceManager;
    private WorkstationManager workstationManager;
    /** Throwable grenades (2.50.0); null when they could not start. */
    private Grenades grenades;
    private PortableBlockData portableBlocks;
    private SortSlotLocks sortSlotLocks;
    private SortItemLocks sortItemLocks;
    private ChestPreferences chestPreferences;
    /** Menu "Chest priorities" (2.47.0); null when Core refused the panel. */
    private ChestPriorityPanel chestPriorityPanel;
    /** Optional web page (Vystorm Core 0.24.0+ with web enabled); {@code null} without it. */
    private StructureWeb web;
    private MachineDashboard dashboard;
    /** The building guide screen with the build pictures (2.48.0); null when Core's screen API is missing. */
    private GuideScreen guideScreen;
    /** Whether Core's tutorial of this plugin was registered (tutorial.enabled at start). */
    private boolean tutorialRegistered;

    /** Placeholders through api.placeholders() require Core 0.65.0. */
    static final String MIN_CORE_VERSION = BlocksPlugin.MIN_CORE_VERSION;

    /** Every feature switch as read in loadSettings; null (= all on) until then and in tests that mock the plugin. */
    private volatile Feature.Switches switches;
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
        if (readConfig(host(), false) != null) {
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
        loadSettings();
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
        registerSettings();
        try { registerPlaceholders(core.placeholders()); }
        catch (RuntimeException failure) { getLogger().log(java.util.logging.Level.WARNING, "Placeholders not registered", failure); }
        for (Player online : Bukkit.getOnlinePlayers()) ownerNames.seen(online.getUniqueId(), online.getName());
        // owner names for blocks:machines: a few lookups per second, never inside the ranking source
        core.tasks().of(host(), "BlockIntegrations/Rankings").timer(20L, 20L,
                () -> ownerNames.resolve(4, id -> Bukkit.getOfflinePlayer(id).getName()));
        rankingsReady = true;
        applyRankings();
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
        if (on(Feature.WEB)) registerWeb();
        registerAdminModule();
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

    /**
     * {@code /vadmin} module {@code blocks}: replaces Core's built-in catalog entry (status only) with the full list of
     * admin sub-commands. Core runs them as the clicking admin and confirms the mutating ones.
     */
    private void registerAdminModule() {
        try {
            core.admin().register(host(), new Vystorm.vystorm_core._uiMethods.admin.AdminModule("blocks", lang.ref("admin.title"), getName(),
                    "blockintegrations", ADMIN_PERMISSION, "blockintegrations menu", java.util.List.of(
                    adminAction("status", "admin.status", "status", "", "", false),
                    adminAction("towers-all", "admin.towers-all", "towers list", "", "", false),
                    adminAction("towers-of", "admin.towers-of", "towers list", "<player>", "Steve", false),
                    adminAction("towers-near", "admin.towers-near", "towers near", "", "", false),
                    adminAction("tower-remove", "admin.tower-remove", "towers remove", "", "", true),
                    adminAction("reload", "admin.reload", "reload", "", "", true))));
        } catch (RuntimeException failure) {
            DebugMessages.high("[BlockIntegrations/Admin] Admin dashboard module could not be registered", failure);
        }
    }

    private Vystorm.vystorm_core._uiMethods.admin.AdminAction adminAction(String id, String labelKey, String fixed, String hint,
                                                                           String example, boolean mutating) {
        return new Vystorm.vystorm_core._uiMethods.admin.AdminAction(id, lang.ref(labelKey), ADMIN_PERMISSION, fixed, hint, example, mutating);
    }

    // ---------------------------------------------------------------------------------------------
    // Optional web page

    /** Registers the web module. */
    private void registerWeb() {
        try {
            web = BlocksWeb.register(this);
        } catch (RuntimeException failure) {
            web = null;
            DebugMessages.high("[BlockIntegrations/Web] Web page could not be registered", failure);
        }
    }

    /** Owner's structures changed (upgrade, build, removal, loot, …): open web pages refresh. No-op without web. */
    void structuresChanged(UUID owner) {
        if (web != null && owner != null) web.changed(owner);
        if (client != null && owner != null) client.changed(owner);
    }

    boolean webAvailable() {
        return web != null && web.available();
    }

    /** "Open in web" for dialogs: only shown while Core's web platform runs. */
    void addWebButton(List<DialogButton> buttons, Player player, String subPath) {
        if (!webAvailable() || lang == null) return;
        buttons.add(new DialogButton(lang.component(player, "web.button.label"), lang.component(player, "web.button.tooltip"),
                (p, r) -> openWeb(p, subPath)));
    }

    void openWeb(Player player, String subPath) {
        if (web != null) web.open(player, subPath);
        else lang.send(player, "web.unavailable");
    }

    PortableBlockData portableBlocks() {
        return portableBlocks;
    }

    boolean mayOpenGuide(Player player) {
        return on(Feature.MENU) && (!GuideBook.visible(guideAccess(player)).isEmpty()
                || player.hasPermission(BlockCommands.USE) && (on(Feature.DASHBOARD) || on(Feature.SORT_LOCKS)));
    }

    /** Who sees which entry of the picture guide: the part permissions and the feature switches. */
    GuideBook.Access guideAccess(Player player) {
        return new GuideBook.Access() {
            @Override public boolean permitted(String permission) { return player.hasPermission(permission); }
            @Override public boolean on(Feature feature) { return BlockIntegrations.this.on(feature); }
            @Override public boolean comboOn(ComboType type) { return comboManager != null && comboManager.featureOn(type); }
        };
    }

    /**
     * Entry point from /vmenu → Building &amp; Tech and {@code /bi menu} (2.48.0): the building guide screen with the build
     * pictures; where no screen can open (no resource pack, screens off, spectator, Spigot, Paper 1.20.6) Core runs
     * the fallback, the dialog overview of earlier versions.
     */
    void openBlockGuideMenu(Player player) {
        openGuide(player, null);
    }

    /** The picture guide at an entry ({@link GuideBook.Spec#id()}, or null), else the dialog overview. */
    void openGuide(Player player, String focus) {
        if (guideScreen != null) {
            try {
                if (guideScreen.open(player, GuideBook.visible(guideAccess(player)), focus,
                        p -> openGuideHub(p, false), p -> openGuideHub(p, true))) return;
            } catch (RuntimeException | LinkageError failure) {
                DebugMessages.high("[BlockIntegrations/Guide] Guide screen failed, using the dialog: " + failure);
            }
        }
        openGuideHub(player, false);
    }

    /** One body line that says where the build pictures are, for every dialog of the guide. */
    private DialogBody picturesNote(Player player) {
        return DialogBody.plainMessage(lang.component(player, "guide.pictures-note"));
    }

    /** Button to Core's tutorial of this plugin (it has the build pictures and its own fallback); none without it. */
    private void addTutorialButton(List<DialogButton> buttons, Player player) {
        if (!tutorialRegistered) return;
        buttons.add(new DialogButton(lang.component(player, "guide.tutorial.label"), lang.component(player, "guide.tutorial.tooltip"),
                (p, r) -> openTutorial(p)));
    }

    void openTutorial(Player player) {
        if (!core.gui().openMenu(player, getName().toLowerCase(java.util.Locale.ROOT) + ":tutorial"))
            lang.send(player, "guide.tutorial.unavailable");
    }

    /**
     * Native overview of all upgradeable blocks (before 2.48.0 the entry point itself); now the fallback of the guide
     * screen and its "More options". {@code fromScreen}: opened from the screen, so a button leads back to it.
     */
    void openGuideHub(Player player, boolean fromScreen) {
        List<DialogBody> body = new ArrayList<>(lang.lines(player, "guide.body").stream()
                .map(line -> (DialogBody) DialogBody.plainMessage(line)).toList());
        body.add(picturesNote(player));
        List<DialogButton> buttons = new ArrayList<>();
        if (fromScreen)
            buttons.add(new DialogButton(lang.component(player, "guide.pictures-screen.label"),
                    lang.component(player, "guide.pictures-screen.tooltip"), (p, r) -> openGuide(p, null)));
        if (on(Feature.TRAPS) && player.hasPermission(TrapManager.PERMISSION)) buttons.add(new DialogButton(lang.component(player, "trap.title"),
                (p, r) -> openGuidePage(p, "trap.title", TrapManager.PERMISSION, trapGuideLines(p), fromScreen)));
        if (GuideBook.visible(guideAccess(player)).stream().anyMatch(spec -> spec.kind() == GuideBook.Kind.COMBO))
            buttons.add(new DialogButton(lang.component(player, "guide.combos.label"),
                    lang.component(player, "guide.combos.tooltip"),
                    (p, r) -> openGuidePage(p, "guide.combos.label", "blockintegrations.combos", comboManager.guideLines(p), fromScreen)));
        if (on(Feature.TOWERS) && player.hasPermission("blockintegrations.towers") && towerManager != null)
            buttons.add(new DialogButton(lang.component(player, "guide.towers.label"),
                    lang.component(player, "guide.towers.tooltip"),
                    (p, r) -> openGuidePage(p, "guide.towers.label", "blockintegrations.towers", towerManager.towerGuideLines(p), fromScreen)));
        if (on(Feature.FURNACES) && player.hasPermission("blockintegrations.furnaces") && furnaceManager != null)
            buttons.add(new DialogButton(lang.component(player, "guide.furnaces.label"),
                    lang.component(player, "guide.furnaces.tooltip"),
                    (p, r) -> openGuidePage(p, "guide.furnaces.label", "blockintegrations.furnaces", furnaceManager.guideLines(p), fromScreen)));
        if ((on(Feature.BREWING) || on(Feature.CAMPFIRES)) && player.hasPermission(BlockCommands.WORKSTATIONS))
            buttons.add(new DialogButton(lang.component(player, "workstation.guide-title"),
                    (p, r) -> openGuidePage(p, "workstation.guide-title", "blockintegrations.workstations",
                            lang.lines(p, "workstation.guide"), fromScreen)));
        if (chestPriorityPanel != null && on(Feature.SORT_LOCKS) && player.hasPermission(BlockCommands.USE))
            buttons.add(new DialogButton(lang.component(player, "chest-priority.menu.button"),
                    lang.component(player, "chest-priority.menu.tooltip"), (p, r) -> openChestPriorities(p)));
        if (on(Feature.ANVILS) && player.hasPermission(AnvilManager.PERMISSION))
            buttons.add(new DialogButton(lang.component(player, "switches.anvils"), (p, r) ->
                    openGuidePage(p, "switches.anvils", AnvilManager.PERMISSION,
                            List.of(lang.component(p, "qol.workstation-click"), lang.component(p, "anvil.description")), fromScreen)));
        if (on(Feature.DASHBOARD) && player.hasPermission(BlockCommands.USE))
            buttons.add(new DialogButton(lang.component(player, "qol.my-machines"), (p, r) -> dashboardCommand(p)));
        if (on(Feature.SORT_LOCKS) && player.hasPermission(BlockCommands.USE))
            buttons.add(new DialogButton(lang.component(player, "qol.locks"), (p, r) -> openSorterLocks(p)));
        addWebButton(buttons, player, "");
        if (player.hasPermission(ADMIN_PERMISSION))
            buttons.add(new DialogButton(lang.component(player, "guide.settings.label"),
                    lang.component(player, "guide.settings.tooltip"),
                    (p, r) -> openServerSettingsMenu(p)));
        addTutorialButton(buttons, player);
        buttons.add(PortableMenuButtons.category(core, MenuCategory.BUILDING));
        buttons.add(PortableMenuButtons.home(core));
        core.dialogs().open(host(), player, new DialogRequest(lang.component(player, "guide.title"), body, List.of(),
                buttons, p -> p.isOnline() && mayOpenGuide(p), () -> {}, CLOSE_LABEL, 3));
    }

    /** The trap guide text, then per trap its blocks with counts (2.52.0). */
    List<Component> trapGuideLines(Player player) {
        List<Component> lines = new ArrayList<>(lang.lines(player, "trap.guide"));
        for (TrapStructure.Type type : new TrapStructure.Type[] {TrapStructure.Type.THROW, TrapStructure.Type.SPIKES,
                TrapStructure.Type.TAR, TrapStructure.Type.SLING})
            lines.add(lang.component(player, "trap.type." + type.name().toLowerCase(java.util.Locale.ROOT))
                    .append(Component.text(" · ")).append(GuideLegend.line(lang, player, GuideLegend.of(type))));
        return lines;
    }

    private void openGuidePage(Player player, String titleKey, String permission, List<Component> lines, boolean fromScreen) {
        java.util.function.Predicate<Player> allowed = p -> on(Feature.MENU) && GuideBook.visible(guideAccess(p)).stream()
                .anyMatch(spec -> spec.permission().equals(permission));
        if (!allowed.test(player)) return;
        List<DialogBody> body = new ArrayList<>(lines.stream().map(line -> (DialogBody) DialogBody.plainMessage(line)).toList());
        body.add(picturesNote(player));
        List<DialogButton> buttons = new ArrayList<>();
        buttons.add(PortableMenuButtons.back(core, p -> openGuideHub(p, fromScreen)));
        addTutorialButton(buttons, player);
        buttons.add(PortableMenuButtons.home(core));
        core.dialogs().open(host(), player, new DialogRequest(lang.component(player, titleKey), body, List.of(),
                buttons, p -> p.isOnline() && allowed.test(p), () -> {}, CLOSE_LABEL, 2));
    }

    private void openServerSettingsMenu(Player player) {
        List<DialogButton> buttons = new ArrayList<>();
        for (String section : SETTINGS_SECTIONS) {
            String key = getName().toLowerCase(java.util.Locale.ROOT) + ":" + section;
            buttons.add(new DialogButton(lang.component(player, "settings.section." + section + ".title"),
                    lang.component(player, "settings.section." + section + ".description"), (p, r) -> {
                if (!core.settings().openSection(p, key)) lang.send(p, "general.settings-unavailable");
            }));
        }
        buttons.add(PortableMenuButtons.back(core, this::openBlockGuideMenu));
        buttons.add(PortableMenuButtons.home(core));
        core.dialogs().open(host(), player, new DialogRequest(lang.component(player, "settings.dialog.title"),
                List.of(DialogBody.plainMessage(lang.component(player, "settings.dialog.body"))), List.of(),
                buttons, p -> p.isOnline() && p.hasPermission(ADMIN_PERMISSION), () -> {}, CLOSE_LABEL, 2));
    }

    /** Ids of the admin settings sections registered with Vystorm Core (texts: {@code settings.section.<id>.*}). */
    static final String[] SETTINGS_SECTIONS = {"blocks", "combos", "towers", "furnaces", "traps", "anvils", "fuel-machines"};

    /** Settings builder whose labels and descriptions are language references ({@code settings.option.<path>.*}). */
    private final class LocalizedSettings {
        private final ConfigSettings settings = ConfigSettings.of(BlockIntegrations.this::getConfig, () -> YamlCheck.saveConfig(host()));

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

    private void registerSettings() {
        java.util.function.Consumer<Player> reload = p -> reloadAll();
        core.settings().register(host(), new LocalizedSettings()
                .integer("radius", 1, 32, 1)
                .integer("cooldown-ticks", 0, 200, 5)
                .toggle("include-trapped-chests")
                .toggle("messages.show-when-nothing-moved")
                .integer("vacuum.radius", 1, 32, 1)
                .integer("vacuum.cooldown-ticks", 0, 200, 5)
                .toggle("vacuum.messages.show-when-nothing-moved")
                .integer("vacuum.automatic.interval-ticks", 20, 12000, 20)
                .integer("vacuum.automatic.max-per-player", 0, 100, 1)
                .integer("vacuum.automatic.player-distance", 0, 256, 8)
                .decimal("vacuum.automatic.max-millis-per-tick", 0.1, 20.0, 0.1)
                .decimal("launcher.velocity", 0.1, 4.0, 0.05)
                .decimal("launcher.minimum-upward-velocity", 0.0, 2.0, 0.05)
                .integer("launcher.cooldown-ticks", 0, 200, 5)
                .toggle("launcher.play-sound")
                .decimal("booster.velocity", 0.1, 3.0, 0.05)
                .integer("booster.cooldown-ticks", 0, 200, 5)
                .toggle("booster.play-sound")
                .toggle("booster.prevent-ice-melting")
                .decimal("float-launcher.velocity", 0.1, 4.0, 0.05)
                .integer("float-launcher.levitation-duration-ticks", 1, 1200, 10)
                .integer("float-launcher.levitation-amplifier", 0, 10, 1)
                .integer("float-launcher.cooldown-ticks", 0, 400, 5)
                .toggle("float-launcher.play-sound")
                .section(SETTINGS_SECTIONS[0], reload));
        core.settings().register(host(), new LocalizedSettings()
                .toggle("combos.enabled")
                .integer("combos.upgrades.maximum-level", 1, 10, 1)
                .decimal("combos.scaling.cooldown-reduction-per-level", 0.0, 0.1, 0.005)
                .integer("combos.scaling.minimum-cooldown-ticks", 0, 100, 1)
                .decimal("combos.heal.amount", 0.1, 20.0, 0.1)
                .integer("combos.heal.aura-radius", 1, 32, 1)
                .integer("combos.heal.pulse-cooldown-ticks", 1, 1200, 5)
                .integer("combos.heal.damage-cooldown-ticks", 0, 1200, 10)
                .integer("combos.heal.minimum-distance", 1, 64, 1)
                .toggle("combos.heal.play-particles")
                .toggle("towers.play-sound")
                .toggle("combos.harvester.play-sound")
                .toggle("combos.xp-collector.play-sound")
                .toggle("combos.heal.play-sound")
                .integer("combos.harvester.storage-slots", 0, 54, 9)
                .toggle("combos.warp-pad.enabled")
                .integer("combos.warp-pad.base-distance", 8, 10000, 50)
                .integer("combos.warp-pad.distance-per-level", 0, 2000, 50)
                .integer("combos.warp-pad.cooldown-ticks", 0, 1200, 5)
                .integer("combos.warp-pad.max-per-player", 0, 100, 1)
                .toggle("combos.warp-pad.public.enabled")
                .integer("combos.warp-pad.public.max-per-player", -1, 100, 1)
                .toggle("combos.xp-collector.enabled")
                .integer("combos.xp-collector.radius", 1, 16, 1)
                .integer("combos.xp-collector.capacity", 10, 100000, 10)
                .integer("combos.xp-collector.capacity-per-level", 0, 100000, 10)
                .decimal("combos.xp-collector.player-safe-radius", 0.0, 16.0, 0.5)
                .section(SETTINGS_SECTIONS[1], reload));
        core.settings().register(host(), new LocalizedSettings()
                .toggle("towers.enabled")
                .integer("towers.upgrades.maximum-level", 1, 10, 1)
                .integer("towers.max-per-player", 0, 100, 1)
                .integer("towers.attack-task-period-ticks", 1, 20, 1)
                .toggle("towers.pause-when-loot-full")
                .toggle("towers.experience.require-nearby-player")
                .decimal("towers.experience.player-radius", 8.0, 128.0, 1.0)
                .toggle("towers.experience.spawner-mobs")
                .toggle("towers.targeting.line-of-sight")
                .toggle("towers.targeting.ignore-named-mobs")
                .toggle("towers.loot.capture-nearby-plugin-drops")
                .toggle("towers.loot.drop-contents-when-broken")
                .section(SETTINGS_SECTIONS[2], reload));
        core.settings().register(host(), new LocalizedSettings()
                .toggle("furnaces.enabled")
                .integer("furnaces.upgrades.maximum-level", 1, 10, 1)
                .decimal("furnaces.speed-multiplier-per-level", 0.0, 1.0, 0.01)
                .decimal("furnaces.fuel-efficiency-per-level", 0.0, 2.0, 0.01)
                .decimal("furnaces.bonus-yield-chance-per-level", 0.0, 1.0, 0.005)
                .decimal("furnaces.xp-boost-per-level", 0.0, 2.0, 0.05)
                .section(SETTINGS_SECTIONS[3], reload));
        core.settings().register(host(), new LocalizedSettings()
                .toggle("traps.enabled")
                .toggle("traps.default-automatic")
                .integer("traps.default-cooldown-seconds", 10, 15, 5)
                .decimal("traps.throw-power", 0.5, 3.0, 0.1)
                .decimal("traps.sling-power", 0.5, 3.0, 0.1)
                .decimal("traps.sling-lift", 0.2, 2.0, 0.1)
                .decimal("traps.spike-damage", 0, 40, 0.5)
                .section(SETTINGS_SECTIONS[4], reload));
        core.settings().register(host(), new LocalizedSettings()
                .toggle("anvils.enabled")
                .integer("anvils.base-xp-cost", 1, 100000, 1)
                .integer("anvils.unbreakable-xp-cost", 1, 1000000, 1)
                .section(SETTINGS_SECTIONS[5], reload));
        registerFuelMachineSettings(reload);
    }

    /** 2.51.0: chunk loader, XP burner and mega torch in their own settings section (the value tables stay in config.yml). */
    private void registerFuelMachineSettings(java.util.function.Consumer<Player> reload) {
        LocalizedSettings settings = new LocalizedSettings();
        for (BlockConfigEditor.Entry entry : BlockConfigEditor.FUEL_ENTRIES) {
            if (!entry.ranged()) settings.toggle(entry.path());
            else if (entry.step() == Math.rint(entry.step()) && entry.min() == Math.rint(entry.min()))
                settings.integer(entry.path(), (int) entry.min(), (int) entry.max(), (int) entry.step());
            else settings.decimal(entry.path(), entry.min(), entry.max(), entry.step());
        }
        core.settings().register(host(), settings.section(SETTINGS_SECTIONS[6], reload));
    }


    void syncTutorial() {
        boolean enabled = getConfig().getBoolean(Feature.TUTORIAL.path, true);
        if (enabled == tutorialRegistered) return;
        try {
            if (enabled) core().registerTutorial(host());
            else if (!core().gui().unregisterMenu(host(), "tutorial")) return;
            tutorialRegistered = enabled;
        } catch (RuntimeException failure) {
            getLogger().log(Level.WARNING, "Could not update tutorial registration", failure);
        }
    }

    /** Re-reads config.yml and applies it to all managers (used by /bi reload and the settings dialogs). */
    String reloadAll() { return reloadAll(null); }

    private String reloadAll(List<String> recovery) {
        String problem = readConfig(host(), true);
        if (problem != null) return problem;
        if (lang != null) {
            lang.reload();
            boosterChecks.clear();
            areaFlags = PluginFlags.create(CoreApi.has(CoreApi.Capability.AREA_FLAGS), this);
            lang.setLanguage(getConfig().getString("language", "auto"));
        }
        loadSettings();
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
    static String readConfig(JavaPlugin plugin, boolean reload) {
        String problem = YamlCheck.readConfig(plugin, reload);
        if (problem == null && FuelMachines.migrateParallel(plugin.getConfig())) {
            plugin.getLogger().warning("Migrated XP burner parallel settings to XP per cycle (1.28 XP per old unit).");
            plugin.saveConfig();
        }
        // a pasted config from before 2.44.0 with combos.enabled: false keeps the four combos it switched off
        if (problem == null && Feature.migrateComboGate(plugin.getConfig())) plugin.saveConfig();
        // 2.46.0: old default warp pad distances (256, +128) become 1500, +850 once, with a backup and a console line
        if (problem == null) WarpPadConfigUpgrade.run(plugin.getDataFolder().toPath(), plugin.getConfig(), plugin.getLogger(),
                () -> YamlCheck.saveConfig(plugin));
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
        if (rankingsReady) applyRankings();   // rankings.enabled applies without a restart
        if (commandSwitches == null) return;
        if (on(Feature.WEB) && web == null) registerWeb();
        else if (!on(Feature.WEB) && web != null) { web.shutdown(); web = null; }
    }

    /** Registers /blockintegrations; the subcommands of switched-off features are hidden from help and tab completion. */
    private void registerCommands() {
        commandSwitches = switches == null ? Feature.Switches.without() : switches;
        core.command().register(host(), lang, BlockCommands.spec(this));
    }

    // ---- ranking blocks:machines (2.45.0, Core 0.67.0) ----

    /** Last known names of machine owners (looked up outside the ranking source). */
    private final OwnerNames ownerNames = new OwnerNames();
    /** Set once the placeholders are registered at start; reloads before that do not offer the ranking yet. */
    private boolean rankingsReady, rankingsRefused;

    /** Offers or removes the ranking after the switches were read; nothing at all on a Core older than 0.67.0. */
    private void applyRankings() {
        if (core == null) return;
        Throwable refused = rankings(CoreApi.has("placeholder-rankings"), host(), core::placeholders, on(Feature.RANKINGS),
                this::machineCounts, ownerNames::nameOrShortId, key -> lang == null ? key : lang.ref(key));
        if (refused != null && !rankingsRefused) {
            rankingsRefused = true;
            getLogger().warning("Rankings not offered: " + refused);
        }
    }

    /** Machines per owner from the managers' memory: combos, towers (towers.enabled) and upgraded furnaces (furnaces.enabled). */
    private Map<UUID, Long> machineCounts() {
        if (!on(Feature.BLOCKS)) return Map.of();
        List<UUID> combos = comboManager == null ? List.of() : comboManager.allCombos().stream().map(Combo::owner).toList();
        List<UUID> towers = towerManager == null || !on(Feature.TOWERS) ? List.of() : towerManager.allTowers().stream().map(Tower::owner).toList();
        List<UUID> furnaces = furnaceManager == null || !on(Feature.FURNACES) ? List.of()
                : furnaceManager.allFurnaces().stream().filter(entry -> entry.getValue().upgraded()).map(entry -> entry.getValue().owner()).toList();
        return machineCounts(combos, towers, furnaces);
    }

    /** Counts the owners of the given machines (one entry per machine); machines without owner are left out. */
    @SafeVarargs
    static Map<UUID, Long> machineCounts(java.util.Collection<UUID>... owners) {
        Map<UUID, Long> counts = new HashMap<>();
        for (java.util.Collection<UUID> list : owners)
            for (UUID owner : list) if (owner != null) counts.merge(owner, 1L, Long::sum);
        return counts;
    }

    /**
     * Declares (or removes) the ranking when Core has rankings. The class naming Core's ranking types is only loaded
     * inside this check. Returns the refusal (logged once by the caller), null when it worked or there was nothing to do.
     */
    static Throwable rankings(boolean coreHasRankings, org.bukkit.plugin.Plugin plugin,
                              java.util.function.Supplier<Vystorm.vystorm_core._advancedMethods.placeholderHandler.PlaceholderInterface> registry,
                              boolean on, java.util.function.Supplier<Map<UUID, Long>> counts,
                              java.util.function.Function<UUID, String> names, java.util.function.UnaryOperator<String> ref) {
        if (!coreHasRankings) return null;
        try {
            BlocksRankings.apply(plugin, registry.get(), on, counts, names, ref);
            return null;
        } catch (RuntimeException | LinkageError refused) {
            return refused;
        }
    }

    /** The namespace {@code blocks}: combos, warp pads, towers and furnaces (server thread; empty while switched off). */
    void registerPlaceholders(Vystorm.vystorm_core._advancedMethods.placeholderHandler.PlaceholderInterface registry) {
        BlocksPlaceholders.register(registry, host(), new BlocksPlaceholders.Source() {
            @Override public boolean on(Feature feature) { return BlockIntegrations.this.on(feature); }
            @Override public ComboManager combos() { return comboManager; }
            @Override public TowerManager towers() { return towerManager; }
            @Override public FurnaceManager furnaces() { return furnaceManager; }
        }, key -> lang == null ? key : lang.ref(key));
    }

    static boolean normalMenuClick(org.bukkit.event.inventory.InventoryClickEvent event, Player player) {
        return !(event instanceof org.bukkit.event.inventory.InventoryCreativeEvent)
                && (event.getClick() == org.bukkit.event.inventory.ClickType.LEFT
                || event.getClick() == org.bukkit.event.inventory.ClickType.RIGHT);
    }

    // ---- /blockintegrations (tree in BlockCommands.spec, run by Vystorm Core) -----------------------------------

    /** {@code /bi} without arguments: players without admin rights get the guide menu, everyone else the status. */
    void rootCommand(CommandSender sender) {
        if (sender instanceof Player player && !player.hasPermission(ADMIN_PERMISSION)) menuCommand(player);
        else statusCommand(sender);
    }

    void menuCommand(Player player) {
        if (off(player, Feature.MENU)) return;
        if (mayOpenGuide(player)) openBlockGuideMenu(player);
        else lang.send(player, "general.no-permission");
    }

    void webCommand(Player player, boolean guide) {
        if (off(player, Feature.WEB)) return;
        openWeb(player, guide ? "guide" : "");
    }

    void statusCommand(CommandSender sender) {
        if (!sender.hasPermission(ADMIN_PERMISSION)) {
            lang.send(sender, "general.no-permission");
            return;
        }
        lang.send(sender, "status.line",
                "towers", towerManager == null ? 0 : towerManager.towerCount(),
                "attacks", towerManager == null ? 0 : towerManager.attacksFired(),
                "cycles", towerManager == null ? 0 : towerManager.attackCycles(),
                "tower_max", towerManager == null ? 0 : towerManager.maximumUpgradeLevel(),
                "furnace_max", furnaceManager == null ? 0 : furnaceManager.maximumLevel(),
                "combos", comboManager == null ? 0 : comboManager.comboCount(),
                "combo_max", comboManager == null ? 0 : comboManager.maximumLevel());
        // Until 2.44.1 the line above ended in a fixed "Sorter/vacuum/.../furnaces active", whatever the switches said.
        Feature.Switches current = switches;
        java.util.Set<Feature> switchedOff = current == null ? java.util.Set.of() : current.off();
        if (switchedOff.isEmpty()) lang.send(sender, "status.switches-on");
        else lang.send(sender, "status.switches-off", "features", switchedOff.stream()
                .map(feature -> lang.plain(sender, feature.label())).collect(java.util.stream.Collectors.joining(", ")));
        if (furnaceManager != null) lang.send(sender, "status.furnaces", "furnaces", furnaceManager.furnaceCount());
        if (comboManager != null) {
            VacuumAutomation automatic = comboManager.automation();
            lang.send(sender, "status.vacuum-auto", "active", automatic.activeCount(), "runs", automatic.runs(),
                    "moved", automatic.moved(), "deferred", automatic.deferred(),
                    "skipped", automatic.skippedNoPlayer() + automatic.skippedUnloaded(),
                    "average", automatic.averageMicros(), "max", automatic.maxMicros());
            lang.send(sender, "status.harvester-storage", "moves", comboManager.hopperMoves());
            core.compat().platform().sendMessage(sender, comboManager.fuelMachines().statusLine(sender)); // 2.51.0
        }
        if (sender instanceof Player) core.compat().platform().sendMessage(sender, lang.component(sender, "status.next")
                .append(core.message().chat().command(lang.plain(sender, "status.towers-button"),
                        lang.plain(sender, "status.towers-hover"), "/blockintegrations towers list"))
                .append(Component.space())
                .append(core.message().chat().button(lang.plain(sender, "status.settings-button"),
                        lang.plain(sender, "status.settings-hover"), p -> {
                    if (p.hasPermission(ADMIN_PERMISSION)) openServerSettingsMenu(p);
                    else lang.send(p, "general.no-permission");
                })));
    }

    void trapsCommand(CommandSender sender) {
        if (off(sender, Feature.TRAPS)) return;
        lang.lines(sender, "trap.guide").forEach(line -> core.compat().platform().sendMessage(sender, line));
    }

    void myCombosCommand(Player player, int page) {
        if (off(player, Feature.BLOCKS)) return;
        if (comboManager != null) comboManager.sendOwnCombos(player, page);
    }

    void combosCommand(CommandSender sender) {
        if (off(sender, Feature.BLOCKS)) return;
        if (comboManager != null) comboManager.sendGuide(sender);
    }

    /** {@code args} as the old executor saw them: {@code towers [list [player]|near|remove]}. */
    void towersCommand(CommandSender sender, String[] args) {
        if (off(sender, Feature.TOWERS)) return;
        if (towerManager != null && !towerManager.towerCommand(sender, args)) towerManager.sendTowerGuide(sender);
    }

    /** {@code args}: {@code warppads [list|share PLAYER|unshare PLAYER]}. */
    void warpPadsCommand(Player player, String[] args) {
        if (off(player, Feature.WARP_PADS)) return;
        if (comboManager != null) comboManager.warpCommand(player, args);
    }

    void workstationsCommand(CommandSender sender) {
        if (!on(Feature.BREWING) && off(sender, Feature.CAMPFIRES)) return;
        lang.lines(sender, "workstation.guide").forEach(line -> core.compat().platform().sendMessage(sender, line));
    }

    void furnacesCommand(CommandSender sender) {
        if (off(sender, Feature.FURNACES)) return;
        if (furnaceManager != null) furnaceManager.sendGuide(sender);
    }

    void reloadCommand(CommandSender sender) {
        List<String> recovery = new ArrayList<>();
        String problem = reloadAll(recovery);
        if (problem != null) lang.send(sender, "config-error", "problem", problem);
        else {
            lang.send(sender, "general.reloaded");
            recovery.forEach(sender::sendMessage);
        }
    }


    private void loadSettings() {
        switches = Feature.Switches.read(getConfig());
        sortRadius = boundedRadius(getConfig().getInt("radius", 10));
        cooldownTicks = Math.max(0L, getConfig().getLong("cooldown-ticks", 20L));
        includeTrappedChests = getConfig().getBoolean("include-trapped-chests", true);
        showNothingMessage = getConfig().getBoolean("messages.show-when-nothing-moved", false);

        vacuumRadius = boundedRadius(getConfig().getInt("vacuum.radius", 10));
        vacuumCooldownTicks = Math.max(0L, getConfig().getLong("vacuum.cooldown-ticks", 20L));
        harvestRadius = Math.max(1, Math.min(16, getConfig().getInt("combos.harvester.radius", 4)));
        harvestCooldownTicks = Math.max(20L, Math.min(12000L, getConfig().getLong("combos.harvester.cooldown-ticks", 200L)));
        harvestParticles = getConfig().getBoolean("combos.harvester.play-particles", true);
        harvestPauseWhenFull = getConfig().getBoolean("combos.harvester.pause-when-full", true);
        warpPadCooldownTicks = Math.max(0L, Math.min(12000L, getConfig().getLong("combos.warp-pad.cooldown-ticks", 100L)));
        xpCollectorRadius = Math.max(1, Math.min(16, getConfig().getInt("combos.xp-collector.radius", 6)));
        showVacuumNothingMessage = getConfig().getBoolean("vacuum.messages.show-when-nothing-moved", false);

        launchVelocity = boundedDouble(getConfig().getDouble("launcher.velocity", 1.70D), 0.1D, 4.0D);
        launchMinimumUpwardVelocity = boundedDouble(
                getConfig().getDouble("launcher.minimum-upward-velocity", 0.65D), 0.0D, 2.0D);
        launchCooldownTicks = Math.max(0L, getConfig().getLong("launcher.cooldown-ticks", 20L));
        launchSound = getConfig().getBoolean("launcher.play-sound", true);

        boosterVelocity = boundedDouble(getConfig().getDouble("booster.velocity", 1.15D), 0.1D, 3.0D);
        boosterCooldownTicks = Math.max(0L, getConfig().getLong("booster.cooldown-ticks", 10L));
        boosterSound = getConfig().getBoolean("booster.play-sound", false);
        protectBoosterIce = getConfig().getBoolean("booster.prevent-ice-melting", true);

        floatLaunchVelocity = boundedDouble(
                getConfig().getDouble("float-launcher.velocity", 1.25D), 0.1D, 4.0D);
        floatEffectDurationTicks = Math.max(1, Math.min(1200,
                getConfig().getInt("float-launcher.levitation-duration-ticks", 100)));
        floatEffectAmplifier = Math.max(0, Math.min(10,
                getConfig().getInt("float-launcher.levitation-amplifier", 0)));
        floatLaunchCooldownTicks = Math.max(0L,
                getConfig().getLong("float-launcher.cooldown-ticks", 60L));
        floatLaunchSound = getConfig().getBoolean("float-launcher.play-sound", true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlayerMove(PlayerMoveEvent event) {
        Player player = event.getPlayer();
        UUID playerId = player.getUniqueId();

        if (!player.isOnGround()) {
            boolean firstAirborneMove = airbornePlayers.add(playerId);
            if (firstAirborneMove && event.getTo() != null
                    && event.getTo().getY() > event.getFrom().getY() + 0.01D) {
                if (on(Feature.LAUNCHER)) tryLaunch(player, event.getFrom());
            }
            return;
        }

        if (on(Feature.BOOSTER)) tryGroundBooster(event);

        // Walking over the plate does not count. A player must have been in the air.
        if (!airbornePlayers.remove(playerId)) return;
        if (!player.hasPermission("blockintegrations.use")) return;
        if (on(Feature.FLOAT_LIFT) && tryFloatLaunch(player)) return;

        Block pressurePlate = findPressurePlateAtFeet(player.getLocation(), Material.LIGHT_WEIGHTED_PRESSURE_PLATE);
        boolean vacuum = false;
        if (pressurePlate == null) {
            pressurePlate = findPressurePlateAtFeet(player.getLocation(), Material.HEAVY_WEIGHTED_PRESSURE_PLATE);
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
            vacuumDroppedItems(player, copperBlock, effectiveRadius);
        } else {
            int effectiveRadius = comboManager == null ? sortRadius
                    : comboManager.range(pressurePlate, ComboType.SORTER, sortRadius);
            sortInventory(player, copperBlock, effectiveRadius);
        }
    }

    private void tryLaunch(Player player, Location jumpFrom) {
        if (!player.hasPermission("blockintegrations.use")) return;

        Block slimeBlock = SlimeFieldStructure.launcherAt(jumpFrom);
        if (slimeBlock == null) return;

        UUID playerId = player.getUniqueId();
        long currentTick = Places.tick(this);
        long effectiveCooldown = comboManager == null ? launchCooldownTicks
                : comboManager.cooldown(slimeBlock, ComboType.LAUNCHER, launchCooldownTicks);
        Long previousTick = lastLaunchTick.get(playerId);
        if (previousTick != null && currentTick - previousTick < effectiveCooldown) return;
        if (!flags(this).allowed(Key.LAUNCHER, player, slimeBlock.getLocation())) return;
        lastLaunchTick.put(playerId, currentTick);

        double effectiveVelocity = comboManager == null ? launchVelocity
                : comboManager.power(slimeBlock, ComboType.LAUNCHER, launchVelocity);
        SlimeFieldStructure.launch(player, effectiveVelocity, launchMinimumUpwardVelocity, launchSound);
    }

    private void tryGroundBooster(PlayerMoveEvent event) {
        Player player = event.getPlayer();
        if (!player.isSprinting() || event.getTo() == null) return;

        Block iceBlock = findSupportingBlock(event.getTo(), BOOSTER_ICE_BLOCKS);
        if (iceBlock == null || iceBlock.getRelative(0, -1, 0).getType() != Material.REDSTONE_BLOCK) return;
        if (!player.hasPermission("blockintegrations.use")) return;

        UUID playerId = player.getUniqueId();
        long currentTick = Places.tick(this);
        long effectiveCooldown = comboManager == null ? boosterCooldownTicks
                : comboManager.cooldown(iceBlock, ComboType.BOOSTER, boosterCooldownTicks);
        Long previousTick = lastBoosterTick.get(playerId);
        if (previousTick != null && currentTick - previousTick < effectiveCooldown) return;

        Vector movement = event.getTo().toVector().subtract(event.getFrom().toVector());
        movement.setY(0.0D);
        if (movement.lengthSquared() < 0.000001D) {
            movement = player.getLocation().getDirection();
            movement.setY(0.0D);
        }
        if (movement.lengthSquared() < 0.000001D) return;

        if (flags(this) != PluginFlags.NONE) {
            BlockKey block = BlockKey.of(iceBlock);
            BoosterCheck check = boosterChecks.get(playerId);
            if (check == null || !block.equals(check.block()) || currentTick - check.tick() >= 10) {
                check = new BoosterCheck(block, currentTick, flags(this).allowed(Key.BOOSTER, player, iceBlock.getLocation()));
                boosterChecks.put(playerId, check);
            }
            if (!check.allowed()) return;
        }
        lastBoosterTick.put(playerId, currentTick);
        double effectiveVelocity = comboManager == null ? boosterVelocity
                : comboManager.power(iceBlock, ComboType.BOOSTER, boosterVelocity);
        Vector boost = movement.normalize().multiply(effectiveVelocity);
        boost.setY(player.getVelocity().getY());
        player.setVelocity(boost);
        if (boosterSound)
            player.getWorld().playSound(player.getLocation(), Sound.ENTITY_FIREWORK_ROCKET_LAUNCH, 0.45F, 1.7F);
    }

    private boolean tryFloatLaunch(Player player) {
        Block topBlock = findSupportingBlock(player.getLocation(), Material.WHITE_TERRACOTTA);
        if (topBlock == null || !FloatLauncherStructure.matches(topBlock)) return false;

        UUID playerId = player.getUniqueId();
        long currentTick = Places.tick(this);
        long effectiveCooldown = comboManager == null ? floatLaunchCooldownTicks
                : comboManager.cooldown(topBlock, ComboType.FLOAT_LAUNCHER,
                floatLaunchCooldownTicks);
        Long previousTick = lastFloatLaunchTick.get(playerId);
        if (previousTick != null && currentTick - previousTick < effectiveCooldown) return true;
        if (!flags(this).allowed(Key.FLOAT_LIFT, player, topBlock.getLocation())) return false;
        lastFloatLaunchTick.put(playerId, currentTick);

        int effectiveDuration = comboManager == null ? floatEffectDurationTicks
                : comboManager.duration(topBlock, ComboType.FLOAT_LAUNCHER,
                floatEffectDurationTicks);
        double effectiveVelocity = comboManager == null ? floatLaunchVelocity
                : comboManager.power(topBlock, ComboType.FLOAT_LAUNCHER,
                floatLaunchVelocity);
        player.setFallDistance(0.0F);
        player.addPotionEffect(new PotionEffect(PotionEffectType.LEVITATION,
                effectiveDuration, floatEffectAmplifier, false, true, true), true);
        player.setVelocity(new Vector(0.0D, effectiveVelocity, 0.0D));
        if (floatLaunchSound) {
            player.getWorld().playSound(player.getLocation(),
                    Sound.ENTITY_FIREWORK_ROCKET_LAUNCH, 0.8F, 1.35F);
        }
        return true;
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

    private Block findPressurePlateAtFeet(Location location, Material material) {
        Block feet = location.getBlock();
        if (feet.getType() == material) return feet;

        Block justBelowFeet = location.clone().subtract(0.0, 0.125, 0.0).getBlock();
        if (justBelowFeet.getType() == material) return justBelowFeet;

        Block blockBelow = feet.getRelative(0, -1, 0);
        return blockBelow.getType() == material ? blockBelow : null;
    }

    private Block findSupportingBlock(Location location, Material material) {
        Block block = location.getBlock();
        for (int down = 0; down <= 2; down++) {
            Block candidate = block.getRelative(0, -down, 0);
            if (candidate.getType() == material) return candidate;
        }
        return null;
    }

    private Block findSupportingBlock(Location location, Set<Material> materials) {
        Block block = location.getBlock();
        for (int down = 0; down <= 2; down++) {
            Block candidate = block.getRelative(0, -down, 0);
            if (materials.contains(candidate.getType())) return candidate;
        }
        return null;
    }

    /** The player's chest order, or none while sort-locks.enabled is off. */
    private ChestPreferences.Preferences chestOrder(Player player) {
        return on(Feature.SORT_LOCKS) ? chestPreferences.read(player.getPersistentDataContainer()) : new ChestPreferences.Preferences(List.of(), null);
    }

    private void sortInventory(Player player, Block copperBlock, int effectiveRadius) {
        PlayerInventory playerInventory = player.getInventory();
        // sort-locks.enabled off: locks and chest order stay stored but are not applied
        boolean locks = on(Feature.SORT_LOCKS);
        Set<Integer> lockedSlots = locks ? sortSlotLocks.read(player.getPersistentDataContainer()) : Set.of();
        Set<Material> lockedItems = locks ? sortItemLocks.read(player.getPersistentDataContainer()) : Set.of();
        if (!hasItemsToSort(playerInventory, lockedSlots, lockedItems)) {
            if (showNothingMessage) lang.send(player, "sort-no-items");
            return;
        }

        List<ChestTarget> targets = orderChestTargets(findNearbyChests(player.getUniqueId(), copperBlock, effectiveRadius),
                chestOrder(player));
        if (targets.isEmpty()) {
            sendNothingMessage(player);
            return;
        }

        int movedItems = 0;
        Set<String> usedChests = new HashSet<>();

        boolean matched = false;
        for (int slot = FIRST_MAIN_INVENTORY_SLOT; slot <= LAST_MAIN_INVENTORY_SLOT; slot++) {
            if (lockedSlots.contains(slot)) continue;
            ItemStack original = playerInventory.getItem(slot);
            if (!SortItemLocks.canSort(original, lockedItems)) continue;

            ItemStack remaining = original.clone();
            for (ChestTarget target : targets) {
                if (!ChestAccess.allowed(player, target.inventory()) || !target.catchAll() && !containsSimilarItem(target.inventory(), remaining)) continue;

                matched = true;
                int before = remaining.getAmount();
                Map<Integer, ItemStack> leftovers = target.inventory().addItem(remaining.clone());
                remaining = combineLeftovers(leftovers);
                int after = isEmpty(remaining) ? 0 : remaining.getAmount();

                if (after < before) {
                    movedItems += before - after;
                    usedChests.add(target.key());
                }
                if (after == 0) break;
            }

            playerInventory.setItem(slot, isEmpty(remaining) ? null : remaining);
        }

        if (movedItems == 0) {
            if (showNothingMessage) lang.send(player, matched ? "sort-no-space" : "sorter.nothing");
            return;
        }

        core().compat().platform().sendActionBar(player, lang.component(player, "sorter.success", "moved", movedItems, "chests", usedChests.size()));
    }

    private void vacuumDroppedItems(Player player, Block copperBlock, int effectiveRadius) {
        List<Item> droppedItems = droppedItems(core(), copperBlock, effectiveRadius);

        if (droppedItems.isEmpty()) {
            sendVacuumNothingMessage(player);
            return;
        }

        List<ChestTarget> targets = orderChestTargets(findNearbyChests(player.getUniqueId(), copperBlock, effectiveRadius),
                chestOrder(player));
        boolean usePlayerInventory = targets.isEmpty();
        int movedItems = 0;
        Set<String> usedChests = new HashSet<>();

        int total = droppedItems.stream().mapToInt(item -> item.getItemStack().getAmount()).sum();
        if (!usePlayerInventory)
            movedItems = moveIntoChests(droppedItems, targets, inventory -> ChestAccess.allowed(player, inventory), usedChests);
        if (usePlayerInventory || player.isSneaking()) {
            for (Item droppedItem : droppedItems) {
                if (!droppedItem.isValid()) continue;
                ItemStack original = droppedItem.getItemStack();
                if (isEmpty(original)) continue;
                ItemStack remaining = addToMainInventory(player.getInventory(), original.clone());
                movedItems += settle(droppedItem, original, remaining);
            }
        }

        if (movedItems == 0) {
            if (showVacuumNothingMessage) core().compat().platform().sendActionBar(player, lang.component(player, "vacuum-result", "moved", 0, "left", total));
            return;
        }

        core().compat().platform().sendActionBar(player, lang.component(player, "vacuum-result", "moved", movedItems, "left", total - movedItems));
    }

    /**
     * Dropped items within the radius around the top of the copper block, nearest first. Items lying in a protected
     * area (spawn/safe with building denied) stay unless the plate stands in it. One bounded entity query.
     */
    static List<Item> droppedItems(API core, Block copperBlock, int effectiveRadius) {
        Location center = copperBlock.getLocation().add(0.5D, 1.0D, 0.5D);
        double radiusSquared = (double) effectiveRadius * effectiveRadius;
        List<Item> droppedItems = new ArrayList<>();
        MachineReach reach = null;
        for (org.bukkit.entity.Entity entity : Places.nearby(org.bukkit.entity.Entity.class, center, effectiveRadius, effectiveRadius, effectiveRadius,
                null, () -> copperBlock.getWorld().getNearbyEntities(center, effectiveRadius, effectiveRadius, effectiveRadius))) {
            if (!(entity instanceof Item item) || !item.isValid() || item.getLocation().distanceSquared(center) > radiusSquared) continue;
            if (item.getOwner() != null || item.getThrower() != null && item.getTicksLived() < 40) continue;
            if (reach == null) reach = new MachineReach(core.area().regions(), copperBlock.getLocation());
            if (!reach.shut(item.getLocation())) droppedItems.add(item);
        }
        droppedItems.sort(Comparator.comparingDouble(item -> item.getLocation().distanceSquared(center)));
        return droppedItems;
    }

    /**
     * Each dropped item goes into the targets in order, but only into chests that already hold a similar item and that
     * {@code allowed} accepts; what moved leaves the ground. Returns the number of items moved; {@code usedChests} (may
     * be null) collects the chests that got something.
     */
    static int moveIntoChests(List<Item> droppedItems, List<ChestTarget> targets, java.util.function.Predicate<Inventory> allowed,
            Set<String> usedChests) {
        int movedItems = 0;
        for (Item droppedItem : droppedItems) {
            ItemStack original = droppedItem.getItemStack();
            if (isEmpty(original)) continue;
            ItemStack remaining = original.clone();
            for (ChestTarget target : targets) {
                if (!allowed.test(target.inventory()) || !target.catchAll() && !containsSimilarItem(target.inventory(), remaining)) continue;
                int before = remaining.getAmount();
                remaining = combineLeftovers(target.inventory().addItem(remaining.clone()));
                int after = isEmpty(remaining) ? 0 : remaining.getAmount();
                if (after < before && usedChests != null) usedChests.add(target.key());
                if (after == 0) break;
            }
            movedItems += settle(droppedItem, original, remaining);
        }
        return movedItems;
    }

    /** Removes the item entity or leaves the rest on the ground; returns how many items moved. */
    private static int settle(Item droppedItem, ItemStack original, ItemStack remaining) {
        int remainingAmount = isEmpty(remaining) ? 0 : remaining.getAmount();
        if (remainingAmount == 0) droppedItem.remove();
        else droppedItem.setItemStack(remaining);
        return original.getAmount() - remainingAmount;
    }

    /** Last known chest order of machine owners (read while they are online; automatic vacuums use it offline too). */
    private final Map<UUID, ChestPreferences.Preferences> ownerChestOrders = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * One automatic vacuum run (2.49.0): the same items and chests as a jump on the plate, the owner's chest order and
     * city rights, but never a player's inventory and no message. Chests are only looked up when something lies
     * around; their positions are kept for a while ({@link VacuumAutomation.Chests}).
     */
    int vacuumAutomatic(Block copperBlock, int effectiveRadius, UUID owner, VacuumAutomation.Chests chests, long now) {
        if (owner == null || !CopperMaterials.isFullBuildingBlock(copperBlock.getType())) return 0;
        List<Item> droppedItems = droppedItems(core(), copperBlock, effectiveRadius);
        if (droppedItems.isEmpty()) return 0;
        List<ChestTarget> targets;
        if (chests.fresh(now)) {
            targets = revalidate(chests.blocks, owner, copperBlock);
        } else {
            targets = findNearbyChests(owner, copperBlock, effectiveRadius);
            chests.store(targets.stream().map(ChestTarget::block).toList(), now);
        }
        if (targets.isEmpty()) return 0;
        orderChestTargets(targets, ownerChestOrder(owner));
        World world = copperBlock.getWorld();
        return moveIntoChests(droppedItems, targets, inventory -> ChestAccess.allowed(owner, world, inventory), null);
    }

    private ChestPreferences.Preferences ownerChestOrder(UUID owner) {
        if (!on(Feature.SORT_LOCKS)) return new ChestPreferences.Preferences(List.of(), null);
        Player online = Bukkit.getPlayer(owner);
        if (online != null && Places.mine(online)) ownerChestOrders.put(owner, chestPreferences.read(online.getPersistentDataContainer()));
        return ownerChestOrders.getOrDefault(owner, new ChestPreferences.Preferences(List.of(), null));
    }

    /** The chests of an earlier scan that still qualify, with their distance to the copper block. */
    private List<ChestTarget> revalidate(List<Block> blocks, UUID actor, Block origin) {
        MachineReach reach = new MachineReach(core().area().regions(), origin.getLocation());
        Map<String, ChestTarget> unique = new HashMap<>();
        for (Block block : blocks) {
            int dx = block.getX() - origin.getX(), dy = block.getY() - origin.getY(), dz = block.getZ() - origin.getZ();
            ChestTarget target = chestTarget(block, dx * dx + dy * dy + dz * dz, actor, reach);
            if (target != null) unique.merge(target.key(), target, (a, b) -> a.distanceSquared() <= b.distanceSquared() ? a : b);
        }
        List<ChestTarget> targets = new ArrayList<>(unique.values());
        targets.sort(Comparator.comparingInt(ChestTarget::distanceSquared).thenComparing(ChestTarget::key));
        return targets;
    }

    private ItemStack addToMainInventory(PlayerInventory inventory, ItemStack original) {
        ItemStack remaining = original.clone();

        for (int slot = FIRST_MAIN_INVENTORY_SLOT; slot <= LAST_MAIN_INVENTORY_SLOT; slot++) {
            ItemStack existing = inventory.getItem(slot);
            if (isEmpty(existing) || !existing.isSimilar(remaining)) continue;

            int maximum = Math.min(existing.getMaxStackSize(), inventory.getMaxStackSize());
            int free = Math.max(0, maximum - existing.getAmount());
            if (free == 0) continue;

            int moved = Math.min(free, remaining.getAmount());
            existing.setAmount(existing.getAmount() + moved);
            inventory.setItem(slot, existing);
            remaining.setAmount(remaining.getAmount() - moved);
            if (remaining.getAmount() == 0) return null;
        }

        for (int slot = FIRST_MAIN_INVENTORY_SLOT; slot <= LAST_MAIN_INVENTORY_SLOT; slot++) {
            if (!isEmpty(inventory.getItem(slot))) continue;

            int maximum = Math.min(remaining.getMaxStackSize(), inventory.getMaxStackSize());
            int moved = Math.min(maximum, remaining.getAmount());
            ItemStack placed = remaining.clone();
            placed.setAmount(moved);
            inventory.setItem(slot, placed);
            remaining.setAmount(remaining.getAmount() - moved);
            if (remaining.getAmount() == 0) return null;
        }

        return remaining;
    }

    private boolean hasItemsToSort(PlayerInventory inventory, Set<Integer> lockedSlots, Set<Material> lockedItems) {
        for (int slot = FIRST_MAIN_INVENTORY_SLOT; slot <= LAST_MAIN_INVENTORY_SLOT; slot++) {
            if (!lockedSlots.contains(slot) && SortItemLocks.canSort(inventory.getItem(slot), lockedItems)) return true;
        }
        return false;
    }

    void confirm(Player player, String title, Component question, java.util.function.Predicate<Player> allowed,
                 java.util.function.Consumer<Player> yes, java.util.function.Consumer<Player> cancel) {
        if (!allowed.test(player)) return;
        core.dialogs().open(host(), player, new DialogRequest(lang.component(player, title),
                List.of(DialogBody.plainMessage(question)), List.of(),
                List.of(new DialogButton(lang.component(player, "chest-priority.menu.confirm-button"), (p, r) -> {
                    if (allowed.test(p)) yes.accept(p);
                }), new DialogButton(lang.component(player, "qol.cancel"), (p, r) -> cancel.accept(p))),
                p -> p.isOnline() && allowed.test(p), () -> {}));
    }

    private boolean mayEditLocks(Player p) {
        return p.isOnline() && p.hasPermission(BlockCommands.USE) && on(Feature.SORT_LOCKS);
    }

    void openSorterLocks(Player player) {
        if (!mayEditLocks(player)) return;
        var data = player.getPersistentDataContainer();
        var locked = sortSlotLocks.read(data);
        var types = sortItemLocks.read(data);
        Inventory grid = core.gui().createInventory(host(), null, player.getUniqueId(), 36, lang.plain(player, "qol.locks"),
                new Vystorm.vystorm_core._uiMethods.autoGui.GuiCallbacks() {
                    @Override public void click(org.bukkit.event.inventory.InventoryClickEvent event) {
                        event.setCancelled(true);
                        if (!normalMenuClick(event, player) || event.getClickedInventory() != InventoryCompat.top(event.getView())) return;
                        int slot = event.getRawSlot();
                        var top = InventoryCompat.top(event.getView());
                        uiTasks().entity(player, () -> {
                            if (mayEditLocks(player) && InventoryCompat.top(player.getOpenInventory()) == top) sorterClick(player, slot);
                        });
                    }
                    @Override public void drag(org.bukkit.event.inventory.InventoryDragEvent event) { event.setCancelled(true); }
                });
        for (int slot = 9; slot <= 35; slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            grid.setItem(slot - 9, lockIcon(isEmpty(stack) ? Material.LIGHT_GRAY_STAINED_GLASS_PANE : stack.getType(),
                    lang.component(player, "qol.slot", "slot", slot, "state", lockState(player, locked.contains(slot)))));
        }
        var held = player.getInventory().getItemInMainHand();
        grid.setItem(27, lockIcon(isEmpty(held) ? Material.PAPER : held.getType(), lang.component(player, "qol.held",
                "state", lockState(player, !isEmpty(held) && types.contains(held.getType())))));
        grid.setItem(31, lockIcon(Material.BARRIER, lang.component(player, "qol.clear-locks")));
        grid.setItem(35, lockIcon(Material.ARROW, lang.component(player, "dashboard.back")));
        player.openInventory(grid);
    }

    private Component lockState(Player p, boolean locked) {
        return lang.component(p, locked ? "qol.locked" : "qol.unlocked");
    }

    private ItemStack lockIcon(Material type, Component name) {
        ItemStack icon = new ItemStack(type);
        core.compat().platform().editMeta(icon, meta -> core.compat().platform().displayName(meta, name));
        return icon;
    }

    void sorterClick(Player p, int slot) {
        if (!mayEditLocks(p)) return;
        if (slot == 35) { menuCommand(p); return; }
        if (slot == 31) {
            confirm(p, "qol.clear-locks", lang.component(p, "qol.clear-question"), this::mayEditLocks, viewer -> {
                clearLocks(viewer, false);
                clearLocks(viewer, true);
                openSorterLocks(viewer);
            }, this::openSorterLocks);
            return;
        }
        if (slot < 0 || slot > 27) return;
        sortLockCommand(p, new String[]{"sortlock", slot == 27 ? "item" : Integer.toString(slot + 9)});
        openSorterLocks(p);
    }

    private void clearLocks(Player p, boolean items) {
        if (items) sortItemLocks.clear(p.getPersistentDataContainer());
        else sortSlotLocks.clear(p.getPersistentDataContainer());
        lang.send(p, items ? "sort-locks.items-cleared" : "sort-locks.cleared");
    }

    void sortLockCommand(Player player, String[] args) {
        if (off(player, Feature.SORT_LOCKS)) return;
        if (args.length == 2 && args[1].equalsIgnoreCase("item")) {
            ItemStack held = player.getInventory().getItemInMainHand();
            if (isEmpty(held)) {
                lang.send(player, "sort-locks.hold-item");
                return;
            }
            boolean locked = sortItemLocks.toggle(player.getPersistentDataContainer(), held.getType());
            core.compat().platform().sendMessage(player, lang.component(player, locked ? "sort-locks.item-locked" : "sort-locks.item-unlocked")
                    .append(Component.translatable(held.getType().getTranslationKey())));
            return;
        }
        if (args.length == 2 && args[1].equalsIgnoreCase("items")) {
            Set<Material> items = sortItemLocks.read(player.getPersistentDataContainer());
            lang.send(player, items.isEmpty() ? "sort-locks.items-empty" : "sort-locks.items-title");
            for (Material item : items) core.compat().platform().sendMessage(player, Component.translatable(item.getTranslationKey()));
            return;
        }
        if (args.length == 2 && args[1].equalsIgnoreCase("clearitems")) {
            confirm(player, "qol.clear-locks", lang.component(player, "qol.clear-types"), this::mayEditLocks,
                    p -> clearLocks(p, true), p -> {});
            return;
        }
        if (args.length == 2 && args[1].equalsIgnoreCase("list")) {
            List<Integer> slots = new ArrayList<>(sortSlotLocks.read(player.getPersistentDataContainer()));
            if (slots.isEmpty()) {
                lang.send(player, "sort-locks.list-empty");
            } else {
                lang.send(player, "sort-locks.list", "slots", slots.stream()
                        .map(String::valueOf).collect(java.util.stream.Collectors.joining(", ")));
            }
            return;
        }
        if (args.length == 2 && args[1].equalsIgnoreCase("clear")) {
            confirm(player, "qol.clear-locks", lang.component(player, "qol.clear-slots"), this::mayEditLocks,
                    p -> clearLocks(p, false), p -> {});
            return;
        }
        if (args.length == 2) {
            try {
                int slot = Integer.parseInt(args[1]);
                boolean locked = sortSlotLocks.toggle(player.getPersistentDataContainer(), slot);
                lang.send(player, locked ? "sort-locks.locked" : "sort-locks.unlocked", "slot", slot);
            } catch (IllegalArgumentException invalid) {
                lang.send(player, "sort-locks.invalid");
            }
            return;
        }
        lang.send(player, "sort-locks.usage");
    }

    private static Block lookedAtLoadedBlock(Player player) {
        Location eye = player.getEyeLocation();
        org.bukkit.util.Vector direction = eye.getDirection();
        World world = eye.getWorld();
        for (int step = 0; step <= 30; step++) {
            Location sample = eye.clone().add(direction.clone().multiply(step * 0.2));
            int x = sample.getBlockX(), y = sample.getBlockY(), z = sample.getBlockZ();
            if (y < world.getMinHeight() || y >= world.getMaxHeight() || !Places.readable(world, x >> 4, z >> 4)) return null;
            Block block = world.getBlockAt(x, y, z);
            if (!block.getType().isAir()) return block;
        }
        return null;
    }

    void chestPriorityCommand(Player player, String[] args) {
        if (off(player, Feature.SORT_LOCKS)) return;
        if (args.length == 2 && args[1].equalsIgnoreCase("list")) {
            ChestPreferences.Preferences prefs = chestPriorities(player);
            String preferred = prefs.preferred().stream().map(ChestPriorityPanel::label)
                    .collect(java.util.stream.Collectors.joining(", "));
            lang.send(player, preferred.isEmpty() && prefs.overflow() == null ? "chest-priority.list-empty" : "chest-priority.list",
                    "chests", preferred.isEmpty() ? "-" : preferred, "overflow", prefs.overflow() == null ? "-" : ChestPriorityPanel.label(prefs.overflow()));
            return;
        }
        if (args.length == 2 && args[1].equalsIgnoreCase("clear")) {
            chestPreferences.write(player.getPersistentDataContainer(), ChestPreferences.Preferences.empty());
            lang.send(player, "chest-priority.cleared");
            return;
        }
        if (args.length != 2 || !(args[1].equalsIgnoreCase("add")
                || args[1].equalsIgnoreCase("overflow") || args[1].equalsIgnoreCase("remove"))) {
            lang.send(player, "chest-priority.usage");
            return;
        }
        Block target = lookedAtBlock(player);
        if (!priorityChest(target)) {
            lang.send(player, "chest-priority.look-at-chest");
            return;
        }
        ChestPreferences.Position position = new ChestPreferences.Position(target.getWorld().getUID(),
                target.getX(), target.getY(), target.getZ());
        ChestPreferences.Preferences current = chestPreferences.read(player.getPersistentDataContainer());
        try {
            ChestPreferences.Preferences updated;
            if (args[1].equalsIgnoreCase("add")) updated = ChestPreferences.add(current, position);
            else if (args[1].equalsIgnoreCase("overflow")) updated = ChestPreferences.setOverflow(current, position, player.isSneaking());
            else updated = ChestPreferences.remove(current, position);
            chestPreferences.write(player.getPersistentDataContainer(), updated);
            lang.send(player, args[1].equalsIgnoreCase("overflow") && updated.catchAll() ? "overflow-all" : "chest-priority." + args[1].toLowerCase(java.util.Locale.ROOT),
                    "chest", ChestPriorityPanel.label(position));
        } catch (IllegalArgumentException limit) {
            lang.send(player, "chest-priority.limit");
        }
    }

    private List<ChestTarget> orderChestTargets(List<ChestTarget> targets, ChestPreferences.Preferences preferences) {
        if (preferences.catchAll()) targets.replaceAll(target ->
                ChestPreferences.rank(target.key(), preferences) == ChestPreferences.MAX_PREFERRED + 1
                        ? new ChestTarget(target.inventory(), target.distanceSquared(), target.key(), target.block(), true) : target);
        targets.sort(Comparator.comparingInt((ChestTarget target) -> ChestPreferences.rank(target.key(), preferences))
                .thenComparingInt(ChestTarget::distanceSquared).thenComparing(ChestTarget::key));
        return targets;
    }

    /** Chests within the radius that {@code actor} may fill (player on the plate, or the owner of an automatic vacuum). */
    private List<ChestTarget> findNearbyChests(UUID actor, Block origin, int searchRadius) {
        World world = origin.getWorld();
        int radiusSquared = searchRadius * searchRadius;
        Map<String, ChestTarget> uniqueTargets = new HashMap<>();
        // Chests in a protected area the sorter or vacuum does not stand in are left out (one lookup per chest).
        MachineReach reach = new MachineReach(core().area().regions(), origin.getLocation());

        // 2.49.0: the chests of the loaded chunks in reach instead of every block of the sphere (a radius of 20 read
        // about 33,000 blocks per jump, up to 37 ms); the same chests come out.
        for (int chunkX = (origin.getX() - searchRadius) >> 4; chunkX <= (origin.getX() + searchRadius) >> 4; chunkX++) {
            for (int chunkZ = (origin.getZ() - searchRadius) >> 4; chunkZ <= (origin.getZ() + searchRadius) >> 4; chunkZ++) {
                if (!Places.readable(world, chunkX, chunkZ)) continue;
                for (org.bukkit.block.BlockState state : BukkitFeatures.chestStates(world.getChunkAt(chunkX, chunkZ))) {
                    int x = state.getX() - origin.getX(), y = state.getY() - origin.getY(), z = state.getZ() - origin.getZ();
                    int distanceSquared = x * x + y * y + z * z;
                    if (distanceSquared > radiusSquared) continue;
                    Block block = state.getBlock();
                    if (!isAllowedChest(block.getType())) continue;
                    ChestTarget candidate = chestTarget(block, distanceSquared, actor, reach);
                    if (candidate == null) continue;
                    uniqueTargets.merge(candidate.key(), candidate,
                            (oldValue, newValue) -> oldValue.distanceSquared() <= newValue.distanceSquared()
                                    ? oldValue : newValue);
                }
            }
        }

        List<ChestTarget> targets = new ArrayList<>(uniqueTargets.values());
        targets.sort(Comparator.comparingInt(ChestTarget::distanceSquared).thenComparing(ChestTarget::key));
        return targets;
    }

    /** A chest the actor may fill, or null: allowed type, outside foreign protected areas, all neighbours loaded. */
    private ChestTarget chestTarget(Block block, int distanceSquared, UUID actor, MachineReach reach) {
        World world = block.getWorld();
        int blockX = block.getX(), blockZ = block.getZ();
        if (!Places.readable(world, blockX >> 4, blockZ >> 4)) return null;
        if (!isAllowedChest(block.getType()) || !(block.getState() instanceof Chest chest)) return null;
        if (reach.shut(block.getLocation())) return null;
        // A double chest may resolve its other half; do not let this access load a neighboring chunk.
        if (!ChestAccess.partnerLoaded(chest)) return null;
        Inventory inventory = chest.getInventory();
        if (!ChestAccess.allowed(actor, world, inventory)) return null;
        return new ChestTarget(inventory, distanceSquared, inventoryKey(inventory, block), block);
    }

    // ---- Chest priorities menu (2.47.0): the same rules as /bi chestpriority, used by ChestPriorityPanel ----------

    /** The player's chest priorities as /bi chestpriority list shows them. */
    ChestPreferences.Preferences chestPriorities(Player player) {
        return chestPreferences.read(player.getPersistentDataContainer());
    }

    void writeChestPriorities(Player player, ChestPreferences.Preferences preferences) {
        chestPreferences.write(player.getPersistentDataContainer(), preferences);
    }

    /** A block /bi chestpriority accepts: a chest (trapped chests when configured) in a loaded chunk. */
    boolean priorityChest(Block block) {
        return block != null && Places.readable(block.getWorld(), block.getX() >> 4, block.getZ() >> 4)
                && isAllowedChest(block.getType()) && block.getState() instanceof Chest;
    }

    /** The loaded block the player looks at within 6 blocks, as /bi chestpriority add uses it. */
    Block lookedAtBlock(Player player) {
        return lookedAtLoadedBlock(player);
    }

    /** False (and the off message sent) while sort-locks.enabled or blocks.enabled is off. */
    boolean chestPrioritiesOn(Player player) {
        return !off(player, Feature.SORT_LOCKS);
    }

    /** Opens the "Chest priorities" menu (screen, client mod or chest); falls back to the command's usage line. */
    void openChestPriorities(Player player) {
        if (!chestPrioritiesOn(player)) return;
        if (chestPriorityPanel == null || !chestPriorityPanel.open(player)) lang.send(player, "chest-priority.usage");
    }

    private boolean isAllowedChest(Material material) {
        return material == Material.CHEST || (includeTrappedChests && material == Material.TRAPPED_CHEST);
    }

    private static String inventoryKey(Inventory inventory, Block fallbackBlock) {
        if (inventory instanceof DoubleChestInventory doubleChest) {
            Location left = doubleChest.getLeftSide().getLocation();
            Location right = doubleChest.getRightSide().getLocation();
            String leftKey = locationKey(left, fallbackBlock);
            String rightKey = locationKey(right, fallbackBlock);
            return leftKey.compareTo(rightKey) <= 0 ? leftKey + "|" + rightKey : rightKey + "|" + leftKey;
        }
        return locationKey(inventory.getLocation(), fallbackBlock);
    }

    private static String locationKey(Location location, Block fallbackBlock) {
        if (location == null || location.getWorld() == null) {
            return fallbackBlock.getWorld().getUID() + ":" + fallbackBlock.getX() + ":"
                    + fallbackBlock.getY() + ":" + fallbackBlock.getZ();
        }
        return location.getWorld().getUID() + ":" + location.getBlockX() + ":"
                + location.getBlockY() + ":" + location.getBlockZ();
    }

    private static boolean containsSimilarItem(Inventory inventory, ItemStack candidate) {
        for (ItemStack existing : inventory.getStorageContents()) {
            if (!isEmpty(existing) && existing.isSimilar(candidate)) return true;
        }
        return false;
    }

    private static ItemStack combineLeftovers(Map<Integer, ItemStack> leftovers) {
        if (leftovers.isEmpty()) return null;
        ItemStack combined = null;
        int total = 0;
        for (ItemStack leftover : leftovers.values()) {
            if (isEmpty(leftover)) continue;
            if (combined == null) combined = leftover.clone();
            total += leftover.getAmount();
        }
        if (combined == null || total == 0) return null;
        combined.setAmount(total);
        return combined;
    }

    private void sendNothingMessage(Player player) {
        if (showNothingMessage) lang.send(player, "sorter.nothing");
    }

    private void sendVacuumNothingMessage(Player player) {
        if (showVacuumNothingMessage) lang.send(player, "vacuum.nothing");
    }

    private int boundedRadius(int configured) {
        return Math.max(1, Math.min(32, configured));
    }

    private double boundedDouble(double configured, double minimum, double maximum) {
        return Math.max(minimum, Math.min(maximum, configured));
    }

    int comboBaseRange(ComboType type) {
        return switch (type) {
            case SORTER -> sortRadius;
            case VACUUM -> vacuumRadius;
            case HARVESTER -> harvestRadius;
            case XP_COLLECTOR -> xpCollectorRadius;
            default -> 1;
        };
    }

    double comboBasePower(ComboType type) {
        return switch (type) {
            case LAUNCHER -> launchVelocity;
            case BOOSTER -> boosterVelocity;
            case FLOAT_LAUNCHER -> floatLaunchVelocity;
            case HEAL -> 0.1D;
            default -> 0.1D;
        };
    }

    int comboBaseDuration(ComboType type) {
        return type == ComboType.FLOAT_LAUNCHER ? floatEffectDurationTicks : 1;
    }

    long comboBaseCooldown(ComboType type) {
        return switch (type) {
            case SORTER -> cooldownTicks;
            case VACUUM -> vacuumCooldownTicks;
            case LAUNCHER -> launchCooldownTicks;
            case BOOSTER -> boosterCooldownTicks;
            case FLOAT_LAUNCHER -> floatLaunchCooldownTicks;
            case HEAL -> 1L;
            case HARVESTER -> harvestCooldownTicks;
            case WARP_PAD -> warpPadCooldownTicks;
            case XP_COLLECTOR -> 1L;
            case CHUNK_LOADER, XP_BURNER, MEGA_TORCH, ITEM_LIFT, MOB_GRIPPER -> 1L;
        };
    }

    private static boolean isEmpty(ItemStack item) {
        return HarvesterStorage.empty(item);
    }

    record ChestTarget(Inventory inventory, int distanceSquared, String key, Block block, boolean catchAll) {
        ChestTarget(Inventory inventory, int distanceSquared, String key, Block block) { this(inventory, distanceSquared, key, block, false); }
    }
}
