package local.blockintegrations;

import Vystorm.vystorm_core.API;
import Vystorm.vystorm_core.lang.Lang;
import Vystorm.vystorm_core.schedule.TaskGroup;
import Vystorm.vystorm_core.screen.ScreenInput;
import Vystorm.vystorm_core.screen.ScreenLayout;
import Vystorm.vystorm_core.screen.ScreenProfile;
import Vystorm.vystorm_core.screen.ScreenSession;
import Vystorm.vystorm_core.screen.ScreenSpec;
import Vystorm.vystorm_core.screen.ScreenWidget;
import Vystorm.vystorm_core.screen.Screens;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

/**
 * The building guide as a Vystorm Screen (2.48.0): tabs for combos, towers, traps and the rest, the builds of the
 * chosen tab as a list on the left, and on the right the selected build's animated picture on 3 x 2 map tiles (the
 * {@code tutorial/*.gif} files Core's tutorial shows, read by {@link GuideGif}) beside its text, blocks and upgrade
 * costs. Uses only Core's public screen API ({@code api.gui().screens()}, {@code ScreenWidget.map},
 * {@code ScreenSession.setMap}), which every supported Core (0.65.0+) has. When no screen can open (no resource pack,
 * screens switched off, spectator, platforms without screens), Core runs the fallback: the plugin's dialog guide.
 * Server thread only, except the GIF decoding.
 */
final class GuideScreen {
    /** Internal part of this class, see {@link GuideScreenPictures}; made on first use (stateless, a second copy from a race does no harm). */
    private GuideScreenPictures picturePartsPart;
    GuideScreenPictures pictureParts() { GuideScreenPictures h = picturePartsPart; if (h == null) picturePartsPart = h = new GuideScreenPictures(this); return h; }
    static final String SCREEN_ID = "blockintegrations:guide";
    static final String MAP_ID = "picture";
    static final double MARGIN = 0.04, TEXT = 0.034, ROW = 0.062, ROW_GAP = 0.012;
    static final int PICTURE_COLUMNS = 3, PICTURE_ROWS = 2;
    static final int ACCENT = 0xE3B04B, TEXT_COLOUR = 0xF2F2F2, MUTED = 0x9AA3B2;

    /** Decoded pictures by jar path, shared by all viewers; a failed read is dropped so a later open tries again. */
    static final Map<String, CompletableFuture<List<GuidePictures.Frame>>> PICTURES = new ConcurrentHashMap<>();

    final BlockIntegrations plugin;
    private final API core;
    private final Lang lang;
    final TaskGroup tasks;

    GuideScreen(BlockIntegrations plugin, API core, Lang lang) {
        this.plugin = plugin;
        this.core = core;
        this.lang = lang;
        this.tasks = core.tasks().of(plugin.host(), "BlockIntegrations/Guide");
        GuideTextureSource source = null;
        try {
            source = new GuideTextureSource(plugin.getDataFolder().toPath(), core.data().files(), plugin.getLogger());
            source.start(plugin.getConfig());
        } catch (RuntimeException | LinkageError failure) {
            if (source != null) source.close();
            source = null;
            plugin.getLogger().warning("Guide pictures: block textures unavailable (" + failure + "); flat colours.");
        }
        this.textures = source;
    }

    /** Real block textures for the pictures (2.52.1), or null: the flat GIFs from the jar. */
    final GuideTextureSource textures;

    /** /bi reload: looks for the block textures again (config, Snapshot's zip, the opt-in download). */
    void reloadTextures() {
        if (textures != null) textures.start(plugin.getConfig());
    }

    void shutdown() {
        if (textures != null) textures.close();
        tasks.close();
        for (GuideDisplays.Model model : MODELS) {
            try { model.remove(); } catch (RuntimeException notThisThread) { /* Folia: the displays are not persistent */ }
        }
        MODELS.clear();
        PICTURES.clear();
    }

    /** Texts of the screen's own controls in the viewer's language. */
    record Texts(String title, String close, String back, String more, String up, String down, String placeholder) {
    }

    /** What the layout shows; pure data so that tests and the offline picture build the same screen. */
    record Model(Texts texts, List<String> tabs, int tab, List<String> entries, int entry, GuideBook.Page page, int offset,
                 int listOffset, Legend legend) {
        Model(Texts texts, List<String> tabs, int tab, List<String> entries, int entry, GuideBook.Page page, int offset, int listOffset) {
            this(texts, tabs, tab, entries, entry, page, offset, listOffset, null);
        }
    }

    /**
     * The legend left of the picture (2.52.0): a heading, one line per block type and the text for rows that do not
     * fit ({@code more} with {@code {count}}). Built from {@link GuideLegend} by {@link #legend}.
     */
    record Legend(String title, List<LegendLine> lines, String more) {
    }

