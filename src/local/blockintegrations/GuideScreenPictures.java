package local.blockintegrations;

import Vystorm.vystorm_core.screen.ScreenLayout;
import Vystorm.vystorm_core.screen.ScreenSession;
import Vystorm.vystorm_core.screen.ScreenWidget;
import java.io.InputStream;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

/** Pictures of {@link GuideScreen}: the animated map picture, flat pictures and the 3D model display of the selected build. Server thread only, except the GIF decoding. */
final class GuideScreenPictures {
    private final GuideScreen gs;

    GuideScreenPictures(GuideScreen gs) { this.gs = gs; }

    void stopPicture(GuideScreen.State state) {
        if (state.playback != null) state.playback.cancel();
        state.playback = null;
        state.shownPicture = null;
        if (state.model != null) {
            state.model.remove();
            GuideScreen.MODELS.remove(state.model);
            state.model = null;
        }
    }

    /** {@code guide.picture-style}: true for the experimental block display model. */
    boolean displaysStyle() {
        return "displays".equalsIgnoreCase(gs.plugin.getConfig().getString("guide.picture-style", "map"));
    }

    void startPicture(GuideScreen.State state) {
        String picture = state.selected().picture();
        state.shownPicture = picture;
        if (picture == null || state.session == null) return;
        if (gs.displaysStyle()) {
            // Core draws the screen (and knows whether the map shows) two ticks after opening
            ScreenSession session = state.session;
            gs.tasks.entityLater(state.player, 4L, () -> {
                if (!session.isOpen() || state.session != session || !picture.equals(state.shownPicture) || state.playback != null) return;
                if (session.showsMap(GuideScreen.MAP_ID)) {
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
    private void startMapPicture(GuideScreen.State state, String picture) {
        gs.pictures(picture).whenComplete((frames, failure) -> gs.tasks.entity(state.player, () -> {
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
    private void startModel(GuideScreen.State state) {
        List<List<GuidePictures.Cell>> steps = GuideLegend.steps(state.selected());
        ScreenLayout layout = state.built.layout();
        ScreenWidget map = layout.widgets().stream().filter(w -> w.id().equals(GuideScreen.MAP_ID)).findFirst().orElseThrow();
        double cx = map.u() + map.width() / 2 - layout.width() / 2, cy = layout.height() / 2 - (map.v() + map.height() / 2);
        byte[] blank = new byte[GuidePictures.WIDTH * GuidePictures.HEIGHT];
        java.util.Arrays.fill(blank, (byte) GuideColors.BACKGROUND);
        state.session.setMap(GuideScreen.MAP_ID, blank);
        GuideDisplays.Model model = new GuideDisplays.Model(gs.plugin.host(), state.player, GuideDisplays.plan(steps, cx, cy, map.width(), map.height()));
        state.model = model;
        GuideScreen.MODELS.add(model);
        ScreenSession session = state.session;
        long[] due = {System.currentTimeMillis() + 150};
        BukkitTask[] task = {null};
        Player viewer = state.player;
        task[0] = gs.tasks.timer(3L, 1L, () -> {
            if (!session.isOpen() || state.model != model) {
                removeModel(model);
                GuideScreen.MODELS.remove(model);
                if (task[0] != null) task[0].cancel();
                return;
            }
            long now = System.currentTimeMillis();
            if (now < due[0]) return;
            due[0] = Long.MAX_VALUE; // set again by the step below (Folia: on the viewer's next tick)
            gs.tasks.runFor(viewer, () -> {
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
        task[0] = gs.tasks.timer(1L, 1L, () -> {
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
            gs.tasks.runFor(viewer, () -> { if (session.isOpen()) session.setMap(GuideScreen.MAP_ID, frame.pixels()); });
        });
        return task[0];
    }

    /** Removes a model's displays, each on its own thread (Folia); on Paper at once, as before. */
    private void removeModel(GuideDisplays.Model model) {
        if (!Places.folia()) { model.remove(); return; }
        for (org.bukkit.entity.BlockDisplay display : model.spawned())
            if (display.isValid()) gs.tasks.runFor(display, () -> { if (display.isValid()) display.remove(); });
    }

    /**
     * The frames of a picture: drawn with real block textures when the server has them (2.52.1, {@link GuideTextureSource}),
     * otherwise (or when that fails) the flat-colour GIF from the jar.
     */
    CompletableFuture<List<GuidePictures.Frame>> pictures(String path) {
        if (gs.textures == null) return gs.flatPictures(path);
        return gs.textures.frames(path)
                .thenCompose(textured -> textured != null ? CompletableFuture.completedFuture(textured) : gs.flatPictures(path))
                .exceptionallyCompose(failure -> {
                    Vystorm.vystorm_core._parsersDebuggerEtc.debugger.DebugMessages.high("[BlockIntegrations/Guide] Textured picture " + path + " failed, flat colours: " + failure);
                    return gs.flatPictures(path);
                });
    }

    /** The decoded frames of a picture in the jar (loaded once, off the server thread). */
    CompletableFuture<List<GuidePictures.Frame>> flatPictures(String path) {
        return gs.PICTURES.computeIfAbsent(path, key -> {
            CompletableFuture<List<GuidePictures.Frame>> future = new CompletableFuture<>();
            gs.tasks.async(() -> {
                try (InputStream in = gs.plugin.host().getResource(key)) {
                    if (in == null) throw new java.io.FileNotFoundException(key);
                    future.complete(GuideGif.read(in));
                } catch (Exception failure) {
                    gs.PICTURES.remove(key);
                    future.completeExceptionally(failure);
                }
            });
            return future;
        });
    }
}
