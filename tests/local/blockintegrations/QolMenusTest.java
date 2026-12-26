package local.blockintegrations;

import Vystorm.vystorm_core.API;
import Vystorm.vystorm_core._uiMethods.dialog.DialogInterface;
import Vystorm.vystorm_core.compat.dialog.DialogRequest;
import Vystorm.vystorm_core.lang.Lang;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.junit.jupiter.api.*;
import org.mockito.ArgumentCaptor;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class QolMenusTest {
    private final BlockIntegrations plugin = TestCore.context();
    private final Player player = mock(Player.class);
    private final API api = TestCore.api();
    private final DialogInterface dialogs = mock(DialogInterface.class);
    private final PersistentDataContainer data = mock(PersistentDataContainer.class);
    private final UUID worldId = UUID.randomUUID();

    @BeforeEach void setup() throws Exception {
        var lang = Lang.create("BlockIntegrations", Map.of("en", Files.readString(Path.of("lang", "en.yml"))));
        set(plugin, "core", api);
        set(plugin, "lang", lang);
        when(plugin.lang()).thenReturn(lang);
        when(plugin.core()).thenReturn(api);
        when(api.dialogs()).thenReturn(dialogs);
        when(api.lang()).thenReturn(mock(Vystorm.vystorm_core.lang.Localization.class, RETURNS_DEEP_STUBS));
        when(plugin.on(any())).thenReturn(true);
        when(player.hasPermission(anyString())).thenReturn(true);
        when(player.isOnline()).thenReturn(true);
        when(player.locale()).thenReturn(Locale.US);
        when(player.getUniqueId()).thenReturn(UUID.randomUUID());
        when(player.getPersistentDataContainer()).thenReturn(data);
        doCallRealMethod().when(plugin).confirm(any(), anyString(), any(), any(), any(), any());
    }

    private static void set(Object instance, String name, Object value) throws Exception {
        var field = instance.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(instance, value);
    }

    private DialogRequest dialog() {
        var capture = ArgumentCaptor.forClass(DialogRequest.class);
        var host = plugin.host();
        verify(dialogs, atLeastOnce()).open(eq(host), eq(player), capture.capture());
        return capture.getValue();
    }

    private void click(String startsWith) {
        var button = dialog().buttons().stream().filter(b -> b.label() != null
                && PlainTextComponentSerializer.plainText().serialize(b.label()).startsWith(startsWith)).findFirst().orElseThrow();
        button.action().accept(player, null);
    }

    @Test void overviewActionsOpenTheSameDashboardAndPersonalPreferencesAsTheCommands() throws Exception {
        set(plugin, "chestPriorityPanel", mock(ChestPriorityPanel.class));
        doCallRealMethod().when(plugin).openGuideHub(any(), anyBoolean());
        doCallRealMethod().when(plugin).guideAccess(any());
        when(player.hasPermission(anyString())).thenReturn(false);
        when(player.hasPermission(BlockCommands.USE)).thenReturn(true);
        plugin.openGuideHub(player, false);
        click("My Machines");
        verify(plugin).dashboardCommand(player);
        click("Sorter Locks");
        verify(plugin).openSorterLocks(player);
        click(plugin.lang().plain(player, "chest-priority.menu.button"));
        verify(plugin).openChestPriorities(player);
    }

    @Test void overflowOnlyCommandShowsTheResolvedWorldAndCoordinates() throws Exception {
        var messages = mock(Lang.class);
        set(plugin, "lang", messages);
        var target = new ChestPreferences.Position(worldId, 20, 64, -8);
        when(plugin.chestPriorities(player)).thenReturn(new ChestPreferences.Preferences(List.of(), target));
        doCallRealMethod().when(plugin).chestPriorityCommand(any(), any());
        try (var bukkit = mockStatic(Bukkit.class)) {
            var world = mock(World.class);
            when(world.getName()).thenReturn("Farm");
            bukkit.when(() -> Bukkit.getWorld(worldId)).thenReturn(world);
            plugin.chestPriorityCommand(player, new String[]{"chestpriority", "list"});
            verify(messages).send(player, "chest-priority.list", "chests", "-", "overflow", "Farm 20 64 -8");
        }
    }

    @Test void sorterRowsAndHeldButtonRouteToCommandsAndClearNeedsConfirmation() throws Exception {
        doCallRealMethod().when(plugin).sorterClick(any(), anyInt());
        for (int slot : List.of(0, 8, 9, 26, 27)) {
            plugin.sorterClick(player, slot);
            verify(plugin).sortLockCommand(player, new String[]{"sortlock", slot == 27 ? "item" : String.valueOf(slot + 9)});
        }
        var slots = mock(SortSlotLocks.class);
        var types = mock(SortItemLocks.class);
        set(plugin, "sortSlotLocks", slots);
        set(plugin, "sortItemLocks", types);
        plugin.sorterClick(player, 31);
        click("Cancel");
        verifyNoInteractions(slots, types);
        plugin.sorterClick(player, 31);
        click("Yes");
        verify(slots).clear(data);
        verify(types).clear(data);
    }

    @Test void dashboardDetailsRememberThePageOrGroupAcrossAlertChangesAndDeleteAsksFirst() {
        MachineDashboard dashboard = spy(new MachineDashboard(plugin));
        when(plugin.mayOpenGuide(player)).thenReturn(true);
        var machines = java.util.stream.IntStream.range(0, 13).mapToObj(x -> new MachineDashboard.Machine("furnace",
                new BlockKey(worldId, x, 64, 0), "dashboard.furnace")).toList();
        doReturn(machines).when(dashboard).machines(player);
        doReturn("ready").when(dashboard).state(any());
        doNothing().when(dashboard).toggle(any(), any());
        var groupKey = new NamespacedKey(plugin.host(), "machine-groups");
        when(data.get(groupKey, PersistentDataType.STRING)).thenReturn("Builders\t" + machines.get(12).id());
        try (var bukkit = mockStatic(Bukkit.class)) {
            dashboard.open(player, 1);
            click(plugin.lang().plain(player, "guide.title"));
            verify(plugin).openGuideHub(player, false);
            dialog().buttons().getFirst().action().accept(player, null);
            dialog().buttons().getFirst().action().accept(player, null);
            click("Back");
            verify(dashboard, times(2)).open(player, 1);
            dashboard.openGroup(player, "Builders", null);
            dialog().buttons().getFirst().action().accept(player, null);
            dialog().buttons().getFirst().action().accept(player, null);
            click("Back");
            verify(dashboard, times(2)).openGroup(player, "Builders", null);
            click("🗑 Delete group");
            click("Cancel");
            verify(dashboard, times(3)).openGroup(player, "Builders", null);
            verify(data, never()).remove(groupKey);
            click("🗑 Delete group");
            click("Yes");
            verify(data).remove(groupKey);
        }
    }

    @Test void explicitOwnerFilterRequiresAdmin() {
        var manager = new TowerManager(plugin);
        var messages = mock(Lang.class);
        when(plugin.lang()).thenReturn(messages);
        when(player.hasPermission(BlockCommands.ADMIN)).thenReturn(false);
        assertTrue(manager.towerCommand(player, new String[]{"towers", "list", "Builder"}));
        verify(messages).send(player, "qol.owner-permission");
    }

    @Test void unknownOwnerNameGivesAnErrorInsteadOfAnEmptyListAndNoMojangLookup() {
        var manager = new TowerManager(plugin);
        var messages = mock(Lang.class);
        when(plugin.lang()).thenReturn(messages);
        var platform = mock(Vystorm.vystorm_core.compat.PlatformCompatInterface.class);
        var compat = mock(Vystorm.vystorm_core.compat.CompatInterface.class);
        when(api.compat()).thenReturn(compat);
        when(compat.platform()).thenReturn(platform);
        when(platform.getOfflinePlayerIfCached("Nobody")).thenReturn(null);
        try (var bukkit = org.mockito.Mockito.mockStatic(org.bukkit.Bukkit.class)) {
            assertTrue(manager.towerCommand(player, new String[]{"towers", "list", "Nobody"}));
            bukkit.verify(() -> org.bukkit.Bukkit.getOfflinePlayer(anyString()), never());
        }
        verify(messages).send(player, "tower.list.unknown-player", "player", "Nobody");
        verify(messages, never()).send(eq(player), eq("tower.list.header"), any(Object[].class));
    }

    @Test void towerRemovalRechecksTheExactRecordAndSharingIncludesOfflineMembers() throws Exception {
        var manager = new TowerManager(plugin);
        var key = new BlockKey(worldId, 0, 64, 0);
        var tower = new Tower(key, TowerType.ARCHER, 1, 1, 1, 10);
        tower.owner(player.getUniqueId());
        var towers = new HashMap<>(Map.of(key, tower));
        set(manager, "towers", towers);
        var world = mock(World.class);
        var block = mock(Block.class);
        when(world.getUID()).thenReturn(worldId);
        when(world.getName()).thenReturn("Overworld");
        when(world.isChunkLoaded(0, 0)).thenReturn(true);
        when(world.getBlockAt(0, 64, 0)).thenReturn(block);
        when(block.getWorld()).thenReturn(world);
        when(block.getY()).thenReturn(64);
        when(player.getTargetBlockExact(6)).thenReturn(block);
        when(player.getWorld()).thenReturn(world);
        when(player.getLocation()).thenReturn(new Location(world, 1, 64, 1));
        UUID offlineId = UUID.randomUUID();
        var offline = mock(OfflinePlayer.class);
        when(offline.getName()).thenReturn("Zed");
        try (var bukkit = mockStatic(Bukkit.class); var types = mockStatic(TowerType.class)) {
            bukkit.when(() -> Bukkit.getWorld(worldId)).thenReturn(world);
            bukkit.when(() -> Bukkit.getOfflinePlayer(any(UUID.class))).thenReturn(offline);
            types.when(() -> TowerType.detect(block)).thenReturn(TowerType.ARCHER);
            List<Player> online = new ArrayList<>();
            for (int i = 0; i < 12; i++) {
                var other = mock(Player.class);
                when(other.getUniqueId()).thenReturn(UUID.randomUUID());
                when(other.getName()).thenReturn("Builder" + i);
                online.add(other);
            }
            bukkit.when(Bukkit::getOnlinePlayers).thenAnswer(call -> online);
            tower.controls.toggle(offlineId, TowerControls.Right.USE);
            manager.openSharing(player, tower);
            click("Next");
            click("Zed");
            click("Use / open menu ✓");
            assertFalse(tower.controls.allows(offlineId, TowerControls.Right.USE));
            click("Use / open menu ✗");
            assertTrue(tower.controls.allows(offlineId, TowerControls.Right.USE));

            String[] remove = {"towers", "remove"};
            manager.towerCommand(player, remove);
            click("Cancel");
            assertSame(tower, towers.get(key));
            manager.towerCommand(player, remove);
            var replacement = new Tower(key, TowerType.ARCHER, 0, 0, 0, 10);
            towers.put(key, replacement);
            click("Yes");
            assertSame(replacement, towers.get(key));
            manager.towerCommand(player, remove);
            click("Yes");
            assertTrue(towers.isEmpty());
        }
    }
}
