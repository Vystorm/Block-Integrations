package local.blockintegrations;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import Vystorm.vystorm_core.region.Region;
import Vystorm.vystorm_core.region.RegionService;
import Vystorm.vystorm_core.region.RegionShape;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** 2.49.0: automatic vacuums: interval, spreading, time budget, switch, player distance, protection, chests only. */
class VacuumAutomationTest {
    private final UUID worldId = UUID.randomUUID();
    private final World world = mock(World.class);
    private final BlockIntegrations plugin = TestCore.plugin();
    private final ComboManager combos = mock(ComboManager.class);
    private final List<Combo> vacuums = new ArrayList<>();
    private final List<BlockKey> ran = new ArrayList<>();
    private long tick, nanos;
    /** Nanoseconds one run costs on the fake clock. */
    private long runCost;
    private final List<String[]> regions = new ArrayList<>();

    VacuumAutomationTest() {
        when(world.getUID()).thenReturn(worldId);
        when(world.getGameTime()).thenAnswer(call -> tick);
        when(world.getMinHeight()).thenReturn(-64);
        when(world.getMaxHeight()).thenReturn(320);
        when(world.isChunkLoaded(anyInt(), anyInt())).thenReturn(true);
        when(combos.automaticVacuums()).thenAnswer(call -> List.copyOf(vacuums));
        when(combos.combo(any())).thenAnswer(call -> vacuums.stream().filter(c -> c.key.equals(call.getArgument(0))).findFirst().orElse(null));
        when(combos.loadedBlock(any())).thenAnswer(call -> plate(call.getArgument(0)));
    }

    @AfterEach void forgetRegions() {
        for (String[] key : regions) RegionService.get().unregister(key[0], key[1]);
    }

    private Block plate(BlockKey key) {
        Block plate = mock(Block.class), copper = mock(Block.class), below = mock(Block.class);
        when(plate.getType()).thenReturn(Material.HEAVY_WEIGHTED_PRESSURE_PLATE);
        when(plate.getRelative(0, -1, 0)).thenReturn(copper);
        when(plate.getRelative(0, -2, 0)).thenReturn(below);
        when(copper.getType()).thenReturn(Material.COPPER_BLOCK);
        when(below.getType()).thenReturn(Material.STONE);
        when(plate.getWorld()).thenReturn(world);
        when(plate.getLocation()).thenAnswer(call -> new Location(world, key.x(), key.y(), key.z()));
        return plate;
    }

    private Combo vacuum(int x) {
        Combo combo = new Combo(new BlockKey(worldId, x, 64, 0), ComboType.VACUUM, Map.of(), 10);
        combo.owner(UUID.randomUUID());
        combo.automatic(true);
        vacuums.add(combo);
        return combo;
    }

    private VacuumAutomation automation(String yaml) {
        VacuumAutomation automation = new VacuumAutomation(plugin, combos);
        automation.replace((vacuum, plate, chests, now) -> {
            ran.add(vacuum.key);
            nanos += runCost;
            return 3;
        }, () -> nanos, () -> tick);
        YamlConfiguration config = new YamlConfiguration();
        try { config.loadFromString(yaml); } catch (Exception e) { throw new IllegalStateException(e); }
        automation.readSettings(config);
        return automation;
    }

    private void ticks(VacuumAutomation automation, int count) {
        for (int i = 0; i < count; i++) {
            automation.tick();
            tick++;
        }
    }

    @Test void onlyVacuumsOnAllowedPlatesRun() {
        Combo denied = vacuum(1), allowed = vacuum(2);
        plugin.areaFlags = (key, actor, at, tell) -> {
            assertEquals(PluginFlags.Key.VACUUM, key);
            assertNull(actor);
            assertFalse(tell);
            return at.getBlockX() != denied.key.x();
        };
        VacuumAutomation automation = automation("vacuum: {automatic: {interval-ticks: 100}}");
        ticks(automation, 200);
        assertEquals(List.of(allowed.key, allowed.key), ran);
    }

