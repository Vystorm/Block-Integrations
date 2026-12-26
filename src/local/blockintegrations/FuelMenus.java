package local.blockintegrations;

import local.blockintegrations.PluginFlags.Key;
import static local.blockintegrations.BlockIntegrations.flags;

import Vystorm.vystorm_core.compat.dialog.DialogBody;
import Vystorm.vystorm_core.compat.dialog.DialogButton;
import Vystorm.vystorm_core.lang.Lang;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

/** Menus and dashboard lines of {@link FuelMachines}: the machine dialog part, fuel and input stores, range, player mode, XP. Server thread only. */
final class FuelMenus {
    private final FuelMachines fm;

    FuelMenus(FuelMachines fm) { this.fm = fm; }

    /** Value text of an upgrade level of a fuel machine (menus, web page). */
    String upgradeValue(String language, ComboType type, ComboUpgrade upgrade, int level) {
        Lang lang = fm.plugin.lang();
        return switch (type) {
            case CHUNK_LOADER -> switch (upgrade) {
                case RANGE -> lang.plain(language, "combo.value.chunks", "side", fm.allowedSide(level));
                case POWER -> lang.plain(language, "combo.value.fuel-percent", "percent",
                        Math.round(FuelTank.efficiency(level, fm.efficiencyStep, fm.efficiencyFloor) * 100.0D));
                case DURATION -> lang.plain(language, level > 0 ? "combo.value.unlocked" : "combo.value.locked");
                case COOLDOWN -> lang.plain(language, "combo.value.xp", "points", fm.loaderCapacity(level));
                default -> "-";
            };
            case XP_BURNER -> switch (upgrade) {
                case POWER -> lang.plain(language, "combo.value.xp", "points", fm.plugin.number(language, "%.2f", XpBurner.budget(fm.burner, level)));
                case RANGE -> lang.plain(language, "xp-burner.slots", "slots", XpBurner.slots(fm.burner, level));
                case COOLDOWN -> lang.plain(language, "combo.value.seconds", "value", fm.plugin.number(language, "%.2f", fm.cycleTicks(level) / 20.0D));
                case DURATION -> lang.plain(language, "combo.value.xp", "points", XpBurner.capacity(fm.burner, level));
                default -> "-";
            };
            case MEGA_TORCH -> lang.plain(language, "combo.value.blocks", "blocks", fm.torchRadius(level));
            default -> "-";
        };
    }

