package local.blockintegrations;

import Vystorm.vystorm_core._coreMethods.eventRegulator.ProtectionProbe;
import local.blockintegrations.PluginFlags.Key;
import static local.blockintegrations.BlockIntegrations.flags;

import Vystorm.vystorm_core.lang.Lang;

import Vystorm.vystorm_core._parsersDebuggerEtc.debugger.DebugMessages;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import net.kyori.adventure.text.Component;

/** Stage handlers of {@link TowerManager} (registered in its handleBlockEvents/handleSharedEvents): placing, breaking and clicking towers, protection against explosions, pistons and fluids, damage and death credit. Server thread only. */
final class TowerListener {
    private final TowerManager t;

    TowerListener(TowerManager t) { this.t = t; }

    void checkHeadPlacement(BlockPlaceEvent event) {
        if (!t.enabled || event instanceof ProtectionProbe || flags(t.plugin) == PluginFlags.NONE) return;
        Block head = event.getBlockPlaced();
        if (!TowerType.isCore(head.getType())) return;
        var portable = t.plugin.portableBlocks().read(event.getItemInHand());
        if ((portable != null && portable.kind().equals("tower") || TowerType.detect(head) != null)
                && !flags(t.plugin).tell(Key.TOWERS, event.getPlayer(), head.getLocation())) event.setCancelled(true);
    }

    /** Stage OBSERVE, registered in {@link #handleBlockEvents}. */
    public void onBlockPlace(BlockPlaceEvent event) {
        if (event instanceof ProtectionProbe) return; // test placement, nothing was placed
        if (!t.enabled || event.isCancelled() || !event.canBuild()) return;
        ItemStack item = event.getItemInHand().clone();
        int before = t.towers.size();
        BlockKey placedKey = BlockKey.of(event.getBlockPlaced());
        if (TowerType.isCore(event.getBlockPlaced().getType()))
            t.recentPlacers.put(placedKey, event.getPlayer().getUniqueId());
        Tower previous = t.towers.get(placedKey);
        Tower restored = restorePortable(event.getBlockPlaced(), item);
        Location placedAt = event.getBlockPlaced().getLocation();
        t.tasks.region(placedAt, () -> {
            if (event.isCancelled() || !event.canBuild()) {
                if (restored != null && t.towers.remove(placedKey, restored)) {
                    if (previous != null) t.towers.put(placedKey, previous);
                    t.queueSave();
                }
                return;
            }
            t.scheduleScanAround(event.getBlockPlaced());
            t.tasks.region(placedAt, () -> {
                t.recentPlacers.remove(placedKey);
                if (restored != null) reviewSharing(event.getPlayer(), restored, item);
                if (t.towers.size() > before) {
                    Tower built = t.towers.get(placedKey);
                    Player builder = event.getPlayer();
                    Lang lang = t.plugin.lang();
                    Component message = lang.component(builder, "tower.built");
                    t.plugin.core().compat().platform().sendMessage(builder, built == null ? message : message.append(t.plugin.core().message().chat().button(
                            lang.plain(builder, "chat.upgrades"), lang.plain(builder, "tower.open-hover"),
                            p -> t.openTowerFromChat(p, placedKey))));
                }
            });
        });
    }

    /** Stage OBSERVE, registered in {@link #handleBlockEvents}. */
    public void onBlockBreak(BlockBreakEvent event) {
        if (!t.enabled || event.isCancelled()) return;
        BlockKey key = BlockKey.of(event.getBlock());
        Tower broken = t.towers.get(key);
        t.tasks.region(event.getBlock().getLocation(), () -> {
            if (event.isCancelled()) return;
            if (broken != null && t.towers.get(key) == broken) t.removeTower(key);
            t.scheduleScanAround(event.getBlock());
        });
    }

    private void reviewSharing(Player player, Tower tower, ItemStack item) {
        if (!player.getUniqueId().toString().equals(t.plugin.portableBlocks().setting(item, "sharing_owner"))
                || !player.getUniqueId().equals(tower.owner()) || t.towers.get(tower.key) != tower) return;
        String json = t.plugin.portableBlocks().setting(item, "tower_grants");
        if (json == null || json.length() > 4096) return;
        TowerControls saved = new TowerControls();
        try {
            var object = com.google.gson.JsonParser.parseString(json).getAsJsonObject();
            Map<String, Integer> grants = new HashMap<>();
            object.entrySet().forEach(entry -> grants.put(entry.getKey(), entry.getValue().getAsInt()));
            saved.load(grants);
        } catch (RuntimeException invalid) { return; }
        if (saved.snapshot().isEmpty()) return;
        List<String> details = new ArrayList<>();
        for (String id : saved.snapshot().keySet()) {
            UUID member = UUID.fromString(id);
            List<String> rights = new ArrayList<>();
            for (var right : TowerControls.Right.values()) if (saved.allows(member, right))
                rights.add(t.plugin.lang().plain(player, "tower-controls.right." + right.name().toLowerCase(Locale.ROOT)));
            details.add(t.ownerName(player, member) + " (" + String.join(", ", rights) + ")");
        }
        t.plugin.confirm(player, "tower-controls.share", t.plugin.lang().component(player, "restore-sharing", "details", String.join(", ", details)),
                p -> t.mayManageControls(p, tower) && p.getUniqueId().equals(tower.owner()) && tower.controls.snapshot().isEmpty(),
                p -> { tower.controls.load(saved.snapshot()); t.queueSave(); }, p -> {});
    }

