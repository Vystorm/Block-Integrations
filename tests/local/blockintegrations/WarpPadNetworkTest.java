package local.blockintegrations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * 2.46.0: the new distance table, public pads (who may set them, switch, cap, who sees them in which order) and
 * sharing a single pad next to sharing all pads of an owner.
 */
class WarpPadNetworkTest {
    private static final UUID WORLD = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID FRIEND = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final UUID STRANGER = UUID.fromString("00000000-0000-0000-0000-000000000003");
    private static final UUID OTHER_OWNER = UUID.fromString("00000000-0000-0000-0000-000000000004");

    /** A pad as the tests see it: position, owner, guests of this pad only, public flag. */
    record Pad(String name, BlockKey key, UUID owner, Set<UUID> padGuests, boolean isPublic) {}

    // ------------------------------------------------------------------ distance

    @Test
    void defaultDistancesStartAt1500AndReach10000AtLevel10() {
        assertEquals(List.of(1500, 2350, 3200, 4050, 4900, 5750, 6600, 7450, 8300, 9150, 10_000),
                WarpPads.distanceTable(WarpPads.DEFAULT_BASE_DISTANCE, WarpPads.DEFAULT_DISTANCE_PER_LEVEL, 10));
        assertEquals(1500, WarpPads.reach(WarpPads.DEFAULT_BASE_DISTANCE, WarpPads.DEFAULT_DISTANCE_PER_LEVEL, 0));
        assertEquals(10_000, WarpPads.reach(WarpPads.DEFAULT_BASE_DISTANCE, WarpPads.DEFAULT_DISTANCE_PER_LEVEL, 10));
        // the old defaults still compute as before for servers that chose them
        assertEquals(List.of(256, 384, 512), WarpPads.distanceTable(256, 128, 2));
        assertEquals(List.of(1500), WarpPads.distanceTable(1500, 850, 0));
    }

    // ------------------------------------------------------------------ access

    @Test
    void accessNamesWhyAPlayerMayTravel() {
        Set<UUID> allPads = Set.of(FRIEND);
        assertEquals(WarpPads.Access.OWN, WarpPads.access(OWNER, OWNER, allPads, Set.of(), false));
        assertEquals(WarpPads.Access.SHARED_ALL, WarpPads.access(FRIEND, OWNER, allPads, Set.of(), false));
        assertEquals(WarpPads.Access.SHARED_PAD, WarpPads.access(STRANGER, OWNER, allPads, Set.of(STRANGER), false));
        assertEquals(WarpPads.Access.PUBLIC, WarpPads.access(STRANGER, OWNER, allPads, Set.of(), true));
        assertEquals(WarpPads.Access.NONE, WarpPads.access(STRANGER, OWNER, allPads, Set.of(), false));
        assertEquals(WarpPads.Access.NONE, WarpPads.access(STRANGER, null, Set.of(), Set.of(), true), "pads without owner stay closed");
        assertEquals(WarpPads.Access.SHARED_ALL, WarpPads.access(FRIEND, OWNER, allPads, Set.of(FRIEND), true), "the strongest reason wins");
        // the old rule is unchanged
        assertTrue(WarpPads.mayUse(FRIEND, OWNER, allPads));
        assertFalse(WarpPads.mayUse(STRANGER, OWNER, allPads));
    }

    // ------------------------------------------------------------------ public flag

    @Test
    void onlyTheOwnerOrAnAdminSetsAPadPublic() {
        assertEquals(WarpPads.PublicResult.MADE_PUBLIC, WarpPads.setPublic(true, false, true, false, true, 0, 3));
        assertEquals(WarpPads.PublicResult.MADE_PUBLIC, WarpPads.setPublic(false, true, true, false, true, 0, 3), "admin");
        assertEquals(WarpPads.PublicResult.NOT_YOURS, WarpPads.setPublic(false, false, true, false, true, 0, 3), "stranger");
        assertEquals(WarpPads.PublicResult.NOT_YOURS, WarpPads.setPublic(false, false, true, true, false, 0, 3), "a stranger cannot unpublish");
        assertEquals(WarpPads.PublicResult.MADE_PRIVATE, WarpPads.setPublic(true, false, true, true, false, 1, 3));
        assertEquals(WarpPads.PublicResult.MADE_PRIVATE, WarpPads.setPublic(false, true, true, true, false, 1, 3), "admin unpublishes");
        assertEquals(WarpPads.PublicResult.UNCHANGED, WarpPads.setPublic(true, false, true, true, true, 1, 3));
    }

