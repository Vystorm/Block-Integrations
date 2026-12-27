package local.blockintegrations;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import Vystorm.vystorm_core.CoreApi;
import Vystorm.vystorm_core.lang.Lang;
import Vystorm.vystorm_core.panel.*;
import com.google.gson.JsonObject;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** 2.47.0 "Chest priorities" menu: layout, actions on the stored order, chest slots and the Core 0.71.0 holder. */
class ChestPriorityPanelTest {
    private static final UUID WORLD = UUID.fromString("00000000-0000-0000-0000-0000000000aa");
    private static final List<String> LANGUAGES = List.of("en", "de", "fr", "es", "it", "pt_br", "ru", "zh_cn", "nl", "pl", "id", "ja", "ko", "tr", "vi", "el");

    static Lang lang() throws Exception {
        Map<String, String> files = new HashMap<>();
        for (String code : LANGUAGES) files.put(code, Files.readString(Path.of("lang", code + ".yml")));
        return Lang.create("BlockIntegrations", files);
    }

    private static PanelContext context(Lang lang, String code) {
        Player player = mock(Player.class);
        return new PanelContext() {
            public Player player() { return player; }
            public String arg() { return ""; }
            public String text(String key, Object... placeholders) { return lang.plain(code, key, placeholders); }
            public net.kyori.adventure.text.Component component(String key, Object... placeholders) { return net.kyori.adventure.text.Component.text(text(key, placeholders)); }
            public PanelSession session() { return null; }
        };
    }

    private static final ChestPriorityPanel.Actions NO_ACTIONS = new ChestPriorityPanel.Actions() {
        public Result select(PanelAction a, String key) { fail("render must not act"); return Result.ok(); }
        public Result add(PanelAction a) { fail("render must not act"); return Result.ok(); }
        public Result remove(PanelAction a, String key) { fail("render must not act"); return Result.ok(); }
        public Result overflow(PanelAction a) { fail("render must not act"); return Result.ok(); }
        public Result clear(PanelAction a) { fail("render must not act"); return Result.ok(); }
    };

    private static ChestPreferences.Position at(int x) { return new ChestPreferences.Position(WORLD, x, 64, 0); }

    private static ChestPreferences.Preferences prefs(int preferred, boolean overflow) {
        List<ChestPreferences.Position> list = new ArrayList<>();
        for (int i = 0; i < preferred; i++) list.add(at(i));
        return new ChestPreferences.Preferences(list, overflow ? at(100) : null);
    }

    private JsonObject render(ChestPreferences.Preferences prefs, String selected, boolean worldPick) throws Exception {
        var view = new ChestPriorityPanel.View(ChestPriorityPanel.rows(prefs, p -> "world " + p.x() + " " + p.y() + " " + p.z()),
                selected, prefs.preferred().size(), worldPick);
        return PanelTesting.render(ChestPriorityPanel.panel(context(lang(), "en"), view, NO_ACTIONS));
    }

    private BlockIntegrations plugin(ChestPreferences.Preferences[] store) throws Exception {
        BlockIntegrations plugin = TestCore.context();
        Lang lang = lang();
        when(plugin.lang()).thenReturn(lang);
        when(plugin.isEnabled()).thenReturn(true);
        when(plugin.getLogger()).thenReturn(Logger.getAnonymousLogger());
        when(plugin.chestPriorities(any())).thenAnswer(call -> store[0]);
        doAnswer(call -> { store[0] = call.getArgument(1); return null; }).when(plugin).writeChestPriorities(any(), any());
        return plugin;
    }

    private Player player() {
        Player player = mock(Player.class);
        when(player.getUniqueId()).thenReturn(UUID.randomUUID());
        when(player.isOnline()).thenReturn(true);
        when(player.hasPermission(BlockCommands.USE)).thenReturn(true);
        return player;
    }

    private record Registered(ChestPriorityPanel panel, PanelSpec spec) {}
    private Registered register(BlockIntegrations plugin, boolean worldPick, boolean context) {
        Panels panels = mock(Panels.class);
        try (var core = mockStatic(CoreApi.class); var factory = mockStatic(Panels.class)) {
            core.when(() -> CoreApi.has("world-pick")).thenReturn(worldPick);
            core.when(() -> CoreApi.has("panel-fallback-context")).thenReturn(context);
            factory.when(() -> Panels.of(plugin.host())).thenReturn(panels);
            ChestPriorityPanel panel = ChestPriorityPanel.register(plugin, TestCore.api());
            var spec = ArgumentCaptor.forClass(PanelSpec.class);
            verify(panels).register(eq(ChestPriorityPanel.NAME), spec.capture());
            return new Registered(panel, spec.getValue());
        }
    }

