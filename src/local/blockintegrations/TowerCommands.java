package local.blockintegrations;

import static local.blockintegrations.BlockIntegrations.flags;

import Vystorm.vystorm_core.lang.Lang;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import net.kyori.adventure.text.Component;

/** The tower command and chat guide of {@link TowerManager}. Server thread only. */
final class TowerCommands {
    private final TowerManager tm;

    TowerCommands(TowerManager tm) { this.tm = tm; }

    void sendTowerGuide(CommandSender sender) {
        tm.towerGuideLines(sender).forEach(line -> tm.plugin.core().compat().platform().sendMessage(sender, line));
    }

    List<Component> towerGuideLines(CommandSender viewer) {
        Lang lang = tm.plugin.lang();
        List<Component> lines = new ArrayList<>();
        lines.add(lang.component(viewer, "tower.guide.header"));
        lines.add(lang.component(viewer, "tower.guide.intro"));
        for (TowerType type : TowerType.values()) {
            lines.add(tm.structureLine(viewer, type));
            lines.add(GuideLegend.line(lang, viewer, GuideLegend.of(type)));
        }
        lines.add(lang.component(viewer, "tower.guide.levels", "max", tm.maximumUpgradeLevel,
                "looting", tm.maximumLevel(TowerUpgrade.LOOTING)));
        lines.add(lang.component(viewer, "tower.guide.loot"));
        lines.add(lang.component(viewer, "tower.guide.ring"));
        return lines;
    }

    /** Building instructions of one tower type (block names as Minecraft material names). */
    Component structureLine(CommandSender viewer, TowerType type) {
        Lang lang = tm.plugin.lang();
        Object foundation = type == TowerType.ARCHER
                ? lang.component(viewer, "tower.any-copper") : materialName(viewer, type.foundation);
        return lang.component(viewer, "tower.guide.structure", "name", tm.name(viewer, type),
                "core", materialName(viewer, type.core), "pedestal", materialName(viewer, type.pedestal),
                "foundation", foundation, "ring", materialName(viewer, type.ring),
                "upgrades", lang.component(viewer, type.upgradeable ? "tower.guide.upgradeable" : "tower.guide.starter"));
    }

    /** Players see Minecraft's own block names; the console keeps a readable fallback. */
    private static Component materialName(CommandSender viewer, Material material) {
        return viewer instanceof Player
                ? Component.translatable(material.getTranslationKey())
                : Component.text(TowerType.friendly(material));
    }

