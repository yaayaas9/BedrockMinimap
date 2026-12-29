package yousef.minimap;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import org.slf4j.Logger;

/**
 * Puts land that anyone has explored on the map Java players share through Unified Xaero Worldmap. That mod only hears
 * from players who have Xaero's World Map, so Bedrock players' land would be missing. It can draw land from the world's
 * files itself, so this asks it to, a while after new land was seen. Does nothing without that mod.
 */
final class JavaMap {
    /** Blocks across one area. */
    static final int AREA = 256;
    /** The server writes chunks to disk every five minutes, and only those can be drawn. */
    private static final long SAVED_AFTER = 20 * 60 * 6;
    private static final int ASK_EVERY = 20 * 5;

    private record Area(String level, int x, int z) {}

    private final Logger log;
    /** Areas with land that Java players may not have yet, and how many ticks they still have to wait. */
    private final Map<Area, Long> waiting = new LinkedHashMap<>();
    private Path file;
    private boolean started;
    private boolean changed;
    private long tick;
    private Area asked;

    JavaMap(Logger log) {
        this.log = log;
    }

    void open(Path folder) {
        file = folder.resolve("for-java.txt");
        waiting.clear();
        tick = 0;
        asked = null;
        changed = false;
        started = Files.exists(file);
        if (!started) {
            return;
        }
        try {
            for (String line : Files.readAllLines(file)) {
                String[] parts = line.trim().split(" ");
                if (parts.length == 3) {
                    try {
                        waiting.put(new Area(parts[0], Integer.parseInt(parts[1]), Integer.parseInt(parts[2])), 0L);
                    } catch (NumberFormatException e) {
                        log.warn("Skipping a line I can't read: {}", line);
                    }
                }
            }
        } catch (IOException e) {
            log.error("Could not read {}", file, e);
        }
    }

    /** True until everything explored before this existed has been handed over. */
    boolean needsOldLand() {
        return !started && present();
    }

    void oldLandDone() {
        started = true;
        changed = true;
    }

    /** Somebody saw land in this block column that wasn't on the map. */
    void found(ServerLevel level, int x, int z) {
        Area area = new Area(level.dimension().identifier().toString(), Math.floorDiv(x, AREA), Math.floorDiv(z, AREA));
        waiting.put(area, tick + SAVED_AFTER);
        changed = true;
    }

    /** Land that was explored long ago and is on disk already. */
    void foundBefore(ServerLevel level, int x, int z) {
        waiting.putIfAbsent(new Area(level.dimension().identifier().toString(), Math.floorDiv(x, AREA), Math.floorDiv(z, AREA)), tick);
        changed = true;
    }

    void tick(MinecraftServer server) {
        tick++;
        if (tick % ASK_EVERY != 0 || waiting.isEmpty() || !present()) {
            return;
        }
        Area next = null;
        for (Map.Entry<Area, Long> entry : waiting.entrySet()) {
            if (entry.getValue() <= tick) {
                next = entry.getKey();
                break;
            }
        }
        if (next == null) {
            return;
        }
        asked = next;
        String command = "uxwm render around " + AREA / 2 + " " + (next.x * AREA + AREA / 2) + " " + (next.z * AREA + AREA / 2) + " " + next.level;
        CommandSourceStack source = server.createCommandSourceStack().withSource(new CommandSource() {
            @Override
            public void sendSystemMessage(Component message) {
                String text = message.getString();
                server.execute(() -> answer(text));
            }

            @Override
            public boolean acceptsSuccess() {
                return true;
            }

            @Override
            public boolean acceptsFailure() {
                return true;
            }

            @Override
            public boolean shouldInformAdmins() {
                return false;
            }
        });
        server.getCommands().performPrefixedCommand(source, command);
    }

    private void answer(String text) {
        if (asked == null) {
            return; // it also tells when it's done
        }
        Area area = asked;
        asked = null;
        if (text.contains("Another task") || text.contains("not running")) {
            // Busy. To the back of the line, so one area can't hold up the rest
            waiting.remove(area);
            waiting.put(area, tick);
            return;
        }
        if (!text.contains("started") && !text.contains("Nothing to render")) {
            log.warn("The shared Java map didn't take the land at {} {}: {}", area.x * AREA, area.z * AREA, text);
        }
        waiting.remove(area);
        changed = true;
    }

    void save() {
        if (!changed || !started) {
            return;
        }
        List<String> lines = new ArrayList<>();
        lines.add("Areas that still have to go on the Java map:");
        waiting.keySet().forEach(a -> lines.add(a.level + " " + a.x + " " + a.z));
        try {
            Files.createDirectories(file.getParent());
            Path temp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.write(temp, lines);
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            changed = false;
        } catch (IOException e) {
            log.error("Could not save {}", file, e);
        }
    }

    int waiting() {
        return waiting.size();
    }

    private static boolean present() {
        return FabricLoader.getInstance().isModLoaded("unified-xaero-worldmap");
    }
}