    private Tower restorePortable(Block core, ItemStack item) {
        PortableBlockData.State state = t.plugin.portableBlocks().read(item);
        if (state == null || !state.kind().equals("tower") || state.material() != core.getType()) return null;
        TowerType type = TowerType.byConfigKey(state.type());
        if (type == null || core.getType() != type.core) return null;
        BlockKey key = BlockKey.of(core);
        if (!flags(t.plugin).allowed(Key.TOWERS, core.getLocation())) return null;
        Map<String, Integer> levels = state.levels();
        Tower restored = new Tower(key, type, levels.getOrDefault("damage", 0),
                levels.getOrDefault("range", 0), levels.getOrDefault("speed", 0),
                levels.getOrDefault("looting", 0), 10, 0, new ItemStack[0]);
        restored.targetProfile = TowerControls.TargetProfile.load(t.plugin.portableBlocks().setting(item, "tower_target"));
        restored.redstoneMode = TowerControls.RedstoneMode.load(t.plugin.portableBlocks().setting(item, "tower_redstone"));
        restored.owner(t.recentPlacers.get(key));
        t.towers.put(key, restored);
        t.queueSave();
        t.plugin.structuresChanged(restored.owner());
        DebugMessages.low("[TowerManager] Moved tower restored: " + type.configKey);
        return restored;
    }

    /** Stage ACT, registered in handleSharedEvents. */
    public void onTowerInteract(PlayerInteractEvent event) {
        if (VanillaClicks.leaveToVanilla(event)) return; // sneak + item in hand: vanilla places/uses it (2.47.0)
        if (!t.enabled || event.getHand() != EquipmentSlot.HAND || !event.getPlayer().isSneaking()
                || event.getAction() != org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK
                || event.getClickedBlock() == null
                || !TowerType.isCore(event.getClickedBlock().getType())) {
            return;
        }
        Player player = event.getPlayer();
        if (!player.hasPermission("blockintegrations.towers")) {
            t.plugin.lang().send(player, "tower.no-use");
            return;
        }
        Block core = event.getClickedBlock();
        BlockKey key = BlockKey.of(core);
        Tower registered = t.towers.get(key);
        TowerType type = registered == null ? TowerType.byCore(core.getType()) : registered.type;
        if (type == null) return;
        if (registered != null && !t.canInspectIncomplete(player, registered, core)) {
            t.plugin.lang().send(player, "tower.owned-by", "owner", t.ownerName(player, registered.owner()));
            return;
        }
        if (registered == null && !MachineDiagnostics.hasTowerEvidence(type, core)) return;
        MachineDiagnostics.Report diagnostic = MachineDiagnostics.tower(type, core);
        if (diagnostic.state() == MachineDiagnostics.State.UNLOADED) {
            event.setCancelled(true);
            t.plugin.lang().send(player, "machine-diagnostic.unloaded", "machine",
                    t.plugin.lang().plain(player, type.nameKey()));
            return;
        }
        if (diagnostic.state() == MachineDiagnostics.State.INCOMPLETE) {
            event.setCancelled(true);
            t.sendMachineDiagnostic(player, type, diagnostic);
            return;
        }
        Tower tower = t.recognize(core, null);
        if (tower == null) return;
        event.setCancelled(true);
        if (!t.mayUse(player, tower, true)) return;
        t.showRange(player, tower);
        t.openMenu(player, tower);
    }

    /** Stage OBSERVE, registered in handleSharedEvents. */
    public void onEntityDamaged(EntityDamageEvent event) {
        UUID entityId = event.getEntity().getUniqueId();
        TowerManager.TowerDamageCredit credit = t.towerDamageCredits.get(entityId);
        if (credit == null || t.towerDamageInProgress.contains(entityId)) {
            return;
        }
        // Brennschaden gehört weiterhin zum Flammenturm. Jeder andere spätere
        // Schaden ersetzt dagegen sauber die bisherige Turm-Killzuordnung.
        Tower tower = t.towers.get(credit.towerKey());
        boolean flameTowerDamage = tower != null && tower.type == TowerType.FLAME
                && (event.getCause() == EntityDamageEvent.DamageCause.FIRE
                || event.getCause() == EntityDamageEvent.DamageCause.FIRE_TICK);
        if (!flameTowerDamage) {
            t.towerDamageCredits.remove(entityId);
        }
    }

