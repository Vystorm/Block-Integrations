package local.blockintegrations;

import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;

/** Hoppers that feed a fuel machine (2.51.0). */
final class MachineHoppers {
    private MachineHoppers() {
    }

    /** A hopper at {@code spot}, which lies on {@code side} of the machine, whose output points back into the machine. */
    static boolean feedsInto(Block spot, BlockFace side) {
        if (spot.getType() != org.bukkit.Material.HOPPER) return false;
        return spot.getBlockData() instanceof org.bukkit.block.data.Directional directional && points(directional.getFacing(), side);
    }

    /** The hopper's facing is the opposite of the side it sits on (above: facing down). */
    static boolean points(BlockFace facing, BlockFace side) {
        return facing != null && side != null && facing == side.getOppositeFace();
    }
}
