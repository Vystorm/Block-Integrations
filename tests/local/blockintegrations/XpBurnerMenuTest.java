package local.blockintegrations;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import Vystorm.vystorm_core._coreMethods.playerHandler.PlayerHandlerInterface;
import Vystorm.vystorm_core._uiMethods.dialog.DialogInterface;
import Vystorm.vystorm_core.compat.dialog.DialogButton;
import Vystorm.vystorm_core.compat.dialog.DialogRequest;
import Vystorm.vystorm_core.lang.Lang;
import Vystorm.vystorm_core.lang.Localization;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

class XpBurnerMenuTest {
    @TempDir Path directory;
    private final BlockIntegrations plugin = TestCore.plugin();
    private final Lang lang = mock(Lang.class);
    private final Player player = mock(Player.class);
    private final Block grindstone = mock(Block.class);
    private final DialogInterface dialogs = mock(DialogInterface.class);
    private final PlayerHandlerInterface players = mock(PlayerHandlerInterface.class);
    private MockedStatic<Bukkit> bukkit;
    private ComboManager manager;
    private FuelMachines.State state;
    private Combo combo;

    @BeforeEach @SuppressWarnings("unchecked")
    void setup() throws Exception {
        bukkit = mockStatic(Bukkit.class);
        World world = mock(World.class);
        UUID worldId = UUID.randomUUID();
        when(world.getUID()).thenReturn(worldId);
        bukkit.when(() -> Bukkit.getWorld(worldId)).thenReturn(world);
        when(world.isChunkLoaded(0, 0)).thenReturn(true);
        when(world.getBlockAt(0, 0, 0)).thenReturn(grindstone);
        when(grindstone.getWorld()).thenReturn(world);
        when(grindstone.getType()).thenReturn(Material.GRINDSTONE);
        Block lapis = mock(Block.class), base = mock(Block.class);
        when(grindstone.getRelative(0, -1, 0)).thenReturn(lapis);
        when(grindstone.getRelative(0, -2, 0)).thenReturn(base);
        when(lapis.getType()).thenReturn(Material.LAPIS_BLOCK);
        when(base.getType()).thenReturn(Material.STONE);
        when(player.getPersistentDataContainer()).thenReturn(mock(org.bukkit.persistence.PersistentDataContainer.class));
        when(player.getWorld()).thenReturn(world);
        when(player.getLocation()).thenReturn(new Location(world, 0, 0, 0));
        when(player.isSneaking()).thenReturn(true);
        when(player.hasPermission("blockintegrations.combos")).thenReturn(true);
        when(player.getUniqueId()).thenReturn(UUID.randomUUID());
        when(plugin.core().dialogs()).thenReturn(dialogs);
        when(plugin.core().player()).thenReturn(players);
        when(plugin.core().lang()).thenReturn(mock(Localization.class, RETURNS_DEEP_STUBS));
        when(plugin.getConfig()).thenReturn(new YamlConfiguration());
        when(plugin.getDataFolder()).thenReturn(directory.toFile());
        manager = new ComboManager(plugin);
        manager.fuelMachines().reload();
        when(plugin.lang()).thenReturn(lang);
        when(lang.component(any(CommandSender.class), anyString(), any(Object[].class)))
                .thenAnswer(call -> Component.text((String) call.getArgument(1)));
        when(lang.component(any(CommandSender.class), anyString()))
                .thenAnswer(call -> Component.text((String) call.getArgument(1)));
        when(plugin.number(player, "%.2f", 0.5)).thenReturn("0.50");
        combo = new Combo(BlockKey.of(grindstone), ComboType.XP_BURNER, Map.of(), 10);
        combo.owner(player.getUniqueId());
        var records = ComboManager.class.getDeclaredField("combos");
        records.setAccessible(true);
        ((Map<BlockKey, Combo>) records.get(manager)).put(combo.key, combo);
        var states = FuelMachines.class.getDeclaredField("states");
        states.setAccessible(true);
        state = new FuelMachines.State();
        ((Map<BlockKey, FuelMachines.State>) states.get(manager.fuelMachines())).put(combo.key, state);
    }

    @AfterEach void close() { bukkit.close(); }

