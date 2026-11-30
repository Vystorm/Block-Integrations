package local.blockintegrations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import Vystorm.vystorm_core.lang.Lang;
import Vystorm.vystorm_core.screen.ScreenWidget;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

/**
 * The legend beside the build pictures (2.52.0): every pictured entry lists exactly the block types and counts its
 * picture draws, in the picture's colours, with icons the client can draw, names in every language, and a layout that
 * keeps the legend inside the panel and off the picture for all entries, languages and common screen shapes.
 */
class GuideLegendTest {
    static final List<String> LANGUAGES = GuideScreenTest.LANGUAGES;

    private static GuidePictures.Picture picture(String file) {
        return GuidePictures.all().stream().filter(p -> p.file().equals(file)).findFirst().orElseThrow(() -> new AssertionError(file));
    }

    private static Map<Material, Integer> count(List<GuidePictures.Cell> cells) {
        Map<Material, Integer> out = new TreeMap<>();
        for (GuidePictures.Cell cell : cells) out.merge(cell.material(), 1, Integer::sum);
        return out;
    }

    private static Map<Material, Integer> count(GuideLegend.Legend legend) {
        Map<Material, Integer> out = new TreeMap<>();
        for (GuideLegend.Row row : legend.rows()) out.merge(row.material(), row.count(), Integer::sum);
        return out;
    }

    /** The cells of the build an entry stands for, as its picture draws them. */
    private static List<GuidePictures.Cell> drawn(GuideBook.Spec spec) {
        GuidePictures.Picture picture = picture(spec.picture());
        if (spec.tower() != null) {
            return picture.items().stream().filter(i -> i.number() == GuideBook.pictureNumber(spec.tower())).findFirst().orElseThrow().all();
        }
        if (spec.trap() != null) {
            List<List<GuidePictures.Cell>> steps = GuidePictures.trapSteps(spec.trap());
            GuidePictures.Item item = picture.items().stream().filter(i -> i.steps().equals(steps)).findFirst()
                    .orElseThrow(() -> new AssertionError(spec.id() + " is not drawn in " + spec.picture()));
            return item.all();
        }
        if (spec.combo() == ComboType.FLOAT_LAUNCHER || spec.combo() == ComboType.HEAL) {
            // the shared picture draws the float lift, then the heal block beside it
            List<GuidePictures.Cell> all = picture.items().getFirst().all();
            int lift = ComboType.FLOAT_LAUNCHER.layout().length;
            return spec.combo() == ComboType.FLOAT_LAUNCHER ? all.subList(0, lift) : all.subList(lift, all.size());
        }
        assertEquals(1, picture.items().size(), spec.picture());
        return picture.items().getFirst().all();
    }

    @Test
    void everyLegendListsExactlyTheBlocksAndCountsOfItsPicture() {
        int entries = 0;
        for (GuideBook.Spec spec : GuideBook.SPECS) {
            GuideLegend.Legend legend = GuideLegend.of(spec);
            if (spec.picture() == null) {
                assertEquals(null, legend, spec.id());
                continue;
            }
            assertNotNull(legend, spec.id());
            assertEquals(count(drawn(spec)), count(legend), spec.id() + ": legend = blocks drawn in " + spec.picture());
            assertEquals(drawn(spec).size(), legend.blockCount(), spec.id());
            entries++;
        }
        assertEquals(ComboType.values().length + 1 + TowerType.values().length + 4, entries, "every pictured entry has a legend");
        // every block type of every picture is named by some entry that shows the picture
        for (GuidePictures.Picture picture : GuidePictures.all()) {
            Set<Material> inPicture = new HashSet<>();
            for (GuidePictures.Item item : picture.items()) for (GuidePictures.Cell cell : item.all()) inPicture.add(cell.material());
            Set<Material> named = new HashSet<>();
            for (GuideBook.Spec spec : GuideBook.SPECS)
                if (picture.file().equals(spec.picture())) GuideLegend.of(spec).rows().forEach(row -> named.add(row.material()));
            assertEquals(inPicture, named, picture.file());
        }
    }

