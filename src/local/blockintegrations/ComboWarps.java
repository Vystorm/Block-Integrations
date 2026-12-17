package local.blockintegrations;

import local.blockintegrations.PluginFlags.Key;
import static local.blockintegrations.BlockIntegrations.flags;

import Vystorm.vystorm_core.schedule.TaskGroup;
import Vystorm.vystorm_core.compat.dialog.DialogButton;
import Vystorm.vystorm_core.compat.dialog.DialogRequest;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerTeleportEvent;
import Vystorm.vystorm_core.compat.dialog.DialogBody;
import net.kyori.adventure.text.Component;
import Vystorm.vystorm_core.lang.Lang;

/** Warp pads of {@link ComboManager}: travel, renaming, sharing and public pads. Server thread only. */
final class ComboWarps {
    private final ComboManager m;

    ComboWarps(ComboManager m) { this.m = m; }

    /** The warp pad limit of a player, -1 for none (admins, or max-per-player 0). */
    int warpPadLimit(Player player) {
        return m.warpMaxPerPlayer <= 0 || player.hasPermission(BlockIntegrations.ADMIN_PERMISSION) ? -1 : m.warpMaxPerPlayer;
    }

    boolean warpLimitReached(Player player) {
        if (m.warpMaxPerPlayer <= 0 || player.hasPermission(BlockIntegrations.ADMIN_PERMISSION)) return false;
        UUID id = player.getUniqueId();
        return m.combos.values().stream().filter(c -> c.type == ComboType.WARP_PAD && id.equals(c.owner())).count() >= m.warpMaxPerPlayer;
    }

    /** Pad name, or its coordinates when it has none. */
    String warpName(CommandSender viewer, Combo combo) {
        return combo.name() != null ? combo.name()
                : m.plugin.lang().plain(viewer, "combo.warp-pad.unnamed", "x", combo.key.x(), "y", combo.key.y(), "z", combo.key.z());
    }

    void promptRename(Player player, BlockKey key) {
        Combo combo = m.validCombo(key);
        if (combo == null || combo.type != ComboType.WARP_PAD || !m.mayManage(player, combo)) {
            m.plugin.lang().send(player, "combo.warp-pad.not-yours");
            return;
        }
        Lang lang = m.plugin.lang();
        m.plugin.core().dialogs().prompt(m.plugin.host(), player, lang.ref("combo.warp-pad.rename.title"), lang.ref("combo.warp-pad.rename.question"),
                combo.name() == null ? "" : combo.name(), text -> rename(player, key, text), () -> {},
                p -> p.isOnline() && m.validCombo(key) == combo);
    }

    private void rename(Player player, BlockKey key, String text) {
        Combo combo = m.validCombo(key);
        if (combo == null || combo.type != ComboType.WARP_PAD || !m.mayManage(player, combo)) return;
        String name = WarpPads.cleanName(text);
        if (name == null) {
            m.plugin.lang().send(player, "combo.warp-pad.rename.invalid", "max", WarpPads.MAX_NAME_LENGTH);
            return;
        }
        combo.name(name);
        m.queueSave();
        m.plugin.structuresChanged(combo.owner());
        m.plugin.lang().send(player, "combo.warp-pad.rename.done", "name", name);
    }

    /** Public flag that counts: switch on, flag set, an owner (2.46.0). */
    boolean isPublic(Combo pad) {
        return pad.type == ComboType.WARP_PAD && WarpPads.effectivelyPublic(m.warpPublicOn, pad.publicPad(), pad.owner());
    }

    private WarpPads.Access access(Player player, Combo pad) {
        if (pad.type != ComboType.WARP_PAD) return WarpPads.Access.NONE;
        return WarpPads.access(player.getUniqueId(), pad.owner(), pad.owner() == null ? null : m.warpGuests.get(pad.owner()),
                pad.padGuests(), m.isPublic(pad));
    }

    private boolean mayTravel(Player player, Combo pad) {
        return access(player, pad) != WarpPads.Access.NONE;
    }

    /** Warp pads with an owner are upgraded by the owner or an admin only (2.46.0); other combos as before. */
    boolean mayUpgradeWarpPad(Player player, Combo combo) {
        return combo.type != ComboType.WARP_PAD || combo.owner() == null || m.mayManage(player, combo);
    }

