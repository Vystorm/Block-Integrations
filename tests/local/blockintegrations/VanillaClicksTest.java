package local.blockintegrations;

import Vystorm.vystorm_core.lang.Lang;
import Vystorm.vystorm_core.region.RegionService;
import Vystorm.vystorm_core.schedule.TaskGroup;
import java.lang.reflect.Field;
import java.nio.file.Path;
import java.util.*;
import java.util.function.Consumer;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Sneak + item in hand belongs to vanilla (a hopper is placed against a furnace), the empty hand keeps the menu. */
class VanillaClicksTest {
    @TempDir Path directory;

    private static ItemStack item(Material type) {
        ItemStack item = mock(ItemStack.class);
        when(item.getType()).thenReturn(type);
        when(item.getAmount()).thenReturn(1);
        return item;
    }

    private static Player player(boolean sneaking) {
        Player player = mock(Player.class);
        when(player.isSneaking()).thenReturn(sneaking);
        when(player.getUniqueId()).thenReturn(UUID.randomUUID());
        when(player.hasPermission(anyString())).thenReturn(true);
        return player;
    }

    // ---- the rule itself ----------------------------------------------------------------------------------------

    @Test void sneakWithAnItemInTheMainHandIsVanilla() {
        for (Material held : List.of(Material.HOPPER, Material.CHEST, Material.STONE, Material.WATER_BUCKET, Material.BUCKET,
                Material.LAVA_BUCKET, Material.FLINT_AND_STEEL, Material.FIRE_CHARGE, Material.PIG_SPAWN_EGG, Material.MINECART,
                Material.OAK_BOAT, Material.BONE_MEAL, Material.RED_DYE, Material.GLOW_INK_SAC, Material.REDSTONE,
                Material.WHEAT_SEEDS, Material.ARMOR_STAND, Material.ITEM_FRAME, Material.IRON_AXE, Material.DIAMOND_SWORD))
            assertTrue(VanillaClicks.leaveToVanilla(player(true), EquipmentSlot.HAND, item(held), null), held.name());
    }

    @Test void sneakWithAnEmptyHandKeepsThePluginGesture() {
        assertFalse(VanillaClicks.leaveToVanilla(player(true), EquipmentSlot.HAND, null, null));
        assertFalse(VanillaClicks.leaveToVanilla(player(true), EquipmentSlot.HAND, item(Material.AIR), null));
        ItemStack none = item(Material.HOPPER);
        when(none.getAmount()).thenReturn(0);
        assertFalse(VanillaClicks.leaveToVanilla(player(true), EquipmentSlot.HAND, none, null));
    }

    @Test void plainRightClickIsThePluginsWhateverTheHandHolds() {
        assertFalse(VanillaClicks.leaveToVanilla(player(false), EquipmentSlot.HAND, item(Material.HOPPER), null));
        assertFalse(VanillaClicks.leaveToVanilla(player(false), EquipmentSlot.HAND, null, null));
    }

    @Test void offHandClicksAreNeverHandledSoOneClickActsOnce() {
        assertTrue(VanillaClicks.leaveToVanilla(player(true), EquipmentSlot.OFF_HAND, null, null));
        assertTrue(VanillaClicks.leaveToVanilla(player(false), EquipmentSlot.OFF_HAND, item(Material.HOPPER), null));
        assertTrue(VanillaClicks.leaveToVanilla(player(false), null, null, null));
    }

    // ---- every handler that opens a menu or acts on a right-clicked block -------------------------------------------

    private record Handler(String name, Class<?> type, String flag, Consumer<Object[]> call) {}

    private static final List<Handler> HANDLERS = List.of(
            new Handler("furnace", FurnaceManager.class, "enabled", a -> ((FurnaceManager) a[0]).onFurnaceInteract((PlayerInteractEvent) a[1])),
            new Handler("combo", ComboManager.class, "tracking", a -> ((ComboManager) a[0]).onComboInteract((PlayerInteractEvent) a[1])),
            new Handler("tower", TowerManager.class, "enabled", a -> ((TowerManager) a[0]).onTowerInteract((PlayerInteractEvent) a[1])),
            new Handler("anvil", AnvilManager.class, "enabled", a -> ((AnvilManager) a[0]).interact((PlayerInteractEvent) a[1])),
            new Handler("trap", TrapManager.class, "enabled", a -> ((TrapManager) a[0]).interact((PlayerInteractEvent) a[1])),
            new Handler("workstation", WorkstationManager.class, null, a -> ((WorkstationManager) a[0]).interact((PlayerInteractEvent) a[1])));

