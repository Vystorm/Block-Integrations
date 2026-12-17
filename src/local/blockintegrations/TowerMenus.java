package local.blockintegrations;

import static local.blockintegrations.BlockIntegrations.flags;

import Vystorm.vystorm_core.lang.Lang;
import Vystorm.vystorm_core.compat.dialog.DialogButton;
import Vystorm.vystorm_core.compat.dialog.DialogRequest;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import Vystorm.vystorm_core.compat.dialog.DialogBody;
import net.kyori.adventure.text.Component;

/** Tower menus of {@link TowerManager}: the tower dialog, sharing, upgrades, range preview and descriptions. Server thread only. */
final class TowerMenus {
    private final TowerManager t;

    TowerMenus(TowerManager t) { this.t = t; }

    /** Pure counterpart of mayUse for diagnostics; unlike mayUse it never claims an ownerless tower. */
    boolean canInspectIncomplete(Player player, Tower tower, Block core) {
        if (player.hasPermission("blockintegrations.admin") || tower.owner() == null
                || player.getUniqueId().equals(tower.owner()) || java.util.Arrays.stream(TowerControls.Right.values())
                        .anyMatch(right -> tower.controls.allows(player.getUniqueId(), right))) return true;
        java.util.Optional<String> city = t.cityAt(core.getLocation());
        return city.isPresent() && ChestAccess.cityMember(player.getUniqueId(), core.getLocation());
    }

    void sendMachineDiagnostic(Player player, TowerType type, MachineDiagnostics.Report report) {
        Lang lang = t.plugin.lang();
        String machine = lang.plain(player, type.nameKey());
        lang.send(player, "machine-diagnostic.header", "machine", machine);
        for (MachineDiagnostics.Finding finding : report.findings()) {
            lang.send(player, "machine-diagnostic.finding",
                    "part", lang.plain(player, "machine-diagnostic.part." + finding.part()),
                    "expected", MachineDiagnostics.materialName(player, finding.expected()),
                    "actual", MachineDiagnostics.materialName(player, finding.actual()),
                    "x", finding.x(), "y", finding.y(), "z", finding.z());
        }
    }

    void openSharing(Player player, Tower tower) {
        sharingPage(player, tower, 0);
    }

    private void sharingPage(Player player, Tower tower, int requested) {
        if (!t.mayManageControls(player, tower)) return;
        Lang lang = t.plugin.lang();
        Map<UUID, String> candidates = new java.util.HashMap<>();
        for (String id : tower.controls.snapshot().keySet()) {
            UUID member = UUID.fromString(id);
            candidates.put(member, t.ownerName(player, member));
        }
        for (Player online : Bukkit.getOnlinePlayers()) candidates.put(online.getUniqueId(), online.getName());
        candidates.remove(tower.owner());
        var members = candidates.entrySet().stream().sorted(Map.Entry.<UUID, String>comparingByValue(String.CASE_INSENSITIVE_ORDER)
                .thenComparing(Map.Entry.comparingByKey())).toList();
        int page = Math.clamp(requested, 0, Math.max(0, (members.size() - 1) / 12));
        List<DialogButton> buttons = new ArrayList<>();
        for (var entry : members.subList(page * 12, Math.min(members.size(), page * 12 + 12)))
            buttons.add(new DialogButton(Component.text(entry.getValue()), (p, r) -> memberRights(p, tower, entry.getKey(), page)));
        if (page > 0) buttons.add(new DialogButton(lang.component(player, "dashboard.previous"), (p, r) -> sharingPage(p, tower, page - 1)));
        if ((page + 1) * 12 < members.size()) buttons.add(new DialogButton(lang.component(player, "dashboard.next"), (p, r) -> sharingPage(p, tower, page + 1)));
        buttons.add(PortableMenuButtons.back(t.plugin.core(), p -> t.openMenu(p, tower)));
        t.plugin.core().dialogs().open(t.plugin.host(), player, new DialogRequest(lang.component(player, "tower-controls.share"),
                List.of(DialogBody.plainMessage(lang.component(player, "tower-controls.share-help"))), List.of(), buttons,
                p -> t.mayManageControls(p, tower), () -> {}, BlockIntegrations.CLOSE_LABEL, 2));
    }

