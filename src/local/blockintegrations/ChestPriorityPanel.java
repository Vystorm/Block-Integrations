package local.blockintegrations;

import Vystorm.vystorm_core.compat.InventoryCompat;
import Vystorm.vystorm_core.API;
import Vystorm.vystorm_core.CoreApi;
import Vystorm.vystorm_core._uiMethods.autoGui.GuiCallbacks;
import Vystorm.vystorm_core.compat.dialog.DialogBody;
import Vystorm.vystorm_core.compat.dialog.DialogButton;
import Vystorm.vystorm_core.compat.dialog.DialogRequest;
import Vystorm.vystorm_core.lang.Lang;
import Vystorm.vystorm_core.panel.*;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

/**
 * "Chest priorities" (2.47.0): {@code /bi chestpriority add|remove|list|clear} as a menu, reached from {@code /bi menu}
 * and from the sorter's and the vacuum's own menu. The list shows the preferred chests in order and the overflow chest;
 * Remove and Clear all ask first. "Add a chest" starts Core's world pick of kind CONTAINER (capability
 * {@code world-pick}, Core 0.71.0): the player points at the chest and left-clicks it, and comes back here. Without
 * the capability the button adds the chest the player looks at, as the command does, or asks them to look at one and
 * click again. The data is the same per-player store the command writes. Core 0.71.0 types stay in
 * {@link ChestPriorityPick}, reached only after the capability check.
 */
final class ChestPriorityPanel {
    static final String NAME = "chest-priorities";
    /** Session key of the selected row (a position key, see {@link ChestPreferences.Position#key()}). */
    static final String KEY_SELECTED = "selected";
    /** Chest slots (27): preferred chests 0-7, overflow 8, add 18, status 22, clear 26. */
    static final int SLOT_OVERFLOW = 8, SLOT_ADD = 18, SLOT_SET_OVERFLOW = 20, SLOT_STATUS = 22, SLOT_CLEAR = 26;

    /** One row: the position's key (row id) and its label ("world x y z"). */
    record Row(String key, String label, boolean overflow) {}

    /** What the screen shows; pure, for tests. */
    record View(List<Row> rows, String selected, int preferred, boolean worldPick) {}

    interface Actions {
        Result select(PanelAction action, String key);
        Result add(PanelAction action);
        Result remove(PanelAction action, String key);
        Result clear(PanelAction action);
        Result overflow(PanelAction action);
    }

    private final BlockIntegrations plugin;
    private final API core;
    private final Panels panels;
    private final boolean worldPick;

    private ChestPriorityPanel(BlockIntegrations plugin, API core, Panels panels, boolean worldPick) {
        this.plugin = plugin; this.core = core; this.panels = panels; this.worldPick = worldPick;
    }

    static ChestPriorityPanel register(BlockIntegrations plugin, API core) {
        ChestPriorityPanel panel = new ChestPriorityPanel(plugin, core, core.gui().panels().of(plugin.host()), has("world-pick"));
        PanelSpec.Builder spec = PanelSpec.builder(plugin.lang().ref("chest-priority.menu.title"))
                .access(player -> plugin.isEnabled() && player.hasPermission(BlockCommands.USE)
                        && BlockIntegrations.enabled(plugin, Feature.SORT_LOCKS))
                .render(panel::render);
        try { spec.dialogFallback(true); }
        catch (NoSuchMethodError olderCore) { /* the registered chest fallback handles older Core */ }
        if (has("panel-fallback-context")) ChestPriorityPick.contextFallback(spec, panel);
        else spec.fallback(player -> { panel.openChest(player, null, null); });
        panel.panels.register(NAME, spec.build());
        return panel;
    }

    static boolean has(String capability) {
        try { return CoreApi.has(capability); } catch (LinkageError | RuntimeException old) { return false; }
    }

    boolean open(Player player) { return panels.open(player, NAME) != PanelOpenResult.NONE; }

    void close() {
        for (Player player : Bukkit.getOnlinePlayers()) panels.close(player, NAME);
        panels.unregister(NAME);
    }

    // ------------------------------------------------------------------ data

    static List<Row> rows(ChestPreferences.Preferences prefs, java.util.function.Function<ChestPreferences.Position, String> label) {
        List<Row> rows = new ArrayList<>();
        for (ChestPreferences.Position position : prefs.preferred()) rows.add(new Row(position.key(), label.apply(position), false));
        if (prefs.overflow() != null) rows.add(new Row(prefs.overflow().key(), label.apply(prefs.overflow()), true));
        return rows;
    }

    /** "world x y z" (the world's id when it is not loaded). */
    static String label(ChestPreferences.Position position) {
        World world = null;
        try { world = Bukkit.getWorld(position.world()); } catch (RuntimeException noServer) { /* tests */ }
        return (world == null ? position.world().toString().substring(0, 8) : world.getName()) + " " + position.x() + " " + position.y() + " " + position.z();
    }