    /** A manager without its constructor, switched on, with the fields the first lines of its handler read. */
    private static Object manager(Handler handler) throws ReflectiveOperationException {
        Object manager = mock(handler.type(), CALLS_REAL_METHODS);
        if (handler.flag() != null) set(handler.type(), manager, handler.flag(), true);
        if (handler.type() == ComboManager.class) set(handler.type(), manager, "combos", new HashMap<>());
        return manager;
    }

    private static void set(Class<?> type, Object target, String name, Object value) throws ReflectiveOperationException {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private static PlayerInteractEvent click(Player player, EquipmentSlot hand, ItemStack item, Block block) {
        PlayerInteractEvent event = mock(PlayerInteractEvent.class);
        when(event.getPlayer()).thenReturn(player);
        when(event.getHand()).thenReturn(hand);
        when(event.getItem()).thenReturn(item);
        when(event.getAction()).thenReturn(Action.RIGHT_CLICK_BLOCK);
        when(event.getClickedBlock()).thenReturn(block);
        return event;
    }

    private static Block block(Material type) {
        World world = mock(World.class);
        when(world.getUID()).thenReturn(UUID.randomUUID());
        Block block = mock(Block.class);
        when(block.getType()).thenReturn(type);
        when(block.getWorld()).thenReturn(world);
        when(block.getRelative(anyInt(), anyInt(), anyInt())).thenReturn(block);
        return block;
    }

    /** The menu blocks, a sorter's plate and a plain chest a hopper is attached to: sneak + hopper never reaches them. */
    @Test void sneakWithAHopperLeavesEveryHandlerAndEveryMenuBlockToVanilla() throws ReflectiveOperationException {
        List<Material> clicked = List.of(Material.FURNACE, Material.BLAST_FURNACE, Material.SMOKER, Material.BREWING_STAND,
                Material.CAMPFIRE, Material.SOUL_CAMPFIRE, Material.ANVIL, Material.CHIPPED_ANVIL, Material.DAMAGED_ANVIL,
                Material.STONE_BUTTON, Material.LIGHT_WEIGHTED_PRESSURE_PLATE, Material.HEAVY_WEIGHTED_PRESSURE_PLATE,
                Material.COMPOSTER, Material.ENCHANTING_TABLE, Material.LODESTONE, Material.SLIME_BLOCK, Material.HONEY_BLOCK,
                Material.CHEST, Material.TRAPPED_CHEST, Material.DISPENSER, Material.TARGET);
        for (Handler handler : HANDLERS) for (Material type : clicked) {
            Object manager = manager(handler);
            Block block = block(type);
            Player player = player(true);
            PlayerInteractEvent event = click(player, EquipmentSlot.HAND, item(Material.HOPPER), block);
            handler.call().accept(new Object[] {manager, event});
            String row = handler.name() + " on " + type;
            verify(event, never().description(row + ": cancelled")).setCancelled(anyBoolean());
            verify(event, never().description(row + ": block use changed")).setUseInteractedBlock(any());
            verify(event, never().description(row + ": item use changed")).setUseItemInHand(any());
            verifyNoInteractions(block);
            verify(player, never().description(row + ": permission asked")).hasPermission(anyString());
        }
    }

    /** Control: the same click with an empty hand still reaches each handler's own checks (it reads the block). */
    @Test void sneakWithAnEmptyHandStillReachesEveryHandler() throws ReflectiveOperationException {
        for (Handler handler : HANDLERS) {
            Object manager = manager(handler);
            Block block = block(Material.STONE);
            PlayerInteractEvent event = click(player(true), EquipmentSlot.HAND, null, block);
            handler.call().accept(new Object[] {manager, event});
            verify(block, atLeastOnce().description(handler.name() + " never looked at the block")).getType();
        }
    }

    @Test void offHandClicksNeverReachAHandler() throws ReflectiveOperationException {
        for (Handler handler : HANDLERS) for (boolean sneaking : new boolean[] {true, false}) {
            Object manager = manager(handler);
            Block block = block(Material.FURNACE);
            PlayerInteractEvent event = click(player(sneaking), EquipmentSlot.OFF_HAND, null, block);
            handler.call().accept(new Object[] {manager, event});
            verify(event, never().description(handler.name() + ": off hand cancelled")).setCancelled(anyBoolean());
            verifyNoInteractions(block);
        }
    }

    // ---- one handler end to end: a trap button (plain click fires, sneak click opens the settings) ------------------

    @Test void trapButtonSneakHopperPlacesSneakEmptyOpensPlainClickActs() {
        var f = new TrapStructureTest.Fixture(BlockFace.UP, Material.PISTON);
        var plugin = mock(BlockIntegrations.class, RETURNS_DEEP_STUBS);
        Lang lang = mock(Lang.class);
        when(plugin.getDataFolder()).thenReturn(directory.toFile());
        when(plugin.getConfig()).thenReturn(new YamlConfiguration());
        when(plugin.lang()).thenReturn(lang);
        when(plugin.getName()).thenReturn("BlockIntegrations");
        when(plugin.isEnabled()).thenReturn(true);
        when(f.world.getNearbyEntities(any(Location.class), anyDouble(), anyDouble(), anyDouble())).thenReturn(List.of());
        RegionService regions = mock(RegionService.class);
        when(regions.at(any())).thenReturn(List.of());
        when(regions.top(any(), eq("city"))).thenReturn(Optional.empty());
        try (var groups = mockStatic(TaskGroup.class); var service = mockStatic(RegionService.class); var bukkit = mockStatic(Bukkit.class)) {
            bukkit.when(() -> Bukkit.getWorld(f.world.getUID())).thenReturn(f.world);
            groups.when(() -> TaskGroup.of(plugin, "BlockIntegrations/Traps")).thenReturn(mock(TaskGroup.class));
            service.when(RegionService::get).thenReturn(regions);
            TrapManager manager = new TrapManager(plugin);
            manager.reloadSettings();
            var stages = Vystorm.vystorm_core._coreMethods.eventRegulator.EventStageTesting.detached();
            manager.handleSharedEvents(stages.stages());
            Player player = player(true);

            // sneak + hopper: vanilla places the hopper against the button's block; the trap is not even registered
            var hopper = stages.fire(new PlayerInteractEvent(player, Action.RIGHT_CLICK_BLOCK, item(Material.HOPPER), f.button, BlockFace.UP));
            assertFalse(hopper.isCancelled());
            assertNotEquals(org.bukkit.event.Event.Result.DENY, hopper.useInteractedBlock());
            assertNotEquals(org.bukkit.event.Event.Result.DENY, hopper.useItemInHand());
            verify(lang, never()).send(any(), eq("trap.registered"), any(Object[].class));

            // sneak + empty hand: the plugin's gesture (register, settings)
            var empty = stages.fire(new PlayerInteractEvent(player, Action.RIGHT_CLICK_BLOCK, null, f.button, BlockFace.UP));
            assertTrue(empty.isCancelled());
            verify(lang).send(eq(player), eq("trap.registered"), any(Object[].class));

            // the off-hand twin of a click does nothing a second time
            var offHand = stages.fire(new PlayerInteractEvent(player, Action.RIGHT_CLICK_BLOCK, null, f.button, BlockFace.UP, EquipmentSlot.OFF_HAND));
            assertFalse(offHand.isCancelled());

            // plain click with a hopper in hand: fires the trap as before (no target here), the click stays the plugin's
            when(player.isSneaking()).thenReturn(false);
            var plain = stages.fire(new PlayerInteractEvent(player, Action.RIGHT_CLICK_BLOCK, item(Material.HOPPER), f.button, BlockFace.UP));
            assertTrue(plain.isCancelled());
            verify(lang).send(eq(player), eq("trap.no-target"));
        }
    }
}
