package yousef.minimap;

/**
 * The texts the resource pack turns into the minimap. The short one is "m1", "d" and a two-digit direction, "mL" or "mR"
 * for the side, "qH", "qM", "qL" or "qT" for the quality and "sC" or "sQ" for a circle or a square. The picture is one
 * character per tile with a line break after each row. The pack centres the rows, so a circle just has shorter ones.
 */
final class MapText {
    static final String OFF = "m0";
    private static final int DIRECTIONS = 32;

    private MapText() {}

    static String head(Settings.Choice choice, float yaw) {
        int direction = direction(yaw);
        return "m1d" + direction / 10 + direction % 10 + (choice.left() ? "mL" : "mR") + choice.quality().token + (choice.round() ? "sC" : "sQ");
    }

    static String picture(int[] tiles, int size, boolean round) {
        StringBuilder out = new StringBuilder(size * (size + 1));
        for (int row = 0; row < size; row++) {
            if (row > 0) {
                out.append('\n');
            }
            int cut = round ? cut(row, size) : 0;
            for (int column = cut; column < size - cut; column++) {
                out.append(Palette.tile(tiles[row * size + column]));
            }
        }
        return out.toString();
    }

    /** How many tiles a circle leaves out at each end of a row. Its uneven edge lies under the pack's ring. */
    private static int cut(int row, int size) {
        double radius = size / 2.0 * 1.012;
        double up = row + .5 - size / 2.0;
        return Math.clamp(Math.round(size / 2.0 - Math.sqrt(Math.max(0, radius * radius - up * up))), 0, (size - 1) / 2);
    }

    /** Yaw 0 is south, and the arrow pictures start at north and turn clockwise. */
    static int direction(float yaw) {
        return Math.floorMod(Math.round((yaw + 180f) * DIRECTIONS / 360f), DIRECTIONS);
    }
}