    private void memberRights(Player player, Tower tower, UUID member, int page) {
        if (!t.mayManageControls(player, tower)) return;
        Lang lang = t.plugin.lang();
        List<DialogButton> buttons = new ArrayList<>();
        for (var right : TowerControls.Right.values()) {
            Component label = lang.component(player, "tower-controls.right." + right.name().toLowerCase(Locale.ROOT))
                    .append(Component.text(tower.controls.allows(member, right) ? " ✓" : " ✗"));
            buttons.add(new DialogButton(label, (p, r) -> {
                if (!t.mayManageControls(p, tower)) return;
                if (tower.controls.toggle(member, right)) t.queueSave();
                else lang.send(p, "tower-controls.invalid-member");
                memberRights(p, tower, member, page);
            }));
        }
        buttons.add(new DialogButton(lang.component(player, "tower-controls.revoke"), (p, r) -> {
            if (!t.mayManageControls(p, tower)) return;
            tower.controls.remove(member); t.queueSave(); sharingPage(p, tower, page);
        }));
        buttons.add(PortableMenuButtons.back(t.plugin.core(), p -> sharingPage(p, tower, page)));
        t.plugin.core().dialogs().open(t.plugin.host(), player, new DialogRequest(Component.text(t.ownerName(player, member)),
                List.of(), List.of(), buttons, p -> t.mayManageControls(p, tower), () -> {}, BlockIntegrations.CLOSE_LABEL, 2));
    }

    /** Opens the tower dialog from a chat button; state, permissions and distance are checked on click. */
    void openTowerFromChat(Player player, BlockKey key) {
        Tower tower = t.towers.get(key);
        if (!player.hasPermission("blockintegrations.towers")) {
            t.plugin.lang().send(player, "tower.no-use");
            return;
        }
        if (tower == null || !t.validTower(key)) {
            t.plugin.lang().send(player, "tower.not-complete");
            return;
        }
        if (!t.ownsOrAdmin(player, tower) || !ChatLinks.near(t.plugin, player, key, "chat.too-far.tower")) return;
        t.openMenu(player, tower);
    }

    /** Players get the location as clickable coordinates (teleport with the Core permission), the console plain text. */
    void sendDescription(CommandSender sender, Tower tower) {
        Lang lang = t.plugin.lang();
        Location location = sender instanceof Player ? ChatLinks.location(tower.key) : null;
        Component where = location == null
                ? Component.text(tower.key.x() + " " + tower.key.y() + " " + tower.key.z(), net.kyori.adventure.text.format.NamedTextColor.WHITE)
                : t.plugin.core().message().chat().location(location);
        t.plugin.core().compat().platform().sendMessage(sender, lang.component(sender, "tower.list.entry", "name", t.plainName(sender, tower.type),
                "location", where, "details", describeDetails(sender, tower)));
    }

    private Component describeDetails(CommandSender viewer, Tower tower) {
        Lang lang = t.plugin.lang();
        Block core = t.loadedCore(tower.key);
        String state = core == null ? "tower.state.unloaded" : TowerType.detect(core) == tower.type ? "tower.state.active" : "tower.state.incomplete";
        return lang.component(viewer, "tower.list.details", "owner", t.ownerName(viewer, tower.owner()),
                "damage", tower.level(TowerUpgrade.DAMAGE), "range", tower.level(TowerUpgrade.RANGE),
                "speed", tower.level(TowerUpgrade.SPEED), "looting", tower.level(TowerUpgrade.LOOTING),
                "state", lang.component(viewer, state), "xp", tower.storedExperience());
    }

    /** Reichweite kurz nur dem berechtigten Betrachter als Partikelring anzeigen. */
    void showRange(Player player, Tower tower) {
        Block core = t.loadedCore(tower.key);
        if (core == null) return;
        double range = t.combatStats.get(tower.type).range(t.activeLevel(tower, TowerUpgrade.RANGE));
        Location center = core.getLocation().add(0.5D, 0.2D, 0.5D);
        BlockKey key = tower.key;
        RadiusPreviewManager previews = t.plugin.radiusPreviews();
        if (previews == null) return;
        previews.show(player, center, range,
                viewer -> viewer.hasPermission("blockintegrations.towers") && t.validTower(key)
                        && t.towers.get(key) == tower && t.mayUse(viewer, tower, false));
    }

