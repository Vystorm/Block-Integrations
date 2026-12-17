package local.blockintegrations;

import java.util.Collection;

/** Chunk loader area rules: the next side length when cycling, and skipped chunks inside a side. Any thread (no state). */
final class LoaderSides {
    private LoaderSides() {}

    /** Skipped chunk offsets ("dx,dz") that lie inside a square of {@code side} chunks; broken entries are ignored. */
    static int skippedWithin(Collection<String> skip, int side) {
        int radius = (side - 1) / 2, skipped = 0;
        for (String offset : skip) {
            String[] parts = offset.split(",");
            try {
                if (Math.abs(Integer.parseInt(parts[0])) <= radius && Math.abs(Integer.parseInt(parts[1])) <= radius) skipped++;
            } catch (RuntimeException broken) {
                // ignored
            }
        }
        return skipped;
    }

    /** The next odd side length after {@code side}, back to 1 past {@code max}. */
    static int nextSide(int side, int max) {
        int next = side + 2;
        return next > max ? 1 : next;
    }
}
