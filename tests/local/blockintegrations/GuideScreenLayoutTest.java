package local.blockintegrations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class GuideScreenLayoutTest {
    @Test
    void givenNarrowAndWideCharacters_whenTextWidth_thenTheMinecraftFontWidthsAdd() {
        assertEquals(2, GuideScreenLayout.textWidth(""));
        assertEquals(2 + 2 + 4 + 5 + 5, GuideScreenLayout.textWidth("i f("));
        assertEquals(2 + 6, GuideScreenLayout.textWidth("W"));
    }

    @Test
    void givenBlankParagraphs_whenWrapped_thenTheyAreDropped() {
        assertEquals(List.of("Hello"), GuideScreenLayout.wrap("Hello\n\n   ", 10.0, 0.25));
    }

    @Test
    void givenANarrowColumn_whenWrapped_thenEveryLineButSingleLongWordsFits() {
        List<String> lines = GuideScreenLayout.wrap("one two three four five six", 0.5, 0.25);
        assertTrue(lines.size() > 1);
        assertEquals("one two three four five six", String.join(" ", lines));
    }

    @Test
    void givenAShortAndAVeryLongText_whenFits_thenOnlyTheShortOneFits() {
        assertTrue(GuideScreenLayout.fits("Hi", 1.0, 0.034));
        assertFalse(GuideScreenLayout.fits("x".repeat(400), 0.2, 0.034));
    }
}
