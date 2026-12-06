package local.blockintegrations;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import org.bukkit.Material;
import org.bukkit.entity.HumanEntity;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

/**
 * Item stacks and inventories for tests without a server: a stack is a mock with a real amount, a type and a stack
 * limit; an inventory is a proxy that stacks like Bukkit's (similar stacks first, then empty slots; the leftover map
 * holds the passed stack with its amount reduced).
 */
final class FakeItems {
    private FakeItems() {}

    static ItemStack stack(Material type, int amount) {
        return stack(type, amount, 64);
    }

    static ItemStack stack(Material type, int amount, int max) {
        ItemStack stack = mock(ItemStack.class);
        int[] count = {amount};
        when(stack.getType()).thenReturn(type);
        when(stack.getAmount()).thenAnswer(call -> count[0]);
        when(stack.getMaxStackSize()).thenReturn(max);
        doAnswer(call -> { count[0] = call.getArgument(0); return null; }).when(stack).setAmount(anyInt());
        when(stack.isSimilar(any())).thenAnswer(call -> call.getArgument(0) instanceof ItemStack other && other.getType() == type);
        when(stack.clone()).thenAnswer(call -> stack(type, count[0], max));
        return stack;
    }

    /** A fake inventory; {@code viewers} is live (add HumanEntity mocks to it). */
    static final class Box {
        final ItemStack[] slots;
        final List<HumanEntity> viewers = new ArrayList<>();
        final InventoryHolder holder;
        final Inventory inventory;

        Box(int size, InventoryHolder holder) {
            slots = new ItemStack[size];
            this.holder = holder;
            inventory = (Inventory) Proxy.newProxyInstance(Inventory.class.getClassLoader(), new Class<?>[] {Inventory.class}, (proxy, method, args) -> {
                switch (method.getName()) {
                    case "getMaxStackSize": return 64;
                    case "getSize": return slots.length;
                    case "getContents": case "getStorageContents": return slots.clone();
                    case "setContents": case "setStorageContents": {
                        ItemStack[] in = (ItemStack[]) args[0];
                        Arrays.fill(slots, null);
                        for (int i = 0; i < Math.min(in.length, slots.length); i++) slots[i] = in[i];
                        return null;
                    }
                    case "getItem": return slots[(int) args[0]];
                    case "setItem": slots[(int) args[0]] = (ItemStack) args[1]; return null;
                    case "clear": if (args == null || args.length == 0) Arrays.fill(slots, null); else slots[(int) args[0]] = null; return null;
                    case "isEmpty": for (ItemStack item : slots) if (!HarvesterStorage.empty(item)) return false; return true;
                    case "getViewers": return viewers;
                    case "getHolder": return holder;
                    case "addItem": return add((ItemStack[]) args[0]);
                    case "hashCode": return System.identityHashCode(proxy);
                    case "equals": return proxy == args[0];
                    case "toString": return "FakeInventory" + Arrays.toString(slots);
                    default: throw new UnsupportedOperationException(method.getName());
                }
            });
        }

        private HashMap<Integer, ItemStack> add(ItemStack[] items) {
            HashMap<Integer, ItemStack> left = new HashMap<>();
            for (int index = 0; index < items.length; index++) {
                ItemStack item = items[index];
                int amount = item.getAmount();
                for (ItemStack slot : slots) {
                    if (amount == 0) break;
                    if (HarvesterStorage.empty(slot) || !slot.isSimilar(item)) continue;
                    int room = slot.getMaxStackSize() - slot.getAmount();
                    int moved = Math.max(0, Math.min(room, amount));
                    slot.setAmount(slot.getAmount() + moved);
                    amount -= moved;
                }
                for (int i = 0; i < slots.length && amount > 0; i++) {
                    if (!HarvesterStorage.empty(slots[i])) continue;
                    int moved = Math.min(item.getMaxStackSize(), amount);
                    slots[i] = stack(item.getType(), moved, item.getMaxStackSize());
                    amount -= moved;
                }
                if (amount > 0) {
                    item.setAmount(amount);
                    left.put(index, item);
                }
            }
            return left;
        }

        int count(Material type) {
            int total = 0;
            for (ItemStack item : slots) if (!HarvesterStorage.empty(item) && item.getType() == type) total += item.getAmount();
            return total;
        }
    }

    static Box box(int size) {
        return new Box(size, null);
    }

    /** Fills every slot with a full stack of {@code type}. */
    static Box full(int size, Material type) {
        Box box = box(size);
        for (int i = 0; i < size; i++) box.slots[i] = stack(type, 64);
        return box;
    }
}
