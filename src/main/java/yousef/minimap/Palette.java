package yousef.minimap;

import java.io.IOException;
import java.io.InputStream;

/** The 4096 colours the pack has a tile character for, 256 on each of 16 font pages. */
final class Palette {
    private static final int[] PAGES = {0xE3, 0xE4, 0xE5, 0xE6, 0xE8, 0xE9, 0xEA, 0xEB, 0xEC, 0xED, 0xEE, 0xEF, 0xF0, 0xF1, 0xF2, 0xF3};
    private static final byte[] COLORS = read();
    /** Nearest colour for each 6-bit-per-channel colour, found the first time it is needed. */
    private static final char[] NEAREST = new char[1 << 18];

    private Palette() {}

    static char tile(int rgb) {
        int key = (rgb >> 18 & 63) << 12 | (rgb >> 10 & 63) << 6 | rgb >> 2 & 63;
        char found = NEAREST[key];
        if (found == 0) {
            found = NEAREST[key] = search(rgb >> 16 & 252 | 2, rgb >> 8 & 252 | 2, rgb & 252 | 2);
        }
        return found;
    }

    private static char search(int r, int g, int b) {
        int best = 0;
        int distance = Integer.MAX_VALUE;
        for (int i = 0; i < 4096; i++) {
            int dr = r - (COLORS[i * 3] & 0xFF);
            int dg = g - (COLORS[i * 3 + 1] & 0xFF);
            int db = b - (COLORS[i * 3 + 2] & 0xFF);
            int d = 4 * dr * dr + 7 * dg * dg + 3 * db * db;
            if (d < distance) {
                distance = d;
                best = i;
            }
        }
        return (char) (PAGES[best >> 8] << 8 | best & 0xFF);
    }

    private static byte[] read() {
        try (InputStream in = Palette.class.getResourceAsStream("/bedrockmap/palette.bin")) {
            return in.readAllBytes();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
