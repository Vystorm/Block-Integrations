package local.blockintegrations;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class XpPointsTest {
    @Test
    void givenTheThreeLevelBands_whenPointsOfLevel_thenTheVanillaFormulaApplies() {
        assertEquals(9, XpPoints.pointsOfLevel(1));
        assertEquals(42, XpPoints.pointsOfLevel(16));
        assertEquals(121, XpPoints.pointsOfLevel(31));
    }

    @Test
    void givenANegativeLevel_whenPointsOfLevel_thenZero() {
        assertEquals(0, XpPoints.pointsOfLevel(-1));
    }

    @Test
    void givenLevelZero_whenTotalPoints_thenZeroAndLevelOneNeedsSeven() {
        assertEquals(0, XpPoints.totalPoints(0));
        assertEquals(7, XpPoints.totalPoints(1));
    }
}
