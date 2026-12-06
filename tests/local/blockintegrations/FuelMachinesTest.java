package local.blockintegrations;

import static local.blockintegrations.FakeItems.box;
import static local.blockintegrations.FakeItems.stack;
import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Material;
import org.bukkit.block.BlockFace;
import org.junit.jupiter.api.Test;

/** 2.51.0 fuel machines: fuel table and consumption, chunk tickets, XP burner, torch index, hoppers and limits. */
class FuelMachinesTest {
    private final UUID world = UUID.randomUUID();

    // ------------------------------------------------------------------ fuel

    private static final double RATE = 0.1; // chunk-loader.xp-per-chunk-minute default

    private static java.util.function.ToDoubleFunction<org.bukkit.inventory.ItemStack> xp() {
        XpBurner.Settings settings = new XpBurner.Settings(MaterialValues.of(XpBurner.DEFAULT_VALUES), 0.0, 0.25, 3.0, 40, 1.28, 1.28, 1000, 1000, 9, 9);
        return item -> XpBurner.value(settings, item);
    }

    @Test
    void oneCoalHoldsOneChunkForExactlyOneMinute() {
        MaterialValues table = MaterialValues.of(XpBurner.DEFAULT_VALUES);
        assertEquals(RATE, table.value(Material.COAL), 1e-12, "owner: 1 coal = 1 chunk for 1 minute");
        assertEquals(RATE, table.value(Material.CHARCOAL), 1e-12);
        assertEquals(8.1 * RATE, table.value(Material.COAL_BLOCK), 1e-12);
        double perTick1 = FuelTank.perTick(1, 1, 1) * FuelTank.xpPerChunkTick(RATE);
        assertEquals(1200, FuelTank.ticksLeft(0, table.value(Material.COAL), perTick1), "1x1: 60 s");
        assertEquals(133, FuelTank.ticksLeft(0, table.value(Material.COAL), FuelTank.perTick(9, 1, 1) * FuelTank.xpPerChunkTick(RATE)), "3x3: 6.7 s");
        assertEquals(48, FuelTank.ticksLeft(0, table.value(Material.COAL), FuelTank.perTick(25, 1, 1) * FuelTank.xpPerChunkTick(RATE)), "5x5: 2.4 s");
        assertEquals(13, FuelTank.ticksLeft(0, table.value(Material.COAL), FuelTank.perTick(9, 1, 10) * FuelTank.xpPerChunkTick(RATE)), "3x3 player mode");
        // a stack of cobblestone (64 x 0.02 = 1.28 XP) holds one chunk for 12.8 minutes
        assertEquals(15360, FuelTank.ticksLeft(0, 64 * table.value(Material.COBBLESTONE), perTick1));
    }

    @Test
    void zeroIsRefusedAndExactNamesBeatPatterns() {
        MaterialValues table = MaterialValues.of(Map.of("*_log", 3000, "oak_log", 10, "coal", 0, "not_a_block", 5));
        assertEquals(10, table.value(Material.OAK_LOG));
        assertEquals(3000, table.value(Material.BIRCH_LOG));
        assertEquals(0, table.value(Material.COAL));
        assertTrue(MaterialValues.matches("*_LOG", "OAK_LOG"));
        assertTrue(MaterialValues.matches("STRIPPED_*_LOG", "STRIPPED_OAK_LOG"));
        assertFalse(MaterialValues.matches("*_LOG", "OAK_LOGS"));
        assertFalse(MaterialValues.matches("*_LOG", "OAK_PLANKS"));
    }

    @Test
    void consumptionGrowsWithTheChunksHeldAndShrinksWithEfficiency() {
        assertEquals(1.0, FuelTank.perTick(1, 1.0, 1.0));
        assertEquals(9.0, FuelTank.perTick(9, 1.0, 1.0), "3x3 costs nine times 1x1");
        assertEquals(25.0, FuelTank.perTick(25, 1.0, 1.0));
        assertEquals(90.0, FuelTank.perTick(9, 1.0, 10.0), "player mode: ten times");
        assertEquals(0.96, FuelTank.efficiency(1, 0.04, 0.6), 1e-9);
        assertEquals(0.6, FuelTank.efficiency(10, 0.04, 0.6), 1e-9, "never below the floor");
        assertEquals(-1, FuelTank.ticksLeft(5, 5, 0));
    }

