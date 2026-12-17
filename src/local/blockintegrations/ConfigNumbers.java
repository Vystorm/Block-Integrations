package local.blockintegrations;

import java.util.Locale;

/** Small number rules for config values and their display: lower bounds, ranges, one decimal place. Any thread (no state). */
final class ConfigNumbers {
    private ConfigNumbers() {}

    /** {@code value}, but at least {@code minimum}. */
    static double positive(double value, double minimum) {
        return Math.max(minimum, value);
    }

    /** {@code value} kept within {@code minimum}..{@code maximum}. */
    static double bounded(double value, double minimum, double maximum) {
        return Math.max(minimum, Math.min(maximum, value));
    }

    /** One decimal place with a dot, whatever the server locale. */
    static String oneDecimal(double value) {
        return String.format(Locale.ROOT, "%.1f", value);
    }
}
