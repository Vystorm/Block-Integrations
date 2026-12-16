package local.blockintegrations;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import Vystorm.vystorm_core._uiMethods.autoGui.GuiCallbacks;
import Vystorm.vystorm_core.lang.Lang;
import Vystorm.vystorm_core.schedule.TaskGroup;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.Levelled;
import org.bukkit.entity.Player;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedStatic;

/**
 * 2.49.0 at the machine: a plain right-click with an empty hand on a harvester opens its storage (and nothing else
 * changes for other clicks); the owner switches a vacuum's automatic mode within the switch and the per-player limit.
 */
class ComboStorageClickTest {
    @TempDir Path directory;

    private final UUID worldId = UUID.randomUUID();
    private final World world = mock(World.class);
    private final BlockIntegrations plugin = TestCore.plugin();
    private final Lang lang = mock(Lang.class);
    private final Player owner = player(), stranger = player();
    private FakeItems.Box opened;

    ComboStorageClickTest() {
        when(plugin.getDataFolder()).thenAnswer(call -> directory.toFile());
        when(plugin.lang()).thenReturn(lang);
        when(world.getUID()).thenReturn(worldId);
        when(world.isChunkLoaded(anyInt(), anyInt())).thenReturn(true);
    }

    private Player player() {
        Player player = mock(Player.class);
        UUID id = UUID.randomUUID();
        when(player.getUniqueId()).thenReturn(id);
        when(player.isOnline()).thenReturn(true);
        when(player.hasPermission("blockintegrations.combos")).thenReturn(true);
        when(player.getLocation()).thenAnswer(call -> new Location(world, 1, 64, 1));
        return player;
    }

    private interface Body {
        void run(ComboManager manager, Map<BlockKey, Combo> machines, TaskGroup tasks) throws Exception;
    }

    @SuppressWarnings("unchecked")
    private void withManager(Body body) throws Exception {
        TaskGroup tasks = mock(TaskGroup.class);
        when(tasks.now(any())).thenAnswer(call -> { ((Runnable) call.getArgument(0)).run(); return null; });
        when(tasks.entity(any(), any())).thenAnswer(call -> { ((Runnable) call.getArgument(1)).run(); return null; });
        try (MockedStatic<TaskGroup> groups = mockStatic(TaskGroup.class); MockedStatic<Bukkit> bukkit = mockStatic(Bukkit.class);
             MockedStatic<ChatLinks> links = mockStatic(ChatLinks.class)) {
            groups.when(() -> TaskGroup.of(any(), anyString())).thenReturn(tasks);
            bukkit.when(() -> Bukkit.getWorld(worldId)).thenReturn(world);
            org.bukkit.OfflinePlayer offline = mock(org.bukkit.OfflinePlayer.class);
            when(offline.getName()).thenReturn("Owner");
            bukkit.when(() -> Bukkit.getOfflinePlayer(any(UUID.class))).thenReturn(offline);
            links.when(() -> ChatLinks.near(any(), any(), any(), anyString())).thenReturn(true);
            ComboManager manager = new ComboManager(plugin);
            var storageField = ComboManager.class.getDeclaredField("storage");
            storageField.setAccessible(true);
            storageField.set(manager, new HarvesterStorage(new HarvesterStorage.Inventories() {
                @Override public Inventory create(InventoryHolder holder, int size, String title, GuiCallbacks callbacks) {
                    opened = new FakeItems.Box(size, holder);
                    return opened.inventory;
                }
                @Override public void release(Inventory inventory) {}
            }, (p, k) -> true, () -> {}, 27));
            var combosField = ComboManager.class.getDeclaredField("combos");
            combosField.setAccessible(true);
            body.run(manager, (Map<BlockKey, Combo>) combosField.get(manager), tasks);
        }
    }

    /** Composter on hay at (0, 64, 0) with the given fill level. */
    private Block composter(int level) {
        Block composter = mock(Block.class), hay = mock(Block.class), below = mock(Block.class);
        Levelled data = mock(Levelled.class);
        when(data.getLevel()).thenReturn(level);
        when(data.getMaximumLevel()).thenReturn(8);
        when(composter.getType()).thenReturn(Material.COMPOSTER);
        when(composter.getBlockData()).thenReturn(data);
        when(composter.getWorld()).thenReturn(world);
        when(composter.getX()).thenReturn(0);
        when(composter.getY()).thenReturn(64);
        when(composter.getZ()).thenReturn(0);
        when(composter.getRelative(0, -1, 0)).thenReturn(hay);
        when(composter.getRelative(0, -2, 0)).thenReturn(below);
        when(hay.getType()).thenReturn(Material.HAY_BLOCK);
        when(below.getType()).thenReturn(Material.DIRT);
        when(world.getBlockAt(0, 64, 0)).thenReturn(composter);
        return composter;
    }

    private PlayerInteractEvent click(Player player, Block block, ItemStack item) {
        PlayerInteractEvent event = mock(PlayerInteractEvent.class);
        when(event.getPlayer()).thenReturn(player);
        when(event.getHand()).thenReturn(EquipmentSlot.HAND);
        when(event.getAction()).thenReturn(Action.RIGHT_CLICK_BLOCK);
        when(event.getClickedBlock()).thenReturn(block);
        when(event.getItem()).thenReturn(item);
        return event;
    }

    private Combo harvester(Map<BlockKey, Combo> machines) {
        Combo combo = new Combo(new BlockKey(worldId, 0, 64, 0), ComboType.HARVESTER, Map.of(), 10);
        combo.owner(owner.getUniqueId());
        machines.put(combo.key, combo);
        return combo;
    }

