package local.blockintegrations;

/** Block layout of a tower for the web guide pictures (data only). Any thread (no state). */
final class TowerViews {
    private TowerViews() {}

    /** Side view, top to bottom: head on pedestal on foundation, ring blocks left and right of the foundation. */
    static String[][] towerSideView() {
        return new String[][] {
                {null, "core", null},
                {null, "pedestal", null},
                {"ring", "foundation", "ring"}};
    }

    /** Foundation layer from above: the ring blocks north, south, east and west, corners free. */
    static String[][] towerFoundationView() {
        return new String[][] {
                {null, "ring", null},
                {"ring", "foundation", "ring"},
                {null, "ring", null}};
    }
}
