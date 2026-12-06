package local.blockintegrations;

import static local.blockintegrations.FakeItems.box;
import static local.blockintegrations.FakeItems.full;
import static local.blockintegrations.FakeItems.stack;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import Vystorm.vystorm_core._coreMethods.dataStorage.AtomicFilesInterface;
import Vystorm.vystorm_core._uiMethods.autoGui.GuiCallbacks;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Material;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 2.49.0: the harvester's own inventory: fill order, full state, hoppers, rights, duplication guards, files. */
class HarvesterStorageTest {
    @TempDir Path directory;

    private final BlockKey key = new BlockKey(UUID.randomUUID(), 10, 64, -3);
    private final List<FakeItems.Box> created = new ArrayList<>();
    private final List<GuiCallbacks> callbacks = new ArrayList<>();
    private final List<Inventory> released = new ArrayList<>();
    private int changes;
    private boolean allowed = true;

    private final HarvesterStorage.Inventories inventories = new HarvesterStorage.Inventories() {
        @Override public Inventory create(InventoryHolder holder, int size, String title, GuiCallbacks gui) {
            FakeItems.Box box = new FakeItems.Box(size, holder);
            created.add(box);
            callbacks.add(gui);
            return box.inventory;
        }

        @Override public void release(Inventory inventory) {
            released.add(inventory);
        }
    };

    private HarvesterStorage storage(int slots) {
        return new HarvesterStorage(inventories, (player, at) -> allowed, () -> changes++, slots);
    }

    /** Text form of a fake item: "TYPE*amount". */
    private static final HarvesterStorage.Codec CODEC = new HarvesterStorage.Codec() {
        @Override public String encode(ItemStack item) { return item.getType().name() + "*" + item.getAmount(); }
        @Override public ItemStack decode(String text) {
            String[] parts = text.split("\\*");
            return stack(Material.valueOf(parts[0]), Integer.parseInt(parts[1]));
        }
    };

    // ---- fill order and full states

    @Test void yieldGoesIntoTheTouchingContainerFirstThenIntoStorageThenOnTheGround() {
        FakeItems.Box chest = box(1), own = box(1);
        List<ItemStack> rest = Harvester.deliver(List.of(stack(Material.WHEAT, 40), stack(Material.WHEAT, 40), stack(Material.WHEAT, 70)),
                chest.inventory, own.inventory);
        assertEquals(64, chest.count(Material.WHEAT), "the chest fills first");
        assertEquals(64, own.count(Material.WHEAT), "then the storage");
        assertEquals(1, rest.size());
        assertEquals(22, rest.get(0).getAmount(), "only what fits in neither is dropped");
    }

    @Test void withoutAContainerEverythingGoesIntoStorage() {
        FakeItems.Box own = box(27);
        assertEquals(List.of(), Harvester.deliver(List.of(stack(Material.CARROT, 5), stack(Material.POTATO, 3)), null, own.inventory));
        assertEquals(5, own.count(Material.CARROT));
        assertEquals(3, own.count(Material.POTATO));
    }

    @Test void withNeitherContainerNorStorageTheYieldDropsAsBefore() {
        ItemStack wheat = stack(Material.WHEAT, 3);
        assertEquals(List.of(wheat), Harvester.deliver(List.of(wheat), null, null));
        assertFalse(Harvester.waiting(null, null), "no place at all never pauses (old behaviour)");
    }

    @Test void theHarvesterWaitsOnlyWhenContainerAndStorageAreBothFull() {
        FakeItems.Box fullChest = full(2, Material.WHEAT), roomyChest = box(2), fullOwn = full(3, Material.WHEAT), roomyOwn = box(3);
        assertFalse(Harvester.waiting(fullChest.inventory, roomyOwn.inventory), "chest full, storage has room");
        assertFalse(Harvester.waiting(roomyChest.inventory, fullOwn.inventory), "storage full, chest has room");
        assertTrue(Harvester.waiting(fullChest.inventory, fullOwn.inventory));
        assertTrue(Harvester.waiting(null, fullOwn.inventory), "no chest and a full storage");
        assertTrue(Harvester.waiting(fullChest.inventory, null), "storage switched off: as before 2.49.0");
        FakeItems.Box partial = box(1);
        partial.slots[0] = stack(Material.WHEAT, 10);
        assertFalse(Harvester.waiting(null, partial.inventory));
        assertTrue(Harvester.fits(List.of(stack(Material.WHEAT, 54)), List.of(partial.inventory)));
        assertFalse(Harvester.fits(List.of(stack(Material.WHEAT, 55)), List.of(partial.inventory)));
        assertFalse(Harvester.fits(List.of(stack(Material.CARROT, 1)), List.of(partial.inventory)));
        assertEquals(10, partial.slots[0].getAmount());
    }

