package yousef.minimap;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Draws the player, friends and waypoints onto a finished map. The small ones are for maps with big tiles. */
final class Markers {
    static final int BLACK = 0x141418;
    static final int WHITE = 0xFFFFFF;
    static final int RED = 0xF0502D;
    private static final int[] COLORS = {0xE8872B, 0x55A8F0, 0xF2DC3C, 0xD05CE0, 0x8AD12E, 0xF58BB0, 0x36B5B5, 0x9A6BE8,
        0xE03030, 0x8E1B2E, 0x8A5A34, 0xD9A514, 0xC6F03C, 0x2E7D32, 0x8FF0C0, 0x3FE0F0, 0x2A3FA0, 0xF0389A, 0xFFC49B, 0xD9CBA0, 0xFFFFFF, 0xB8B8C0, 0x74747C, 0x202024};
    static final String[] COLOR_NAMES = {"Orange", "Blue", "Yellow", "Purple", "Green", "Pink", "Teal", "Violet",
        "Red", "Dark red", "Brown", "Gold", "Lime", "Dark green", "Mint", "Cyan", "Navy", "Magenta", "Peach", "Beige", "White", "Light grey", "Grey", "Black"};
    /** Letters on anything darker than this are white, and names in such a colour too. */
    private static final int DARK = 100;
    // Pixel letters, 3 wide and 5 high, one octal digit per row
    private static final String LETTERS = "25755 65656 34443 65556 74647 74644 34553 55755 72227 11152 55655 44447 57755 65555 25552 65644 25563 65655 34216 72222 55557 55522 55775 55255 55222 71247";
    private static final String DIGITS = "75557 26227 61247 61216 55711 74616 34652 71222 25252 25316";
    // Pointing north and north-east, turned for the other six. 1 = outline, 2 = red
    private static final String[] UP = {
        "000010000", "000121000", "000121000", "001222100", "001222100", "012222210", "012212210", "122101221", "111000111"};
    private static final String[] SLANT = {
        "000001111", "000112221", "011222221", "122222210", "011222210", "000122210", "000122100", "000012100", "000011000"};

    private static final String[] SMALL_UP = {"0001000", "0012100", "0012100", "0122210", "0122210", "1221221", "1110111"};
    private static final String[] SMALL_SLANT = {"0001111", "0112221", "1222221", "0112221", "0012210", "0012100", "0001000"};

    private static final int PLATE = 0x1C1C22;
    private static final int LONGEST = 12;

    private record Label(int x, int y, int reach, int color, String text) {}

    private final List<Label> labels = new ArrayList<>();
    private final List<int[]> taken = new ArrayList<>();
    private final int[] tiles;
    private final int width;
    private final int height;
    private final Quality quality;

    Markers(int[] tiles, int width, int height, Quality quality) {
        this.tiles = tiles;
        this.width = width;
        this.height = height;
        this.quality = quality;
    }

    void arrow(int x, int y, float yaw) {
        int direction = Math.floorMod(Math.round((yaw + 180f) / 45f), 8);
        String[] shape = !quality.fine() ? direction % 2 == 0 ? SMALL_UP : SMALL_SLANT : direction % 2 == 0 ? UP : SLANT;
        for (int row = 0; row < shape.length; row++) {
            for (int column = 0; column < shape.length; column++) {
                char c = shape[row].charAt(column);
                if (c == '0') {
                    continue;
                }
                int dx = column - shape.length / 2;
                int dy = row - shape.length / 2;
                for (int turn = 0; turn < direction / 2; turn++) {
                    int old = dx;
                    dx = -dy;
                    dy = old;
                }
                set(x + dx, y + dy, c == '1' ? BLACK : RED);
            }
        }
    }

    /** A small cross, for the middle of the map when the player is somewhere else. */
    void cross(int x, int y) {
        for (int away = -4; away <= 4; away++) {
            for (int side = -1; side <= 1; side++) {
                set(x + away, y + side, BLACK);
                set(x + side, y + away, BLACK);
            }
        }
        for (int away = -3; away <= 3; away++) {
            set(x + away, y, WHITE);
            set(x, y + away, WHITE);
        }
    }

    /** Writes a name under the thing at a spot, which reaches so many tiles up and down. They are drawn by names(). */
    void name(int x, int y, int reach, int color, String name) {
        taken.add(new int[] {x - reach, y - reach, x + reach, y + reach});
        StringBuilder text = new StringBuilder();
        for (char c : name.toUpperCase(Locale.ROOT).toCharArray()) {
            if (c >= 'A' && c <= 'Z' || c >= '0' && c <= '9') {
                text.append(c);
            } else if (!text.isEmpty() && text.charAt(text.length() - 1) != ' ') {
                text.append(' '); // there are no other letters this small
            }
            if (text.length() == LONGEST) {
                break;
            }
        }
        String clean = text.toString().strip();
        if (!clean.isEmpty()) {
            labels.add(new Label(x, y, reach, color, clean));
        }
    }

