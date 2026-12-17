package local.blockintegrations;

import local.blockintegrations.PluginFlags.Key;
import static local.blockintegrations.BlockIntegrations.flags;

import Vystorm.vystorm_core.lang.Lang;
import Vystorm.vystorm_core.compat.dialog.DialogButton;
import Vystorm.vystorm_core.compat.dialog.DialogRequest;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.UUID;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.block.Furnace;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;
import Vystorm.vystorm_core.compat.dialog.DialogBody;
import net.kyori.adventure.text.Component;

/** Furnace menus of {@link FurnaceManager}: the furnace dialog, upgrades and taking out stored XP. Server thread only. */
final class FurnaceMenus {
    private final FurnaceManager fu;

    FurnaceMenus(FurnaceManager fu) { this.fu = fu; }

    /** Chat button: permissions, ownership and distance are checked on click. */
    void openFurnaceFromChat(Player player, BlockKey key) {
        Lang lang = fu.plugin.lang();
        if (!player.hasPermission("blockintegrations.furnaces")) {
            lang.send(player, "furnace.no-use");
            return;
        }
        Furnace furnace = fu.loadedFurnace(key);
        UUID owner = furnace == null ? null : fu.fixedOwner(furnace);
        if (owner == null) {
            lang.send(player, "furnace.gone");
            return;
        }
        if (!owner.equals(player.getUniqueId())
                && !player.hasPermission("blockintegrations.furnaces.manage-others")) {
            lang.send(player, "furnace.owned-by", "owner", fu.ownerName(player, owner));
            return;
        }
        if (!ChatLinks.near(fu.plugin, player, key, "chat.too-far.furnace")) return;
        fu.ensureSkillsOwner(furnace);
        fu.openMenu(player, furnace);
    }