    @Test
    void theStoreBurnsOneItemAtATimeWithTheBurnersValuesAndStopsWhenDry() {
        FakeItems.Box fuel = box(9);
        fuel.slots[0] = stack(Material.BARRIER, 5);  // refused by the XP table: stays
        fuel.slots[1] = stack(Material.COAL, 2);
        FuelTank tank = new FuelTank();
        FuelTank.Source source = FuelTank.inventory(fuel.inventory, xp(), tank);
        double perSecond = FuelTank.perTick(9, 1, 1) * FuelTank.xpPerChunkTick(RATE) * 20; // 3x3: 0.015 XP per second
        int seconds = 0;
        while (tank.consume(perSecond, source)) seconds++;
        assertEquals(13, seconds, "two coal = 0.2 XP = 13 full seconds of a 3x3 square");
        assertEquals(0, fuel.count(Material.COAL));
        assertEquals(5, fuel.count(Material.BARRIER), "items the XP table refuses are never burned");
        assertEquals(0, tank.left);
        assertNull(tank.burning);
    }

    @Test
    void storedFuelIsTheXpOfEveryAcceptedItem() {
        FakeItems.Box fuel = box(9);
        fuel.slots[0] = stack(Material.COAL, 10);
        fuel.slots[3] = stack(Material.OAK_LOG, 4);
        fuel.slots[4] = stack(Material.BARRIER, 64);
        assertEquals(10 * 0.1 + 4 * 0.05, FuelTank.stored(fuel.inventory.getContents(), xp()), 1e-9);
    }

    @Test
    void depositsStopAtTheCapacityAndPlayerPointsFollowTheVanillaFormula() {
        FuelTank tank = new FuelTank();
        tank.left = 95.5;
        assertEquals(4, tank.deposit(50, 100), "only whole points that fit");
        assertEquals(99.5, tank.left, 1e-9);
        assertEquals(0, tank.deposit(10, 100));
        assertEquals(7, FuelMachines.pointsOfLevel(0));
        assertEquals(37, FuelMachines.pointsOfLevel(15));
        assertEquals(112, FuelMachines.pointsOfLevel(30));
        assertEquals(1395, FuelMachines.totalPoints(30));
        assertEquals(352, FuelMachines.totalPoints(16));
    }

    // ------------------------------------------------------------------ chunk tickets

    private static final class FakeServer implements ChunkTickets.Server {
        final List<ChunkTickets.ChunkRef> added = new ArrayList<>(), removed = new ArrayList<>();
        @Override public boolean add(ChunkTickets.ChunkRef chunk) { added.add(chunk); return true; }
        @Override public void remove(ChunkTickets.ChunkRef chunk) { removed.add(chunk); }
    }

    private BlockKey loader(int x, int z) {
        return new BlockKey(world, x, 64, z);
    }

    @Test
    void squaresStartAtTheCentreAndLeaveOutForbiddenChunks() {
        List<ChunkTickets.ChunkRef> one = ChunkTickets.square(world, 3, -2, 1, Set.of());
        assertEquals(List.of(new ChunkTickets.ChunkRef(world, 3, -2)), one);
        List<ChunkTickets.ChunkRef> three = ChunkTickets.square(world, 0, 0, 3, Set.of());
        assertEquals(9, three.size());
        assertEquals(new ChunkTickets.ChunkRef(world, 0, 0), three.get(0));
        assertEquals(25, ChunkTickets.square(world, 0, 0, 5, Set.of()).size());
        assertEquals(7, ChunkTickets.square(world, 0, 0, 3, Set.of("1,0", "-1,-1")).size());
    }