    @Test void eachVacuumRunsOncePerIntervalAtItsOwnSpreadStart() {
        Combo a = vacuum(1), b = vacuum(2), c = vacuum(3);
        VacuumAutomation automation = automation("vacuum: {automatic: {interval-ticks: 100}}");
        ticks(automation, 1000);
        for (Combo combo : List.of(a, b, c)) assertEquals(10, ran.stream().filter(combo.key::equals).count(), combo.key.serialize());
        assertEquals(30, automation.runs());
        assertEquals(90, automation.moved());
        assertTrue(a.lastAutoRun() >= 900, "the dashboard knows the last run");
        assertEquals(3, a.lastAutoMoved());
        Set<Long> starts = new HashSet<>();
        for (Combo combo : List.of(a, b, c)) starts.add(VacuumAutomation.Schedule.stagger(combo.key, 100));
        assertEquals(3, starts.size(), "the first runs are spread over the interval");
        for (long start : starts) assertTrue(start >= 0 && start < 100);
    }

    @Test void theIntervalHasASensibleMinimumAndDefault() {
        assertEquals(20, automation("vacuum: {automatic: {interval-ticks: 1}}").intervalTicks());
        assertEquals(100, automation("x: 1").intervalTicks(), "default every 5 seconds");
        assertEquals(12000, automation("vacuum: {automatic: {interval-ticks: 999999}}").intervalTicks());
        assertEquals(5, automation("x: 1").maxPerPlayer());
        assertEquals(0.0D, automation("x: 1").playerDistance(), "owner online is not required, a loaded chunk is");
        assertEquals(2_000_000L, automation("x: 1").budgetNanos());
    }

    @Test void theTimeBudgetStopsATickAndTheRestRunsNext() {
        for (int x = 0; x < 10; x++) vacuum(x * 16);
        VacuumAutomation automation = automation("vacuum: {automatic: {interval-ticks: 20, max-millis-per-tick: 2.0}}");
        runCost = 1_000_000L; // 1 ms per run: two runs fit into one tick
        for (Combo combo : vacuums) automationDueNow(automation, combo);
        automation.tick();
        assertEquals(2, ran.size(), "a tick stops when its budget is used");
        assertTrue(automation.deferred() >= 1);
        tick++;
        automation.tick();
        assertEquals(4, ran.size(), "the waiting ones run next");
        for (int i = 0; i < 5; i++) { tick++; automation.tick(); }
        assertEquals(10, new HashSet<>(ran).size(), "everyone got its turn");
        assertEquals(10, ran.size(), "and nobody twice within the interval");
    }

    @Test void noMoreThanTheRunCapPerTick() {
        for (int x = 0; x < 40; x++) vacuum(x * 16);
        VacuumAutomation automation = automation("vacuum: {automatic: {interval-ticks: 20}}");
        for (Combo combo : vacuums) automationDueNow(automation, combo);
        automation.tick();
        assertEquals(VacuumAutomation.MAX_RUNS_PER_TICK, ran.size());
    }

    /** Makes the vacuum due at the current tick (as after its first spread run). */
    private void automationDueNow(VacuumAutomation automation, Combo combo) {
        try {
            var field = VacuumAutomation.class.getDeclaredField("schedule");
            field.setAccessible(true);
            VacuumAutomation.Schedule schedule = (VacuumAutomation.Schedule) field.get(automation);
            schedule.ran(combo.key, tick - automation.intervalTicks(), automation.intervalTicks());
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException(failure);
        }
    }

    @Test void theSwitchOffStopsEveryRunAndKeepsTheFlags() throws Exception {
        Combo a = vacuum(1);
        VacuumAutomation automation = automation("x: 1");
        var switches = BlockIntegrations.class.getDeclaredField("switches");
        switches.setAccessible(true);
        switches.set(plugin, Feature.Switches.without(Feature.VACUUM_AUTO));
        ticks(automation, 500);
        assertEquals(List.of(), ran);
        assertFalse(automation.on());
        assertTrue(a.automatic(), "the owner's choice stays saved");
        switches.set(plugin, Feature.Switches.without(Feature.VACUUM));
        assertFalse(automation.on(), "automatic needs the vacuum itself");
        switches.set(plugin, Feature.Switches.without());
        ticks(automation, 200);
        assertFalse(ran.isEmpty(), "on again: runs again");
    }

    @Test void manualVacuumsAndUnloadedOnesNeverRun() {
        Combo manual = vacuum(1);
        manual.automatic(false);
        Combo far = vacuum(2);
        when(combos.loadedBlock(far.key)).thenReturn(null);
        VacuumAutomation automation = automation("x: 1");
        ticks(automation, 300);
        assertEquals(List.of(), ran);
        assertTrue(automation.skippedUnloaded() >= 2);
    }

