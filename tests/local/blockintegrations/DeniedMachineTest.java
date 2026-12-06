package local.blockintegrations;

import java.io.File;
import java.lang.reflect.Field;
import java.util.*;
import local.blockintegrations.PluginFlags.Key;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.event.block.*;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.EquipmentSlot;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.MockedStatic;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DeniedMachineTest {
    private final BlockIntegrations plugin = TestCore.plugin();
    private final World world = mock(World.class);
    private final BlockKey key = new BlockKey(UUID.randomUUID(), 4, 70, 9);
    private final Location at = new Location(world, key.x(), key.y(), key.z());
    private final Player player = mock(Player.class);
    private final Block control = mock(Block.class);
    private final Block below = mock(Block.class);
    private final Block bottom = mock(Block.class);
    private final List<Key> checked = new ArrayList<>();
    private MockedStatic<Bukkit> bukkit;

    @BeforeEach void setup() {
        when(plugin.getName()).thenReturn("BlockIntegrations");
        when(plugin.getDataFolder()).thenReturn(new File("build"));
        when(world.getUID()).thenReturn(key.worldId());
        when(world.isChunkLoaded(anyInt(), anyInt())).thenReturn(true);
        when(world.getMaxHeight()).thenReturn(320);
        when(world.getBlockAt(key.x(), key.y(), key.z())).thenReturn(control);
        when(world.getBlockAt(key.x(), key.y() - 1, key.z())).thenReturn(below);
        when(control.getRelative(0, 0, 0)).thenReturn(control);
        when(control.getRelative(0, -1, 0)).thenReturn(below);
        when(control.getRelative(0, -2, 0)).thenReturn(bottom);
        when(control.getWorld()).thenReturn(world);
        when(control.getX()).thenReturn(key.x());
        when(control.getY()).thenReturn(key.y());
        when(control.getZ()).thenReturn(key.z());
        when(control.getLocation()).thenAnswer(call -> at.clone());
        when(player.getWorld()).thenReturn(world);
        when(player.getLocation()).thenAnswer(call -> at.clone().add(.5, 1, .5));
        when(player.hasPermission(anyString())).thenReturn(true);
        when(player.getUniqueId()).thenReturn(UUID.randomUUID());
        bukkit = mockStatic(Bukkit.class);
        bukkit.when(() -> Bukkit.getWorld(key.worldId())).thenReturn(world);
        plugin.areaFlags = (flag, actor, location, tell) -> {
            assertEquals(at, location);
            checked.add(flag);
            return false;
        };
    }

    @AfterEach void finish() { bukkit.close(); }

    private void layout(ComboType type) {
        Material[] blocks = type.layout();
        when(control.getType()).thenReturn(blocks[0]);
        when(below.getType()).thenReturn(blocks[1]);
        when(bottom.getType()).thenReturn(blocks.length == 3 ? blocks[2] : Material.STONE);
    }

    private static Field field(Object object, String name) throws Exception {
        Field field = object.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static Object run(Object object, String name, Class<?>[] types, Object... args) throws Exception {
        var method = object.getClass().getDeclaredMethod(name, types);
        method.setAccessible(true);
        return method.invoke(object, args);
    }

    @SuppressWarnings("unchecked")
    private Combo install(ComboManager manager, ComboType type) throws Exception {
        layout(type);
        Combo combo = new Combo(key, type, Map.of(), 10);
        ((Map<BlockKey, Combo>) field(manager, "combos").get(manager)).put(key, combo);
        return combo;
    }

    @Test void deniedComboPlacementIsCancelled() {
        layout(ComboType.HARVESTER);
        var manager = new ComboManager(plugin);
        var place = mock(BlockPlaceEvent.class);
        when(place.getBlockPlaced()).thenReturn(control);
        when(place.getPlayer()).thenReturn(player);
        manager.onHealBlockPlace(place);
        verify(place).setCancelled(true);
        assertEquals(List.of(Key.COMBOS), checked);
        assertEquals(0, manager.comboCount());
    }

    @ParameterizedTest @EnumSource(value = ComboType.class, names = {"SORTER", "VACUUM", "LAUNCHER", "BOOSTER", "FLOAT_LAUNCHER"})
    void deniedMovementLeavesPlayerAndInventoryAlone(ComboType type) throws Exception {
        layout(type);
        // The movement listener normally gets these maps from the JavaPlugin constructor.
        for (String map : List.of("lastLaunchTick", "lastActivationTick", "lastBoosterTick", "boosterChecks", "lastFloatLaunchTick"))
            field(plugin, map).set(plugin, new HashMap<>());
        field(plugin, "airbornePlayers").set(plugin, new HashSet<>(Set.of(player.getUniqueId())));
        doCallRealMethod().when(plugin).onPlayerMove(any());
        when(plugin.on(any())).thenReturn(false);
        Feature feature = switch (type) {
            case FLOAT_LAUNCHER -> Feature.FLOAT_LIFT;
            default -> Feature.valueOf(type.name());
        };
        when(plugin.on(feature)).thenReturn(true);
        when(world.getBlockAt(any(Location.class))).thenReturn(control);
        when(player.getLocation()).thenAnswer(call -> at.clone());
        when(player.isOnGround()).thenReturn(type != ComboType.LAUNCHER);
        if (type == ComboType.LAUNCHER) field(plugin, "airbornePlayers").set(plugin, new HashSet<>());
        when(player.isSprinting()).thenReturn(true);
        plugin.onPlayerMove(new PlayerMoveEvent(player, at, at.clone().add(.2, .1, 0)));
        assertEquals(List.of(Key.valueOf(feature.name())), checked);
        verify(player, never()).setVelocity(any());
        verify(player, never()).addPotionEffect(any(), anyBoolean());
        verify(player, never()).getInventory();
    }

    @ParameterizedTest @EnumSource(value = ComboType.class, names = {"HEAL", "HARVESTER", "XP_COLLECTOR", "WARP_PAD"})
    void deniedComboCannotAct(ComboType type) throws Exception {
        ComboManager manager = new ComboManager(plugin);
        install(manager, type);
        switch (type) {
            case HEAL -> {
                field(manager, "healAuraRadius").setInt(manager, 4);
                assertNull(run(manager, "findHealingAura", new Class<?>[]{Player.class}, player));
            }
            case HARVESTER -> {
                run(manager, "harvestCrops", new Class<?>[0]);
                assertTrue(((Map<?, ?>) field(manager, "nextHarvest").get(manager)).isEmpty());
            }
            case XP_COLLECTOR -> {
                run(manager, "collectXp", new Class<?>[0]);
                verify(world, never()).getNearbyEntities(any(), anyDouble(), anyDouble(), anyDouble());
            }
            case WARP_PAD -> {
                field(manager, "warpPadsEnabled").setBoolean(manager, true);
                Block feet = mock(Block.class);
                when(world.getBlockAt(any(Location.class))).thenReturn(feet);
                when(feet.getRelative(0, -1, 0)).thenReturn(control);
                manager.onWarpSneak(new PlayerToggleSneakEvent(player, true));
                assertTrue(((Map<?, ?>) field(manager, "nextWarpPrompt").get(manager)).isEmpty());
            }
            default -> throw new AssertionError(type);
        }
        Key expected = type == ComboType.HEAL ? Key.HEAL_BLOCK : type == ComboType.WARP_PAD ? Key.WARP_PADS : Key.valueOf(type.name());
        assertEquals(List.of(expected), checked);
    }

    @ParameterizedTest @EnumSource(value = ComboType.class, names = {"CHUNK_LOADER", "XP_BURNER", "MEGA_TORCH", "ITEM_LIFT", "MOB_GRIPPER"})
    void deniedMachineSkipsItsScheduledWork(ComboType type) throws Exception {
        ComboManager manager = new ComboManager(plugin);
        Combo combo = install(manager, type);
        FuelMachines fuel = manager.fuelMachines();
        LiftGripper lifts = manager.liftGripper();
        switch (type) {
            case CHUNK_LOADER -> {
                field(fuel, "loaderOn").setBoolean(fuel, true);
                run(fuel, "loaderSecond", new Class<?>[]{Combo.class}, combo);
                assertEquals("switched-off", ((FuelMachines.State) run(fuel, "state", new Class<?>[]{BlockKey.class}, key)).status);
            }
            case MEGA_TORCH -> {
                field(fuel, "torchOn").setBoolean(fuel, true);
                assertNull(run(fuel, "torchSecond", new Class<?>[]{Combo.class}, combo));
            }
            case XP_BURNER -> {
                field(fuel, "burnerOn").setBoolean(fuel, true);
                run(fuel, "hopperPass", new Class<?>[0]);
                verify(control, never()).getRelative(any(BlockFace.class));
            }
            case ITEM_LIFT -> {
                field(lifts, "liftOn").setBoolean(lifts, true);
                run(lifts, "liftPass", new Class<?>[0]);
                assertEquals(0, lifts.liftTrips);
            }
            case MOB_GRIPPER -> {
                run(lifts, "grip", new Class<?>[]{Combo.class}, combo);
                verify(world, never()).getNearbyEntities(any(), anyDouble(), anyDouble(), anyDouble(), any());
            }
            default -> throw new AssertionError(type);
        }
        assertEquals(List.of(Key.valueOf(type.name())), checked);
    }

    @Test void deniedTowerDoesNotRegister() throws Exception {
        TowerManager towers = new TowerManager(plugin);
        try (var types = mockStatic(TowerType.class)) {
            types.when(() -> TowerType.detect(control)).thenReturn(TowerType.ARCHER);
            assertNull(run(towers, "recognize", new Class<?>[]{Block.class, UUID.class}, control, player.getUniqueId()));
        }
        assertEquals(0, towers.towerCount());
        assertEquals(List.of(Key.TOWERS), checked);
    }

    @Test void deniedTrapLeavesItsPistonAlone() throws Exception {
        var traps = new TrapManager(plugin);
        field(traps, "traps").set(traps, Map.of(key, mock(TrapManager.Entry.class)));
        var event = mock(BlockPistonExtendEvent.class);
        when(event.getBlock()).thenReturn(control);
        traps.piston(event);
        verify(event, never()).setCancelled(true);
        assertEquals(List.of(Key.TRAPS), checked);
    }

    @Test void deniedFurnaceKeepsVanillaBurnTime() throws Exception {
        FurnaceManager furnaces = mock(FurnaceManager.class, CALLS_REAL_METHODS);
        field(furnaces, "plugin").set(furnaces, plugin);
        field(furnaces, "enabled").setBoolean(furnaces, true);
        var event = mock(FurnaceBurnEvent.class);
        when(event.getBlock()).thenReturn(control);
        furnaces.onFuelEfficiency(event);
        verify(event, never()).setBurnTime(anyInt());
        assertEquals(List.of(Key.FURNACE_UPGRADES), checked);
    }

    @Test void deniedWorkstationKeepsVanillaFuelPower() throws Exception {
        WorkstationManager stations = mock(WorkstationManager.class, CALLS_REAL_METHODS);
        field(stations, "plugin").set(stations, plugin);
        field(stations, "brewing").setBoolean(stations, true);
        when(control.getType()).thenReturn(Material.BREWING_STAND);
        var event = mock(BrewingStandFuelEvent.class);
        when(event.getBlock()).thenReturn(control);
        stations.fuel(event);
        verify(event, never()).setFuelPower(anyInt());
        assertEquals(List.of(Key.WORKSTATIONS), checked);
    }

    @Test void deniedAnvilClickRemainsVanilla() throws Exception {
        AnvilManager anvils = mock(AnvilManager.class, CALLS_REAL_METHODS);
        field(anvils, "plugin").set(anvils, plugin);
        field(anvils, "enabled").setBoolean(anvils, true);
        when(control.getType()).thenReturn(Material.ANVIL);
        var event = new PlayerInteractEvent(player, Action.RIGHT_CLICK_BLOCK, null, control, BlockFace.UP, EquipmentSlot.HAND);
        anvils.interact(event);
        assertTrue(checked.isEmpty(), "ordinary use goes straight to vanilla");
        assertNotEquals(org.bukkit.event.Event.Result.DENY, event.useInteractedBlock());
        when(player.isSneaking()).thenReturn(true);
        anvils.interact(event);
        assertNotEquals(org.bukkit.event.Event.Result.DENY, event.useInteractedBlock());
        verify(player, never()).openInventory(any(org.bukkit.inventory.Inventory.class));
        assertEquals(List.of(Key.ANVILS), checked);
    }

    @Test void grenadeCannotModifyADeniedCell() {
        var grenades = new Grenades(plugin);
        when(player.isOnline()).thenReturn(true);
        var impact = new Grenades.Impact(GrenadeType.FILL_DIRT, world, 0, 70, 0, player);
        assertFalse(grenades.mayChange(impact, control, Material.DIRT));
        assertEquals(List.of(Key.GRENADES), checked);
    }
}
