package local.blockintegrations;

import Vystorm.vystorm_core.commands.Arg;
import Vystorm.vystorm_core.commands.CommandSpec;
import Vystorm.vystorm_core.commands.CommandContext;
import java.util.ArrayList;
import java.util.List;

/**
 * {@code /blockintegrations} ({@code /bi}) as a Vystorm Core command tree (Core 0.45.0+). Names, root aliases, usage
 * and help come from {@code commands.blockintegrations.*} in the language files ({@code /bi tuerme liste},
 * {@code /bi 塔 列表}); the English names always work. The handlers receive the same English argument arrays the old
 * plugin.yml executor saw, so the managers' command methods are unchanged.
 */
final class BlockCommands {
    static final String USE = "blockintegrations.use";
    static final String COMBOS = "blockintegrations.combos";
    static final String TOWERS = "blockintegrations.towers";
    static final String FURNACES = "blockintegrations.furnaces";
    static final String WORKSTATIONS = "blockintegrations.workstations";
    static final String ADMIN = "blockintegrations.admin";

    private BlockCommands() {
    }

    /** The tree; {@code p} may be {@code null} (or a mock) in tests that only inspect names, help and routing. */
    static CommandSpec spec(BlockIntegrations p) {
        return CommandSpec.command("blockintegrations")
                .permission(USE)
                .aliases("blockint", "bi", "vblocks")
                .executes(ctx -> p.rootCommand(ctx.sender()))
                .sub("menu", s -> gate(s, p, Feature.MENU).playerOnly().executes(ctx -> p.menuCommand(ctx.player())))
                .sub("dashboard", s -> gate(s, p, Feature.DASHBOARD).playerOnly().executes(ctx -> p.dashboardCommand(ctx.player())))
                .sub("web", s -> gate(s, p, Feature.WEB).playerOnly()
                        .arg(Arg.word("page").optional().suggests((ctx, prefix) -> List.of(ctx.valueName("guide"))))
                        .executes(ctx -> p.webCommand(ctx.player(), ctx.keyword(ctx.get("page"), "guide") != null)))
                .sub("status", s -> s.permission(ADMIN).executes(ctx -> p.statusCommand(ctx.sender())))
                .sub("combos", s -> gate(s, p, Feature.BLOCKS).permission(COMBOS).executes(ctx -> p.combosCommand(ctx.sender()))
                        .sub("mine", t -> t.playerOnly().arg(page(ctx -> comboPages(p, ctx)))
                                .executes(ctx -> p.myCombosCommand(ctx.player(), ctx.getOr("page", 1)))))
                .sub("traps", s -> gate(s, p, Feature.TRAPS).permission(TrapManager.PERMISSION).executes(ctx -> p.trapsCommand(ctx.sender())))
                .sub("towers", s -> gate(s, p, Feature.TOWERS).permission(TOWERS)
                        .executes(ctx -> p.towersCommand(ctx.sender(), args("towers")))
                        .sub("list", t -> t.arg(Arg.word("player").optional().suggests((ctx, prefix) -> {
                            List<String> options = new ArrayList<>(List.of("*"));
                            if (ctx.sender().hasPermission(ADMIN) && p != null && p.towerManager() != null)
                                options.addAll(p.towerManager().ownerNames());
                            return options;
                        })).arg(page(ctx -> towerPages(p, ctx, false))).executes(ctx -> p.towersCommand(ctx.sender(),
                                args("towers", "list", ctx.get("player"), ctx.input("page")))))
                        .sub("near", t -> t.playerOnly().arg(page(ctx -> towerPages(p, ctx, true))).executes(ctx -> p.towersCommand(ctx.sender(),
                                args("towers", "near", ctx.input("page")))))
                        .sub("remove", t -> t.permission(ADMIN).playerOnly()
                                .executes(ctx -> p.towersCommand(ctx.sender(), args("towers", "remove")))))
                .sub("furnaces", s -> gate(s, p, Feature.FURNACES).permission(FURNACES).executes(ctx -> p.furnacesCommand(ctx.sender())))
                .sub("workstations", s -> (p == null ? s : s.visibleWhen(() -> BlockIntegrations.enabled(p, Feature.BREWING) || BlockIntegrations.enabled(p, Feature.CAMPFIRES))).permission(WORKSTATIONS).executes(ctx -> p.workstationsCommand(ctx.sender())))
                .sub("warppads", s -> gate(s, p, Feature.WARP_PADS).permission(ComboManager.WARP_PERMISSION).playerOnly()
                        .executes(ctx -> p.warpPadsCommand(ctx.player(), args("warppads")))
                        .sub("list", t -> t.executes(ctx -> p.warpPadsCommand(ctx.player(), args("warppads", "list"))))
                        .sub("share", t -> t.arg(Arg.playerName("player"))
                                .executes(ctx -> p.warpPadsCommand(ctx.player(), args("warppads", "share", ctx.get("player")))))
                        .sub("unshare", t -> t.arg(Arg.playerName("player"))
                                .executes(ctx -> p.warpPadsCommand(ctx.player(), args("warppads", "unshare", ctx.get("player"))))))
                .sub("sortlock", s -> gate(s, p, Feature.SORT_LOCKS).playerOnly()
                        .arg(Arg.word("slot").optional().suggests((ctx, prefix) -> slots()))
                        .executes(ctx -> p.sortLockCommand(ctx.player(), args("sortlock", ctx.get("slot"))))
                        .sub("list", t -> t.executes(ctx -> p.sortLockCommand(ctx.player(), args("sortlock", "list"))))
                        .sub("clear", t -> t.executes(ctx -> p.sortLockCommand(ctx.player(), args("sortlock", "clear"))))
                        .sub("item", t -> t.executes(ctx -> p.sortLockCommand(ctx.player(), args("sortlock", "item"))))
                        .sub("items", t -> t.executes(ctx -> p.sortLockCommand(ctx.player(), args("sortlock", "items"))))
                        .sub("clearitems", t -> t.executes(ctx -> p.sortLockCommand(ctx.player(), args("sortlock", "clearitems")))))
                .sub("chestpriority", s -> gate(s, p, Feature.SORT_LOCKS).playerOnly()
                        .executes(ctx -> p.chestPriorityCommand(ctx.player(), args("chestpriority")))
                        .sub("add", t -> chest(t, p, "add"))
                        .sub("overflow", t -> chest(t, p, "overflow"))
                        .sub("remove", t -> chest(t, p, "remove"))
                        .sub("list", t -> chest(t, p, "list"))
                        .sub("clear", t -> chest(t, p, "clear")))
                .sub("reload", s -> s.permission(ADMIN).executes(ctx -> p.reloadCommand(ctx.sender())))
                .build();
    }

