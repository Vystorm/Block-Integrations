package local.blockintegrations;

import static org.junit.jupiter.api.Assertions.*;

import Vystorm.vystorm_core._advancedMethods.placeholderHandler.PlaceholderRanking;
import Vystorm.vystorm_core._advancedMethods.placeholderHandler.PlaceholderTesting;
import Vystorm.vystorm_core._advancedMethods.placeholderHandler.RankingSource;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.Test;

/** The ranking blocks:machines in Core's placeholders (Core 0.67.0). */
class BlocksRankingsTest {
    private static final List<String> LANGUAGES = List.of("en", "de", "fr", "es", "it", "pt_br", "ru", "zh_cn", "nl", "pl", "id", "ja", "ko", "tr", "vi", "el");
    private static final Plugin BLOCKS = PlaceholderTesting.plugin("BlockIntegrations");
    private static final UUID ALEX = UUID.nameUUIDFromBytes("alex".getBytes()), SAM = UUID.nameUUIDFromBytes("sam".getBytes()),
            KIM = UUID.nameUUIDFromBytes("kim".getBytes()), GONE = UUID.nameUUIDFromBytes("gone".getBytes());

    /** Stored machines (nobody online): Sam 2 combos + 1 tower + 1 furnace, Alex 1 combo + 1 tower, Kim 2 combos, one combo without owner. */
    private static Map<UUID, Long> fixture() {
        return BlockRankings.machineCounts(Arrays.asList(SAM, SAM, ALEX, KIM, KIM, null), List.of(SAM, ALEX), List.of(SAM));
    }

    private static OwnerNames names() {
        OwnerNames names = new OwnerNames();
        names.seen(ALEX, "Alex");
        names.seen(SAM, "Sam");
        names.seen(KIM, "Kim");
        return names;
    }

    private static Throwable declare(PlaceholderTesting placeholders, boolean coreHasRankings, boolean on, Map<UUID, Long> counts, OwnerNames names) {
        return BlockRankings.rankings(coreHasRankings, BLOCKS, placeholders::placeholders, on, () -> counts, names::nameOrShortId, key -> "ref:" + key);
    }

    @Test void givenStoredMachines_whenDeclared_thenTheOwnersAreListedInOrder() {
        PlaceholderTesting placeholders = PlaceholderTesting.detached();
        assertNull(declare(placeholders, true, true, fixture(), names()));
        assertEquals(List.of("blocks:machines"), placeholders.rankings().stream().map(PlaceholderRanking::id).toList());

        List<RankingSource.Row> rows = placeholders.top("blocks:machines", 10);
        assertEquals(List.of("Sam", "Alex", "Kim"), rows.stream().map(RankingSource.Row::name).toList(), "ties by name");
        assertEquals(List.of(SAM, ALEX, KIM), rows.stream().map(RankingSource.Row::player).toList(), "offline owners are listed");
        assertEquals(List.of(4.0, 2.0, 2.0), rows.stream().map(RankingSource.Row::value).toList());

        assertEquals("Sam", placeholders.resolve(null, "%vystorm_blocks_top_machines_1_name%"));
        assertEquals("4", placeholders.resolve(null, "%vystorm_blocks_top_machines_1_value%"));
        assertEquals("Kim", placeholders.resolve(null, "{blocks:top_machines:3:name}"));
        assertEquals("", placeholders.resolve(null, "%vystorm_blocks_top_machines_4_name%"), "the machine without owner counts for nobody");
        assertEquals("ref:rankings.machines.label", placeholders.ranking("blocks:machines").orElseThrow().info().label());
        assertEquals("ref:rankings.machines.description", placeholders.ranking("blocks:machines").orElseThrow().info().description());
        assertEquals(List.of(), placeholders.warnings());
    }

    @Test void givenAnOwnerWithoutKnownName_whenListed_thenTheShortIdShowsUntilTheNameIsLookedUpOutsideTheSource() {
        OwnerNames names = names();
        Map<UUID, Long> counts = new HashMap<>(fixture());
        counts.put(GONE, 9L);
        PlaceholderTesting placeholders = PlaceholderTesting.detached();
        declare(placeholders, true, true, counts, names);
        assertEquals(GONE.toString().substring(0, 8), placeholders.resolve(null, "%vystorm_blocks_top_machines_1_name%"));
        assertEquals(1, names.pending(), "queued, not looked up inside the source");
        List<UUID> asked = new ArrayList<>();
        assertEquals(1, names.resolve(4, id -> { asked.add(id); return "Gone"; }));
        assertEquals(List.of(GONE), asked);
        placeholders.advanceTicks(1);
        assertEquals("Gone", placeholders.resolve(null, "%vystorm_blocks_top_machines_1_name%"));
        assertEquals(0, names.resolve(4, id -> { throw new AssertionError("asked again"); }));
    }

