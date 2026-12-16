package local.blockintegrations;

import Vystorm.vystorm_core._coreMethods.eventRegulator.EventStage;
import java.util.*;
import org.bukkit.*;
import org.bukkit.block.Beehive;
import org.bukkit.block.Block;
import org.bukkit.entity.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.persistence.PersistentDataType;

final class GuardBees {
    private final UtilityUpgradeManager manager;
    private final Set<BlockKey> hives = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final NamespacedKey guardedChunk;
    private final Map<Bee, LivingEntity> defending = new java.util.concurrent.ConcurrentHashMap<>();
    /** Patrol round in which each defending bee was last given its target (Folia stands bees down one round late). */
    private final Map<Bee, Long> assignedRound = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.atomic.AtomicLong round = new java.util.concurrent.atomic.AtomicLong();
    private final Places places;

    GuardBees(UtilityUpgradeManager manager) {
        this.manager = manager;
        guardedChunk = new NamespacedKey(manager.plugin.host(), "has-guard-hives");
        places = new Places(manager.tasks);
    }

    void remember(Block hive) {
        hive.getChunk().getPersistentDataContainer().set(guardedChunk, PersistentDataType.BYTE, (byte) 1);
        hives.add(BlockKey.of(hive));
    }

    private void load(Chunk chunk) {
        if (!chunk.getPersistentDataContainer().has(guardedChunk, PersistentDataType.BYTE)) return;
        for (var state : chunk.getTileEntities()) {
            if (state instanceof Beehive) hives.add(BlockKey.of(state.getBlock()));
        }
    }

    void start() {
        var plugin = manager.plugin;
        places.eachLoadedChunk(this::load);
        var stages = plugin.core().priority().stages();
        stages.handle(plugin.host(), ChunkLoadEvent.class, EventStage.OBSERVE, event -> load(event.getChunk()));
        stages.handle(plugin.host(), EntityDamageByEntityEvent.class, EventStage.PROTECT, this::sting);
        manager.tasks.timer(20, 20, this::patrol);
    }

    private int tier(Location hive) {
        if (hive == null || !Places.readable(hive.getWorld(), hive.getBlockX() >> 4, hive.getBlockZ() >> 4)) return 0;
        return manager.tier(hive.getBlock(), UtilityUpgrade.HIVE);
    }

    private boolean eligible(Location hive, Entity entity, int radius) {
        if (!(entity instanceof LivingEntity living) || !entity.isValid() || living.isDead() || radius == 0
                || !entity.getWorld().equals(hive.getWorld()) || entity.getLocation().distanceSquared(hive) > radius * radius) return false;
        if (entity instanceof Player player) {
            if (!manager.plugin.getConfig().getBoolean("guard-hives.target-players", false)
                    || player.getGameMode() != GameMode.SURVIVAL && player.getGameMode() != GameMode.ADVENTURE) return false;
        } else if (entity instanceof Tameable pet && pet.isTamed()) {
            if (!manager.plugin.getConfig().getBoolean("guard-hives.target-pets", false)) return false;
        } else if (!(entity instanceof Enemy)) return false;
        return manager.region(hive, entity.getLocation());
    }

    /**
     * Every second: each hive (on its chunk's thread) sends its bees at the nearest enemies; a bee that got no target
     * this round stands down. On Paper the hives run inline, so that is this very round; on Folia they run on their
     * regions' next tick, so a bee stands down when it got no target in the round before.
     */
    private void patrol() {
        long current = round.incrementAndGet();
        for (BlockKey key : List.copyOf(hives)) {
            World world = Bukkit.getWorld(key.worldId());
            if (world == null || !world.isChunkLoaded(key.chunkX(), key.chunkZ())) { hives.remove(key); continue; }
            if (!manager.plugin.on(Feature.HIVE)) continue;
            places.due(key, key, () -> {
                if (!world.isChunkLoaded(key.chunkX(), key.chunkZ())) return;
                Block block = world.getBlockAt(key.x(), key.y(), key.z());
                int tier = manager.tier(block, UtilityUpgrade.HIVE);
                if (tier == 0) { hives.remove(key); return; }
                defend(block, tier, current);
            });
        }
        long keep = Places.folia() ? current - 1 : current;
        for (var bee : List.copyOf(defending.keySet())) {
            if (assignedRound.getOrDefault(bee, Long.MIN_VALUE) >= keep) continue;
            places.entity(bee, () -> {
                if (assignedRound.getOrDefault(bee, Long.MIN_VALUE) < keep) standDown(bee, defending.get(bee));
            });
        }
    }

    void defend(Block block, int tier, Set<Bee> assigned) {
        long current = round.get();
        defend(block, tier, current);
        assignedRound.forEach((bee, at) -> { if (at == current) assigned.add(bee); });
    }

    private void defend(Block block, int tier, long current) {
        Location hive = block.getLocation();
        int radius = UtilityUpgrade.guardRadius(tier);
        List<Bee> guards = new ArrayList<>();
        List<LivingEntity> enemies = new ArrayList<>();
        for (Entity entity : Places.nearby(Entity.class, hive, radius, radius, radius, null, () -> block.getWorld().getNearbyEntities(hive, radius, radius, radius))) {
            if (entity instanceof Bee bee && hive.equals(bee.getHive()) && !bee.hasStung()
                    && bee.getLocation().distanceSquared(hive) <= radius * radius) guards.add(bee);
            else if (eligible(hive, entity, radius)) enemies.add((LivingEntity) entity);
        }
        if (enemies.isEmpty()) return;
        if (guards.size() < tier && block.getState() instanceof Beehive nest && nest.getEntityCount() > 0) {
            for (Bee resident : nest.releaseEntities()) {
                resident.setHive(hive);
                if (!resident.hasStung()) guards.add(resident);
            }
        }
        enemies.sort(Comparator.comparingDouble(e -> e.getLocation().distanceSquared(hive)));
        int count = 0;
        for (Bee bee : guards) {
            LivingEntity target = enemies.stream().filter(bee::hasLineOfSight).findFirst().orElse(null);
            if (target == null) continue;
            defending.put(bee, target);
            if (!target.equals(bee.getTarget())) bee.setTarget(target);
            bee.setAnger(40);
            assignedRound.put(bee, current);
            if (++count == tier) break;
        }
    }

    private void standDown(Bee bee, LivingEntity old) {
        if (bee.isValid() && old != null && old.equals(bee.getTarget())) {
            bee.setTarget(null);
            bee.setAnger(0);
        }
        defending.remove(bee);
        assignedRound.remove(bee);
    }

    void stop() { defending.forEach((bee, target) -> {
        if (bee.isValid() && target.equals(bee.getTarget())) { bee.setTarget(null); bee.setAnger(0); }
    }); }

    private void sting(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof Bee bee) || !defending.containsKey(bee)) return;
        Location hive = bee.getHive();
        // Folia: a hive on another region's thread cannot be read from here; its bee does not sting then.
        int radius = hive == null || Places.mine(hive) ? UtilityUpgrade.guardRadius(tier(hive)) : 0;
        if (!event.getEntity().equals(defending.get(bee)) || !eligible(hive, event.getEntity(), radius)) {
            event.setCancelled(true);
            return;
        }
        if (manager.plugin.on(Feature.GUARD_SURVIVAL)) manager.tasks.entity(bee, () -> {
            if (!event.isCancelled() && bee.isValid()) bee.setHasStung(false);
        });
    }
}