    @Test
    void ticketsAreStaggeredSharedAndReleasedWithTheLastHolder() {
        FakeServer server = new FakeServer();
        ChunkTickets tickets = new ChunkTickets(server, 200);
        BlockKey a = loader(0, 0), b = loader(17, 0); // chunks 0,0 and 1,0
        assertEquals(9, tickets.request(a, ChunkTickets.square(world, 0, 0, 3, Set.of())));
        assertEquals(0, server.added.size(), "nothing is loaded inside request()");
        assertEquals(2, tickets.tick(2));
        assertEquals(2, server.added.size(), "two tickets per tick");
        while (tickets.tick(2) > 0) { }
        assertEquals(9, server.added.size());
        assertEquals(9, tickets.placedTickets());
        // the second loader overlaps 6 chunks: only 3 new tickets
        assertEquals(9, tickets.request(b, ChunkTickets.square(world, 1, 0, 3, Set.of())));
        while (tickets.tick(10) > 0) { }
        assertEquals(12, server.added.size());
        assertEquals(12, tickets.heldChunks());
        tickets.release(a);
        assertEquals(3, server.removed.size(), "only the chunks nobody else holds are let go");
        assertEquals(9, tickets.heldChunks());
        tickets.release(b);
        assertEquals(12, server.removed.size());
        assertEquals(0, tickets.heldChunks());
        assertEquals(0, tickets.placedTickets());
    }

    @Test
    void theServerCapStopsNewChunksButKeepsTheCentreFirst() {
        FakeServer server = new FakeServer();
        ChunkTickets tickets = new ChunkTickets(server, 10);
        BlockKey a = loader(0, 0), b = loader(160, 0);
        assertEquals(9, tickets.request(a, ChunkTickets.square(world, 0, 0, 3, Set.of())));
        assertEquals(1, tickets.request(b, ChunkTickets.square(world, 10, 0, 3, Set.of())), "only one chunk left under the cap");
        assertEquals(new ChunkTickets.ChunkRef(world, 10, 0), tickets.chunks(b).get(0), "the loader's own chunk comes first");
        assertEquals(10, tickets.heldChunks());
        tickets.release(a);
        assertEquals(9, tickets.request(b, ChunkTickets.square(world, 10, 0, 3, Set.of())), "freed room is used on the next request");
    }

    @Test
    void aSmallerRangeLetsTheOuterChunksGoAndAPendingTicketIsNeverPlaced() {
        FakeServer server = new FakeServer();
        ChunkTickets tickets = new ChunkTickets(server, 200);
        BlockKey a = loader(0, 0);
        tickets.request(a, ChunkTickets.square(world, 0, 0, 3, Set.of()));
        tickets.tick(1); // only the centre is placed
        tickets.request(a, ChunkTickets.square(world, 0, 0, 1, Set.of()));
        while (tickets.tick(10) > 0) { }
        assertEquals(1, server.added.size(), "the eight queued chunks were dropped before they loaded");
        assertEquals(List.of(), server.removed);
        assertEquals(1, tickets.heldChunks());
    }

    @Test
    void afterARestartTheLoadersAskAgainAndTheTicketsComeBackAFewPerTick() {
        FakeServer server = new FakeServer();
        ChunkTickets before = new ChunkTickets(server, 200);
        before.request(loader(0, 0), ChunkTickets.square(world, 0, 0, 5, Set.of()));
        while (before.tick(4) > 0) { }
        before.releaseAll(); // server stop
        assertEquals(25, server.removed.size());
        FakeServer restarted = new FakeServer();
        ChunkTickets after = new ChunkTickets(restarted, 200);
        after.request(loader(0, 0), ChunkTickets.square(world, 0, 0, 5, Set.of()));
        int ticks = 0;
        while (after.tick(2) > 0) ticks++;
        assertEquals(25, restarted.added.size());
        assertEquals(13, ticks, "25 chunks at 2 per tick: spread over 13 ticks, none loaded at once");
    }

    // ------------------------------------------------------------------ XP burner

    private static XpBurner.Settings burner() {
        return new XpBurner.Settings(MaterialValues.of(XpBurner.DEFAULT_VALUES), 0.0, 0.25, 3.0, 40, 1.28, 1.28, 1000, 1000, 9, 9);
    }

    @Test
    void bulkBlocksGiveFractionsThatAddUp() {
        XpBurner.Settings settings = burner();
        FakeItems.Box input = box(9);
        input.slots[0] = stack(Material.COBBLESTONE, 64);
        input.slots[1] = stack(Material.WHEAT_SEEDS, 64);
        var state = new FuelMachines.State();
        XpBurner.cycle(settings, input.inventory, state, 1.28, 1000);
        assertEquals(1.28, state.xp, 1e-9);
        assertEquals(0, input.count(Material.COBBLESTONE));
        assertEquals(64, input.count(Material.WHEAT_SEEDS));
        XpBurner.cycle(settings, input.inventory, state, 1.28, 1000);
        assertEquals(0, input.count(Material.WHEAT_SEEDS));
    }