    @Test void givenNamesThatCannotBeFound_whenResolved_thenNothingFailsAndTheyAreNotAskedAgain() {
        OwnerNames names = new OwnerNames();
        for (int i = 0; i < 6; i++) assertNull(names.name(UUID.nameUUIDFromBytes(("x" + i).getBytes())));
        assertNull(names.name(UUID.nameUUIDFromBytes("x0".getBytes())), "queued once");
        assertEquals(6, names.pending());
        assertEquals(4, names.resolve(4, id -> { throw new IllegalStateException("no player file"); }));
        assertEquals(2, names.resolve(4, id -> null));
        assertEquals(0, names.pending());
    }

    @Test void givenTheSwitchOff_whenDeclared_thenNothingIsOfferedAndATurnedOffRankingIsRemoved() {
        PlaceholderTesting placeholders = PlaceholderTesting.detached();
        assertNull(declare(placeholders, true, false, fixture(), names()));
        assertTrue(placeholders.rankings().isEmpty());
        assertNull(declare(placeholders, true, true, fixture(), names()));
        assertEquals(1, placeholders.rankings().size());
        assertNull(declare(placeholders, true, false, fixture(), names()));   // reload with rankings.enabled: false
        assertTrue(placeholders.rankings().isEmpty());

        assertTrue(Feature.Switches.without().on(Feature.RANKINGS));
        assertFalse(Feature.Switches.without(Feature.RANKINGS).on(Feature.RANKINGS));
        assertFalse(Feature.Switches.without(Feature.BLOCKS).on(Feature.RANKINGS), "the master switch turns it off");
    }

    @Test void givenACoreWithoutRankings_whenApplied_thenNothingIsDeclaredAndNothingThrows() {
        PlaceholderTesting placeholders = PlaceholderTesting.detached();
        assertNull(BlockRankings.rankings(false, BLOCKS, () -> { throw new AssertionError("an older Core must not be asked"); }, true, BlocksRankingsTest::fixture, id -> "x", key -> key));
        assertTrue(placeholders.rankings().isEmpty());
        assertInstanceOf(NoClassDefFoundError.class,
                BlockRankings.rankings(true, BLOCKS, () -> { throw new NoClassDefFoundError("RankingInfo"); }, true, BlocksRankingsTest::fixture, id -> "x", key -> key));
        PlaceholderTesting taken = PlaceholderTesting.detached();
        taken.register(PlaceholderTesting.plugin("SomeoneElse"), "blocks");
        assertInstanceOf(IllegalStateException.class, declare(taken, true, true, fixture(), names()));
        assertEquals(List.of(), BlocksRankings.top(Map.of(), id -> "x", 10));
        assertEquals(List.of(), BlocksRankings.top(null, id -> "x", 10));
    }

    @Test void givenEveryLanguage_whenRead_thenTheRankingHasALabelAndADescription() {
        for (String code : LANGUAGES) {
            YamlConfiguration lang = YamlConfiguration.loadConfiguration(new File("lang/" + code + ".yml"));
            assertFalse(lang.getString("rankings.machines.label", "").isBlank(), code);
            assertFalse(lang.getString("rankings.machines.description", "").isBlank(), code);
            assertFalse(lang.getString(Feature.RANKINGS.label(), "").isBlank(), code);
            assertFalse(lang.getString(Feature.RANKINGS.description(), "").isBlank(), code);
        }
        YamlConfiguration config = YamlConfiguration.loadConfiguration(new File("config.yml"));
        assertTrue(config.getBoolean("rankings.enabled", false), "on by default");
        assertEquals("0.91.0", BlockIntegrations.MIN_CORE_VERSION, "the minimum Core version (YAML checks and protection probe since 2.58.0)");
    }

    /** Only BlocksRankings may name Core's ranking types: on an older Core a class that does fails to load. */
    @Test void givenTheSources_whenRead_thenOnlyBlocksRankingsNamesCoresRankingTypes() throws Exception {
        List<String> offending = new ArrayList<>();
        for (String root : List.of("src", "modern")) {
            if (!Files.isDirectory(Path.of(root))) continue;
            try (var files = Files.walk(Path.of(root))) {
                for (Path file : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                    if (file.getFileName().toString().equals("BlocksRankings.java")) continue;
                    String text = Files.readString(file);
                    for (String type : List.of("RankingInfo", "RankingSource", "PlaceholderRanking", "removeRanking"))
                        if (java.util.regex.Pattern.compile("\\b" + type + "\\b").matcher(text).find()) offending.add(file.getFileName() + ": " + type);
                }
            }
        }
        assertEquals(List.of(), offending);
    }
}
