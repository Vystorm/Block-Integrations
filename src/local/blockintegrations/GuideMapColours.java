package local.blockintegrations;

/**
 * RGB to map colour bytes for the textured guide pictures (2.52.1): nearest palette colour with a gentle Floyd-Steinberg
 * dither, the way Vystorm Snapshot 1.23.0 develops its photos. Each pixel passes on at most {@link #OWN_ERROR} of its
 * own rounding error per channel and the error a pixel collects is capped at {@link #MAX_ERROR}, so textures keep their
 * grain without a coarse speckle where the palette has no close colour. Pure; the palette is {@link GuideColors#rgb}.
 */
final class GuideMapColours {
    static final int MAX_ERROR = 48, OWN_ERROR = 10;
    /** 64 x 64 x 64 lookup of the nearest colour byte, -1 = not yet matched. Races only compute the same value twice. */
    private static final short[] FINE = new short[1 << 18];

    static {
        java.util.Arrays.fill(FINE, (short) -1);
    }

    private GuideMapColours() {
    }

    /** Nearest map colour byte (ids 1..61, all four shades) to an RGB colour, 6 bits per channel. */
    static int match(int r, int g, int b) {
        int key = (clamp(r) >> 2) << 12 | (clamp(g) >> 2) << 6 | (clamp(b) >> 2);
        short at = FINE[key];
        if (at < 0) {
            at = (short) nearest((key >> 12) << 2 | 2, ((key >> 6) & 63) << 2 | 2, (key & 63) << 2 | 2);
            FINE[key] = at;
        }
        return at;
    }

    /** Full search with a weighted ("redmean") distance. */
    static int nearest(int r, int g, int b) {
        int best = 4;
        long bestDistance = Long.MAX_VALUE;
        for (int colour = 4; colour < GuideColors.BASE_RGB.length * 4; colour++) {
            int c = GuideColors.rgb(colour);
            int cr = c >> 16 & 255, cg = c >> 8 & 255, cb = c & 255;
            int mean = (r + cr) / 2, dr = r - cr, dg = g - cg, db = b - cb;
            long d = (long) (512 + mean) * dr * dr + 1024L * dg * dg + (long) (767 - mean) * db * db;
            if (d < bestDistance) {
                bestDistance = d;
                best = colour;
            }
        }
        return best;
    }

    /**
     * Turns the marked pixels of {@code rgb} into map colour bytes in {@code out}: a pixel is marked when bit 24 is set
     * ({@code 0x01RRGGBB}); unmarked pixels keep their byte and pass no error on.
     */
    static void dither(int[] rgb, byte[] out, int width, int height) {
        float[] current = new float[(width + 2) * 3], next = new float[(width + 2) * 3];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int i = y * width + x, at = (x + 1) * 3;
                if ((rgb[i] & 0x01000000) == 0) {
                    current[at] = current[at + 1] = current[at + 2] = 0;
                    continue;
                }
                int c = rgb[i];
                float r = cap(current[at]) + (c >> 16 & 255), g = cap(current[at + 1]) + (c >> 8 & 255), b = cap(current[at + 2]) + (c & 255);
                int colour = match(Math.round(r), Math.round(g), Math.round(b));
                out[i] = (byte) colour;
                int shown = GuideColors.rgb(colour);
                float er = own(r - (shown >> 16 & 255)), eg = own(g - (shown >> 8 & 255)), eb = own(b - (shown & 255));
                float[] e = {er, eg, eb};
                for (int k = 0; k < 3; k++) {
                    if (x + 1 < width) current[(x + 2) * 3 + k] += e[k] * 7 / 16f;
                    if (x > 0) next[x * 3 + k] += e[k] * 3 / 16f;
                    next[(x + 1) * 3 + k] += e[k] * 5 / 16f;
                    if (x + 1 < width) next[(x + 2) * 3 + k] += e[k] / 16f;
                }
            }
            float[] done = current;
            current = next;
            next = done;
            java.util.Arrays.fill(next, 0);
        }
    }

    private static int clamp(int v) {
        return Math.max(0, Math.min(255, v));
    }

    private static float own(float e) {
        return Math.max(-OWN_ERROR, Math.min(OWN_ERROR, e));
    }

    private static float cap(float e) {
        return Math.max(-MAX_ERROR, Math.min(MAX_ERROR, e));
    }
}