    @Test
    void theTutorialKeyListsExactlyTheBlocksOfTheBuildShown() {
        for (GuidePictures.Picture picture : GuidePictures.all()) {
            for (GuidePictures.Item item : picture.items()) {
                List<GuideLegend.Row> rows = GuideKey.rows(picture, item);
                Map<Material, Integer> keyed = new TreeMap<>();
                for (GuideLegend.Row row : rows) keyed.merge(row.material(), row.count(), Integer::sum);
                assertEquals(count(item.all()), keyed, picture.file() + " item " + item.number());
                assertTrue(GuideKey.height(rows) <= GuidePictures.HEIGHT - 4, picture.file() + ": the key fits");
                Map<Integer, Material> bySwatch = new HashMap<>();
                for (GuideLegend.Row row : rows) {
                    Material other = bySwatch.putIfAbsent(row.swatchByte(), row.material());
                    assertTrue(other == null || other == row.material(), picture.file() + ": " + other + " and " + row.material() + " share a colour");
                }
                for (GuideLegend.Row row : rows)
                    for (String line : GuideKey.text(row)) {
                        assertTrue(line.length() <= GuideKey.LINE_CHARS, line);
                        for (char c : line.toCharArray()) assertTrue(GuideKey.FONT.containsKey(c), "glyph '" + c + "' in " + line);
                    }
            }
            // the build still fits right of the key
            GuidePictures.fit(picture, GuideKey.KEY_WIDTH);
        }
        assertEquals(List.of("2X DIAMOND BLOCK"), GuideKey.text(GuideLegend.of(ComboType.MEGA_TORCH).rows().getFirst()));
        assertEquals(List.of("1X CAULDRON WITH", "LAVA"), GuideKey.text(GuideLegend.of(ComboType.MEGA_TORCH).rows().get(1)));
    }

    @Test
    void theBuildDataIsTheDetectionData() {
        // counts as the plugin's own detection wants them (not only as drawn)
        assertEquals(Map.of(Material.DIAMOND_BLOCK, 2, Material.LAVA_CAULDRON, 1), count(GuideLegend.of(ComboType.MEGA_TORCH)));
        assertEquals(List.of("2x Diamond Block", "1x Lava Cauldron"), GuideLegend.english(GuideLegend.of(ComboType.MEGA_TORCH)));
        GuideLegend.Legend tower = GuideLegend.of(TowerType.DRAGON);
        assertEquals(4, tower.rows().size());
        assertEquals(new GuideLegend.Row(TowerType.DRAGON.ring, 4, null, null), tower.rows().getFirst());
        GuideLegend.Legend launcher = GuideLegend.of(ComboType.LAUNCHER);
        assertEquals(List.of("1x Redstone Block", "1x Slime Block", "8x Slime Block"), GuideLegend.english(launcher));
        assertEquals(GuideLegend.Note.OPTIONAL, launcher.rows().get(2).note());
        GuideLegend.Legend trap = GuideLegend.of(TrapStructure.Type.THROW);
        assertEquals(List.of("8x Obsidian", "1x Piston", "1x Stone Button"), GuideLegend.english(trap));
        assertEquals(GuideLegend.Label.ANY_BUTTON, trap.rows().get(2).label());
        // states and "any" blocks get their own names
        assertEquals(GuideLegend.Label.LAVA_CAULDRON, GuideLegend.of(ComboType.MEGA_TORCH).rows().get(1).label());
        assertEquals(GuideLegend.Label.ANCHOR_UNCHARGED, GuideLegend.of(ComboType.CHUNK_LOADER).rows().get(1).label());
        assertEquals(null, GuideLegend.of(TowerType.DRAGON).rows().get(2).label(), "the dragon tower's anchor is a plain anchor");
        assertEquals(GuideLegend.Label.ANY_CHAIN, GuideLegend.of(ComboType.ITEM_LIFT).rows().get(1).label());
        assertEquals(3, GuideLegend.of(ComboType.ITEM_LIFT).rows().get(1).count());
        assertEquals(GuideLegend.Label.ANY_CONTAINER, GuideLegend.of(ComboType.ITEM_LIFT).rows().get(2).label());
        assertEquals(GuideLegend.Label.ANY_ICE, GuideLegend.of(ComboType.BOOSTER).rows().get(1).label());
        assertEquals(GuideLegend.Label.ANY_COPPER, GuideLegend.of(ComboType.SORTER).rows().getFirst().label());
        assertEquals(GuideLegend.Label.COPPER_OR_CHAIN, GuideLegend.of(ComboType.FLOAT_LAUNCHER).rows().get(1).label());
        assertEquals(GuideLegend.Label.ANY_COPPER, GuideLegend.of(TowerType.ARCHER).rows().get(1).label());
        // tower parts name the role of each block
        GuideLegend.Legend parts = GuideLegend.of(GuideBook.SPECS.stream().filter(s -> s.kind() == GuideBook.Kind.TOWER_PARTS).findFirst().orElseThrow());
        assertEquals(List.of(GuideLegend.Note.RING, GuideLegend.Note.FOUNDATION, GuideLegend.Note.PEDESTAL, GuideLegend.Note.HEAD),
                parts.rows().stream().map(GuideLegend.Row::note).toList());
        // numbered towers say their number
        for (TowerType type : TowerType.values()) {
            GuideBook.Spec spec = GuideBook.SPECS.stream().filter(s -> s.tower() == type).findFirst().orElseThrow();
            assertEquals(GuideBook.pictureNumber(type), GuideLegend.of(spec).number(), type.name());
        }
    }

