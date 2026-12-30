package yousef.minimap;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;

/**
 * Each player's choices, saved with the world as "player-id on|off zoom left|right sharp|light|low round|square
 * points|nopoints", then for the world map "sharp|light zoom faces|nofaces", and last the
 * minimap's "heads|players|dots". Older versions saved fewer.
 */
final class Settings {
    /** Who has a face on the minimap instead of a dot or a letter. */
    enum MiniFaces {
        OFF("Off", "dots"), PLAYERS("Players only", "players"), ALL("Players and mobs", "heads");

        final String words;
        private final String saved;

        MiniFaces(String words, String saved) {
            this.words = words;
            this.saved = saved;
        }

        private static MiniFaces read(String saved) {
            for (MiniFaces faces : values()) {
                if (faces.saved.equals(saved)) {
                    return faces;
                }
            }
            return OFF;
        }
    }

    record Choice(boolean on, int zoom, boolean left, Quality quality, boolean round, boolean points, boolean mapSharp, int mapZoom, boolean faces,
        MiniFaces miniFaces) {
        Choice withOn(boolean on) {
            return new Choice(on, zoom, left, quality, round, points, mapSharp, mapZoom, faces, miniFaces);
        }

        Choice withZoom(int zoom) {
            return new Choice(true, zoom, left, quality, round, points, mapSharp, mapZoom, faces, miniFaces);
        }

        Choice withMap(boolean mapSharp, int mapZoom) {
            return new Choice(on, zoom, left, quality, round, points, mapSharp, mapZoom, faces, miniFaces);
        }

        Choice withFaces(boolean faces) {
            return new Choice(on, zoom, left, quality, round, points, mapSharp, mapZoom, faces, miniFaces);
        }

        private String write() {
            return String.join(" ", on ? "on" : "off", Integer.toString(zoom), left ? "left" : "right", quality.saved,
                round ? "round" : "square", points ? "points" : "nopoints", mapSharp ? "sharp" : "light", Integer.toString(mapZoom), faces ? "faces" : "nofaces",
                miniFaces.saved);
        }

        private static Choice read(String[] p) {
            int zoom = Math.clamp(Integer.parseInt(p[2]), 1, 4);
            // Before the sharp picture, the closest zoom was the usual one. It would look as rough as ever.
            if (p.length < 5 && zoom == 1) {
                zoom = 2;
            }
            return new Choice(p[1].equals("on"), zoom, p.length > 3 && p[3].equals("left"), p.length < 5 ? Quality.HIGH : Quality.read(p[4]),
                p.length > 5 && p[5].equals("round"), p.length < 7 || p[6].equals("points"), p.length < 8 || p[7].equals("sharp"),
                p.length < 9 ? MapScreen.USUAL_ZOOM : Math.clamp(Integer.parseInt(p[8]), 0, MapScreen.ZOOMS - 1),
                p.length > 9 && p[9].equals("faces"), p.length > 10 ? MiniFaces.read(p[10]) : MiniFaces.OFF);
        }
    }

    private static final Choice DEFAULT = usual(Quality.HIGH);
    /** For players who haven't picked anything, by the device they are on. The world map is a still picture, so it starts sharp on all of them. */
    private final Map<UUID, Choice> usual = new HashMap<>();
    private final Map<UUID, Choice> choices = new HashMap<>();
    private final Logger log;
    private Path file;

    Settings(Logger log) {
        this.log = log;
    }

    Choice get(UUID player) {
        return choices.getOrDefault(player, usual.getOrDefault(player, DEFAULT));
    }

    void device(UUID player, Quality quality) {
        usual.put(player, usual(quality));
    }

    private static Choice usual(Quality quality) {
        return new Choice(true, 2, false, quality, false, true, true, MapScreen.USUAL_ZOOM, false, MiniFaces.OFF);
    }

    void set(UUID player, Choice choice) {
        choices.put(player, choice);
        try {
            Path temp = file.resolveSibling("bedrock-minimap.txt.tmp");
            Files.write(temp, choices.entrySet().stream().map(e -> e.getKey() + " " + e.getValue().write()).sorted().toList());
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            log.error("Could not save {}", file, e);
        }
    }

    void load(Path world) {
        choices.clear();
        file = world.resolve("bedrock-minimap.txt");
        if (!Files.exists(file)) {
            return;
        }
        try {
            for (String line : Files.readAllLines(file)) {
                String[] parts = line.trim().split(" ");
                try {
                    if (parts.length >= 3) {
                        choices.put(UUID.fromString(parts[0]), Choice.read(parts));
                    }
                } catch (IllegalArgumentException e) {
                    log.warn("Skipping a line I can't read: {}", line);
                }
            }
        } catch (IOException e) {
            log.error("Could not read {}", file, e);
        }
    }
}