    @Test
    void theSwitchOffRefusesNewPublicPadsButStillAllowsUnpublishing() {
        assertEquals(WarpPads.PublicResult.SWITCHED_OFF, WarpPads.setPublic(true, false, false, false, true, 0, 3));
        assertEquals(WarpPads.PublicResult.SWITCHED_OFF, WarpPads.setPublic(false, true, false, false, true, 0, 3));
        assertEquals(WarpPads.PublicResult.MADE_PRIVATE, WarpPads.setPublic(true, false, false, true, false, 1, 3));
        assertFalse(WarpPads.effectivelyPublic(false, true, OWNER), "a stored flag is ignored while the switch is off");
        assertTrue(WarpPads.effectivelyPublic(true, true, OWNER));
        assertFalse(WarpPads.effectivelyPublic(true, true, null), "no owner, not public");
        assertFalse(WarpPads.effectivelyPublic(true, false, OWNER));
    }

    @Test
    void thePerPlayerCapCountsTheOwnersPublicPads() {
        assertEquals(WarpPads.PublicResult.MADE_PUBLIC, WarpPads.setPublic(true, false, true, false, true, 2, 3));
        assertEquals(WarpPads.PublicResult.CAP_REACHED, WarpPads.setPublic(true, false, true, false, true, 3, 3));
        assertEquals(WarpPads.PublicResult.CAP_REACHED, WarpPads.setPublic(true, false, true, false, true, 0, 0), "0 = none");
        assertEquals(WarpPads.PublicResult.MADE_PUBLIC, WarpPads.setPublic(true, false, true, false, true, 500, -1), "-1 = no cap");
        assertEquals(WarpPads.PublicResult.MADE_PUBLIC, WarpPads.setPublic(false, true, true, false, true, 3, 3), "admins are exempt");
    }

    @Test
    void onlyTheOwnerOrAnAdminBreaksAPublicPad() {
        assertTrue(WarpPads.mayBreak(OWNER, OWNER, false, true));
        assertTrue(WarpPads.mayBreak(STRANGER, OWNER, true, true), "admin");
        assertFalse(WarpPads.mayBreak(STRANGER, OWNER, false, true), "stranger on a public pad");
        assertTrue(WarpPads.mayBreak(STRANGER, OWNER, false, false), "private pads keep the old rule: claims protect them");
    }

    // ------------------------------------------------------------------ destination lists

    private static final BlockKey SOURCE = new BlockKey(WORLD, 0, 64, 0);

    private static List<Pad> network() {
        return List.of(
                new Pad("source", SOURCE, OWNER, Set.of(), true),
                new Pad("own-far", new BlockKey(WORLD, 3000, 64, 0), OWNER, Set.of(), false),
                new Pad("own-near", new BlockKey(WORLD, 100, 64, 0), OWNER, Set.of(), false),
                new Pad("public-mid", new BlockKey(WORLD, 500, 64, 0), OTHER_OWNER, Set.of(), true),
                new Pad("public-too-far", new BlockKey(WORLD, 9000, 64, 0), OTHER_OWNER, Set.of(), true),
                new Pad("private-other", new BlockKey(WORLD, 200, 64, 0), OTHER_OWNER, Set.of(), false),
                new Pad("pad-shared-with-friend", new BlockKey(WORLD, 700, 64, 0), OTHER_OWNER, Set.of(FRIEND), false),
                new Pad("public-other-world", new BlockKey(UUID.randomUUID(), 10, 64, 0), OTHER_OWNER, Set.of(), true));
    }

    /** Owner's guest lists: OWNER shares all pads with FRIEND. */
    private static final Map<UUID, Set<UUID>> ALL_PADS = Map.of(OWNER, Set.of(FRIEND));

    private static List<String> listFor(UUID traveller, int reach) {
        return WarpPads.travelList(SOURCE, network(), Pad::key,
                        pad -> WarpPads.access(traveller, pad.owner(), ALL_PADS.getOrDefault(pad.owner(), Set.of()), pad.padGuests(), pad.isPublic()),
                        reach).stream()
                .map(entry -> entry.pad().name() + ":" + entry.access()).toList();
    }

    @Test
    void theOwnerSeesHisPadsAndPublicPadsNearestFirst() {
        assertEquals(List.of("own-near:OWN", "public-mid:PUBLIC", "own-far:OWN"), listFor(OWNER, 4050));
    }

    @Test
    void aFriendSeesTheSharedPadsTheOwnPadOnlyHimAndPublicPads() {
        assertEquals(List.of("own-near:SHARED_ALL", "public-mid:PUBLIC", "pad-shared-with-friend:SHARED_PAD", "own-far:SHARED_ALL"),
                listFor(FRIEND, 4050));
    }

