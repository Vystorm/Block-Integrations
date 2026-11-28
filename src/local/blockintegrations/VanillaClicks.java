package local.blockintegrations;

import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

/**
 * One rule for every right click on a block that BlockIntegrations answers with a menu or an action (2.47.0).
 *
 * <p>Vanilla lets a sneaking player use the item in hand against any block instead of the block itself: that is how
 * a hopper is attached to a furnace or chest, a block placed against an anvil, a bucket emptied next to a brewing
 * stand. So a sneak click with something in the main hand belongs to vanilla: no menu opens and the event is not
 * cancelled. The plugin's sneak gesture (furnaces, combos, towers, workstations, trap settings) stays for the empty
 * hand; plain right clicks are unchanged. The plugin has no tool item of its own that would need the gesture.
 *
 * <p>Every handler acts for the main hand only: the client sends one click per hand, so without that check a single
 * right click would act twice.
 */
final class VanillaClicks {
    private VanillaClicks() {}

    /** The same rule for an interact event (its hand, its item, its block). */
    static boolean leaveToVanilla(PlayerInteractEvent event) {
        return leaveToVanilla(event.getPlayer(), event.getHand(), event.getItem(), event.getClickedBlock());
    }

    /**
     * True when the plugin must not act on this click: an off-hand (or handless) click, or a sneaking player with an
     * item in the main hand (block items, buckets, flint and steel, spawn eggs, boats, bone meal and every other item:
     * vanilla decides what it does).
     *
     * @param clickedBlock the block that was clicked; the rule does not depend on it today
     */
    static boolean leaveToVanilla(Player player, EquipmentSlot hand, ItemStack item, Block clickedBlock) {
        if (hand != EquipmentSlot.HAND) return true;
        return player != null && player.isSneaking() && !empty(item);
    }

    /** No item: null, air or an empty stack (compared by constant, so it needs no server registry). */
    static boolean empty(ItemStack item) {
        if (item == null) return true;
        Material type = item.getType();
        return type == null || type == Material.AIR || type == Material.CAVE_AIR || type == Material.VOID_AIR
                || item.getAmount() <= 0;
    }
}
