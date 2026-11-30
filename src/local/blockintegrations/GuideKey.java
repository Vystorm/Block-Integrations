package local.blockintegrations;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The tutorial pictures with a key drawn in (2.52.0). Core's tutorial page has a picture and plain text only, so it
 * cannot show the guide screen's legend; these copies of the build pictures ({@code tutorial/key/*.gif}, used by the
 * {@code tutorial*.yml} pages) carry a strip on the left with a colour swatch and a short English name per block of
 * the build currently shown. The rows are {@link GuideLegend}'s rows, the swatches the colours the build is drawn in;
 * the letters are this class's own 5 x 7 dot font. The {@code /bi menu} guide screen keeps the plain pictures and shows
 * the legend as screen widgets in the player's language. Pure, like {@link GuidePictures}.
 */
final class GuideKey {
    private GuideKey() {
    }

    /** Width of the key strip; the build is fitted into the rest. */
    static final int KEY_WIDTH = 136;
    static final int TOP = 10, LEFT = 6, SWATCH = 9, TEXT_X = LEFT + SWATCH + 5, LINE = 9, ROW_GAP = 5, ADVANCE = 6;
    /** Characters per text line in the strip. */
    static final int LINE_CHARS = (KEY_WIDTH - TEXT_X - 2) / ADVANCE;

    /** The keyed copy of a plain picture. */
    static String file(String plain) {
        return plain.replace("tutorial/", "tutorial/key/");
    }

    /** Every keyed picture, in the order of {@link GuidePictures#all()}. */
    static List<GuidePictures.Picture> all() {
        List<GuidePictures.Picture> out = new ArrayList<>();
        for (GuidePictures.Picture picture : GuidePictures.all())
            out.add(new GuidePictures.Picture(file(picture.file()), picture.items(), picture.gap()));
        return List.copyOf(out);
    }

    /**
     * The legend rows of one item of a plain picture: the legends of the guide entries that show this item, merged (the
     * float lift and the heal block share one item and both stand on redstone).
     */
    static List<GuideLegend.Row> rows(GuidePictures.Picture plain, GuidePictures.Item item) {
        Map<String, GuideLegend.Row> merged = new LinkedHashMap<>();
        for (GuideBook.Spec spec : GuideBook.SPECS) {
            if (!plain.file().equals(spec.picture())) continue;
            if (spec.tower() != null && GuideBook.pictureNumber(spec.tower()) != item.number()) continue;
            if (spec.trap() != null && !GuidePictures.trapSteps(spec.trap()).equals(item.steps())) continue;
            for (GuideLegend.Row row : GuideLegend.of(spec).rows()) {
                String key = row.material() + "/" + row.label() + "/" + row.note();
                GuideLegend.Row old = merged.get(key);
                merged.put(key, old == null ? row : new GuideLegend.Row(row.material(), old.count() + row.count(), row.label(), row.note()));
            }
        }
        return List.copyOf(merged.values());
    }

    /** The English text of a row in the key, wrapped to {@link #LINE_CHARS}. */
    static List<String> text(GuideLegend.Row row) {
        String name = row.label() != null ? row.label().english : row.english().toUpperCase(Locale.ROOT);
        String text = row.count() + "X " + name + (row.note() == null ? "" : " - " + row.note().english);
        List<String> lines = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (String word : text.split(" ")) {
            if (!current.isEmpty() && current.length() + 1 + word.length() > LINE_CHARS) {
                lines.add(current.toString());
                current = new StringBuilder();
            }
            if (!current.isEmpty()) current.append(' ');
            current.append(word);
        }
        if (!current.isEmpty()) lines.add(current.toString());
        return lines;
    }

