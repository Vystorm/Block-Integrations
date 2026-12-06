package local.blockintegrations;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import org.bukkit.Material;

/** Runs with the actual Purpur 26.3 registries, without starting a server. */
public final class XpBurnerRegistryCheck {
    private static final Set<String> TECHNICAL = Set.of(
            "barrier", "bedrock", "budding_amethyst", "chain_command_block", "chorus_plant", "command_block",
            "command_block_minecart", "debug_stick", "dirt_path", "end_portal_frame", "farmland", "frogspawn",
            "infested_chiseled_stone_bricks", "infested_cobblestone", "infested_cracked_stone_bricks",
            "infested_deepslate", "infested_mossy_stone_bricks", "infested_stone", "infested_stone_bricks", "jigsaw",
            "knowledge_book", "light", "petrified_oak_slab", "player_head", "reinforced_deepslate",
            "repeating_command_block", "spawner", "structure_block", "structure_void", "suspicious_gravel",
            "suspicious_sand", "test_block", "test_instance_block", "trial_spawner", "vault");

    public static void main(String[] args) throws ReflectiveOperationException {
        Class.forName("net.minecraft.SharedConstants").getMethod("tryDetectVersion").invoke(null);
        Class.forName("net.minecraft.server.Bootstrap").getMethod("bootStrap").invoke(null);
        Set<String> names = new HashSet<>();
        for (Material material : Material.values()) {
            if (material.isLegacy() || !material.isItem() || material.isAir()) continue;
            String name = material.name().toLowerCase(Locale.ROOT);
            names.add(name);
            Double price = XpBurner.DEFAULT_VALUES.get(name);
            boolean refused = TECHNICAL.contains(name) || name.endsWith("_spawn_egg");
            if (price == null || !Double.isFinite(price) || (refused ? price != 0 : price <= 0))
                throw new AssertionError(name + " has invalid price " + price);
        }
        if (!names.equals(XpBurner.DEFAULT_VALUES.keySet()))
            throw new AssertionError("Unexpected names in xp-burner-values.yml");
    }
}