    @Test
    void aStrangerOnAPublicPadSeesOnlyPublicPadsWithinTheReachOfThePadHeStandsOn() {
        assertEquals(List.of("public-mid:PUBLIC"), listFor(STRANGER, 4050));
        assertEquals(List.of("public-mid:PUBLIC", "public-too-far:PUBLIC"), listFor(STRANGER, 10_000));
        assertEquals(List.of(), listFor(STRANGER, 400), "the source pad's reach governs");
    }

    @Test
    void longListsArePaged() {
        List<Integer> all = new ArrayList<>();
        for (int i = 0; i < 30; i++) all.add(i);
        assertEquals(3, WarpPads.pages(30, 12));
        assertEquals(1, WarpPads.pages(0, 12));
        assertEquals(List.of(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11), WarpPads.page(all, 0, 12));
        assertEquals(List.of(24, 25, 26, 27, 28, 29), WarpPads.page(all, 2, 12));
        assertEquals(List.of(24, 25, 26, 27, 28, 29), WarpPads.page(all, 9, 12), "past the end shows the last page");
        assertEquals(List.of(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11), WarpPads.page(all, -1, 12));
        assertEquals(2, WarpPads.clampPage(9, 30, 12));
        assertTrue(WarpPads.MAX_DESTINATIONS >= 100, "public pads make longer lists; they are paged instead of cut at 24");
    }

    // ------------------------------------------------------------------ share page

    @Test
    void sharePageListsSharedPlayersFirstThenOnlinePlayersWithoutTheOwner() {
        UUID anna = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
        UUID bob = UUID.fromString("00000000-0000-0000-0000-0000000000b0");
        UUID carl = UUID.fromString("00000000-0000-0000-0000-0000000000c0");
        UUID offlineGuest = UUID.fromString("00000000-0000-0000-0000-0000000000d0");
        Map<UUID, String> online = new java.util.LinkedHashMap<>();
        online.put(OWNER, "Owner");
        online.put(carl, "carl");
        online.put(anna, "Anna");
        online.put(bob, "Bob");
        List<WarpPads.ShareRow> rows = WarpPads.shareRows(OWNER, online, Set.of(bob, offlineGuest), Set.of(anna),
                id -> id.equals(offlineGuest) ? "Dora" : null);
        assertEquals(List.of(
                new WarpPads.ShareRow(anna, "Anna", true, false, true),
                new WarpPads.ShareRow(bob, "Bob", true, true, false),
                new WarpPads.ShareRow(offlineGuest, "Dora", false, true, false),
                new WarpPads.ShareRow(carl, "carl", true, false, false)), rows);
        // an offline guest without a stored name shows the start of the id
        List<WarpPads.ShareRow> unnamed = WarpPads.shareRows(OWNER, Map.of(), Set.of(offlineGuest), Set.of(), id -> null);
        assertEquals("00000000", unnamed.get(0).name());
    }

    @Test
    void sharingOnePadIsSeparateFromSharingAllPads() {
        Set<UUID> allPads = new java.util.LinkedHashSet<>();
        Set<UUID> thisPad = new java.util.LinkedHashSet<>();
        assertEquals(WarpPads.ShareResult.ADDED, WarpPads.share(thisPad, OWNER, FRIEND, true));
        assertEquals(WarpPads.Access.SHARED_PAD, WarpPads.access(FRIEND, OWNER, allPads, thisPad, false));
        assertEquals(WarpPads.Access.NONE, WarpPads.access(FRIEND, OWNER, allPads, Set.of(), false), "another pad of the owner stays closed");
        assertEquals(WarpPads.ShareResult.ADDED, WarpPads.share(allPads, OWNER, FRIEND, true));
        assertEquals(WarpPads.Access.SHARED_ALL, WarpPads.access(FRIEND, OWNER, allPads, Set.of(), false));
        assertEquals(WarpPads.ShareResult.REMOVED, WarpPads.share(allPads, OWNER, FRIEND, false));
        assertEquals(WarpPads.Access.SHARED_PAD, WarpPads.access(FRIEND, OWNER, allPads, thisPad, false), "taking all pads back keeps this pad");
        assertEquals(WarpPads.ShareResult.REMOVED, WarpPads.share(thisPad, OWNER, FRIEND, false));
        assertEquals(WarpPads.Access.NONE, WarpPads.access(FRIEND, OWNER, allPads, thisPad, false));
        assertEquals(WarpPads.ShareResult.SELF, WarpPads.share(thisPad, OWNER, OWNER, true));
    }
}
