package local.blockintegrations;

import static local.blockintegrations.BlockIntegrations.flags;

import java.util.List;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.entity.ExperienceOrb;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

/** Finding, validating and removing towers in loaded chunks for {@link TowerManager}. Server thread only. */
final class TowerScan {
    private final TowerManager tm;

    TowerScan(TowerManager tm) { this.tm = tm; }

    void scheduleScanAround(Block changedBlock) {
        UUID worldId = changedBlock.getWorld().getUID();
        int x = changedBlock.getX();
        int y = changedBlock.getY();
        int z = changedBlock.getZ();
        tm.tasks.region(changedBlock.getLocation(), () -> {
            World world = Bukkit.getWorld(worldId);
            if (world == null) {
                return;
            }
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    for (int dy = 0; dy <= 2; dy++) {
                        Block candidate = world.getBlockAt(x + dx, y + dy, z + dz);
                        if (TowerType.isCore(candidate.getType())) {
                            tm.recognize(candidate);
                        }
                    }
                }
            }
            validateNearby(worldId, x, y, z);
            notifyNearby(worldId, x, y, z);
        });
    }

    private void validateNearby(UUID worldId, int x, int y, int z) {
        for (Tower tower : List.copyOf(tm.towers.values())) {
            if (!tower.key.worldId().equals(worldId)
                    || Math.abs(tower.key.x() - x) > 1
                    || Math.abs(tower.key.y() - y) > 2
                    || Math.abs(tower.key.z() - z) > 1) {
                continue;
            }
            Block core = tm.loadedCore(tower.key);
            if (core != null && core.getType() != tower.type.core) {
                tm.removeTower(tower.key);
            }
        }
    }

    /** A block next to a tower changed: its owner's page may show a different state (active/incomplete). */
    private void notifyNearby(UUID worldId, int x, int y, int z) {
        for (Tower tower : tm.towers.values()) {
            if (tower.key.worldId().equals(worldId) && Math.abs(tower.key.x() - x) <= 1
                    && Math.abs(tower.key.y() - y) <= 2 && Math.abs(tower.key.z() - z) <= 1) {
                tm.plugin.structuresChanged(tower.owner());
            }
        }
    }

    void scanLoadedChunks() {
        if (!tm.enabled) {
            return;
        }
        tm.places.eachLoadedChunk(this::scanChunk);
    }

    void scanChunk(Chunk chunk) {
        for (BlockState state : chunk.getTileEntities()) {
            if (TowerType.isCore(state.getType())) {
                tm.recognize(state.getBlock());
            }
        }
    }

    /** {@code null} when not loaded, and on Folia also when another thread owns the chunk (it counts as unloaded there). */
    Block loadedCore(BlockKey key) {
        World world = Bukkit.getWorld(key.worldId());
        if (world == null || !world.isChunkLoaded(key.chunkX(), key.chunkZ()) || !Places.mine(key)) {
            return null;
        }
        return world.getBlockAt(key.x(), key.y(), key.z());
    }

    boolean validTower(BlockKey key) {
        Tower tower = tm.towers.get(key);
        Block core = tm.loadedCore(key);
        return tower != null && core != null && TowerType.detect(core) == tower.type;
    }

    void removeTower(BlockKey key) {
        Tower tower = tm.towers.remove(key);
        tm.lootFullNotices.remove(key);
        tm.rejectedLoot.remove(key);
        if (tower == null) {
            return;
        }
        tm.plugin.structuresChanged(tower.owner());
        Inventory loot = tm.lootInventories.remove(key);
        if (loot != null) {
            tower.setLootContents(loot.getContents());
            tm.plugin.core().gui().releaseInventory(loot);
        }
        tm.towerDamageCredits.values().removeIf(credit -> credit.towerKey().equals(key));
        if (tm.dropLootWhenBroken) {
            World world = Bukkit.getWorld(key.worldId());
            if (world != null && world.isChunkLoaded(key.chunkX(), key.chunkZ())) {
                Location location = new Location(world, key.x() + 0.5D,
                        key.y() + 0.5D, key.z() + 0.5D);
                // Folia: dropped on the thread of the tower's chunk (on Paper at once, as before).
                tm.places.at(location, () -> {
                    for (ItemStack item : tower.lootContents(tm.loot().lootSize(tower))) {
                        if (item != null && !item.getType().isAir() && item.getAmount() > 0) {
                            world.dropItemNaturally(location, item);
                        }
                    }
                    int storedExperience = tower.withdrawStoredExperience();
                    if (storedExperience > 0) {
                        world.spawn(location, ExperienceOrb.class).setExperience(storedExperience);
                    }
                });
            }
        }
        tm.queueSave();
    }
}