    @Test void storageFullStateFollowsTheLiveInventory() {
        HarvesterStorage storage = storage(9);
        assertFalse(storage.full(key));
        Inventory live = storage.inventory(key);
        for (int i = 0; i < 9; i++) live.setItem(i, stack(Material.WHEAT, 64));
        assertTrue(storage.full(key));
        assertEquals(9, storage.used(key));
        assertTrue(storage(0).full(key), "switched off counts as full: nothing goes there");
    }

    @Test void loweringBurnerSizeKeepsOccupiedRowsAccessible() {
        var storage = storage(9);
        int[] size = {9};
        storage.configureInput(k -> size[0], item -> true, (player, item) -> fail());
        storage.inventory(key).setItem(0, stack(Material.DIAMOND, 1));
        size[0] = 18;
        Inventory expanded = storage.inventory(key);
        assertEquals(18, expanded.getSize());
        expanded.setItem(17, stack(Material.DIAMOND_BLOCK, 1));
        size[0] = 9;
        storage.closeAll();
        assertEquals(Material.DIAMOND_BLOCK, storage.inventory(key).getItem(17).getType());
        storage.inventory(key).setItem(17, null);
        assertEquals(9, storage.inventory(key).getSize());
        assertEquals(Material.DIAMOND, storage.inventory(key).getItem(0).getType());
    }

    @Test void burnerRejectsIncomingZeroValueAndAllowsLegacyStackRemoval() {
        var storage = storage(9);
        var refused = new ArrayList<Material>();
        var values = MaterialValues.of(XpBurner.DEFAULT_VALUES);
        storage.configureInput(k -> 9, item -> values.accepts(item.getType()), (player, item) -> refused.add(item.getType()));
        var inventory = storage.inventory(key);
        var click = mock(InventoryClickEvent.class);
        when(click.getWhoClicked()).thenReturn(mock(Player.class));
        when(click.getInventory()).thenReturn(inventory);
        when(click.getClickedInventory()).thenReturn(inventory);
        ItemStack bedrock = stack(Material.BEDROCK, 1);
        when(click.getCursor()).thenReturn(bedrock);
        when(click.getAction()).thenReturn(org.bukkit.event.inventory.InventoryAction.PLACE_ALL);
        callbacks.get(0).click(click);
        verify(click).setCancelled(true);
        assertEquals(List.of(Material.BEDROCK), refused);
        clearInvocations(click);
        when(click.getAction()).thenReturn(org.bukkit.event.inventory.InventoryAction.PICKUP_ALL);
        callbacks.get(0).click(click);
        verify(click, never()).setCancelled(true);
    }

    // ---- hoppers

    @Test void aHopperTakesOneItemPerStepFromTheFirstSlotItCanTake() {
        FakeItems.Box own = box(3), hopper = box(5);
        own.slots[0] = stack(Material.WHEAT, 2);
        own.slots[2] = stack(Material.CARROT, 1);
        assertTrue(Harvester.pullOne(own.inventory, hopper.inventory, item -> true));
        assertEquals(1, own.slots[0].getAmount());
        assertEquals(1, hopper.count(Material.WHEAT));
        assertTrue(Harvester.pullOne(own.inventory, hopper.inventory, item -> true));
        assertNull(own.slots[0], "the last item leaves an empty slot");
        assertTrue(Harvester.pullOne(own.inventory, hopper.inventory, item -> true));
        assertNull(own.slots[2]);
        assertFalse(Harvester.pullOne(own.inventory, hopper.inventory, item -> true), "empty storage: nothing moves");
        assertEquals(2, hopper.count(Material.WHEAT));
        assertEquals(1, hopper.count(Material.CARROT));
    }