    /** A session that keeps values, like Core's. */
    private static PanelSession session() {
        Map<String, Object> values = new HashMap<>();
        return new PanelSession() {
            public int id() { return 1; }
            @SuppressWarnings("unchecked") public <T> T get(String key) { return (T) values.get(key); }
            public void put(String key, Object value) { values.put(key, value); }
            public void remove(String key) { values.remove(key); }
        };
    }

    private PanelAction action(Player player, PanelSession session) {
        PanelAction action = mock(PanelAction.class);
        when(action.player()).thenReturn(player);
        when(action.session()).thenReturn(session);
        return action;
    }

    @Test void givenPreferredAndOverflowChests_whenRendered_thenTheyAreListedInOrderWithGuardedButtons() throws Exception {
        var doc = render(prefs(2, true), null, true);
        assertTrue(PanelTesting.ids(doc).containsAll(List.of("chests", "add", "overflow", "remove", "clear")));
        String text = doc.toString();
        assertTrue(text.contains("1. world 0 64 0") && text.contains("2. world 1 64 0") && text.contains("Overflow: world 100 64 0"), text);
        assertTrue(PanelTesting.find(doc, "remove").get("disabled").getAsBoolean(), "nothing chosen yet");
        assertFalse(PanelTesting.find(doc, "clear").has("disabled") && PanelTesting.find(doc, "clear").get("disabled").getAsBoolean());
        for (String id : List.of("remove", "clear")) assertTrue(PanelTesting.find(doc, id).has("confirm"), id);
        assertEquals("Add a chest", PanelTesting.plain(PanelTesting.find(doc, "add").get("label")));
        assertTrue(text.contains("point at a chest and left-click"), "world pick hint");

        var chosen = render(prefs(2, false), at(1).key(), false);
        assertEquals(at(1).key(), PanelTesting.find(chosen, "chests").get("selected").getAsString());
        assertFalse(PanelTesting.find(chosen, "remove").has("disabled") && PanelTesting.find(chosen, "remove").get("disabled").getAsBoolean());
        assertTrue(chosen.toString().contains("look at a chest within 6 blocks"), "old Core hint");

        var empty = render(ChestPreferences.Preferences.empty(), at(5).key(), true);
        assertTrue(empty.toString().contains("No chest priorities yet."));
        assertTrue(PanelTesting.find(empty, "clear").get("disabled").getAsBoolean());
        assertTrue(PanelTesting.find(empty, "remove").get("disabled").getAsBoolean(), "a stale selection does not count");
        assertTrue(PanelTesting.find(render(prefs(8, false), null, true), "add").get("disabled").getAsBoolean(), "8 is the limit");
    }

    @Test void givenEveryLanguage_whenButtonsAreLabelled_thenScreenTileLabelsFitFourteenCharacters() throws Exception {
        Lang lang = lang();
        for (String code : LANGUAGES)
            for (String key : List.of("chest-priority.menu.button", "chest-priority.menu.add", "chest-priority.menu.remove", "chest-priority.menu.clear")) {
                String label = lang.plain(code, key);
                assertFalse(label.equals(key) || label.isBlank(), code + " " + key);
                assertTrue(label.codePointCount(0, label.length()) <= 14, code + " " + key + ": " + label);
            }
    }

    @Test void givenStoredOrder_whenSelectRemoveAndClearRun_thenTheCommandsStoreChanges() throws Exception {
        ChestPreferences.Preferences[] store = {prefs(3, true)};
        BlockIntegrations plugin = plugin(store);
        Player player = player();
        ChestPriorityPanel panel = register(plugin, true, true).panel();
        PanelSession session = session();
        PanelAction action = action(player, session);

        assertFalse(panel.select(action, "nope").success());
        assertTrue(panel.select(action, at(1).key()).success());
        assertEquals(at(1).key(), session.get(ChestPriorityPanel.KEY_SELECTED));

        Result removed = panel.remove(action, at(1).key());
        assertTrue(removed.success());
        assertEquals(List.of(at(0), at(2)), store[0].preferred());
        assertEquals(at(100), store[0].overflow());
        assertNull(session.get(ChestPriorityPanel.KEY_SELECTED));
        assertFalse(panel.remove(action, at(1).key()).success(), "already gone");
        assertTrue(panel.remove(action, at(100).key()).success());
        assertNull(store[0].overflow(), "the overflow chest can be removed too");

        assertTrue(panel.clear(action).success());
        assertEquals(ChestPreferences.Preferences.empty(), store[0]);
        verify(action, atLeast(3)).refresh();

        when(player.hasPermission(BlockCommands.USE)).thenReturn(false);
        store[0] = prefs(1, false);
        assertFalse(panel.clear(action).success());
        assertEquals(1, store[0].preferred().size());
    }

