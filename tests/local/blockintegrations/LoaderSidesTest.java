package local.blockintegrations;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

class LoaderSidesTest {
    @Test
    void givenSkippedOffsets_whenCountedWithinASide_thenOnlyThoseInsideCount() {
        List<String> skip = List.of("0,0", "1,-1", "2,0", "-3,3");
        assertEquals(1, LoaderSides.skippedWithin(skip, 1));
        assertEquals(2, LoaderSides.skippedWithin(skip, 3));
        assertEquals(3, LoaderSides.skippedWithin(skip, 5));
        assertEquals(4, LoaderSides.skippedWithin(skip, 7));
    }

    @Test
    void givenBrokenEntries_whenCounted_thenTheyAreIgnored() {
        assertEquals(1, LoaderSides.skippedWithin(List.of("x,1", "5", "0,0"), 3));
    }

    @Test
    void givenTheLargestSide_whenNextSide_thenItStartsAgainAtOne() {
        assertEquals(3, LoaderSides.nextSide(1, 5));
        assertEquals(1, LoaderSides.nextSide(5, 5));
    }
}