    void openMenu(Player player, Furnace furnace) {
        Lang lang = fu.plugin.lang();
        BlockKey key = BlockKey.of(furnace.getBlock());
        UUID shownOwner = fu.fixedOwner(furnace);
        Material shownType = furnace.getType();
        String name = fu.furnaceName(player, furnace.getType());
        List<DialogBody> body = new ArrayList<>();
        List<DialogButton> buttons = new ArrayList<>();
        body.add(DialogBody.plainMessage(lang.component(player, "furnace.dialog.header", "name", name,
                "owner", fu.ownerName(player, fu.fixedOwner(furnace)))));
        FurnaceMetrics.Snapshot observed = fu.metrics.snapshot(key);
        body.add(DialogBody.plainMessage(lang.component(player, "furnace.metrics.observed",
                "seconds", 60, "smelts", observed.smeltCycles(), "fuel", observed.fuelItems(),
                "outputs", observed.outputItems(), "yield", observed.yieldBonusItems())));
        double queuedSkillXp = fu.queuedSkillExperience(shownOwner);
        if (queuedSkillXp > 0.0D)
            body.add(DialogBody.plainMessage(lang.component(player, "furnace.metrics.pending-skill",
                    "xp", fu.plugin.number(player, "%.2f", queuedSkillXp))));
        for (FurnaceUpgrade upgrade : FurnaceUpgrade.values()) {
            int shown = fu.level(furnace, upgrade);
            int maximum = fu.maximumLevel(upgrade);
            int cost = shown >= maximum ? 0 : fu.upgradeCost(upgrade, shown);
            String upgradeName = lang.plain(player, upgrade.nameKey());
            String effect = upgradeValue(player, upgrade, shown);
            if (shown >= maximum) {
                body.add(DialogBody.plainMessage(lang.component(player, "upgrade.line-max", "upgrade", upgradeName,
                        "level", shown, "max", maximum, "value", effect)));
                continue;
            }
            String next = upgradeValue(player, upgrade, shown + 1);
            if (upgrade == FurnaceUpgrade.SPEED) {
                double current = fu.stats.speedMultiplier(shown);
                double after = fu.stats.speedMultiplier(shown + 1);
                body.add(DialogBody.plainMessage(lang.component(player, "furnace.metrics.speed-preview",
                        "current", fu.plugin.number(player, "%.2f", current),
                        "next", fu.plugin.number(player, "%.2f", after))));
            } else if (upgrade == FurnaceUpgrade.YIELD) {
                body.add(DialogBody.plainMessage(lang.component(player, "furnace.metrics.yield-preview",
                        "current", fu.plugin.number(player, "%.1f %%", fu.stats.yieldChance(shown) * 100.0D),
                        "next", fu.plugin.number(player, "%.1f %%", fu.stats.yieldChance(shown + 1) * 100.0D))));
            }
            body.add(DialogBody.plainMessage(lang.component(player, "upgrade.line", "upgrade", upgradeName,
                    "level", shown, "max", maximum, "value", effect, "next", next, "cost", cost)));
            buttons.add(new DialogButton(lang.component(player, "upgrade.button", "upgrade", upgradeName,
                    "next", next, "cost", cost),
                    (p, response) -> upgradeFurnace(p, key, upgrade, shown, cost)));
        }
        if (BlockIntegrations.enabled(fu.plugin, Feature.BLUEPRINTS) && player.hasPermission("blockintegrations.furnaces.upgrade")) {
            EnumMap<FurnaceUpgrade, Integer> mine = fu.blueprintLevels(furnace);
            buttons.add(new DialogButton(lang.component(player, "blueprint.save"), lang.component(player, "blueprint.save-hover"),
                    (p, response) -> { p.getPersistentDataContainer().set(fu.blueprintKey(furnace.getType()), PersistentDataType.INTEGER_ARRAY, mine.values().stream().mapToInt(Integer::intValue).toArray()); lang.send(p, "blueprint.saved"); }));
            EnumMap<FurnaceUpgrade, Integer> print = fu.blueprint(player, furnace.getType());
            if (print != null) {
                List<FurnaceUpgrade> steps = MachineBlueprints.steps(print, mine);
                if (!steps.isEmpty()) {
                    long total = MachineBlueprints.cost(steps, mine, fu::upgradeCost);
                    buttons.add(new DialogButton(lang.component(player, "blueprint.apply", "steps", steps.size(), "cost", total),
                            lang.component(player, "blueprint.apply-hover"), (p, response) -> fu.applyBlueprint(p, key)));
                }
            }
        }
        String stored = fu.plugin.number(player, "%.2f", fu.storedExperience(furnace));
        buttons.add(new DialogButton(lang.component(player, "furnace.dialog.withdraw", "xp", stored),
                (p, response) -> withdrawFurnaceExperience(p, key)));
        if (player.getUniqueId().equals(shownOwner))
            buttons.add(new DialogButton(lang.component(player, "transfer-furnace"), (p, r) -> chooseRecipient(p, key)));
        fu.plugin.addWebButton(buttons, player, "furnace/" + key.webId());
        buttons.add(PortableMenuButtons.back(fu.plugin.core(), fu.plugin::openBlockGuideMenu));
        buttons.add(PortableMenuButtons.home(fu.plugin.core()));
        fu.plugin.core().dialogs().open(fu.plugin.host(), player, new DialogRequest(
                lang.component(player, "furnace.dialog.title", "name", name), body, List.of(), buttons,
                p -> p.isOnline() && p.hasPermission("blockintegrations.furnaces")
                        && fu.loadedFurnace(key) instanceof Furnace current && current.getType() == shownType
                        && java.util.Objects.equals(shownOwner, fu.fixedOwner(current)),
                () -> {}, BlockIntegrations.CLOSE_LABEL, 3));
    }

    private void upgradeFurnace(Player player, BlockKey key, FurnaceUpgrade upgrade, int expectedLevel, int expectedCost) {
        Lang lang = fu.plugin.lang();
        UpgradeResult result = fu.applyUpgrade(player, key, upgrade, expectedLevel, expectedCost);
        Furnace furnace = fu.loadedFurnace(key);
        switch (result.outcome()) {
            case NO_PERMISSION -> lang.send(player, "furnace.no-upgrade-permission");
            case GONE -> {
                player.closeInventory();
                lang.send(player, "furnace.gone");
            }
            case DENIED -> {
                player.closeInventory();
                lang.send(player, "furnace.owned-by", "owner", fu.ownerName(player, furnace == null ? null : fu.fixedOwner(furnace)));
            }
            case MAXED -> lang.send(player, "furnace.maxed");
            case CHANGED -> {
                lang.send(player, "upgrade.offer-changed");
                if (furnace != null) fu.openMenu(player, furnace);
            }
            case NEED_XP -> lang.send(player, "upgrade.need-xp", "cost", result.cost());
            case DONE -> {
                if (furnace != null) fu.openMenu(player, furnace);
            }
            default -> { }
        }
    }

