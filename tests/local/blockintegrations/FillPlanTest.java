package local.blockintegrations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.IntBinaryOperator;
import org.junit.jupiter.api.Test;

class FillPlanTest {
    /** A test world: solid below a height map, plus extra solid and open cells. */
    static final class World implements FillPlan.Ground {
        final IntBinaryOperator surface; // first open y per column
        final Set<Long> solid = new HashSet<>(), open = new HashSet<>();
        java.util.function.Predicate<int[]> refuse = cell -> false;

        World(IntBinaryOperator surface) { this.surface = surface; }

        static long key(int x, int y, int z) { return ((long) (x + 512) << 40) | ((long) (y + 512) << 20) | (z + 512); }

        boolean solidAt(int x, int y, int z) {
            long k = key(x, y, z);
            if (solid.contains(k)) return true;
            if (open.contains(k)) return false;
            return y < surface.applyAsInt(x, z);
        }

        @Override public boolean open(int x, int y, int z) { return y > -64 && !solidAt(x, y, z); }
        @Override public boolean allowed(int x, int y, int z) { return !refuse.test(new int[] {x, y, z}); }
    }

    static final FillPlan.Settings DEFAULT = new FillPlan.Settings(32, 4, 3, 32);

    /** Column tops after the plan (first open y). */
    static Map<Long, Integer> tops(World world, FillPlan.Result result) {
        Map<Long, Integer> tops = new HashMap<>();
        for (FillPlan.Placement p : result.placements()) tops.merge(((long) p.x() << 32) ^ (p.z() & 0xffffffffL), p.y() + 1, Math::max);
        return tops;
    }

    static int top(World world, FillPlan.Result result, int x, int z) {
        Integer placed = tops(world, result).get(((long) x << 32) ^ (z & 0xffffffffL));
        return placed != null ? placed : world.surface.applyAsInt(x, z);
    }

    static void assertSupported(World world, FillPlan.Result result) {
        Set<Long> placed = new HashSet<>();
        for (FillPlan.Placement p : result.placements()) {
            assertTrue(world.open(p.x(), p.y(), p.z()), "placed into a non-open cell " + p);
            assertTrue(world.solidAt(p.x(), p.y() - 1, p.z()) || placed.contains(World.key(p.x(), p.y() - 1, p.z())), "floating " + p);
            assertTrue(placed.add(World.key(p.x(), p.y(), p.z())), "twice " + p);
        }
    }

    static void assertRound(FillPlan.Result result, int cx, int cz, int r) {
        for (FillPlan.Placement p : result.placements()) assertTrue(FillPlan.inRadius(p.x() - cx, p.z() - cz, r), "outside the radius " + p);
    }

    @Test void flatGroundRisesAsAMoundWithStepsOfOne() {
        World world = new World((x, z) -> 64);
        FillPlan.Result result = FillPlan.plan(world, 0, 64, 0, DEFAULT);
        assertEquals(32, result.placements().size());
        assertEquals(0, result.dropped());
        assertSupported(world, result);
        assertRound(result, 0, 0, 4);
        int peak = top(world, result, 0, 0);
        assertTrue(peak >= 66 && peak <= 67, "peak " + peak);
        for (int x = -5; x <= 5; x++) for (int z = -5; z <= 5; z++) {
            assertTrue(Math.abs(top(world, result, x, z) - top(world, result, x + 1, z)) <= 1, "step at " + x + "," + z);
            assertTrue(Math.abs(top(world, result, x, z) - top(world, result, x, z + 1)) <= 1, "step at " + x + "," + z);
        }
    }

