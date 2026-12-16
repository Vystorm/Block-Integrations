package local.blockintegrations;

import org.bukkit.plugin.java.JavaPlugin;

/** Bukkit entry point. Checks the Core version and starts the Core-backed implementation. */
public final class BlocksPlugin extends JavaPlugin {
    static final String MIN_CORE_VERSION = "0.88.0";
    private BlockIntegrations full;

    /** Returns the Core-backed implementation, or null before it started or after shutdown. */
    public Object fullPlugin() {
        return full;
    }

    /** Main-thread soft hook for rune enchanting. Zero for vanilla tables, disabled upgrades or before startup. */
    public int enchantingTableTier(org.bukkit.block.Block table) {
        return full == null ? 0 : full.enchantingTableTier(table);
    }

    @Override public void onEnable() {
        if (!Vystorm.vystorm_core.CoreApi.atLeast(MIN_CORE_VERSION)) {
            getLogger().severe("Vystorm Core " + MIN_CORE_VERSION + " or newer is required; please update Core first. Plugin disabled.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        full = new BlockIntegrations(this);
        full.onEnable();
    }


    @Override public void onDisable() {
        if (full != null) {
            full.onDisable();
            full = null;
        }
    }
}
