package local.blockintegrations;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import Vystorm.vystorm_core.compat.dialog.DialogButton;
import Vystorm.vystorm_core.compat.dialog.DialogRequest;
import Vystorm.vystorm_core.lang.Lang;
import Vystorm.vystorm_core.schedule.TaskGroup;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.block.BlockBreakEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

/**
 * 2.46.0 menus of the real ComboManager: the pad menu (public toggle, share, upgrades for the owner only), the travel
 * menu (public marker, nearest first, pages) and the share page (one row per player, this pad vs. all pads). Texts
 * come back as "key[args]" so the rows can be read without language files.
 */
class WarpPadMenuTest {
    @TempDir Path directory;

    private final UUID worldId = UUID.fromString("00000000-0000-0000-0000-0000000000aa");
    private final Player owner = player("Owner", "00000000-0000-0000-0000-000000000001");
    private final Player friend = player("Friend", "00000000-0000-0000-0000-000000000002");
    private final Player stranger = player("Stranger", "00000000-0000-0000-0000-000000000003");
    private final Player admin = player("Admin", "00000000-0000-0000-0000-000000000009");
    private BlockIntegrations plugin;
    private ComboManager manager;
    private Map<BlockKey, Combo> pads;
    private MockedStatic<TaskGroup> groups;
    private MockedStatic<Bukkit> bukkit;
    private MockedStatic<ChatLinks> links;

    private static Player player(String name, String id) {
        Player player = mock(Player.class);
        when(player.getPersistentDataContainer()).thenReturn(mock(org.bukkit.persistence.PersistentDataContainer.class));
        when(player.getName()).thenReturn(name);
        when(player.getUniqueId()).thenReturn(UUID.fromString(id));
        when(player.isOnline()).thenReturn(true);
        when(player.hasPermission(anyString())).thenAnswer(call -> !call.getArgument(0).equals(BlockIntegrations.ADMIN_PERMISSION));
        return player;
    }

    private static String text(Component component) {
        if (component == null) return "";
        try { return PlainTextComponentSerializer.plainText().serialize(component); }
        catch (UnsupportedOperationException coreButton) { return ""; } // Back and Home come from Core (mocked)
    }

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() throws Exception {
        when(admin.hasPermission(anyString())).thenReturn(true);
        plugin = TestCore.plugin();
        when(plugin.getDataFolder()).thenReturn(directory.toFile());
        Lang lang = mock(Lang.class);
        when(lang.component(any(org.bukkit.command.CommandSender.class), anyString(), any(Object[].class))).thenAnswer(call -> {
            Object[] args = Arrays.copyOfRange(call.getArguments(), 2, call.getArguments().length);
            return Component.text(call.getArgument(1) + Arrays.toString(args));
        });
        when(lang.component(any(org.bukkit.command.CommandSender.class), anyString())).thenAnswer(call -> Component.text(call.getArgument(1) + "[]"));
        when(lang.plain(any(org.bukkit.command.CommandSender.class), anyString(), any(Object[].class))).thenAnswer(call -> {
            Object[] args = Arrays.copyOfRange(call.getArguments(), 2, call.getArguments().length);
            return call.getArgument(1) + Arrays.toString(args);
        });
        when(lang.plain(any(org.bukkit.command.CommandSender.class), anyString())).thenAnswer(call -> call.getArgument(1) + "[]");
        when(lang.plain(anyString(), anyString(), any(Object[].class))).thenAnswer(call -> call.getArgument(1) + "");
        when(plugin.lang()).thenReturn(lang);
        when(plugin.core().lang()).thenReturn(mock(Vystorm.vystorm_core.lang.Localization.class, RETURNS_DEEP_STUBS));
        // a plain mock: the real compat open() would build Paper dialog types, which need a server
        when(plugin.core().dialogs()).thenReturn(mock(Vystorm.vystorm_core._uiMethods.dialog.DialogInterface.class));

        World world = mock(World.class);
        when(world.getUID()).thenReturn(worldId);
        when(world.isChunkLoaded(anyInt(), anyInt())).thenReturn(true);
        Block lodestone = mock(Block.class), obsidian = mock(Block.class), stone = mock(Block.class);
        when(world.getBlockAt(anyInt(), anyInt(), anyInt())).thenReturn(lodestone);
        when(lodestone.getType()).thenReturn(Material.LODESTONE);
        when(lodestone.getRelative(0, -1, 0)).thenReturn(obsidian);
        when(lodestone.getRelative(0, -2, 0)).thenReturn(stone);
        when(obsidian.getType()).thenReturn(Material.CRYING_OBSIDIAN);
        when(stone.getType()).thenReturn(Material.STONE);

        groups = mockStatic(TaskGroup.class);
        bukkit = mockStatic(Bukkit.class);
        links = mockStatic(ChatLinks.class);
        groups.when(() -> TaskGroup.of(any(), anyString())).thenReturn(mock(TaskGroup.class));
        bukkit.when(() -> Bukkit.getWorld(worldId)).thenReturn(world);
        Map<UUID, String> names = Map.of(owner.getUniqueId(), "Owner", friend.getUniqueId(), "Friend",
                stranger.getUniqueId(), "Stranger", admin.getUniqueId(), "Admin");
        bukkit.when(() -> Bukkit.getOfflinePlayer(any(UUID.class))).thenAnswer(call -> {
            OfflinePlayer offline = mock(OfflinePlayer.class);
            when(offline.getName()).thenReturn(names.getOrDefault((UUID) call.getArgument(0), "Dora"));
            return offline;
        });
        bukkit.when(Bukkit::getOnlinePlayers).thenAnswer(call -> List.of(owner, friend, stranger));
        links.when(() -> ChatLinks.near(any(), any(), any(), anyString())).thenReturn(true);

        manager = new ComboManager(plugin);
        set("enabled", true);
        set("warpPadsEnabled", true);
        set("warpPublicOn", true);
        set("warpPublicPerPlayer", 3);
        set("maximumLevel", 10);
        set("warpBaseDistance", WarpPads.DEFAULT_BASE_DISTANCE);
        set("warpDistancePerLevel", WarpPads.DEFAULT_DISTANCE_PER_LEVEL);
        var costs = (Map<ComboUpgrade, List<Integer>>) field("upgradeCosts").get(manager);
        for (ComboUpgrade upgrade : ComboUpgrade.values()) costs.put(upgrade, List.of(50, 75, 110, 150, 200, 275, 375, 500, 650, 850));
        pads = (Map<BlockKey, Combo>) field("combos").get(manager);
    }