    /** All frames of the keyed copy of a plain picture: the same animation, the build right of the key. */
    static List<GuidePictures.Frame> frames(GuidePictures.Picture plain) {
        GuidePictures.View view = GuidePictures.fit(plain, KEY_WIDTH);
        int gap = plain.gap(), numberLeft = KEY_WIDTH + 4;
        List<GuidePictures.Frame> frames = new ArrayList<>();
        for (GuidePictures.Item item : plain.items()) {
            List<GuideLegend.Row> rows = rows(plain, item);
            for (int step = 0; step < item.steps().size(); step++) {
                boolean last = step == item.steps().size() - 1;
                int delay = !last ? GuidePictures.STEP_MILLIS : gap > 0 ? GuidePictures.HOLD_APART_MILLIS
                        : GuidePictures.HOLD_APART_MILLIS + GuidePictures.HOLD_TOGETHER_MILLIS;
                frames.add(new GuidePictures.Frame(keyed(GuidePictures.render(item.cells(step), view, gap, item.number(), numberLeft), rows), delay));
            }
            if (gap == 0) continue;
            frames.add(new GuidePictures.Frame(keyed(GuidePictures.render(item.all(), view, gap / 2, item.number(), numberLeft), rows),
                    GuidePictures.MOVE_MILLIS));
            frames.add(new GuidePictures.Frame(keyed(GuidePictures.render(item.all(), view, 0, item.number(), numberLeft), rows),
                    GuidePictures.HOLD_TOGETHER_MILLIS));
        }
        return List.copyOf(frames);
    }

    /** Height in pixels the key of {@code rows} needs. */
    static int height(List<GuideLegend.Row> rows) {
        int y = TOP;
        for (GuideLegend.Row row : rows) y += Math.max(SWATCH, text(row).size() * LINE) + ROW_GAP;
        return y;
    }

    /** Draws the key into a frame (the strip is background already; the build lies right of it). */
    static byte[] keyed(byte[] out, List<GuideLegend.Row> rows) {
        if (height(rows) > GuidePictures.HEIGHT) throw new IllegalStateException("key too tall: " + rows);
        int y = TOP;
        for (GuideLegend.Row row : rows) {
            int top = GuideColors.shade(row.material(), GuideColors.SHADE_TOP), edge = GuideColors.edge(row.material());
            for (int dy = 0; dy < SWATCH; dy++)
                for (int dx = 0; dx < SWATCH; dx++) {
                    boolean border = dx == 0 || dy == 0 || dx == SWATCH - 1 || dy == SWATCH - 1;
                    out[(y + dy) * GuidePictures.WIDTH + LEFT + dx] = (byte) (border ? edge : top);
                }
            List<String> lines = text(row);
            for (int i = 0; i < lines.size(); i++) drawText(out, lines.get(i), TEXT_X, y + 1 + i * LINE);
            y += Math.max(SWATCH, lines.size() * LINE) + ROW_GAP;
        }
        return out;
    }

    private static void drawText(byte[] out, String text, int x, int y) {
        for (int i = 0; i < text.length(); i++) {
            String[] glyph = FONT.get(text.charAt(i));
            if (glyph == null) throw new IllegalArgumentException("no key glyph for '" + text.charAt(i) + "' in " + text);
            for (int row = 0; row < 7; row++)
                for (int col = 0; col < 5; col++)
                    if (glyph[row].charAt(col) == '#') out[(y + row) * GuidePictures.WIDTH + x + i * ADVANCE + col] = (byte) GuideColors.NUMBER;
        }
    }

    /** The key's own 5 x 7 dot font: capitals, digits and a few signs. */
    static final Map<Character, String[]> FONT = font();

