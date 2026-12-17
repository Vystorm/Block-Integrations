package local.blockintegrations;

import Vystorm.vystorm_core._parsersDebuggerEtc.debugger.DebugMessages;
import Vystorm.vystorm_core.compat.dialog.DialogButton;
import Vystorm.vystorm_core.compat.dialog.DialogRequest;

import Vystorm.vystorm_core._uiMethods.menu.MenuCategory;
import Vystorm.vystorm_core.compat.dialog.DialogBody;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;

/** Guide and tutorial menus of {@link BlockIntegrations}: the guide hub, guide pages, tutorial buttons. Server thread only. */
final class BlockGuides {
    private final BlockIntegrations b;

    BlockGuides(BlockIntegrations b) { this.b = b; }

    boolean mayOpenGuide(Player player) {
        return b.on(Feature.MENU) && (!GuideBook.visible(b.guideAccess(player)).isEmpty()
                || player.hasPermission(BlockCommands.USE) && (b.on(Feature.DASHBOARD) || b.on(Feature.SORT_LOCKS)));
    }

    /** Who sees which entry of the picture guide: the part permissions and the feature switches. */
    GuideBook.Access guideAccess(Player player) {
        return new GuideBook.Access() {
            @Override public boolean permitted(String permission) { return player.hasPermission(permission); }
            @Override public boolean on(Feature feature) { return b.on(feature); }
            @Override public boolean comboOn(ComboType type) { return b.comboManager != null && b.comboManager.featureOn(type); }
        };
    }

    /**
     * Entry point from /vmenu → Building &amp; Tech and {@code /bi menu} (2.48.0): the building guide screen with the build
     * pictures; where no screen can open (no resource pack, screens off, spectator, Spigot, Paper 1.20.6) Core runs
     * the fallback, the dialog overview of earlier versions.
     */
    void openBlockGuideMenu(Player player) {
        b.openGuide(player, null);
    }

    /** The picture guide at an entry ({@link GuideBook.Spec#id()}, or null), else the dialog overview. */
    void openGuide(Player player, String focus) {
        if (b.guideScreen != null) {
            try {
                if (b.guideScreen.open(player, GuideBook.visible(b.guideAccess(player)), focus,
                        p -> b.openGuideHub(p, false), p -> b.openGuideHub(p, true))) return;
            } catch (RuntimeException | LinkageError failure) {
                DebugMessages.high("[BlockIntegrations/Guide] Guide screen failed, using the dialog: " + failure);
            }
        }
        b.openGuideHub(player, false);
    }

    /** One body line that says where the build pictures are, for every dialog of the guide. */
    private DialogBody picturesNote(Player player) {
        return DialogBody.plainMessage(b.lang.component(player, "guide.pictures-note"));
    }

    /** Button to Core's tutorial of this plugin (it has the build pictures and its own fallback); none without it. */
    private void addTutorialButton(List<DialogButton> buttons, Player player) {
        if (!b.tutorialRegistered) return;
        buttons.add(new DialogButton(b.lang.component(player, "guide.tutorial.label"), b.lang.component(player, "guide.tutorial.tooltip"),
                (p, r) -> b.openTutorial(p)));
    }

    void openTutorial(Player player) {
        if (!b.core.gui().openMenu(player, b.getName().toLowerCase(java.util.Locale.ROOT) + ":tutorial"))
            b.lang.send(player, "guide.tutorial.unavailable");
    }

