package local.blockintegrations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.IntBinaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

/** Dig, light, growth and seed grenades (pure parts), the item models and the shipped texts. */
class GrenadePlansTest {
    // ------------------------------------------------------------------ dig

    /** Solid below a height map; {@code built} cells are solid but not diggable. */
    static final class DigWorld implements DigPlan.Ground {
        final IntBinaryOperator surface;
        final Set<Long> built = new HashSet<>();
        java.util.function.Predicate<int[]> refuse = c -> false;
        DigWorld(IntBinaryOperator surface) { this.surface = surface; }
        @Override public boolean open(int x, int y, int z) { return y >= surface.applyAsInt(x, z); }
        @Override public boolean diggable(int x, int y, int z) {
            return !built.contains(FillPlanTest.World.key(x, y, z)) && !refuse.test(new int[] {x, y, z});
        }
    }

    static final DigPlan.Settings DIG = new DigPlan.Settings(32, 4, 32);

    static Map<Long, Integer> after(DigWorld world, DigPlan.Result result, int r) {
        Map<Long, Integer> tops = new HashMap<>();
        for (int x = -r - 1; x <= r + 1; x++) for (int z = -r - 1; z <= r + 1; z++) tops.put(col(x, z), world.surface.applyAsInt(x, z));
        for (DigPlan.Removal removal : result.removals()) tops.merge(col(removal.x(), removal.z()), -1, Integer::sum);
        return tops;
    }

    static long col(int x, int z) { return ((long) x << 32) ^ (z & 0xffffffffL); }

    static void assertTopsOnly(DigWorld world, DigPlan.Result result) {
        Map<Long, Integer> top = new HashMap<>();
        for (DigPlan.Removal removal : result.removals()) {
            int current = top.getOrDefault(col(removal.x(), removal.z()), world.surface.applyAsInt(removal.x(), removal.z()) - 1);
            assertEquals(current, removal.y(), "always the top block of its column " + removal);
            top.put(col(removal.x(), removal.z()), current - 1);
        }
    }

    @Test void aKnollIsFlattenedTowardTheGroundAround() {
        // a knoll 3 high in the middle of flat ground at 64
        DigWorld world = new DigWorld((x, z) -> 64 + Math.max(0, 3 - Math.max(Math.abs(x), Math.abs(z))));
        DigPlan.Result result = DigPlan.plan(world, 0, 67, 0, DIG);
        assertTopsOnly(world, result);
        assertEquals(32, result.removals().size());
        Map<Long, Integer> tops = after(world, result, 4);
        assertTrue(tops.get(col(0, 0)) <= 65, "the peak came down: " + tops.get(col(0, 0)));
        for (DigPlan.Removal removal : result.removals()) assertTrue(removal.y() >= 63, "never below rim - 1: " + removal);
    }

    @Test void flatGroundGetsOnlyAShallowBowl() {
        DigWorld world = new DigWorld((x, z) -> 64);
        DigPlan.Result result = DigPlan.plan(world, 0, 64, 0, DIG);
        assertTopsOnly(world, result);
        assertTrue(result.removals().stream().allMatch(r -> r.y() == 63), "one layer only");
        assertTrue(result.removals().stream().allMatch(r -> FillPlan.inRadius(r.x(), r.z(), 4)));
    }

    @Test void aSlopeIsCutWithoutCliffs() {
        DigWorld world = new DigWorld((x, z) -> 64 + Math.max(0, x));
        DigPlan.Result result = DigPlan.plan(world, 0, 64, 0, DIG);
        assertTopsOnly(world, result);
        Map<Long, Integer> tops = after(world, result, 4);
        for (int x = -4; x <= 3; x++) for (int z = -4; z <= 4; z++) {
            if (!FillPlan.inRadius(x, z, 4) || !FillPlan.inRadius(x + 1, z, 4)) continue;
            assertTrue(Math.abs(tops.get(col(x, z)) - tops.get(col(x + 1, z))) <= 1, "step inside the radius at " + x + "," + z);
        }
    }

    @Test void protectedAndBuiltBlocksStay() {
        DigWorld world = new DigWorld((x, z) -> 64 + Math.max(0, 3 - Math.max(Math.abs(x), Math.abs(z))));
        world.refuse = c -> c[0] > 0;
        for (int y = 60; y < 70; y++) world.built.add(FillPlanTest.World.key(-1, y, 0)); // a built pillar in the knoll
        DigPlan.Result result = DigPlan.plan(world, 0, 67, 0, DIG);
        assertTrue(result.removals().stream().noneMatch(r -> r.x() > 0), "protected half untouched");
        assertTrue(result.removals().stream().noneMatch(r -> r.x() == -1 && r.z() == 0), "built block untouched");
    }

