package local.blockintegrations;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Reads the build pictures of the jar ({@code tutorial/*.gif}, written by the test-scoped {@code GifWriter} from
 * {@link GuidePictures}) back into map colour bytes for a screen map widget (2.48.0). The GIFs use only exact map
 * palette colours, so every pixel maps back to its byte without any matching or dithering; a colour that is not in the
 * palette (a hand-edited file) takes the nearest one. Frames after the first are rectangles drawn over the previous
 * frame ("do not dispose"), exactly as the writer stores them. Pure Java, any thread.
 */
final class GuideGif {
    /** Upper bound of frames read from one file; the shipped pictures have far fewer. */
    static final int MAX_FRAMES = 400;

    private GuideGif() {
    }

    /** All frames of a GIF as full canvases of map colour bytes ({@link GuidePictures.Frame}, delay in ms). */
    static List<GuidePictures.Frame> read(InputStream in) throws IOException {
        return read(in.readAllBytes());
    }

    static List<GuidePictures.Frame> read(byte[] data) throws IOException {
        Reader r = new Reader(data);
        String signature = r.ascii(6);
        if (!signature.equals("GIF89a") && !signature.equals("GIF87a")) throw new IOException("not a GIF");
        int width = r.u16(), height = r.u16(), flags = r.u8();
        r.u8(); // background colour index
        r.u8(); // pixel aspect
        if (width <= 0 || height <= 0 || width > 4096 || height > 4096) throw new IOException("bad GIF size " + width + "x" + height);
        byte[] global = (flags & 0x80) != 0 ? palette(r, 2 << (flags & 7)) : null;
        byte[] canvas = new byte[width * height];
        Arrays.fill(canvas, (byte) GuideColors.BACKGROUND);
        List<GuidePictures.Frame> frames = new ArrayList<>();
        int delay = 100, transparent = -1;
        while (r.more()) {
            int block = r.u8();
            if (block == 0x3B) break; // trailer
            if (block == 0x21) {
                int label = r.u8();
                if (label == 0xF9) {
                    int size = r.u8();
                    int packed = r.u8();
                    delay = r.u16() * 10;
                    int index = r.u8();
                    transparent = (packed & 1) != 0 ? index : -1;
                    r.skip(size - 4);
                    r.subBlocks();
                } else {
                    r.subBlocks();
                }
                continue;
            }
            if (block != 0x2C) throw new IOException("bad GIF block " + block);
            int x0 = r.u16(), y0 = r.u16(), w = r.u16(), h = r.u16(), local = r.u8();
            byte[] table = (local & 0x80) != 0 ? palette(r, 2 << (local & 7)) : global;
            if (table == null) throw new IOException("GIF frame without colour table");
            boolean interlaced = (local & 0x40) != 0;
            int minCode = r.u8();
            byte[] indices = lzw(r.subBlocksData(), minCode, w * h);
            for (int i = 0; i < w * h; i++) {
                int row = interlaced ? interlacedRow(i / w, h) : i / w, col = i % w;
                int x = x0 + col, y = y0 + row, index = indices[i] & 0xFF;
                if (index == transparent || x >= width || y >= height || index >= table.length) continue;
                canvas[y * width + x] = table[index];
            }
            frames.add(new GuidePictures.Frame(canvas.clone(), Math.max(20, delay)));
            if (frames.size() >= MAX_FRAMES) break;
            transparent = -1;
        }
        if (frames.isEmpty()) throw new IOException("no frames");
        return List.copyOf(frames);
    }

    /** The colour table as map colour bytes. */
    private static byte[] palette(Reader r, int size) throws IOException {
        byte[] out = new byte[size];
        for (int i = 0; i < size; i++) out[i] = (byte) mapColour(r.u8() << 16 | r.u8() << 8 | r.u8());
        return out;
    }

    private static final int[] BY_RGB_KEYS, BY_RGB_VALUES;

    static {
        int count = GuideColors.BASE_RGB.length * 4 - 4;
        int[] keys = new int[count], values = new int[count];
        int n = 0;
        for (int colour = 4; colour < GuideColors.BASE_RGB.length * 4; colour++) {
            keys[n] = GuideColors.rgb(colour);
            values[n++] = colour;
        }
        BY_RGB_KEYS = keys;
        BY_RGB_VALUES = values;
    }

    /** The map colour byte (as int) whose palette RGB is {@code rgb}, else the nearest one. */
    static int mapColour(int rgb) {
        int best = GuideColors.BACKGROUND;
        long bestDistance = Long.MAX_VALUE;
        for (int i = 0; i < BY_RGB_KEYS.length; i++) {
            int c = BY_RGB_KEYS[i];
            if (c == rgb) return BY_RGB_VALUES[i];
            long dr = (c >> 16 & 0xFF) - (rgb >> 16 & 0xFF), dg = (c >> 8 & 0xFF) - (rgb >> 8 & 0xFF), db = (c & 0xFF) - (rgb & 0xFF);
            long d = dr * dr * 3 + dg * dg * 4 + db * db * 2;
            if (d < bestDistance) {
                bestDistance = d;
                best = BY_RGB_VALUES[i];
            }
        }
        return best;
    }

    private static int interlacedRow(int pass, int height) {
        int[] starts = {0, 4, 2, 1}, steps = {8, 8, 4, 2};
        int n = pass;
        for (int p = 0; p < 4; p++) {
            int rows = (height - starts[p] + steps[p] - 1) / steps[p];
            if (n < rows) return starts[p] + n * steps[p];
            n -= rows;
        }
        return height - 1;
    }

    /** Plain GIF LZW decoding into {@code count} colour indices. */
    static byte[] lzw(byte[] data, int minCode, int count) throws IOException {
        if (minCode < 1 || minCode > 11) throw new IOException("bad LZW code size " + minCode);
        byte[] out = new byte[count];
        int clear = 1 << minCode, end = clear + 1;
        int[] prefix = new int[4096];
        byte[] suffix = new byte[4096], stack = new byte[4097];
        int codeSize = minCode + 1, next = end + 1, old = -1, first = 0, written = 0;
        for (int i = 0; i < clear; i++) suffix[i] = (byte) i;
        long bits = 0;
        int bitCount = 0, pos = 0;
        while (written < count) {
            while (bitCount < codeSize) {
                if (pos >= data.length) return out; // short data: the rest keeps index 0
                bits |= (long) (data[pos++] & 0xFF) << bitCount;
                bitCount += 8;
            }
            int code = (int) (bits & ((1 << codeSize) - 1));
            bits >>>= codeSize;
            bitCount -= codeSize;
            if (code == clear) {
                codeSize = minCode + 1;
                next = end + 1;
                old = -1;
                continue;
            }
            if (code == end) break;
            if (old == -1) {
                if (code >= clear) throw new IOException("bad first LZW code");
                out[written++] = suffix[code];
                old = code;
                first = code;
                continue;
            }
            int in = code, top = 0;
            if (code >= next) {
                if (code > next) throw new IOException("bad LZW code " + code);
                stack[top++] = (byte) first;
                code = old;
            }
            while (code >= clear) {
                stack[top++] = suffix[code];
                code = prefix[code];
            }
            first = suffix[code] & 0xFF;
            stack[top++] = (byte) first;
            if (next < 4096) {
                prefix[next] = old;
                suffix[next] = (byte) first;
                next++;
                if (next == 1 << codeSize && codeSize < 12) codeSize++;
            }
            while (top > 0 && written < count) out[written++] = stack[--top];
            old = in;
        }
        return out;
    }

    private static final class Reader {
        private final byte[] data;
        private int pos;

        Reader(byte[] data) {
            this.data = data;
        }

        boolean more() {
            return pos < data.length;
        }

        int u8() throws IOException {
            if (pos >= data.length) throw new IOException("GIF ends early");
            return data[pos++] & 0xFF;
        }

        int u16() throws IOException {
            return u8() | u8() << 8;
        }

        String ascii(int n) throws IOException {
            if (pos + n > data.length) throw new IOException("GIF ends early");
            String s = new String(data, pos, n, java.nio.charset.StandardCharsets.US_ASCII);
            pos += n;
            return s;
        }

        void skip(int n) throws IOException {
            if (n < 0 || pos + n > data.length) throw new IOException("GIF ends early");
            pos += n;
        }

        void subBlocks() throws IOException {
            for (int size = u8(); size != 0; size = u8()) skip(size);
        }

        byte[] subBlocksData() throws IOException {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            for (int size = u8(); size != 0; size = u8()) {
                if (pos + size > data.length) throw new IOException("GIF ends early");
                out.write(data, pos, size);
                pos += size;
            }
            return out.toByteArray();
        }
    }
}
