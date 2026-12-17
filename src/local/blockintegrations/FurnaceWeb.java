package local.blockintegrations;

import static local.blockintegrations.BlockIntegrations.flags;

import Vystorm.vystorm_core.lang.Lang;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.Furnace;
import net.kyori.adventure.text.Component;

/** Web page data of {@link FurnaceManager}: furnace views and the guide as JSON. Server thread only. */
final class FurnaceWeb {
    private final FurnaceManager fu;

    FurnaceWeb(FurnaceManager fu) { this.fu = fu; }

    /**
     * The furnace as the dialog shows it: live from the block when its chunk is loaded (the index is corrected on the
     * way), else the last seen type and levels ({@code state = unloaded}). {@code null} when it turned out to be gone.
     */
    com.google.gson.JsonObject webView(BlockKey key, FurnaceIndex.Entry entry, String language) {
        Lang lang = fu.plugin.lang();
        org.bukkit.World world = Bukkit.getWorld(key.worldId());
        // Folia: the web request runs on the global thread, which may not read blocks; it shows the stored state.
        boolean loaded = world != null && world.isChunkLoaded(key.chunkX(), key.chunkZ()) && Places.mine(key);
        Furnace furnace = loaded ? fu.loadedFurnace(key) : null;
        if (loaded && (furnace == null || fu.fixedOwner(furnace) == null)) {
            fu.listener().forget(key);
            return null;
        }
        Material type = furnace != null ? furnace.getType() : entry.type();
        UUID owner = furnace != null ? fu.fixedOwner(furnace) : entry.owner();
        if (furnace != null && (!owner.equals(entry.owner()) || type != entry.type()
                || !entry.levels().equals(fu.portableLevels(furnace)))) fu.listener().remember(furnace);
        com.google.gson.JsonObject json = WebJson.structure("furnace", key, type.name().toLowerCase(Locale.ROOT),
                lang.plain(language, FurnaceManager.furnaceNameKey(type)), WebJson.color(type));
        json.addProperty("state", furnace != null ? "active" : "unloaded");
        json.addProperty("owner", fu.ownerName(language, owner));
        json.addProperty("ownerId", owner.toString());
        if (furnace != null) json.addProperty("xp", fu.plugin.number(language, "%.2f", fu.storedExperience(furnace)));
        com.google.gson.JsonArray upgrades = new com.google.gson.JsonArray();
        for (FurnaceUpgrade upgrade : FurnaceUpgrade.values()) {
            int maximum = fu.maximumLevel(upgrade);
            int level = furnace != null ? fu.level(furnace, upgrade)
                    : Math.max(0, Math.min(maximum, entry.levels().getOrDefault(upgrade.configKey, 0)));
            boolean maxed = level >= maximum;
            upgrades.add(WebJson.upgrade(upgrade.configKey, lang.plain(language, upgrade.nameKey()), level, maximum,
                    fu.menus().upgradeValue(language, upgrade, level), maxed ? null : fu.menus().upgradeValue(language, upgrade, level + 1),
                    maxed ? null : fu.upgradeCost(upgrade, level)));
        }
        json.add("upgrades", upgrades);
        return json;
    }

    /** Guide: supported furnaces, what they do and the upgrade tables. */
    com.google.gson.JsonObject webGuide(String language) {
        Lang lang = fu.plugin.lang();
        com.google.gson.JsonObject guide = new com.google.gson.JsonObject();
        com.google.gson.JsonArray blocks = new com.google.gson.JsonArray();
        for (Material type : new Material[] {Material.FURNACE, Material.BLAST_FURNACE, Material.SMOKER})
            blocks.add(WebJson.block(type.name().toLowerCase(Locale.ROOT), type, lang.plain(language, FurnaceManager.furnaceNameKey(type))));
        guide.add("blocks", blocks);
        com.google.gson.JsonArray upgrades = new com.google.gson.JsonArray();
        for (FurnaceUpgrade upgrade : FurnaceUpgrade.values()) {
            int maximum = fu.maximumLevel(upgrade);
            com.google.gson.JsonArray rows = new com.google.gson.JsonArray();
            for (int level = 0; level <= maximum; level++)
                rows.add(WebJson.levelRow(level, fu.menus().upgradeValue(language, upgrade, level), level >= maximum ? null : fu.upgradeCost(upgrade, level)));
            com.google.gson.JsonObject table = WebJson.upgradeTable(upgrade.configKey, lang.plain(language, upgrade.nameKey()), maximum, rows);
            table.addProperty("description", lang.plain(language, "web.guide.furnace." + upgrade.configKey));
            upgrades.add(table);
        }
        guide.add("upgrades", upgrades);
        List<String> notes = new ArrayList<>();
        for (Component line : lang.lines(language, "furnace.guide.intro")) notes.add(WebJson.plain(line));
        for (Component line : lang.lines(language, "furnace.guide.outro")) notes.add(WebJson.plain(line));
        if (!notes.isEmpty()) notes.removeFirst(); // header line ("Upgradable furnaces")
        guide.add("notes", WebJson.strings(notes));
        return guide;
    }
}
