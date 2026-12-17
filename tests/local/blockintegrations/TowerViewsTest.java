package local.blockintegrations;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;

import org.junit.jupiter.api.Test;

class TowerViewsTest {
    @Test
    void givenTheSideView_whenRead_thenCoreSitsOnPedestalOnFoundation() {
        assertArrayEquals(new String[][] {{null, "core", null}, {null, "pedestal", null}, {"ring", "foundation", "ring"}},
                TowerViews.towerSideView());
    }

    @Test
    void givenTheFoundationView_whenReadTwice_thenEachCallGetsItsOwnCopy() {
        assertArrayEquals(new String[][] {{null, "ring", null}, {"ring", "foundation", "ring"}, {null, "ring", null}},
                TowerViews.towerFoundationView());
        assertNotSame(TowerViews.towerFoundationView(), TowerViews.towerFoundationView());
    }
}