    /**
     * One legend row: swatch colour (RGB, the picture's top face colour), the icon (a Material or ItemStack the client
     * draws from its own textures), the count ("2× "), the block name (vanilla names as translatable components with the
     * English fallback, own labels as plain text), the text Core's width estimate is taken from (English for vanilla
     * names), whether the name is plain text (then it may wrap onto a second line), and a note or null.
     */
    record LegendLine(int swatch, Object icon, String count, Component name, String nameEstimate, boolean plainName, String note) {
        /** The whole row on one line. */
        Component text() {
            Component text = Component.text(count).color(TextColor.color(MUTED)).append(name.color(TextColor.color(TEXT_COLOUR)));
            return note == null ? text : text.append(Component.text(" (" + note + ")").color(TextColor.color(MUTED)));
        }

        /** The width estimate text of {@link #text()}. */
        String estimate() {
            return count + nameEstimate + (note == null ? "" : " (" + note + ")");
        }

        LegendLine withIcon(Object other) {
            return new LegendLine(swatch, other, count, name, nameEstimate, plainName, note);
        }
    }

    /** Legend lines of a guide entry in a language; vanilla names stay translation keys the client resolves. */
    static Legend legend(GuideLegend.Legend legend, Lang lang, String language) { return GuideScreenLayout.legend(legend, lang, language); }

    /** The built layout and the scroll state it found. */
    record Built(ScreenLayout layout, boolean moreBelow, boolean moreListBelow, boolean hasPicture) {
    }

    /** Per open screen. */
    final class State {
        final Player player;
        final List<GuideBook.Spec> entries;
        final List<GuideBook.Group> groups;
        final GuideBook.Data data;
        final Texts texts;
        final Consumer<Player> more;
        int tab, offset, listOffset;
        final int[] chosen;
        ScreenSession session;
        BukkitTask playback;
        String shownPicture;
        Built built;
        /** The block display model (picture style "displays"), or null. */
        GuideDisplays.Model model;

        State(Player player, List<GuideBook.Spec> entries, GuideBook.Data data, Texts texts, Consumer<Player> more) {
            this.player = player;
            this.entries = entries;
            this.groups = GuideBook.groups(entries);
            this.data = data;
            this.texts = texts;
            this.more = more;
            this.chosen = new int[groups.size()];
        }

        List<GuideBook.Spec> inTab() {
            GuideBook.Group group = groups.get(tab);
            return entries.stream().filter(spec -> spec.group() == group).toList();
        }

        GuideBook.Spec selected() { return inTab().get(chosen[tab]); }
    }

    /**
     * Opens the guide at {@code focus} (an entry id or null). {@code fallback} runs when Core cannot show a screen;
     * {@code more} opens the dialog with the other options. False when nothing was opened here (no entry visible, or
     * the screen API failed): the caller shows the dialog itself.
     */
    boolean open(Player player, List<GuideBook.Spec> entries, String focus, Consumer<Player> fallback, Consumer<Player> more) {
        if (entries.isEmpty()) return false;
        String language = lang.language(player);
        State state = new State(player, entries, GuideBook.Data.of(plugin, language), texts(player), more);
        if (focus != null) focus(state, focus);
        Screens screens = core.gui().screens().of(plugin.host());
        ScreenSpec spec = ScreenSpec.builder(SCREEN_ID, build(player, state))
                .onInput((session, input) -> {
                    state.session = session;
                    handle(state, input);
                })
                .fallback(fallback)
                .build();
        if (!screens.open(player, spec).opened()) return true; // Core ran the fallback
        screens.session(player).ifPresent(session -> {
            state.session = session;
            pictureParts().startPicture(state);
        });
        return true;
    }

    private static void focus(State state, String id) {
        for (int g = 0; g < state.groups.size(); g++) {
            GuideBook.Group group = state.groups.get(g);
            List<GuideBook.Spec> inGroup = state.entries.stream().filter(spec -> spec.group() == group).toList();
            for (int i = 0; i < inGroup.size(); i++) {
                if (inGroup.get(i).id().equals(id)) {
                    state.tab = g;
                    state.chosen[g] = i;
                    return;
                }
            }
        }
    }

    private Texts texts(Player player) {
        return new Texts(lang.plain(player, "guide.screen.title"), lang.plain(player, "guide.screen.close"),
                lang.plain(player, "guide.screen.back"), lang.plain(player, "guide.screen.more"), lang.plain(player, "guide.screen.up"),
                lang.plain(player, "guide.screen.down"), lang.plain(player, "guide.screen.picture-pinned-only"));
    }

    private ScreenLayout build(Player player, State state) {
        ScreenProfile profile = core.gui().screens().of(plugin.host()).profile(player);
        List<String> tabs = state.groups.stream().map(group -> lang.plain(player, group.labelKey())).toList();
        List<GuideBook.Spec> inTab = state.inTab();
        List<String> names = new ArrayList<>();
        for (GuideBook.Spec spec : inTab) names.add(GuideBook.page(plugin, state.data, spec).title());
        GuideBook.Page page = GuideBook.page(plugin, state.data, state.selected());
        Legend legend = page.picture() == null ? null : legend(GuideLegend.of(state.selected()), lang, state.data.language());
        if (legend != null) legend = new Legend(legend.title(), legend.lines().stream()
                .map(line -> line.withIcon(GuideLegend.screenIcon(line.icon()))).toList(), legend.more());
        state.built = layout(profile.viewWidth(), profile.viewHeight(), profile.scale(),
                new Model(state.texts, tabs, state.tab, names, state.chosen[state.tab], page, state.offset, state.listOffset, legend));
        return state.built.layout();
    }