    /**
     * Lists a subcommand in help and tab completion only while its switch (and blocks.enabled) is on, asked at every
     * completion so a switch applies at once; while off it still answers the off message.
     */
    static CommandSpec.Builder gate(CommandSpec.Builder sub, BlockIntegrations p, Feature feature) {
        return p == null ? sub : sub.visibleWhen(() -> BlockIntegrations.enabled(p, feature));
    }

    private static int comboPages(BlockIntegrations p, CommandContext ctx) {
        if (p == null || p.comboManager() == null || !ctx.isPlayer()) return 1;
        int count = p.comboManager().combosOwnedBy(ctx.player().getUniqueId()).size();
        return ChatPage.of(1, count, ComboManager.MINE_LIMIT).total();
    }

    private static int towerPages(BlockIntegrations p, CommandContext ctx, boolean nearby) {
        if (p == null || p.towerManager() == null) return 1;
        return p.towerManager().pageCount(ctx.sender(), ctx.get("player"), nearby);
    }

    private static Arg<Integer> page(java.util.function.ToIntFunction<CommandContext> count) {
        return Arg.integer("page", 1, Integer.MAX_VALUE).optional().suggests((ctx, prefix) ->
                java.util.stream.IntStream.rangeClosed(1, count.applyAsInt(ctx)).mapToObj(Integer::toString).toList());
    }

    private static void chest(CommandSpec.Builder node, BlockIntegrations p, String action) {
        node.executes(ctx -> p.chestPriorityCommand(ctx.player(), args("chestpriority", action)));
    }

    /** The old executor's argument array; a trailing {@code null} (left-out optional argument) is dropped. */
    static String[] args(String... parts) {
        List<String> out = new ArrayList<>(parts.length);
        for (String part : parts) if (part != null) out.add(part);
        return out.toArray(String[]::new);
    }

    private static List<String> slots() {
        List<String> choices = new ArrayList<>();
        for (int slot = SortSlotLocks.FIRST_SLOT; slot <= SortSlotLocks.LAST_SLOT; slot++) choices.add(Integer.toString(slot));
        return choices;
    }

}