    void addMenu(Player player, Combo combo, List<DialogBody> body, List<DialogButton> buttons) {
        Lang lang = fm.plugin.lang();
        BlockKey key = combo.key;
        FuelMachines.State state = fm.state(key);
        boolean manage = fm.combos.manages(player, combo);
        switch (combo.type) {
            case CHUNK_LOADER -> {
                int levelSide = fm.allowedSide(fm.combos.effectiveLevel(combo, ComboUpgrade.RANGE));
                int side = Math.min(state.side, levelSide);
                int held = fm.tickets.chunks(key).size();
                body.add(DialogBody.plainMessage(lang.component(player, "chunk-loader.status." + state.status, "held", held, "wanted",
                        side * side - fm.countSkipped(state, side))));
                body.add(DialogBody.plainMessage(fm.fuelLine(player, combo, state, Math.max(1, held == 0 ? side * side : held))));
                if (fm.playerModeOn && fm.combos.effectiveLevel(combo, ComboUpgrade.DURATION) > 0)
                    body.add(DialogBody.plainMessage(lang.component(player, state.playerMode ? "chunk-loader.player-mode.line-on" : "chunk-loader.player-mode.line-off",
                            "factor", fm.plugin.number(player, "%.0f", fm.playerModeFactor))));
                body.add(DialogBody.plainMessage(lang.component(player, "chunk-loader.ticking-note")));
                if (!manage) {
                    body.add(DialogBody.plainMessage(lang.component(player, "fuel-machines.owner-only")));
                    break;
                }
                buttons.add(0, fuelButton(player, key));
                int capacity = fm.loaderCapacity(fm.combos.effectiveLevel(combo, ComboUpgrade.COOLDOWN));
                body.add(DialogBody.plainMessage(lang.component(player, "chunk-loader.xp-line", "xp", fm.plugin.number(player, "%.1f", state.tank.left),
                        "capacity", capacity)));
                if (state.tank.left < capacity - 1) {
                    buttons.add(1, new DialogButton(lang.component(player, "chunk-loader.deposit-level"),
                            lang.component(player, "chunk-loader.deposit-tooltip"), (p, r) -> fm.deposit(p, key, false)));
                    buttons.add(2, new DialogButton(lang.component(player, "chunk-loader.deposit-all"),
                            lang.component(player, "chunk-loader.deposit-tooltip"), (p, r) -> fm.deposit(p, key, true)));
                }
                int next = LoaderSides.nextSide(side, levelSide);
                buttons.add(1, new DialogButton(lang.component(player, "chunk-loader.range-button", "side", side, "next", next),
                        lang.component(player, "chunk-loader.range-tooltip", "max", levelSide), (p, r) -> { fm.setRange(p, key, next); fm.combos.reopen(p, key); }));
                buttons.add(2, new DialogButton(lang.component(player, state.paused ? "chunk-loader.turn-on" : "chunk-loader.turn-off"),
                        (p, r) -> { fm.setPaused(p, key, !fm.state(key).paused); fm.combos.reopen(p, key); }));
                if (fm.playerModeOn && fm.combos.effectiveLevel(combo, ComboUpgrade.DURATION) > 0)
                    buttons.add(3, new DialogButton(lang.component(player, state.playerMode ? "chunk-loader.player-mode.turn-off" : "chunk-loader.player-mode.turn-on"),
                            lang.component(player, "chunk-loader.player-mode.tooltip", "factor", fm.plugin.number(player, "%.0f", fm.playerModeFactor),
                                    "max", fm.playerModePerPlayer <= 0 ? "∞" : Integer.toString(fm.playerModePerPlayer)),
                            (p, r) -> { fm.setPlayerMode(p, key, !fm.state(key).playerMode); fm.combos.reopen(p, key); }));
            }
            case XP_BURNER -> {
                int capacity = XpBurner.capacity(fm.burner, fm.combos.effectiveLevel(combo, ComboUpgrade.DURATION));
                body.add(DialogBody.plainMessage(lang.component(player, "xp-burner.stored", "stored", XpBurner.whole(state.xp),
                        "fraction", fm.plugin.number(player, "%.2f", state.xp), "capacity", capacity)));
                body.add(DialogBody.plainMessage(lang.component(player, "xp-burner.slots", "slots", fm.inputStore.sizeFor(key))));
                var contents = fm.inputStore.contents(key);
                int current = XpBurner.first(fm.burner, contents);
                if (current >= 0) {
                    ItemStack item = contents[current];
                    double price = XpBurner.value(fm.burner, item);
                    double progress = state.progress == null ? 0 : state.progress.applied(current, item, price);
                    double rate = state.xp >= capacity ? 0 : XpBurner.xpPerMinute(price, Math.min(item.getAmount(), item.getMaxStackSize()),
                            XpBurner.budget(fm.burner, fm.combos.effectiveLevel(combo, ComboUpgrade.POWER)),
                            fm.cycleTicks(fm.combos.effectiveLevel(combo, ComboUpgrade.COOLDOWN)));
                    body.add(DialogBody.plainMessage(lang.component(player, "xp-burner.rate", "item", item.getType().name(),
                            "percent", (int) (progress * 100 / price), "rate", fm.plugin.number(player, "%.2f", rate))));
                }
                var refused = new LinkedHashSet<String>();
                for (ItemStack item : contents) if (!HarvesterStorage.empty(item) && XpBurner.value(fm.burner, item) <= 0)
                    refused.add(item.getType().name());
                if (!refused.isEmpty()) body.add(DialogBody.plainMessage(lang.component(player, "xp-burner.refused", "item", String.join(", ", refused))));
                if (state.xp >= capacity) body.add(DialogBody.plainMessage(lang.component(player, "xp-burner.full")));
                buttons.add(0, new DialogButton(lang.component(player, "combo.xp-collector.dialog.take-level"), (p, r) -> takeXp(p, key, false)));
                buttons.add(1, new DialogButton(lang.component(player, "combo.xp-collector.dialog.take-all", "stored", XpBurner.whole(state.xp)),
                        (p, r) -> takeXp(p, key, true)));
                if (manage) {
                    buttons.add(0, new DialogButton(lang.component(player, "xp-burner.input-button", "used", fm.inputStore.used(key), "slots", fm.inputStore.sizeFor(key)),
                            lang.component(player, "xp-burner.input-tooltip"), (p, r) -> openStore(p, key, fm.inputStore)));
                } else {
                    body.add(DialogBody.plainMessage(lang.component(player, "xp-burner.take-owner-only")));
                }
            }
            case MEGA_TORCH -> {
                int radius = fm.torchRadius(fm.combos.effectiveLevel(combo, ComboUpgrade.RANGE));
                body.add(DialogBody.plainMessage(lang.component(player, state.torchActive ? "mega-torch.active" : "mega-torch.inactive", "radius", radius)));
                body.add(DialogBody.plainMessage(lang.component(player, "mega-torch.note")));
                if (fm.torchNeedsFuel) {
                    body.add(DialogBody.plainMessage(torchFuelLine(player, key, state)));
                    if (manage) buttons.add(0, fuelButton(player, key));
                }
            }
            default -> { }
        }
    }