    @Test
    void rowsAreInBuildOrderBottomFirst() {
        for (ComboType type : ComboType.values()) {
            if (type == ComboType.LAUNCHER || type == ComboType.ITEM_LIFT) continue;
            List<Material> layout = new ArrayList<>(List.of(type.layout()));
            java.util.Collections.reverse(layout);
            List<Material> distinct = layout.stream().distinct().toList();
            assertEquals(distinct, GuideLegend.of(type).rows().stream().map(GuideLegend.Row::material).toList(), type.name());
        }
    }

    @Test
    void swatchesAreThePictureColours() throws Exception {
        for (GuideBook.Spec spec : GuideBook.SPECS) {
            GuideLegend.Legend legend = GuideLegend.of(spec);
            if (legend == null) continue;
            GuidePictures.Picture picture = picture(spec.picture());
            // the finished build's frame (the shipped GIF, read back as Core reads it)
            List<GuidePictures.Frame> frames;
            try (var in = GuideBook.class.getClassLoader().getResourceAsStream(picture.file())) {
                frames = GuideGif.read(in);
            }
            Set<Integer> shown = new HashSet<>();
            for (GuidePictures.Frame frame : frames) for (byte b : frame.pixels()) shown.add(b & 0xFF);
            Map<Integer, Material> bySwatch = new HashMap<>();
            for (GuideLegend.Row row : legend.rows()) {
                int expected = GuideColors.shade(row.material(), GuideColors.SHADE_TOP);
                assertEquals(expected, row.swatchByte(), spec.id() + " " + row.material());
                assertEquals(GuideColors.rgb(expected), row.swatch(), spec.id() + " " + row.material());
                assertTrue(shown.contains(expected), spec.id() + ": " + row.material() + "'s swatch colour " + expected + " is in " + picture.file());
                Material other = bySwatch.putIfAbsent(row.swatchByte(), row.material());
                assertTrue(other == null || other == row.material(), spec.id() + ": " + other + " and " + row.material() + " share a swatch colour");
                for (GuideLegend.Row second : legend.rows())
                    if (second.material() != row.material())
                        assertNotEquals(GuideColors.edge(second.material()), row.swatchByte(),
                                spec.id() + ": " + row.material() + "'s swatch is the edge colour of " + second.material());
            }
        }
    }

    @Test
    void everyIconIsDrawnFromARealClientTexture() {
        // Core draws screen icons from the client's flat item/block sprites; without one the icon would be paper
        Set<Material> blocks = new HashSet<>();
        for (GuideLegend.Legend legend : GuideLegend.all().values()) legend.rows().forEach(row -> blocks.add(row.material()));
        for (Material block : blocks) {
            Material material = GuideLegend.icon(block);
            if (material == Material.PLAYER_HEAD) continue; // handed to Core as an item stack: Core draws the default face
            var sprite = Vystorm.vystorm_core.screen.internal.ScreenSprites.of(material.name());
            assertNotEquals("item/paper", sprite.sprite(), block + " -> " + material + " has no flat client texture");
        }
    }

    // ------------------------------------------------------------------ texts

    private static Lang lang() throws Exception {
        Map<String, String> files = new HashMap<>();
        for (String code : LANGUAGES) files.put(code, Files.readString(Path.of("lang", code + ".yml")));
        return Lang.create("BlockIntegrations", files);
    }