    private int warpReach(Combo pad) {
        return warpReachAt(pad.level(ComboUpgrade.RANGE));
    }

    int warpReachAt(int level) {
        return WarpPads.reach(m.warpBaseDistance, m.warpDistancePerLevel, Math.min(level, m.maximumLevel));
    }

    void openWarpDialog(Player player, Combo source) {
        openWarpDialog(player, source, 0);
    }

    /** The travel menu, {@link WarpPads#PAGE_SIZE} destinations per page; public pads carry a marker. */
    void openWarpDialog(Player player, Combo source, int requestedPage) {
        Lang lang = m.plugin.lang();
        if (m.validCombo(source.key) != source) {
            lang.send(player, "combo.incomplete");
            return;
        }
        if (!mayTravel(player, source)) {
            lang.send(player, "combo.warp-pad.no-access");
            return;
        }
        int reach = warpReach(source);
        List<WarpPads.Destination<Combo>> targets = WarpPads.travelList(source.key, m.combos.values(), c -> c.key,
                c -> access(player, c), reach);
        if (targets.isEmpty()) {
            lang.send(player, "combo.warp-pad.no-destinations", "blocks", reach);
            return;
        }
        int page = WarpPads.clampPage(requestedPage, targets.size(), WarpPads.PAGE_SIZE);
        int pages = WarpPads.pages(targets.size(), WarpPads.PAGE_SIZE);
        List<DialogBody> body = new ArrayList<>();
        body.add(DialogBody.plainMessage(lang.component(player, "combo.warp-pad.travel.body",
                "name", m.warpName(player, source), "blocks", reach)));
        if (pages > 1) body.add(DialogBody.plainMessage(lang.component(player, "combo.warp-pad.travel.page",
                "page", page + 1, "pages", pages, "count", targets.size())));
        List<DialogButton> buttons = new ArrayList<>();
        BlockKey sourceKey = source.key;
        for (WarpPads.Destination<Combo> entry : WarpPads.page(targets, page, WarpPads.PAGE_SIZE)) {
            Combo target = entry.pad();
            BlockKey targetKey = target.key;
            String owner = switch (entry.access()) {
                case OWN -> lang.plain(player, "combo.warp-pad.travel.own");
                case SHARED_PAD -> lang.plain(player, "combo.warp-pad.travel.shared-pad", "owner", ownerName(target.owner()));
                case PUBLIC -> lang.plain(player, "combo.warp-pad.travel.public", "owner", ownerName(target.owner()));
                default -> lang.plain(player, "combo.warp-pad.travel.shared", "owner", ownerName(target.owner()));
            };
            int shortfall = (int) Math.ceil(entry.distance() - warpReach(target));
            buttons.add(new DialogButton(lang.component(player, entry.access() == WarpPads.Access.PUBLIC
                            ? "combo.warp-pad.travel.button-public" : "combo.warp-pad.travel.button",
                    "name", m.warpName(player, target), "distance", (int) Math.round(entry.distance())).append(shortfall > 0 ? Component.space().append(lang.component(player, "warp-one-way", "blocks", shortfall)) : Component.empty()),
                    lang.component(player, "combo.warp-pad.travel.tooltip", "owner", owner,
                            "x", targetKey.x(), "y", targetKey.y(), "z", targetKey.z())
                            .append(Component.newline()).append(lang.component(player, "combo.warp-pad.travel.reach-note", "blocks", reach)),
                    (p, r) -> warp(p, sourceKey, targetKey)));
        }
        if (page > 0) buttons.add(new DialogButton(lang.component(player, "dashboard.previous"),
                (p, r) -> openWarpDialog(p, source, page - 1)));
        if (page + 1 < pages) buttons.add(new DialogButton(lang.component(player, "dashboard.next"),
                (p, r) -> openWarpDialog(p, source, page + 1)));
        m.plugin.core().dialogs().open(m.plugin.host(), player, new DialogRequest(lang.component(player, "combo.warp-pad.travel.title"),
                body, List.of(), buttons, p -> p.isOnline() && m.validCombo(sourceKey) == source, () -> {},
                BlockIntegrations.CLOSE_LABEL, 2));
    }