    private DialogRequest sneakClick() {
        PlayerInteractEvent click = mock(PlayerInteractEvent.class);
        when(click.getPlayer()).thenReturn(player);
        when(click.getHand()).thenReturn(EquipmentSlot.HAND);
        when(click.getAction()).thenReturn(Action.RIGHT_CLICK_BLOCK);
        when(click.getClickedBlock()).thenReturn(grindstone);
        manager.onComboInteract(click);
        verify(click).setCancelled(true);
        var request = ArgumentCaptor.forClass(DialogRequest.class);
        var owner = plugin.host();
        verify(dialogs).open(eq(owner), eq(player), request.capture());
        return request.getValue();
    }

    private DialogButton take(DialogRequest menu, String action) {
        var label = Component.text("combo.xp-collector.dialog.take-" + action);
        return menu.buttons().stream().filter(button -> label.equals(button.label())).findFirst().orElseThrow();
    }

    @ParameterizedTest @ValueSource(doubles = {0, 0.5, 10})
    void sneakClickShowsBothActionsAndLeavesTheStoreAlone(double stored) {
        state.xp = stored;
        var menu = sneakClick();
        take(menu, "level");
        take(menu, "all");
        assertEquals(stored, state.xp);
        verifyNoInteractions(players);
    }

    @ParameterizedTest @ValueSource(strings = {"level", "all"})
    void fractionalStoreReportsItsBalance(String action) {
        state.xp = 0.5;
        take(sneakClick(), action).action().accept(player, null);
        verify(lang).send(player, "xp-burner.nothing-to-take", "fraction", "0.50");
        assertEquals(0.5, state.xp);
        verifyNoInteractions(players);
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.EnumSource(value = ComboUpgrade.class, names = {"RANGE", "DURATION"})
    void capacityPurchasesChangeOnlyTheirOwnMenuValue(ComboUpgrade purchased) throws Exception {
        var loadSettings = ComboManager.class.getDeclaredMethod("loadSettings");
        loadSettings.setAccessible(true);
        loadSettings.invoke(manager);
        when(lang.plain(eq(player), anyString())).thenAnswer(call -> call.getArgument(1));
        assertTrue(combo.upgrade(purchased));
        sneakClick();
        verify(lang).component(player, "xp-burner.slots", "slots", purchased == ComboUpgrade.RANGE ? 18 : 9);
        verify(lang).component(player, "xp-burner.stored", "stored", 0, "fraction", null,
                "capacity", purchased == ComboUpgrade.DURATION ? 2000 : 1000);
        for (ComboUpgrade path : new ComboUpgrade[]{ComboUpgrade.RANGE, ComboUpgrade.DURATION}) {
            verify(lang).component(player, "combo.dialog.button", "upgrade", combo.type.upgradeNameKey(path),
                    "cost", manager.upgradeCost(combo.type, path, combo.level(path)));
        }
    }

    @Test
    void unfinishedDiamondBlockResumesAfterSavingAndLoadingTheMachineFile() throws Exception {
        var machines = manager.fuelMachines();
        var input = FakeItems.box(9);
        input.slots[0] = FakeItems.stack(Material.DIAMOND_BLOCK, 1);
        XpBurner.cycle(machines.burnerSettings(), input.inventory, state, 1.28, 1000);
        machines.saveNow();
        assertTrue(java.nio.file.Files.isRegularFile(directory.resolve("fuel-machines.json")));
        var reload = FuelMachines.class.getDeclaredMethod("load");
        reload.setAccessible(true);
        reload.invoke(machines);
        var restored = machines.stateOf(combo.key);
        assertNotSame(state, restored);
        assertEquals(state.progress, restored.progress);
        for (int i = 0; i < 5; i++)
            XpBurner.cycle(machines.burnerSettings(), input.inventory, restored, 1.28, 1000);
        assertEquals(6.48, restored.xp, 1e-9);
        assertNull(input.slots[0]);
    }

    @Test void ownerCanTakeOneLevelThenTheRemainingWholePoints() {
        state.xp = 10.5;
        when(player.getExpToLevel()).thenReturn(7);
        var menu = sneakClick();
        take(menu, "level").action().accept(player, null);
        verify(players).giveExperience(player, 7);
        assertEquals(3.5, state.xp);
        take(menu, "all").action().accept(player, null);
        verify(players).giveExperience(player, 3);
        assertEquals(0.5, state.xp);
    }

    @Test void visitorSeesBothActionsButCannotWithdraw() {
        combo.owner(UUID.randomUUID());
        state.xp = 10.5;
        var menu = sneakClick();
        take(menu, "level");
        take(menu, "all").action().accept(player, null);
        verify(lang).send(player, "xp-burner.take-owner-only");
        assertEquals(10.5, state.xp);
        verifyNoInteractions(players);
    }
}