    @Test
    void everyLanguageHasTheLegendTexts() {
        for (String code : LANGUAGES) {
            YamlConfiguration yaml = YamlConfiguration.loadConfiguration(Path.of("lang", code + ".yml").toFile());
            List<String> keys = new ArrayList<>(List.of("guide.legend.title", "guide.legend.title-number", "guide.legend.more", "guide.legend.line"));
            for (GuideLegend.Label label : GuideLegend.Label.values()) keys.add(label.textKey());
            for (GuideLegend.Note note : GuideLegend.Note.values()) keys.add(note.textKey());
            for (String key : keys) assertTrue(yaml.isString(key) && !yaml.getString(key).isBlank(), code + ": " + key);
            assertTrue(yaml.getString("guide.legend.title-number").contains("{number}"), code);
            assertTrue(yaml.getString("guide.legend.more").contains("{count}"), code);
            assertTrue(yaml.getString("guide.legend.line").contains("{blocks}"), code);
        }
    }

    @Test
    void vanillaNamesAreTranslationKeysWithTheEnglishFallback() throws Exception {
        Lang lang = lang();
        GuideScreen.Legend legend = GuideScreen.legend(GuideLegend.of(ComboType.MEGA_TORCH), lang, "de");
        assertEquals("Blöcke", legend.title());
        assertEquals(2, legend.lines().size());
        String json = net.kyori.adventure.text.serializer.gson.GsonComponentSerializer.gson().serialize(legend.lines().getFirst().text());
        assertTrue(json.contains("\"translate\":\"block.minecraft.diamond_block\""), json);
        assertTrue(json.contains("Diamond Block"), "English fallback: " + json);
        assertEquals("2× Diamond Block", legend.lines().getFirst().estimate());
        // Core estimates text width from the plain text: the fallback, not the key
        assertEquals("2× Diamond Block", PlainTextComponentSerializer.plainText().serialize(legend.lines().getFirst().text()));
        assertEquals("1× Kessel mit Lava", PlainTextComponentSerializer.plainText().serialize(legend.lines().get(1).text()));
        GuideScreen.Legend tower = GuideScreen.legend(GuideLegend.of(GuideBook.SPECS.stream().filter(s -> s.tower() == TowerType.CANNON)
                .findFirst().orElseThrow()), lang, "en");
        assertEquals("Blocks of number 2", tower.title());
        Component line = GuideLegend.line(lang, null, GuideLegend.of(ComboType.MEGA_TORCH));
        assertEquals("Blocks: 2× Diamond Block, 1× Cauldron with lava", PlainTextComponentSerializer.plainText().serialize(line));
    }

    // ------------------------------------------------------------------ layout

    /** Common screen shapes: 16:9 and 21:9 at FOV 70, 4:3 at FOV 90, and a large UI scale. */
    static final double[][] PROFILES = {{16 / 9.0, 70, 1.0}, {21 / 9.0, 70, 1.0}, {4 / 3.0, 90, 1.0}, {16 / 9.0, 70, 1.3}, {16 / 10.0, 60, 0.8}};

