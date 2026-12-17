package local.blockintegrations;

import Vystorm.vystorm_core.CoreApi;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Machine rankings and placeholders of {@link BlockIntegrations}. Server thread only unless a method says otherwise. */
final class BlockRankings {
    private final BlockIntegrations b;

    BlockRankings(BlockIntegrations b) { this.b = b; }

    /** Offers or removes the ranking after the switches were read; nothing at all on a Core older than 0.67.0. */
    void applyRankings() {
        if (b.core == null) return;
        Throwable refused = rankings(CoreApi.has("placeholder-rankings"), b.host(), b.core::placeholders, b.on(Feature.RANKINGS),
                this::machineCounts, b.ownerNames::nameOrShortId, key -> b.lang == null ? key : b.lang.ref(key));
        if (refused != null && !b.rankingsRefused) {
            b.rankingsRefused = true;
            b.getLogger().warning("Rankings not offered: " + refused);
        }
    }

    /** Machines per owner from the managers' memory: combos, towers (towers.enabled) and upgraded furnaces (furnaces.enabled). */
    private Map<UUID, Long> machineCounts() {
        if (!b.on(Feature.BLOCKS)) return Map.of();
        List<UUID> combos = b.comboManager == null ? List.of() : b.comboManager.allCombos().stream().map(Combo::owner).toList();
        List<UUID> towers = b.towerManager == null || !b.on(Feature.TOWERS) ? List.of() : b.towerManager.allTowers().stream().map(Tower::owner).toList();
        List<UUID> furnaces = b.furnaceManager == null || !b.on(Feature.FURNACES) ? List.of()
                : b.furnaceManager.allFurnaces().stream().filter(entry -> entry.getValue().upgraded()).map(entry -> entry.getValue().owner()).toList();
        return machineCounts(combos, towers, furnaces);
    }

    /** Counts the owners of the given machines (one entry per machine); machines without owner are left out. */
    @SafeVarargs
    static Map<UUID, Long> machineCounts(java.util.Collection<UUID>... owners) {
        Map<UUID, Long> counts = new HashMap<>();
        for (java.util.Collection<UUID> list : owners)
            for (UUID owner : list) if (owner != null) counts.merge(owner, 1L, Long::sum);
        return counts;
    }

    /**
     * Declares (or removes) the ranking when Core has rankings. The class naming Core's ranking types is only loaded
     * inside this check. Returns the refusal (logged once by the caller), null when it worked or there was nothing to do.
     */
    static Throwable rankings(boolean coreHasRankings, org.bukkit.plugin.Plugin plugin,
                              java.util.function.Supplier<Vystorm.vystorm_core._advancedMethods.placeholderHandler.PlaceholderInterface> registry,
                              boolean on, java.util.function.Supplier<Map<UUID, Long>> counts,
                              java.util.function.Function<UUID, String> names, java.util.function.UnaryOperator<String> ref) {
        if (!coreHasRankings) return null;
        try {
            BlocksRankings.apply(plugin, registry.get(), on, counts, names, ref);
            return null;
        } catch (RuntimeException | LinkageError refused) {
            return refused;
        }
    }

    /** The namespace {@code blocks}: combos, warp pads, towers and furnaces (server thread; empty while switched off). */
    void registerPlaceholders(Vystorm.vystorm_core._advancedMethods.placeholderHandler.PlaceholderInterface registry) {
        BlocksPlaceholders.register(registry, b.host(), new BlocksPlaceholders.Source() {
            @Override public boolean on(Feature feature) { return b.on(feature); }
            @Override public ComboManager combos() { return b.comboManager; }
            @Override public TowerManager towers() { return b.towerManager; }
            @Override public FurnaceManager furnaces() { return b.furnaceManager; }
        }, key -> b.lang == null ? key : b.lang.ref(key));
    }
}