    @Test void aHoleIsFilledToItsRimFirst() {
        World world = new World((x, z) -> Math.abs(x) <= 1 && Math.abs(z) <= 1 ? 62 : 64);
        FillPlan.Result result = FillPlan.plan(world, 0, 62, 0, DEFAULT);
        assertSupported(world, result);
        for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) assertTrue(top(world, result, x, z) >= 64, "hole open at " + x + "," + z);
        // the first 18 blocks are the hole
        assertEquals(18, result.placements().stream().filter(p -> p.y() < 64).count());
        assertEquals(32, result.placements().size());
    }

    @Test void aSlopeIsRaisedAtItsFoot() {
        World world = new World((x, z) -> x <= 0 ? 64 : 64 + x); // flat foot, slope rising toward +x
        FillPlan.Result result = FillPlan.plan(world, 0, 64, 0, DEFAULT);
        assertSupported(world, result);
        assertEquals(0, result.dropped());
        long foot = result.placements().stream().filter(p -> p.x() <= 1).count();
        assertTrue(foot >= 24, "most material at the foot: " + foot);
        // the material leans on the slope: no step of more than one block at the slope's foot line
        for (int z = -3; z <= 3; z++) assertTrue(top(world, result, 1, z) - top(world, result, 0, z) <= 1, "z " + z);
        assertTrue(top(world, result, 0, 0) > 64, "the foot is raised");
    }

    @Test void aWallHitPoursInFrontOfTheWallAndDown() {
        World world = new World((x, z) -> x >= 2 ? 80 : 64); // a cliff face at x = 2
        FillPlan.Result result = FillPlan.plan(world, 1, 70, 0, DEFAULT);
        assertEquals(64, result.groundY());
        assertSupported(world, result);
        assertTrue(result.placements().stream().allMatch(p -> p.x() < 2));
        assertTrue(result.placements().stream().allMatch(p -> p.y() <= 66));
    }

    @Test void waterCountsAsOpenSoAWaterHoleFillsFromTheBottom() {
        World world = new World((x, z) -> Math.abs(x) <= 1 && Math.abs(z) <= 1 ? 61 : 64);
        // the hole is full of water: water is open for the planner (the real ground says so for water blocks)
        FillPlan.Result result = FillPlan.plan(world, 0, 63, 0, DEFAULT);
        assertEquals(61, result.groundY());
        assertSupported(world, result);
        assertEquals(27, result.placements().stream().filter(p -> p.y() < 64).count());
    }

    @Test void protectedCellsGetNothingAndTheRestIsDropped() {
        World world = new World((x, z) -> 64);
        world.refuse = cell -> cell[0] > 0;
        FillPlan.Result result = FillPlan.plan(world, 0, 64, 0, DEFAULT);
        assertTrue(result.placements().stream().allMatch(p -> p.x() <= 0));
        assertEquals(32, result.placements().size() + result.dropped());
        world.refuse = cell -> true;
        FillPlan.Result none = FillPlan.plan(world, 0, 64, 0, DEFAULT);
        assertEquals(List.of(), none.placements());
        assertEquals(32, none.dropped());
    }

    @Test void aPileStaysOnSolidSupportSoSandCannotFall() {
        World world = new World((x, z) -> 64 + (Math.floorMod(x * 7 + z * 3, 5) == 0 ? -2 : 0));
        FillPlan.Result result = FillPlan.plan(world, 0, 64, 0, new FillPlan.Settings(64, 4, 3, 32));
        assertSupported(world, result);
        assertRound(result, 0, 0, 4);
    }

    @Test void nothingOutsideTheRadius() {
        World world = new World((x, z) -> 64);
        FillPlan.Result result = FillPlan.plan(world, 0, 64, 0, new FillPlan.Settings(256, 2, 3, 32));
        assertRound(result, 0, 0, 2);
        assertTrue(result.placements().stream().allMatch(p -> p.y() <= 66), "max rise 3");
        assertEquals(256, result.placements().size() + result.dropped());
        assertEquals(63, result.placements().size()); // 21 columns in radius 2, three layers each
    }

    @Test void budgetOverflowDropsTheRest() {
        World world = new World((x, z) -> 64);
        FillPlan.Result result = FillPlan.plan(world, 0, 64, 0, new FillPlan.Settings(200, 1, 3, 32));
        assertEquals(27, result.placements().size()); // 9 columns x 3 layers
        assertEquals(173, result.dropped());
    }

    @Test void neverAboveACaveRoofAndNeverIntoACaveBelow() {
        World cave = new World((x, z) -> 64);
        for (int x = -8; x <= 8; x++) for (int z = -8; z <= 8; z++) cave.solid.add(World.key(x, 66, z)); // roof at 66, surface on top at 67
        FillPlan.Result inside = FillPlan.plan(cave, 0, 64, 0, DEFAULT);
        assertSupported(cave, inside);
        assertTrue(inside.placements().stream().allMatch(p -> p.y() < 66), "nothing above the roof");
        FillPlan.Result above = FillPlan.plan(cave, 0, 67, 0, DEFAULT);
        assertSupported(cave, above);
        assertTrue(above.placements().stream().allMatch(p -> p.y() >= 67), "nothing into the cave below");
        assertEquals(32, above.placements().size());
    }

    @Test void aStartInsideSolidDropsEverything() {
        World world = new World((x, z) -> 64);
        FillPlan.Result result = FillPlan.plan(world, 0, 60, 0, DEFAULT);
        assertEquals(32, result.dropped());
        assertFalse(result.placements().iterator().hasNext());
    }

    @Test void aGrenadeNeverGivesBackMoreThanTheEightItemsItWasMadeOf() {
        assertEquals(8, FillPlan.returned(32, 32), "nothing placed: all 8 back");
        assertEquals(4, FillPlan.returned(16, 32), "half placed: 4 back");
        assertEquals(0, FillPlan.returned(0, 32));
        assertEquals(0, FillPlan.returned(3, 32), "rounded down");
        assertEquals(8, FillPlan.returned(500, 32), "never more than 8");
        assertEquals(8, FillPlan.returned(8, 8), "light: 8 torches, none placed");
        assertEquals(5, FillPlan.returned(5, 8), "light: leftovers 1:1 at the default");
        assertEquals(8, FillPlan.returned(64, 64), "a raised torch budget still returns at most 8");
        for (int budget = 1; budget <= 256; budget++)
            for (int unplaced = 0; unplaced <= budget; unplaced++) {
                int back = FillPlan.returned(unplaced, budget);
                assertTrue(back >= 0 && back <= FillPlan.RECIPE_ITEMS, budget + "/" + unplaced);
            }
        org.bukkit.configuration.file.YamlConfiguration config =
                org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(java.nio.file.Path.of("config.yml").toFile());
        for (String kind : List.of("fill", "dig", "growth", "seeds", "light"))
            assertEquals(1, config.getInt("grenades." + kind + ".yield"), "one grenade per craft: " + kind);
    }

    @Test void theTopOfEveryColumnIsMarkedForTheGrassLayer() {
        World world = new World((x, z) -> 64);
        FillPlan.Result result = FillPlan.plan(world, 0, 64, 0, DEFAULT);
        Map<Long, Integer> highest = new HashMap<>();
        for (FillPlan.Placement p : result.placements()) highest.merge(((long) p.x() << 32) ^ (p.z() & 0xffffffffL), p.y(), Math::max);
        for (FillPlan.Placement p : result.placements())
            assertEquals(highest.get(((long) p.x() << 32) ^ (p.z() & 0xffffffffL)) == p.y(), p.top(), p.toString());
    }
}