    /**
     * Takes the drops and the experience of a tower kill into the tower. Deliberately still a Bukkit listener at
     * MONITOR and not a stage handler: it has to see what loot plugins add up to HIGHEST, and an OBSERVE handler must
     * not change the event.
     * Stage OBSERVE (MONITOR, also cancelled events), registered in {@link #handleSharedEvents}.
     */
    public void onEntityDeath(EntityDeathEvent event) {
        if (!t.enabled) {
            return;
        }
        TowerManager.TowerDamageCredit credit = t.towerDamageCredits.remove(event.getEntity().getUniqueId());
        if (credit == null || t.towerTick > credit.expiresAtTick()) {
            return;
        }
        Tower tower = t.towers.get(credit.towerKey());
        if (tower == null) {
            return;
        }

        var rejected = t.storeLoot(tower, event.getDrops(), true);
        event.getDrops().clear();
        event.getDrops().addAll(rejected);
        int experience = Math.max(0, event.getDroppedExp());
        if (experience == 0 && event.getEntity() instanceof Mob mob) {
            // Vanilla vergibt Mob-XP normalerweise nur bei Spielerkills. Türme
            // erhalten stattdessen die vom Server berechnete mögliche Belohnung.
            experience = Math.max(0, t.plugin.core().compat().gameplay().getPossibleExperienceReward(mob));
        }
        Block core = t.loadedCore(tower.key);
        boolean spawner = t.plugin.core().compat().gameplay().fromMobSpawner(event.getEntity()) && !t.experienceFromSpawners;
        if (spawner || core == null || !t.eligiblePlayerNearby(tower, core)) experience = 0;
        tower.addStoredExperience(experience);
        event.setDroppedExp(0);
        t.queueSave();
        t.plugin.structuresChanged(tower.owner());

        if (t.captureNearbyPluginDrops) {
            Location deathLocation = event.getEntity().getLocation().clone();
            t.tasks.region(deathLocation, () -> t.collectNearbyPluginDrops(credit.towerKey(), deathLocation));
        }
    }

    /** Stage PROTECT, registered in handleSharedEvents. */
    public void onEntityExplode(org.bukkit.event.entity.EntityExplodeEvent event) {
        if (t.enabled) event.blockList().removeIf(t::towerBlock);
    }

    /** Stage PROTECT, registered in handleSharedEvents. */
    public void onBlockExplode(org.bukkit.event.block.BlockExplodeEvent event) {
        if (t.enabled) event.blockList().removeIf(t::towerBlock);
    }

    /** Stage PROTECT, registered in handleSharedEvents. */
    public void onPistonExtend(org.bukkit.event.block.BlockPistonExtendEvent event) {
        if (t.enabled && event.getBlocks().stream().anyMatch(t::towerBlock)) event.setCancelled(true);
    }

    /** Stage PROTECT, registered in handleSharedEvents. */
    public void onPistonRetract(org.bukkit.event.block.BlockPistonRetractEvent event) {
        if (t.enabled && event.getBlocks().stream().anyMatch(t::towerBlock)) event.setCancelled(true);
    }

    /** Stage PROTECT, registered in handleSharedEvents. */
    public void onFluid(org.bukkit.event.block.BlockFromToEvent event) {
        if (t.enabled && t.towerBlock(event.getToBlock())) event.setCancelled(true);
    }

    /** Stage PROTECT, registered in {@link #handleBlockEvents}. */
    public void onBreakOthers(BlockBreakEvent event) {
        if (!t.enabled || !t.towerBlock(event.getBlock())) return;
        BlockKey key = BlockKey.of(event.getBlock());
        Tower own = t.towers.get(key);
        Tower tower = own;
        if (tower == null)
            for (Tower candidate : t.towers.values())
                if (candidate.key.worldId().equals(key.worldId()) && Math.abs(candidate.key.x() - key.x()) <= 1
                        && Math.abs(candidate.key.z() - key.z()) <= 1 && candidate.key.y() - key.y() >= 0
                        && candidate.key.y() - key.y() <= 2) { tower = candidate; break; }
        if (tower == null || tower.owner() == null) return;
        Player player = event.getPlayer();
        if (tower.owner().equals(player.getUniqueId()) || player.hasPermission("blockintegrations.admin")) return;
        // Stadtmitglieder dürfen – wie beim Nutzen – auch abbauen; CityClaim prüft ihr Baurecht selbst.
        if (t.cityAt(event.getBlock().getLocation()).isPresent()
                && ChestAccess.cityMember(player.getUniqueId(), event.getBlock().getLocation())) return;
        event.setCancelled(true);
        t.plugin.lang().send(player, "tower.owned-by", "owner", t.ownerName(player, tower.owner()));
    }
}