    @Test void aFullHopperTakesTheNextItemThatFitsOrNothing() {
        FakeItems.Box own = box(2), hopper = full(5, Material.WHEAT);
        own.slots[0] = stack(Material.WHEAT, 5);
        own.slots[1] = stack(Material.CARROT, 5);
        assertFalse(Harvester.pullOne(own.inventory, hopper.inventory, item -> true));
        assertEquals(5, own.slots[0].getAmount());
        assertEquals(5, own.slots[1].getAmount(), "nothing lost when the hopper is full");
        hopper.slots[4] = null;
        assertTrue(Harvester.pullOne(own.inventory, hopper.inventory, item -> item.getType() != Material.WHEAT));
        assertEquals(4, own.slots[1].getAmount(), "a refused candidate is skipped, the next one moves");
        assertEquals(5, own.slots[0].getAmount());
    }

    @Test void hopperSpotsAreTheContainerSpotsOfTheHarvester() {
        org.bukkit.block.Block composter = mock(org.bukkit.block.Block.class), hay = mock(org.bukkit.block.Block.class);
        Map<org.bukkit.block.BlockFace, org.bukkit.block.Block> around = new HashMap<>();
        when(composter.getRelative(org.bukkit.block.BlockFace.DOWN)).thenReturn(hay);
        for (org.bukkit.block.BlockFace face : org.bukkit.block.BlockFace.values()) {
            org.bukkit.block.Block a = mock(org.bukkit.block.Block.class), b = mock(org.bukkit.block.Block.class);
            if (face != org.bukkit.block.BlockFace.DOWN) when(composter.getRelative(face)).thenReturn(a);
            when(hay.getRelative(face)).thenReturn(b);
            around.put(face, b);
        }
        List<org.bukkit.block.Block> spots = Harvester.hopperSpots(composter);
        assertEquals(9, spots.size(), "4 beside the composter, 4 beside the hay bale, 1 below it");
        assertTrue(spots.contains(around.get(org.bukkit.block.BlockFace.DOWN)));
        assertFalse(spots.contains(hay), "the hay bale itself is no spot");
    }

    // ---- access rights

    @Test void onlyOwnerSharedPlayersAndAdminsMayOpen() {
        UUID owner = UUID.randomUUID(), guest = UUID.randomUUID(), stranger = UUID.randomUUID();
        assertTrue(HarvesterStorage.mayOpen(owner, false, owner, Set.of()));
        assertTrue(HarvesterStorage.mayOpen(guest, false, owner, Set.of(guest)));
        assertFalse(HarvesterStorage.mayOpen(stranger, false, owner, Set.of(guest)));
        assertTrue(HarvesterStorage.mayOpen(stranger, true, owner, Set.of()));
        assertFalse(HarvesterStorage.mayOpen(stranger, false, null, Set.of()), "an ownerless harvester is claimed first");
        assertTrue(HarvesterStorage.mayOpen(stranger, true, null, null));
    }

    @Test void aViewerWhoLostTheRightIsStoppedAtTheNextClick() {
        HarvesterStorage storage = storage(27);
        Inventory live = storage.inventory(key);
        Player player = mock(Player.class);
        InventoryClickEvent click = mock(InventoryClickEvent.class);
        when(click.getWhoClicked()).thenReturn(player);
        when(click.getInventory()).thenReturn(live);
        callbacks.get(0).click(click);
        verify(click, never()).setCancelled(true);
        assertEquals(1, changes, "an allowed click schedules a save");
        allowed = false;
        callbacks.get(0).click(click);
        verify(click).setCancelled(true);
        verify(player).closeInventory();
        assertEquals(1, changes);
    }

    // ---- duplication guards

    @Test void twoViewersShareOneLiveInventory() {
        HarvesterStorage storage = storage(27);
        Inventory first = storage.inventory(key), second = storage.inventory(key);
        assertSame(first, second, "one object for every viewer, hopper and harvest pass");
        assertEquals(1, created.size());
        first.setItem(0, stack(Material.WHEAT, 10));
        assertEquals(10, second.getItem(0).getAmount(), "what one takes the other sees at once");
        assertSame(first, storage.forHarvest(key));
    }

