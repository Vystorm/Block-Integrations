package local.blockintegrations;

import local.blockintegrations.PluginFlags.Key;
import static local.blockintegrations.BlockIntegrations.flags;

import Vystorm.vystorm_core.lang.Lang;

import java.util.HashMap;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.block.Furnace;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

/** Upgrade levels of {@link FurnaceManager}: costs, blueprints and the levels a portable furnace carries. Server thread only. */
final class FurnaceUpgrades {
    private final FurnaceManager fu;

    FurnaceUpgrades(FurnaceManager fu) { this.fu = fu; }

    NamespacedKey blueprintKey(Material type) {
        return new NamespacedKey(fu.plugin.host(), "blueprint-" + type.name().toLowerCase(Locale.ROOT));
    }

    EnumMap<FurnaceUpgrade, Integer> blueprint(Player player, Material type) {
        int[] ranks = player.getPersistentDataContainer().get(fu.blueprintKey(type), PersistentDataType.INTEGER_ARRAY);
        if (ranks == null || ranks.length != FurnaceUpgrade.values().length) return null;
        var print = new EnumMap<FurnaceUpgrade, Integer>(FurnaceUpgrade.class);
        for (FurnaceUpgrade upgrade : FurnaceUpgrade.values()) print.put(upgrade, Math.clamp(ranks[upgrade.ordinal()], 0, upgrade.maximumLevel));
        return print;
    }

    EnumMap<FurnaceUpgrade, Integer> blueprintLevels(Furnace furnace) {
        EnumMap<FurnaceUpgrade, Integer> levels = new EnumMap<>(FurnaceUpgrade.class);
        for (FurnaceUpgrade upgrade : FurnaceUpgrade.values()) levels.put(upgrade, fu.level(furnace, upgrade));
        return levels;
    }

    /** Raises this furnace to the player's blueprint, one paid upgrade at a time; stops at the first refusal. */
    void applyBlueprint(Player player, BlockKey key) {
        fu.applyBlueprint(player, key, -1);
    }

    void applyBlueprint(Player player, BlockKey key, int approvedSteps) {
        Lang lang = fu.plugin.lang();
        if (!fu.enabled || !BlockIntegrations.enabled(fu.plugin, Feature.BLUEPRINTS) || !player.hasPermission("blockintegrations.furnaces.upgrade")) return;
        Furnace furnace = fu.loadedFurnace(key);
        var print = furnace == null ? null : fu.blueprint(player, furnace.getType());
        if (print == null || furnace == null) { lang.send(player, "furnace.gone"); return; }
        if (!flags(fu.plugin).tell(Key.FURNACE_UPGRADES, player, furnace.getLocation())) return;
        int done = 0; long spent = 0; UpgradeResult last = null;
        var current = fu.blueprintLevels(furnace);
        var steps = MachineBlueprints.steps(print, current);
        int balance = player.getGameMode() == org.bukkit.GameMode.CREATIVE ? Integer.MAX_VALUE : FuelMachines.playerPoints(player);
        int affordable = MachineBlueprints.affordable(steps, current, fu::upgradeCost, balance);
        if (approvedSteps < 0 && affordable < steps.size()) {
            if (affordable == 0) { lang.send(player, "upgrade.need-xp", "cost", fu.upgradeCost(steps.getFirst(), current.getOrDefault(steps.getFirst(), 0))); return; }
            var offeredSteps = steps.subList(0, affordable);
            long offeredCost = MachineBlueprints.cost(offeredSteps, current, fu::upgradeCost);
            fu.plugin.confirm(player, "blueprint-purchase", lang.component(player, "blueprint-partial", "count", affordable, "total", steps.size(), "cost", offeredCost),
                    p -> ChatLinks.near(fu.plugin, p, key, "chat.too-far.furnace"), p -> {
                        Furnace live = fu.loadedFurnace(key);
                        if (live == null || live.getType() != furnace.getType() || !print.equals(fu.blueprint(p, live.getType())) || !current.equals(fu.blueprintLevels(live))
                                || MachineBlueprints.cost(offeredSteps, current, fu::upgradeCost) != offeredCost
                                || p.getGameMode() != org.bukkit.GameMode.CREATIVE && FuelMachines.playerPoints(p) < offeredCost) {
                            lang.send(p, "upgrade.offer-changed");
                            return;
                        }
                        fu.applyBlueprint(p, key, affordable);
                    }, p -> {});
            return;
        }
        int limit = approvedSteps < 0 ? steps.size() : Math.min(approvedSteps, affordable);
        for (FurnaceUpgrade step : steps.subList(0, limit)) {
            last = fu.applyUpgrade(player, key, step, -1, 0, false);
            if (!last.done()) break;
            done++; spent += last.cost();
        }
        if (done > 0) player.playSound(player.getLocation(), Sound.BLOCK_ANVIL_USE, 0.7F, 1.35F);
        if (last == null || last.done()) lang.send(player, "blueprint.applied", "steps", done, "cost", spent);
        else if (last.outcome() == UpgradeResult.Outcome.NEED_XP) lang.send(player, "blueprint.partial", "steps", done, "cost", spent, "need", last.cost());
        else lang.send(player, "blueprint.stopped", "steps", done, "cost", spent);
        Furnace after = fu.loadedFurnace(key);
        if (after != null) fu.openMenu(player, after);
    }

    void setLevel(Furnace furnace, FurnaceUpgrade upgrade, int level) {
        PersistentDataContainer data = furnace.getPersistentDataContainer();
        data.set(fu.levelKeys.get(upgrade), PersistentDataType.INTEGER,
                Math.max(0, Math.min(fu.maximumLevel(upgrade), level)));
        furnace.update(true, false);
    }

    Map<String, Integer> portableLevels(Furnace furnace) {
        Map<String, Integer> levels = new HashMap<>();
        for (FurnaceUpgrade upgrade : FurnaceUpgrade.values()) {
            Integer stored = furnace.getPersistentDataContainer().get(fu.levelKeys.get(upgrade), PersistentDataType.INTEGER);
            levels.put(upgrade.configKey, Math.clamp(stored == null ? 0 : stored, 0, upgrade.maximumLevel));
        }
        return levels;
    }

    double portableRemainder(Furnace furnace) {
        Double remainder = furnace.getPersistentDataContainer().get(
                fu.experienceRemainderKey, PersistentDataType.DOUBLE);
        return remainder != null && Double.isFinite(remainder)
                ? Math.max(0.0D, remainder) : 0.0D;
    }

    int upgradeCost(FurnaceUpgrade upgrade, int currentLevel) {
        return FurnaceUpgradeCosts.at(fu.upgradeCosts.get(upgrade), currentLevel);
    }

    List<Integer> defaultCosts(FurnaceUpgrade upgrade) {
        return FurnaceUpgradeCosts.defaults(upgrade);
    }
}
