package local.blockintegrations;

import static local.blockintegrations.BlockIntegrations.flags;

import java.util.ArrayList;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.Block;
import Vystorm.vystorm_core.lang.Lang;

/** Web page data of {@link ComboManager}: machine views and the guide as JSON. Any thread that may read machine state. */
final class ComboWeb {
    private final ComboManager m;

    ComboWeb(ComboManager m) { this.m = m; }

    com.google.gson.JsonObject webView(Combo combo, String language) {
        Lang lang = m.plugin.lang();
        Block control = m.loadedControl(combo.key);
        boolean slimeField = combo.type == ComboType.LAUNCHER && control != null && SlimeFieldStructure.complete(control);
        com.google.gson.JsonObject json = WebJson.structure("combo", combo.key, combo.type.configKey,
                lang.plain(language, slimeField ? "combo.slime-field.name" : combo.type.nameKey()), WebJson.hex(combo.type.color));
        json.addProperty("state", m.state(combo));
        if (combo.owner() != null) {
            String name = Bukkit.getOfflinePlayer(combo.owner()).getName();
            json.addProperty("owner", name == null ? combo.owner().toString().substring(0, 8) : name);
            json.addProperty("ownerId", combo.owner().toString());
        }
        com.google.gson.JsonArray upgrades = new com.google.gson.JsonArray();
        for (ComboUpgrade upgrade : ComboUpgrade.values()) {
            if (!combo.type.supports(upgrade)) continue;
            int top = m.maxLevel(combo.type, upgrade);
            if (top <= 0) continue;
            int level = Math.min(combo.level(upgrade), top);
            boolean maxed = level >= top;
            upgrades.add(WebJson.upgrade(upgrade.configKey, lang.plain(language, combo.type.upgradeNameKey(upgrade)), level, top,
                    m.upgradeValue(language, combo.type, upgrade, level),
                    maxed ? null : m.upgradeValue(language, combo.type, upgrade, level + 1),
                    maxed ? null : m.upgradeCost(combo.type, upgrade, level)));
        }
        json.add("upgrades", upgrades);
        if (combo.type == ComboType.HARVESTER && (m.storage.enabled() || m.storage.hasItems(combo.key))) {
            json.addProperty("storageUsed", m.storage.used(combo.key));
            json.addProperty("storageSlots", m.storage.sizeFor(combo.key));
        }
        if (combo.type == ComboType.VACUUM) json.addProperty("automatic", combo.automatic() && m.automation.on());
        return json;
    }