    static ChestPreferences.Position find(ChestPreferences.Preferences prefs, String key) {
        if (key == null) return null;
        for (ChestPreferences.Position position : prefs.preferred()) if (position.key().equals(key)) return position;
        return prefs.overflow() != null && prefs.overflow().key().equals(key) ? prefs.overflow() : null;
    }

    /** The command's add on a picked or looked-at block: a language key and its values ({@code chest-priority.add} = done). */
    record Outcome(String key, Object... values) {
        boolean added() { return "chest-priority.add".equals(key); }
    }

    Outcome add(Player player, Block target) {
        if (!plugin.priorityChest(target)) return new Outcome(worldPick ? "chest-priority.look-at-chest" : "chest-priority.menu.look-again");
        ChestPreferences.Position position = new ChestPreferences.Position(target.getWorld().getUID(), target.getX(), target.getY(), target.getZ());
        try {
            plugin.writeChestPriorities(player, ChestPreferences.add(plugin.chestPriorities(player), position));
            return new Outcome("chest-priority.add", "chest", label(position));
        } catch (IllegalArgumentException limit) {
            return new Outcome("chest-priority.limit");
        }
    }

    String text(Player player, Outcome outcome) { return plugin.lang().plain(player, outcome.key(), outcome.values()); }

    // ------------------------------------------------------------------ the screen

    Panel render(PanelContext ctx) {
        ChestPreferences.Preferences prefs = plugin.chestPriorities(ctx.player());
        Object selected = ctx.session() == null ? null : ctx.session().get(KEY_SELECTED);
        View view = new View(rows(prefs, ChestPriorityPanel::label), selected == null ? null : selected.toString(), prefs.preferred().size(), worldPick);
        return panel(ctx, view, new Actions() {
            @Override public Result overflow(PanelAction action) {
                return ChestPriorityPanel.this.overflow(action);
            }
            @Override public Result select(PanelAction action, String key) { return ChestPriorityPanel.this.select(action, key); }
            @Override public Result add(PanelAction action) { return ChestPriorityPanel.this.add(action); }
            @Override public Result remove(PanelAction action, String key) { return ChestPriorityPanel.this.remove(action, key); }
            @Override public Result clear(PanelAction action) { return ChestPriorityPanel.this.clear(action); }
        });
    }

    /** Pure layout used by production and PanelTesting. */
    static Panel panel(PanelContext ctx, View view, Actions actions) {
        String selected = view.rows().stream().anyMatch(row -> row.key().equals(view.selected())) ? view.selected() : null;
        Ui.ListView list = Ui.list("chests").empty(ctx.text("chest-priority.menu.empty"))
                .onSelect((a, value) -> actions.select(a, value));
        int number = 0;
        for (Row row : view.rows()) {
            list.item(Ui.listItem(row.key(), row.overflow() ? ctx.text("chest-priority.menu.row-overflow", "chest", row.label())
                    : ctx.text("chest-priority.menu.row", "number", ++number, "chest", row.label()))
                    .icon(Ui.item(row.overflow() ? Material.BARREL : Material.CHEST)));
        }
        if (selected != null) list.selected(selected);
        String chosen = selected;
        return Panel.page(ctx.text("chest-priority.menu.title")).subtitle(ctx.text("chest-priority.menu.count", "count", view.preferred(), "max", ChestPreferences.MAX_PREFERRED))
                .icon(Ui.item(Material.CHEST))
                .child(Ui.text(ctx.text("chest-priority.menu.intro")))
                .child(list)
                .child(Ui.text(ctx.text(view.worldPick() ? "chest-priority.menu.pick-hint" : "chest-priority.menu.look-hint")))
                .footer(Ui.button("add").label(ctx.text("chest-priority.menu.add")).icon(Ui.item(Material.HOPPER)).primary()
                                .disabled(view.preferred() >= ChestPreferences.MAX_PREFERRED).onClick(actions::add),
                        Ui.button("overflow").label(ctx.text("qol.overflow-short")).tooltip(ctx.text("qol.overflow")).icon(Ui.item(Material.BARREL)).onClick(actions::overflow),
                        Ui.button("remove").label(ctx.text("chest-priority.menu.remove")).icon(Ui.item(Material.BARRIER)).danger()
                                .disabled(chosen == null)
                                .confirm(ctx.text("chest-priority.menu.remove"), ctx.text("chest-priority.menu.remove-confirm"))
                                .onClick(a -> actions.remove(a, chosen)),
                        Ui.button("clear").label(ctx.text("chest-priority.menu.clear")).icon(Ui.item(Material.LAVA_BUCKET)).danger()
                                .disabled(view.rows().isEmpty())
                                .confirm(ctx.text("chest-priority.menu.clear"), ctx.text("chest-priority.menu.clear-confirm"))
                                .onClick(actions::clear));
    }

