package local.blockintegrations;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import Vystorm.vystorm_core.lang.Lang;
import Vystorm.vystorm_core.screen.ScreenWidget;
import com.google.gson.JsonArray;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

/**
 * The building guide screen (2.48.0): every pictured build has an entry whose picture is a shipped file that reads
 * back as exactly the drawn frames, entries follow the permissions and feature switches, the layout keeps text off the
 * picture, and every language says where the pictures are.
 */
class GuideScreenTest {
    static final List<String> LANGUAGES = List.of("en", "de", "fr", "es", "it", "pt_br", "ru", "zh_cn", "nl", "pl", "id", "ja", "ko", "tr", "vi", "el");

    private static GuideBook.Access access(Predicate<String> permission, Feature.Switches switches, Set<ComboType> combosOff) {
        return new GuideBook.Access() {
            @Override public boolean permitted(String node) { return permission.test(node); }
            @Override public boolean on(Feature feature) { return switches.on(feature); }
            @Override public boolean comboOn(ComboType type) { return !combosOff.contains(type); }
        };
    }

    private static final GuideBook.Access EVERYTHING = access(node -> true, Feature.Switches.without(), Set.of());

    @Test
    void everyPicturedBuildHasAnEntryAndEveryPictureIsShown() {
        Set<String> drawn = GuidePictures.all().stream().map(GuidePictures.Picture::file).collect(Collectors.toCollection(TreeSet::new));
        Set<String> used = GuideBook.SPECS.stream().map(GuideBook.Spec::picture).filter(p -> p != null)
                .collect(Collectors.toCollection(TreeSet::new));
        assertEquals(drawn, used, "every tutorial picture is shown in the guide, and the guide uses no other file");
        for (ComboType type : ComboType.values())
            assertEquals(1, GuideBook.SPECS.stream().filter(s -> s.combo() == type && s.picture() != null).count(), type.name());
        for (TowerType type : TowerType.values())
            assertEquals(1, GuideBook.SPECS.stream().filter(s -> s.tower() == type && s.picture() != null).count(), type.name());
        for (TrapStructure.Type type : TrapStructure.Type.values())
            assertEquals(1, GuideBook.SPECS.stream().filter(s -> s.trap() == type && s.picture() != null).count(), type.name());
        assertEquals(1, GuideBook.SPECS.stream().filter(s -> s.kind() == GuideBook.Kind.TOWER_PARTS).count());
        // furnaces and workstations have no picture
        GuideBook.SPECS.stream().filter(s -> s.group() == GuideBook.Group.OTHER).forEach(s -> assertEquals(null, s.picture(), s.id()));
        assertEquals(GuideBook.SPECS.size(), GuideBook.SPECS.stream().map(GuideBook.Spec::id).distinct().count(), "ids are unique");
    }

    @Test
    void towerEntriesNameTheirNumberInTheSharedPicture() {
        for (TowerType type : TowerType.values()) {
            GuidePictures.Picture picture = GuidePictures.all().stream().filter(p -> p.file().equals(GuideBook.picture(type))).findFirst().orElseThrow();
            GuidePictures.Item item = picture.items().stream().filter(i -> i.number() == GuideBook.pictureNumber(type)).findFirst()
                    .orElseThrow(() -> new AssertionError(type + " has no number " + GuideBook.pictureNumber(type) + " in " + picture.file()));
            assertEquals(GuidePictures.towerSteps(type), item.steps(), type + " is drawn as number " + GuideBook.pictureNumber(type));
        }
        // combos and traps have their own picture or appear one after the other without numbers
        for (ComboType type : ComboType.values()) {
            GuidePictures.Picture picture = GuidePictures.all().stream().filter(p -> p.file().equals(GuideBook.picture(type))).findFirst().orElseThrow();
            assertTrue(picture.items().stream().allMatch(i -> i.number() == 0), type.name());
        }
    }

    @Test
    void everyPictureIsAResourceOfTheJar() throws Exception {
        for (GuideBook.Spec spec : GuideBook.SPECS) {
            if (spec.picture() == null) continue;
            // processResources output = the jar content (build.gradle.kts includes tutorial/*.gif)
            assertNotNull(GuideBook.class.getClassLoader().getResource(spec.picture()), spec.picture() + " missing from the plugin resources");
            assertTrue(Files.isRegularFile(Path.of(spec.picture())), spec.picture());
        }
    }