    void openMenu(Player player, Tower tower) {
        Lang lang = t.plugin.lang();
        BlockKey key = tower.key;
        TowerCombatStats stats = t.combatStats.get(tower.type);
        String towerName = t.plainName(player, tower.type);
        List<DialogBody> body = new ArrayList<>();
        List<DialogButton> buttons = new ArrayList<>();
        body.add(DialogBody.plainMessage(lang.component(player, "tower.dialog.header", "name", towerName,
                "owner", t.ownerName(player, tower.owner()), "xp", tower.storedExperience())));
        body.add(DialogBody.plainMessage(lang.component(player, "tower.dialog.stats",
                "damage", t.oneDecimal(stats.damage(t.activeLevel(tower, TowerUpgrade.DAMAGE))),
                "range", t.oneDecimal(stats.range(t.activeLevel(tower, TowerUpgrade.RANGE))),
                "ticks", stats.cooldownTicks(t.activeLevel(tower, TowerUpgrade.SPEED)),
                "xp_rule", t.experienceRequiresPlayer
                        ? lang.component(player, "tower.dialog.xp-rule", "radius", (int) t.experiencePlayerRadius)
                        : Component.empty())));
        body.add(DialogBody.plainMessage(lang.component(player, "tower-controls.status",
                "profile", lang.plain(player, "tower-controls.profile." + tower.targetProfile.name().toLowerCase(Locale.ROOT)),
                "mode", lang.plain(player, "tower-controls.redstone." + tower.redstoneMode.name().toLowerCase(Locale.ROOT)),
                "x", key.x() + 3, "y", key.y(), "z", key.z())));
        if (t.mayManageControls(player, tower)) {
            buttons.add(new DialogButton(lang.component(player, "tower-controls.change-profile"), (p, response) -> {
                if (!t.mayManageControls(p, tower)) return;
                var values = TowerControls.TargetProfile.values();
                tower.targetProfile = values[(tower.targetProfile.ordinal() + 1) % values.length];
                t.queueSave(); t.openMenu(p, tower);
            }));
            buttons.add(new DialogButton(lang.component(player, "tower-controls.change-redstone"), (p, response) -> {
                if (!t.mayManageControls(p, tower)) return;
                var values = TowerControls.RedstoneMode.values();
                tower.redstoneMode = values[(tower.redstoneMode.ordinal() + 1) % values.length];
                t.queueSave(); t.openMenu(p, tower);
            }));
            buttons.add(new DialogButton(lang.component(player, "tower-controls.share"), (p, response) -> t.openSharing(p, tower)));
        }
        if (tower.type.upgradeable) {
            for (TowerUpgrade upgrade : TowerUpgrade.values()) {
                int shown = t.activeLevel(tower, upgrade);
                int maximum = t.maximumLevel(upgrade);
                int cost = shown >= maximum ? 0 : t.upgradeCost(upgrade, shown);
                String upgradeName = lang.plain(player, upgrade.nameKey());
                String effect = upgradeValue(player, upgrade, stats, shown);
                if (shown >= maximum) {
                    body.add(DialogBody.plainMessage(lang.component(player, "upgrade.line-max", "upgrade", upgradeName,
                            "level", shown, "max", maximum, "value", effect)));
                    continue;
                }
                String next = upgradeValue(player, upgrade, stats, shown + 1);
                body.add(DialogBody.plainMessage(lang.component(player, "upgrade.line", "upgrade", upgradeName,
                        "level", shown, "max", maximum, "value", effect, "next", next, "cost", cost)));
                buttons.add(new DialogButton(lang.component(player, "upgrade.button", "upgrade", upgradeName,
                        "next", next, "cost", cost),
                        (p, response) -> upgradeTower(p, key, upgrade, shown, cost)));
            }
        } else {
            body.add(DialogBody.plainMessage(lang.component(player, "tower.dialog.starter")));
        }
        buttons.add(new DialogButton(lang.component(player, "tower.dialog.loot"),
                (p, response) -> t.loot().openTowerLootFromDialog(p, key)));
        buttons.add(new DialogButton(lang.component(player, "tower.dialog.withdraw"),
                (p, response) -> t.loot().withdrawTowerExperience(p, key)));
        if (t.plugin.client() != null && t.plugin.getConfig().getBoolean("client.tower-markers", true))
            buttons.add(new DialogButton(lang.component(player, t.plugin.client().markersVisible(player) ? "markers-hide" : "markers-show"), (p, r) -> {
                t.plugin.client().toggleMarkers(p);
                t.openMenu(p, tower);
            }));
        t.plugin.addWebButton(buttons, player, "tower/" + key.webId());
        buttons.add(PortableMenuButtons.back(t.plugin.core(), t.plugin::openBlockGuideMenu));
        buttons.add(PortableMenuButtons.home(t.plugin.core()));
        t.plugin.core().dialogs().open(t.plugin.host(), player, new DialogRequest(
                lang.component(player, "tower.dialog.title", "name", towerName), body, List.of(), buttons,
                p -> p.isOnline() && p.hasPermission("blockintegrations.towers") && t.towers.get(key) == tower && t.validTower(key) && t.mayUse(p, tower, false),
                () -> {}, BlockIntegrations.CLOSE_LABEL, 3));
    }