    private int publicPadsOf(UUID owner) {
        if (owner == null) return 0;
        return (int) m.combos.values().stream().filter(c -> c.type == ComboType.WARP_PAD && owner.equals(c.owner()) && c.publicPad()).count();
    }

    /** Public pads on the server that count right now (placeholder warp_pads_public). */
    int publicWarpPadCount() {
        return (int) m.combos.values().stream().filter(m::isPublic).count();
    }

    private boolean mayManagePad(Player player, BlockKey key, Combo expected) {
        Combo combo = m.validCombo(key);
        return player.isOnline() && combo != null && combo == expected && combo.type == ComboType.WARP_PAD && m.mayManage(player, combo);
    }

    /** Confirm page of the public toggle: what it means, then Confirm or Back to the pad menu. */
    void openPublicConfirm(Player player, BlockKey key, boolean makePublic) {
        Lang lang = m.plugin.lang();
        Combo combo = m.validCombo(key);
        if (combo == null || combo.type != ComboType.WARP_PAD || !m.mayManage(player, combo)) {
            lang.send(player, "combo.warp-pad.not-yours");
            return;
        }
        String name = m.warpName(player, combo);
        List<DialogBody> body = List.of(DialogBody.plainMessage(lang.component(player,
                makePublic ? "combo.warp-pad.public.confirm-public" : "combo.warp-pad.public.confirm-private",
                "name", name, "blocks", warpReach(combo))));
        List<DialogButton> buttons = List.of(
                new DialogButton(lang.component(player, makePublic ? "combo.warp-pad.public.confirm-public-button"
                        : "combo.warp-pad.public.confirm-private-button"), (p, r) -> {
                    m.setPadPublic(p, key, makePublic);
                    Combo after = m.validCombo(key);
                    if (after != null) m.openMenu(p, after);
                }),
                PortableMenuButtons.back(m.plugin.core(), p -> { Combo back = m.validCombo(key); if (back != null) m.openMenu(p, back); }));
        m.plugin.core().dialogs().open(m.plugin.host(), player, new DialogRequest(lang.component(player,
                makePublic ? "combo.warp-pad.public.confirm-public-title" : "combo.warp-pad.public.confirm-private-title"),
                body, List.of(), buttons, p -> mayManagePad(p, key, combo), () -> {}, BlockIntegrations.CLOSE_LABEL, 2));
    }

    /** Owner or admin sets the flag; checks switch, owner and cap again and answers in chat. */
    WarpPads.PublicResult setPadPublic(Player player, BlockKey key, boolean wanted) {
        Lang lang = m.plugin.lang();
        Combo combo = m.validCombo(key);
        if (combo == null || combo.type != ComboType.WARP_PAD) {
            lang.send(player, "combo.warp-pad.gone");
            return WarpPads.PublicResult.UNCHANGED;
        }
        if (wanted && combo.owner() == null) {
            lang.send(player, "combo.warp-pad.public.no-owner");
            return WarpPads.PublicResult.UNCHANGED;
        }
        WarpPads.PublicResult result = WarpPads.setPublic(player.getUniqueId().equals(combo.owner()),
                player.hasPermission(BlockIntegrations.ADMIN_PERMISSION), m.warpPublicOn, combo.publicPad(), wanted,
                publicPadsOf(combo.owner()), m.warpPublicPerPlayer);
        String name = m.warpName(player, combo);
        switch (result) {
            case MADE_PUBLIC -> { combo.publicPad(true); m.queueSave(); m.plugin.structuresChanged(combo.owner()); lang.send(player, "combo.warp-pad.public.now-public", "name", name); }
            case MADE_PRIVATE -> { combo.publicPad(false); m.queueSave(); m.plugin.structuresChanged(combo.owner()); lang.send(player, "combo.warp-pad.public.now-private", "name", name); }
            case NOT_YOURS -> lang.send(player, "combo.warp-pad.not-yours");
            case SWITCHED_OFF -> lang.send(player, "combo.warp-pad.public.switched-off");
            case CAP_REACHED -> lang.send(player, "combo.warp-pad.public.cap", "max", m.warpPublicPerPlayer);
            case UNCHANGED -> { }
        }
        return result;
    }

