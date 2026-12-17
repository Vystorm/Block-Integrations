package local.blockintegrations;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ComboDistancesTest {
    private static final UUID HERE = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID OTHER = UUID.fromString("00000000-0000-0000-0000-000000000002");

    @Test
    void givenAPointAtTheBlockCentre_whenDistanceSquared_thenItIsZero() {
        assertEquals(0.0D, ComboDistances.distanceSquared(new BlockKey(HERE, 2, 64, -3), 2.5D, 64.5D, -2.5D));
        assertEquals(9.0D, ComboDistances.distanceSquared(new BlockKey(HERE, 0, 0, 0), 3.5D, 0.5D, 0.5D));
    }

    @Test
    void givenCombosInTwoWorlds_whenNearestFirst_thenOtherWorldsKeepTheirOrderAtTheEnd() {
        Combo a = new Combo(new BlockKey(OTHER, 0, 0, 0), ComboType.SORTER, Map.of(), 10);
        Combo b = new Combo(new BlockKey(HERE, 50, 0, 0), ComboType.SORTER, Map.of(), 10);
        Combo c = new Combo(new BlockKey(OTHER, 1, 0, 0), ComboType.SORTER, Map.of(), 10);
        Combo d = new Combo(new BlockKey(HERE, 1, 0, 0), ComboType.SORTER, Map.of(), 10);
        assertEquals(List.of(d, b, a, c), ComboDistances.nearestFirst(List.of(a, b, c, d), HERE, 0, 0, 0));
    }
}