    private void upgradeTower(Player player, BlockKey key, TowerUpgrade upgrade, int expectedLevel, int expectedCost) {
        Lang lang = t.plugin.lang();
        UpgradeResult result = t.applyUpgrade(player, key, upgrade, expectedLevel, expectedCost, true);
        Tower tower = t.towers.get(key);
        switch (result.outcome()) {
            case NO_PERMISSION -> lang.send(player, "tower.no-upgrade-permission");
            case GONE -> {
                player.closeInventory();
                lang.send(player, "tower.not-complete");
            }
            case NOT_UPGRADEABLE -> lang.send(player, "tower.starter-no-upgrades");
            case MAXED -> lang.send(player, "upgrade.maxed");
            case CHANGED -> {
                lang.send(player, "upgrade.offer-changed");
                if (tower != null) t.openMenu(player, tower);
            }
            case NEED_XP -> lang.send(player, "upgrade.need-xp", "cost", result.cost());
            case DONE -> {
                if (tower != null) t.openMenu(player, tower);
            }
            default -> { } // DENIED: mayUse already told the player
        }
    }

    /**
     * Checks and applies a tower upgrade: permission, access, complete structure (chunk loaded), max level, the offer
     * the player saw ({@code expectedLevel < 0} skips that check) and the XP cost. Used by the upgrade dialog and the web
     * page. On success the player gets the chat confirmation and the anvil sound.
     *
     * @param chat whether access denials are explained in chat (dialog) or only returned (web)
     */
    UpgradeResult applyUpgrade(Player player, BlockKey key, TowerUpgrade upgrade, int expectedLevel, int expectedCost,
            boolean chat) {
        Lang lang = t.plugin.lang();
        if (!player.hasPermission("blockintegrations.towers.upgrade")) return UpgradeResult.of(UpgradeResult.Outcome.NO_PERMISSION);
        if (t.store.readOnly()) {
            lang.send(player, "upgrade-storage");
            return UpgradeResult.of(UpgradeResult.Outcome.STORAGE);
        }
        Tower tower = t.towers.get(key);
        if (tower != null && !t.mayAccess(player, tower, TowerControls.Right.UPGRADE, chat)) return UpgradeResult.of(UpgradeResult.Outcome.DENIED);
        Block core = t.loadedCore(key);
        if (tower == null || core == null || TowerType.detect(core) != tower.type) {
            if (tower != null && core != null && core.getType() != tower.type.core) t.removeTower(key);
            return UpgradeResult.of(UpgradeResult.Outcome.GONE);
        }
        if (!tower.type.upgradeable) return UpgradeResult.of(UpgradeResult.Outcome.NOT_UPGRADEABLE);
        int current = tower.level(upgrade);
        if (current >= t.maximumLevel(upgrade)) return new UpgradeResult(UpgradeResult.Outcome.MAXED, current, 0);
        int cost = t.upgradeCost(upgrade, current);
        if (expectedLevel >= 0 && (current != expectedLevel || cost != expectedCost))
            return new UpgradeResult(UpgradeResult.Outcome.CHANGED, current, cost);
        if (!t.takeExperience(player, cost)) return new UpgradeResult(UpgradeResult.Outcome.NEED_XP, current, cost);
        tower.upgrade(upgrade);
        t.queueSave();
        t.plugin.structuresChanged(tower.owner());
        t.upgradeSound(player);
        lang.send(player, "upgrade.done", "upgrade", lang.plain(player, upgrade.nameKey()),
                "level", tower.level(upgrade), "cost", cost);
        return new UpgradeResult(UpgradeResult.Outcome.DONE, tower.level(upgrade), cost);
    }

    void upgradeSound(Player player) {
        player.playSound(player.getLocation(), Sound.BLOCK_ANVIL_USE, 0.7F, 1.35F);
    }

    void lootSound(Player player) {
        player.playSound(player.getLocation(), Sound.ENTITY_ITEM_PICKUP, 0.6F, 1.2F);
    }

    String upgradeValue(CommandSender viewer, TowerUpgrade upgrade, TowerCombatStats stats, int level) {
        return upgradeValue(t.plugin.lang().language(viewer), upgrade, stats, level);
    }

    String upgradeValue(String language, TowerUpgrade upgrade, TowerCombatStats stats, int level) {
        Lang lang = t.plugin.lang();
        return switch (upgrade) {
            case DAMAGE -> lang.plain(language, "tower.value.damage", "value", t.oneDecimal(stats.damage(level)));
            case RANGE -> lang.plain(language, "tower.value.range", "value", t.oneDecimal(stats.range(level)));
            case SPEED -> lang.plain(language, "tower.value.speed", "ticks", stats.cooldownTicks(level));
            case LOOTING -> level <= 0
                    ? lang.plain(language, "tower.value.looting-none") : lang.plain(language, "tower.value.looting", "level", level);
        };
    }
}
