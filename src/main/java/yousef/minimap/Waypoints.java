package yousef.minimap;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;

/** Each player's own waypoints, saved with the world. */
final class Waypoints {
    static final int LIMIT = 30;
    static final String DEATH = "Last death";

    /** The colour of the letters is -1 for whichever is easy to read, and without letters the name's first one is used. */
    record Point(String name, String dimension, int x, int y, int z, int color, int ink, String letters) {}

    /** There were only so many colours when the saved lines were shorter. */
    private static final int OLD_COLORS = 8;
    private static final String NONE = "-";

    private final Map<UUID, List<Point>> all = new HashMap<>();
    private final Logger log;
    private Path file;

    Waypoints(Logger log) {
        this.log = log;
    }

    List<Point> of(UUID player) {
        return all.getOrDefault(player, List.of());
    }

    /**
     * Adds a waypoint. One with the same name is moved instead. A colour of -1 is the next one nobody picked. Returns
     * false if the list is full.
     */
    boolean add(UUID player, String name, String dimension, int x, int y, int z, int picked) {
        return add(player, name, dimension, x, y, z, picked, -1, "");
    }

    boolean add(UUID player, String name, String dimension, int x, int y, int z, int picked, int ink, String letters) {
        List<Point> points = all.computeIfAbsent(player, k -> new ArrayList<>());
        String clean = clean(name);
        for (int i = 0; i < points.size(); i++) {
            if (points.get(i).name().equalsIgnoreCase(clean)) {
                Point old = points.get(i);
                String own = letters(letters);
                points.set(i, new Point(clean, dimension, x, y, z, picked >= 0 ? picked : old.color(), ink >= 0 ? ink : old.ink(), own.isEmpty() ? old.letters() : own));
                save();
                return true;
            }
        }
        if (points.size() >= LIMIT && !clean.equals(DEATH)) {
            return false;
        }
        int color = 0;
        for (Point point : points) {
            color = Math.max(color, point.color() + 1);
        }
        if (picked >= 0) {
            color = picked;
        }
        points.add(new Point(clean, dimension, x, y, z, color, ink, letters(letters)));
        save();
        return true;
    }

    void restyle(UUID player, Point point, int color, int ink, String letters) {
        List<Point> points = all.getOrDefault(player, List.of());
        int at = points.indexOf(point);
        if (at >= 0) {
            points.set(at, new Point(point.name(), point.dimension(), point.x(), point.y(), point.z(), color, ink, letters(letters)));
            save();
        }
    }

    void remove(UUID player, Point point) {
        List<Point> points = all.get(player);
        if (points != null && points.remove(point)) {
            save();
        }
    }

    /** Up to two of the letters and digits the map has pixels for. */
    static String letters(String typed) {
        String known = typed.toUpperCase(java.util.Locale.ROOT).replaceAll("[^A-Z0-9]", "");
        return known.substring(0, Math.min(2, known.length()));
    }

    private static String clean(String name) {
        String clean = name.replaceAll("§.|\\p{Cntrl}|[\\uE000-\\uF8FF]", "").strip();
        return clean.isEmpty() ? "Waypoint" : clean.length() > 24 ? clean.substring(0, 24).strip() : clean;
    }

    void load(Path world) {
        all.clear();
        file = world.resolve("bedrock-waypoints.txt");
        if (!Files.exists(file)) {
            return;
        }
        try {
            for (String line : Files.readAllLines(file)) {
                String[] p = line.split("\t");
                try {
                    if (p.length == 7 || p.length == 9) {
                        boolean old = p.length == 7;
                        int color = Integer.parseInt(p[5]);
                        all.computeIfAbsent(UUID.fromString(p[0]), k -> new ArrayList<>()).add(new Point(p[p.length - 1], p[1],
                            Integer.parseInt(p[2]), Integer.parseInt(p[3]), Integer.parseInt(p[4]), old ? Math.floorMod(color, OLD_COLORS) : color,
                            old ? -1 : Integer.parseInt(p[6]), old ? "" : letters(p[7])));
                    }
                } catch (IllegalArgumentException e) {
                    log.warn("Skipping a waypoint I can't read: {}", line);
                }
            }
        } catch (IOException e) {
            log.error("Could not read {}", file, e);
        }
    }

    private void save() {
        List<String> lines = new ArrayList<>();
        all.forEach((id, points) -> points.forEach(p -> lines.add(String.join("\t", id.toString(), p.dimension(),
            Integer.toString(p.x()), Integer.toString(p.y()), Integer.toString(p.z()), Integer.toString(p.color()),
            Integer.toString(p.ink()), p.letters().isEmpty() ? NONE : p.letters(), p.name()))));
        try {
            Path temp = file.resolveSibling("bedrock-waypoints.txt.tmp");
            Files.write(temp, lines);
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            log.error("Could not save {}", file, e);
        }
    }
}