    @Test
    void theGifReaderGivesBackExactlyTheDrawnFrames() throws Exception {
        for (GuidePictures.Picture picture : GuidePictures.all()) {
            List<GuidePictures.Frame> drawn = GuidePictures.frames(picture);
            List<GuidePictures.Frame> read;
            try (var in = GuideBook.class.getClassLoader().getResourceAsStream(picture.file())) {
                assertNotNull(in, picture.file());
                read = GuideGif.read(in);
            }
            assertEquals(drawn.size(), read.size(), picture.file());
            for (int i = 0; i < drawn.size(); i++) {
                assertArrayEquals(drawn.get(i).pixels(), read.get(i).pixels(), picture.file() + " frame " + i);
                assertEquals(Math.max(20, drawn.get(i).delayMillis() / 10 * 10), read.get(i).delayMillis(), picture.file() + " delay " + i);
            }
        }
    }

    @Test
    void theGifReaderRefusesBrokenFiles() {
        assertThrowsIo(new byte[] {1, 2, 3});
        assertThrowsIo("GIF89a".getBytes());
    }

    private static void assertThrowsIo(byte[] data) {
        try {
            GuideGif.read(data);
            throw new AssertionError("no exception");
        } catch (java.io.IOException expected) {
            // fine
        }
    }

    @Test
    void entriesFollowThePartPermissions() {
        var anvils = GuideBook.visible(access(AnvilManager.PERMISSION::equals, Feature.Switches.without(), Set.of()));
        assertEquals(List.of("anvils"), anvils.stream().map(GuideBook.Spec::id).toList());
        assertTrue(GuideBook.visible(access(AnvilManager.PERMISSION::equals, Feature.Switches.without(Feature.ANVILS), Set.of())).isEmpty());
        List<GuideBook.Spec> combos = GuideBook.visible(access(GuideBook.COMBO_PERMISSION::equals, Feature.Switches.without(), Set.of()));
        assertEquals(ComboType.values().length, combos.size());
        assertTrue(combos.stream().allMatch(s -> s.group() == GuideBook.Group.COMBOS));
        List<GuideBook.Spec> traps = GuideBook.visible(access(TrapManager.PERMISSION::equals, Feature.Switches.without(), Set.of()));
        assertEquals(4, traps.size());
        assertEquals(List.of(GuideBook.Group.TRAPS), GuideBook.groups(traps));
        List<GuideBook.Spec> towers = GuideBook.visible(access(GuideBook.TOWER_PERMISSION::equals, Feature.Switches.without(), Set.of()));
        assertEquals(TowerType.values().length + 1, towers.size());
        assertEquals(List.of(), GuideBook.visible(access(node -> false, Feature.Switches.without(), Set.of())));
        List<GuideBook.Spec> all = GuideBook.visible(EVERYTHING);
        assertEquals(GuideBook.SPECS, all);
        assertEquals(List.of(GuideBook.Group.values()), GuideBook.groups(all));
    }

    @Test
    void entriesFollowTheFeatureSwitches() {
        List<GuideBook.Spec> noTowers = GuideBook.visible(access(node -> true, Feature.Switches.without(Feature.TOWERS), Set.of()));
        assertTrue(noTowers.stream().noneMatch(s -> s.group() == GuideBook.Group.TOWERS));
        List<GuideBook.Spec> noTraps = GuideBook.visible(access(node -> true, Feature.Switches.without(Feature.TRAPS), Set.of()));
        assertTrue(noTraps.stream().noneMatch(s -> s.group() == GuideBook.Group.TRAPS));
        List<GuideBook.Spec> noSorter = GuideBook.visible(access(node -> true, Feature.Switches.without(), Set.of(ComboType.SORTER)));
        assertTrue(noSorter.stream().noneMatch(s -> s.combo() == ComboType.SORTER));
        assertEquals(ComboType.values().length - 1, noSorter.stream().filter(s -> s.group() == GuideBook.Group.COMBOS).count());
        assertEquals(List.of(), GuideBook.visible(access(node -> true, Feature.Switches.without(Feature.BLOCKS), Set.of())),
                "blocks.enabled off: nothing to build");
        List<GuideBook.Spec> noFurnaces = GuideBook.visible(access(node -> true, Feature.Switches.without(Feature.FURNACES), Set.of()));
        assertTrue(noFurnaces.stream().noneMatch(s -> s.kind() == GuideBook.Kind.FURNACES));
        assertTrue(noFurnaces.stream().anyMatch(s -> s.kind() == GuideBook.Kind.WORKSTATIONS));
        List<GuideBook.Spec> noWorkstations = GuideBook.visible(access(node -> true,
                Feature.Switches.without(Feature.BREWING, Feature.CAMPFIRES), Set.of()));
        assertTrue(noWorkstations.stream().noneMatch(s -> s.kind() == GuideBook.Kind.WORKSTATIONS));
    }