    @AfterEach
    void tearDown() {
        links.close();
        bukkit.close();
        groups.close();
    }

    private Field field(String name) throws Exception {
        Field field = ComboManager.class.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private void set(String name, Object value) throws Exception {
        field(name).set(manager, value);
    }

    private Combo pad(String name, int x, Player by, boolean isPublic) {
        Combo pad = new Combo(new BlockKey(worldId, x, 64, 0), ComboType.WARP_PAD, new EnumMap<>(ComboUpgrade.class), 10);
        pad.owner(by.getUniqueId());
        pad.name(name);
        pad.publicPad(isPublic);
        pads.put(pad.key, pad);
        return pad;
    }

    private Object call(String method, Class<?>[] types, Object... args) throws Exception {
        Method target = ComboManager.class.getDeclaredMethod(method, types);
        target.setAccessible(true);
        return target.invoke(manager, args);
    }

    /** The last dialog opened for {@code viewer}. */
    private DialogRequest lastDialog(Player viewer) {
        ArgumentCaptor<DialogRequest> request = ArgumentCaptor.forClass(DialogRequest.class);
        var owner = plugin.host();
        verify(plugin.core().dialogs(), atLeastOnce()).open(eq(owner), eq(viewer), request.capture());
        return request.getValue();
    }

    private List<String> labels(DialogRequest request) {
        return request.buttons().stream().map(button -> text(button.label())).toList();
    }

    private DialogButton button(DialogRequest request, String startsWith) {
        return request.buttons().stream().filter(b -> text(b.label()).startsWith(startsWith)).findFirst()
                .orElseThrow(() -> new AssertionError(startsWith + " not in " + labels(request)));
    }

    private String body(DialogRequest request) {
        return request.body().stream().map(part -> part.toString()).collect(Collectors.joining("\n"));
    }

    private DialogRequest openMenu(Player viewer, Combo pad) throws Exception {
        call("openMenu", new Class<?>[] {Player.class, Combo.class}, viewer, pad);
        return lastDialog(viewer);
    }

    // ------------------------------------------------------------------ pad menu

    @Test
    void theOwnerGetsUpgradesWithRealDistancesThePublicToggleAndShare() throws Exception {
        Combo home = pad("Home", 0, owner, false);
        DialogRequest menu = openMenu(owner, home);
        List<String> labels = labels(menu);
        assertTrue(labels.contains("combo.warp-pad.dialog.make-public[]"), labels.toString());
        assertTrue(labels.contains("combo.warp-pad.dialog.share[]"), labels.toString());
        DialogButton distance = button(menu, "combo.dialog.button[upgrade, combo-upgrade.distance");
        assertEquals("combo.warp-pad.dialog.distance-tooltip[from, 1500, to, 2350, max, 10000]", text(distance.tooltip()));
        assertTrue(body(menu).contains("combo.warp-pad.dialog.public-no"), body(menu));
    }

    @Test
    void aStrangerOnAPublicPadSeesNoUpgradeToggleOrShareButton() throws Exception {
        Combo market = pad("Market", 0, owner, true);
        DialogRequest menu = openMenu(stranger, market);
        List<String> labels = labels(menu);
        assertTrue(labels.stream().noneMatch(l -> l.startsWith("combo.dialog.button")), labels.toString());
        assertFalse(labels.contains("combo.warp-pad.dialog.make-private[]"));
        assertFalse(labels.contains("combo.warp-pad.dialog.share[]"));
        assertTrue(body(menu).contains("combo.warp-pad.dialog.owner-upgrades"), body(menu));
        assertTrue(body(menu).contains("combo.warp-pad.dialog.public-yes"), body(menu));
        assertEquals(UpgradeResult.Outcome.NO_PERMISSION, manager.applyUpgrade(stranger, market.key, ComboUpgrade.RANGE, -1, 0).outcome());
    }

    @Test
    void anAdminMayMakeAnotherPlayersPadPrivate() throws Exception {
        Combo market = pad("Market", 0, owner, true);
        assertTrue(labels(openMenu(admin, market)).contains("combo.warp-pad.dialog.make-private[]"));
        assertEquals(WarpPads.PublicResult.MADE_PRIVATE, manager.setPadPublic(admin, market.key, false));
        assertFalse(market.publicPad());
    }

    @Test
    void theConfirmPageSetsThePadPublicAndTheCapAndSwitchHold() throws Exception {
        Combo home = pad("Home", 0, owner, false);
        call("openPublicConfirm", new Class<?>[] {Player.class, BlockKey.class, boolean.class}, owner, home.key, true);
        DialogRequest confirm = lastDialog(owner);
        assertEquals("combo.warp-pad.public.confirm-public-title[]", text(confirm.title()));
        button(confirm, "combo.warp-pad.public.confirm-public-button").action().accept(owner, null);
        assertTrue(home.publicPad());
        assertEquals(1, manager.publicWarpPadCount());

        pad("Two", 10, owner, true);
        pad("Three", 20, owner, true);
        Combo fourth = pad("Four", 30, owner, false);
        assertEquals(WarpPads.PublicResult.CAP_REACHED, manager.setPadPublic(owner, fourth.key, true));
        assertEquals(WarpPads.PublicResult.NOT_YOURS, manager.setPadPublic(stranger, fourth.key, true));
        set("warpPublicOn", false);
        assertEquals(WarpPads.PublicResult.SWITCHED_OFF, manager.setPadPublic(owner, fourth.key, true));
        assertEquals(0, manager.publicWarpPadCount(), "stored flags are ignored while the switch is off");
        assertTrue(home.publicPad(), "and not deleted");
    }

    // ------------------------------------------------------------------ travel menu

    @Test
    void aStrangerTravelsFromAPublicPadToPublicPadsNearestFirstWithTheMarker() throws Exception {
        Combo source = pad("Square", 0, owner, true);
        pad("Far", 3000, friend, true);
        pad("Near", 100, friend, true);
        pad("Private", 50, friend, false);
        pad("Too far", 2000, friend, true);
        source.upgrade(ComboUpgrade.RANGE);
        source.upgrade(ComboUpgrade.RANGE); // 3200 blocks
        call("openWarpDialog", new Class<?>[] {Player.class, Combo.class, int.class}, stranger, source, 0);
        DialogRequest travel = lastDialog(stranger);
        assertEquals(List.of("combo.warp-pad.travel.button-public[name, Near, distance, 100]",
                "combo.warp-pad.travel.button-public[name, Too far, distance, 2000] warp-one-way[blocks, 500]",
                "combo.warp-pad.travel.button-public[name, Far, distance, 3000] warp-one-way[blocks, 1500]"), labels(travel));
        assertTrue(text(travel.buttons().get(0).tooltip()).contains("combo.warp-pad.travel.public[owner, Friend]"));
        assertTrue(text(travel.buttons().get(0).tooltip()).contains("combo.warp-pad.travel.reach-note[blocks, 3200]"));
    }

    @Test
    void manyPublicPadsArePaged() throws Exception {
        Combo source = pad("Square", 0, owner, true);
        for (int i = 1; i <= 30; i++) pad("P" + i, i * 10, friend, true);
        call("openWarpDialog", new Class<?>[] {Player.class, Combo.class, int.class}, stranger, source, 0);
        DialogRequest first = lastDialog(stranger);
        assertEquals(WarpPads.PAGE_SIZE + 1, first.buttons().size(), "12 pads and Next");
        assertEquals("dashboard.next[]", labels(first).get(WarpPads.PAGE_SIZE));
        button(first, "dashboard.next").action().accept(stranger, null);
        DialogRequest second = lastDialog(stranger);
        assertEquals("combo.warp-pad.travel.button-public[name, P13, distance, 130]", labels(second).get(0));
        assertTrue(labels(second).contains("dashboard.previous[]"));
        assertTrue(body(second).contains("combo.warp-pad.travel.page[page, 2, pages, 3, count, 30]"), body(second));
    }

    // ------------------------------------------------------------------ share page

    @Test
    void theSharePageTogglesThisPadAndAllPadsPerPlayer() throws Exception {
        Combo home = pad("Home", 0, owner, false);
        Combo other = pad("Other", 50, owner, false);
        call("openSharePage", new Class<?>[] {Player.class, BlockKey.class, int.class}, owner, home.key, 0);
        DialogRequest page = lastDialog(owner);
        List<String> labels = labels(page);
        assertEquals(List.of("combo.warp-pad.share-page.pad-off[player, Friend]", "combo.warp-pad.share-page.all-off[player, Friend]",
                "combo.warp-pad.share-page.pad-off[player, Stranger]", "combo.warp-pad.share-page.all-off[player, Stranger]"),
                labels.subList(0, 4), "the owner is not listed");

        button(page, "combo.warp-pad.share-page.pad-off[player, Friend]").action().accept(owner, null);
        assertTrue(home.padGuests().contains(friend.getUniqueId()));
        assertTrue(manager.warpGuests(owner.getUniqueId()).isEmpty(), "this pad only");
        assertEquals(WarpPads.Access.SHARED_PAD, WarpPads.access(friend.getUniqueId(), owner.getUniqueId(), java.util.Set.of(), home.padGuests(), false));
        assertTrue(other.padGuests().isEmpty(), "the other pad stays closed");

        DialogRequest after = lastDialog(owner);
        assertEquals("combo.warp-pad.share-page.pad-on[player, Friend]", labels(after).get(0));
        button(after, "combo.warp-pad.share-page.all-off[player, Stranger]").action().accept(owner, null);
        assertTrue(manager.warpGuests(owner.getUniqueId()).contains(stranger.getUniqueId()), "all pads, as /bi warppads share");

        // the offline guest stays on the list by stored name
        bukkit.when(Bukkit::getOnlinePlayers).thenAnswer(call -> List.of(owner));
        call("openSharePage", new Class<?>[] {Player.class, BlockKey.class, int.class}, owner, home.key, 0);
        assertEquals(List.of("combo.warp-pad.share-page.pad-on[player, combo.warp-pad.share-page.offline[player, Friend]]",
                "combo.warp-pad.share-page.all-off[player, combo.warp-pad.share-page.offline[player, Friend]]",
                "combo.warp-pad.share-page.pad-off[player, combo.warp-pad.share-page.offline[player, Stranger]]",
                "combo.warp-pad.share-page.all-on[player, combo.warp-pad.share-page.offline[player, Stranger]]"),
                labels(lastDialog(owner)).subList(0, 4));
    }

    @Test
    void aStrangerCannotOpenTheSharePage() throws Exception {
        Combo home = pad("Home", 0, owner, false);
        call("openSharePage", new Class<?>[] {Player.class, BlockKey.class, int.class}, stranger, home.key, 0);
        verify(plugin.core().dialogs(), never()).open(any(), eq(stranger), any(DialogRequest.class));
    }


    // ------------------------------------------------------------------ break protection

    @Test
    void aPublicPadIsBrokenOnlyByItsOwnerOrAnAdmin() throws Exception {
        Combo market = pad("Market", 0, owner, true);
        World world = Bukkit.getWorld(worldId);
        Block lodestone = mock(Block.class), obsidian = mock(Block.class);
        when(lodestone.getWorld()).thenReturn(world);
        when(lodestone.getY()).thenReturn(64);
        when(lodestone.getType()).thenReturn(Material.LODESTONE);
        when(obsidian.getWorld()).thenReturn(world);
        when(obsidian.getY()).thenReturn(63);
        when(obsidian.getType()).thenReturn(Material.CRYING_OBSIDIAN);
        when(obsidian.getRelative(0, 1, 0)).thenReturn(lodestone);
        List<Boolean> cancelled = new ArrayList<>();
        for (Player breaker : List.of(stranger, owner, admin)) for (Block block : List.of(lodestone, obsidian)) {
            BlockBreakEvent event = new BlockBreakEvent(block, breaker);
            manager.onPublicPadBreak(event);
            cancelled.add(event.isCancelled());
        }
        assertEquals(List.of(true, true, false, false, false, false), cancelled);
        market.publicPad(false);
        BlockBreakEvent privatePad = new BlockBreakEvent(lodestone, stranger);
        manager.onPublicPadBreak(privatePad);
        assertFalse(privatePad.isCancelled(), "private pads keep the old rule");
    }
}