    private void handle(State state, ScreenInput input) {
        if (input instanceof ScreenInput.Closed) {
            pictureParts().stopPicture(state);
            return;
        }
        if (input instanceof ScreenInput.Scroll scroll) {
            if (scroll.delta() > 0 && state.built != null && state.built.moreBelow()) scrollText(state, 1);
            else if (scroll.delta() < 0 && state.offset > 0) scrollText(state, -1);
            return;
        }
        if (!(input instanceof ScreenInput.Click click) || click.widgetId() == null) return;
        String id = click.widgetId();
        Player player = state.player;
        if (id.equals("close")) state.session.close();
        else if (id.equals("back")) {
            state.session.close();
            core.gui().openDirectory(player, 0, Vystorm.vystorm_core._uiMethods.menu.MenuCategory.BUILDING.group());
        } else if (id.equals("more")) {
            state.session.close();
            state.more.accept(player);
        } else if (id.equals("up")) scrollText(state, -1);
        else if (id.equals("down")) scrollText(state, 1);
        else if (id.equals("list-up")) {
            state.listOffset = Math.max(0, state.listOffset - 1);
            relayout(state, false);
        } else if (id.equals("list-down")) {
            if (state.built != null && state.built.moreListBelow()) state.listOffset++;
            relayout(state, false);
        } else if (id.startsWith("tab:")) {
            int tab = index(id);
            if (tab < 0 || tab >= state.groups.size() || tab == state.tab) return;
            state.tab = tab;
            state.offset = 0;
            state.listOffset = 0;
            relayout(state, true);
        } else if (id.startsWith("entry:")) {
            int entry = index(id);
            if (entry < 0 || entry >= state.inTab().size() || entry == state.chosen[state.tab]) return;
            state.chosen[state.tab] = entry;
            state.offset = 0;
            relayout(state, true);
        }
    }

    private void scrollText(State state, int by) {
        state.offset = Math.max(0, state.offset + by);
        relayout(state, false);
    }

    private static int index(String id) {
        try {
            return Integer.parseInt(id.substring(id.indexOf(':') + 1));
        } catch (NumberFormatException bad) {
            return -1;
        }
    }

    /** Draws the screen again; {@code pictureMayChange} restarts the animation when another picture is selected. */
    private void relayout(State state, boolean pictureMayChange) {
        if (state.session == null || !state.session.isOpen()) return;
        if (!state.player.isOnline() || !plugin.mayOpenGuide(state.player)) {
            state.session.close();
            return;
        }
        state.session.setLayout(build(state.player, state));
        String picture = state.selected().picture();
        if (pictureMayChange && !java.util.Objects.equals(picture, state.shownPicture)) {
            pictureParts().stopPicture(state);
            pictureParts().startPicture(state);
        }
    }

    /** Every live block display model, removed on shutdown. */
    static final java.util.Set<GuideDisplays.Model> MODELS = ConcurrentHashMap.newKeySet();

    boolean displaysStyle() { return pictureParts().displaysStyle(); }

    CompletableFuture<List<GuidePictures.Frame>> pictures(String path) { return pictureParts().pictures(path); }

    CompletableFuture<List<GuidePictures.Frame>> flatPictures(String path) { return pictureParts().flatPictures(path); }

    // ------------------------------------------------------------------ layout (pure)

    /**
     * The screen for a view of {@code viewWidth} x {@code viewHeight} panel units at UI scale {@code s}: header with
     * title and Close, a row of tabs, the list, the picture with the text beside and below it, and a footer with Back,
     * More options and the text scroll buttons. Text scrolls by whole lines of the page ({@code model.offset}).
     */
    static Built layout(double viewWidth, double viewHeight, double s, Model model) { return GuideScreenLayout.layout(viewWidth, viewHeight, s, model); }

    /**
     * True when {@code text} fits a START-aligned label {@code width} wide at line height {@code line} without Core
     * shrinking it: Core keeps a side padding of min(0.02, 5 %) and fills at most 96 % of the rest.
     */
    static boolean fits(String text, double width, double line) { return GuideScreenLayout.fits(text, width, line); }

    /**
     * The legend left of the picture: heading, then per block a colour swatch (the picture's colour), the block as an
     * icon and "2× Name". Rows that do not fit into the picture's height give way to one "+N more" line.
     */
    static void legend(List<ScreenWidget> widgets, Legend legend, double x, double top, double width, double height, double s) { GuideScreenLayout.legend(widgets, legend, x, top, width, height, s); }

    /** Word wrap by Core's text width estimate (the same numbers Core uses to shrink text that is too wide). */
    static List<String> wrap(String text, double width, double lineHeight) { return GuideScreenLayout.wrap(text, width, lineHeight); }

    /** Core's estimate of a text's width in font pixels ({@code ScreenRuntime.textWidth}, internal there). */
    static int textWidth(String text) { return GuideScreenLayout.textWidth(text); }
}