    private static GuideScreen.Texts texts() {
        return new GuideScreen.Texts("Blocks & Upgrades · Building guide", "Close", "Back", "More options", "Up", "Down", "needs the pack");
    }

    private static GuideScreen.Built layout(GuideBook.Page page, int offset) {
        return GuideScreen.layout(2 * Math.tan(Math.toRadians(35)) * 16 / 9.0, 2 * Math.tan(Math.toRadians(35)), 1.0,
                new GuideScreen.Model(texts(), List.of("Block combos", "Attack towers", "Traps", "Furnaces & workstations"), 0,
                        List.of("Inventory Sorter", "Item Vacuum", "Directional Launcher"), 1, page, offset, 0));
    }

    private static List<GuideBook.Line> lines(int count) {
        List<GuideBook.Line> lines = new ArrayList<>();
        for (int i = 0; i < count; i++) lines.add(GuideBook.Line.text("Line " + i + " with a few more words so that it wraps somewhere in the column"));
        return lines;
    }

    @Test
    void thePictureSitsBesideTheTextOnThreeByTwoMapTiles() {
        GuideScreen.Built built = layout(new GuideBook.Page("Item Vacuum", 0xAAAAAA, "tutorial/vacuum.gif", lines(3)), 0);
        List<ScreenWidget> maps = built.layout().widgets().stream().filter(w -> w.kind() == ScreenWidget.Kind.MAP).toList();
        assertEquals(1, maps.size());
        ScreenWidget map = maps.getFirst();
        assertEquals(GuideScreen.MAP_ID, map.id());
        assertEquals(new ScreenWidget.MapGrid(3, 2), map.mapGrid());
        assertEquals(GuidePictures.WIDTH / (double) GuidePictures.HEIGHT, map.width() / map.height(), 1e-9, "square map pixels");
        assertEquals(GuidePictures.WIDTH, map.mapGrid().pixelWidth());
        assertEquals(GuidePictures.HEIGHT, map.mapGrid().pixelHeight());
        double width = built.layout().width(), height = built.layout().height();
        for (ScreenWidget w : built.layout().widgets()) {
            assertTrue(w.u() >= -1e-9 && w.v() >= -1e-9 && w.u() + w.width() <= width + 1e-9 && w.v() + w.height() <= height + 1e-9,
                    w.id() + " inside the panel");
            if (w.id().startsWith("t")) assertFalse(overlaps(w, map), w.id() + " overlaps the picture");
        }
        assertTrue(built.hasPicture());
        Set<String> ids = built.layout().widgets().stream().map(ScreenWidget::id).collect(Collectors.toSet());
        assertTrue(ids.containsAll(Set.of("close", "back", "more", "tab:0", "tab:3", "entry:0", "entry:2", "name", "t0")), ids.toString());
        ScreenWidget selected = built.layout().widgets().stream().filter(w -> w.id().equals("entry:1")).findFirst().orElseThrow();
        assertTrue(selected.selected());
    }

    private static boolean overlaps(ScreenWidget a, ScreenWidget b) {
        return a.u() < b.u() + b.width() - 1e-9 && b.u() < a.u() + a.width() - 1e-9 && a.v() < b.v() + b.height() - 1e-9 && b.v() < a.v() + a.height() - 1e-9;
    }

    @Test
    void furnacesHaveNoPictureAndTheTextUsesTheWholeWidth() {
        GuideScreen.Built built = layout(new GuideBook.Page("Furnaces", 0xE3B04B, null, lines(2)), 0);
        assertTrue(built.layout().widgets().stream().noneMatch(w -> w.kind() == ScreenWidget.Kind.MAP));
        assertFalse(built.hasPicture());
    }

    @Test
    void longPagesScrollByLines() {
        GuideScreen.Built first = layout(new GuideBook.Page("Trap", 0xE3B04B, "tutorial/traps.gif", lines(40)), 0);
        assertTrue(first.moreBelow());
        ScreenWidget down = widget(first, "down"), up = widget(first, "up");
        assertTrue(down.enabled());
        assertFalse(up.enabled());
        GuideScreen.Built later = layout(new GuideBook.Page("Trap", 0xE3B04B, "tutorial/traps.gif", lines(40)), 39);
        assertFalse(later.moreBelow());
        assertTrue(widget(later, "up").enabled());
        GuideScreen.Built shortPage = layout(new GuideBook.Page("Trap", 0xE3B04B, "tutorial/traps.gif", lines(2)), 0);
        assertFalse(shortPage.moreBelow());
        assertTrue(shortPage.layout().widgets().stream().noneMatch(w -> w.id().equals("down")));
    }