    @Test void overflowButtonUsesTheCommandTargetAndRefreshesThePanel() throws Exception {
        BlockIntegrations plugin = plugin(new ChestPreferences.Preferences[]{prefs(2, false)});
        Player player = player();
        ChestPriorityPanel panel = register(plugin, true, true).panel();
        PanelAction action = action(player, session());
        assertTrue(panel.overflow(action).success());
        verify(plugin).chestPriorityCommand(player, new String[]{"chestpriority", "overflow"});
        verify(action).refresh();
    }

    @Test void givenOldCore_whenAddIsClicked_thenTheLookedAtChestIsAddedOrThePlayerIsAskedToLookAgain() throws Exception {
        ChestPreferences.Preferences[] store = {ChestPreferences.Preferences.empty()};
        BlockIntegrations plugin = plugin(store);
        Player player = player();
        ChestPriorityPanel panel = register(plugin, false, false).panel();
        PanelAction action = action(player, session());

        Result none = panel.add(action);
        assertFalse(none.success());
        assertTrue(none.message().contains("click the button again"), none.message());

        Block chest = mock(Block.class);
        World world = mock(World.class);
        when(world.getUID()).thenReturn(WORLD);
        when(chest.getWorld()).thenReturn(world);
        when(chest.getX()).thenReturn(7); when(chest.getY()).thenReturn(65); when(chest.getZ()).thenReturn(-3);
        when(plugin.lookedAtBlock(player)).thenReturn(chest);
        when(plugin.priorityChest(chest)).thenReturn(true);
        Result added = panel.add(action);
        assertTrue(added.success(), added.message());
        assertEquals(List.of(new ChestPreferences.Position(WORLD, 7, 65, -3)), store[0].preferred());

        store[0] = prefs(8, false);
        assertFalse(panel.add(action).success(), "limit");
        assertEquals(8, store[0].preferred().size());
    }

    @Test void givenChestRows_whenSlotsAreMapped_thenPreferredFillTheFirstRowAndOverflowSlotEight() {
        var rows = ChestPriorityPanel.rows(prefs(2, true), p -> "x");
        assertEquals(at(0).key(), ChestPriorityPanel.rowAt(rows, 0).key());
        assertEquals(at(1).key(), ChestPriorityPanel.rowAt(rows, 1).key());
        assertNull(ChestPriorityPanel.rowAt(rows, 2));
        assertEquals(at(100).key(), ChestPriorityPanel.rowAt(rows, ChestPriorityPanel.SLOT_OVERFLOW).key());
        assertNull(ChestPriorityPanel.rowAt(rows, ChestPriorityPanel.SLOT_ADD));
    }

    @Test void givenCoreWithOrWithoutFallbackContext_whenRegistered_thenTheMatchingChestFallbackIsUsed() throws Exception {
        BlockIntegrations plugin = plugin(new ChestPreferences.Preferences[] {ChestPreferences.Preferences.empty()});
        Player player = player();
        var current = register(plugin, true, true);
        assertNotNull(current.spec().contextFallback());
        assertTrue(current.spec().access().test(player));
        var old = register(plugin, false, false);
        assertNull(old.spec().contextFallback());
        assertNotNull(old.spec().fallback());
        when(player.hasPermission(BlockCommands.USE)).thenReturn(false);
        assertFalse(old.spec().access().test(player));
    }

    @Test void givenOlderCore_whenPluginClassesLoad_thenOnlyTheHolderNamesCore071Types() throws Exception {
        for (Class<?> type : List.of(ChestPriorityPanel.class, ChestPriorityPanel.Row.class, ChestPriorityPanel.View.class,
                ChestPriorityPanel.Outcome.class, BlockIntegrations.class, ComboManager.class)) {
            String constants = classFile(type);
            for (String newer : List.of("vystorm_core/picker/", "vystorm_core/panel/FallbackContext"))
                assertFalse(constants.contains(newer), type.getSimpleName() + " names " + newer);
        }
        assertTrue(classFile(ChestPriorityPick.class).contains("vystorm_core/picker/WorldPick"));
    }

    private static String classFile(Class<?> type) throws Exception {
        String name = type.getName().substring(type.getPackageName().length() + 1) + ".class";
        try (InputStream in = type.getResourceAsStream(name)) {
            return new String(in.readAllBytes(), StandardCharsets.ISO_8859_1);
        }
    }
}
