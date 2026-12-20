package local.blockintegrations;

import Vystorm.vystorm_core.lang.Lang;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The entries of the in-game building guide (2.48.0): every combo, tower and trap with its build picture from
 * {@link GuidePictures} (the same {@code tutorial/*.gif} files as Core's tutorial), plus furnaces and workstations
 * without one. {@link #SPECS} and {@link #visible} are pure (which builds exist, which picture, who may see them);
 * {@link #page} fills one entry with this server's texts and values, from the same data as the web building guide.
 */
final class GuideBook {
    private GuideBook() {
    }

    /** List groups, in tab order. */
    enum Group {
        COMBOS, TOWERS, TRAPS, OTHER;

        /** The tab label: the names the dialog guide already uses, and one own key for furnaces and workstations. */
        String labelKey() {
            return switch (this) {
                case COMBOS -> "guide.combos.label";
                case TOWERS -> "guide.towers.label";
                case TRAPS -> "trap.title";
                case OTHER -> "guide.screen.group-other";
            };
        }

        /** The short label of the guide screen's tab (2.57.0): long names were cut on narrow tabs. */
        String tabKey() {
            return switch (this) {
                case COMBOS -> "guide.screen.tab-combos";
                case TOWERS -> "guide.screen.tab-towers";
                case TRAPS -> "guide.screen.tab-traps";
                case OTHER -> "guide.screen.tab-other";
            };
        }
    }

    enum Kind { COMBO, TOWER_PARTS, TOWER, TRAP, FURNACES, WORKSTATIONS, ANVILS }

    static final String COMBO_PERMISSION = "blockintegrations.combos", TOWER_PERMISSION = "blockintegrations.towers",
            FURNACE_PERMISSION = "blockintegrations.furnaces", WORKSTATION_PERMISSION = "blockintegrations.workstations";
    static final String TOWER_PARTS_PICTURE = "tutorial/tower-parts.gif";

    /** One entry: {@code picture} is a jar path from {@link GuidePictures#all()} or null; exactly one of the types is set for combos, towers and traps. */
    record Spec(String id, Group group, Kind kind, String permission, String picture, ComboType combo, TowerType tower,
                TrapStructure.Type trap) {
    }

    /** What decides whether a viewer sees an entry: permissions and the feature switches. */
    interface Access {
        boolean permitted(String permission);

        /** The switch and blocks.enabled ({@link BlockIntegrations#on}). */
        boolean on(Feature feature);

        /** The combo's own switch ({@link ComboManager#featureOn}). */
        boolean comboOn(ComboType type);
    }

    /** Every entry in list order. */
    static final List<Spec> SPECS = specs();

    private static List<Spec> specs() {
        List<Spec> specs = new ArrayList<>();
        for (ComboType type : ComboType.values())
            specs.add(new Spec("combo:" + type.configKey, Group.COMBOS, Kind.COMBO, COMBO_PERMISSION, picture(type), type, null, null));
        specs.add(new Spec("tower:parts", Group.TOWERS, Kind.TOWER_PARTS, TOWER_PERMISSION, TOWER_PARTS_PICTURE, null, null, null));
        for (TowerType type : TowerType.values())
            specs.add(new Spec("tower:" + type.configKey, Group.TOWERS, Kind.TOWER, TOWER_PERMISSION, picture(type), null, type, null));
        for (TrapStructure.Type type : new TrapStructure.Type[] {TrapStructure.Type.THROW, TrapStructure.Type.SPIKES,
                TrapStructure.Type.TAR, TrapStructure.Type.SLING})
            specs.add(new Spec("trap:" + type.name().toLowerCase(Locale.ROOT), Group.TRAPS, Kind.TRAP, TrapManager.PERMISSION,
                    picture(type), null, null, type));
        specs.add(new Spec("furnaces", Group.OTHER, Kind.FURNACES, FURNACE_PERMISSION, null, null, null, null));
        specs.add(new Spec("workstations", Group.OTHER, Kind.WORKSTATIONS, WORKSTATION_PERMISSION, null, null, null, null));
        specs.add(new Spec("anvils", Group.OTHER, Kind.ANVILS, AnvilManager.PERMISSION, null, null, null, null));
        return List.copyOf(specs);
    }

    /** The build picture of a combo (the float lift and the heal block share one). */
    static String picture(ComboType type) {
        return switch (type) {
            case SORTER -> "tutorial/sorter.gif";
            case VACUUM -> "tutorial/vacuum.gif";
            case LAUNCHER -> "tutorial/launcher.gif";
            case BOOSTER -> "tutorial/booster.gif";
            case FLOAT_LAUNCHER, HEAL -> "tutorial/float-lift-heal.gif";
            case HARVESTER -> "tutorial/harvester.gif";
            case WARP_PAD -> "tutorial/warp-pad.gif";
            case XP_COLLECTOR -> "tutorial/xp-collector.gif";
            case CHUNK_LOADER -> "tutorial/chunk-loader.gif";
            case XP_BURNER -> "tutorial/xp-burner.gif";
            case MEGA_TORCH -> "tutorial/mega-torch.gif";
            case ITEM_LIFT -> "tutorial/item-lift.gif";
            case MOB_GRIPPER -> "tutorial/mob-gripper.gif";
        };
    }

    /** The picture that shows a tower type (the towers come two or three per picture, numbered). */
    static String picture(TowerType type) {
        return switch (type) {
            case ZOMBIE_STARTER, PLAYER_STARTER -> "tutorial/towers-starter.gif";
            case ARCHER, CANNON -> "tutorial/towers-archer-cannon.gif";
            case FLAME, PIGLIN, DRAGON -> "tutorial/towers-flame-piglin-dragon.gif";
        };
    }

    /** The number a tower carries in its shared picture (the order of {@link GuidePictures#all()}). */
    static int pictureNumber(TowerType type) {
        return switch (type) {
            case ZOMBIE_STARTER, ARCHER, FLAME -> 1;
            case PLAYER_STARTER, CANNON, PIGLIN -> 2;
            case DRAGON -> 3;
        };
    }

    static String picture(TrapStructure.Type type) {
        return type == TrapStructure.Type.SLING ? "tutorial/sling-trap.gif" : "tutorial/traps.gif";
    }

    static boolean visible(Spec spec, Access access) {
        if (!access.permitted(spec.permission())) return false;
        return switch (spec.kind()) {
            case COMBO -> access.on(Feature.BLOCKS) && access.comboOn(spec.combo());
            case TOWER_PARTS, TOWER -> access.on(Feature.TOWERS);
            case TRAP -> access.on(Feature.TRAPS);
            case ANVILS -> access.on(Feature.ANVILS);
            case FURNACES -> access.on(Feature.FURNACES);
            case WORKSTATIONS -> access.on(Feature.BREWING) || access.on(Feature.CAMPFIRES);
        };
    }

    /** The entries this viewer may see, in list order. */
    static List<Spec> visible(Access access) {
        return SPECS.stream().filter(spec -> visible(spec, access)).toList();
    }

    /** The groups that have at least one entry, in tab order. */
    static List<Group> groups(List<Spec> entries) {
        List<Group> groups = new ArrayList<>();
        for (Group group : Group.values()) if (entries.stream().anyMatch(spec -> spec.group() == group)) groups.add(group);
        return groups;
    }

    // ------------------------------------------------------------------ content

    /** One line of a page; {@code heading} lines are drawn as section titles. */
    record Line(String text, boolean heading) {
        static Line text(String text) { return new Line(text, false); }
        static Line heading(String text) { return new Line(text, true); }
    }

    /** A filled entry: title, title colour (RGB), the picture or null, and the lines beside and below it. */
    record Page(String title, int color, String picture, List<Line> lines) {
    }

    /** The guide data of one viewer language, read once per opened guide (server thread). */
    record Data(String language, JsonObject combos, JsonObject towers, JsonObject furnaces) {
        static Data of(BlockIntegrations plugin, String language) {
            return new Data(language, plugin.comboManager().webGuide(language), plugin.towerManager().webGuide(language),
                    plugin.furnaceManager().webGuide(language));
        }
    }

    /** Which lines of {@code trap.guide} belong to a trap type (the list has eight lines in every language). */
    static int[] trapLines(TrapStructure.Type type) {
        return switch (type) {
            case THROW -> new int[] {0, 2, 3, 4, 5, 7};
            case SPIKES, TAR -> new int[] {0, 3, 4, 5, 6, 7};
            case SLING -> new int[] {1, 3, 4, 5, 7};
        };
    }

    static Page page(BlockIntegrations plugin, Data data, Spec spec) {
        Lang lang = plugin.lang();
        String language = data.language();
        List<Line> lines = new ArrayList<>();
        switch (spec.kind()) {
            case COMBO -> {
                JsonObject type = type(data.combos(), spec.combo().configKey);
                add(lines, string(type, "description"));
                add(lines, lang.plain(language, "web.ui.guide-build", "structure", string(type, "structure")));
                add(lines, plugin.comboManager().guideNote(language, spec.combo()));
                add(lines, lang.plain(language, "combo.guide.open"));
                upgrades(lines, lang, language, type == null ? null : type.getAsJsonArray("upgrades"));
                return new Page(lang.plain(language, spec.combo().nameKey()), rgb(spec.combo().color), spec.picture(), lines);
            }
            case TOWER_PARTS -> {
                for (String note : strings(data.towers(), "notes")) add(lines, note);
                return new Page(lang.plain(language, "guide.screen.tower-parts"), 0xE3B04B, spec.picture(), lines);
            }
            case TOWER -> {
                TowerType tower = spec.tower();
                JsonObject type = type(data.towers(), tower.configKey);
                add(lines, lang.plain(language, "guide.screen.picture-number", "number", pictureNumber(tower)));
                Object foundation = tower == TowerType.ARCHER ? lang.plain(language, "tower.any-copper") : TowerType.friendly(tower.foundation);
                // 2.57.0: "Build: ..." like the combos; the name is the page title and the upgrade note follows below.
                add(lines, lang.plain(language, "web.ui.guide-build", "structure", lang.plain(language, "guide.screen.tower-build",
                        "core", TowerType.friendly(tower.core), "pedestal", TowerType.friendly(tower.pedestal),
                        "foundation", foundation, "ring", TowerType.friendly(tower.ring))));
                add(lines, string(type, "style"));
                if (type != null)
                    add(lines, lang.plain(language, "web.ui.guide-base", "damage", string(type, "damage"), "range", string(type, "range"),
                            "ticks", string(type, "ticks")));
                if (tower.upgradeable) upgrades(lines, lang, language, type == null ? null : type.getAsJsonArray("upgrades"));
                else add(lines, lang.plain(language, "web.ui.guide-no-upgrades"));
                return new Page(lang.plain(language, tower.nameKey()), rgb(tower.color), spec.picture(), lines);
            }
            case TRAP -> {
                List<String> guide = lang.lines(language, "trap.guide").stream().map(WebJson::plain).toList();
                int[] picked = guide.size() == 8 ? trapLines(spec.trap()) : null;
                if (picked == null) guide.forEach(text -> add(lines, text));
                else for (int index : picked) add(lines, guide.get(index));
                return new Page(lang.plain(language, "trap.type." + spec.trap().name().toLowerCase(Locale.ROOT)), 0xE3B04B,
                        spec.picture(), lines);
            }
            case ANVILS -> {
                add(lines, lang.plain(language, "qol.workstation-click"));
                add(lines, lang.plain(language, "anvil.description"));
                return new Page(lang.plain(language, "switches.anvils"), 0xA0A0A0, null, lines);
            }
            case FURNACES -> {
                add(lines, lang.plain(language, "web.ui.guide-furnace-build"));
                for (String note : strings(data.furnaces(), "notes")) add(lines, note);
                JsonArray tables = data.furnaces() == null ? null : data.furnaces().getAsJsonArray("upgrades");
                upgrades(lines, lang, language, tables);
                return new Page(lang.plain(language, "guide.furnaces.label"), 0xE3B04B, null, lines);
            }
            default -> {
                for (var line : lang.lines(language, "workstation.guide")) add(lines, WebJson.plain(line));
                return new Page(lang.plain(language, "workstation.guide-title"), 0xE3B04B, null, lines);
            }
        }
    }

    /** One line per upgrade path: values from level 0 to the maximum and the XP cost of every level. */
    static void upgrades(List<Line> lines, Lang lang, String language, JsonArray tables) {
        if (tables == null || tables.isEmpty()) return;
        lines.add(Line.heading(lang.plain(language, "web.ui.guide-upgrades")));
        for (JsonElement element : tables) {
            JsonObject table = element.getAsJsonObject();
            JsonArray rows = table.getAsJsonArray("rows");
            if (rows == null || rows.isEmpty()) continue;
            List<String> costs = new ArrayList<>();
            for (JsonElement row : rows) {
                JsonObject level = row.getAsJsonObject();
                if (level.has("cost")) costs.add(level.get("cost").getAsString());
            }
            lines.add(Line.text(lang.plain(language, "guide.screen.upgrade", "name", string(table, "name"),
                    "from", string(rows.get(0).getAsJsonObject(), "value"),
                    "to", string(rows.get(rows.size() - 1).getAsJsonObject(), "value"),
                    "max", string(table, "max"), "costs", String.join(", ", costs))));
        }
    }

    private static void add(List<Line> lines, String text) {
        if (text != null && !text.isBlank()) lines.add(Line.text(text.strip()));
    }

    private static JsonObject type(JsonObject guide, String key) {
        if (guide == null || !guide.has("types")) return null;
        for (JsonElement element : guide.getAsJsonArray("types")) {
            JsonObject type = element.getAsJsonObject();
            if (key.equals(string(type, "type"))) return type;
        }
        return null;
    }

    private static String string(JsonObject json, String key) {
        return json == null || !json.has(key) || json.get(key).isJsonNull() ? "" : json.get(key).getAsString();
    }

    private static List<String> strings(JsonObject json, String key) {
        List<String> out = new ArrayList<>();
        if (json == null || !json.has(key)) return out;
        for (JsonElement element : json.getAsJsonArray(key)) out.add(element.getAsString());
        return out;
    }

    private static int rgb(net.kyori.adventure.text.format.TextColor color) {
        return color == null ? 0xF2F2F2 : color.value();
    }
}