    private static ScreenWidget widget(GuideScreen.Built built, String id) {
        return built.layout().widgets().stream().filter(w -> w.id().equals(id)).findFirst().orElseThrow(() -> new AssertionError(id));
    }

    @Test
    void longListsPage() {
        List<String> names = new ArrayList<>();
        for (int i = 0; i < 30; i++) names.add("Entry " + i);
        GuideScreen.Built built = GuideScreen.layout(2.49, 1.4, 1.0, new GuideScreen.Model(texts(), List.of("A"), 0, names, 25,
                new GuideBook.Page("X", 0xFFFFFF, null, lines(1)), 0, 0));
        assertTrue(built.layout().widgets().stream().anyMatch(w -> w.id().equals("entry:25")), "the selected entry is in view");
        assertTrue(built.layout().widgets().stream().anyMatch(w -> w.id().equals("list-up")));
    }

    @Test
    void wrapKeepsEveryWord() {
        String text = "Build a 3×3 obsidian frame (eight blocks) around a piston (throw), iron block (spikes) or honey block (slow).";
        List<String> wrapped = GuideScreen.wrap(text, 0.5, 0.034);
        assertTrue(wrapped.size() > 1);
        assertEquals(text, String.join(" ", wrapped));
    }

    @Test
    void upgradeLinesNameRangeAndCosts() throws Exception {
        Lang lang = Lang.create("BlockIntegrations", Map.of("en", Files.readString(Path.of("lang", "en.yml"))));
        JsonArray rows = new JsonArray();
        rows.add(WebJson.levelRow(0, "10 blocks", 30));
        rows.add(WebJson.levelRow(1, "12 blocks", 60));
        rows.add(WebJson.levelRow(2, "14 blocks", null));
        JsonArray tables = new JsonArray();
        tables.add(WebJson.upgradeTable("range", "Range", 2, rows));
        List<GuideBook.Line> lines = new ArrayList<>();
        GuideBook.upgrades(lines, lang, "en", tables);
        assertEquals(2, lines.size());
        assertTrue(lines.get(0).heading());
        assertEquals("Range: 10 blocks → 14 blocks (2 levels), XP per level: 30, 60", lines.get(1).text());
    }

    // ------------------------------------------------------------------ texts

    private static YamlConfiguration yaml(String code) {
        return YamlConfiguration.loadConfiguration(Path.of("lang", code + ".yml").toFile());
    }

    @Test
    void everyLanguageHasTheGuideTexts() {
        List<String> keys = List.of("guide.pictures-note", "guide.pictures-screen.label", "guide.pictures-screen.tooltip",
                "guide.tutorial.label", "guide.tutorial.tooltip", "guide.tutorial.unavailable", "guide.screen.title",
                "guide.screen.close", "guide.screen.back", "guide.screen.more", "guide.screen.up", "guide.screen.down",
                "guide.screen.picture-pinned-only", "guide.screen.tower-parts", "guide.screen.upgrade", "guide.screen.group-other",
                "guide.screen.picture-number", "guide.screen.tab-combos", "guide.screen.tab-towers", "guide.screen.tab-traps",
                "guide.screen.tab-other", "guide.screen.tower-build",
                "web.ui.guide-intro");
        for (String code : LANGUAGES) {
            YamlConfiguration yaml = yaml(code);
            for (String key : keys) assertTrue(yaml.isString(key) && !yaml.getString(key).isBlank(), code + ": " + key);
            for (GuideBook.Group group : GuideBook.Group.values()) assertTrue(yaml.isString(group.labelKey()), code + ": " + group.labelKey());
            for (String placeholder : List.of("{core}", "{pedestal}", "{foundation}", "{ring}"))
                assertTrue(yaml.getString("guide.screen.tower-build").contains(placeholder), code + " tower build line " + placeholder);
            assertTrue(yaml.getString("tower.guide.structure").contains("{name}<gray>") && yaml.getString("tower.guide.structure").matches("(?s)\\{name}<gray>\\s?[:：].*"),
                    code + ": tower structure line keeps the colon after the name");
            for (String placeholder : List.of("{name}", "{from}", "{to}", "{max}", "{costs}"))
                assertTrue(yaml.getString("guide.screen.upgrade").contains(placeholder), code + " upgrade line " + placeholder);
            assertEquals(8, yaml.getStringList("trap.guide").size(), code + ": the trap entries pick lines of trap.guide by position");
        }
    }