    /** Players and their access: left button this pad only, right button all pads of the owner. */
    void openSharePage(Player player, BlockKey key, int requestedPage) {
        Lang lang = m.plugin.lang();
        Combo combo = m.validCombo(key);
        if (combo == null || combo.type != ComboType.WARP_PAD || !m.mayManage(player, combo)) {
            lang.send(player, "combo.warp-pad.not-yours");
            return;
        }
        if (combo.owner() == null) {
            lang.send(player, "combo.warp-pad.public.no-owner");
            return;
        }
        UUID owner = combo.owner();
        Map<UUID, String> online = new java.util.LinkedHashMap<>();
        for (Player other : Bukkit.getOnlinePlayers()) online.put(other.getUniqueId(), other.getName());
        List<WarpPads.ShareRow> rows = WarpPads.shareRows(owner, online, m.warpGuests(owner), combo.padGuests(), ComboWarps::storedName);
        int page = WarpPads.clampPage(requestedPage, rows.size(), WarpPads.SHARE_PAGE_SIZE);
        int pages = WarpPads.pages(rows.size(), WarpPads.SHARE_PAGE_SIZE);
        String name = m.warpName(player, combo);
        String ownerName = ownerName(owner);
        List<DialogBody> body = new ArrayList<>();
        body.add(DialogBody.plainMessage(lang.component(player, "combo.warp-pad.share-page.body", "name", name, "owner", ownerName)));
        if (rows.isEmpty()) body.add(DialogBody.plainMessage(lang.component(player, "combo.warp-pad.share-page.empty")));
        if (pages > 1) body.add(DialogBody.plainMessage(lang.component(player, "combo.warp-pad.travel.page",
                "page", page + 1, "pages", pages, "count", rows.size())));
        List<DialogButton> buttons = new ArrayList<>();
        for (WarpPads.ShareRow row : WarpPads.page(rows, page, WarpPads.SHARE_PAGE_SIZE)) {
            String shown = row.online() ? row.name() : lang.plain(player, "combo.warp-pad.share-page.offline", "player", row.name());
            UUID guest = row.player();
            String guestName = row.name();
            buttons.add(new DialogButton(lang.component(player, row.thisPad() ? "combo.warp-pad.share-page.pad-on" : "combo.warp-pad.share-page.pad-off",
                    "player", shown),
                    lang.component(player, row.thisPad() ? "combo.warp-pad.share-page.pad-on-tooltip" : "combo.warp-pad.share-page.pad-off-tooltip",
                            "player", guestName, "name", name),
                    (p, r) -> {
                        if (!mayManagePad(p, key, combo)) { lang.send(p, "combo.warp-pad.not-yours"); return; }
                        sendPadShareResult(p, guestName, name, m.sharePad(combo, guest, !combo.padGuests().contains(guest)));
                        openSharePage(p, key, page);
                    }));
            buttons.add(new DialogButton(lang.component(player, row.allPads() ? "combo.warp-pad.share-page.all-on" : "combo.warp-pad.share-page.all-off",
                    "player", shown),
                    lang.component(player, row.allPads() ? "combo.warp-pad.share-page.all-on-tooltip" : "combo.warp-pad.share-page.all-off-tooltip",
                            "player", guestName, "owner", ownerName),
                    (p, r) -> {
                        if (!mayManagePad(p, key, combo)) { lang.send(p, "combo.warp-pad.not-yours"); return; }
                        m.sendShareResult(p, guestName, m.shareWarpPads(owner, guest, !m.warpGuests(owner).contains(guest)));
                        openSharePage(p, key, page);
                    }));
        }
        if (page > 0) buttons.add(new DialogButton(lang.component(player, "dashboard.previous"), (p, r) -> openSharePage(p, key, page - 1)));
        if (page + 1 < pages) buttons.add(new DialogButton(lang.component(player, "dashboard.next"), (p, r) -> openSharePage(p, key, page + 1)));
        buttons.add(PortableMenuButtons.back(m.plugin.core(), p -> { Combo back = m.validCombo(key); if (back != null) m.openMenu(p, back); }));
        m.plugin.core().dialogs().open(m.plugin.host(), player, new DialogRequest(lang.component(player, "combo.warp-pad.share-page.title", "name", name),
                body, List.of(), buttons, p -> mayManagePad(p, key, combo), () -> {}, BlockIntegrations.CLOSE_LABEL, 2));
    }