    private boolean allowed(Player player) {
        return player != null && player.isOnline() && player.hasPermission(BlockCommands.USE) && BlockIntegrations.enabled(plugin, Feature.SORT_LOCKS);
    }

    private Result denied() { return Result.error(plugin.lang().ref("feature-off")); }

    Result overflow(PanelAction action) {
        if (!allowed(action.player())) return denied();
        plugin.chestPriorityCommand(action.player(), new String[]{"chestpriority", "overflow"});
        action.refresh();
        return Result.ok();
    }

    Result select(PanelAction action, String key) {
        if (!allowed(action.player())) return denied();
        if (find(plugin.chestPriorities(action.player()), key) == null) return Result.error(plugin.lang().ref("chest-priority.menu.select-first"));
        if (action.session() != null) action.session().put(KEY_SELECTED, key);
        action.refresh();
        return Result.ok();
    }

    Result add(PanelAction action) {
        Player player = action.player();
        if (!allowed(player)) return denied();
        if (plugin.chestPriorities(player).preferred().size() >= ChestPreferences.MAX_PREFERRED)
            return Result.error(plugin.lang().plain(player, "chest-priority.limit"));
        if (worldPick) return ChestPriorityPick.fromPanel(plugin, core, action, this);
        // older Core: today's command as a button, on the chest the player looks at
        Outcome outcome = add(player, plugin.lookedAtBlock(player));
        if (!outcome.added()) return Result.error(text(player, outcome));
        action.refresh();
        return Result.ok(text(player, outcome));
    }

    Result remove(PanelAction action, String key) {
        Player player = action.player();
        if (!allowed(player)) return denied();
        ChestPreferences.Preferences prefs = plugin.chestPriorities(player);
        ChestPreferences.Position position = find(prefs, key);
        if (position == null) return Result.error(plugin.lang().ref("chest-priority.menu.select-first"));
        plugin.writeChestPriorities(player, ChestPreferences.remove(prefs, position));
        if (action.session() != null) action.session().remove(KEY_SELECTED);
        action.refresh();
        return Result.ok(plugin.lang().plain(player, "chest-priority.remove", "chest", label(position)));
    }

    Result clear(PanelAction action) {
        Player player = action.player();
        if (!allowed(player)) return denied();
        plugin.writeChestPriorities(player, ChestPreferences.Preferences.empty());
        if (action.session() != null) action.session().remove(KEY_SELECTED);
        action.refresh();
        return Result.ok(plugin.lang().plain(player, "chest-priority.cleared"));
    }

    // ------------------------------------------------------------------ the chest fallback

    /**
     * The list as a 27-slot chest (Spigot, Paper 1.20.6, screens off, or for a moment in water). {@code context} is
     * Core's FallbackContext where Core hands one over (kept as Object so this class loads on older Cores), used to
     * return a pick to this panel; {@code status} a result to show.
     */
    boolean openChest(Player player, Object context, Result status) {
        if (!allowed(player)) return false;
        ChestPreferences.Preferences prefs = plugin.chestPriorities(player);
        List<Row> rows = rows(prefs, ChestPriorityPanel::label);
        Inventory inventory;
        try {
            inventory = core.gui().createInventory(plugin.host(), null, player.getUniqueId(), 27, plugin.lang().plain(player, "chest-priority.menu.title"), new GuiCallbacks() {
                @Override public void click(InventoryClickEvent event) {
                    event.setCancelled(true);
                    if (event.getClickedInventory() != InventoryCompat.top(event.getView())) return;
                    int slot = event.getRawSlot();
                    Bukkit.getScheduler().runTask(plugin.host(), () -> chestClick(player, context, rows, slot));
                }
            });
        } catch (RuntimeException failure) {
            plugin.getLogger().warning("Chest priorities chest unavailable: " + failure);
            return false;
        }
        for (Map.Entry<Integer, ItemStack> item : chestItems(player, rows, prefs.preferred().size(), status).entrySet())
            inventory.setItem(item.getKey(), item.getValue());
        player.openInventory(inventory);
        return true;
    }