    /** 2.57.0: a tower page says "Build: ..." without repeating the tower name (the page title) or the upgrade note. */
    @Test
    void towerPagesDoNotRepeatTheirTitle() throws Exception {
        Map<String, String> files = new java.util.HashMap<>();
        for (String code : LANGUAGES) files.put(code, Files.readString(Path.of("lang", code + ".yml")));
        Lang lang = Lang.create("BlockIntegrations", files);
        BlockIntegrations plugin = org.mockito.Mockito.mock(BlockIntegrations.class);
        org.mockito.Mockito.when(plugin.lang()).thenReturn(lang);
        for (String code : LANGUAGES) {
            for (TowerType type : TowerType.values()) {
                GuideBook.Spec spec = GuideBook.SPECS.stream().filter(s -> s.tower() == type).findFirst().orElseThrow();
                GuideBook.Page page = GuideBook.page(plugin, new GuideBook.Data(code, null, null, null), spec);
                String build = page.lines().get(1).text();
                assertTrue(build.startsWith(lang.plain(code, "web.ui.guide-build", "structure", "").strip()), code + " " + build);
                assertFalse(build.contains(page.title()) || build.contains("[") || build.contains("{"), code + " " + build);
            }
        }
    }

    /** 2.57.0: short tab labels and list names that Core does not shrink or cut, in every language, at the usual view. */
    @Test
    void tabLabelsAndListNamesFitInEveryLanguage() throws Exception {
        Map<String, String> files = new java.util.HashMap<>();
        for (String code : LANGUAGES) files.put(code, Files.readString(Path.of("lang", code + ".yml")));
        Lang lang = Lang.create("BlockIntegrations", files);
        GuideScreen.Built built = layout(new GuideBook.Page("Item Vacuum", 0xAAAAAA, null, lines(1)), 0);
        double tabWidth = widget(built, "tab:0").width(), listWidth = widget(built, "entry:0").width();
        List<String> cut = new ArrayList<>();
        for (String code : LANGUAGES) {
            for (GuideBook.Group group : GuideBook.Group.values()) {
                String label = lang.plain(code, group.tabKey());
                if (label.isBlank() || label.contains("tab-") || !GuideScreen.fits(label, tabWidth, 0.036)) cut.add(code + " tab " + label);
            }
            List<String> names = new ArrayList<>();
            for (ComboType type : ComboType.values()) names.add(lang.plain(code, type.nameKey()));
            for (TowerType type : TowerType.values()) names.add(lang.plain(code, type.nameKey()));
            for (TrapStructure.Type type : TrapStructure.Type.values()) names.add(lang.plain(code, "trap.type." + type.name().toLowerCase(java.util.Locale.ROOT)));
            for (String key : List.of("guide.screen.tower-parts", "switches.anvils", "guide.furnaces.label", "workstation.guide-title"))
                names.add(lang.plain(code, key));
            for (String name : names) if (!GuideScreen.fits(name, listWidth, 0.032)) cut.add(code + " entry " + name);
        }
        assertTrue(cut.isEmpty(), String.join("\n", cut));
    }

    @Test
    void theFallbackAndTheWebPageSayWhereThePicturesAre() {
        for (String code : LANGUAGES) {
            YamlConfiguration yaml = yaml(code);
            for (String key : List.of("guide.pictures-note", "web.ui.guide-intro")) {
                String text = yaml.getString(key);
                assertTrue(text.contains("/bi menu"), code + " " + key + " names /bi menu");
                assertTrue(text.contains("/vmenu") && text.contains("Tutorials") && text.contains("BlockIntegrations"),
                        code + " " + key + " names the tutorial");
                assertTrue(text.contains("Vystorm"), code + " " + key + " names the resource pack");
            }
        }
    }

    @Test
    void trapLinesExistForEveryTrap() {
        for (TrapStructure.Type type : TrapStructure.Type.values())
            for (int index : GuideBook.trapLines(type)) assertTrue(index >= 0 && index < 8, type + " " + index);
        assertEquals(EnumSet.allOf(TrapStructure.Type.class), EnumSet.copyOf(GuideBook.SPECS.stream()
                .filter(s -> s.trap() != null).map(GuideBook.Spec::trap).toList()));
    }

    @Test
    void theScreenUsesOnlyPublicCoreApi() throws Exception {
        String source = Files.readString(Path.of("src/local/blockintegrations/GuideScreen.java"));
        assertFalse(source.contains(".internal."), "GuideScreen must not use Core internals (MapPlayback, ScreenRuntime)");
    }
}
