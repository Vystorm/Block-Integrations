package local.blockintegrations;

import static local.blockintegrations.BlockIntegrations.flags;

import Vystorm.vystorm_core.compat.dialog.DialogButton;
import Vystorm.vystorm_core.compat.dialog.DialogRequest;

import java.util.ArrayList;
import java.util.List;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import Vystorm.vystorm_core.compat.dialog.DialogBody;
import net.kyori.adventure.text.Component;
import Vystorm.vystorm_core.lang.Lang;

/** Machine menus and chat guide of {@link ComboManager}: the machine dialog, harvest profiles, range preview, upgrades, guide and machine lists. Server thread only. */
final class ComboMenus {
    private final ComboManager m;

    ComboMenus(ComboManager m) { this.m = m; }

    void sendMachineDiagnostic(Player player, ComboType type, MachineDiagnostics.Report report) {
        Lang lang = m.plugin.lang();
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
    void showRange(Player player, Block control, Combo combo) {
        if (combo == null || m.plugin.radiusPreviews() == null) return;
        double radius;
        Location center;
        switch (combo.type) {
            case HEAL -> {
                radius = m.range(control, ComboType.HEAL, m.healAuraRadius);
                center = control.getLocation().add(0.5D, 1.0D, 0.5D);
            }
            case XP_COLLECTOR -> {
                radius = m.range(control, ComboType.XP_COLLECTOR, m.plugin.comboBaseRange(ComboType.XP_COLLECTOR));
                center = control.getLocation().add(0.5D, 0.5D, 0.5D);
            }
            case HARVESTER -> {
                radius = m.range(control, ComboType.HARVESTER, m.plugin.comboBaseRange(ComboType.HARVESTER));
                center = control.getLocation().add(0.5D, 0.5D, 0.5D);
            }
            case MOB_GRIPPER -> {
                radius = m.liftGripper.gripperRadiusOf(combo);
                center = control.getLocation().add(0.5D, 0.5D, 0.5D);
            }
            case MEGA_TORCH -> {
                radius = m.fuelMachines.torchRadiusOf(combo);
                center = control.getLocation().add(0.5D, 0.5D, 0.5D);
            }
            case SORTER, VACUUM -> {
                Block origin = control.getRelative(0, -1, 0);
                radius = m.range(control, combo.type, m.plugin.comboBaseRange(combo.type));
                center = origin.getLocation().add(0.5D, 1.0D, 0.5D);
            }
            default -> { return; }
        }
        BlockKey key = combo.key;
        m.plugin.radiusPreviews().show(player, center, radius,
                viewer -> viewer.hasPermission("blockintegrations.combos") && m.validCombo(key) == combo);
    }

    private void upgradeCombo(Player player, BlockKey key, ComboUpgrade upgrade, int expectedLevel, int expectedCost) {
        Lang lang = m.plugin.lang();
        UpgradeResult result = m.applyUpgrade(player, key, upgrade, expectedLevel, expectedCost);
        Combo combo = m.combos.get(key);
        switch (result.outcome()) {
            case NO_PERMISSION -> lang.send(player, "combo.no-upgrade");
            case GONE -> {
                player.closeInventory();
                lang.send(player, "combo.incomplete");
            }
            case MAXED -> lang.send(player, "upgrade.maxed");
            case CHANGED -> {
                lang.send(player, "upgrade.offer-changed");
                if (combo != null) m.openMenu(player, combo);
            }
            case NEED_XP -> lang.send(player, "upgrade.need-xp", "cost", result.cost());
            case DONE -> {
                if (combo != null) m.openMenu(player, combo);
            }
            default -> { } // UNSUPPORTED: no button offers it
        }
    }

    /** Chat button: permissions, state and distance are checked on click. */
    void openComboFromChat(Player player, BlockKey key) {
        if (!player.hasPermission("blockintegrations.combos")) {
            m.plugin.lang().send(player, "combo.no-use");
            return;
        }
        Combo combo = m.validCombo(key);
        if (combo == null) {
            m.plugin.lang().send(player, "combo.incomplete");
            return;
        }
        if (!m.featureOn(combo.type) || !m.enabled && !m.hasOwnMenu(combo.type)) { m.plugin.lang().send(player, "feature-off"); return; }
        if (ChatLinks.near(m.plugin, player, key, "chat.too-far.combo")) m.openMenu(player, combo);
    }

    void openMenu(Player player, Combo combo) {
        Lang lang = m.plugin.lang();
        BlockKey key = combo.key;
        boolean slimeField = combo.type == ComboType.LAUNCHER && SlimeFieldStructure.complete(m.loadedControl(key));
        String title = lang.plain(player, slimeField ? "combo.slime-field.name" : combo.type.nameKey());
        List<DialogButton> buttons = new ArrayList<>();
        List<DialogBody> body = new ArrayList<>();
        body.add(DialogBody.plainMessage(lang.component(player, "combo.dialog.header", "name", title, "max", m.maximumLevel)));
        if (slimeField) body.add(DialogBody.plainMessage(lang.component(player, "combo.slime-field.info")));
        if (m.enabled) for (ComboUpgrade upgrade : ComboUpgrade.values()) if (combo.type.supports(upgrade)) { // combos.enabled: upgrades
            int top = m.maxLevel(combo.type, upgrade);
            if (top <= 0) continue; // a path this server's settings leave without levels (2.51.0)
            int shown = Math.min(combo.level(upgrade), top); int cost = shown >= top ? 0 : m.upgradeCost(combo.type, upgrade, shown);
            String upgradeName = lang.plain(player, combo.type.upgradeNameKey(upgrade));
            String value = m.upgradeValue(player, combo.type, upgrade, shown);
            body.add(DialogBody.plainMessage(shown >= top
                    ? lang.component(player, "combo.dialog.line-max", "upgrade", upgradeName, "level", shown, "max", top, "value", value)
                    : lang.component(player, "combo.dialog.line", "upgrade", upgradeName, "level", shown, "max", top, "value", value, "cost", cost)));
            if (shown < top && m.warps().mayUpgradeWarpPad(player, combo)) {
                Component label = lang.component(player, "combo.dialog.button", "upgrade", upgradeName, "cost", cost);
                java.util.function.BiConsumer<Player, Vystorm.vystorm_core.compat.dialog.DialogResponseView> action =
                        (p, r) -> upgradeCombo(p, key, upgrade, shown, cost);
                buttons.add(new DialogButton(label, combo.type == ComboType.WARP_PAD && upgrade == ComboUpgrade.RANGE
                        ? lang.component(player, "combo.warp-pad.dialog.distance-tooltip",
                                "from", m.warps().warpReachAt(shown), "to", m.warps().warpReachAt(shown + 1), "max", m.warps().warpReachAt(m.maximumLevel))
                        : upgrade == ComboUpgrade.RANGE && !combo.type.fuelMachine() && !combo.type.liftOrGripper() ? Component.text(m.upgradeValue(player, combo.type, upgrade, shown + 1)) : null, action));
            }
        }
        if (m.enabled && BlockIntegrations.enabled(m.plugin, Feature.BLUEPRINTS) && player.hasPermission("blockintegrations.combos.upgrade")) {
            ComboManager.ComboPrint mine = ComboUpgrades.blueprintOf(combo);
            buttons.add(new DialogButton(lang.component(player, "blueprint.save"), lang.component(player, "blueprint.save-hover"),
                    (p, r) -> { p.getPersistentDataContainer().set(m.upgrades().blueprintKey(mine.type()), org.bukkit.persistence.PersistentDataType.STRING, new com.google.gson.Gson().toJson(mine)); lang.send(p, "blueprint.saved"); }));
            ComboManager.ComboPrint print = m.upgrades().blueprint(player, combo.type);
            if (print != null && print.type() == combo.type) {
                List<ComboUpgrade> steps = MachineBlueprints.steps(print.levels(), mine.levels());
                boolean profile = combo.type == ComboType.HARVESTER && print.profile() != combo.harvestProfile() && m.mayManage(player, combo);
                boolean automatic = combo.type == ComboType.VACUUM && print.automatic() != combo.automatic() && m.mayManage(player, combo)
                        && m.automation.on();
                if (!steps.isEmpty() || profile || automatic) {
                    long total = MachineBlueprints.cost(steps, mine.levels(), (u, l) -> m.upgradeCost(combo.type, u, l));
                    buttons.add(new DialogButton(lang.component(player, "blueprint.apply", "steps", steps.size(), "cost", total),
                            lang.component(player, "blueprint.apply-hover"), (p, r) -> m.upgrades().applyBlueprint(p, key)));
                }
            }
        }
        if (combo.type == ComboType.HARVESTER) {
            body.add(DialogBody.plainMessage(lang.component(player, "harvest-profile.current",
                    "profile", lang.plain(player, combo.harvestProfile().nameKey()))));
            if (m.mayManage(player, combo)) buttons.add(new DialogButton(lang.component(player, "harvest-profile.open"),
                    (p, r) -> openHarvestProfiles(p, combo)));
            // 2.49.0: the harvester's own inventory, first in the menu
            if (m.storage.enabled() || m.storage.hasItems(key)) {
                int used = m.storage.used(key), slots = m.storage.sizeFor(key);
                body.add(DialogBody.plainMessage(lang.component(player, "harvester-storage.line", "used", used, "slots", slots)));
                if (m.mayOpenStorage(player, combo))
                    buttons.add(0, new DialogButton(lang.component(player, "harvester-storage.button", "used", used, "slots", slots),
                            lang.component(player, "harvester-storage.button-tooltip"), (p, r) -> m.openStorage(p, key)));
            }
        }
        if (combo.type == ComboType.VACUUM) m.harvesterStore().addAutomaticLines(player, combo, body, buttons);
        if (combo.type.fuelMachine()) m.fuelMachines.addMenu(player, combo, body, buttons);
        if (combo.type.liftOrGripper()) m.liftGripper.addMenu(player, combo, body, buttons);
        if (combo.type == ComboType.WARP_PAD) {
            body.add(DialogBody.plainMessage(lang.component(player, "combo.warp-pad.dialog.name", "name", m.warpName(player, combo))));
            body.add(DialogBody.plainMessage(lang.component(player, "combo.warp-pad.dialog.use",
                    "guests", combo.owner() == null ? 0 : m.warpGuests(combo.owner()).size(), "pad_guests", combo.padGuests().size())));
            body.add(DialogBody.plainMessage(lang.component(player, !m.warpPublicOn && combo.publicPad() ? "combo.warp-pad.dialog.public-off"
                    : m.isPublic(combo) ? "combo.warp-pad.dialog.public-yes" : "combo.warp-pad.dialog.public-no",
                    "owner", ComboWarps.ownerName(combo.owner()))));
            if (m.enabled && !m.warps().mayUpgradeWarpPad(player, combo))
                body.add(DialogBody.plainMessage(lang.component(player, "combo.warp-pad.dialog.owner-upgrades")));
            if (m.mayManage(player, combo)) {
                buttons.add(new DialogButton(lang.component(player, "combo.warp-pad.dialog.rename"),
                        lang.component(player, "combo.warp-pad.dialog.rename-tooltip"), (p, r) -> m.warps().promptRename(p, key)));
                if (m.warpPublicOn || combo.publicPad()) {
                    boolean makePublic = !combo.publicPad();
                    buttons.add(new DialogButton(lang.component(player, makePublic ? "combo.warp-pad.dialog.make-public" : "combo.warp-pad.dialog.make-private"),
                            lang.component(player, makePublic ? "combo.warp-pad.dialog.make-public-tooltip" : "combo.warp-pad.dialog.make-private-tooltip",
                                    "max", m.warpPublicPerPlayer < 0 ? "∞" : Integer.toString(m.warpPublicPerPlayer)),
                            (p, r) -> m.warps().openPublicConfirm(p, key, makePublic)));
                }
                buttons.add(new DialogButton(lang.component(player, "combo.warp-pad.dialog.share"),
                        lang.component(player, "combo.warp-pad.dialog.share-tooltip"), (p, r) -> m.warps().openSharePage(p, key, 0)));
            }
        }
        if (combo.type == ComboType.XP_COLLECTOR) {
            body.add(DialogBody.plainMessage(lang.component(player, "combo.xp-collector.dialog.stored",
                    "stored", combo.storedXp(), "capacity", m.ticks().xpCapacity(combo))));
            if (m.mayManage(player, combo) && combo.storedXp() > 0) {
                buttons.add(new DialogButton(lang.component(player, "combo.xp-collector.dialog.take-level"),
                        (p, r) -> m.ticks().takeXp(p, key, false)));
                buttons.add(new DialogButton(lang.component(player, "combo.xp-collector.dialog.take-all", "stored", combo.storedXp()),
                        (p, r) -> m.ticks().takeXp(p, key, true)));
            } else if (!m.mayManage(player, combo)) {
                body.add(DialogBody.plainMessage(lang.component(player, "combo.xp-collector.dialog.owner-only")));
            }
        }
        // the player's own chest order for sorters and vacuums (2.47.0; /bi chestpriority as a menu)
        if ((combo.type == ComboType.SORTER || combo.type == ComboType.VACUUM) && BlockIntegrations.enabled(m.plugin, Feature.SORT_LOCKS))
            buttons.add(new DialogButton(lang.component(player, "chest-priority.menu.button"),
                    lang.component(player, "chest-priority.menu.tooltip"), (p, r) -> m.plugin.openChestPriorities(p)));
        m.plugin.addWebButton(buttons, player, "combo/" + key.webId());
        buttons.add(PortableMenuButtons.back(m.plugin.core(), m.plugin::openBlockGuideMenu));
        buttons.add(PortableMenuButtons.home(m.plugin.core()));
        m.plugin.core().dialogs().open(m.plugin.host(), player, new DialogRequest(lang.component(player, "combo.dialog.title", "name", title),
                body, List.of(), buttons,
                p -> p.isOnline() && p.hasPermission("blockintegrations.combos") && m.validCombo(key) == combo
                        && (!slimeField || SlimeFieldStructure.complete(m.loadedControl(key))),
                () -> {}, BlockIntegrations.CLOSE_LABEL, 3));
    }

    boolean canEditHarvestProfile(Player player, Combo combo) {
        return m.harvesterEnabled && player.isOnline()
                && player.hasPermission("blockintegrations.combos") && combo.type == ComboType.HARVESTER
                && m.validCombo(combo.key) == combo && m.mayManage(player, combo);
    }

    private void openHarvestProfiles(Player player, Combo combo) {
        if (!canEditHarvestProfile(player, combo)) {
            m.plugin.lang().send(player, "harvest-profile.unavailable");
            return;
        }
        if (!ChatLinks.near(m.plugin, player, combo.key, "chat.too-far.combo")) return;
        Lang lang = m.plugin.lang();
        List<DialogButton> buttons = new ArrayList<>();
        for (HarvestProfile profile : HarvestProfile.values()) {
            buttons.add(new DialogButton(lang.component(player, profile.nameKey()),
                    lang.component(player, "harvest-profile.details." + profile.key),
                    (p, r) -> {
                        if (m.setHarvestProfile(p, combo, profile)) openHarvestProfiles(p, combo);
                    }));
        }
        buttons.add(PortableMenuButtons.back(m.plugin.core(), p -> openComboFromChat(p, combo.key)));
        m.plugin.core().dialogs().open(m.plugin.host(), player, new DialogRequest(lang.component(player, "harvest-profile.title"),
                List.of(DialogBody.plainMessage(lang.component(player, "harvest-profile.current",
                                "profile", lang.plain(player, combo.harvestProfile().nameKey()))),
                        DialogBody.plainMessage(lang.component(player, "harvest-profile.help"))),
                List.of(), buttons, p -> canEditHarvestProfile(p, combo), () -> {}, BlockIntegrations.CLOSE_LABEL, 2));
    }

    String upgradeValue(CommandSender viewer, ComboType type, ComboUpgrade upgrade, int level) {
        return m.upgradeValue(m.plugin.lang().language(viewer), type, upgrade, level);
    }

    String upgradeValue(String viewer, ComboType type, ComboUpgrade upgrade, int level) {
        Lang lang = m.plugin.lang();
        if (type.fuelMachine()) return m.fuelMachines.upgradeValue(viewer, type, upgrade, level);
        if (type.liftOrGripper()) return m.liftGripper.upgradeValue(viewer, type, upgrade, level);
        if (type == ComboType.WARP_PAD && upgrade == ComboUpgrade.RANGE)
            return lang.plain(viewer, "combo.value.blocks", "blocks", WarpPads.reach(m.warpBaseDistance, m.warpDistancePerLevel, level));
        if (type == ComboType.XP_COLLECTOR && upgrade == ComboUpgrade.POWER)
            return lang.plain(viewer, "combo.value.xp", "points", XpCollector.capacity(m.xpBaseCapacity, m.xpCapacityPerLevel, level));
        if (type == ComboType.HEAL) {
            return switch (upgrade) {
                case RANGE -> lang.plain(viewer, "combo.value.aura", "blocks", ComboScaling.range(m.healAuraRadius, level,
                        m.rangeBlocksPerLevel));
                case POWER -> lang.plain(viewer, "combo.value.hearts", "hearts", m.decimal(viewer, ComboScaling.power(m.healAmount, level,
                        m.powerPerLevel.getOrDefault(type, 0.0D)) / 2.0D));
                case COOLDOWN -> lang.plain(viewer, "combo.value.heal-cooldown",
                        "pulse", m.decimal(viewer, ComboScaling.cooldown(m.healPulseCooldownTicks, level,
                                m.cooldownReductionPerLevel, m.minimumCooldownTicks) / 20.0D),
                        "damage", m.decimal(viewer, ComboScaling.cooldown(m.healDamageCooldownTicks, level,
                                m.cooldownReductionPerLevel, m.minimumCooldownTicks) / 20.0D));
                case DURATION -> "-";
            };
        }
        return switch (upgrade) {
            case RANGE -> lang.plain(viewer, "combo.value.blocks", "blocks", ComboScaling.range(m.plugin.comboBaseRange(type), level,
                    m.rangeBlocksPerLevel));
            case POWER -> lang.plain(viewer, "combo.value.velocity", "value", m.decimal(viewer, ComboScaling.power(m.plugin.comboBasePower(type), level,
                    m.powerPerLevel.getOrDefault(type, 0.0D))));
            case DURATION -> lang.plain(viewer, "combo.value.seconds", "value", m.decimal(viewer, ComboScaling.duration(m.plugin.comboBaseDuration(type), level,
                    m.durationTicksPerLevel) / 20.0D));
            case COOLDOWN -> lang.plain(viewer, "combo.value.seconds", "value", m.decimal(viewer, ComboScaling.cooldown(m.plugin.comboBaseCooldown(type), level,
                    m.cooldownReductionPerLevel, m.minimumCooldownTicks) / 20.0D));
        };
    }

    void sendGuide(CommandSender sender) {
        m.guideLines(sender).forEach(line -> m.plugin.core().compat().platform().sendMessage(sender, line));
    }

    List<Component> guideLines(CommandSender viewer) {
        Lang lang = m.plugin.lang();
        List<Component> lines = new ArrayList<>();
        lines.add(lang.component(viewer, "combo.guide.header"));
        lines.add(lang.component(viewer, "combo.guide.open"));
        for (ComboType type : ComboType.values()) {
            lines.add(lang.component(viewer, "combo.guide.structure", "name", m.name(viewer, type),
                    "structure", lang.component(viewer, "combo." + type.configKey + ".structure")));
            lines.add(GuideLegend.line(lang, viewer, GuideLegend.of(type)));
        }
        lines.add(lang.component(viewer, "combo.guide.paths", "max", m.maximumLevel));
        lines.add(lang.component(viewer, "combo.guide.float"));
        lines.add(lang.component(viewer, "combo.guide.heal",
                "seconds", m.decimal(viewer, m.healDamageCooldownTicks / 20.0D), "distance", m.healMinimumDistance));
        if (m.warpPadsEnabled) lines.add(lang.component(viewer, "combo.guide.warp"));
        if (m.xpCollectorsEnabled) lines.add(lang.component(viewer, "combo.guide.xp"));
        if (m.harvesterEnabled && m.storage.enabled()) lines.add(lang.component(viewer, "combo.guide.harvester-storage", "slots", m.storage.slots()));
        if (m.automation.on()) lines.add(lang.component(viewer, "combo.guide.vacuum-automatic",
                "seconds", m.decimal(viewer, m.automation.intervalTicks() / 20.0D),
                "max", m.automation.maxPerPlayer() <= 0 ? "∞" : Integer.toString(m.automation.maxPerPlayer())));
        return lines;
    }

    /** {@code /bi combos mine}: the player's own combos, nearest first in their world, then the other worlds. */
    void sendOwnCombos(Player player, int requested) {
        Lang lang = m.plugin.lang();
        Location at = player.getLocation();
        List<Combo> own = ComboManager.nearestFirst(m.combosOwnedBy(player.getUniqueId()), player.getWorld().getUID(), at.getX(), at.getY(), at.getZ());
        lang.send(player, "combo.mine.header", "count", own.size());
        if (own.isEmpty()) lang.send(player, "combo.mine.empty");
        ChatPage page = ChatPage.of(requested, own.size(), ComboManager.MINE_LIMIT);
        for (Combo combo : own.subList(page.from(), page.to())) {
            Location location = ChatLinks.location(combo.key);
            Component line;
            if (location != null && location.getWorld().equals(player.getWorld())) {
                line = lang.component(player, "combo.mine.entry-here", "name", m.name(player, combo.type),
                        "x", combo.key.x(), "y", combo.key.y(), "z", combo.key.z(),
                        "blocks", (int) Math.round(Math.sqrt(ComboDistances.distanceSquared(combo.key, at.getX(), at.getY(), at.getZ()))));
            } else {
                line = lang.component(player, "combo.mine.entry-elsewhere", "name", m.name(player, combo.type),
                        "world", location == null ? "?" : location.getWorld().getName(),
                        "x", combo.key.x(), "y", combo.key.y(), "z", combo.key.z());
            }
            m.plugin.core().compat().platform().sendMessage(player, location == null ? line : line.append(Component.space()).append(m.plugin.core().message().chat().location(location)));
        }
        page.links(m.plugin, player, "/bi combos mine");
        lang.send(player, "combo.mine.hint");
    }
}