    /** Lets {@code guest} travel to this one pad (or takes it back); at most {@link WarpPads#MAX_GUESTS} per pad. */
    WarpPads.ShareResult sharePad(Combo pad, UUID guest, boolean allow) {
        if (pad.owner() == null) return WarpPads.ShareResult.UNCHANGED;
        WarpPads.ShareResult result = WarpPads.share(pad.padGuests(), pad.owner(), guest, allow);
        if (result == WarpPads.ShareResult.ADDED || result == WarpPads.ShareResult.REMOVED) m.queueSave();
        return result;
    }

    private void sendPadShareResult(Player owner, String guestName, String padName, WarpPads.ShareResult result) {
        Lang lang = m.plugin.lang();
        switch (result) {
            case ADDED -> lang.send(owner, "combo.warp-pad.share.pad-added", "player", guestName, "name", padName);
            case REMOVED -> lang.send(owner, "combo.warp-pad.share.pad-removed", "player", guestName, "name", padName);
            case FULL -> lang.send(owner, "combo.warp-pad.share.pad-full", "max", WarpPads.MAX_GUESTS);
            case SELF -> lang.send(owner, "combo.warp-pad.share.self");
            case UNCHANGED -> lang.send(owner, "combo.warp-pad.share.unchanged", "player", guestName);
        }
    }

    /** Name the server remembers for an offline player, or null. */
    private static String storedName(UUID player) {
        return Bukkit.getOfflinePlayer(player).getName();
    }

    static String ownerName(UUID owner) {
        if (owner == null) return "?";
        String name = Bukkit.getOfflinePlayer(owner).getName();
        return name == null ? owner.toString().substring(0, 8) : name;
    }

    /** Checks everything again on click, loads the target chunk without blocking and teleports on top of the pad. */
    private void warp(Player player, BlockKey sourceKey, BlockKey targetKey) {
        Lang lang = m.plugin.lang();
        Combo source = m.validCombo(sourceKey);
        Combo target = m.combos.get(targetKey);
        if (source == null || source.type != ComboType.WARP_PAD || target == null || target.type != ComboType.WARP_PAD) {
            lang.send(player, "combo.warp-pad.gone");
            return;
        }
        if (!WarpPads.standingOn(player.getLocation(), sourceKey)) {
            lang.send(player, "combo.warp-pad.stand-on-pad");
            return;
        }
        if (!player.hasPermission(ComboManager.WARP_PERMISSION) || !mayTravel(player, source) || !mayTravel(player, target)) {
            lang.send(player, "combo.warp-pad.no-access");
            return;
        }
        if (WarpPads.distance(sourceKey, targetKey) > warpReach(source)) {
            lang.send(player, "combo.warp-pad.too-far", "blocks", warpReach(source));
            return;
        }
        long now = Places.tick(m.plugin);
        Long ready = m.nextWarp.get(player.getUniqueId());
        if (ready != null && now < ready) {
            lang.send(player, "combo.warp-pad.cooldown", "seconds", m.decimal(player, (ready - now) / 20.0D));
            return;
        }
        World world = Bukkit.getWorld(targetKey.worldId());
        if (world == null) {
            lang.send(player, "combo.warp-pad.gone");
            return;
        }
        Block sourceBlock = m.loadedControl(sourceKey);
        if (sourceBlock == null || !flags(m.plugin).tell(Key.WARP_PADS, player, sourceBlock.getLocation())) return;
        long cooldown = m.cooldown(sourceBlock, ComboType.WARP_PAD, m.plugin.comboBaseCooldown(ComboType.WARP_PAD));
        UUID playerId = player.getUniqueId();
        long deadline = now + cooldown;
        m.nextWarp.put(playerId, deadline);
        m.plugin.core().compat().platform().getChunkAtAsync(world, targetKey.chunkX(), targetKey.chunkZ()).whenComplete((chunk, failure) -> {
            Runnable finish = () -> {
                if (!m.plugin.isEnabled() || !Long.valueOf(deadline).equals(m.nextWarp.get(playerId))) return;
                if (failure != null || chunk == null) {
                    m.nextWarp.remove(playerId, deadline);
                    Player traveler = Bukkit.getPlayer(playerId);
                    if (traveler != null) m.plugin.lang().send(traveler, "warp-failed");
                    return;
                }
                finishWarp(playerId, sourceKey, targetKey, deadline);
            };
            // The target pad is read on the thread of its chunk (Folia); on Paper on the main thread, as before.
            Location targetAt = new Location(world, targetKey.x(), targetKey.y(), targetKey.z());
            if (Places.folia() ? TaskGroup.owns(targetAt) : Bukkit.isPrimaryThread()) finish.run();
            else {
                try {
                    if (Places.folia()) m.tasks.region(targetAt, finish);
                    else m.tasks.now(finish);
                } catch (IllegalStateException disabled) {
                    // Plugin is shutting down.
                }
            }
        });
    }

