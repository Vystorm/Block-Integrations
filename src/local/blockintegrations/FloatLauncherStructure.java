package local.blockintegrations;

import org.bukkit.Material;
import org.bukkit.block.Block;

final class FloatLauncherStructure {
    private FloatLauncherStructure() {
    }

    static boolean matches(Block topBlock) {
        return matches(topBlock.getType(),
                topBlock.getRelative(0, -1, 0).getType(),
                topBlock.getRelative(0, -2, 0).getType());
    }

    static boolean matches(Material top, Material middle, Material bottom) {
        return top == Material.WHITE_TERRACOTTA
                && (CopperMaterials.isFullBuildingBlock(middle) || chainVariant && Chains.is(middle))
                && bottom == Material.REDSTONE_BLOCK;
    }

    /**
     * 2.51.0, owner wish "for the lift, chains": a chain may stand in for the copper block of the float lift
     * ({@code float-launcher.chain-variant}, on by default). Same lift, same upgrades; only the middle block differs.
     */
    static boolean chainVariant = true;

    static boolean chainVariant(Material middle) {
        return Chains.is(middle);
    }
}
