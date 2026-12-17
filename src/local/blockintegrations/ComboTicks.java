package local.blockintegrations;

import local.blockintegrations.PluginFlags.Key;
import static local.blockintegrations.BlockIntegrations.flags;

import java.util.List;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;

/** Repeating machine tasks of {@link ComboManager}: the heal pulse, crop harvesters and XP collectors. Server thread only unless a method says otherwise. */
final class ComboTicks {
    private final ComboManager m;

    ComboTicks(ComboManager m) { this.m = m; }

    void startHealTask() {
        if (m.healTask != null) {
            m.healTask.cancel();
            m.healTask = null;
        }
        if (m.healEnabled) {
            m.healTask = m.tasks.timer(m.healTaskPeriodTicks, m.healTaskPeriodTicks, this::healPlayers);
        }
    }

    /** Each player on his own thread; heal blocks another thread owns are too far away to count there (Folia). */
    private void healPlayers() {
        m.tasks.eachPlayer(this::healPlayer);
    }

    private void healPlayer(Player player) {
        {
            if (player.isDead() || !player.hasPermission("blockintegrations.use")) {
                return;
            }
            Block control = findHealingAura(player);
            if (control == null) {
                return;
            }
            long currentTick = Places.tick(m.plugin);
            int cooldownLevel = m.level(control, ComboType.HEAL, ComboUpgrade.COOLDOWN);
            long damageCooldown = ComboScaling.cooldown(m.healDamageCooldownTicks,
                    cooldownLevel, m.cooldownReductionPerLevel, m.minimumCooldownTicks);
            Long damagedAt = m.lastDamageTick.get(player.getUniqueId());
            if (damagedAt != null && currentTick - damagedAt < damageCooldown) {
                return;
            }
            long pulseCooldown = ComboScaling.cooldown(m.healPulseCooldownTicks,
                    cooldownLevel, m.cooldownReductionPerLevel, m.minimumCooldownTicks);
            Long healedAt = m.lastHealTick.get(player.getUniqueId());
            if (healedAt != null && currentTick - healedAt < pulseCooldown) {
                return;
            }
            AttributeInstance maximumHealth = player.getAttribute(m.plugin.core().compat().server().attribute("max_health", "generic.max_health"));
            if (maximumHealth == null || player.getHealth() <= 0.0D
                    || player.getHealth() >= maximumHealth.getValue()) {
                return;
            }
            double amount = m.power(control, ComboType.HEAL, m.healAmount);
            player.setHealth(Math.min(maximumHealth.getValue(), player.getHealth() + amount));
            m.lastHealTick.put(player.getUniqueId(), currentTick);
            if (m.healParticles) {
                m.plugin.core().particle().spawn(Particle.HEART,
                        control.getLocation().add(0.5D, 1.15D, 0.5D),
                        3, 0.25D, 0.15D, 0.25D, 0.0D, null);
            }
            if (m.healSound) {
                player.playSound(player.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME,
                        0.45F, 1.55F);
            }
        }
    }

    Block findHealingAura(Player player) {
        Block closest = null;
        double closestDistanceSquared = Double.MAX_VALUE;
        for (Combo combo : List.copyOf(m.combos.values())) {
            if (combo.type != ComboType.HEAL
                    || !combo.key.worldId().equals(player.getWorld().getUID())) {
                continue;
            }
            Block control = m.loadedControl(combo.key);
            if (control == null || !ComboType.HEAL.matches(control)) {
                continue;
            }
            int radius = m.range(control, ComboType.HEAL, m.healAuraRadius);
            double distanceSquared = player.getLocation().distanceSquared(
                    control.getLocation().add(0.5D, 1.0D, 0.5D));
            if (distanceSquared <= (double) radius * radius
                    && distanceSquared < closestDistanceSquared && flags(m.plugin).allowed(Key.HEAL_BLOCK, control.getLocation())) {
                closest = control;
                closestDistanceSquared = distanceSquared;
            }
        }
        return closest;
    }