    @Test
    void expensiveItemFinishesAcrossCyclesAndRefusedItemStays() {
        var settings = burner();
        var input = box(9);
        input.slots[0] = stack(Material.BARRIER, 1);
        input.slots[1] = stack(Material.DIAMOND_BLOCK, 1);
        var state = new FuelMachines.State();
        XpBurner.cycle(settings, input.inventory, state, 1.28, 1000);
        assertEquals(0, state.xp);
        assertEquals(1.28, state.progress.work());
        for (int i = 0; i < 5; i++) XpBurner.cycle(settings, input.inventory, state, 1.28, 1000);
        assertEquals(6.48, state.xp, 1e-9);
        assertNull(state.progress);
        assertEquals(1, input.count(Material.BARRIER));
    }

    @Test
    void fullStorePausesAndSpeedChangesTheRate() {
        var settings = burner();
        var input = box(9);
        input.slots[0] = stack(Material.DIAMOND, 10);
        var state = new FuelMachines.State();
        state.xp = 999.5;
        XpBurner.cycle(settings, input.inventory, state, 1.28, 1000);
        assertEquals(1000, state.xp);
        assertEquals(9, input.count(Material.DIAMOND));
        XpBurner.cycle(settings, input.inventory, state, 1.28, 1000);
        assertEquals(9, input.count(Material.DIAMOND));
        assertEquals(38.4, XpBurner.xpPerMinute(0.02, 64, 1.28, 40), 1e-9);
        assertEquals(64.8, XpBurner.xpPerMinute(6.48, 64, 1.28, 20), 1e-9);
        assertEquals(2.56, XpBurner.budget(settings, 1), 1e-9);
    }

    @Test
    void migrationUsesOnlyExplicitKeysAndRunsOnce() {
        var config = new org.bukkit.configuration.file.YamlConfiguration();
        config.addDefault("xp-burner.xp-per-cycle", 1.28);
        config.set("xp-burner.parallel", 3);
        config.set("xp-burner.parallel-per-level", 4);
        config.set("xp-burner.xp-per-cycle-per-level", 0.5);
        assertTrue(FuelMachines.migrateParallel(config));
        assertEquals(3.84, config.getDouble("xp-burner.xp-per-cycle"), 1e-9);
        assertEquals(0.5, config.getDouble("xp-burner.xp-per-cycle-per-level"));
        assertFalse(FuelMachines.migrateParallel(config));
    }

    @Test
    void overridesKeepOtherDefaultsAndZeroBeatsFallback() {
        var overrides = new org.bukkit.configuration.file.YamlConfiguration();
        overrides.set("*_seeds", 0.1);
        overrides.set("wheat_seeds", 0);
        overrides.set("future_item", 4);
        var values = MaterialValues.read(overrides, XpBurner.DEFAULT_VALUES);
        assertEquals(0.02, values.value(Material.COBBLESTONE));
        assertEquals(0.1, values.value(Material.BEETROOT_SEEDS));
        assertEquals(0, values.value(Material.WHEAT_SEEDS, 1));
        assertEquals(0, values.value(Material.BARRIER, 1));
    }

    @Test
    void capacityAndInventoryUseSeparateLevels() {
        assertEquals(2000, XpBurner.capacity(burner(), 1));
        assertEquals(9, XpBurner.slots(burner(), 0));
        assertEquals(1000, XpBurner.capacity(burner(), 0));
        assertEquals(18, XpBurner.slots(burner(), 1));
        assertEquals(54, XpBurner.slots(burner(), 10));
    }

    @Test
    void defaultValuesStayBelowWhatVanillaGivesForSmeltingTheSameThing() {
        MaterialValues table = MaterialValues.of(XpBurner.DEFAULT_VALUES);
        // vanilla smelting XP per item: raw iron 0.7, raw gold 1.0, cobblestone to stone 0.1, a log to charcoal 0.15
        assertTrue(table.value(Material.RAW_IRON) <= 0.7);
        assertTrue(table.value(Material.RAW_GOLD) <= 1.0);
        assertTrue(table.value(Material.COBBLESTONE) <= 0.1);
        assertTrue(table.value(Material.OAK_LOG) <= 0.15);
        assertTrue(table.value(Material.WHEAT) <= 0.05, "crop farms must not become XP farms");
    }

