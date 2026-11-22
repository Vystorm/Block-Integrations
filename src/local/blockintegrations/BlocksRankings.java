package local.blockintegrations;

import Vystorm.vystorm_core._advancedMethods.placeholderHandler.PlaceholderInterface;
import Vystorm.vystorm_core._advancedMethods.placeholderHandler.RankingInfo;
import Vystorm.vystorm_core._advancedMethods.placeholderHandler.RankingSource;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import org.bukkit.plugin.Plugin;

/**
 * The ranking {@code blocks:machines} in Core's placeholders (Core 0.67.0, capability {@code placeholder-rankings}), in
 * the plugin's namespace {@code blocks}: machines a player owns (block combos, attack towers and upgraded furnaces, as
 * the machine dashboard lists them). Counted from the stored machines, so offline owners are listed from the first
 * start; only names and numbers are shown, never positions. Answers from memory.
 *
 * <p>This is the only class that names Core's ranking types. An older Core lacks them, so it is only touched after
 * {@code CoreApi.has("placeholder-rankings")} ({@link BlockIntegrations#rankings}).
 */
final class BlocksRankings {
    static final String MACHINES = "machines";

    private BlocksRankings() {}

    /** Declares the ranking when {@code on}, otherwise removes it (switch turned off by a reload). */
    static void apply(Plugin plugin, PlaceholderInterface registry, boolean on, Supplier<Map<UUID, Long>> counts,
                      Function<UUID, String> names, UnaryOperator<String> ref) {
        if (!on) {
            registry.namespace(BlocksPlaceholders.NAMESPACE).ifPresent(ns -> ns.removeRanking(MACHINES));
            return;
        }
        registry.register(plugin, BlocksPlaceholders.NAMESPACE).ranking(MACHINES,
                RankingInfo.of(ref.apply("rankings.machines.label"), ref.apply("rankings.machines.description")),
                n -> top(counts.get(), names, n));
    }

    /** The best {@code n} owners, most machines first, ties by name. */
    static List<RankingSource.Row> top(Map<UUID, Long> counts, Function<UUID, String> names, int n) {
        if (counts == null || counts.isEmpty()) return List.of();
        List<RankingSource.Row> rows = new ArrayList<>(counts.size());
        counts.forEach((owner, count) -> {
            if (owner != null && count != null && count > 0) rows.add(new RankingSource.Row(owner, names.apply(owner), count));
        });
        rows.sort(Comparator.comparingDouble(RankingSource.Row::value).reversed()
                .thenComparing(row -> row.name() == null ? "" : row.name().toLowerCase(Locale.ROOT)));
        return rows.size() > n ? List.copyOf(rows.subList(0, n)) : rows;
    }
}