    int countSkipped(FuelMachines.State state, int side) {
        return LoaderSides.skippedWithin(state.skip, side);
    }

    private DialogButton fuelButton(Player player, BlockKey key) {
        Lang lang = fm.plugin.lang();
        return new DialogButton(lang.component(player, "fuel-machines.fuel-button", "used", fm.fuelStore.used(key), "slots", fm.fuelStore.sizeFor(key)),
                lang.component(player, "fuel-machines.fuel-tooltip"), (p, r) -> openStore(p, key, fm.fuelStore));
    }

    Component fuelLine(CommandSender viewer, Combo combo, FuelMachines.State state, int chunks) {
        Lang lang = fm.plugin.lang();
        double perTick = FuelTank.perTick(chunks, FuelTank.efficiency(fm.combos.effectiveLevel(combo, ComboUpgrade.POWER), fm.efficiencyStep, fm.efficiencyFloor),
                fm.playerModeActive(combo, state) ? fm.playerModeFactor : 1.0D) * FuelTank.xpPerChunkTick(fm.xpPerChunkMinute);
        long ticks = FuelTank.ticksLeft(state.tank.left, FuelTank.stored(fm.fuelStore.contents(combo.key), fm::xpValue), perTick);
        return lang.component(viewer, "fuel-machines.fuel-line", "time", fm.duration(viewer, ticks), "chunks", chunks,
                "burning", state.tank.burning == null || state.tank.left <= 0 ? lang.plain(viewer, "fuel-machines.nothing")
                        : TowerType.friendly(state.tank.burning),
                "used", fm.fuelStore.used(combo.key), "slots", fm.fuelStore.sizeFor(combo.key));
    }

    private Component torchFuelLine(CommandSender viewer, BlockKey key, FuelMachines.State state) {
        long ticks = FuelTank.ticksLeft(state.tank.left, FuelTank.stored(fm.fuelStore.contents(key), fm::xpValue), FuelTank.xpPerChunkTick(fm.torchXpPerMinute));
        return fm.plugin.lang().component(viewer, "fuel-machines.fuel-line", "time", fm.duration(viewer, ticks), "chunks", 1,
                "burning", state.tank.burning == null || state.tank.left <= 0 ? fm.plugin.lang().plain(viewer, "fuel-machines.nothing")
                        : TowerType.friendly(state.tank.burning),
                "used", fm.fuelStore.used(key), "slots", fm.fuelStore.sizeFor(key));
    }

    /** "1 h 12 min", "4 min 30 s", "-" for no fuel. */
    String duration(CommandSender viewer, long ticks) {
        Lang lang = fm.plugin.lang();
        if (ticks <= 0) return lang.plain(viewer, "fuel-machines.time-none");
        long seconds = ticks / 20L;
        long hours = seconds / 3600L, minutes = seconds % 3600L / 60L;
        if (hours > 0) return lang.plain(viewer, "fuel-machines.time-hours", "hours", hours, "minutes", minutes);
        return lang.plain(viewer, "fuel-machines.time-minutes", "minutes", minutes, "seconds", seconds % 60L);
    }