    // ------------------------------------------------------------------ mega torch

    @Test
    void theTorchCoversAnUprightCylinderAndTheIndexFindsItByChunk() {
        TorchIndex index = new TorchIndex();
        BlockKey torch = new BlockKey(world, 100, 64, 100);
        index.rebuild(List.of(new TorchIndex.Area(torch, 32)));
        assertNotNull(index.covering(world, 100.5, 64, 131));
        assertNotNull(index.covering(world, 100.5, 32.6, 100.5), "32 blocks down");
        assertNull(index.covering(world, 100.5, 30, 100.5), "below the cylinder");
        assertNull(index.covering(world, 133.6, 64, 100.5), "outside the radius");
        assertNull(index.covering(world, 124, 64, 124), "corner of the square is outside the circle");
        assertNull(index.covering(UUID.randomUUID(), 100, 64, 100), "other world");
        index.rebuild(List.of());
        assertNull(index.covering(world, 100.5, 64, 100.5), "a removed torch stops at once");
        assertEquals(0, index.size());
    }

    @Test
    void onlyNaturalHostileSpawnsAreKeptAway() {
        Set<String> reasons = TorchIndex.reasons(List.of());
        assertTrue(TorchIndex.blocks(reasons, "NATURAL", true, false, false));
        assertTrue(TorchIndex.blocks(reasons, "JOCKEY", true, false, false));
        for (String other : List.of("SPAWNER", "TRIAL_SPAWNER", "RAID", "PATROL", "SPAWNER_EGG", "COMMAND", "CUSTOM", "BREEDING",
                "BUILD_WITHER", "REINFORCEMENTS", "DEFAULT"))
            assertFalse(TorchIndex.blocks(reasons, other, true, false, false), other);
        assertFalse(TorchIndex.blocks(reasons, "NATURAL", false, true, false), "animals are not blocked by default");
        assertTrue(TorchIndex.blocks(reasons, "NATURAL", false, true, true), "unless switched on");
        assertFalse(TorchIndex.blocks(reasons, "NATURAL", false, false, true), "neither hostile nor animal (villagers ...)");
        assertEquals(Set.of("NATURAL", "CHUNK_GEN"), TorchIndex.reasons(List.of("natural", " chunk_gen ")));
    }

    // ------------------------------------------------------------------ hoppers, limits, player mode

    @Test
    void onlyHoppersPointingIntoTheMachineFeedIt() {
        assertTrue(MachineHoppers.points(BlockFace.DOWN, BlockFace.UP), "a hopper above pointing down");
        assertTrue(MachineHoppers.points(BlockFace.SOUTH, BlockFace.NORTH), "a hopper north of it pointing south");
        assertFalse(MachineHoppers.points(BlockFace.DOWN, BlockFace.NORTH), "a side hopper pointing down feeds the block below");
        assertFalse(MachineHoppers.points(BlockFace.NORTH, BlockFace.NORTH), "pointing away");
        assertFalse(MachineHoppers.points(null, BlockFace.UP));
    }

    @Test
    void limitsPerPlayerSpareAdminsAndZeroMeansUnlimited() {
        assertFalse(FuelMachines.overLimit(2, false, 1));
        assertTrue(FuelMachines.overLimit(2, false, 2));
        assertFalse(FuelMachines.overLimit(2, true, 5), "admins are exempt");
        assertFalse(FuelMachines.overLimit(0, false, 99), "0 = unlimited");
    }

    @Test
    void rangeButtonCyclesThroughTheUnlockedSquares() {
        assertEquals(1, FuelMachines.nextSide(1, 1));
        assertEquals(3, FuelMachines.nextSide(1, 5));
        assertEquals(5, FuelMachines.nextSide(3, 5));
        assertEquals(1, FuelMachines.nextSide(5, 5));
    }

