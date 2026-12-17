package local.blockintegrations;

import static local.blockintegrations.BlockIntegrations.flags;

import Vystorm.vystorm_core.lang.Lang;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.bukkit.inventory.ItemStack;

/** Web page data of {@link TowerManager}: tower views and the guide as JSON. Any thread that may read tower state. */
final class TowerWeb {
    private final TowerManager tm;

    TowerWeb(TowerManager tm) { this.tm = tm; }

    /** The tower as the dialog shows it (values in {@code language}). */
    com.google.gson.JsonObject webView(Tower tower, String language) {
        Lang lang = tm.plugin.lang();
        TowerCombatStats stats = tm.combatStats.get(tower.type);
        com.google.gson.JsonObject json = WebJson.structure("tower", tower.key, tower.type.configKey,
                lang.plain(language, tower.type.nameKey()), WebJson.hex(tower.type.color));
        json.addProperty("state", tm.state(tower));
        json.addProperty("owner", tm.ownerName(language, tower.owner()));
        if (tower.owner() != null) json.addProperty("ownerId", tower.owner().toString());
        json.addProperty("xp", tower.storedExperience());
        json.addProperty("upgradeable", tower.type.upgradeable);
        json.addProperty("damage", tm.oneDecimal(stats.damage(tm.activeLevel(tower, TowerUpgrade.DAMAGE))));
        json.addProperty("range", tm.oneDecimal(stats.range(tm.activeLevel(tower, TowerUpgrade.RANGE))));
        json.addProperty("ticks", stats.cooldownTicks(tm.activeLevel(tower, TowerUpgrade.SPEED)));
        ItemStack[] loot = tm.loot().currentLoot(tower);
        int stacks = 0;
        for (ItemStack item : loot) if (item != null && !item.getType().isAir() && item.getAmount() > 0) stacks++;
        json.addProperty("lootStacks", stacks);
        json.addProperty("lootSlots", loot.length);
        com.google.gson.JsonArray upgrades = new com.google.gson.JsonArray();
        if (tower.type.upgradeable) {
            for (TowerUpgrade upgrade : TowerUpgrade.values()) {
                int level = tower.level(upgrade);
                int maximum = tm.maximumLevel(upgrade);
                boolean maxed = level >= maximum;
                upgrades.add(WebJson.upgrade(upgrade.configKey, lang.plain(language, upgrade.nameKey()), level, maximum,
                        tm.menus().upgradeValue(language, upgrade, stats, level),
                        maxed ? null : tm.menus().upgradeValue(language, upgrade, stats, level + 1),
                        maxed ? null : tm.upgradeCost(upgrade, level)));
            }
        }
        json.add("upgrades", upgrades);
        return json;
    }

    /** Building guide of all tower types: layout, what they do, base values and upgrade tables. */
    com.google.gson.JsonObject webGuide(String language) {
        Lang lang = tm.plugin.lang();
        com.google.gson.JsonObject guide = new com.google.gson.JsonObject();
        com.google.gson.JsonArray types = new com.google.gson.JsonArray();
        for (TowerType type : TowerType.values()) {
            TowerCombatStats stats = tm.combatStats.get(type);
            com.google.gson.JsonObject json = new com.google.gson.JsonObject();
            json.addProperty("type", type.configKey);
            json.addProperty("name", lang.plain(language, type.nameKey()));
            json.addProperty("color", WebJson.hex(type.color));
            json.addProperty("upgradeable", type.upgradeable);
            json.addProperty("style", lang.plain(language, "web.guide.tower.style." + type.attackStyle.name().toLowerCase(Locale.ROOT)));
            json.addProperty("damage", tm.oneDecimal(stats.damage(0)));
            json.addProperty("range", tm.oneDecimal(stats.range(0)));
            json.addProperty("ticks", stats.cooldownTicks(0));
            com.google.gson.JsonArray blocks = new com.google.gson.JsonArray();
            blocks.add(WebJson.block("core", type.core, TowerType.friendly(type.core)));
            blocks.add(WebJson.block("pedestal", type.pedestal, TowerType.friendly(type.pedestal)));
            blocks.add(WebJson.block("foundation", type.foundation, type == TowerType.ARCHER
                    ? lang.plain(language, "tower.any-copper") : TowerType.friendly(type.foundation)));
            blocks.add(WebJson.block("ring", type.ring, TowerType.friendly(type.ring)));
            json.add("blocks", blocks);
            com.google.gson.JsonArray views = new com.google.gson.JsonArray();
            views.add(WebJson.view(lang.plain(language, "web.guide.view.side"), TowerViews.towerSideView()));
            views.add(WebJson.view(lang.plain(language, "web.guide.view.foundation"), TowerViews.towerFoundationView()));
            json.add("views", views);
            com.google.gson.JsonArray upgrades = new com.google.gson.JsonArray();
            if (type.upgradeable) {
                for (TowerUpgrade upgrade : TowerUpgrade.values()) {
                    int maximum = tm.maximumLevel(upgrade);
                    com.google.gson.JsonArray rows = new com.google.gson.JsonArray();
                    for (int level = 0; level <= maximum; level++)
                        rows.add(WebJson.levelRow(level, tm.menus().upgradeValue(language, upgrade, stats, level),
                                level >= maximum ? null : tm.upgradeCost(upgrade, level)));
                    upgrades.add(WebJson.upgradeTable(upgrade.configKey, lang.plain(language, upgrade.nameKey()), maximum, rows));
                }
            }
            json.add("upgrades", upgrades);
            types.add(json);
        }
        guide.add("types", types);
        List<String> notes = new ArrayList<>();
        notes.add(lang.plain(language, "tower.guide.intro"));
        notes.add(lang.plain(language, "tower.guide.ring"));
        notes.add(lang.plain(language, "tower.guide.levels", "max", tm.maximumUpgradeLevel, "looting", tm.maximumLevel(TowerUpgrade.LOOTING)));
        notes.add(lang.plain(language, "tower.guide.loot"));
        if (tm.experienceRequiresPlayer)
            notes.add(lang.plain(language, "web.guide.tower.xp-rule", "radius", (int) tm.experiencePlayerRadius));
        if (tm.maximumTowersPerPlayer > 0)
            notes.add(lang.plain(language, "web.guide.tower.limit", "max", tm.maximumTowersPerPlayer));
        guide.add("notes", WebJson.strings(notes));
        return guide;
    }

}