    boolean mayUseStorage(Player player, BlockKey key) {
        Combo combo = fm.combos.combo(key);
        if (combo == null || !player.isOnline() || !mayOpen(player, combo)) return false;
        Location at = player.getLocation();
        if (at.getWorld() == null || !key.worldId().equals(at.getWorld().getUID())) return false;
        double dx = key.x() + 0.5D - at.getX(), dy = key.y() + 0.5D - at.getY(), dz = key.z() + 0.5D - at.getZ();
        return dx * dx + dy * dy + dz * dz <= FuelMachines.STORAGE_REACH * FuelMachines.STORAGE_REACH
                && (combo.type != ComboType.XP_BURNER || flags(fm.plugin).allowed(Key.XP_BURNER, player, new Location(at.getWorld(), key.x(), key.y(), key.z())));
    }

    /** Owner, admin, or a player the owner shares all warp pads with (as the harvester storage). */
    private boolean mayOpen(Player player, Combo combo) {
        return player.hasPermission("blockintegrations.combos") && HarvesterStorage.mayOpen(player.getUniqueId(),
                player.hasPermission(BlockIntegrations.ADMIN_PERMISSION), combo.owner(),
                combo.owner() == null ? Set.of() : fm.combos.warpGuests(combo.owner()));
    }

    private void openStore(Player player, BlockKey key, HarvesterStorage store) {
        Lang lang = fm.plugin.lang();
        Combo combo = fm.combos.valid(key);
        if (combo == null || !combo.type.fuelMachine()) {
            lang.send(player, "combo.incomplete");
            return;
        }
        if (combo.type == ComboType.XP_BURNER && !flags(fm.plugin).tell(Key.XP_BURNER, player, key)) return;
        if (!mayOpen(player, combo)) {
            lang.send(player, "fuel-machines.owner-only");
            return;
        }
        if (!ChatLinks.near(fm.plugin, player, key, "chat.too-far.combo")) return;
        fm.tasks.entity(player, () -> {
            Inventory inventory = store.inventory(key);
            if (!player.isOnline() || inventory == null || fm.combos.valid(key) != combo) return;
            org.bukkit.inventory.InventoryView view = player.openInventory(inventory);
            if (view == null) return;
            try {
                PlatformAccess.title(view, lang.text(player, store == fm.fuelStore ? "fuel-machines.fuel-title" : "fuel-machines.input-title"));
            } catch (RuntimeException unsupported) {
                // the title stays in the server language
            }
        });
    }

    boolean setRange(Player player, BlockKey key, int side) {
        Combo combo = fm.combos.valid(key);
        if (combo == null || combo.type != ComboType.CHUNK_LOADER || !fm.combos.manages(player, combo)) return false;
        FuelMachines.State state = fm.state(key);
        int max = fm.allowedSide(fm.combos.effectiveLevel(combo, ComboUpgrade.RANGE));
        state.side = Math.max(1, Math.min(max, side | 1));
        state.skip = forbiddenChunks(player, key, state.side);
        state.wanted = List.of();
        if (!state.skip.isEmpty()) fm.plugin.lang().send(player, "chunk-loader.skipped", "count", state.skip.size());
        fm.queueSave();
        return true;
    }