    private void finishWarp(UUID playerId, BlockKey sourceKey, BlockKey targetKey, long deadline) {
        Player player = Bukkit.getPlayer(playerId);
        if (player == null || !player.isOnline()) return;
        Lang lang = m.plugin.lang();
        Combo target = m.validCombo(targetKey);
        Block pad = m.loadedControl(targetKey);
        if (target == null || pad == null || target.type != ComboType.WARP_PAD || !mayTravel(player, target)) {
            m.nextWarp.remove(playerId);
            lang.send(player, "combo.warp-pad.gone");
            return;
        }
        if (!passable(pad.getRelative(0, 1, 0)) || !passable(pad.getRelative(0, 2, 0))) {
            m.nextWarp.remove(playerId);
            lang.send(player, "combo.warp-pad.blocked", "name", m.warpName(player, target));
            return;
        }
        Location padTop = pad.getLocation().add(0.5D, 1.0D, 0.5D);
        // The traveller and the source pad belong to his thread (Folia); on Paper this runs at once.
        m.tasks.runFor(player, () -> departWarp(player, sourceKey, target, padTop, deadline));
    }

    private void departWarp(Player player, BlockKey sourceKey, Combo target, Location padTop, long deadline) {
        UUID playerId = player.getUniqueId();
        Lang lang = m.plugin.lang();
        if (!player.isOnline()) return;
        if (!WarpPads.standingOn(player.getLocation(), sourceKey)) {
            m.nextWarp.remove(playerId);
            lang.send(player, "combo.warp-pad.stand-on-pad");
            return;
        }
        Block sourceBlock = m.loadedControl(sourceKey);
        if (sourceBlock == null || !flags(m.plugin).allowed(Key.WARP_PADS, player, sourceBlock.getLocation())) {
            m.nextWarp.remove(playerId);
            return;
        }
        Location from = player.getLocation();
        Location to = padTop.clone();
        to.setYaw(from.getYaw());
        to.setPitch(from.getPitch());
        m.plugin.core().compat().platform().teleportAsync(player, to, PlayerTeleportEvent.TeleportCause.PLUGIN).whenComplete((moved, failure) -> {
            try {
                m.tasks.now(() -> {
                    Player arrived = Bukkit.getPlayer(playerId);
                    if (failure != null || !Boolean.TRUE.equals(moved)) {
                        if (!m.nextWarp.remove(playerId, deadline)) return;
                        if (arrived != null) lang.send(arrived, "warp-failed");
                        return;
                    }
                    if (arrived == null) return;
                    m.places.at(from, () -> effects(from));
                    m.places.at(to, () -> effects(to));
                    lang.send(arrived, "combo.warp-pad.arrived", "name", m.warpName(arrived, target));
                });
            } catch (IllegalStateException disabled) {
                // Plugin is shutting down: no effects.
            }
        });
    }

    private static boolean passable(Block block) {
        return WarpPads.passable(block.getType(), block.getType().isSolid());
    }

    private void effects(Location at) {
        World world = at.getWorld();
        if (world == null) return;
        world.playSound(at, Sound.ENTITY_ENDERMAN_TELEPORT, 0.6F, 1.2F);
        if (m.warpParticles)
            m.plugin.core().particle().spawn(Particle.REVERSE_PORTAL, at.clone().add(0.0D, 1.0D, 0.0D), 40, 0.3D, 0.6D, 0.3D, 0.05D, null);
    }