    @Test void breakingWhileOpenClosesEveryViewerAndHandsTheItemsOutOnce() {
        HarvesterStorage storage = storage(27);
        Inventory live = storage.inventory(key);
        live.setItem(3, stack(Material.WHEAT, 20));
        live.setItem(7, stack(Material.CARROT, 5));
        HumanEntity a = mock(HumanEntity.class), b = mock(HumanEntity.class);
        created.get(0).viewers.addAll(List.of(a, b));
        doAnswer(call -> created.get(0).viewers.remove(a)).when(a).closeInventory();
        doAnswer(call -> created.get(0).viewers.remove(b)).when(b).closeInventory();
        int before = changes;

        List<ItemStack> items = storage.takeAll(key);
        verify(a).closeInventory();
        verify(b).closeInventory();
        assertEquals(2, items.size());
        assertTrue(live.isEmpty(), "the old inventory is emptied");
        assertEquals(List.of(live), released);
        assertEquals(List.of(), storage.takeAll(key), "a second break gets nothing");
        assertFalse(storage.hasItems(key));

        // a close or click arriving afterwards on the old inventory changes nothing and saves nothing
        InventoryCloseEvent close = mock(InventoryCloseEvent.class);
        when(close.getInventory()).thenReturn(live);
        callbacks.get(0).close(close);
        InventoryClickEvent click = mock(InventoryClickEvent.class);
        Player late = mock(Player.class);
        when(click.getWhoClicked()).thenReturn(late);
        when(click.getInventory()).thenReturn(live);
        callbacks.get(0).click(click);
        verify(click).setCancelled(true);
        assertEquals(before + 1, changes, "only the break itself saved");
        assertNotSame(live, storage.inventory(key), "a new harvester at the spot starts empty");
        assertTrue(storage.inventory(key).isEmpty());
    }

    @Test void serverStopClosesViewersAndKeepsTheContents() {
        HarvesterStorage storage = storage(27);
        Inventory live = storage.inventory(key);
        live.setItem(0, stack(Material.BEETROOT, 9));
        HumanEntity viewer = mock(HumanEntity.class);
        created.get(0).viewers.add(viewer);
        storage.closeAll();
        verify(viewer).closeInventory();
        assertFalse(storage.isLive(key));
        assertEquals(1, storage.used(key));
        Inventory again = storage.inventory(key);
        assertNotSame(live, again);
        assertEquals(9, again.getItem(0).getAmount());
    }

    // ---- sizes, save and load

    @Test void sizesAreRowsAndNeverSmallerThanWhatIsInUse() {
        assertEquals(0, HarvesterStorage.boundedSlots(0));
        assertEquals(0, HarvesterStorage.boundedSlots(-5));
        assertEquals(9, HarvesterStorage.boundedSlots(1));
        assertEquals(27, HarvesterStorage.boundedSlots(27));
        assertEquals(36, HarvesterStorage.boundedSlots(30));
        assertEquals(54, HarvesterStorage.boundedSlots(500));
        HarvesterStorage storage = storage(54);
        storage.inventory(key).setItem(40, stack(Material.WHEAT, 1));
        storage.closeAll();
        storage.slots(9);
        assertEquals(45, storage.sizeFor(key), "a smaller setting keeps the rows in use");
        assertEquals(45, storage.inventory(key).getSize());
        assertEquals(1, storage.inventory(key).getItem(40).getAmount());
        storage.slots(0);
        assertFalse(storage.enabled());
        assertNull(storage.forHarvest(key), "switched off: no new harvest goes in");
        assertNotNull(storage.inventory(key), "what is stored can still be taken out");
    }