    @Test
    void playerModeSpawnsStayUnderTheAreaCapAndOnlyInTheDark() {
        assertEquals(27, LoaderSpawns.cap(9, 3, 24) + 3, "9 chunks x 3 = 27, capped to 24");
        assertEquals(3, LoaderSpawns.cap(1, 3, 24));
        assertEquals(0, LoaderSpawns.cap(9, 0, 24));
        assertTrue(LoaderSpawns.dark(0, 0, 0));
        assertTrue(LoaderSpawns.dark(0, 7, 7));
        assertFalse(LoaderSpawns.dark(1, 0, 7), "any block light stops hostile spawns");
        assertFalse(LoaderSpawns.dark(0, 8, 7), "too bright");
    }

    @Test
    void aChargedAnchorNeverBecomesALoaderAndABeaconBaseNeverATorch() {
        org.bukkit.block.Block anchor = org.mockito.Mockito.mock(org.bukkit.block.Block.class);
        org.bukkit.block.data.type.RespawnAnchor data = org.mockito.Mockito.mock(org.bukkit.block.data.type.RespawnAnchor.class);
        org.mockito.Mockito.when(anchor.getBlockData()).thenReturn(data);
        org.mockito.Mockito.when(data.getCharges()).thenReturn(1);
        assertEquals("chunk-loader.charged", FuelMachines.formingProblem(ComboType.CHUNK_LOADER, anchor));
        org.mockito.Mockito.when(data.getCharges()).thenReturn(0);
        assertNull(FuelMachines.formingProblem(ComboType.CHUNK_LOADER, anchor));

    }

    @Test
    void theMegaTorchIsALavaCauldronOnTwoDiamondBlocks() {
        Material d = Material.DIAMOND_BLOCK;
        assertTrue(ComboType.MEGA_TORCH.matches(Material.LAVA_CAULDRON, d, d), "formed");
        assertFalse(ComboType.MEGA_TORCH.matches(Material.CAULDRON, d, d), "emptied with a bucket");
        assertFalse(ComboType.MEGA_TORCH.matches(Material.WATER_CAULDRON, d, d), "water instead of lava");
        assertFalse(ComboType.MEGA_TORCH.matches(Material.POWDER_SNOW_CAULDRON, d, d));
        assertFalse(ComboType.MEGA_TORCH.matches(Material.LAVA_CAULDRON, Material.AIR, d), "upper diamond block broken");
        assertFalse(ComboType.MEGA_TORCH.matches(Material.LAVA_CAULDRON, d, Material.STONE), "lower diamond block replaced");
        assertTrue(ComboType.MEGA_TORCH.isControl(Material.CAULDRON), "an emptied cauldron keeps the record (owner, upgrades)");
        assertTrue(ComboType.MEGA_TORCH.isControl(Material.WATER_CAULDRON));
        assertFalse(ComboType.MEGA_TORCH.isControl(Material.LANTERN), "the lantern build of the first draft is gone");
        assertEquals(ComboType.MEGA_TORCH, ComboType.detect(mockColumn(Material.LAVA_CAULDRON, d, d)));
        assertNull(ComboType.detect(mockColumn(Material.CAULDRON, d, d)));
    }

    private static org.bukkit.block.Block mockColumn(Material top, Material middle, Material bottom) {
        org.bukkit.block.Block a = org.mockito.Mockito.mock(org.bukkit.block.Block.class), b = org.mockito.Mockito.mock(org.bukkit.block.Block.class),
                c = org.mockito.Mockito.mock(org.bukkit.block.Block.class);
        org.mockito.Mockito.when(a.getType()).thenReturn(top);
        org.mockito.Mockito.when(b.getType()).thenReturn(middle);
        org.mockito.Mockito.when(c.getType()).thenReturn(bottom);
        org.mockito.Mockito.when(a.getRelative(0, -1, 0)).thenReturn(b);
        org.mockito.Mockito.when(a.getRelative(0, -2, 0)).thenReturn(c);
        return a;
    }

    @Test
    void weightedPicksFollowTheWeights() {
        List<LoaderSpawns.Weighted> list = List.of(new LoaderSpawns.Weighted(org.bukkit.entity.EntityType.ZOMBIE, 3),
                new LoaderSpawns.Weighted(org.bukkit.entity.EntityType.SKELETON, 1));
        int zombies = 0;
        for (int roll = 0; roll < 400; roll++) if (LoaderSpawns.pick(list, roll) == org.bukkit.entity.EntityType.ZOMBIE) zombies++;
        assertEquals(300, zombies);
        assertNull(LoaderSpawns.pick(List.of(), 5));
    }
}
