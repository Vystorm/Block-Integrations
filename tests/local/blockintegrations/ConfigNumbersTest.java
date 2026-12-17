package local.blockintegrations;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Locale;
import org.junit.jupiter.api.Test;

class ConfigNumbersTest {
    @Test
    void givenAValueBelowTheMinimum_whenPositive_thenTheMinimumIsUsed() {
        assertEquals(0.5D, ConfigNumbers.positive(-3.0D, 0.5D));
        assertEquals(4.0D, ConfigNumbers.positive(4.0D, 0.5D));
    }

    @Test
    void givenValuesOutsideTheRange_whenBounded_thenTheyAreClamped() {
        assertEquals(1.0D, ConfigNumbers.bounded(0.2D, 1.0D, 5.0D));
        assertEquals(5.0D, ConfigNumbers.bounded(9.0D, 1.0D, 5.0D));
        assertEquals(2.5D, ConfigNumbers.bounded(2.5D, 1.0D, 5.0D));
    }

    @Test
    void givenAGermanDefaultLocale_whenOneDecimal_thenADotIsUsed() {
        Locale before = Locale.getDefault();
        try {
            Locale.setDefault(Locale.GERMANY);
            assertEquals("2.5", ConfigNumbers.oneDecimal(2.46D));
        } finally {
            Locale.setDefault(before);
        }
    }
}