    /** Draws the names, each under its thing or else above it. One that would cover something else is left out. */
    void names() {
        for (Label label : labels) {
            int half = label.text().length() * 2;
            for (int top : new int[] {label.y() + label.reach() + 1, label.y() - label.reach() - 7}) {
                int[] plate = {label.x() - half, top, label.x() + half, top + 6};
                boolean free = plate[0] >= 0 && plate[1] >= 0 && plate[2] < width && plate[3] < height
                    && taken.stream().noneMatch(t -> plate[0] <= t[2] && plate[2] >= t[0] && plate[1] <= t[3] && plate[3] >= t[1]);
                if (free) {
                    taken.add(plate);
                    write(plate, label);
                    break;
                }
            }
        }
    }

    private void write(int[] plate, Label label) {
        for (int y = plate[1]; y <= plate[3]; y++) {
            for (int x = plate[0]; x <= plate[2]; x++) {
                set(x, y, PLATE);
            }
        }
        for (int i = 0; i < label.text().length(); i++) {
            if (label.text().charAt(i) != ' ') {
                write(letter(label.text().substring(i, i + 1)), plate[0] + 1 + i * 4, plate[1] + 1, label.color());
            }
        }
    }

    private void write(String rows, int left, int top, int color) {
        for (int row = 0; row < 5; row++) {
            for (int column = 0; column < 3; column++) {
                if ((rows.charAt(row) - '0' >> 2 - column & 1) != 0) {
                    set(left + column, top + row, color);
                }
            }
        }
    }

    static int color(int waypoint) {
        return COLORS[Math.floorMod(waypoint, COLORS.length)];
    }

    void friend(int x, int y, String name) {
        box(x, y, WHITE, BLACK, name.isEmpty() ? "" : first(name));
    }

    void waypoint(int x, int y, Waypoints.Point point) {
        int color = color(point.color());
        int ink = point.ink() >= 0 ? color(point.ink()) : color;
        if (ink == color) {
            ink = bright(color) < DARK ? WHITE : BLACK; // the same colour twice couldn't be read
        }
        box(x, y, color, ink, point.letters().isEmpty() ? first(point.name()) : point.letters());
    }

    /** A waypoint's colour for its name on the dark plate. */
    static int nameColor(Waypoints.Point point) {
        int color = color(point.color());
        return bright(color) < DARK ? WHITE : color;
    }

    private static int bright(int color) {
        return ((color >> 16 & 255) * 3 + (color >> 8 & 255) * 6 + (color & 255)) / 10;
    }

    /** The first letter or digit there are pixels for, or else "+". */
    private static String first(String name) {
        for (char c : name.toUpperCase(Locale.ROOT).toCharArray()) {
            if (c >= 'A' && c <= 'Z' || c >= '0' && c <= '9') {
                return String.valueOf(c);
            }
        }
        return "+";
    }

    /** A small face with a line around it, in the middle of the given spot. */
    void face(int x, int y, Faces.Face face, int line) {
        int left = x - face.width() / 2;
        int top = y - face.height() / 2;
        for (int row = -1; row <= face.height(); row++) {
            for (int column = -1; column <= face.width(); column++) {
                int color = color(face, column, row);
                if (color >= 0) {
                    set(left + column, top + row, color);
                } else if (color(face, column - 1, row) >= 0 || color(face, column + 1, row) >= 0
                    || color(face, column, row - 1) >= 0 || color(face, column, row + 1) >= 0) {
                    set(left + column, top + row, line);
                }
            }
        }
    }

    private static int color(Faces.Face face, int column, int row) {
        return column < 0 || row < 0 || column >= face.width() || row >= face.height() ? -1 : face.colors()[row * face.width() + column];
    }

    private void box(int x, int y, int color, int ink, String letters) {
        if (quality == Quality.LOW) {
            for (int i = 0; i < 4; i++) {
                set(x + i % 2, y + i / 2, color);
            }
            return;
        }
        if (quality == Quality.NORMAL) {
            for (int i = 0; i < 25; i++) {
                int dx = i % 5 - 2;
                int dy = i / 5 - 2;
                set(x + dx, y + dy, Math.abs(dx) == 2 || Math.abs(dy) == 2 ? BLACK : color);
            }
            return;
        }
        int half = 1 + letters.length() * 2;
        for (int dy = -4; dy <= 4; dy++) {
            for (int dx = -half; dx <= half; dx++) {
                set(x + dx, y + dy, Math.abs(dy) == 4 || Math.abs(dx) == half ? BLACK : color);
            }
        }
        for (int i = 0; i < letters.length(); i++) {
            write(letter(letters.substring(i, i + 1)), x - half + 2 + i * 4, y - 2, ink);
        }
    }

    private static String letter(String name) {
        for (char c : name.toUpperCase(Locale.ROOT).toCharArray()) {
            if (c >= 'A' && c <= 'Z') {
                return LETTERS.substring((c - 'A') * 6, (c - 'A') * 6 + 5);
            }
            if (c >= '0' && c <= '9') {
                return DIGITS.substring((c - '0') * 6, (c - '0') * 6 + 5);
            }
        }
        return "02720"; // a small plus
    }

    private void set(int x, int y, int tile) {
        if (x >= 0 && y >= 0 && x < width && y < height) {
            tiles[y * width + x] = tile;
        }
    }
}
