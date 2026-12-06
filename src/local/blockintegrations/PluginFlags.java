package local.blockintegrations;

import java.util.EnumMap;
import java.util.Locale;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import Vystorm.vystorm_core.region.AreaFlag;

interface PluginFlags {
    enum Key {
        COMBOS(true),
        SORTER(true),
        VACUUM(false),
        LAUNCHER(true),
        BOOSTER(true),
        FLOAT_LIFT(true),
        HEAL_BLOCK(false),
        HARVESTER(false),
        WARP_PADS(true),
        XP_COLLECTOR(false),
        CHUNK_LOADER(false),
        XP_BURNER(true),
        MEGA_TORCH(false),
        ITEM_LIFT(false),
        MOB_GRIPPER(false),
        TOWERS(false),
        TRAPS(false),
        FURNACE_UPGRADES(false),
        WORKSTATIONS(false),
        ANVILS(true),
        GRENADES(true);

        final boolean playerAction;

        Key(boolean playerAction) { this.playerAction = playerAction; }

        String id() { return name().toLowerCase(Locale.ROOT).replace('_', '-'); }
    }

    PluginFlags NONE = (key, player, at, tell) -> true;

    boolean check(Key key, Player player, Location at, boolean tell);

    default boolean allowed(Key key, Location at) { return check(key, null, at, false); }
    default boolean allowed(Key key, Player player, Location at) { return check(key, player, at, false); }
    default boolean tell(Key key, Player player, Location at) { return check(key, player, at, true); }

    default boolean allowed(Key key, BlockKey block) { return check(key, null, block, false); }
    default boolean tell(Key key, Player player, BlockKey block) { return check(key, player, block, true); }

    private boolean check(Key key, Player player, BlockKey block, boolean tell) {
        if (this == NONE) return true;
        World world = Bukkit.getWorld(block.worldId());
        return world != null && check(key, player, new Location(world, block.x(), block.y(), block.z()), tell);
    }

    static PluginFlags create(boolean supported, BlockIntegrations plugin) {
        return supported ? new Registered(plugin) : NONE;
    }

    final class Registered implements PluginFlags {
        private final EnumMap<Key, AreaFlag> flags = new EnumMap<>(Key.class);

        Registered(BlockIntegrations plugin) {
            var registry = plugin.core().area().flags();
            for (Key key : Key.values()) {
                String label = "area-flag." + key.id();
                flags.put(key, registry.register(plugin.host(), key.id(), key.playerAction ? AreaFlag.Kind.PLAYER : AreaFlag.Kind.WORLD,
                        plugin.lang().ref(label), plugin.lang().ref(label + "-desc")));
            }
        }

        public boolean check(Key key, Player player, Location at, boolean tell) {
            AreaFlag flag = flags.get(key);
            if (player == null) return flag.allowed(at);
            return tell ? flag.allowedOrTell(player, at) : flag.allowed(player, at);
        }
    }
}