    @Test
    void theLegendFitsLeftOfThePictureForEveryEntryAndLanguage() throws Exception {
        Lang lang = lang();
        for (double[] profile : PROFILES) {
            double vh = 2 * Math.tan(Math.toRadians(profile[1]) / 2), vw = vh * profile[0], s = profile[2];
            for (String code : LANGUAGES) {
                for (GuideBook.Spec spec : GuideBook.SPECS) {
                    if (spec.picture() == null) continue;
                    GuideScreen.Legend legend = GuideScreen.legend(GuideLegend.of(spec), lang, code);
                    GuideBook.Page page = new GuideBook.Page("Title", 0xFFFFFF, spec.picture(), lines(6));
                    GuideScreen.Built built = GuideScreen.layout(vw, vh, s, new GuideScreen.Model(
                            new GuideScreen.Texts("T", "Close", "Back", "More", "Up", "Down", "pack"), List.of("A", "B", "C", "D"), 0,
                            List.of("One", "Two"), 0, page, 0, 0, legend));
                    String where = spec.id() + " " + code + " profile " + java.util.Arrays.toString(profile);
                    ScreenWidget map = built.layout().widgets().stream().filter(w -> w.kind() == ScreenWidget.Kind.MAP).findFirst().orElseThrow();
                    List<ScreenWidget> legendWidgets = built.layout().widgets().stream().filter(w -> w.id().startsWith("legend")).toList();
                    assertEquals(legend.lines().size(), legendWidgets.stream().filter(w -> w.id().startsWith("legend-swatch:")).count(), where + ": every row shown");
                    assertEquals(legend.lines().size(), legendWidgets.stream().filter(w -> w.id().startsWith("legend-icon:")).count(), where);
                    assertTrue(legendWidgets.stream().noneMatch(w -> w.id().equals("legend-more")), where + ": no \"more\" line needed");
                    for (ScreenWidget w : legendWidgets) {
                        assertFalse(overlaps(w, map), where + ": " + w.id() + " on the picture");
                        assertTrue(w.u() + w.width() <= map.u() + 1e-9, where + ": " + w.id() + " is left of the picture");
                        assertTrue(w.v() + w.height() <= map.v() + map.height() + 1e-9, where + ": " + w.id() + " not below the picture");
                    }
                    double width = built.layout().width(), height = built.layout().height();
                    for (ScreenWidget w : built.layout().widgets()) {
                        assertTrue(w.u() >= -1e-9 && w.v() >= -1e-9 && w.u() + w.width() <= width + 1e-9 && w.v() + w.height() <= height + 1e-9,
                                where + ": " + w.id() + " inside the panel");
                        if (w.id().startsWith("t") && !w.id().equals("title") && !w.id().startsWith("tab")) {
                            assertFalse(overlaps(w, map), where + ": text " + w.id() + " on the picture");
                            for (ScreenWidget l : legendWidgets) assertFalse(overlaps(w, l), where + ": text " + w.id() + " on " + l.id());
                        }
                    }
                    // names are not squeezed: Core shrinks a label whose estimate is too wide, keep that above 75 %
                    StringBuilder shownText = new StringBuilder();
                    for (ScreenWidget label : legendWidgets) {
                        if (label.kind() != ScreenWidget.Kind.LABEL || !label.id().startsWith("legend:")) continue;
                        String plain = PlainTextComponentSerializer.plainText().serialize((Component) label.text());
                        shownText.append(plain).append(' ');
                        double perPx = (1.0 / 40) * (label.textHeight() / 0.25 * 0.8);
                        double need = GuideScreen.textWidth(plain) * perPx;
                        assertTrue(need * 0.75 <= label.width(), where + ": \"" + plain + "\" needs " + need + " but has " + label.width());
                        assertTrue(label.textHeight() >= 0.02 * s, where + ": " + label.id() + " text too small");
                    }
                    // nothing of a row's text is lost when it wraps
                    for (GuideScreen.LegendLine line : legend.lines())
                        for (String word : line.estimate().replace("(", "").replace(")", "").split(" "))
                            assertTrue(shownText.toString().contains(word), where + ": word " + word + " of " + line.estimate());
                }
            }
        }
    }

    @Test
    void tooManyRowsEndWithAMoreLine() {
        List<GuideScreen.LegendLine> many = new ArrayList<>();
        for (int i = 0; i < 20; i++) many.add(new GuideScreen.LegendLine(0x777777, Material.STONE, i + "× ", Component.text("Stone"), "Stone", true, null));
        GuideScreen.Built built = GuideScreen.layout(2.49, 1.4, 1.0, new GuideScreen.Model(
                new GuideScreen.Texts("T", "Close", "Back", "More", "Up", "Down", "pack"), List.of("A"), 0, List.of("One"), 0,
                new GuideBook.Page("Title", 0xFFFFFF, "tutorial/traps.gif", lines(2)), 0, 0,
                new GuideScreen.Legend("Blocks", many, "+{count} more")));
        ScreenWidget more = widget(built, "legend-more");
        long rows = built.layout().widgets().stream().filter(w -> w.id().startsWith("legend:")).count();
        assertTrue(rows > 2 && rows < 20, "rows " + rows);
        assertEquals("+" + (20 - rows) + " more", PlainTextComponentSerializer.plainText().serialize((Component) more.text()));
        ScreenWidget map = widget(built, GuideScreen.MAP_ID);
        assertTrue(more.v() + more.height() <= map.v() + map.height() + 1e-9, "the more line stays beside the picture");
    }

    private static ScreenWidget widget(GuideScreen.Built built, String id) {
        return built.layout().widgets().stream().filter(w -> w.id().equals(id)).findFirst().orElseThrow(() -> new AssertionError(id));
    }

    private static List<GuideBook.Line> lines(int count) {
        List<GuideBook.Line> lines = new ArrayList<>();
        for (int i = 0; i < count; i++) lines.add(GuideBook.Line.text("Line " + i + " with a few more words so that it wraps somewhere in the column"));
        return lines;
    }

    private static boolean overlaps(ScreenWidget a, ScreenWidget b) {
        return a.u() < b.u() + b.width() - 1e-9 && b.u() < a.u() + a.width() - 1e-9 && a.v() < b.v() + b.height() - 1e-9 && b.v() < a.v() + a.height() - 1e-9;
    }
}
