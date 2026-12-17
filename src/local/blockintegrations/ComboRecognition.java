package local.blockintegrations;

import static local.blockintegrations.BlockIntegrations.flags;

import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import Vystorm.vystorm_core.lang.Lang;

/** Finding and checking machines of {@link ComboManager} in the world: valid combos, levels, guarded blocks, newly formed machines. Server thread only. */
final class ComboRecognition {
    private final ComboManager m;

    ComboRecognition(ComboManager m) { this.m = m; }

    /** Test hook ({@link FuelMachinesDebug}): recognise a combo built with setblock and give it an owner. */
    Combo debugRecognize(Block control, UUID owner) {
        if (FuelMachines.formingProblem(ComboType.detect(control), control) != null) return null;
        Combo combo = m.recognize(control);
        if (combo != null && owner != null) combo.owner(owner);
        m.saveCombos();
        return combo;
    }

    /**
     * A player completed a combo without placing a block (2.51.0: lava poured into the cauldron of a mega torch). Same
     * rules as a placement: limit, owner, chat line. A torch that already exists keeps its owner and upgrades.
     */
    void playerFormed(Player player, Block control) {
        if (!m.tracking) return;
        ComboType detected = ComboType.detect(control);
        if (detected == null || !m.typeEnabled(detected)) return;
        BlockKey key = BlockKey.of(control);
        boolean created = !m.combos.containsKey(key);
        if (created && (detected.fuelMachine() && m.fuelMachines.limitReached(player, detected) || detected.liftOrGripper() && m.liftGripper.limitReached(player, detected))) {
            m.plugin.lang().send(player, "fuel-machines.limit", "name", m.plugin.lang().plain(player, detected.nameKey()), "max", detected.liftOrGripper() ? m.liftGripper.limit(detected) : m.fuelMachines.limit(detected));
            return;
        }
        Combo recognized = m.recognize(control);
        if (recognized == null) return;
        if (recognized.owner() == null) {
            recognized.owner(player.getUniqueId());
            m.queueSave();
            m.plugin.structuresChanged(player.getUniqueId());
        }
        if (created && m.featureOn(detected)) {
            Lang lang = m.plugin.lang();
            m.plugin.core().compat().platform().sendMessage(player, lang.component(player, "combo.recognized", "name", lang.plain(player, detected.nameKey()))
                    .append(m.plugin.core().message().chat().button(lang.plain(player, "chat.upgrades"), lang.plain(player, "chat.upgrades-hover"),
                            p -> m.menus().openComboFromChat(p, key))));
        }
    }

    /**
     * Any block of a registered, still complete combo while combos.guard.enabled is on (2.56.0): the control block and
     * the blocks under it that belong to the build (the hay under a harvester, the diamond blocks under a mega torch).
     * Losing a lower block breaks the machine just as surely as losing the top one.
     */
    boolean guarded(Block block) {
        if (!m.guardEnabled || !m.tracking || m.combos.isEmpty() || block == null) return false;
        Combo combo = m.combos.get(BlockKey.of(block));
        if (combo != null && combo.type.isControl(block.getType())) return true;
        World world = block.getWorld();
        if (world == null) return false;
        for (int above = 1; above < ComboManager.MAX_COMBO_HEIGHT; above++) {
            Combo over = m.combos.get(new BlockKey(world.getUID(), block.getX(), block.getY() + above, block.getZ()));
            if (over == null || over.type.height <= above) continue;
            Block control = world.getBlockAt(block.getX(), block.getY() + above, block.getZ());
            if (over.type.matches(control)) return true;
        }
        return false;
    }

    Combo validCombo(BlockKey key) {
        Combo combo = m.combos.get(key);
        Block control = m.loadedControl(key);
        if (combo == null || control == null || ComboType.detect(control) != combo.type) {
            if (combo != null && control != null && !combo.type.isControl(control.getType())) {
                m.combos.remove(key);
                m.harvesterStore().spillContents(combo);
                m.queueSave();
                m.plugin.structuresChanged(combo.owner());
            }
            return null;
        }
        return combo;
    }

    int level(Block control, ComboType expectedType, ComboUpgrade upgrade) {
        if (!m.enabled || !expectedType.supports(upgrade)) {
            return 0;
        }
        Combo combo = m.combos.get(BlockKey.of(control));
        if (combo == null || combo.type != expectedType || !expectedType.matches(control)) {
            return 0;
        }
        return Math.min(combo.level(upgrade), m.maxLevel(expectedType, upgrade));
    }

    /** {@code null} when not loaded, and on Folia also when another thread owns the chunk (it counts as unloaded there). */
    Block loadedControl(BlockKey key) {
        World world = Bukkit.getWorld(key.worldId());
        if (world == null || !world.isChunkLoaded(key.chunkX(), key.chunkZ()) || !Places.mine(key)) {
            return null;
        }
        return world.getBlockAt(key.x(), key.y(), key.z());
    }
}
