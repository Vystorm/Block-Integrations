package local.blockintegrations;

import Vystorm.vystorm_core._coreMethods.dataStorage.AtomicFilesInterface;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Logger;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

/**
 * Where the textured guide pictures (2.52.1) get their block textures, and the rendered frames on disk.
 *
 * <p>Textures, first found wins: {@code plugins/BlockIntegrations/textures.zip} (the admin's own, or the one this plugin
 * downloaded), then Vystorm Snapshot's texture zip ({@code plugins/VystormSnapshot/} + its
 * {@code rendering.resource-pack}, read only), so a server that already opted in for Snapshot does not opt in twice.
 * With neither, and only when {@code guide.vanilla-textures.download} and {@code accept-download} are both true, the
 * plugin downloads them from Mojang ({@link GuideVanillaTextures}). Without textures the guide keeps its flat-colour
 * pictures from the jar.
 *
 * <p>Rendered frames are kept in {@code cache/guide-pictures/<texture zip SHA-1>/}, so each picture is drawn once per
 * texture set. All file work and drawing runs on one low-priority thread of its own, never on the server thread.
 */
final class GuideTextureSource implements AutoCloseable {
    /** Raise when the drawing changes: old cached frames are then drawn again. */
    static final int RENDER_VERSION = 1;
    private static final int MAGIC = 0x42494750; // "BIGP"

    private final Path folder;
    private final Path plugins;
    private final AtomicFilesInterface files;
    private final Logger logger;
    private final ExecutorService worker;
    private final GuideVanillaTextures vanilla;
    private final AtomicInteger generation = new AtomicInteger();
    private final Map<String, CompletableFuture<List<GuidePictures.Frame>>> rendered = new ConcurrentHashMap<>();
    private volatile GuideTextures textures;
    private volatile Path source;

    GuideTextureSource(Path folder, AtomicFilesInterface files, Logger logger) {
        this.folder = folder;
        this.plugins = folder.getParent();
        this.files = files;
        this.logger = logger;
        this.worker = Executors.newSingleThreadExecutor(r -> {
            Thread thread = new Thread(r, "blockintegrations-guide-pictures");
            thread.setDaemon(true);
            thread.setPriority(Thread.MIN_PRIORITY);
            return thread;
        });
        this.vanilla = new GuideVanillaTextures(folder.resolve("cache"), files, logger);
    }

    /** The loaded textures, or null (flat pictures). */
    GuideTextures textures() {
        return textures;
    }

    /** The zip the textures came from, or null. */
    Path source() {
        return source;
    }

    /** Server thread, at start and on /bi reload: finds the textures (or starts the opt-in download) and loads them. */
    void start(FileConfiguration config) {
        int run = generation.incrementAndGet();
        textures = null;
        source = null;
        rendered.clear();
        if (!config.getBoolean("guide.textures", true)) {
            logger.info("Guide pictures: block textures switched off (guide.textures: false); flat colours.");
            return;
        }
        Path own = folder.resolve("textures.zip");
        Path snapshot = snapshotPack();
        boolean ownThere = Files.isRegularFile(own), snapshotThere = snapshot != null && Files.isRegularFile(snapshot);
        if (ownThere) load(own, run);
        else if (snapshotThere) load(snapshot, run);
        boolean download = config.getBoolean("guide.vanilla-textures.download", false);
        boolean accepted = config.getBoolean("guide.vanilla-textures.accept-download", false);
        if (!snapshotThere || ownThere) {
            // only our own zip is ever (re)written; with Snapshot's zip in use nothing is downloaded
            var settings = new GuideVanillaTextures.Settings(download, accepted, config.getString("guide.vanilla-textures.version", GuideVanillaTextures.AUTO),
                    GuideVanillaTextures.minecraftVersion(Bukkit.getBukkitVersion()), own);
            vanilla.start(settings, () -> load(own, run));
        }
        if (!ownThere && !snapshotThere) {
            if (download && accepted) logger.info("Guide pictures: no block textures yet; downloading them from Mojang (guide.vanilla-textures). Flat colours until then.");
            else logger.info("Guide pictures: no block textures, the pictures use flat colours. Put a textures.zip into " + folder
                    + " (or install Vystorm Snapshot with its textures), or set guide.vanilla-textures.download and"
                    + " guide.vanilla-textures.accept-download to true to let the plugin download them from Mojang.");
        }
    }

    /** Vystorm Snapshot's texture zip, or null when Snapshot is not installed. */
    Path snapshotPack() {
        Path data = plugins.resolve("VystormSnapshot");
        if (!Files.isDirectory(data)) return null;
        String name = "textures.zip";
        Path config = data.resolve("config.yml");
        if (Files.isRegularFile(config)) {
            try {
                String set = YamlConfiguration.loadConfiguration(config.toFile()).getString("rendering.resource-pack", name);
                if (set != null && !set.isBlank()) name = set;
            } catch (RuntimeException unreadable) {
                // keep the default name
            }
        }
        Path pack = data.resolve(name).normalize();
        return pack.startsWith(data) ? pack : null;
    }

