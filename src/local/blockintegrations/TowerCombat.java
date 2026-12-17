package local.blockintegrations;

import static local.blockintegrations.BlockIntegrations.flags;

import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

/** Targeting and attacks of {@link TowerManager}: the attack task, target choice, line of sight and damage. Server thread only. */
final class TowerCombat {
    private final TowerManager t;

    TowerCombat(TowerManager t) { this.t = t; }

    void startAttackTask() {
        if (t.attackTask != null) {
            t.attackTask.cancel();
            t.attackTask = null;
        }
        if (t.enabled) {
            t.attackTask = t.tasks.timer(t.attackTaskPeriod, t.attackTaskPeriod, t::attackTick);
        }
    }

    /** Separate input at head +3 east, outside all existing tower patterns. Never loads a chunk. */
    boolean redstoneActive(Tower tower, Block core) {
        if (tower.redstoneMode == TowerControls.RedstoneMode.ALWAYS) return true;
        if (tower.redstoneMode == TowerControls.RedstoneMode.DISABLED) return false;
        int x = core.getX() + 3;
        if (!Places.readable(core.getWorld(), x >> 4, core.getZ() >> 4)) return false;
        Block input = core.getWorld().getBlockAt(x, core.getY(), core.getZ());
        return tower.redstoneMode.active(input.isBlockPowered() || input.isBlockIndirectlyPowered() || input.getBlockPower() > 0);
    }

    LivingEntity findTarget(Tower tower, Block core, double range) {
        Location source = core.getLocation().add(0.5D, 0.55D, 0.5D);
        double rangeSquared = range * range;
        java.util.Optional<String> towerCity = t.cityAt(core.getLocation());
        LivingEntity closest = null;
        double closestDistance = Double.MAX_VALUE;
        for (Entity entity : Places.nearby(Entity.class, source, range, range, range, null, () -> core.getWorld().getNearbyEntities(source, range, range, range))) {
            if (!(entity instanceof Enemy enemy) || enemy.isDead() || !enemy.isValid()) {
                continue;
            }
            double distance = enemy.getLocation().distanceSquared(source);
            if (distance > rangeSquared || distance >= closestDistance || !tower.targetProfile.includes(enemy.getType()) || !targetable(enemy, towerCity)) continue;
            if (t.lineOfSight && !visible(source, enemy)) continue;
            closest = enemy;
            closestDistance = distance;
        }
        return closest;
    }

    static boolean directorMob(org.bukkit.entity.Entity entity) {
        var data = entity.getPersistentDataContainer();
        return data.getKeys().contains(TowerManager.DIRECTOR_MOB) || data.getKeys().contains(TowerManager.DIRECTOR_SLOT);
    }

    private boolean targetable(LivingEntity enemy, java.util.Optional<String> towerCity) {
        if (enemy instanceof org.bukkit.entity.Tameable pet && pet.isTamed()) return false;
        if (t.ignoreNamedMobs && t.plugin.core().compat().platform().customName(enemy) != null && !directorMob(enemy)) return false;
        if (enemy instanceof org.bukkit.entity.Enderman enderman && !BukkitFeatures.screaming(enderman) && enderman.getTarget() == null) return false;
        if (enemy instanceof org.bukkit.entity.PigZombie pig && !pig.isAngry()) return false;
        if (enemy instanceof org.bukkit.entity.Piglin piglin && piglin.getTarget() == null) return false;
        for (var region : t.plugin.core().area().regions().at(enemy.getLocation())) {
            switch (region.kind()) {
                case "arena", "arena-zone", "spawn", "safe", "market" -> { return false; }
                case "city" -> { if (!towerCity.equals(java.util.Optional.of(region.id()))) return false; }
                default -> { }
            }
        }
        return true;
    }

