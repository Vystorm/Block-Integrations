package local.blockintegrations;

import java.io.ByteArrayOutputStream;
import java.util.Arrays;
import java.util.List;
import java.util.TreeSet;

/**
 * Small deterministic GIF89a encoder for the guide pictures (test scope, used by the generator and the byte-for-byte
 * test): one global colour table of exactly the map colours used (ascending), an endless loop, every frame after the
 * first only as the rectangle that changed (disposal "do not dispose"), plain LZW. No timestamps, comments or other
 * variable data, so the same frames always give the same bytes.
 */
final class GifWriter {
    private GifWriter() {
    }

    static byte[] write(List<GuidePictures.Frame> frames, int width, int height) {
        TreeSet<Integer> used = new TreeSet<>();
        for (GuidePictures.Frame frame : frames) for (byte b : frame.pixels()) used.add(b & 0xFF);
        int[] mapColours = used.stream().mapToInt(Integer::intValue).toArray();
        int[] index = new int[256];
        Arrays.fill(index, -1);
        for (int i = 0; i < mapColours.length; i++) index[mapColours[i]] = i;
        int tableBits = 1;
        while ((1 << tableBits) < mapColours.length) tableBits++;

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes("GIF89a".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        short16(out, width);
        short16(out, height);
        out.write(0x80 | 0x70 | (tableBits - 1));
        out.write(0);
        out.write(0);
        for (int i = 0; i < (1 << tableBits); i++) {
            int rgb = i < mapColours.length ? GuideColors.rgb(mapColours[i]) : 0;
            out.write(rgb >> 16 & 0xFF);
            out.write(rgb >> 8 & 0xFF);
            out.write(rgb & 0xFF);
        }
        out.writeBytes(new byte[] {0x21, (byte) 0xFF, 0x0B});
        out.writeBytes("NETSCAPE2.0".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        out.writeBytes(new byte[] {0x03, 0x01, 0x00, 0x00, 0x00});

        byte[] previous = null;
        for (GuidePictures.Frame frame : frames) {
            byte[] pixels = frame.pixels();
            int x0 = 0, y0 = 0, x1 = width - 1, y1 = height - 1;
            if (previous != null) {
                x0 = width;
                y0 = height;
                x1 = -1;
                y1 = -1;
                for (int y = 0; y < height; y++) for (int x = 0; x < width; x++) {
                    if (pixels[y * width + x] == previous[y * width + x]) continue;
                    x0 = Math.min(x0, x);
                    x1 = Math.max(x1, x);
                    y0 = Math.min(y0, y);
                    y1 = Math.max(y1, y);
                }
                if (x1 < 0) {
                    x0 = 0;
                    y0 = 0;
                    x1 = 0;
                    y1 = 0;
                }
            }
            int delay = Math.max(5, Math.round(frame.delayMillis() / 10f));
            out.writeBytes(new byte[] {0x21, (byte) 0xF9, 0x04, 0x04});
            short16(out, delay);
            out.write(0);
            out.write(0);
            out.write(0x2C);
            short16(out, x0);
            short16(out, y0);
            short16(out, x1 - x0 + 1);
            short16(out, y1 - y0 + 1);
            out.write(0);
            int[] rect = new int[(x1 - x0 + 1) * (y1 - y0 + 1)];
            int k = 0;
            for (int y = y0; y <= y1; y++) for (int x = x0; x <= x1; x++) rect[k++] = index[pixels[y * width + x] & 0xFF];
            int minCodeSize = Math.max(2, tableBits);
            out.write(minCodeSize);
            byte[] data = lzw(rect, minCodeSize);
            for (int at = 0; at < data.length; at += 255) {
                int n = Math.min(255, data.length - at);
                out.write(n);
                out.write(data, at, n);
            }
            out.write(0);
            previous = pixels;
        }
        out.write(0x3B);
        return out.toByteArray();
    }

    private static void short16(ByteArrayOutputStream out, int value) {
        out.write(value & 0xFF);
        out.write(value >> 8 & 0xFF);
    }

    /** GIF LZW: codes grow from minCodeSize + 1 to 12 bits; a clear code when the table is full. */
    static byte[] lzw(int[] pixels, int minCodeSize) {
        Bits bits = new Bits();
        int clear = 1 << minCodeSize, end = clear + 1;
        int[] table = new int[4096 * 256];
        int next = clear + 2, size = minCodeSize + 1;
        bits.put(clear, size);
        int prefix = pixels[0];
        for (int i = 1; i < pixels.length; i++) {
            int c = pixels[i], key = prefix << 8 | c, found = table[key];
            if (found != 0) {
                prefix = found - 1;
                continue;
            }
            bits.put(prefix, size);
            if (next > (1 << size) - 1 && size < 12) size++;
            if (next < 4096) {
                table[key] = next + 1;
                next++;
            } else {
                bits.put(clear, size);
                Arrays.fill(table, 0);
                next = clear + 2;
                size = minCodeSize + 1;
            }
            prefix = c;
        }
        bits.put(prefix, size);
        if (next > (1 << size) - 1 && size < 12) size++;
        bits.put(end, size);
        return bits.bytes();
    }

    private static final class Bits {
        private final ByteArrayOutputStream out = new ByteArrayOutputStream();
        private int buffer, count;

        void put(int code, int size) {
            buffer |= code << count;
            count += size;
            while (count >= 8) {
                out.write(buffer & 0xFF);
                buffer >>>= 8;
                count -= 8;
            }
        }

        byte[] bytes() {
            if (count > 0) out.write(buffer & 0xFF);
            return out.toByteArray();
        }
    }
}