    @Test void anEmptyHandRightClickOpensTheStorageForTheOwnerOnly() throws Exception {
        withManager((manager, machines, tasks) -> {
            harvester(machines);
            Block composter = composter(3);
            PlayerInteractEvent event = click(owner, composter, null);
            manager.onComboInteract(event);
            verify(event).setCancelled(true);
            assertNotNull(opened);
            verify(owner).openInventory(opened.inventory);

            PlayerInteractEvent foreign = click(stranger, composter, null);
            manager.onComboInteract(foreign);
            verify(stranger, never()).openInventory(any(Inventory.class));
            verify(lang).send(eq(stranger), eq("harvester-storage.no-access"), any(Object[].class));
        });
    }

    @Test void otherClicksOnTheComposterStayAsTheyWere() throws Exception {
        withManager((manager, machines, tasks) -> {
            harvester(machines);
            ItemStack seeds = FakeItems.stack(Material.WHEAT_SEEDS, 1);
            PlayerInteractEvent composting = click(owner, composter(3), seeds);
            manager.onComboInteract(composting);
            verify(composting, never()).setCancelled(anyBoolean());

            PlayerInteractEvent boneMeal = click(owner, composter(8), null);
            manager.onComboInteract(boneMeal);
            verify(boneMeal, never()).setCancelled(anyBoolean());

            when(owner.isSneaking()).thenReturn(true);
            PlayerInteractEvent sneaking = click(owner, composter(3), seeds);
            manager.onComboInteract(sneaking);
            verify(sneaking, never()).setCancelled(anyBoolean());
            verify(owner, never()).openInventory(any(Inventory.class));
        });
    }

    @Test void theStorageIsNotOfferedWhileSwitchedOffAndEmpty() throws Exception {
        withManager((manager, machines, tasks) -> {
            harvester(machines);
            manager.storage().slots(0);
            PlayerInteractEvent event = click(owner, composter(3), null);
            manager.onComboInteract(event);
            verify(event, never()).setCancelled(anyBoolean());
            verify(owner, never()).openInventory(any(Inventory.class));
        });
    }

    // ---- automatic vacuum switch

    private Combo vacuum(Map<BlockKey, Combo> machines, int x, UUID ownerId) {
        Combo combo = new Combo(new BlockKey(worldId, x, 64, 0), ComboType.VACUUM, Map.of(), 10);
        combo.owner(ownerId);
        machines.put(combo.key, combo);
        Block plate = mock(Block.class), copper = mock(Block.class), below = mock(Block.class);
        when(plate.getType()).thenReturn(Material.HEAVY_WEIGHTED_PRESSURE_PLATE);
        when(plate.getRelative(0, -1, 0)).thenReturn(copper);
        when(plate.getRelative(0, -2, 0)).thenReturn(below);
        when(copper.getType()).thenReturn(Material.COPPER_BLOCK);
        when(below.getType()).thenReturn(Material.STONE);
        when(world.getBlockAt(x, 64, 0)).thenReturn(plate);
        return combo;
    }

    @Test void theOwnerSwitchesAutomaticWithinTheLimitAndAdminsAreExempt() throws Exception {
        withManager((manager, machines, tasks) -> {
            for (int i = 1; i <= VacuumAutomation.DEFAULT_MAX_PER_PLAYER; i++) {
                Combo combo = vacuum(machines, i * 10, owner.getUniqueId());
                assertTrue(manager.setAutomatic(owner, combo.key, true), "vacuum " + i);
                assertTrue(combo.automatic());
            }
            Combo sixth = vacuum(machines, 100, owner.getUniqueId());
            assertFalse(manager.setAutomatic(owner, sixth.key, true));
            assertFalse(sixth.automatic());
            verify(lang).send(eq(owner), eq("vacuum-auto.limit"), any(Object[].class));
            when(owner.hasPermission(BlockIntegrations.ADMIN_PERMISSION)).thenReturn(true);
            assertTrue(manager.setAutomatic(owner, sixth.key, true), "admins are exempt");
            when(owner.hasPermission(BlockIntegrations.ADMIN_PERMISSION)).thenReturn(false);
            assertTrue(manager.setAutomatic(owner, sixth.key, false), "turning off always works");
            assertEquals(5, manager.automaticVacuums().size());

            assertFalse(manager.setAutomatic(stranger, sixth.key, true), "only the owner or an admin");
            verify(lang).send(eq(stranger), eq("vacuum-auto.owner-only"));
            Combo ownerless = vacuum(machines, 200, null);
            when(stranger.hasPermission(BlockIntegrations.ADMIN_PERMISSION)).thenReturn(true);
            assertFalse(manager.setAutomatic(stranger, ownerless.key, true), "an automatic run acts for an owner");
            verify(lang).send(eq(stranger), eq("vacuum-auto.no-owner"));
        });
    }

    @Test void withTheSwitchOffNothingTurnsOn() throws Exception {
        withManager((manager, machines, tasks) -> {
            var switches = BlockIntegrations.class.getDeclaredField("switches");
            switches.setAccessible(true);
            switches.set(plugin, Feature.Switches.without(Feature.VACUUM_AUTO));
            Combo combo = vacuum(machines, 10, owner.getUniqueId());
            assertFalse(manager.setAutomatic(owner, combo.key, true));
            assertFalse(combo.automatic());
            verify(lang).send(owner, "feature-off");
        });
    }
}