    /**
     * Native overview of all upgradeable blocks (before 2.48.0 the entry point itself); now the fallback of the guide
     * screen and its "More options". {@code fromScreen}: opened from the screen, so a button leads back to it.
     */
    void openGuideHub(Player player, boolean fromScreen) {
        List<DialogBody> body = new ArrayList<>(b.lang.lines(player, "guide.body").stream()
                .map(line -> (DialogBody) DialogBody.plainMessage(line)).toList());
        body.add(picturesNote(player));
        List<DialogButton> buttons = new ArrayList<>();
        if (fromScreen)
            buttons.add(new DialogButton(b.lang.component(player, "guide.pictures-screen.label"),
                    b.lang.component(player, "guide.pictures-screen.tooltip"), (p, r) -> b.openGuide(p, null)));
        if (b.on(Feature.TRAPS) && player.hasPermission(TrapManager.PERMISSION)) buttons.add(new DialogButton(b.lang.component(player, "trap.title"),
                (p, r) -> openGuidePage(p, "trap.title", TrapManager.PERMISSION, b.trapGuideLines(p), fromScreen)));
        if (GuideBook.visible(b.guideAccess(player)).stream().anyMatch(spec -> spec.kind() == GuideBook.Kind.COMBO))
            buttons.add(new DialogButton(b.lang.component(player, "guide.combos.label"),
                    b.lang.component(player, "guide.combos.tooltip"),
                    (p, r) -> openGuidePage(p, "guide.combos.label", "blockintegrations.combos", b.comboManager.guideLines(p), fromScreen)));
        if (b.on(Feature.TOWERS) && player.hasPermission("blockintegrations.towers") && b.towerManager != null)
            buttons.add(new DialogButton(b.lang.component(player, "guide.towers.label"),
                    b.lang.component(player, "guide.towers.tooltip"),
                    (p, r) -> openGuidePage(p, "guide.towers.label", "blockintegrations.towers", b.towerManager.towerGuideLines(p), fromScreen)));
        if (b.on(Feature.FURNACES) && player.hasPermission("blockintegrations.furnaces") && b.furnaceManager != null)
            buttons.add(new DialogButton(b.lang.component(player, "guide.furnaces.label"),
                    b.lang.component(player, "guide.furnaces.tooltip"),
                    (p, r) -> openGuidePage(p, "guide.furnaces.label", "blockintegrations.furnaces", b.furnaceManager.guideLines(p), fromScreen)));
        if ((b.on(Feature.BREWING) || b.on(Feature.CAMPFIRES)) && player.hasPermission(BlockCommands.WORKSTATIONS))
            buttons.add(new DialogButton(b.lang.component(player, "workstation.guide-title"),
                    (p, r) -> openGuidePage(p, "workstation.guide-title", "blockintegrations.workstations",
                            b.lang.lines(p, "workstation.guide"), fromScreen)));
        if (b.chestPriorityPanel != null && b.on(Feature.SORT_LOCKS) && player.hasPermission(BlockCommands.USE))
            buttons.add(new DialogButton(b.lang.component(player, "chest-priority.menu.button"),
                    b.lang.component(player, "chest-priority.menu.tooltip"), (p, r) -> b.openChestPriorities(p)));
        if (b.on(Feature.ANVILS) && player.hasPermission(AnvilManager.PERMISSION))
            buttons.add(new DialogButton(b.lang.component(player, "switches.anvils"), (p, r) ->
                    openGuidePage(p, "switches.anvils", AnvilManager.PERMISSION,
                            List.of(b.lang.component(p, "qol.workstation-click"), b.lang.component(p, "anvil.description")), fromScreen)));
        if (b.on(Feature.DASHBOARD) && player.hasPermission(BlockCommands.USE))
            buttons.add(new DialogButton(b.lang.component(player, "qol.my-machines"), (p, r) -> b.dashboardCommand(p)));
        if (b.on(Feature.SORT_LOCKS) && player.hasPermission(BlockCommands.USE))
            buttons.add(new DialogButton(b.lang.component(player, "qol.locks"), (p, r) -> b.openSorterLocks(p)));
        b.addWebButton(buttons, player, "");
        if (player.hasPermission(BlockIntegrations.ADMIN_PERMISSION))
            buttons.add(new DialogButton(b.lang.component(player, "guide.settings.label"),
                    b.lang.component(player, "guide.settings.tooltip"),
                    (p, r) -> b.openServerSettingsMenu(p)));
        addTutorialButton(buttons, player);
        buttons.add(PortableMenuButtons.category(b.core, MenuCategory.BUILDING));
        buttons.add(PortableMenuButtons.home(b.core));
        b.core.dialogs().open(b.host(), player, new DialogRequest(b.lang.component(player, "guide.title"), body, List.of(),
                buttons, p -> p.isOnline() && b.mayOpenGuide(p), () -> {}, BlockIntegrations.CLOSE_LABEL, 3));
    }

    /** The trap guide text, then per trap its blocks with counts (2.52.0). */
    List<Component> trapGuideLines(Player player) {
        List<Component> lines = new ArrayList<>(b.lang.lines(player, "trap.guide"));
        for (TrapStructure.Type type : new TrapStructure.Type[] {TrapStructure.Type.THROW, TrapStructure.Type.SPIKES,
                TrapStructure.Type.TAR, TrapStructure.Type.SLING})
            lines.add(b.lang.component(player, "trap.type." + type.name().toLowerCase(java.util.Locale.ROOT))
                    .append(Component.text(" · ")).append(GuideLegend.line(b.lang, player, GuideLegend.of(type))));
        return lines;
    }

    private void openGuidePage(Player player, String titleKey, String permission, List<Component> lines, boolean fromScreen) {
        java.util.function.Predicate<Player> allowed = p -> b.on(Feature.MENU) && GuideBook.visible(b.guideAccess(p)).stream()
                .anyMatch(spec -> spec.permission().equals(permission));
        if (!allowed.test(player)) return;
        List<DialogBody> body = new ArrayList<>(lines.stream().map(line -> (DialogBody) DialogBody.plainMessage(line)).toList());
        body.add(picturesNote(player));
        List<DialogButton> buttons = new ArrayList<>();
        buttons.add(PortableMenuButtons.back(b.core, p -> b.openGuideHub(p, fromScreen)));
        addTutorialButton(buttons, player);
        buttons.add(PortableMenuButtons.home(b.core));
        b.core.dialogs().open(b.host(), player, new DialogRequest(b.lang.component(player, titleKey), body, List.of(),
                buttons, p -> p.isOnline() && allowed.test(p), () -> {}, BlockIntegrations.CLOSE_LABEL, 2));
    }

    void syncTutorial() {
        boolean enabled = b.getConfig().getBoolean(Feature.TUTORIAL.path, true);
        if (enabled == b.tutorialRegistered) return;
        try {
            if (enabled) b.core().registerTutorial(b.host());
            else if (!b.core().gui().unregisterMenu(b.host(), "tutorial")) return;
            b.tutorialRegistered = enabled;
        } catch (RuntimeException failure) {
            b.getLogger().log(Level.WARNING, "Could not update tutorial registration", failure);
        }
    }
}