    List<Combo> warpPadsOwnedBy(UUID owner) {
        return m.combos.values().stream().filter(c -> c.type == ComboType.WARP_PAD && owner.equals(c.owner())).sorted(ComboManager.COMBO_ORDER).toList();
    }

    /** Lets {@code guest} travel on all pads of {@code owner} (or takes it back). */
    WarpPads.ShareResult shareWarpPads(UUID owner, UUID guest, boolean allow) {
        java.util.Set<UUID> guests = m.warpGuests.computeIfAbsent(owner, id -> new java.util.concurrent.CopyOnWriteArraySet<>());
        WarpPads.ShareResult result = WarpPads.share(guests, owner, guest, allow);
        if (guests.isEmpty()) m.warpGuests.remove(owner);
        if (result == WarpPads.ShareResult.ADDED || result == WarpPads.ShareResult.REMOVED) m.queueSave();
        return result;
    }

    /** {@code /bi warppads [list|share NAME|unshare NAME]}; the player menu does the same without typing. */
    void warpCommand(Player player, String[] args) {
        Lang lang = m.plugin.lang();
        if (!m.warpPadsEnabled()) {
            lang.send(player, "feature-off");
            return;
        }
        String action = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "list";
        if ((action.equals("share") || action.equals("unshare")) && args.length > 2) {
            org.bukkit.OfflinePlayer guest = Bukkit.getPlayerExact(args[2]);
            if (guest == null) guest = m.plugin.core().compat().platform().getOfflinePlayerIfCached(args[2]);
            if (guest == null) {
                lang.send(player, "combo.warp-pad.share.unknown", "player", args[2]);
                return;
            }
            String name = guest.getName() == null ? args[2] : guest.getName();
            m.sendShareResult(player, name, m.shareWarpPads(player.getUniqueId(), guest.getUniqueId(), action.equals("share")));
            return;
        }
        if (!action.equals("list")) {
            lang.send(player, "combo.warp-pad.usage");
            return;
        }
        List<Combo> pads = m.warpPadsOwnedBy(player.getUniqueId());
        lang.send(player, "combo.warp-pad.list.header", "count", pads.size(),
                "max", m.warpMaxPerPlayer <= 0 ? "∞" : Integer.toString(m.warpMaxPerPlayer));
        if (pads.isEmpty()) lang.send(player, "combo.warp-pad.list.empty");
        for (Combo pad : pads) {
            Component line = lang.component(player, "combo.warp-pad.list.entry", "name", m.warpName(player, pad),
                    "blocks", warpReach(pad), "state", lang.plain(player, "combo.warp-pad.state." + m.state(pad)));
            Location location = ChatLinks.location(pad.key);
            m.plugin.core().compat().platform().sendMessage(player, location == null ? line : line.append(Component.space()).append(m.plugin.core().message().chat().location(location)));
            if (m.isPublic(pad)) lang.send(player, "combo.warp-pad.list.public");
            if (!pad.padGuests().isEmpty()) lang.send(player, "combo.warp-pad.list.pad-guests", "players",
                    String.join(", ", pad.padGuests().stream().map(ComboWarps::ownerName).sorted().toList()));
        }
        List<String> guests = m.warpGuests(player.getUniqueId()).stream().map(ComboWarps::ownerName).sorted().toList();
        if (guests.isEmpty()) lang.send(player, "combo.warp-pad.list.no-guests");
        else lang.send(player, "combo.warp-pad.list.guests", "players", String.join(", ", guests));
        lang.send(player, "combo.warp-pad.list.hint");
    }

    void sendShareResult(Player owner, String guestName, WarpPads.ShareResult result) {
        Lang lang = m.plugin.lang();
        switch (result) {
            case ADDED -> lang.send(owner, "combo.warp-pad.share.added", "player", guestName);
            case REMOVED -> lang.send(owner, "combo.warp-pad.share.removed", "player", guestName);
            case FULL -> lang.send(owner, "combo.warp-pad.share.full", "max", WarpPads.MAX_GUESTS);
            case SELF -> lang.send(owner, "combo.warp-pad.share.self");
            case UNCHANGED -> lang.send(owner, "combo.warp-pad.share.unchanged", "player", guestName);
        }
    }
}
