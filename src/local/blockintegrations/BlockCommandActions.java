package local.blockintegrations;

import net.kyori.adventure.text.Component;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Actions behind the /bi sub-commands of {@link BlockIntegrations} (the tree itself is in BlockCommands). Server thread only. */
final class BlockCommandActions {
    private final BlockIntegrations b;

    BlockCommandActions(BlockIntegrations b) { this.b = b; }

    /** {@code /bi} without arguments: players without admin rights get the guide menu, everyone else the status. */
    void rootCommand(CommandSender sender) {
        if (sender instanceof Player player && !player.hasPermission(BlockIntegrations.ADMIN_PERMISSION)) b.menuCommand(player);
        else b.statusCommand(sender);
    }

    void menuCommand(Player player) {
        if (b.off(player, Feature.MENU)) return;
        if (b.mayOpenGuide(player)) b.openBlockGuideMenu(player);
        else b.lang.send(player, "general.no-permission");
    }

    void webCommand(Player player, boolean guide) {
        if (b.off(player, Feature.WEB)) return;
        b.openWeb(player, guide ? "guide" : "");
    }

    void statusCommand(CommandSender sender) {
        if (!sender.hasPermission(BlockIntegrations.ADMIN_PERMISSION)) {
            b.lang.send(sender, "general.no-permission");
            return;
        }
        b.lang.send(sender, "status.line",
                "towers", b.towerManager == null ? 0 : b.towerManager.towerCount(),
                "attacks", b.towerManager == null ? 0 : b.towerManager.attacksFired(),
                "cycles", b.towerManager == null ? 0 : b.towerManager.attackCycles(),
                "tower_max", b.towerManager == null ? 0 : b.towerManager.maximumUpgradeLevel(),
                "furnace_max", b.furnaceManager == null ? 0 : b.furnaceManager.maximumLevel(),
                "combos", b.comboManager == null ? 0 : b.comboManager.comboCount(),
                "combo_max", b.comboManager == null ? 0 : b.comboManager.maximumLevel());
        // Until 2.44.1 the line above ended in a fixed "Sorter/vacuum/.../furnaces active", whatever the switches said.
        Feature.Switches current = b.switches;
        java.util.Set<Feature> switchedOff = current == null ? java.util.Set.of() : current.off();
        if (switchedOff.isEmpty()) b.lang.send(sender, "status.switches-on");
        else b.lang.send(sender, "status.switches-off", "features", switchedOff.stream()
                .map(feature -> b.lang.plain(sender, feature.label())).collect(java.util.stream.Collectors.joining(", ")));
        if (b.furnaceManager != null) b.lang.send(sender, "status.furnaces", "furnaces", b.furnaceManager.furnaceCount());
        if (b.comboManager != null) {
            VacuumAutomation automatic = b.comboManager.automation();
            b.lang.send(sender, "status.vacuum-auto", "active", automatic.activeCount(), "runs", automatic.runs(),
                    "moved", automatic.moved(), "deferred", automatic.deferred(),
                    "skipped", automatic.skippedNoPlayer() + automatic.skippedUnloaded(),
                    "average", automatic.averageMicros(), "max", automatic.maxMicros());
            b.lang.send(sender, "status.harvester-storage", "moves", b.comboManager.hopperMoves());
            b.core.compat().platform().sendMessage(sender, b.comboManager.fuelMachines().statusLine(sender)); // 2.51.0
        }
        if (sender instanceof Player) b.core.compat().platform().sendMessage(sender, b.lang.component(sender, "status.next")
                .append(b.core.message().chat().command(b.lang.plain(sender, "status.towers-button"),
                        b.lang.plain(sender, "status.towers-hover"), "/blockintegrations towers list"))
                .append(Component.space())
                .append(b.core.message().chat().button(b.lang.plain(sender, "status.settings-button"),
                        b.lang.plain(sender, "status.settings-hover"), p -> {
                    if (p.hasPermission(BlockIntegrations.ADMIN_PERMISSION)) b.openServerSettingsMenu(p);
                    else b.lang.send(p, "general.no-permission");
                })));
    }

    void trapsCommand(CommandSender sender) {
        if (b.off(sender, Feature.TRAPS)) return;
        b.lang.lines(sender, "trap.guide").forEach(line -> b.core.compat().platform().sendMessage(sender, line));
    }

    void myCombosCommand(Player player, int page) {
        if (b.off(player, Feature.BLOCKS)) return;
        if (b.comboManager != null) b.comboManager.sendOwnCombos(player, page);
    }

    void combosCommand(CommandSender sender) {
        if (b.off(sender, Feature.BLOCKS)) return;
        if (b.comboManager != null) b.comboManager.sendGuide(sender);
    }

    /** {@code args} as the old executor saw them: {@code towers [list [player]|near|remove]}. */
    void towersCommand(CommandSender sender, String[] args) {
        if (b.off(sender, Feature.TOWERS)) return;
        if (b.towerManager != null && !b.towerManager.towerCommand(sender, args)) b.towerManager.sendTowerGuide(sender);
    }

    /** {@code args}: {@code warppads [list|share PLAYER|unshare PLAYER]}. */
    void warpPadsCommand(Player player, String[] args) {
        if (b.off(player, Feature.WARP_PADS)) return;
        if (b.comboManager != null) b.comboManager.warpCommand(player, args);
    }

    void workstationsCommand(CommandSender sender) {
        if (!b.on(Feature.BREWING) && b.off(sender, Feature.CAMPFIRES)) return;
        b.lang.lines(sender, "workstation.guide").forEach(line -> b.core.compat().platform().sendMessage(sender, line));
    }

    void furnacesCommand(CommandSender sender) {
        if (b.off(sender, Feature.FURNACES)) return;
        if (b.furnaceManager != null) b.furnaceManager.sendGuide(sender);
    }

    void reloadCommand(CommandSender sender) {
        List<String> recovery = new ArrayList<>();
        String problem = b.reloadAll(recovery);
        if (problem != null) b.lang.send(sender, "config-error", "problem", problem);
        else {
            b.lang.send(sender, "general.reloaded");
            recovery.forEach(sender::sendMessage);
        }
    }
}