    @Test void theDigListKeepsBuiltBlocksAndOresOut() {
        YamlConfiguration config = YamlConfiguration.loadConfiguration(Path.of("config.yml").toFile());
        assertEquals(Grenades.DIG_DEFAULTS, config.getStringList("grenades.dig.materials"), "code default = shipped list");
        for (String name : Grenades.DIG_DEFAULTS) assertFalse(name.endsWith("_ORE") || name.contains("PLANKS") || name.contains("BRICK") || name.equals("BEDROCK"), name);
    }

    // ------------------------------------------------------------------ light

    static final class Room implements LightPlan.Ground {
        final Map<Long, Integer> light = new HashMap<>();
        final int floor;
        int lightAll;
        Room(int floor, int lightAll) { this.floor = floor; this.lightAll = lightAll; }
        @Override public boolean air(int x, int y, int z) { return y >= floor && y < floor + 4; }
        @Override public boolean floor(int x, int y, int z) { return y == floor; }
        @Override public int light(int x, int y, int z) { return light.getOrDefault(FillPlanTest.World.key(x, y, z), lightAll); }
        @Override public boolean allowed(int x, int y, int z) { return true; }
    }

    @Test void torchesAreSpreadOutAndOnlyOnDarkFloor() {
        Room room = new Room(64, 0);
        List<LightPlan.Spot> spots = LightPlan.plan(room, 0, 65, 0, new LightPlan.Settings(8, 8, 8, 4));
        assertFalse(spots.isEmpty());
        assertTrue(spots.size() <= 8);
        for (LightPlan.Spot s : spots) assertEquals(64, s.y());
        for (int i = 0; i < spots.size(); i++) for (int j = i + 1; j < spots.size(); j++) {
            LightPlan.Spot a = spots.get(i), b = spots.get(j);
            int manhattan = Math.abs(a.x() - b.x()) + Math.abs(a.y() - b.y()) + Math.abs(a.z() - b.z());
            assertTrue(manhattan > LightPlan.TORCH_LIGHT - 8, "apart: " + a + " " + b);
            int dx = a.x() - b.x(), dz = a.z() - b.z();
            assertTrue(dx * dx + dz * dz >= 16, "spacing 4");
        }
        assertEquals(new LightPlan.Spot(0, 64, 0), spots.getFirst(), "the first torch where it landed");
    }

    @Test void litPlacesGetNoTorch() {
        Room bright = new Room(64, 12);
        assertEquals(List.of(), LightPlan.plan(bright, 0, 65, 0, new LightPlan.Settings(8, 8, 8, 4)));
        Room half = new Room(64, 0);
        for (int x = -10; x <= 0; x++) for (int z = -10; z <= 10; z++) half.light.put(FillPlanTest.World.key(x, 64, z), 9);
        List<LightPlan.Spot> spots = LightPlan.plan(half, 0, 65, 0, new LightPlan.Settings(8, 8, 8, 4));
        assertFalse(spots.isEmpty());
        assertTrue(spots.stream().allMatch(s -> s.x() > 0), "only the dark half");
    }

    // ------------------------------------------------------------------ growth and seeds

    @Test void growthKeepsToItsBudget() {
        List<GrowPlan.Target> targets = new ArrayList<>();
        for (int x = -5; x <= 5; x++) for (int z = -5; z <= 5; z++) {
            targets.add(new GrowPlan.Target(x, 64, z, (x + z) % 3 == 0 ? GrowPlan.Kind.PLANT : (x + z) % 3 == 1 ? GrowPlan.Kind.GRASS : GrowPlan.Kind.DIRT));
        }
        List<GrowPlan.Target> picked = GrowPlan.growth(targets, 0, 64, 0, new GrowPlan.Settings(24, 3, 1.0), 7L);
        assertEquals(24, picked.size());
        assertTrue(picked.stream().filter(t -> t.kind() == GrowPlan.Kind.GRASS).count() <= 3);
        // plants come first
        long plants = targets.stream().filter(t -> t.kind() == GrowPlan.Kind.PLANT).count();
        assertTrue(picked.subList(0, (int) Math.min(plants, 24)).stream().allMatch(t -> t.kind() == GrowPlan.Kind.PLANT));
        List<GrowPlan.Target> few = GrowPlan.growth(targets.subList(0, 5), 0, 64, 0, new GrowPlan.Settings(24, 3, 0.0), 7L);
        assertTrue(few.stream().noneMatch(t -> t.kind() == GrowPlan.Kind.DIRT), "chance 0: no dirt changes");
        List<GrowPlan.Target> grass = GrowPlan.growth(targets, 0, 64, 0, new GrowPlan.Settings(100, 10, 0.0), 7L).stream()
                .filter(t -> t.kind() == GrowPlan.Kind.GRASS).toList();
        for (int i = 0; i < grass.size(); i++) for (int j = i + 1; j < grass.size(); j++)
            assertTrue(Math.max(Math.abs(grass.get(i).x() - grass.get(j).x()), Math.abs(grass.get(i).z() - grass.get(j).z())) >= 4);
    }

