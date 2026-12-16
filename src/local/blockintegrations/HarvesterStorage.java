package local.blockintegrations;

import Vystorm.vystorm_core._uiMethods.autoGui.GuiCallbacks;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.BiPredicate;
import org.bukkit.Material;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

/**
 * The harvester's own inventory (2.49.0). One shared live inventory per harvester, created on first use: every viewer,
 * every harvest pass and every hopper works on that same object, so two players looking at it at once see the same
 * slots and nothing can be taken twice. Harvesters that were never used this session keep their contents as a plain
 * array until then. Closing the inventory only schedules a save; breaking the harvester closes it for every viewer,
 * empties it and hands the items to the caller once ({@link #takeAll}).
 *
 * <p>Saved in its own file ({@code harvester-storage.json}, see {@link State}): 2.48.0 never reads or rewrites it, so
 * stored items survive a downgrade and come back with the next upgrade.</p>
 */
final class HarvesterStorage {
    static final int MAX_SLOTS = 54;
    static final int DEFAULT_SLOTS = 27;

    /** Core's managed inventories (the tests use plain fakes). */
    interface Inventories {
        Inventory create(InventoryHolder holder, int size, String title, GuiCallbacks callbacks);

        void release(Inventory inventory);
    }

    /** Item text form (Core's data encoder on the server). */
    interface Codec {
        String encode(ItemStack item);

        ItemStack decode(String text);
    }

    /** Marks the live inventories as harvester storage. */
    static final class Holder implements InventoryHolder {
        final BlockKey key;
        private Inventory inventory;