    /**
     * {@code /bi towers list [player]} – towers of a player (or all); {@code near} – towers within 48 blocks with owner,
     * levels and state; {@code remove} – remove the tower you are looking at (admin only).
     */
    boolean towerCommand(CommandSender sender, String[] args) {
        if (args.length < 2) return false;
        switch (args[1].toLowerCase(Locale.ROOT)) {
            case "list" -> {
                if (!sender.hasPermission("blockintegrations.admin") && !(sender instanceof Player)) {
                    tm.plugin.lang().send(sender, "general.no-permission");
                    return true;
                }
                UUID filter = null;
                if (args.length >= 3 && !args[2].equals("*")) {
                    if (!sender.hasPermission(BlockCommands.ADMIN)) {
                        tm.plugin.lang().send(sender, "qol.owner-permission");
                        return true;
                    }
                    // only players this server knows: no blocking name lookup at Mojang on the server thread
                    org.bukkit.OfflinePlayer owner = Bukkit.getPlayerExact(args[2]);
                    if (owner == null) owner = tm.plugin.core().compat().platform().getOfflinePlayerIfCached(args[2]);
                    if (owner == null) {
                        tm.plugin.lang().send(sender, "tower.list.unknown-player", "player", args[2]);
                        return true;
                    }
                    filter = owner.getUniqueId();
                } else if (!sender.hasPermission(BlockCommands.ADMIN) && sender instanceof Player p) filter = p.getUniqueId();
                UUID only = filter;
                var list = tm.towers.values().stream().filter(t -> only == null || only.equals(t.owner())).sorted(TowerManager.TOWER_ORDER).toList();
                tm.plugin.lang().send(sender, "tower.list.header", "count", list.size());
                ChatPage page = ChatPage.of(args.length > 3 ? Integer.parseInt(args[3]) : 1, list.size(), 30);
                list.subList(page.from(), page.to()).forEach(t -> tm.menus().sendDescription(sender, t));
                page.links(tm.plugin, sender, "/bi towers list " + (args.length >= 3 ? args[2] : "*"));
                return true;
            }
            case "near" -> {
                if (!(sender instanceof Player player)) {
                    tm.plugin.lang().send(sender, "general.players-only");
                    return true;
                }
                var near = nearbyTowers(tm.towers.values(), player.getLocation());
                ChatPage page = ChatPage.of(args.length > 2 ? Integer.parseInt(args[2]) : 1, near.size(), 30);
                tm.plugin.lang().send(sender, "tower.list.near-header", "count", near.size(), "shown", page.to() - page.from());
                near.subList(page.from(), page.to()).forEach(t -> tm.menus().sendDescription(sender, t));
                page.links(tm.plugin, sender, "/bi towers near");
                return true;
            }
            case "remove" -> {
                if (!sender.hasPermission("blockintegrations.admin") || !(sender instanceof Player player)) {
                    tm.plugin.lang().send(sender, "general.no-permission");
                    return true;
                }
                Block target = player.getTargetBlockExact(6);
                Tower tower = target == null ? null : tm.towers.get(BlockKey.of(target));
                if (tower == null) { tm.plugin.lang().send(sender, "tower.remove.look"); return true; }
                boolean drops = tm.dropLootWhenBroken;
                UUID owner = tower.owner();
                Component question = tm.plugin.lang().component(player, drops ? "qol.remove-drop" : "qol.remove-loss",
                        "owner", tm.ownerName(player, owner), "world", target.getWorld().getName(),
                        "x", tower.key.x(), "y", tower.key.y(), "z", tower.key.z());
                tm.plugin.confirm(player, "qol.remove-title", question, p -> p.isOnline() && p.hasPermission(BlockCommands.ADMIN)
                        && p.hasPermission(BlockCommands.USE) && p.hasPermission(BlockCommands.TOWERS)
                        && BlockIntegrations.enabled(tm.plugin, Feature.TOWERS) && tm.towers.get(tower.key) == tower
                        && java.util.Objects.equals(owner, tower.owner()) && drops == tm.dropLootWhenBroken
                        && TowerManager.near(p, tower.key) && tm.loadedCore(tower.key) != null,
                        p -> { tm.removeTower(tower.key); tm.plugin.lang().send(p, "tower.remove.done"); }, p -> {});
                return true;
            }
            default -> { return false; }
        }
    }

    int pageCount(CommandSender sender, String owner, boolean nearby) {
        int count;
        if (nearby && sender instanceof Player p) count = nearbyTowers(tm.towers.values(), p.getLocation()).size();
        else if (!sender.hasPermission(BlockCommands.ADMIN) && sender instanceof Player p) count = tm.towersOwnedBy(p.getUniqueId()).size();
        else if (owner == null || owner.equals("*")) count = tm.towers.size();
        else {
            UUID id = knownOwners().entrySet().stream().filter(entry -> owner.equalsIgnoreCase(entry.getValue()))
                    .map(Map.Entry::getKey).findFirst().orElse(null);
            count = id == null ? 0 : tm.towersOwnedBy(id).size();
        }
        return ChatPage.of(1, count, 30).total();
    }

    private Map<UUID, String> knownOwners() {
        Map<UUID, String> owners = new java.util.HashMap<>();
        tm.towers.values().stream().map(Tower::owner).filter(java.util.Objects::nonNull).distinct().forEach(id -> {
            String name = Bukkit.getOfflinePlayer(id).getName();
            if (name != null) owners.put(id, name);
        });
        return owners;
    }

    List<String> ownerNames() {
        var names = new java.util.TreeSet<String>(String.CASE_INSENSITIVE_ORDER);
        names.addAll(knownOwners().values());
        for (Player online : Bukkit.getOnlinePlayers()) names.add(online.getName());
        return List.copyOf(names);
    }

    /** Horizontal range matches the command's existing 48-block search; nearest entries are shown first. */
    static List<Tower> nearbyTowers(java.util.Collection<Tower> candidates, Location origin) {
        UUID world = origin.getWorld().getUID();
        java.util.function.ToDoubleFunction<Tower> distance = tower ->
                Math.hypot(tower.key.x() - origin.getX(), tower.key.z() - origin.getZ());
        return candidates.stream().filter(tower -> tower.key.worldId().equals(world) && distance.applyAsDouble(tower) <= 48)
                .sorted(java.util.Comparator.comparingDouble(distance).thenComparing(TowerManager.TOWER_ORDER)).toList();
    }
}