    @Test void seedsTakeTheNearestFarmland() {
        List<GrowPlan.Target> land = new ArrayList<>();
        for (int x = -5; x <= 5; x++) land.add(new GrowPlan.Target(x, 65, 0, GrowPlan.Kind.PLANT));
        List<GrowPlan.Target> picked = GrowPlan.seeds(land, 0, 65, 0, 3);
        assertEquals(List.of(0, -1, 1), picked.stream().map(GrowPlan.Target::x).toList());
        assertEquals(11, GrowPlan.seeds(land, 0, 65, 0, 16).size());
    }

    // ------------------------------------------------------------------ items, models, texts

    @Test void everyTypeHasAModelThatOnlyRefersToVanillaTextures() {
        Map<String, byte[]> files = GrenadeModels.files();
        assertEquals(GrenadeType.values().length + 1, files.size());
        String snowball = new String(files.get(GrenadeModels.SNOWBALL), StandardCharsets.UTF_8);
        assertTrue(snowball.contains("\"fallback\":{\"type\":\"minecraft:model\",\"model\":\"minecraft:item/snowball\"}"));
        Pattern texture = Pattern.compile("\"(minecraft:[a-z0-9_/]+)\"");
        for (GrenadeType type : GrenadeType.values()) {
            assertTrue(snowball.contains("\"when\":\"blockintegrations:" + type.id() + "\""), type.id());
            String model = new String(files.get(GrenadeModels.modelPath(type)), StandardCharsets.UTF_8);
            Matcher m = texture.matcher(model);
            int refs = 0;
            while (m.find()) { refs++; assertTrue(m.group(1).startsWith("minecraft:block/"), model); }
            assertTrue(refs >= 4, type.id());
            assertFalse(model.contains("blockintegrations:block"), "no own texture");
            for (String path : files.keySet()) assertFalse(path.endsWith(".png"), "no pictures shipped");
        }
        // valid JSON (balanced braces at least) and the grass top tinted
        for (byte[] file : files.values()) {
            String json = new String(file, StandardCharsets.UTF_8);
            assertEquals(json.chars().filter(c -> c == '{').count(), json.chars().filter(c -> c == '}').count());
        }
        assertTrue(new String(files.get(GrenadeModels.modelPath(GrenadeType.FILL_GRASS)), StandardCharsets.UTF_8).contains("tintindex"));
    }

    @Test void recipesNeverCollide() {
        Set<org.bukkit.Material> ingredients = new HashSet<>();
        for (GrenadeType type : GrenadeType.values()) assertTrue(ingredients.add(type.ingredient), "one recipe per ingredient: " + type);
        for (GrenadeType type : GrenadeType.values()) assertEquals(type, GrenadeType.byId(type.id()));
    }

    @Test void everyLanguageNamesEveryGrenade() {
        for (String code : List.of("en", "de", "fr", "es", "it", "pt_br", "ru", "zh_cn", "nl", "pl", "id", "ja", "ko", "tr", "vi", "el")) {
            YamlConfiguration lang = YamlConfiguration.loadConfiguration(Path.of("lang", code + ".yml").toFile());
            for (GrenadeType type : GrenadeType.values()) {
                assertNotNull(lang.getString(type.nameKey()), code + " " + type.nameKey());
                assertEquals(2, lang.getStringList(type.loreKey()).size(), code + " " + type.loreKey());
            }
            assertNotNull(lang.getString("grenade.no-permission"), code);
        }
    }
}
