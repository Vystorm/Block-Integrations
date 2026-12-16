package local.blockintegrations;

import java.lang.reflect.Method;
import java.util.List;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.block.Chest;
import org.bukkit.entity.Player;
import org.bukkit.inventory.DoubleChestInventory;
import org.bukkit.inventory.Inventory;

/** Main-thread, read-only container checks for both halves of a target. No synthetic interaction events. */
final class ChestAccess {
    private ChestAccess() {}

    static boolean partnerLoaded(Chest chest) {
        if (!(chest.getBlockData() instanceof org.bukkit.block.data.type.Chest data)) return false;
        if (data.getType() == org.bukkit.block.data.type.Chest.Type.SINGLE) return true;
        var facing = data.getFacing();
        int direction = data.getType() == org.bukkit.block.data.type.Chest.Type.LEFT ? 1 : -1;
        int x = chest.getX() - direction * facing.getModZ(), z = chest.getZ() + direction * facing.getModX();
        return Places.readable(chest.getWorld(), x >> 4, z >> 4);
    }

    static boolean allowed(Player player, Inventory inventory) {
        return allowed(player.getUniqueId(), player.getWorld(), inventory);
    }

    /**
     * The same rules for a machine acting for {@code actor} in {@code world} without the player (automatic vacuum,
     * 2.49.0): both halves loaded, unlocked chests, and the city plugin lets the actor use containers there.
     */
    static boolean allowed(UUID actor, org.bukkit.World world, Inventory inventory) {
        List<Location> locations;
        if (inventory instanceof DoubleChestInventory pair) {
            Location left = pair.getLeftSide().getLocation(), right = pair.getRightSide().getLocation();
            if (left == null || right == null) return false;
            locations = List.of(left, right);
        } else {
            Location location = inventory.getLocation();
            if (location == null) return false;
            locations = List.of(location);
        }
        for (Location at : locations) {
            if (at.getWorld() == null || at.getWorld() != world
                    || !Places.readable(at.getWorld(), at.getBlockX() >> 4, at.getBlockZ() >> 4)) return false;
            if (!(at.getBlock().getState() instanceof Chest chest) || chest.isLocked()) return false;
            if (!cityAllows(actor, at)) return false;
        }
        return true;
    }

    static boolean cityMember(UUID actor, Location location) {
        try {
            for (Class<?> service : Bukkit.getServicesManager().getKnownServices()) {
                if (!service.getName().equals("at.esoren.stadtclaim.VystormCityApi")) continue;
                Object provider = Bukkit.getServicesManager().load(service);
                if (provider == null) return false;
                var city = (java.util.Optional<?>) service.getMethod("cityAt", Location.class).invoke(provider, location);
                if (city.isEmpty()) return false;
                Object id = city.get().getClass().getMethod("id").invoke(city.get());
                Object role = service.getMethod("role", UUID.class, UUID.class).invoke(provider, actor, id);
                return java.util.Set.of("OWNER", "ASSISTANT", "RESIDENT").contains(role);
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) { return false; }
        return false;
    }

    /** Optional CityClaim public service; unavailable or failed provider denies rather than bypassing its claims. */
    static boolean cityAllows(UUID actor, Location at) {
        var cityPlugin = Bukkit.getPluginManager().getPlugin("VystormCityClaim");
        if (cityPlugin == null) return true;
        if (!cityPlugin.isEnabled()) return false;
        try {
            for (Class<?> service : Bukkit.getServicesManager().getKnownServices()) {
                if (!service.getName().equals("at.esoren.stadtclaim.VystormCityApi")) continue;
                Object provider = Bukkit.getServicesManager().load(service);
                if (provider == null) return false;
                Method allowed = service.getMethod("allowed", UUID.class, Location.class, String.class);
                return Boolean.TRUE.equals(allowed.invoke(provider, actor, at, "CONTAINER"));
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) { return false; }
        return false;
    }
}