    /**
     * Checks and applies a furnace upgrade: permission, loaded owned furnace, owner or
     * {@code blockintegrations.furnaces.manage-others}, max level, the offer the player saw ({@code expectedLevel < 0}
     * skips it) and the XP cost. Used by the upgrade dialog and the web page; on success the player gets the chat
     * confirmation and the anvil sound.
     */
    UpgradeResult applyUpgrade(Player player, BlockKey key, FurnaceUpgrade upgrade, int expectedLevel, int expectedCost) {
        return fu.applyUpgrade(player, key, upgrade, expectedLevel, expectedCost, true);
    }

    /** As above; {@code announce = false} skips the per-step chat line and sound (blueprints report once). */
    UpgradeResult applyUpgrade(Player player, BlockKey key, FurnaceUpgrade upgrade, int expectedLevel, int expectedCost, boolean announce) {
        Lang lang = fu.plugin.lang();
        if (!player.hasPermission("blockintegrations.furnaces.upgrade")) return UpgradeResult.of(UpgradeResult.Outcome.NO_PERMISSION);
        Furnace furnace = fu.loadedFurnace(key);
        if (furnace == null || fu.fixedOwner(furnace) == null) return UpgradeResult.of(UpgradeResult.Outcome.GONE);
        UUID owner = fu.fixedOwner(furnace);
        if (!owner.equals(player.getUniqueId())
                && !player.hasPermission("blockintegrations.furnaces.manage-others")) {
            return UpgradeResult.of(UpgradeResult.Outcome.DENIED);
        }
        if (!flags(fu.plugin).tell(Key.FURNACE_UPGRADES, player, furnace.getLocation())) return UpgradeResult.of(UpgradeResult.Outcome.AREA_DENIED);
        int current = fu.level(furnace, upgrade);
        if (current >= fu.maximumLevel(upgrade)) return new UpgradeResult(UpgradeResult.Outcome.MAXED, current, 0);
        int cost = fu.upgradeCost(upgrade, current);
        if (expectedLevel >= 0 && (current != expectedLevel || cost != expectedCost))
            return new UpgradeResult(UpgradeResult.Outcome.CHANGED, current, cost);
        if (!fu.takeExperience(player, cost)) return new UpgradeResult(UpgradeResult.Outcome.NEED_XP, current, cost);
        fu.setLevel(furnace, upgrade, current + 1);
        fu.ensureSkillsOwner(furnace);
        fu.listener().remember(furnace);
        if (announce) {
            player.playSound(player.getLocation(), Sound.BLOCK_ANVIL_USE, 0.7F, 1.35F);
            lang.send(player, "upgrade.done", "upgrade", lang.plain(player, upgrade.nameKey()),
                    "level", current + 1, "cost", cost);
        }
        return new UpgradeResult(UpgradeResult.Outcome.DONE, current + 1, cost);
    }

    private boolean mayTransfer(Player owner, BlockKey key) {
        Furnace current = fu.loadedFurnace(key);
        return fu.enabled && current != null && owner.isOnline() && owner.hasPermission("blockintegrations.furnaces")
                && owner.getUniqueId().equals(fu.fixedOwner(current)) && ChatLinks.near(fu.plugin, owner, key, "chat.too-far.furnace")
                && flags(fu.plugin).allowed(Key.FURNACE_UPGRADES, owner, current.getLocation());
    }

