package local.blockintegrations;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.Plugin;

final class LiteMode implements Listener {
    static final String NOTICE = "Running in Lite mode. Install Vystorm Core for menus, settings and more: https://www.spigotmc.org/resources/vystorm-core.139848/";
    private final Set<UUID> airborne = new HashSet<>();
    private final Map<UUID, Integer> lastLaunch = new HashMap<>();

    void enable(Plugin plugin) {
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        plugin.getLogger().info(NOTICE);
    }

    @EventHandler public void onJoin(PlayerJoinEvent event) {
        if (event.getPlayer().isOp()) event.getPlayer().sendMessage(NOTICE);
    }

    @EventHandler public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        airborne.remove(id);
        lastLaunch.remove(id);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        Player player = event.getPlayer();
        UUID id = player.getUniqueId();
        if (player.isOnGround()) {
            airborne.remove(id);
            return;
        }
        Location from = event.getFrom();
        if (!airborne.add(id) || event.getTo() == null || event.getTo().getY() <= from.getY() + 0.01
                || !player.hasPermission("blockintegrations.use")) return;
        int now = player.getTicksLived();
        Integer last = lastLaunch.get(id);
        if (last != null && now >= last && now - last < 20) return;
        if (SlimeFieldStructure.launcherAt(from) == null) return;
        lastLaunch.put(id, now);
        SlimeFieldStructure.launch(player, 1.70, 0.65, true);
    }
}