    Map<Integer, ItemStack> chestItems(Player player, List<Row> rows, int preferred, Result status) {
        Map<Integer, ItemStack> out = new HashMap<>();
        int number = 0;
        for (Row row : rows) {
            if (row.overflow()) out.put(SLOT_OVERFLOW, item(Material.BARREL, text(player, "chest-priority.menu.row-overflow", "chest", row.label()), text(player, "chest-priority.menu.chest-remove")));
            else { out.put(number, item(Material.CHEST, text(player, "chest-priority.menu.row", "number", number + 1, "chest", row.label()), text(player, "chest-priority.menu.chest-remove"))); number++; }
        }
        out.put(SLOT_SET_OVERFLOW, item(Material.BARREL, text(player, "qol.overflow")));
        out.put(SLOT_ADD, item(Material.HOPPER, text(player, "chest-priority.menu.add"),
                text(player, worldPick ? "chest-priority.menu.pick-hint" : "chest-priority.menu.look-hint"),
                text(player, "chest-priority.menu.count", "count", preferred, "max", ChestPreferences.MAX_PREFERRED)));
        if (status != null && !status.message().isEmpty())
            out.put(SLOT_STATUS, item(status.success() ? Material.EMERALD : Material.REDSTONE, Component.text(status.message())));
        else out.put(SLOT_STATUS, item(Material.BOOK, text(player, "chest-priority.menu.title"), text(player, "chest-priority.menu.intro")));
        if (!rows.isEmpty()) out.put(SLOT_CLEAR, item(Material.LAVA_BUCKET, text(player, "chest-priority.menu.clear")));
        return out;
    }

    /** One chest button; package-private for tests. {@code rows} are the rows the chest showed. */
    void chestClick(Player player, Object context, List<Row> rows, int slot) {
        if (!allowed(player)) return;
        Row row = rowAt(rows, slot);
        if (row != null) {
            confirm(player, "chest-priority.menu.remove", "chest-priority.menu.remove-confirm", context, () -> {
                ChestPreferences.Preferences prefs = plugin.chestPriorities(player);
                ChestPreferences.Position position = find(prefs, row.key());
                if (position == null) return Result.error(plugin.lang().plain(player, "chest-priority.menu.select-first"));
                plugin.writeChestPriorities(player, ChestPreferences.remove(prefs, position));
                return Result.ok(plugin.lang().plain(player, "chest-priority.remove", "chest", row.label()));
            });
            return;
        }
        switch (slot) {
            case SLOT_SET_OVERFLOW -> {
                plugin.chestPriorityCommand(player, new String[]{"chestpriority", "overflow"});
                openChest(player, context, null);
            }
            case SLOT_ADD -> {
                if (plugin.chestPriorities(player).preferred().size() >= ChestPreferences.MAX_PREFERRED) {
                    openChest(player, context, Result.error(plugin.lang().plain(player, "chest-priority.limit")));
                    return;
                }
                if (worldPick) { player.closeInventory(); ChestPriorityPick.fromChest(plugin, core, player, context, this); return; }
                // older Core: the chest the player looks at (a chest menu does not move the view)
                Outcome outcome = add(player, plugin.lookedAtBlock(player));
                openChest(player, context, outcome.added() ? Result.ok(text(player, outcome)) : Result.error(text(player, outcome)));
            }
            case SLOT_CLEAR -> {
                if (rows.isEmpty()) return;
                confirm(player, "chest-priority.menu.clear", "chest-priority.menu.clear-confirm", context, () -> {
                    plugin.writeChestPriorities(player, ChestPreferences.Preferences.empty());
                    return Result.ok(plugin.lang().plain(player, "chest-priority.cleared"));
                });
            }
            default -> { }
        }
    }

    static Row rowAt(List<Row> rows, int slot) {
        int number = 0;
        for (Row row : rows) {
            if (row.overflow() ? slot == SLOT_OVERFLOW : slot == number) return row;
            if (!row.overflow()) number++;
        }
        return null;
    }

    /** A Core dialog (dialogs().open: works with every Core this plugin supports) that runs {@code yes} and reopens the chest. */
    private void confirm(Player player, String titleKey, String questionKey, Object context, java.util.function.Supplier<Result> yes) {
        Lang lang = plugin.lang();
        player.closeInventory();
        core.dialogs().open(plugin.host(), player, new DialogRequest(lang.component(player, titleKey),
                List.of(DialogBody.plainMessage(lang.component(player, questionKey))), List.of(),
                List.of(new DialogButton(lang.component(player, "chest-priority.menu.confirm-button"), (p, response) -> openChest(p, context, yes.get()))),
                this::allowed, () -> openChest(player, context, null), BlockIntegrations.CLOSE_LABEL, 2));
    }

    private Component text(Player player, String key, Object... values) {
        return plugin.lang().component(player, key, values).decoration(TextDecoration.ITALIC, false);
    }

    private ItemStack item(Material type, Component title, Component... lore) {
        var platform = core.compat().platform();
        ItemStack item = new ItemStack(type);
        platform.editMeta(item, meta -> {
            platform.displayName(meta, title.decoration(TextDecoration.ITALIC, false));
            List<Component> lines = new ArrayList<>();
            for (Component line : lore) lines.add(line.decoration(TextDecoration.ITALIC, false));
            platform.lore(meta, lines);
        });
        return item;
    }
}