    /**
     * Chunks of the square the loader may not hold: a protected spawn/safe area it does not stand in (Core regions),
     * or (asked while the owner is here, for chunks that are loaded) a place where the build probe says the player may
     * not build, e.g. someone else's claim. Unloaded chunks are only checked against the Core regions.
     */
    private Set<String> forbiddenChunks(Player player, BlockKey key, int side) {
        Set<String> skip = new LinkedHashSet<>();
        World world = Bukkit.getWorld(key.worldId());
        if (world == null) return skip;
        MachineReach reach = new MachineReach(fm.plugin.core().area().regions(), new Location(world, key.x() + 0.5D, key.y(), key.z() + 0.5D));
        int radius = (side - 1) / 2;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                if (dx == 0 && dz == 0) continue;
                int cx = key.chunkX() + dx, cz = key.chunkZ() + dz;
                Location middle = new Location(world, (cx << 4) + 8.5D, key.y(), (cz << 4) + 8.5D);
                boolean denied = reach.shut(middle);
                if (!denied && Places.readable(world, cx, cz) && !player.hasPermission(BlockIntegrations.ADMIN_PERMISSION))
                    denied = !fm.plugin.core().priority().probe().mayPlace(player, world.getBlockAt(middle), world.getBlockAt(middle).getType());
                if (denied) skip.add(dx + "," + dz);
            }
        }
        return skip;
    }

    boolean setPaused(Player player, BlockKey key, boolean paused) {
        Combo combo = fm.combos.valid(key);
        if (combo == null || combo.type != ComboType.CHUNK_LOADER || !fm.combos.manages(player, combo)) return false;
        fm.state(key).paused = paused;
        fm.queueSave();
        return true;
    }

    boolean setPlayerMode(Player player, BlockKey key, boolean on) {
        Lang lang = fm.plugin.lang();
        Combo combo = fm.combos.valid(key);
        if (combo == null || combo.type != ComboType.CHUNK_LOADER || !fm.combos.manages(player, combo)) return false;
        FuelMachines.State state = fm.state(key);
        if (state.playerMode == on) return true;
        if (on) {
            if (!fm.playerModeOn || fm.combos.effectiveLevel(combo, ComboUpgrade.DURATION) <= 0) { lang.send(player, "feature-off"); return false; }
            boolean admin = player.hasPermission(BlockIntegrations.ADMIN_PERMISSION);
            if (!admin && fm.playerModePerPlayer > 0 && fm.playerModeCount(combo.owner()) >= fm.playerModePerPlayer) {
                lang.send(player, "chunk-loader.player-mode.limit", "max", fm.playerModePerPlayer);
                return false;
            }
            if (fm.playerModeServerCap > 0 && fm.playerModeCount(null) >= fm.playerModeServerCap) {
                lang.send(player, "chunk-loader.player-mode.server-cap", "max", fm.playerModeServerCap);
                return false;
            }
        } else {
            fm.endPlayerMobs(key, true);
        }
        state.playerMode = on;
        fm.queueSave();
        return true;
    }

    /** Loaders in player mode of one owner, or of everybody ({@code owner == null}). */
    int playerModeCount(UUID owner) {
        int count = 0;
        for (Combo combo : fm.combos.fuelCombos()) {
            if (combo.type != ComboType.CHUNK_LOADER || owner != null && !owner.equals(combo.owner())) continue;
            FuelMachines.State state = fm.states.get(combo.key);
            if (state != null && state.playerMode) count++;
        }
        return count;
    }

    /**
     * The owner puts XP from his own bar into the loader (one level or everything that fits). There is no way back: XP
     * in a loader is only burned, or spilled as orbs when the loader is broken.
     */
    void deposit(Player player, BlockKey key, boolean all) {
        Lang lang = fm.plugin.lang();
        Combo combo = fm.combos.valid(key);
        if (combo == null || combo.type != ComboType.CHUNK_LOADER) { lang.send(player, "combo.incomplete"); return; }
        if (!fm.combos.manages(player, combo)) { lang.send(player, "fuel-machines.owner-only"); return; }
        if (!ChatLinks.near(fm.plugin, player, key, "chat.too-far.combo")) return;
        FuelMachines.State state = fm.state(key);
        int have = FuelMachines.playerPoints(player);
        int progress = Math.round(player.getExp() * XpPoints.pointsOfLevel(player.getLevel()));
        int wanted = all ? have : Math.min(have, progress > 0 ? progress : XpPoints.pointsOfLevel(player.getLevel() - 1));
        int taken = state.tank.deposit(wanted, fm.loaderCapacity(fm.combos.effectiveLevel(combo, ComboUpgrade.COOLDOWN)));
        if (taken <= 0) { lang.send(player, have <= 0 ? "chunk-loader.deposit-none" : "chunk-loader.deposit-full"); return; }
        if (!fm.plugin.core().player().withdrawExperience(player, taken)) {
            state.tank.left -= taken;
            lang.send(player, "chunk-loader.deposit-none");
            return;
        }
        state.tank.burning = null;
        fm.queueSave();
        player.playSound(player.getLocation(), Sound.BLOCK_RESPAWN_ANCHOR_CHARGE, 0.4F, 1.6F);
        lang.send(player, "chunk-loader.deposited", "points", taken, "stored", fm.plugin.number(player, "%.1f", state.tank.left));
        fm.combos.reopen(player, key);
    }

    private void takeXp(Player player, BlockKey key, boolean all) {
        Lang lang = fm.plugin.lang();
        Combo combo = fm.combos.valid(key);
        if (combo != null && combo.type == ComboType.XP_BURNER && !flags(fm.plugin).tell(Key.XP_BURNER, player, key)) return;
        if (combo == null || combo.type != ComboType.XP_BURNER) { lang.send(player, "combo.incomplete"); return; }
        if (!fm.combos.manages(player, combo)) { lang.send(player, "xp-burner.take-owner-only"); return; }
        if (!ChatLinks.near(fm.plugin, player, key, "chat.too-far.combo")) return;
        FuelMachines.State state = fm.state(key);
        int stored = XpBurner.whole(state.xp);
        if (stored == 0) {
            lang.send(player, "xp-burner.nothing-to-take", "fraction", fm.plugin.number(player, "%.2f", state.xp));
            return;
        }
        int wanted = all ? stored : XpCollector.pointsToNextLevel(player.getExpToLevel(), player.getExp());
        int payout = Math.min(stored, wanted);
        fm.plugin.core().player().giveExperience(player, payout);
        state.xp = Math.max(0, state.xp - payout);
        fm.queueSave();
        player.playSound(player.getLocation(), "minecraft:entity.player.levelup", 0.5F, 1.4F);
        lang.send(player, "combo.xp-collector.taken", "points", payout, "left", XpBurner.whole(state.xp));
        fm.combos.reopen(player, key);
    }

    /** Dashboard state of a complete fuel machine, or null for "ready". */
    String dashboardState(Combo combo) {
        FuelMachines.State state = fm.states.get(combo.key);
        return switch (combo.type) {
            case CHUNK_LOADER -> state == null || "fuel".equals(state.status) ? "fuel" : state.paused ? "paused" : null;
            case XP_BURNER -> state != null && "full".equals(state.status) ? "output" : null;
            case MEGA_TORCH -> fm.torchNeedsFuel && (state == null || !state.torchActive) ? "fuel" : null;
            default -> null;
        };
    }

    List<Component> dashboardLines(CommandSender viewer, Combo combo) {
        Lang lang = fm.plugin.lang();
        FuelMachines.State state = fm.states.get(combo.key);
        if (state == null) return List.of();
        return switch (combo.type) {
            case CHUNK_LOADER -> List.of(lang.component(viewer, "chunk-loader.status." + state.status, "held", fm.tickets.chunks(combo.key).size(),
                    "wanted", state.side * state.side), fm.fuelLine(viewer, combo, state, Math.max(1, fm.tickets.chunks(combo.key).size())));
            case XP_BURNER -> List.of(lang.component(viewer, "xp-burner.stored", "stored", XpBurner.whole(state.xp),
                    "fraction", fm.plugin.number(viewer, "%.2f", state.xp),
                    "capacity", XpBurner.capacity(fm.burner, fm.combos.effectiveLevel(combo, ComboUpgrade.DURATION))));
            case MEGA_TORCH -> List.of(lang.component(viewer, state.torchActive ? "mega-torch.active" : "mega-torch.inactive",
                    "radius", fm.torchRadius(fm.combos.effectiveLevel(combo, ComboUpgrade.RANGE))));
            default -> List.of();
        };
    }

    /** Guide notes with this server's numbers. */
    String guideNote(String language, ComboType type) {
        Lang lang = fm.plugin.lang();
        return switch (type) {
            case CHUNK_LOADER -> lang.plain(language, "combo.guide.chunk-loader", "max", fm.loaderMaxPerPlayer <= 0 ? "∞" : Integer.toString(fm.loaderMaxPerPlayer),
                    "side", fm.loaderMaxSide);
            case XP_BURNER -> lang.plain(language, "combo.guide.xp-burner");
            case MEGA_TORCH -> lang.plain(language, fm.torchNeedsFuel ? "combo.guide.mega-torch-fuel" : "combo.guide.mega-torch",
                    "radius", fm.torchBaseRadius, "max", fm.torchMaxRadius);
            default -> null;
        };
    }

    int torchRadiusOf(Combo combo) {
        return fm.torchRadius(fm.combos.effectiveLevel(combo, ComboUpgrade.RANGE));
    }

    /** {@code /bi status} line. */
    Component statusLine(CommandSender viewer) {
        return fm.plugin.lang().component(viewer, "fuel-machines.status", "chunks", fm.tickets.heldChunks(), "cap", fm.tickets.cap(),
                "pending", fm.tickets.pendingTickets(), "torches", fm.torches.size(), "blocked", fm.torchBlocked, "spawned", fm.playerModeSpawned);
    }
}
