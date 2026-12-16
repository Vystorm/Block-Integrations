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
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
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
    static final String SCREEN_ID = "blockintegrations:guide";
    static final String MAP_ID = "picture";
    static final double MARGIN = 0.04, TEXT = 0.034, ROW = 0.062, ROW_GAP = 0.012;
    static final int PICTURE_COLUMNS = 3, PICTURE_ROWS = 2;
    static final int ACCENT = 0xE3B04B, TEXT_COLOUR = 0xF2F2F2, MUTED = 0x9AA3B2;

    /** Decoded pictures by jar path, shared by all viewers; a failed read is dropped so a later open tries again. */
    private static final Map<String, CompletableFuture<List<GuidePictures.Frame>>> PICTURES = new ConcurrentHashMap<>();

    private final BlockIntegrations plugin;
    private final API core;
    private final Lang lang;
    private final TaskGroup tasks;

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
    private final GuideTextureSource textures;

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
    static Legend legend(GuideLegend.Legend legend, Lang lang, String language) {
        if (legend == null) return null;
        List<LegendLine> lines = new ArrayList<>();
        for (GuideLegend.Row row : legend.rows()) {
            String note = row.note() == null ? null : lang.plain(language, row.note().textKey());
            if (row.label() != null) {
                String own = lang.plain(language, row.label().textKey());
                lines.add(new LegendLine(row.swatch(), row.icon(), row.count() + "× ", Component.text(own), own, true, note));
            } else {
                lines.add(new LegendLine(row.swatch(), row.icon(), row.count() + "× ",
                        Component.translatable(row.translationKey(), row.english()), row.english(), false, note));
            }
        }
        String title = legend.number() > 0 ? lang.plain(language, "guide.legend.title-number", "number", legend.number())
                : lang.plain(language, "guide.legend.title");
        return new Legend(title, List.copyOf(lines), lang.plain(language, "guide.legend.more"));
    }

    /** The built layout and the scroll state it found. */
    record Built(ScreenLayout layout, boolean moreBelow, boolean moreListBelow, boolean hasPicture) {
    }

    /** Per open screen. */
    private final class State {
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
            startPicture(state);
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
            stopPicture(state);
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
            stopPicture(state);
            startPicture(state);
        }
    }

    private void stopPicture(State state) {
        if (state.playback != null) state.playback.cancel();
        state.playback = null;
        state.shownPicture = null;
        if (state.model != null) {
            state.model.remove();
            MODELS.remove(state.model);
            state.model = null;
        }
    }

    /** Every live block display model, removed on shutdown. */
    private static final java.util.Set<GuideDisplays.Model> MODELS = ConcurrentHashMap.newKeySet();

    /** {@code guide.picture-style}: true for the experimental block display model. */
    boolean displaysStyle() {
        return "displays".equalsIgnoreCase(plugin.getConfig().getString("guide.picture-style", "map"));
    }

    private void startPicture(State state) {
        String picture = state.selected().picture();
        state.shownPicture = picture;
        if (picture == null || state.session == null) return;
        if (displaysStyle()) {
            // Core draws the screen (and knows whether the map shows) two ticks after opening
            ScreenSession session = state.session;
            tasks.entityLater(state.player, 4L, () -> {
                if (!session.isOpen() || state.session != session || !picture.equals(state.shownPicture) || state.playback != null) return;
                if (session.showsMap(MAP_ID)) {
                    try {
                        startModel(state);
                        return;
                    } catch (RuntimeException | LinkageError failure) {
                        Vystorm.vystorm_core._parsersDebuggerEtc.debugger.DebugMessages.high("[BlockIntegrations/Guide] Block display picture failed, using the map: " + failure);
                        stopPicture(state);
                        state.shownPicture = picture;
                    }
                }
                startMapPicture(state, picture);
            });
            return;
        }
        startMapPicture(state, picture);
    }

    /** The animated flat-colour picture on the map widget. */
    private void startMapPicture(State state, String picture) {
        pictures(picture).whenComplete((frames, failure) -> tasks.entity(state.player, () -> {
            if (failure != null) {
                Vystorm.vystorm_core._parsersDebuggerEtc.debugger.DebugMessages.high("[BlockIntegrations/Guide] Picture " + picture + " unreadable: " + failure);
                return;
            }
            if (state.session == null || !state.session.isOpen() || !picture.equals(state.shownPicture)) return;
            if (state.playback != null) state.playback.cancel();
            state.playback = play(state.player, state.session, frames);
        }));
    }

    /**
     * The experimental block display model: the map shows only its background (Core keeps the hole in the panel), the
     * blocks stand in front of it. Starts a few ticks after the screen opened, when Core has seated the player and the
     * eye no longer moves.
     */
    private void startModel(State state) {
        List<List<GuidePictures.Cell>> steps = GuideLegend.steps(state.selected());
        ScreenLayout layout = state.built.layout();
        ScreenWidget map = layout.widgets().stream().filter(w -> w.id().equals(MAP_ID)).findFirst().orElseThrow();
        double cx = map.u() + map.width() / 2 - layout.width() / 2, cy = layout.height() / 2 - (map.v() + map.height() / 2);
        byte[] blank = new byte[GuidePictures.WIDTH * GuidePictures.HEIGHT];
        java.util.Arrays.fill(blank, (byte) GuideColors.BACKGROUND);
        state.session.setMap(MAP_ID, blank);
        GuideDisplays.Model model = new GuideDisplays.Model(plugin.host(), state.player, GuideDisplays.plan(steps, cx, cy, map.width(), map.height()));
        state.model = model;
        MODELS.add(model);
        ScreenSession session = state.session;
        long[] due = {System.currentTimeMillis() + 150};
        BukkitTask[] task = {null};
        Player viewer = state.player;
        task[0] = tasks.timer(3L, 1L, () -> {
            if (!session.isOpen() || state.model != model) {
                removeModel(model);
                MODELS.remove(model);
                if (task[0] != null) task[0].cancel();
                return;
            }
            long now = System.currentTimeMillis();
            if (now < due[0]) return;
            due[0] = Long.MAX_VALUE; // set again by the step below (Folia: on the viewer's next tick)
            tasks.runFor(viewer, () -> {
                if (!session.isOpen() || state.model != model) return;
                model.next();
                due[0] = System.currentTimeMillis() + (model.finished() ? GuidePictures.HOLD_APART_MILLIS + GuidePictures.HOLD_TOGETHER_MILLIS : GuidePictures.STEP_MILLIS) - 25;
            });
        });
        state.playback = task[0];
    }

    /** Plays the frames on the map widget at their own pace, looping, until the session closes or the task is cancelled. */
    private BukkitTask play(Player viewer, ScreenSession session, List<GuidePictures.Frame> frames) {
        int[] index = {0};
        long[] due = {0};
        BukkitTask[] task = {null};
        task[0] = tasks.timer(1L, 1L, () -> {
            if (!session.isOpen()) {
                if (task[0] != null) task[0].cancel();
                return;
            }
            long now = System.currentTimeMillis();
            if (now < due[0]) return;
            GuidePictures.Frame frame = frames.get(index[0]);
            due[0] = now + frame.delayMillis() - 25; // the timer runs every tick; keep the GIF's pace
            index[0] = (index[0] + 1) % frames.size();
            // the map goes to the viewer from his own thread (Folia); on Paper at once
            tasks.runFor(viewer, () -> { if (session.isOpen()) session.setMap(MAP_ID, frame.pixels()); });
        });
        return task[0];
    }

    /** Removes a model's displays, each on its own thread (Folia); on Paper at once, as before. */
    private void removeModel(GuideDisplays.Model model) {
        if (!Places.folia()) { model.remove(); return; }
        for (org.bukkit.entity.BlockDisplay display : model.spawned())
            if (display.isValid()) tasks.runFor(display, () -> { if (display.isValid()) display.remove(); });
    }

    /**
     * The frames of a picture: drawn with real block textures when the server has them (2.52.1, {@link GuideTextureSource}),
     * otherwise (or when that fails) the flat-colour GIF from the jar.
     */
    CompletableFuture<List<GuidePictures.Frame>> pictures(String path) {
        if (textures == null) return flatPictures(path);
        return textures.frames(path)
                .thenCompose(textured -> textured != null ? CompletableFuture.completedFuture(textured) : flatPictures(path))
                .exceptionallyCompose(failure -> {
                    Vystorm.vystorm_core._parsersDebuggerEtc.debugger.DebugMessages.high("[BlockIntegrations/Guide] Textured picture " + path + " failed, flat colours: " + failure);
                    return flatPictures(path);
                });
    }

    /** The decoded frames of a picture in the jar (loaded once, off the server thread). */
    CompletableFuture<List<GuidePictures.Frame>> flatPictures(String path) {
        return PICTURES.computeIfAbsent(path, key -> {
            CompletableFuture<List<GuidePictures.Frame>> future = new CompletableFuture<>();
            tasks.async(() -> {
                try (InputStream in = plugin.host().getResource(key)) {
                    if (in == null) throw new java.io.FileNotFoundException(key);
                    future.complete(GuideGif.read(in));
                } catch (Exception failure) {
                    PICTURES.remove(key);
                    future.completeExceptionally(failure);
                }
            });
            return future;
        });
    }

    // ------------------------------------------------------------------ layout (pure)

    /**
     * The screen for a view of {@code viewWidth} x {@code viewHeight} panel units at UI scale {@code s}: header with
     * title and Close, a row of tabs, the list, the picture with the text beside and below it, and a footer with Back,
     * More options and the text scroll buttons. Text scrolls by whole lines of the page ({@code model.offset}).
     */
    static Built layout(double viewWidth, double viewHeight, double s, Model model) {
        double w = Math.max(1.4, Math.min(viewWidth * 0.92, 2.5 * s)), h = Math.max(0.9, viewHeight * 0.84);
        List<ScreenWidget> widgets = new ArrayList<>();
        Texts texts = model.texts();
        double closeW = 0.2 * s, head = 0.1 * s, foot = 0.1 * s;
        widgets.add(ScreenWidget.label("title", MARGIN, 0.02 * s, w - 2 * MARGIN - closeW - 0.02, 0.06 * s,
                Component.text(texts.title()).color(TextColor.color(TEXT_COLOUR)).decorate(TextDecoration.BOLD)).withAlign(ScreenWidget.Align.START));
        widgets.add(ScreenWidget.button("close", w - MARGIN - closeW, 0.02 * s, closeW, 0.06 * s, texts.close()).withTextHeight(0.034 * s));
        widgets.add(ScreenWidget.fill("line", 0, head, w, 0.004 * s, 0xFF343B47));

        // tabs
        double tabY = head + 0.02 * s, tabH = 0.065 * s;
        int tabCount = Math.max(1, model.tabs().size());
        double tabGap = 0.015 * s, tabW = Math.min(0.5 * s, (w - 2 * MARGIN - (tabCount - 1) * tabGap) / tabCount);
        for (int i = 0; i < model.tabs().size(); i++) {
            widgets.add(ScreenWidget.button("tab:" + i, MARGIN + i * (tabW + tabGap), tabY, tabW, tabH, model.tabs().get(i))
                    .withTextHeight(0.036 * s).withSelected(i == model.tab()));
        }

        double bodyTop = tabY + tabH + 0.025 * s, bodyBottom = h - foot - 0.02 * s, bodyH = bodyBottom - bodyTop;
        // list
        double listW = Math.min(0.56 * s, w * 0.3), rowH = ROW * s, step = rowH + ROW_GAP * s;
        int fit = Math.max(1, (int) Math.floor((bodyH + ROW_GAP * s) / step));
        List<String> entries = model.entries();
        boolean paged = entries.size() > fit;
        int rows = paged ? Math.max(1, fit - 1) : entries.size();
        int listOffset = Math.max(0, Math.min(model.listOffset(), Math.max(0, entries.size() - rows)));
        if (paged && model.entry() >= 0 && (model.entry() < listOffset || model.entry() >= listOffset + rows) && model.listOffset() == 0)
            listOffset = Math.max(0, Math.min(model.entry(), entries.size() - rows));
        for (int k = 0; k < rows && listOffset + k < entries.size(); k++) {
            int i = listOffset + k;
            widgets.add(ScreenWidget.button("entry:" + i, MARGIN, bodyTop + k * step, listW, rowH, entries.get(i))
                    .withTextHeight(0.032 * s).withAlign(ScreenWidget.Align.START).withSelected(i == model.entry()));
        }
        boolean moreListBelow = listOffset + rows < entries.size();
        if (paged) {
            double y = bodyTop + rows * step, half = (listW - 0.01) / 2;
            widgets.add(ScreenWidget.button("list-up", MARGIN, y, half, rowH, texts.up()).withEnabled(listOffset > 0).withTextHeight(0.032 * s));
            widgets.add(ScreenWidget.button("list-down", MARGIN + half + 0.01, y, half, rowH, texts.down()).withEnabled(moreListBelow).withTextHeight(0.032 * s));
        }

        // detail pane
        GuideBook.Page page = model.page();
        double x = MARGIN * 2 + listW, paneW = w - x - MARGIN;
        widgets.add(ScreenWidget.fill("pane", x - MARGIN / 2, bodyTop - 0.01 * s, paneW + MARGIN, bodyH + 0.02 * s, 0x60252A33));
        widgets.add(ScreenWidget.label("name", x, bodyTop, paneW, 0.055 * s,
                Component.text(page.title()).color(TextColor.color(page.color())).decorate(TextDecoration.BOLD)).withAlign(ScreenWidget.Align.START));
        double top = bodyTop + 0.07 * s, line = TEXT * s, lineStep = line * 1.2;
        double besideX = x, besideW = paneW, besideBottom = top;
        boolean picture = page.picture() != null;
        if (picture) {
            Legend legend = model.legend();
            double legendW = legend == null ? 0 : Math.min(LEGEND_WIDTH * s, paneW * 0.3), legendGap = legend == null ? 0 : MARGIN * 0.75;
            double pictureX = x + legendW + legendGap, room = paneW - legendW - legendGap;
            double pictureW = Math.min(room * (legend == null ? 0.58 : 0.62), (bodyBottom - top) * 384 / 254.0), pictureH = pictureW * 254 / 384.0;
            widgets.add(ScreenWidget.map(MAP_ID, pictureX, top, pictureW, pictureH, new ScreenWidget.MapGrid(PICTURE_COLUMNS, PICTURE_ROWS),
                    Component.text(texts.placeholder()).color(TextColor.color(MUTED))));
            if (legend != null) legend(widgets, legend, x, top, legendW, pictureH, s);
            besideX = pictureX + pictureW + MARGIN * 0.75;
            besideW = x + paneW - besideX;
            besideBottom = top + pictureH;
            if (besideW < MIN_BESIDE * s) {
                // no useful column beside the picture: the text starts below picture and legend
                besideW = 0;
                besideBottom = top;
                top = top + pictureH + 0.02 * s;
            }
        }
        // text: first the column beside the picture, then the full width below it
        List<GuideBook.Line> lines = page.lines();
        int offset = Math.max(0, Math.min(model.offset(), Math.max(0, lines.size() - 1)));
        double y = top;
        int k = 0, paragraph = offset;
        boolean cut = false;
        while (paragraph < lines.size() && !cut) {
            GuideBook.Line text = lines.get(paragraph);
            boolean beside = picture && y + line <= besideBottom;
            double lx = beside ? besideX : x, lw = beside ? besideW : paneW;
            List<String> wrapped = wrap(text.text(), lw, line);
            // a paragraph that does not fit beside the picture any more starts below it
            if (beside && y + wrapped.size() * lineStep > besideBottom + 0.001 && wrapped.size() > 1
                    && y + 2 * lineStep > besideBottom) {
                y = Math.max(y, besideBottom + 0.01 * s);
                continue;
            }
            for (int n = 0; n < wrapped.size(); n++) {
                String part = wrapped.get(n);
                boolean stillBeside = picture && y + line <= besideBottom;
                if (beside && !stillBeside) {
                    // rest of this paragraph below the picture, wrapped to the full width
                    List<String> rest = wrap(String.join(" ", wrapped.subList(n, wrapped.size())), paneW, line);
                    y = Math.max(y, besideBottom + 0.01 * s);
                    for (String below : rest) {
                        if (y + line > bodyBottom) { cut = true; break; }
                        widgets.add(textLabel("t" + k++, x, y, paneW, line, below, text.heading()));
                        y += lineStep;
                    }
                    break;
                }
                if (y + line > bodyBottom) { cut = true; break; }
                widgets.add(textLabel("t" + k++, lx, y, lw, line, part, text.heading()));
                y += lineStep;
            }
            if (!cut) {
                paragraph++;
                y += line * 0.35;
                if (picture && y > besideBottom - line && y < besideBottom + 0.01 * s) y = besideBottom + 0.01 * s;
            }
        }
        boolean moreBelow = paragraph < lines.size();

        // footer
        double bw = 0.34 * s, bh = 0.07 * s, by = h - foot + 0.01 * s;
        widgets.add(ScreenWidget.fill("line2", 0, h - foot - 0.01 * s, w, 0.004 * s, 0xFF343B47));
        widgets.add(ScreenWidget.button("back", MARGIN, by, bw, bh, texts.back()).withTextHeight(0.036 * s));
        widgets.add(ScreenWidget.button("more", MARGIN + bw + 0.02 * s, by, bw * 1.25, bh, texts.more()).withTextHeight(0.036 * s)
                .withFill(ScreenWidget.FILL_NONE).withHighlight(0xF03A4352));
        if (offset > 0 || moreBelow) {
            double sw = 0.26 * s;
            widgets.add(ScreenWidget.button("down", w - MARGIN - sw, by, sw, bh, texts.down()).withEnabled(moreBelow).withTextHeight(0.036 * s));
            widgets.add(ScreenWidget.button("up", w - MARGIN - 2 * sw - 0.02 * s, by, sw, bh, texts.up()).withEnabled(offset > 0).withTextHeight(0.036 * s));
        }
        return new Built(new ScreenLayout(w, h, widgets), moreBelow, moreListBelow, picture);
    }

    /** Legend column width (times the UI scale), its row height, and the narrowest text column kept beside the picture. */
    static final double LEGEND_WIDTH = 0.46, LEGEND_ROW = 0.056, LEGEND_TEXT = 0.028, LEGEND_TEXT_SMALL = 0.023, MIN_BESIDE = 0.3;

    /**
     * True when {@code text} fits a START-aligned label {@code width} wide at line height {@code line} without Core
     * shrinking it: Core keeps a side padding of min(0.02, 5 %) and fills at most 96 % of the rest.
     */
    static boolean fits(String text, double width, double line) {
        double room = (width - 2 * Math.min(0.02, width * 0.05)) * 0.96;
        return textWidth(text) * (1.0 / 40) * (line / 0.25 * 0.8) <= room;
    }

    /**
     * The legend left of the picture: heading, then per block a colour swatch (the picture's colour), the block as an
     * icon and "2× Name". Rows that do not fit into the picture's height give way to one "+N more" line.
     */
    static void legend(List<ScreenWidget> widgets, Legend legend, double x, double top, double width, double height, double s) {
        double rowH = LEGEND_ROW * s, line = LEGEND_TEXT * s, headH = 0.045 * s;
        widgets.add(ScreenWidget.label("legend-title", x, top, width, headH,
                Component.text(legend.title()).color(TextColor.color(ACCENT)).decorate(TextDecoration.BOLD))
                .withAlign(ScreenWidget.Align.START).withTextHeight(0.032 * s));
        double y = top + headH + 0.008 * s;
        int fit = Math.max(1, (int) Math.floor((top + height - y) / rowH));
        List<LegendLine> lines = legend.lines();
        int shown = lines.size() <= fit ? lines.size() : Math.max(0, fit - 1);
        double swatch = 0.026 * s, icon = 0.044 * s, gap = 0.008 * s;
        for (int i = 0; i < shown; i++) {
            LegendLine row = lines.get(i);
            double ry = y + i * rowH;
            widgets.add(ScreenWidget.fill("legend-swatch:" + i, x, ry + (rowH - swatch) / 2, swatch, swatch, 0xFF000000 | row.swatch()));
            widgets.add(ScreenWidget.icon("legend-icon:" + i, x + swatch + gap, ry + (rowH - icon) / 2, icon, icon, row.icon()));
            double tx = x + swatch + icon + 2 * gap, tw = x + width - tx;
            double small = LEGEND_TEXT_SMALL * s, half = rowH / 2;
            if (fits(row.estimate(), tw, line) || fits(row.estimate(), tw, small)) {
                double size = fits(row.estimate(), tw, line) ? line : small;
                widgets.add(ScreenWidget.label("legend:" + i, tx, ry, tw, rowH, row.text()).withAlign(ScreenWidget.Align.START).withTextHeight(size));
                continue;
            }
            // two smaller lines: the name (an own name wrapped at a word), then the rest of it and the note
            Component first, second;
            String rest = row.note() == null ? "" : "(" + row.note() + ")";
            if (row.plainName()) {
                List<String> parts = wrap(row.count() + row.nameEstimate(), (tw - 2 * Math.min(0.02, tw * 0.05)) * 0.96, small);
                String head = parts.getFirst();
                String tail = String.join(" ", parts.subList(1, parts.size()));
                first = Component.text(head.substring(0, Math.min(head.length(), row.count().length()))).color(TextColor.color(MUTED))
                        .append(Component.text(head.substring(Math.min(head.length(), row.count().length()))).color(TextColor.color(TEXT_COLOUR)));
                second = Component.text(tail).color(TextColor.color(TEXT_COLOUR));
                if (!rest.isEmpty()) second = tail.isEmpty() ? Component.text(rest).color(TextColor.color(MUTED))
                        : second.append(Component.text(" " + rest).color(TextColor.color(MUTED)));
            } else {
                first = Component.text(row.count()).color(TextColor.color(MUTED)).append(row.name().color(TextColor.color(TEXT_COLOUR)));
                second = Component.text(rest).color(TextColor.color(MUTED));
            }
            widgets.add(ScreenWidget.label("legend:" + i, tx, ry, tw, half, first).withAlign(ScreenWidget.Align.START).withTextHeight(small));
            if (!net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(second).isBlank())
                widgets.add(ScreenWidget.label("legend:" + i + ":2", tx, ry + half, tw, half, second).withAlign(ScreenWidget.Align.START).withTextHeight(small));
        }
        if (shown < lines.size()) {
            String more = legend.more().replace("{count}", Integer.toString(lines.size() - shown));
            widgets.add(ScreenWidget.label("legend-more", x, y + shown * rowH, width, rowH,
                    Component.text(more).color(TextColor.color(MUTED))).withAlign(ScreenWidget.Align.START).withTextHeight(line));
        }
    }

    private static ScreenWidget textLabel(String id, double x, double y, double width, double height, String text, boolean heading) {
        Component component = Component.text(text).color(TextColor.color(heading ? ACCENT : TEXT_COLOUR));
        if (heading) component = component.decorate(TextDecoration.BOLD);
        return ScreenWidget.label(id, x, y, width, height, component).withAlign(ScreenWidget.Align.START);
    }

    /** Word wrap by Core's text width estimate (the same numbers Core uses to shrink text that is too wide). */
    static List<String> wrap(String text, double width, double lineHeight) {
        double perPx = (1.0 / 40) * (lineHeight / 0.25 * 0.8);
        List<String> out = new ArrayList<>();
        for (String paragraph : text.split("\n", -1)) {
            if (paragraph.isBlank()) continue;
            StringBuilder current = new StringBuilder();
            for (String word : paragraph.strip().split(" +")) {
                String candidate = current.isEmpty() ? word : current + " " + word;
                if (textWidth(candidate) * perPx > width && !current.isEmpty()) {
                    out.add(current.toString());
                    current = new StringBuilder(word);
                } else {
                    current = new StringBuilder(candidate);
                }
            }
            if (!current.isEmpty()) out.add(current.toString());
        }
        if (out.isEmpty()) out.add("");
        return out;
    }

    /** Core's estimate of a text's width in font pixels ({@code ScreenRuntime.textWidth}, internal there). */
    static int textWidth(String text) {
        int px = 2;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if ("il!.,:;'|`".indexOf(ch) >= 0) px += 2;
            else if (ch == 'I' || ch == 't' || ch == ' ') px += 4;
            else if (ch == 'f' || ch == 'k' || ch == '(' || ch == ')') px += 5;
            else px += 6;
        }
        return px;
    }
}
