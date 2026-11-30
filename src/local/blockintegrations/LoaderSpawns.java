package local.blockintegrations;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.function.Consumer;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;

/**
 * The chunk loader's player mode (2.51.0): the server spawns natural mobs only around real players, so a loader in
 * player mode runs its own small spawn pass over the chunks it holds. Each pass counts the hostile mobs in the held
 * area once; below the cap it tries a few random positions and spawns one mob of the dimension's list at a dark
 * spot with a solid floor and two free blocks, never within 24 blocks of a real player, inside a mega torch or in a
 * protected spawn/safe area. The spawn goes through the server with reason NATURAL (Paper), so other plugins, the mega
 * torch and protection see a normal natural spawn; Spigot has no such call and the spawn carries CUSTOM there.
 */
final class LoaderSpawns {
    /** Own default weights per dimension (not the vanilla biome tables; no biome-specific variants). */
    static final Map<String, Map<String, Integer>> DEFAULT_MOBS = defaults();

    private static Map<String, Map<String, Integer>> defaults() {
        Map<String, Map<String, Integer>> all = new LinkedHashMap<>();
        Map<String, Integer> normal = new LinkedHashMap<>();
        normal.put("zombie", 100);
        normal.put("skeleton", 100);
        normal.put("spider", 100);
        normal.put("creeper", 100);
        normal.put("enderman", 10);
        normal.put("witch", 5);
        all.put("normal", java.util.Collections.unmodifiableMap(normal));
        Map<String, Integer> nether = new LinkedHashMap<>();
        nether.put("zombified_piglin", 100);
        nether.put("magma_cube", 15);
        all.put("nether", java.util.Collections.unmodifiableMap(nether));
        all.put("the_end", Map.of("enderman", 100));
        return java.util.Collections.unmodifiableMap(all);
    }

    /** One weighted entry of a dimension's list. */
    record Weighted(EntityType type, int weight) {
    }

    private LoaderSpawns() {
    }

    /** Reads {@code chunk-loader.player-mode.mobs.<environment>}; unknown or non-living names are skipped. */
    static Map<World.Environment, List<Weighted>> read(ConfigurationSection section) {
        Map<World.Environment, List<Weighted>> out = new java.util.EnumMap<>(World.Environment.class);
        for (World.Environment environment : World.Environment.values()) {
            String key = environment.name().toLowerCase(Locale.ROOT);
            Map<String, Integer> defaults = DEFAULT_MOBS.get(key);
            ConfigurationSection own = section == null ? null : section.getConfigurationSection(key);
            Map<String, Integer> names = new LinkedHashMap<>();
            if (own != null && !own.getKeys(false).isEmpty()) for (String name : own.getKeys(false)) names.put(name, own.getInt(name, 0));
            else if (defaults != null) names.putAll(defaults);
            List<Weighted> list = new ArrayList<>();
            names.forEach((name, weight) -> {
                EntityType type = type(name);
                if (type != null && weight != null && weight > 0) list.add(new Weighted(type, weight));
            });
            out.put(environment, List.copyOf(list));
        }
        return out;
    }

    static EntityType type(String name) {
        if (name == null) return null;
        try {
            EntityType type = EntityType.valueOf(name.trim().toUpperCase(Locale.ROOT));
            Class<?> entityClass = type.getEntityClass();
            return entityClass != null && LivingEntity.class.isAssignableFrom(entityClass) ? type : null;
        } catch (IllegalArgumentException unknown) {
            return null;
        }
    }

    /** Weighted pick; {@code roll} in [0, total weight). Null for an empty list. */
    static EntityType pick(List<Weighted> list, int roll) {
        int total = 0;
        for (Weighted entry : list) total += entry.weight();
        if (total <= 0) return null;
        int at = Math.floorMod(roll, total);
        for (Weighted entry : list) {
            if (at < entry.weight()) return entry.type();
            at -= entry.weight();
        }
        return list.get(list.size() - 1).type();
    }

    /** Mobs the held area may hold: {@code perChunk} per held chunk, never more than {@code hardCap}. */
    static int cap(int heldChunks, int perChunk, int hardCap) {
        return Math.max(0, Math.min(hardCap, heldChunks * Math.max(0, perChunk)));
    }

    /** Dark enough as for a natural hostile spawn: no block light, total light at or below a random 0..7. */
    static boolean dark(int blockLight, int light, int roll) {
        return blockLight <= 0 && light <= Math.floorMod(roll, 8);
    }

    /**
     * A place for one mob at {@code (x, ?, z)}: from a random height at or below the surface, at most 8 blocks down,
     * the first air block over a solid floor with a second free block above. Null when none.
     */
    static Block spot(World world, int x, int z, Random random) {
        int top = world.getHighestBlockYAt(x, z) + 1;
        int min = world.getMinHeight() + 1;
        if (top <= min) return null;
        int y = min + random.nextInt(Math.max(1, top - min + 1));
        for (int down = 0; down < 8 && y - down > min; down++) {
            Block feet = world.getBlockAt(x, y - down, z);
            if (!free(feet)) continue;
            Block floor = feet.getRelative(0, -1, 0);
            if (!floor.getType().isSolid() || !floor.getType().isOccluding()) continue;
            if (!free(feet.getRelative(0, 1, 0))) return null;
            return feet;
        }
        return null;
    }

    private static boolean free(Block block) {
        return block.isPassable() && !block.isLiquid();
    }

    /** True when a real (non-spectator) player is within {@code distance} blocks: vanilla spawns no mob that close. */
    static boolean playerNear(World world, Location at, double distance) {
        double max = distance * distance;
        for (Player player : world.getPlayers()) {
            if (player.getGameMode() == org.bukkit.GameMode.SPECTATOR) continue;
            if (player.getLocation().distanceSquared(at) <= max) return true;
        }
        return false;
    }

    private static Method naturalSpawn;
    private static Object naturalReason;
    private static boolean looked;

    /**
     * Spawns with reason NATURAL where the server has {@code spawn(Location, Class, SpawnReason, Consumer)} (Paper), else
     * with the plain spawn call (Spigot: reason CUSTOM). Found by reflection, so Spigot never links the Paper method.
     */
    @SuppressWarnings("unchecked")
    static Entity spawn(World world, Location at, EntityType type, Consumer<Entity> prepare) {
        Class<? extends Entity> entityClass = type.getEntityClass();
        if (entityClass == null) return null;
        if (!looked) {
            looked = true;
            try {
                Class<?> reasons = Class.forName("org.bukkit.event.entity.CreatureSpawnEvent$SpawnReason");
                naturalReason = reasons.getField("NATURAL").get(null);
                naturalSpawn = World.class.getMethod("spawn", Location.class, Class.class, reasons, Consumer.class);
            } catch (ReflectiveOperationException | LinkageError none) {
                naturalSpawn = null;
            }
        }
        if (naturalSpawn != null) {
            try {
                return (Entity) naturalSpawn.invoke(world, at, entityClass, naturalReason, (Consumer<Entity>) prepare);
            } catch (ReflectiveOperationException failed) {
                // fall through to the plain call
            }
        }
        return world.spawn(at, (Class<Entity>) entityClass, prepare::accept);
    }
}
