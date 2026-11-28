package local.blockintegrations;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.Material;

/**
 * Rules of the warp pad network (lodestone on crying obsidian): names, reach, which pads a player may travel between
 * and whether the space on top of a pad is free. Pure logic; {@link ComboManager} does the world access.
 */
final class WarpPads {
    static final int MAX_NAME_LENGTH = 24;
    /** Destinations listed for one travel (nearest first); the travel menu shows them {@link #PAGE_SIZE} per page. */
    static final int MAX_DESTINATIONS = 120;
    /** Rows per page of the travel menu (two columns). */
    static final int PAGE_SIZE = 12;
    /** Players per page of the share menu (one row per player: "this pad" and "all pads"). */
    static final int SHARE_PAGE_SIZE = 6;
    /** Players one owner can share his pads with (all pads), and players one single pad can be shared with. */
    static final int MAX_GUESTS = 32;
    /** Reach at level 0 and per distance level (2.46.0): 1500 blocks, 10,000 at level 10. */
    static final int DEFAULT_BASE_DISTANCE = 1500;
    static final int DEFAULT_DISTANCE_PER_LEVEL = 850;
    /** The defaults until 2.45.x (256 blocks, 1536 at level 10); a config that still holds them is raised once. */
    static final int OLD_BASE_DISTANCE = 256;
    static final int OLD_DISTANCE_PER_LEVEL = 128;
    /** Public pads per player when the config says nothing; -1 = no cap. */
    static final int DEFAULT_PUBLIC_PER_PLAYER = 3;

    private WarpPads() {
    }

    /**
     * Player-typed pad name: letters, digits, spaces and a few punctuation marks, collapsed spaces, at most
     * {@link #MAX_NAME_LENGTH} characters; {@code null} when nothing usable is left (formatting tags never survive).
     */
    static String cleanName(String raw) {
        if (raw == null) return null;
        StringBuilder name = new StringBuilder();
        for (int i = 0; i < raw.length() && name.length() < MAX_NAME_LENGTH; ) {
            int point = raw.codePointAt(i);
            i += Character.charCount(point);
            boolean allowed = Character.isLetterOrDigit(point) || " -_'.#&!".indexOf(point) >= 0;
            if (!allowed || point == ' ' && (name.isEmpty() || name.charAt(name.length() - 1) == ' ')) continue;
            name.appendCodePoint(point);
        }
        String cleaned = name.toString().strip();
        return cleaned.isEmpty() ? null : cleaned;
    }

    /** Maximum travel distance in blocks of a pad with the given RANGE level. */
    static int reach(int base, int perLevel, int level) {
        return (int) Math.max(1L, Math.min(100_000L, (long) base + (long) Math.max(0, level) * Math.max(0, perLevel)));
    }

    /** Reach of every level from 0 to {@code maximumLevel}, as the upgrade menu and the README list them. */
    static List<Integer> distanceTable(int base, int perLevel, int maximumLevel) {
        List<Integer> table = new java.util.ArrayList<>();
        for (int level = 0; level <= Math.max(0, maximumLevel); level++) table.add(reach(base, perLevel, level));
        return List.copyOf(table);
    }

    static double distance(BlockKey from, BlockKey to) {
        double x = from.x() - to.x(), y = from.y() - to.y(), z = from.z() - to.z();
        return Math.sqrt(x * x + y * y + z * z);
    }

    /** Owner travels freely; anybody else needs to be on the owner's guest list. Pads without owner are closed. */
    static boolean mayUse(UUID player, UUID owner, Collection<UUID> guestsOfOwner) {
        return owner != null && (owner.equals(player) || guestsOfOwner != null && guestsOfOwner.contains(player));
    }

    /** Why a player may travel to a pad (2.46.0), strongest reason first; shown as the group of a destination. */
    enum Access { OWN, SHARED_ALL, SHARED_PAD, PUBLIC, NONE }

