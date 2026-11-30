package local.blockintegrations;

import org.bukkit.Material;

/**
 * Chain blocks across server versions (2.51.0): the plain chain is {@code CHAIN} up to 1.21.8 and {@code IRON_CHAIN}
 * from 1.21.9 on, where copper chains came too. Found by name, so no version links a field the other lacks.
 */
final class Chains {
    /** The plain (iron) chain of this server, for build layouts and pictures. */
    static final Material IRON = resolve();

    private Chains() {
    }

    private static Material resolve() {
        Material iron = Material.getMaterial("IRON_CHAIN");
        if (iron != null) return iron;
        Material chain = Material.getMaterial("CHAIN");
        return chain != null ? chain : Material.IRON_BARS;
    }

    /** Any chain block: iron, copper in every weathering stage, waxed or not. */
    static boolean is(Material material) {
        if (material == null) return false;
        String name = material.name();
        return !name.startsWith("LEGACY_") && (name.equals("CHAIN") || name.endsWith("_CHAIN"));
    }
}