    private void chooseRecipient(Player owner, BlockKey key) {
        if (!mayTransfer(owner, key)) return;
        var lang = fu.plugin.lang();
        List<DialogButton> buttons = new ArrayList<>();
        for (Player recipient : fu.plugin.core().compat().platform().getNearbyPlayers(fu.loadedFurnace(key).getLocation(), 8)) {
            if (owner.equals(recipient) || !recipient.hasPermission("blockintegrations.furnaces")) continue;
            buttons.add(new DialogButton(Component.text(recipient.getName()), (p, r) ->
                    fu.plugin.confirm(p, "transfer-furnace", lang.component(p, "transfer-confirm", "name", recipient.getName()),
                            viewer -> mayTransfer(viewer, key) && recipient.isOnline() && recipient.hasPermission("blockintegrations.furnaces")
                                    && recipient.getWorld().equals(viewer.getWorld())
                                    && recipient.getLocation().distanceSquared(fu.loadedFurnace(key).getLocation()) <= 64,
                            viewer -> {
                                Furnace furnace = fu.loadedFurnace(key);
                                double stored = fu.storedExperience(furnace);
                                int payout = FurnaceStoredExperience.payablePoints(stored);
                                BukkitFeatures.clearRecipes(furnace);
                                furnace.getPersistentDataContainer().set(fu.experienceRemainderKey, PersistentDataType.DOUBLE,
                                        FurnaceStoredExperience.remainder(stored, payout));
                                fu.setFixedOwner(furnace, recipient.getUniqueId());
                                if (!furnace.update(false, false)) { lang.send(viewer, "furnace.withdraw-failed"); return; }
                                if (payout > 0) fu.plugin.core().player().giveExperience(viewer, payout);
                                fu.listener().remember(furnace);
                                lang.send(recipient, "furnace.claimed");
                                lang.send(viewer, "transfer-done", "name", recipient.getName(), "xp", payout);
                            }, viewer -> chooseRecipient(viewer, key))));
        }
        buttons.add(new DialogButton(lang.component(owner, "dashboard.back"), (p, r) -> {
            if (mayTransfer(p, key)) fu.openMenu(p, fu.loadedFurnace(key));
        }));
        fu.plugin.core().dialogs().open(fu.plugin.host(), owner, new DialogRequest(lang.component(owner, "transfer-furnace"),
                List.of(DialogBody.plainMessage(lang.component(owner, "transfer-nearby"))), List.of(), buttons, p -> mayTransfer(p, key), () -> {}));
    }

    private void withdrawFurnaceExperience(Player player, BlockKey key) {
        Lang lang = fu.plugin.lang();
        Furnace furnace = fu.loadedFurnace(key);
        if (furnace == null) {
            player.closeInventory();
            lang.send(player, "furnace.gone");
            return;
        }
        UUID owner = fu.fixedOwner(furnace);
        if (owner == null) {
            player.closeInventory();
            lang.send(player, "furnace.no-owner");
            return;
        }
        if (!owner.equals(player.getUniqueId())) {
            lang.send(player, "furnace.only-owner");
            return;
        }

        double stored = fu.storedExperience(furnace);
        int payout = FurnaceStoredExperience.payablePoints(stored);
        if (payout <= 0) {
            lang.send(player, "furnace.no-xp");
            return;
        }

        BukkitFeatures.clearRecipes(furnace);
        furnace.getPersistentDataContainer().set(fu.experienceRemainderKey,
                PersistentDataType.DOUBLE,
                FurnaceStoredExperience.remainder(stored, payout));
        fu.ensureSkillsOwner(furnace);
        if (!furnace.update(false, false)) {
            lang.send(player, "furnace.withdraw-failed");
            return;
        }
        fu.plugin.core().player().giveExperience(player, payout);
        fu.plugin.structuresChanged(owner);
        player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP,
                0.8F, 1.15F);
        lang.send(player, "furnace.withdrawn", "xp", payout, "name", fu.furnaceName(player, furnace.getType()));
        fu.openMenu(player, furnace);
    }

    String upgradeValue(CommandSender viewer, FurnaceUpgrade upgrade, int level) {
        return upgradeValue(fu.plugin.lang().language(viewer), upgrade, level);
    }

    String upgradeValue(String language, FurnaceUpgrade upgrade, int level) {
        Lang lang = fu.plugin.lang();
        return switch (upgrade) {
            case SPEED -> lang.plain(language, "furnace.value.speed", "value", fu.plugin.number(language, "%.1f", fu.stats.speedMultiplier(level)));
            case FUEL -> lang.plain(language, "furnace.value.fuel", "value", fu.plugin.number(language, "%.1f", fu.stats.fuelMultiplier(level)));
            case YIELD -> lang.plain(language, "furnace.value.yield", "value", fu.plugin.number(language, "%.1f %%", fu.stats.yieldChance(level) * 100.0D));
            case MULTISMELT -> lang.plain(language, "furnace.value.multismelt", "items", FurnaceMultiSmelt.itemsPerCycle(level));
            case XP_BOOST -> lang.plain(language, "furnace.value.xp-boost", "value", fu.plugin.number(language, "%.1f", FurnaceExperienceBoost.multiplier(
                    level, fu.xpBoostPerLevel)));
        };
    }
}