    /**
     * The owner travels freely; then the owner's guests (all his pads), the guests of this one pad, and everybody on a
     * public pad. {@code publicPad} is the effective flag ({@link #effectivelyPublic}). Pads without owner are closed.
     */
    static Access access(UUID player, UUID owner, Collection<UUID> guestsOfOwner, Collection<UUID> guestsOfPad, boolean publicPad) {
        if (owner == null) return Access.NONE;
        if (owner.equals(player)) return Access.OWN;
        if (guestsOfOwner != null && guestsOfOwner.contains(player)) return Access.SHARED_ALL;
        if (guestsOfPad != null && guestsOfPad.contains(player)) return Access.SHARED_PAD;
        return publicPad ? Access.PUBLIC : Access.NONE;
    }

    /** A stored public flag counts only while {@code combos.warp-pad.public.enabled} is on and the pad has an owner. */
    static boolean effectivelyPublic(boolean switchOn, boolean storedFlag, UUID owner) {
        return switchOn && storedFlag && owner != null;
    }

    /** Result of making a pad public or private. */
    enum PublicResult { MADE_PUBLIC, MADE_PRIVATE, UNCHANGED, NOT_YOURS, SWITCHED_OFF, CAP_REACHED }

    /**
     * Owner or admin only. Making a pad private always works; making it public needs the switch and, for everybody but
     * admins, a free place under the cap ({@code cap} -1 = none, 0 = no public pads) counted over the owner's pads.
     */
    static PublicResult setPublic(boolean isOwner, boolean isAdmin, boolean switchOn, boolean current, boolean wanted,
            int ownerPublicCount, int cap) {
        if (!isOwner && !isAdmin) return PublicResult.NOT_YOURS;
        if (current == wanted) return PublicResult.UNCHANGED;
        if (!wanted) return PublicResult.MADE_PRIVATE;
        if (!switchOn) return PublicResult.SWITCHED_OFF;
        if (!isAdmin && cap >= 0 && ownerPublicCount >= cap) return PublicResult.CAP_REACHED;
        return PublicResult.MADE_PUBLIC;
    }

    /** A public pad is broken only by its owner or an admin; private pads keep the old rule (claim plugins decide). */
    static boolean mayBreak(UUID breaker, UUID owner, boolean isAdmin, boolean publicPad) {
        return !publicPad || isAdmin || owner == null || owner.equals(breaker);
    }

    /** One row of the share menu: a player, whether he has all pads of the owner and whether he has this pad. */
    record ShareRow(UUID player, String name, boolean online, boolean allPads, boolean thisPad) {}

    /**
     * Rows of the share menu: everybody who already has access (all pads or this pad, offline players by their stored
     * name) first, then the other online players; each group by name. The owner himself is never listed.
     */
    static List<ShareRow> shareRows(UUID owner, java.util.Map<UUID, String> online, Collection<UUID> guestsOfOwner,
            Collection<UUID> guestsOfPad, java.util.function.Function<UUID, String> storedName) {
        java.util.Set<UUID> all = guestsOfOwner == null ? java.util.Set.of() : java.util.Set.copyOf(guestsOfOwner);
        java.util.Set<UUID> pad = guestsOfPad == null ? java.util.Set.of() : java.util.Set.copyOf(guestsOfPad);
        java.util.Map<UUID, ShareRow> rows = new java.util.LinkedHashMap<>();
        java.util.Set<UUID> ids = new java.util.LinkedHashSet<>(online.keySet());
        ids.addAll(all);
        ids.addAll(pad);
        for (UUID id : ids) {
            if (id.equals(owner)) continue;
            boolean isOnline = online.containsKey(id);
            String name = isOnline ? online.get(id) : storedName.apply(id);
            if (name == null || name.isBlank()) name = id.toString().substring(0, 8);
            rows.put(id, new ShareRow(id, name, isOnline, all.contains(id), pad.contains(id)));
        }
        Comparator<ShareRow> byName = Comparator.comparing(row -> row.name().toLowerCase(java.util.Locale.ROOT));
        return rows.values().stream()
                .sorted(Comparator.<ShareRow, Boolean>comparing(row -> !(row.allPads() || row.thisPad())).thenComparing(byName))
                .toList();
    }

    /** Number of pages for {@code count} entries, at least one. */
    static int pages(int count, int size) {
        return Math.max(1, (count + size - 1) / size);
    }