    @Test void saveAndLoadRoundTripThroughTheFileAndLeaveGoneHarvestersOut() throws Exception {
        HarvesterStorage storage = storage(27);
        storage.inventory(key).setItem(0, stack(Material.WHEAT, 33));
        storage.inventory(key).setItem(26, stack(Material.POTATO, 2));
        BlockKey gone = new BlockKey(key.worldId(), 0, 0, 0);
        storage.inventory(gone).setItem(1, stack(Material.CARROT, 7));
        Path file = directory.resolve("harvester-storage.json");
        var store = new StateFile<>(file, "BlockIntegrations/Test", HarvesterStorage.State.class, HarvesterStorage.STATE_SCHEMA,
                Map.of(), HarvesterStorage.State::empty, AtomicFilesInterface.DEFAULT);
        store.save(storage.snapshot(CODEC));
        assertTrue(Files.readString(file).contains("\"schema\": 1") || Files.readString(file).contains("\"schema\":1"));

        HarvesterStorage loaded = storage(27);
        assertEquals(1, loaded.load(store.load(), CODEC, Set.of(key)), "one stack of a harvester that is gone");
        assertEquals(33, loaded.contents(key)[0].getAmount());
        assertEquals(2, loaded.contents(key)[26].getAmount());
        assertFalse(loaded.hasItems(gone));
        assertEquals(2, loaded.used(key));
    }

    @Test void brokenEntriesAreSkippedNotFatal() {
        HarvesterStorage storage = storage(27);
        var state = new HarvesterStorage.State(Map.of(key.serialize(), Map.of(0, "WHEAT*3", 1, "nonsense", 99, "WHEAT*1"),
                "not-a-key", Map.of(0, "WHEAT*1")));
        assertEquals(0, storage.load(state, CODEC, Set.of(key)));
        assertEquals(1, storage.used(key));
    }

    /**
     * 2.48.0 only knows combos.json, whose entries carry no storage: it never reads or rewrites harvester-storage.json,
     * so items survive a downgrade and an upgrade again. The new vacuum key in combos.json is ignored by 2.48.0's record
     * type, and a 2.48.0 file reads in 2.49.0 with automatic mode off.
     */
    @Test void oldVersionRoundTrip() throws Exception {
        Path combosFile = directory.resolve("combos.json"), storageFile = directory.resolve("harvester-storage.json");
        var combos = new StateFile<>(combosFile, "BlockIntegrations/Test", ComboManager.CombosState.class, ComboManager.STATE_SCHEMA,
                Map.of(), ComboManager.CombosState::empty, AtomicFilesInterface.DEFAULT);
        var record = new ComboManager.ComboRecord("vacuum", UUID.randomUUID().toString(), Map.of("range", 1), null, null, null, null, null, true);
        combos.save(new ComboManager.CombosState(Map.of("v", record)));
        assertTrue(Files.readString(combosFile).contains("\"automatic\""));
        assertEquals(Boolean.TRUE, combos.load().combos().get("v").automatic());

        // 2.48.0 reads the same file with its own (older) record type
        var old = new StateFile<>(combosFile, "BlockIntegrations/Test", CombosState248.class, ComboManager.STATE_SCHEMA,
                Map.of(), CombosState248::empty, AtomicFilesInterface.DEFAULT);
        CombosState248 read = old.load();
        assertEquals(1, read.combos().get("v").levels().get("range"));
        var storageStore = new StateFile<>(storageFile, "BlockIntegrations/Test", HarvesterStorage.State.class, HarvesterStorage.STATE_SCHEMA,
                Map.of(), HarvesterStorage.State::empty, AtomicFilesInterface.DEFAULT);
        HarvesterStorage storage = storage(27);
        storage.inventory(key).setItem(5, stack(Material.WHEAT, 12));
        storageStore.save(storage.snapshot(CODEC));
        String before = Files.readString(storageFile);
        old.save(read); // 2.48.0 writes combos.json back
        assertEquals(before, Files.readString(storageFile), "the storage file is untouched by the old version");
        assertNull(combos.load().combos().get("v").automatic(), "the old writer drops the flag: the vacuum is simply manual again");

        HarvesterStorage again = storage(27);
        again.load(storageStore.load(), CODEC, Set.of(key));
        assertEquals(12, again.contents(key)[5].getAmount(), "back after the upgrade");
    }

    /** combos.json records exactly as 2.48.0 declares them. */
    record CombosState248(Map<String, ComboRecord248> combos, Map<String, List<String>> warpAccess) {
        static CombosState248 empty() { return new CombosState248(Map.of(), Map.of()); }
    }

    record ComboRecord248(String type, String owner, Map<String, Integer> levels, String name, Integer xp, String harvestProfile,
            Boolean publicPad, List<String> guests) {}
}