    private void load(Path zip, int run) {
        worker.execute(() -> {
            if (run != generation.get()) return;
            try {
                GuideTextures loaded = GuideTextures.load(zip, materials(), sha1(zip));
                if (run != generation.get()) return;
                rendered.clear();
                textures = loaded.size() == 0 ? null : loaded;
                source = textures == null ? null : zip;
                logger.info("Guide pictures: " + loaded.size() + " of " + materials().size() + " blocks get real textures from " + zip
                        + (loaded.size() == 0 ? " (none found: flat colours stay)." : "; the rest keep flat colours."));
            } catch (IOException | RuntimeException failure) {
                logger.warning("Guide pictures: " + zip + " could not be read (" + failure + "); flat colours stay.");
            }
        });
    }

    /** Every block the pictures draw. */
    static Set<Material> materials() {
        Set<Material> all = new LinkedHashSet<>();
        for (GuidePictures.Picture picture : GuidePictures.all())
            for (GuidePictures.Item item : picture.items())
                for (GuidePictures.Cell cell : item.all()) all.add(cell.material());
        return all;
    }

    /**
     * The textured frames of a picture (by its jar path), from the disk cache or drawn now; completes with null when
     * there are no textures or no such picture (the caller then plays the flat GIF).
     */
    CompletableFuture<List<GuidePictures.Frame>> frames(String file) {
        GuideTextures set = textures;
        if (set == null) return CompletableFuture.completedFuture(null);
        GuidePictures.Picture picture = GuidePictures.all().stream().filter(p -> p.file().equals(file)).findFirst().orElse(null);
        if (picture == null) return CompletableFuture.completedFuture(null);
        return rendered.computeIfAbsent(set.hash() + "/" + file, key -> {
            CompletableFuture<List<GuidePictures.Frame>> future = new CompletableFuture<>();
            try {
                worker.execute(() -> {
                    try {
                        future.complete(cachedOrDrawn(set, picture));
                    } catch (RuntimeException failure) {
                        rendered.remove(key);
                        future.completeExceptionally(failure);
                    }
                });
            } catch (java.util.concurrent.RejectedExecutionException stopped) {
                rendered.remove(key);
                future.complete(null);
            }
            return future;
        });
    }

    /** Cache file of a picture: per texture set, picture data and drawing version. */
    Path cacheFile(GuideTextures set, GuidePictures.Picture picture) {
        String name = picture.file().substring(picture.file().lastIndexOf('/') + 1).replaceAll("[^0-9A-Za-z._-]", "_");
        String key = Integer.toHexString((picture.toString() + "|" + RENDER_VERSION).hashCode());
        String dir = set.hash() == null ? "unknown" : set.hash().substring(0, Math.min(16, set.hash().length()));
        return folder.resolve("cache").resolve("guide-pictures").resolve(dir).resolve(name + "-" + key + ".bin");
    }

    private List<GuidePictures.Frame> cachedOrDrawn(GuideTextures set, GuidePictures.Picture picture) {
        Path file = cacheFile(set, picture);
        if (Files.isRegularFile(file)) {
            try {
                return read(Files.readAllBytes(file));
            } catch (IOException | RuntimeException broken) {
                logger.warning("Guide pictures: cached " + file.getFileName() + " unreadable (" + broken.getMessage() + "); drawing it again.");
            }
        }
        long started = System.nanoTime();
        List<GuidePictures.Frame> frames = GuidePictures.frames(picture, set);
        try {
            Files.createDirectories(file.getParent());
            files.write(file, write(frames));
        } catch (IOException | RuntimeException failure) {
            logger.warning("Guide pictures: could not cache " + file + " (" + failure.getMessage() + ").");
        }
        logger.fine("Guide pictures: drew " + picture.file() + " (" + frames.size() + " frames) in " + (System.nanoTime() - started) / 1_000_000 + " ms");
        return frames;
    }

    static byte[] write(List<GuidePictures.Frame> frames) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(new GZIPOutputStream(bytes))) {
            out.writeInt(MAGIC);
            out.writeInt(RENDER_VERSION);
            out.writeInt(frames.size());
            for (GuidePictures.Frame frame : frames) {
                out.writeInt(frame.delayMillis());
                out.writeInt(frame.pixels().length);
                out.write(frame.pixels());
            }
        }
        return bytes.toByteArray();
    }

    static List<GuidePictures.Frame> read(byte[] data) throws IOException {
        try (DataInputStream in = new DataInputStream(new GZIPInputStream(new ByteArrayInputStream(data)))) {
            if (in.readInt() != MAGIC || in.readInt() != RENDER_VERSION) throw new IOException("not a picture cache of this version");
            int count = in.readInt();
            if (count <= 0 || count > 1000) throw new IOException("bad frame count " + count);
            List<GuidePictures.Frame> frames = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                int delay = in.readInt(), length = in.readInt();
                if (length != GuidePictures.WIDTH * GuidePictures.HEIGHT) throw new IOException("bad frame size " + length);
                byte[] pixels = new byte[length];
                in.readFully(pixels);
                frames.add(new GuidePictures.Frame(pixels, delay));
            }
            return List.copyOf(frames);
        }
    }

    static String sha1(Path file) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            MessageDigest digest = MessageDigest.getInstance("SHA-1");
            byte[] buffer = new byte[64 * 1024];
            for (int read; (read = in.read(buffer)) >= 0; ) digest.update(buffer, 0, read);
            return HexFormat.of().formatHex(digest.digest());
        } catch (java.security.NoSuchAlgorithmException missing) {
            throw new IllegalStateException(missing);
        }
    }

    @Override
    public void close() {
        generation.incrementAndGet();
        vanilla.close();
        worker.shutdownNow();
        rendered.clear();
    }
}
