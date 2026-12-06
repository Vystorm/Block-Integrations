package local.blockintegrations;

import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

public final class BlocksPlugin extends JavaPlugin {
    static final String MIN_CORE_VERSION = "0.65.0";
    private BlockIntegrations full;

    /** Returns the Core-backed implementation, or null in Lite mode or after shutdown. */
    public Object fullPlugin() {
        return full;
    }

    /** Main-thread soft hook for rune enchanting. Zero for vanilla tables, disabled upgrades or Lite mode. */
    public int enchantingTableTier(org.bukkit.block.Block table) {
        return full == null ? 0 : full.enchantingTableTier(table);
    }

    @Override public void onEnable() {
        Plugin core = getServer().getPluginManager().getPlugin("vystorm_core");
        if (core != null && core.isEnabled() && supports(core.getDescription().getVersion())) {
            full = new BlockIntegrations(this);
            full.onEnable();
        } else {
            new LiteMode().enable(this);
        }
    }

    static boolean supports(String version) {
        String release = version.split("[-+]", 2)[0];
        if (!release.matches("[0-9]+(\\.[0-9]+){1,2}")) return false;
        String[] parts = release.split("\\.");
        String[] minimum = MIN_CORE_VERSION.split("\\.");
        for (int i = 0; i < parts.length; i++) {
            int order = new java.math.BigInteger(parts[i]).compareTo(new java.math.BigInteger(minimum[i]));
            if (order != 0) return order > 0;
        }
        return true;
    }

    @Override public void onDisable() {
        if (full != null) {
            full.onDisable();
            full = null;
        }
    }
}