        Holder(BlockKey key) {
            this.key = key;
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    /** {@code harvester-storage.json}, schema 1: harvester block key to slot number to Core-encoded item. */
    record State(Map<String, Map<Integer, String>> storage) {
        State {
            storage = storage == null ? Map.of() : Map.copyOf(storage);
        }

        static State empty() {
            return new State(Map.of());
        }
    }

    static final int STATE_SCHEMA = 1;

    private final Inventories inventories;
    /** Who may still move items while the inventory is open (checked on every click and drag). */
    private final BiPredicate<Player, BlockKey> mayUse;
    private final Runnable changed;
    private final Map<BlockKey, ItemStack[]> stored = new HashMap<>();
    private final Map<BlockKey, Inventory> live = new HashMap<>();
    private int slots;
    private java.util.function.ToIntFunction<BlockKey> configuredSize = key -> slots;
    private java.util.function.Predicate<ItemStack> acceptInput;
    private java.util.function.BiConsumer<Player, ItemStack> refusedInput;

    void configureInput(java.util.function.ToIntFunction<BlockKey> size, java.util.function.Predicate<ItemStack> accept,
            java.util.function.BiConsumer<Player, ItemStack> refused) {
        configuredSize = size;
        acceptInput = accept;
        refusedInput = refused;
    }

    private String title = "Harvester";

    HarvesterStorage(Inventories inventories, BiPredicate<Player, BlockKey> mayUse, Runnable changed, int slots) {
        this.inventories = inventories;
        this.mayUse = mayUse;
        this.changed = changed;
        slots(slots);
    }

    /** Configured size: 0 (no storage) or 9 to 54 in rows of 9. */
    static int boundedSlots(int configured) {
        if (configured <= 0) return 0;
        return Math.min(MAX_SLOTS, Math.max(9, (configured + 8) / 9 * 9));
    }

    synchronized void slots(int configured) {
        slots = boundedSlots(configured);
    }

    synchronized int slots() {
        return slots;
    }

    /** Whether new harvests may go into storage (combos.harvester.storage-slots above 0). */
    boolean enabled() {
        return slots > 0;
    }

    void title(String title) {
        if (title != null && !title.isBlank()) this.title = title;
    }

    /** Configured size, but never smaller than the slots in use (a smaller setting never loses items). */
    synchronized int sizeFor(BlockKey key) {
        ItemStack[] contents = contents(key);
        int last = -1;
        for (int slot = 0; slot < contents.length; slot++) if (!empty(contents[slot])) last = slot;
        int needed = (last + 1 + 8) / 9 * 9;
        return Math.max(configuredSize.applyAsInt(key), Math.min(MAX_SLOTS, needed));
    }

    /**
     * The live inventory of a harvester, created on first use; null while storage is switched off and nothing is
     * stored there. Every caller gets the same object until {@link #takeAll} or {@link #closeAll}.
     */
    synchronized Inventory inventory(BlockKey key) {
        Inventory open = live.get(key);
        if (open != null && acceptInput == null) return open;
        int size = sizeFor(key);
        if (open != null) {
            if (open.getSize() == size) return open;
            for (HumanEntity viewer : new ArrayList<>(open.getViewers())) viewer.closeInventory();
            stored.put(key, open.getContents().clone());
            open.clear();
            live.remove(key);
            inventories.release(open);
        }
        if (size <= 0) return null;
        Holder holder = new Holder(key);
        Inventory created = inventories.create(holder, size, title, new GuiCallbacks() {
            @Override public void click(InventoryClickEvent event) { onClick(event, holder); }
            @Override public void drag(InventoryDragEvent event) { onDrag(event, holder); }
            @Override public void close(InventoryCloseEvent event) { onClose(event, holder); }
        });
        holder.inventory = created;
        ItemStack[] contents = stored.remove(key);
        if (contents != null) created.setContents(Arrays.copyOf(contents, created.getSize()));
        live.put(key, created);
        return created;
    }

    /** The inventory a harvest pass may fill, or null when storage is switched off. */
    synchronized Inventory forHarvest(BlockKey key) {
        return enabled() ? inventory(key) : null;
    }

    /** True while the inventory is in memory as a live object (tests and status). */
    synchronized boolean isLive(BlockKey key) {
        return live.containsKey(key);
    }

    /** A copy of the current contents (live or stored), never null. */
    synchronized ItemStack[] contents(BlockKey key) {
        Inventory open = live.get(key);
        if (open != null) return open.getContents().clone();
        ItemStack[] contents = stored.get(key);
        return contents == null ? new ItemStack[0] : contents.clone();
    }

    /** Occupied slots. */
    synchronized int used(BlockKey key) {
        int used = 0;
        for (ItemStack item : contents(key)) if (!empty(item)) used++;
        return used;
    }

    synchronized boolean hasItems(BlockKey key) {
        return used(key) > 0;
    }

    /** Keys that hold at least one item (for the hopper pass). */
    synchronized List<BlockKey> keysWithItems() {
        List<BlockKey> keys = new ArrayList<>();
        for (Map.Entry<BlockKey, Inventory> entry : live.entrySet()) if (!entry.getValue().isEmpty()) keys.add(entry.getKey());
        for (Map.Entry<BlockKey, ItemStack[]> entry : stored.entrySet()) {
            for (ItemStack item : entry.getValue()) if (!empty(item)) { keys.add(entry.getKey()); break; }
        }
        return keys;
    }

    /** Full: no empty slot left (partly filled stacks do not count as room), as for the touching container. */
    synchronized boolean full(BlockKey key) {
        if (!enabled()) return true;
        Inventory open = live.get(key);
        ItemStack[] contents = open != null ? open.getStorageContents() : Arrays.copyOf(contents(key), sizeFor(key));
        return TowerLootCapacity.isFull(contents);
    }

    /**
     * The harvester is gone: its inventory is closed for every viewer first (a viewer's cursor item goes back to that
     * viewer as with any closed chest), then emptied; the items are returned exactly once. Later closes or clicks of
     * the old inventory change nothing.
     */
    synchronized List<ItemStack> takeAll(BlockKey key) {
        List<ItemStack> items = new ArrayList<>();
        Inventory open = live.remove(key);
        if (open != null) {
            for (HumanEntity viewer : new ArrayList<>(open.getViewers())) viewer.closeInventory();
            for (ItemStack item : open.getContents()) if (!empty(item)) items.add(item);
            open.clear();
            inventories.release(open);
        }
        ItemStack[] rest = stored.remove(key);
        if (rest != null) for (ItemStack item : rest) if (!empty(item)) items.add(item);
        if (!items.isEmpty()) changed.run();
        return items;
    }

    /** Server stop and reload: every viewer is closed, the contents are kept as stored arrays, the inventories freed. */
    synchronized void closeAll() {
        for (Map.Entry<BlockKey, Inventory> entry : List.copyOf(live.entrySet())) {
            Inventory inventory = entry.getValue();
            for (HumanEntity viewer : new ArrayList<>(inventory.getViewers())) viewer.closeInventory();
            live.remove(entry.getKey());
            ItemStack[] contents = inventory.getContents().clone();
            if (anyItem(contents)) stored.put(entry.getKey(), contents);
            inventories.release(inventory);
        }
    }

    /** Snapshot for the file (server thread). */
    synchronized State snapshot(Codec codec) {
        Map<String, Map<Integer, String>> out = new TreeMap<>();
        Map<BlockKey, ItemStack[]> all = new LinkedHashMap<>(stored);
        for (Map.Entry<BlockKey, Inventory> entry : live.entrySet()) all.put(entry.getKey(), entry.getValue().getContents());
        for (Map.Entry<BlockKey, ItemStack[]> entry : all.entrySet()) {
            Map<Integer, String> slotsOut = new TreeMap<>();
            ItemStack[] contents = entry.getValue();
            for (int slot = 0; slot < contents.length; slot++) {
                if (empty(contents[slot])) continue;
                String text = codec.encode(contents[slot]);
                if (text != null) slotsOut.put(slot, text);
            }
            if (!slotsOut.isEmpty()) out.put(entry.getKey().serialize(), slotsOut);
        }
        return new State(out);
    }

    /**
     * Replaces what is in memory with a loaded file. Entries of block keys that are no harvester any more (broken
     * while 2.48.0 ran) are left out and counted; the caller logs them.
     *
     * @return the number of items left out
     */
    static void validate(State state, Codec codec, Set<BlockKey> known) {
        state.storage().forEach((key, slots) -> {
            if (!known.contains(BlockKey.parse(key))) throw new IllegalArgumentException("unknown machine " + key);
            slots.forEach((slot, encoded) -> {
                if (slot < 0 || slot >= MAX_SLOTS || empty(codec.decode(encoded))) throw new IllegalArgumentException("invalid stored item");
            });
        });
    }

    synchronized int load(State state, Codec codec, Set<BlockKey> harvesters) {
        for (Inventory inventory : live.values()) inventories.release(inventory);
        live.clear();
        stored.clear();
        int orphans = 0;
        for (Map.Entry<String, Map<Integer, String>> entry : state.storage().entrySet()) {
            BlockKey key;
            try {
                key = BlockKey.parse(entry.getKey());
            } catch (RuntimeException invalid) {
                continue;
            }
            ItemStack[] contents = new ItemStack[MAX_SLOTS];
            int count = 0;
            for (Map.Entry<Integer, String> slot : entry.getValue().entrySet()) {
                if (slot.getKey() == null || slot.getKey() < 0 || slot.getKey() >= MAX_SLOTS || slot.getValue() == null) continue;
                ItemStack item;
                try {
                    item = codec.decode(slot.getValue());
                } catch (RuntimeException broken) {
                    continue;
                }
                if (empty(item)) continue;
                contents[slot.getKey()] = item;
                count++;
            }
            if (count == 0) continue;
            if (!harvesters.contains(key)) {
                orphans += count;
                continue;
            }
            stored.put(key, contents);
        }
        return orphans;
    }

    /** May this viewer open and use the storage: an admin, the owner, or a player the owner shares all warp pads with. */
    static boolean mayOpen(UUID viewer, boolean admin, UUID owner, Set<UUID> guests) {
        if (admin) return true;
        if (viewer == null || owner == null) return false;
        return viewer.equals(owner) || guests != null && guests.contains(viewer);
    }

    private void onClick(InventoryClickEvent event, Holder holder) {
        if (!allowed(event.getWhoClicked(), holder, event.getInventory())) {
            event.setCancelled(true);
            event.getWhoClicked().closeInventory();
            return;
        }
        if (acceptInput != null) {
            Player player = (Player) event.getWhoClicked();
            boolean top = event.getClickedInventory() == event.getInventory();
            // Match by name because these bundle actions were added after 1.20.6.
            String action = event.getAction().name();
            if (top && (action.equals("PLACE_ALL_INTO_BUNDLE") || action.equals("PLACE_SOME_INTO_BUNDLE"))) {
                refusedInput.accept(player, event.getCurrentItem());
                event.setCancelled(true);
                return;
            }
            if (top && action.equals("PLACE_FROM_BUNDLE")
                    && event.getCursor().getItemMeta() instanceof org.bukkit.inventory.meta.BundleMeta bundle) {
                for (ItemStack inside : bundle.getItems()) {
                    if (reject(player, inside)) {
                        event.setCancelled(true);
                        return;
                    }
                }
            }
            ItemStack incoming = switch (event.getAction()) {
                case MOVE_TO_OTHER_INVENTORY -> top ? null : event.getCurrentItem();
                case PLACE_ALL, PLACE_SOME, PLACE_ONE, SWAP_WITH_CURSOR -> top ? event.getCursor() : null;
                case HOTBAR_SWAP, HOTBAR_MOVE_AND_READD -> !top ? null : event.getHotbarButton() >= 0
                        ? player.getInventory().getItem(event.getHotbarButton()) : player.getInventory().getItemInOffHand();
                default -> null;
            };
            if (reject(player, incoming)) {
                event.setCancelled(true);
                return;
            }
        }
        changed.run();
    }

    private void onDrag(InventoryDragEvent event, Holder holder) {
        if (!allowed(event.getWhoClicked(), holder, event.getInventory())) {
            event.setCancelled(true);
            event.getWhoClicked().closeInventory();
            return;
        }
        if (acceptInput != null && event.getRawSlots().stream().anyMatch(slot -> slot < event.getInventory().getSize())
                && reject((Player) event.getWhoClicked(), event.getOldCursor())) {
            event.setCancelled(true);
            return;
        }
        changed.run();
    }

    private boolean reject(Player player, ItemStack incoming) {
        if (empty(incoming) || acceptInput.test(incoming)) return false;
        refusedInput.accept(player, incoming);
        return true;
    }

    private void onClose(InventoryCloseEvent event, Holder holder) {
        // after takeAll the old inventory is no longer ours: nothing is written back
        if (live.get(holder.key) == event.getInventory()) changed.run();
    }

    private boolean allowed(HumanEntity who, Holder holder, Inventory inventory) {
        return who instanceof Player player && live.get(holder.key) == inventory && mayUse.test(player, holder.key);
    }

    private static boolean anyItem(ItemStack[] contents) {
        for (ItemStack item : contents) if (!empty(item)) return true;
        return false;
    }

    static boolean empty(ItemStack item) {
        if (item == null) return true;
        Material type = item.getType();
        return type == null || type == Material.AIR || type == Material.CAVE_AIR || type == Material.VOID_AIR || item.getAmount() <= 0;
    }
}