    private static Map<Character, String[]> font() {
        String[] data = {
                "A", ".###.", "#...#", "#...#", "#####", "#...#", "#...#", "#...#",
                "B", "####.", "#...#", "#...#", "####.", "#...#", "#...#", "####.",
                "C", ".###.", "#...#", "#....", "#....", "#....", "#...#", ".###.",
                "D", "####.", "#...#", "#...#", "#...#", "#...#", "#...#", "####.",
                "E", "#####", "#....", "#....", "####.", "#....", "#....", "#####",
                "F", "#####", "#....", "#....", "####.", "#....", "#....", "#....",
                "G", ".###.", "#...#", "#....", "#.###", "#...#", "#...#", ".####",
                "H", "#...#", "#...#", "#...#", "#####", "#...#", "#...#", "#...#",
                "I", ".###.", "..#..", "..#..", "..#..", "..#..", "..#..", ".###.",
                "J", "..###", "...#.", "...#.", "...#.", "...#.", "#..#.", ".##..",
                "K", "#...#", "#..#.", "#.#..", "##...", "#.#..", "#..#.", "#...#",
                "L", "#....", "#....", "#....", "#....", "#....", "#....", "#####",
                "M", "#...#", "##.##", "#.#.#", "#.#.#", "#...#", "#...#", "#...#",
                "N", "#...#", "#...#", "##..#", "#.#.#", "#..##", "#...#", "#...#",
                "O", ".###.", "#...#", "#...#", "#...#", "#...#", "#...#", ".###.",
                "P", "####.", "#...#", "#...#", "####.", "#....", "#....", "#....",
                "Q", ".###.", "#...#", "#...#", "#...#", "#.#.#", "#..#.", ".##.#",
                "R", "####.", "#...#", "#...#", "####.", "#.#..", "#..#.", "#...#",
                "S", ".####", "#....", "#....", ".###.", "....#", "....#", "####.",
                "T", "#####", "..#..", "..#..", "..#..", "..#..", "..#..", "..#..",
                "U", "#...#", "#...#", "#...#", "#...#", "#...#", "#...#", ".###.",
                "V", "#...#", "#...#", "#...#", "#...#", "#...#", ".#.#.", "..#..",
                "W", "#...#", "#...#", "#...#", "#.#.#", "#.#.#", "#.#.#", ".#.#.",
                "X", "#...#", "#...#", ".#.#.", "..#..", ".#.#.", "#...#", "#...#",
                "Y", "#...#", "#...#", ".#.#.", "..#..", "..#..", "..#..", "..#..",
                "Z", "#####", "....#", "...#.", "..#..", ".#...", "#....", "#####",
                "0", ".###.", "#...#", "#..##", "#.#.#", "##..#", "#...#", ".###.",
                "1", "..#..", ".##..", "..#..", "..#..", "..#..", "..#..", ".###.",
                "2", ".###.", "#...#", "....#", "...#.", "..#..", ".#...", "#####",
                "3", "#####", "...#.", "..#..", "...#.", "....#", "#...#", ".###.",
                "4", "...#.", "..##.", ".#.#.", "#..#.", "#####", "...#.", "...#.",
                "5", "#####", "#....", "####.", "....#", "....#", "#...#", ".###.",
                "6", "..##.", ".#...", "#....", "####.", "#...#", "#...#", ".###.",
                "7", "#####", "....#", "...#.", "..#..", ".#...", ".#...", ".#...",
                "8", ".###.", "#...#", "#...#", ".###.", "#...#", "#...#", ".###.",
                "9", ".###.", "#...#", "#...#", ".####", "....#", "...#.", ".##..",
                " ", ".....", ".....", ".....", ".....", ".....", ".....", ".....",
                ",", ".....", ".....", ".....", ".....", ".##..", "..#..", ".#...",
                ".", ".....", ".....", ".....", ".....", ".....", ".##..", ".##..",
                "-", ".....", ".....", ".....", ".###.", ".....", ".....", ".....",
                "+", ".....", "..#..", "..#..", "#####", "..#..", "..#..", ".....",
                "(", "...#.", "..#..", ".#...", ".#...", ".#...", "..#..", "...#.",
                ")", ".#...", "..#..", "...#.", "...#.", "...#.", "..#..", ".#...",
                "'", "..#..", "..#..", ".#...", ".....", ".....", ".....", ".....",
        };
        Map<Character, String[]> font = new java.util.HashMap<>();
        for (int i = 0; i < data.length; i += 8) {
            String[] rows = new String[7];
            System.arraycopy(data, i + 1, rows, 0, 7);
            font.put(data[i].charAt(0), rows);
        }
        return Map.copyOf(font);
    }
}