    Block completedHealControl(Block placed) {
        if (ComboType.HEAL.matches(placed)) {
            return placed;
        }
        Block above = placed.getRelative(0, 1, 0);
        return ComboType.HEAL.matches(above) ? above : null;
    }

    boolean hasNearbyHealBlock(Block control) {
        BlockKey currentKey = BlockKey.of(control);
        for (Combo combo : m.combos.values()) {
            if (combo.type != ComboType.HEAL || combo.key.equals(currentKey)
                    || !combo.key.worldId().equals(currentKey.worldId())) {
                continue;
            }
            if (ComboScaling.tooClose(currentKey.x(), currentKey.y(), currentKey.z(),
                    combo.key.x(), combo.key.y(), combo.key.z(), m.healMinimumDistance)) {
                return true;
            }
        }

        World world = control.getWorld();
        int minimumSquared = m.healMinimumDistance * m.healMinimumDistance;
        for (int x = -m.healMinimumDistance + 1; x < m.healMinimumDistance; x++) {
            for (int y = -m.healMinimumDistance + 1; y < m.healMinimumDistance; y++) {
                int blockY = control.getY() + y;
                if (blockY < world.getMinHeight() || blockY >= world.getMaxHeight()) {
                    continue;
                }
                for (int z = -m.healMinimumDistance + 1; z < m.healMinimumDistance; z++) {
                    int distanceSquared = x * x + y * y + z * z;
                    if (distanceSquared == 0 || distanceSquared >= minimumSquared) {
                        continue;
                    }
                    int blockX = control.getX() + x;
                    int blockZ = control.getZ() + z;
                    if (!Places.readable(world, blockX >> 4, blockZ >> 4)) {
                        continue;
                    }
                    if (ComboType.HEAL.matches(world.getBlockAt(blockX, blockY, blockZ))) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    void startHarvestTask() {
        if (m.harvestTask != null) {
            m.harvestTask.cancel();
            m.harvestTask = null;
        }
        if (m.drainTask != null) {
            m.drainTask.cancel();
            m.drainTask = null;
        }
        m.nextHarvest.clear();
        if (m.harvesterEnabled) {
            scheduleHarvest(40L);
            m.drainTask = m.tasks.timer(ComboManager.HOPPER_PERIOD_TICKS, ComboManager.HOPPER_PERIOD_TICKS, m.harvesterStore()::drainStorages);
        }
    }

    /** Composter harvesters: one pass per combo whenever its (upgradable) cooldown has passed. */
    private void scheduleHarvest(long delay) {
        m.harvestTask = m.tasks.later(delay, () -> scheduleHarvest(harvestCrops()));
    }

    /**
     * One pass: each harvester whose cooldown is over harvests on the thread of its chunk. On Paper that is inline and
     * the next pass comes when the earliest cooldown ends; on Folia the harvesters report their cooldowns a tick later,
     * so the pass runs at least once a second, as it always did at the latest.
     */
    long harvestCrops() {
        long now = Places.tick(m.plugin);
        java.util.concurrent.atomic.AtomicLong nextPass = new java.util.concurrent.atomic.AtomicLong(now + 20);
        for (Combo combo : List.copyOf(m.combos.values())) {
            if (combo.type != ComboType.HARVESTER) continue;
            Long due = m.nextHarvest.get(combo.key);
            if (due != null && now < due) { nextPass.accumulateAndGet(due, Math::min); continue; }
            m.places.due(combo.key, combo.key, () -> harvest(combo, now, nextPass));
        }
        m.nextHarvest.keySet().retainAll(m.combos.keySet());
        return nextPass.get() - now;
    }

    /** One harvester, on the thread of its chunk. */
    private void harvest(Combo combo, long now, java.util.concurrent.atomic.AtomicLong nextPass) {
        if (m.combos.get(combo.key) != combo) return;
        Block control = m.loadedControl(combo.key);
        // composter blown up or pushed away (no break event): forget the machine and drop its storage at once
        if (control != null && !ComboType.HARVESTER.isControl(control.getType())) {
            m.validCombo(combo.key);
            return;
        }
        if (combo.harvestProfile() == HarvestProfile.PAUSED) return;
        if (control == null || !ComboType.HARVESTER.matches(control)) return;
        if (!flags(m.plugin).allowed(Key.HARVESTER, control.getLocation())) return;
        long next = now + Math.max(1, m.cooldown(control, ComboType.HARVESTER, m.plugin.comboBaseCooldown(ComboType.HARVESTER)));
        m.nextHarvest.put(combo.key, next);
        nextPass.accumulateAndGet(next, Math::min);
        org.bukkit.inventory.Inventory own = m.storage.forHarvest(combo.key);
        int harvested = Harvester.run(m.plugin.core(), control, m.range(control, ComboType.HARVESTER, m.plugin.comboBaseRange(ComboType.HARVESTER)),
                m.plugin.harvestParticles(), m.plugin.harvestPauseWhenFull(), combo.harvestProfile(), Harvester.Particles.core(m.plugin), own);
        if (harvested > 0 && own != null) m.harvesterStore().queueStorageSave();
    }

    int xpCapacity(Combo combo) {
        return XpCollector.capacity(m.xpBaseCapacity, m.xpCapacityPerLevel, Math.min(m.maximumLevel, combo.level(ComboUpgrade.POWER)));
    }

    void startXpTask() {
        if (m.xpTask != null) {
            m.xpTask.cancel();
            m.xpTask = null;
        }
        if (m.xpCollectorsEnabled) m.xpTask = m.tasks.timer(30L, 10L, this::collectXp);
    }

    /** Every half second: each complete, loaded collector pulls the orbs around it. */
    void collectXp() {
        XpCollector.Particles effects = XpCollector.Particles.core(m.plugin, m.xpParticles);
        for (Combo combo : List.copyOf(m.combos.values())) {
            if (combo.type != ComboType.XP_COLLECTOR) continue;
            m.places.due(combo.key, combo.key, () -> {
                Block control = m.loadedControl(combo.key);
                if (control == null || !ComboType.XP_COLLECTOR.matches(control)) return;
                if (!flags(m.plugin).allowed(Key.XP_COLLECTOR, control.getLocation())) return;
                int before = combo.storedXp();
                int after = XpCollector.run(m.plugin.core(), control, m.range(control, ComboType.XP_COLLECTOR, m.plugin.comboBaseRange(ComboType.XP_COLLECTOR)),
                        before, xpCapacity(combo), m.xpPlayerSafeRadius, m.deathOrbs, effects);
                if (after != before) {
                    combo.storedXp(after);
                    queueXpSave();
                }
            });
        }
    }

    private void queueXpSave() {
        if (!m.plugin.isEnabled() || !m.xpSaveQueued.compareAndSet(false, true)) return;
        m.tasks.later(100L, () -> {
            m.xpSaveQueued.set(false);
            m.saveCombos();
        });
    }

    /** Menu button: one level (or everything) for the owner; checked again here on click. */
    void takeXp(Player player, BlockKey key, boolean all) {
        Combo combo = m.validCombo(key);
        if (combo == null || combo.type != ComboType.XP_COLLECTOR) {
            m.plugin.lang().send(player, "combo.incomplete");
            return;
        }
        if (!flags(m.plugin).tell(Key.XP_COLLECTOR, player, key)) return;
        if (!m.mayManage(player, combo)) {
            m.plugin.lang().send(player, "combo.xp-collector.owner-only");
            return;
        }
        if (!ChatLinks.near(m.plugin, player, key, "chat.too-far.combo")) return;
        int wanted = all ? combo.storedXp() : XpCollector.pointsToNextLevel(player.getExpToLevel(), player.getExp());
        int payout = Math.min(combo.storedXp(), wanted);
        if (payout <= 0) {
            m.plugin.lang().send(player, "combo.xp-collector.empty");
            return;
        }
        combo.storedXp(combo.storedXp() - payout);
        m.plugin.core().player().giveExperience(player, payout);
        m.queueSave();
        player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.5F, 1.4F);
        m.plugin.lang().send(player, "combo.xp-collector.taken", "points", payout, "left", combo.storedXp());
        m.openMenu(player, combo);
    }
}