    @Test void withAPlayerDistanceItRunsOnlyWhileSomeoneIsNear() {
        vacuum(1);
        Player player = mock(Player.class);
        Location[] at = {new Location(world, 500, 64, 0)};
        when(player.getLocation()).thenAnswer(call -> at[0]);
        when(world.getPlayers()).thenReturn(List.of(player));
        VacuumAutomation automation = automation("vacuum: {automatic: {player-distance: 32}}");
        ticks(automation, 300);
        assertEquals(List.of(), ran);
        assertTrue(automation.skippedNoPlayer() >= 2);
        at[0] = new Location(world, 10, 64, 0);
        ticks(automation, 200);
        assertFalse(ran.isEmpty());
    }

    @Test void theLimitAppliesToPlayersButNotToAdminsAndZeroMeansNone() {
        VacuumAutomation automation = automation("vacuum: {automatic: {max-per-player: 2}}");
        assertFalse(automation.limitReached(false, 1));
        assertTrue(automation.limitReached(false, 2));
        assertFalse(automation.limitReached(true, 50));
        assertFalse(automation("vacuum: {automatic: {max-per-player: 0}}").limitReached(false, 1000));
    }

    // ---- what one run takes and where it goes

    @Test void itemsInAProtectedAreaStayWhenTheVacuumStandsOutside() {
        Region spawn = Region.of("spawn", "vprotect.spawn", new RegionShape.Box(worldId, 0, -64, 0, 10, 320, 10))
                .withFlags(Map.of("build", false));
        RegionService.get().register(null, spawn);
        regions.add(new String[] {"spawn", "vprotect.spawn"});
        Item inside = item(8, 5, Material.WHEAT), outside = item(14, 5, Material.WHEAT);
        when(world.getNearbyEntities(any(Location.class), anyDouble(), anyDouble(), anyDouble())).thenReturn(List.of(inside, outside));
        Block copper = mock(Block.class);
        when(copper.getWorld()).thenReturn(world);
        when(copper.getLocation()).thenAnswer(call -> new Location(world, 13, 63, 5));
        assertEquals(List.of(outside), BlockIntegrations.droppedItems(TestCore.api(), copper, 10));
        when(copper.getLocation()).thenAnswer(call -> new Location(world, 5, 63, 5));
        assertEquals(2, BlockIntegrations.droppedItems(TestCore.api(), copper, 10).size(), "a vacuum placed inside by staff keeps working there");
        when(inside.getOwner()).thenReturn(UUID.randomUUID());
        when(outside.getThrower()).thenReturn(UUID.randomUUID());
        when(outside.getTicksLived()).thenReturn(39, 40);
        assertTrue(BlockIntegrations.droppedItems(TestCore.api(), copper, 10).isEmpty());
        assertEquals(List.of(outside), BlockIntegrations.droppedItems(TestCore.api(), copper, 10));
    }

    @Test void itemsGoOnlyIntoAllowedChestsThatAlreadyHoldTheSameItem() {
        Item wheat = item(1, 1, Material.WHEAT), dirt = item(2, 1, Material.DIRT);
        FakeItems.Box sample = FakeItems.box(27), empty = FakeItems.box(27), locked = FakeItems.box(27);
        sample.slots[0] = FakeItems.stack(Material.WHEAT, 1);
        locked.slots[0] = FakeItems.stack(Material.DIRT, 1);
        List<BlockIntegrations.ChestTarget> targets = List.of(
                new BlockIntegrations.ChestTarget(locked.inventory, 1, "locked", null),
                new BlockIntegrations.ChestTarget(empty.inventory, 2, "empty", null),
                new BlockIntegrations.ChestTarget(sample.inventory, 3, "sample", null));
        Set<String> used = new HashSet<>();
        int moved = BlockIntegrations.moveIntoChests(List.of(wheat, dirt), targets, inventory -> inventory != locked.inventory, used);
        assertEquals(10, moved, "the wheat moved");
        assertEquals(11, sample.count(Material.WHEAT));
        assertTrue(empty.inventory.isEmpty(), "a chest without a sample stays empty");
        assertEquals(1, locked.count(Material.DIRT), "a refused chest gets nothing");
        verify(wheat).remove();
        verify(dirt, never()).remove();
        assertEquals(Set.of("sample"), used);
    }

    private Item item(int x, int z, Material type) {
        Item item = mock(Item.class);
        ItemStack stack = FakeItems.stack(type, 10);
        when(item.isValid()).thenReturn(true);
        when(item.getItemStack()).thenReturn(stack);
        when(item.getLocation()).thenAnswer(call -> new Location(world, x + .5, 64, z + .5));
        return item;
    }
}
