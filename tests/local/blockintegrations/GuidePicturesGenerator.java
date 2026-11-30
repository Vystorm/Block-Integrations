package local.blockintegrations;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Writes the tutorial GIFs ({@code ./gradlew guidePictures}): {@code <project dir>/tutorial/*.gif} from
 * {@link GuidePictures}. Optional second argument: a folder for PNG copies of every frame (for looking at them).
 * Not part of the plugin jar.
 */
public final class GuidePicturesGenerator {
    private GuidePicturesGenerator() {
    }

    public static void main(String[] args) throws IOException {
        Path root = Path.of(args.length > 0 ? args[0] : ".");
        Path previews = args.length > 1 ? Path.of(args[1]) : null;
        long total = 0;
        List<GuidePictures.Picture> pictures = new java.util.ArrayList<>(GuidePictures.all());
        pictures.addAll(GuideKey.all());
        for (GuidePictures.Picture picture : pictures) {
            List<GuidePictures.Frame> frames = GuidePicturesTest.framesOf(picture);
            byte[] gif = GifWriter.write(frames, GuidePictures.WIDTH, GuidePictures.HEIGHT);
            Path file = root.resolve(picture.file());
            Files.createDirectories(file.getParent());
            Files.write(file, gif);
            total += gif.length;
            System.out.printf("%-40s %3d frames %7d bytes%n", picture.file(), frames.size(), gif.length);
            if (previews != null) {
                Files.createDirectories(previews);
                String base = (picture.file().startsWith("tutorial/key/") ? "key-" : "") + file.getFileName().toString().replace(".gif", "");
                for (int i = 0; i < frames.size(); i++)
                    javax.imageio.ImageIO.write(image(frames.get(i).pixels()), "png", previews.resolve(base + "-" + i + ".png").toFile());
            }
        }
        System.out.printf("total %d bytes%n", total);
    }

    /** RGB image of map colour bytes. */
    static BufferedImage image(byte[] pixels) {
        BufferedImage image = new BufferedImage(GuidePictures.WIDTH, GuidePictures.HEIGHT, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < GuidePictures.HEIGHT; y++) for (int x = 0; x < GuidePictures.WIDTH; x++)
            image.setRGB(x, y, GuideColors.rgb(pixels[y * GuidePictures.WIDTH + x] & 0xFF));
        return image;
    }
}
