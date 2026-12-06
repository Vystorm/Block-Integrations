package local.blockintegrations;

import Vystorm.vystorm_core.API;
import Vystorm.vystorm_core.panel.FallbackContext;
import Vystorm.vystorm_core.panel.PanelAction;
import Vystorm.vystorm_core.panel.PanelSpec;
import Vystorm.vystorm_core.panel.Result;
import Vystorm.vystorm_core.picker.PickKind;
import Vystorm.vystorm_core.picker.PickReturn;
import Vystorm.vystorm_core.picker.PickVerdict;
import Vystorm.vystorm_core.picker.Picked;
import Vystorm.vystorm_core.picker.WorldPick;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;

/**
 * The parts of "Chest priorities" that name Vystorm Core 0.71.0 types (world pick, pick return, chest fallback
 * context). Only reached after {@code CoreApi.has("world-pick")} or {@code CoreApi.has("panel-fallback-context")}, so
 * the plugin still loads on Core 0.65.0.
 */
final class ChestPriorityPick {
    private ChestPriorityPick() {}

    /** The chest fallback with a returning pick's result in its status slot. */
    static void contextFallback(PanelSpec.Builder spec, ChestPriorityPanel panel) {
        spec.contextFallback((player, ctx) -> {
            Result status = ctx.result().orElse(null);
            // the status slot shows the result: no extra chat line, but only once the chest is really open
            if (panel.openChest(player, ctx, status) && status != null && !status.message().isEmpty()) ctx.resultShown();
        });
    }

    /** From the screen: back to the list with its session after the pick (chosen or cancelled). */
    static Result fromPanel(BlockIntegrations plugin, API core, PanelAction action, ChestPriorityPanel panel) {
        return core.gui().pickers().world(action, pick(plugin, action.player(), panel));
    }

    /** From the chest: back to the same panel where Core gave a context, else to this chest. */
    static void fromChest(BlockIntegrations plugin, API core, Player player, Object context, ChestPriorityPanel panel) {
        PickReturn back = context instanceof FallbackContext ctx ? PickReturn.panel(ctx)
                : PickReturn.to(next -> { panel.openChest(next, null, null); });
        core.gui().pickers().world(plugin.host(), player, pick(plugin, player, panel), back);
    }

    static WorldPick pick(BlockIntegrations plugin, Player viewer, ChestPriorityPanel panel) {
        return WorldPick.builder(plugin.lang().plain(viewer, "chest-priority.menu.pick-title"))
                .subtitle(plugin.lang().plain(viewer, "chest-priority.menu.pick-subtitle"))
                .target(PickKind.CONTAINER)
                .blocks(plugin::priorityChest)
                .check((player, c) -> plugin.chestPriorities(player).preferred().size() >= ChestPreferences.MAX_PREFERRED
                        ? PickVerdict.deny(plugin.lang().plain(player, "chest-priority.limit")) : PickVerdict.ok())
                .onPick((player, c) -> {
                    if (!(c.target() instanceof Picked.Container container)) return Result.error(plugin.lang().plain(player, "chest-priority.look-at-chest"));
                    World world = Bukkit.getWorld(container.world());
                    Block block = world == null ? null : world.getBlockAt(container.block().x(), container.block().y(), container.block().z());
                    ChestPriorityPanel.Outcome outcome = panel.add(player, block);
                    String text = panel.text(player, outcome);
                    return outcome.added() ? Result.ok(text) : Result.error(text);
                })
                .build();
    }
}
