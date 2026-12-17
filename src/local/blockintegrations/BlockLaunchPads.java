package local.blockintegrations;

import local.blockintegrations.PluginFlags.Key;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.Set;
import java.util.UUID;

/** Launch pads, ground boosters and float lifts of {@link BlockIntegrations}, driven by its player move handler. Server thread only. */
final class BlockLaunchPads {
    private final BlockIntegrations b;

    BlockLaunchPads(BlockIntegrations b) { this.b = b; }

    void tryLaunch(Player player, Location jumpFrom) {
        if (!player.hasPermission("blockintegrations.use")) return;

        Block slimeBlock = SlimeFieldStructure.launcherAt(jumpFrom);
        if (slimeBlock == null) return;

        UUID playerId = player.getUniqueId();
        long currentTick = Places.tick(b);
        long effectiveCooldown = b.comboManager == null ? b.launchCooldownTicks
                : b.comboManager.cooldown(slimeBlock, ComboType.LAUNCHER, b.launchCooldownTicks);
        Long previousTick = b.lastLaunchTick.get(playerId);
        if (previousTick != null && currentTick - previousTick < effectiveCooldown) return;
        if (!BlockIntegrations.flags(b).allowed(Key.LAUNCHER, player, slimeBlock.getLocation())) return;
        b.lastLaunchTick.put(playerId, currentTick);

        double effectiveVelocity = b.comboManager == null ? b.launchVelocity
                : b.comboManager.power(slimeBlock, ComboType.LAUNCHER, b.launchVelocity);
        SlimeFieldStructure.launch(player, effectiveVelocity, b.launchMinimumUpwardVelocity, b.launchSound);
    }

    void tryGroundBooster(PlayerMoveEvent event) {
        Player player = event.getPlayer();
        if (!player.isSprinting() || event.getTo() == null) return;

        Block iceBlock = findSupportingBlock(event.getTo(), BlockIntegrations.BOOSTER_ICE_BLOCKS);
        if (iceBlock == null || iceBlock.getRelative(0, -1, 0).getType() != Material.REDSTONE_BLOCK) return;
        if (!player.hasPermission("blockintegrations.use")) return;

        UUID playerId = player.getUniqueId();
        long currentTick = Places.tick(b);
        long effectiveCooldown = b.comboManager == null ? b.boosterCooldownTicks
                : b.comboManager.cooldown(iceBlock, ComboType.BOOSTER, b.boosterCooldownTicks);
        Long previousTick = b.lastBoosterTick.get(playerId);
        if (previousTick != null && currentTick - previousTick < effectiveCooldown) return;

        Vector movement = event.getTo().toVector().subtract(event.getFrom().toVector());
        movement.setY(0.0D);
        if (movement.lengthSquared() < 0.000001D) {
            movement = player.getLocation().getDirection();
            movement.setY(0.0D);
        }
        if (movement.lengthSquared() < 0.000001D) return;

        if (BlockIntegrations.flags(b) != PluginFlags.NONE) {
            BlockKey block = BlockKey.of(iceBlock);
            BlockIntegrations.BoosterCheck check = b.boosterChecks.get(playerId);
            if (check == null || !block.equals(check.block()) || currentTick - check.tick() >= 10) {
                check = new BlockIntegrations.BoosterCheck(block, currentTick, BlockIntegrations.flags(b).allowed(Key.BOOSTER, player, iceBlock.getLocation()));
                b.boosterChecks.put(playerId, check);
            }
            if (!check.allowed()) return;
        }
        b.lastBoosterTick.put(playerId, currentTick);
        double effectiveVelocity = b.comboManager == null ? b.boosterVelocity
                : b.comboManager.power(iceBlock, ComboType.BOOSTER, b.boosterVelocity);
        Vector boost = movement.normalize().multiply(effectiveVelocity);
        boost.setY(player.getVelocity().getY());
        player.setVelocity(boost);
        if (b.boosterSound)
            player.getWorld().playSound(player.getLocation(), Sound.ENTITY_FIREWORK_ROCKET_LAUNCH, 0.45F, 1.7F);
    }

    boolean tryFloatLaunch(Player player) {
        Block topBlock = findSupportingBlock(player.getLocation(), Material.WHITE_TERRACOTTA);
        if (topBlock == null || !FloatLauncherStructure.matches(topBlock)) return false;

        UUID playerId = player.getUniqueId();
        long currentTick = Places.tick(b);
        long effectiveCooldown = b.comboManager == null ? b.floatLaunchCooldownTicks
                : b.comboManager.cooldown(topBlock, ComboType.FLOAT_LAUNCHER,
                b.floatLaunchCooldownTicks);
        Long previousTick = b.lastFloatLaunchTick.get(playerId);
        if (previousTick != null && currentTick - previousTick < effectiveCooldown) return true;
        if (!BlockIntegrations.flags(b).allowed(Key.FLOAT_LIFT, player, topBlock.getLocation())) return false;
        b.lastFloatLaunchTick.put(playerId, currentTick);

        int effectiveDuration = b.comboManager == null ? b.floatEffectDurationTicks
                : b.comboManager.duration(topBlock, ComboType.FLOAT_LAUNCHER,
                b.floatEffectDurationTicks);
        double effectiveVelocity = b.comboManager == null ? b.floatLaunchVelocity
                : b.comboManager.power(topBlock, ComboType.FLOAT_LAUNCHER,
                b.floatLaunchVelocity);
        player.setFallDistance(0.0F);
        player.addPotionEffect(new PotionEffect(PotionEffectType.LEVITATION,
                effectiveDuration, b.floatEffectAmplifier, false, true, true), true);
        player.setVelocity(new Vector(0.0D, effectiveVelocity, 0.0D));
        if (b.floatLaunchSound) {
            player.getWorld().playSound(player.getLocation(),
                    Sound.ENTITY_FIREWORK_ROCKET_LAUNCH, 0.8F, 1.35F);
        }
        return true;
    }

    Block findPressurePlateAtFeet(Location location, Material material) {
        Block feet = location.getBlock();
        if (feet.getType() == material) return feet;

        Block justBelowFeet = location.clone().subtract(0.0, 0.125, 0.0).getBlock();
        if (justBelowFeet.getType() == material) return justBelowFeet;

        Block blockBelow = feet.getRelative(0, -1, 0);
        return blockBelow.getType() == material ? blockBelow : null;
    }

    private Block findSupportingBlock(Location location, Material material) {
        Block block = location.getBlock();
        for (int down = 0; down <= 2; down++) {
            Block candidate = block.getRelative(0, -down, 0);
            if (candidate.getType() == material) return candidate;
        }
        return null;
    }

    private Block findSupportingBlock(Location location, Set<Material> materials) {
        Block block = location.getBlock();
        for (int down = 0; down <= 2; down++) {
            Block candidate = block.getRelative(0, -down, 0);
            if (materials.contains(candidate.getType())) return candidate;
        }
        return null;
    }
}