    /** Guide of all combos: layout, what they do and upgrade tables from the current settings. */
    com.google.gson.JsonObject webGuide(String language) {
        Lang lang = m.plugin.lang();
        com.google.gson.JsonObject guide = new com.google.gson.JsonObject();
        com.google.gson.JsonArray types = new com.google.gson.JsonArray();
        for (ComboType type : ComboType.values()) {
            com.google.gson.JsonObject json = new com.google.gson.JsonObject();
            json.addProperty("type", type.configKey);
            json.addProperty("name", lang.plain(language, type.nameKey()));
            json.addProperty("color", WebJson.hex(type.color));
            json.addProperty("description", lang.plain(language, "web.guide.combo." + type.configKey));
            json.addProperty("structure", lang.plain(language, "combo." + type.configKey + ".structure"));
            Material[] layout = type.layout();
            com.google.gson.JsonArray blocks = new com.google.gson.JsonArray();
            String[][] side = new String[layout.length][1];
            for (int i = 0; i < layout.length; i++) {
                String key = "b" + i;
                String name = CopperMaterials.isFullBuildingBlock(layout[i]) ? lang.plain(language, "tower.any-copper")
                        : ComboType.anyIce(layout[i]) ? lang.plain(language, "web.guide.any-ice") : TowerType.friendly(layout[i]);
                blocks.add(WebJson.block(key, layout[i], name));
                side[i][0] = key;
            }
            json.add("blocks", blocks);
            com.google.gson.JsonArray views = new com.google.gson.JsonArray();
            views.add(WebJson.view(lang.plain(language, "web.guide.view.side"), side));
            if (type == ComboType.LAUNCHER)
                views.add(WebJson.view(lang.plain(language, "web.guide.view.slime-field"),
                        new String[][] {{"b0", "b0", "b0"}, {"b0", "b0", "b0"}, {"b0", "b0", "b0"}}));
            json.add("views", views);
            com.google.gson.JsonArray upgrades = new com.google.gson.JsonArray();
            for (ComboUpgrade upgrade : ComboUpgrade.values()) {
                if (!type.supports(upgrade)) continue;
                int top = m.maxLevel(type, upgrade);
                if (top <= 0) continue;
                com.google.gson.JsonArray rows = new com.google.gson.JsonArray();
                for (int level = 0; level <= top; level++)
                    rows.add(WebJson.levelRow(level, m.upgradeValue(language, type, upgrade, level),
                            level >= top ? null : m.upgradeCost(type, upgrade, level)));
                upgrades.add(WebJson.upgradeTable(upgrade.configKey, lang.plain(language, type.upgradeNameKey(upgrade)), top, rows));
            }
            json.add("upgrades", upgrades);
            types.add(json);
        }
        guide.add("types", types);
        List<String> notes = new ArrayList<>();
        notes.add(lang.plain(language, "combo.guide.open"));
        notes.add(lang.plain(language, "combo.guide.paths", "max", m.maximumLevel));
        notes.add(lang.plain(language, "combo.slime-field.info"));
        notes.add(lang.plain(language, "combo.guide.float"));
        notes.add(lang.plain(language, "combo.guide.heal",
                "seconds", m.decimal(language, m.healDamageCooldownTicks / 20.0D), "distance", m.healMinimumDistance));
        if (m.warpPadsEnabled) notes.add(lang.plain(language, "combo.guide.warp"));
        if (m.xpCollectorsEnabled) notes.add(lang.plain(language, "combo.guide.xp"));
        if (m.harvesterEnabled && harvesterNote(language) != null) notes.add(harvesterNote(language));
        if (vacuumNote(language) != null) notes.add(vacuumNote(language));
        guide.add("notes", WebJson.strings(notes));
        return guide;
    }

    /** The note of the building guide that belongs to one combo type (2.48.0 picture guide), or null. */
    String guideNote(String language, ComboType type) {
        Lang lang = m.plugin.lang();
        return switch (type) {
            case LAUNCHER -> lang.plain(language, "combo.slime-field.info");
            case FLOAT_LAUNCHER -> lang.plain(language, "combo.guide.float");
            case HEAL -> lang.plain(language, "combo.guide.heal",
                    "seconds", m.decimal(language, m.healDamageCooldownTicks / 20.0D), "distance", m.healMinimumDistance);
            case WARP_PAD -> lang.plain(language, "combo.guide.warp");
            case XP_COLLECTOR -> lang.plain(language, "combo.guide.xp");
            case HARVESTER -> harvesterNote(language);
            case VACUUM -> vacuumNote(language);
            case CHUNK_LOADER, XP_BURNER, MEGA_TORCH -> m.fuelMachines.guideNote(language, type);
            case ITEM_LIFT, MOB_GRIPPER -> m.liftGripper.guideNote(language, type);
            default -> null;
        };
    }

    /** The harvester's storage with this server's size (2.49.0), or null while storage-slots is 0. */
    private String harvesterNote(String language) {
        return m.storage.enabled() ? m.plugin.lang().plain(language, "combo.guide.harvester-storage", "slots", m.storage.slots()) : null;
    }

    /** Automatic vacuums with this server's interval and limit (2.49.0), or null while switched off. */
    private String vacuumNote(String language) {
        if (!m.automation.on()) return null;
        return m.plugin.lang().plain(language, "combo.guide.vacuum-automatic", "seconds", m.decimal(language, m.automation.intervalTicks() / 20.0D),
                "max", m.automation.maxPerPlayer() <= 0 ? "∞" : Integer.toString(m.automation.maxPerPlayer()));
    }
}