    /** {@code page} kept inside 0 .. pages - 1. */
    static int clampPage(int page, int count, int size) {
        return Math.max(0, Math.min(page, pages(count, size) - 1));
    }

    /** The entries of one page (a page past the end shows the last one). */
    static <T> List<T> page(List<T> all, int page, int size) {
        int from = clampPage(page, all.size(), size) * size;
        return List.copyOf(all.subList(Math.min(from, all.size()), Math.min(all.size(), from + size)));
    }

    /** One destination of the travel menu with the reason the traveller may go there. */
    record Destination<P>(P pad, Access access, double distance) {}

    /**
     * Destinations from {@code source} for one traveller: other pads in the same world within {@code reach} (the reach
     * of the SOURCE pad), to which {@code access} gives a reason, nearest first, at most {@link #MAX_DESTINATIONS}.
     */
    static <P> List<Destination<P>> travelList(BlockKey source, Collection<P> pads, java.util.function.Function<P, BlockKey> key,
            java.util.function.Function<P, Access> access, int reach) {
        return pads.stream()
                .filter(pad -> !key.apply(pad).equals(source) && key.apply(pad).worldId().equals(source.worldId()))
                .map(pad -> new Destination<>(pad, distance(source, key.apply(pad)) <= reach ? access.apply(pad) : Access.NONE,
                        distance(source, key.apply(pad))))
                .filter(entry -> entry.access() != Access.NONE)
                .sorted(Comparator.comparingDouble(Destination::distance))
                .limit(MAX_DESTINATIONS).toList();
    }

    /** Result of a share/unshare change. */
    enum ShareResult { ADDED, REMOVED, UNCHANGED, FULL, SELF }

    /** Adds or removes {@code guest} on the owner's (mutable) guest list, at most {@link #MAX_GUESTS}. */
    static ShareResult share(java.util.Set<UUID> guests, UUID owner, UUID guest, boolean allow) {
        if (owner.equals(guest)) return ShareResult.SELF;
        if (!allow) return guests.remove(guest) ? ShareResult.REMOVED : ShareResult.UNCHANGED;
        if (guests.contains(guest)) return ShareResult.UNCHANGED;
        if (guests.size() >= MAX_GUESTS) return ShareResult.FULL;
        guests.add(guest);
        return ShareResult.ADDED;
    }

    /**
     * Destinations from {@code source}: other pads in the same world within {@code reach}, nearest first, at most
     * {@link #MAX_DESTINATIONS}. {@code usable} decides access per pad.
     */
    static <P> List<P> destinations(BlockKey source, Collection<P> pads, java.util.function.Function<P, BlockKey> key,
            java.util.function.Predicate<P> usable, int reach) {
        return pads.stream()
                .filter(pad -> !key.apply(pad).equals(source) && key.apply(pad).worldId().equals(source.worldId()))
                .filter(pad -> distance(source, key.apply(pad)) <= reach && usable.test(pad))
                .sorted(Comparator.comparingDouble(pad -> distance(source, key.apply(pad))))
                .limit(MAX_DESTINATIONS).toList();
    }

    /** Feet standing on the top face of the pad block (same column, at most 0.6 blocks above it). */
    static boolean standingOn(Location feet, BlockKey pad) {
        if (feet == null || feet.getWorld() == null || !feet.getWorld().getUID().equals(pad.worldId())) return false;
        double above = feet.getY() - (pad.y() + 1);
        return feet.getBlockX() == pad.x() && feet.getBlockZ() == pad.z() && above >= -0.01D && above <= 0.6D;
    }

    /** A block a player can stand in when arriving: air or a non-solid block that does not hurt ({@code solid} from the server). */
    static boolean passable(Material material, boolean solid) {
        if (material == Material.AIR || material == Material.CAVE_AIR || material == Material.VOID_AIR) return true;
        if (solid) return false;
        return switch (material) {
            case LAVA, FIRE, SOUL_FIRE, POWDER_SNOW, SWEET_BERRY_BUSH, WITHER_ROSE, NETHER_PORTAL, END_PORTAL,
                 END_GATEWAY, COBWEB -> false;
            default -> true;
        };
    }
}