    /** Freie Sichtlinie vom Turmkopf zum Ziel (keine Schüsse durch Wände). */
    private static boolean visible(Location source, LivingEntity target) {
        Location eye = target.getEyeLocation();
        Vector direction = eye.toVector().subtract(source.toVector());
        double distance = direction.length();
        if (distance < 0.5D) return true;
        var hit = source.getWorld().rayTraceBlocks(source, direction.normalize(), distance,
                org.bukkit.FluidCollisionMode.NEVER, true);
        return hit == null || hit.getHitBlock() == null;
    }

    void attack(Tower tower, Block core, LivingEntity target, TowerCombatStats stats) {
        double damage = stats.damage(t.activeLevel(tower, TowerUpgrade.DAMAGE));
        Location source = core.getLocation().add(0.5D, 0.65D, 0.5D);
        Location targetLocation = target.getEyeLocation();
        World world = core.getWorld();
        t.effects.shot(tower.type, source, targetLocation);
        switch (tower.type.attackStyle) {
            case PRECISION -> {
                damageFromTower(tower, target, damage);
                t.plugin.machineSound("towers.play-sound", source, Sound.ENTITY_ARROW_SHOOT, 0.55F, 1.5F);
            }
            case AREA -> {
                t.plugin.machineSound("towers.play-sound", targetLocation, Sound.ENTITY_GENERIC_EXPLODE, 0.65F, 1.25F);
                damageFromTower(tower, target, damage);
                double radius = stats.areaRadius();
                double radiusSquared = radius * radius;
                for (Entity nearby : Places.nearby(Entity.class, targetLocation, radius, radius, radius, null,
                        () -> world.getNearbyEntities(targetLocation, radius, radius, radius))) {
                    if (nearby instanceof Enemy enemy && enemy != target
                            && enemy.isValid() && !enemy.isDead()
                            && tower.targetProfile.includes(enemy.getType())
                            && targetable(enemy, t.cityAt(core.getLocation()))
                            && enemy.getLocation().distanceSquared(targetLocation) <= radiusSquared) {
                        damageFromTower(tower, enemy, damage * 0.65D);
                    }
                }
            }
            case FIRE -> {
                damageFromTower(tower, target, damage);
                target.setFireTicks(Math.max(target.getFireTicks(), stats.fireTicks()));
                t.plugin.machineSound("towers.play-sound", source, Sound.ENTITY_BLAZE_SHOOT, 0.6F, 1.15F);
            }
        }
    }

    private void damageFromTower(Tower tower, LivingEntity target, double damage) {
        double before = target.getHealth() + target.getAbsorptionAmount();
        Location impact = target.getEyeLocation().clone();
        UUID targetId = target.getUniqueId();
        t.towerDamageCredits.put(targetId, new TowerManager.TowerDamageCredit(
                tower.key, t.towerTick + t.lootCreditDurationTicks));
        t.towerDamageInProgress.add(targetId);
        try {
            // Mehrere Türme und Flächenschaden sollen treffen, statt an den Unverwundbarkeits-Ticks zu verpuffen.
            target.setNoDamageTicks(0);
            target.damage(damage);
        } finally {
            t.towerDamageInProgress.remove(targetId);
        }
        if (target.getHealth() + target.getAbsorptionAmount() < before) t.effects.impact(tower.type, impact);
    }

    /** XP gibt es nur, wenn ein berechtigter Spieler in der Nähe ist (keine AFK-Farmen). */
    boolean eligiblePlayerNearby(Tower tower, Block core) {
        if (!t.experienceRequiresPlayer) return true;
        double radiusSquared = t.experiencePlayerRadius * t.experiencePlayerRadius;
        java.util.Optional<String> city = t.cityAt(core.getLocation());
        for (Player player : core.getWorld().getPlayers()) {
            if (player.getGameMode() == org.bukkit.GameMode.SPECTATOR) continue;
            if (player.getLocation().distanceSquared(core.getLocation()) > radiusSquared) continue;
            if (player.getUniqueId().equals(tower.owner()) || tower.owner() == null) return true;
            if (city.isPresent() && ChestAccess.cityMember(player.getUniqueId(), core.getLocation())) return true;
        }
        return false;
    }
}
