package yousef.minimap;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.material.MapColor;
import org.slf4j.Logger;

/** Remembers the colour of every block column anyone has been near, one file per 512x512 blocks. Shared by everyone. */
final class WorldMap {
    private static final int REGION = 512;
    private static final Pattern REGION_FILE = Pattern.compile("r\\.(-?\\d+)\\.(-?\\d+)\\.(?:land|map)");
    private static final int RADIUS = 10;
    private static final int CHUNKS_PER_TICK = 2;
    private static final int REFRESH_TICKS = 20 * 60;
    private static final int RETRY_TICKS = 20;
    private static final List<int[]> AROUND = new ArrayList<>();

    static {
        for (int x = -RADIUS; x <= RADIUS; x++) {
            for (int z = -RADIUS; z <= RADIUS; z++) {
                AROUND.add(new int[] {x, z});
            }
        }
        AROUND.sort(Comparator.comparingInt(o -> o[0] * o[0] + o[1] * o[1]));
    }

    private static final class Region {
        final short[] tiles = new short[REGION * REGION];
        boolean changed;
        int lastUsed;
    }

    /** One dimension. */
    private final class Layer {
        final Path folder;
        final Map<Long, Region> regions = new HashMap<>();
        final Long2IntOpenHashMap recorded = new Long2IntOpenHashMap();

        Layer(Path folder) {
            this.folder = folder;
            recorded.defaultReturnValue(-REFRESH_TICKS);
        }

        Region region(int rx, int rz) {
            Region region = regions.computeIfAbsent(key(rx, rz), k -> read(folder, "r." + rx + "." + rz));
            region.lastUsed = tick;
            return region;
        }
    }

    private static final class Progress {
        int chunkX = Integer.MIN_VALUE;
        int chunkZ;
        int next;
        boolean missed;
    }

    private final Logger log;
    private final Map<String, Layer> layers = new HashMap<>();
    private final Map<UUID, Progress> progress = new HashMap<>();
    private Path folder;
    private int tick;
    private Redraw redraw = new Redraw();
    final JavaMap java;

    WorldMap(Logger log) {
        this.log = log;
        java = new JavaMap(log);
    }

    void open(Path world) {
        layers.clear();
        Changes.clear();
        progress.clear();
        tick = 0;
        redraw = new Redraw();
        folder = world.resolve("bedrock-map");
        java.open(folder);
    }

    void forget(UUID player) {
        progress.remove(player);
    }

    void tick(List<ServerPlayer> players) {
        tick++;
        if (!players.isEmpty()) {
            MinecraftServer server = players.getFirst().level().getServer();
            redraw.tick(server);
            if (java.needsOldLand()) {
                oldLand(server);
            }
            java.tick(server);
        }
        for (ServerPlayer player : players) {
            if (!player.isSpectator()) {
                record(player);
            }
        }
        if (tick % (20 * 60) == 0) {
            Changes.clear();
            save();
        }
    }

    private void record(ServerPlayer player) {
        ServerLevel level = player.level();
        Layer layer = layer(level);
        int cx = player.getBlockX() >> 4;
        int cz = player.getBlockZ() >> 4;
        Progress at = progress.computeIfAbsent(player.getUUID(), k -> new Progress());
        if (at.chunkX != cx || at.chunkZ != cz) {
            at.chunkX = cx;
            at.chunkZ = cz;
            at.next = 0;
            at.missed = false;
        }
        LandPainter painter = new LandPainter(level);
        // The minimap shows this land live, so what changes in the nine nearest chunks is drawn again at once. Going round
        // them is for what isn't a change, like a chunk beside them that has loaded since. A cave map depends on the
        // player's height too, so there it goes on all the time
        int near = Changes.near(level, cx, cz, tick % 9);
        boolean roof = level.dimensionType().hasCeiling();
        if (near < 0 && (roof || tick % 9 == 0)) {
            near = Math.floorMod(roof ? tick : tick / 9, 9);
        }
        if (near >= 0) {
            redo(painter, level, layer, cx + near % 3 - 1, cz + near / 3 - 1, player);
        }
        int done = 0;
        while (done < CHUNKS_PER_TICK && at.next < AROUND.size()) {
            int[] offset = AROUND.get(at.next++);
            int x = cx + offset[0];
            int z = cz + offset[1];
            if (tick - layer.recorded.get(key(x, z)) < REFRESH_TICKS) {
                continue;
            }
            if (redo(painter, level, layer, x, z, player)) {
                done++;
            } else {
                at.missed = true;
            }
        }
        if (at.next >= AROUND.size() && tick % (at.missed ? RETRY_TICKS : REFRESH_TICKS) == 0) {
            at.next = 0; // pick up building and digging nearby, and chunks that weren't loaded yet
            at.missed = false;
        }
    }

    private boolean redo(LandPainter painter, ServerLevel level, Layer layer, int x, int z, ServerPlayer player) {
        boolean roof = level.dimensionType().hasCeiling();
        short[] tiles = roof ? painter.floor(x, z, player.getBlockY()) : painter.surface(x, z);
        if (tiles == null) {
            return false;
        }
        if (store(layer, x, z, tiles, roof) && !roof) {
            java.found(level, x << 4, z << 4);
        }
        layer.recorded.put(key(x, z), tick);
        return true;
    }

    /** Returns whether any of it is land nobody had seen. */
    private boolean store(Layer layer, int cx, int cz, short[] tiles, boolean roof) {
        boolean found = false;
        Region region = layer.region(cx >> 5, cz >> 5);
        int left = (cx & 31) << 4;
        int top = (cz & 31) << 4;
        for (int i = 0; i < 256; i++) {
            int index = (top + i / 16) * REGION + left + i % 16;
            // Seen from another height a known floor can look like a wall. Keep the floor.
            boolean useless = tiles[i] == 0 || roof && tiles[i] == LandPainter.WALL && region.tiles[index] != 0;
            if (!useless && region.tiles[index] != tiles[i]) {
                found |= region.tiles[index] == 0;
                region.tiles[index] = tiles[i];
                region.changed = true;
            }
        }
        return found;
    }

    /** Hands everything on the map to the Java one, once. */
    private void oldLand(MinecraftServer server) {
        for (ServerLevel level : server.getAllLevels()) {
            Layer layer = layer(level);
            if (level.dimensionType().hasCeiling() || !Files.isDirectory(layer.folder)) {
                continue;
            }
            try (Stream<Path> files = Files.list(layer.folder)) {
                for (Path path : files.toList()) {
                    Matcher name = REGION_FILE.matcher(path.getFileName().toString());
                    if (!name.matches()) {
                        continue;
                    }
                    int rx = Integer.parseInt(name.group(1));
                    int rz = Integer.parseInt(name.group(2));
                    short[] tiles = layer.region(rx, rz).tiles;
                    for (int i = 0; i < tiles.length; i += 8) {
                        if (tiles[i] != 0) {
                            java.foundBefore(level, rx * REGION + i % REGION, rz * REGION + i / REGION);
                        }
                    }
                }
            } catch (IOException e) {
                log.error("Could not look through {}", layer.folder, e);
            }
        }
        java.oldLandDone();
        log.info("{} explored areas will go on the Java map", java.waiting());
    }

    /**
     * Draws an area, one colour per tile or -1 where nobody has been. Zoomed out, a tile is the average of up to 16
     * spots in it.
     */
    int[] paint(ServerLevel level, int left, int top, int width, int height, int zoom) {
        last = null;
        Layer layer = layer(level);
        int[] tiles = new int[width * height];
        if (zoom == 1) {
            // One block is one tile: whole stretches of a region at a time
            for (int row = 0; row < height; row++) {
                int z = top + row;
                for (int column = 0; column < width;) {
                    int x = left + column;
                    int stretch = Math.min(width - column, REGION - (x & 511));
                    short[] from = layer.region(x >> 9, z >> 9).tiles;
                    int at = (z & 511) * REGION + (x & 511);
                    for (int i = 0; i < stretch; i++) {
                        tiles[row * width + column + i] = PLAIN[from[at + i] & 0xFFFF];
                    }
                    column += stretch;
                }
            }
            return tiles;
        }
        int step = Math.max(1, zoom / 4);
        for (int row = 0; row < height; row++) {
            int[] r = new int[width];
            int[] g = new int[width];
            int[] b = new int[width];
            int[] n = new int[width];
            for (int dz = step / 2; dz < zoom; dz += step) {
                int z = (top + row) * zoom + dz;
                int line = (z & 511) * REGION;
                int at = 0;
                short[] from = null;
                for (int column = 0; column < width; column++) {
                    int red = 0;
                    int green = 0;
                    int blue = 0;
                    int count = 0;
                    for (int dx = step / 2; dx < zoom; dx += step) {
                        int x = (left + column) * zoom + dx;
                        if (from == null || x >> 9 != at) {
                            at = x >> 9;
                            from = layer.region(at, z >> 9).tiles;
                        }
                        short color = from[line + (x & 511)];
                        if (color != 0) {
                            red += color >> 11 & 31;
                            green += color >> 5 & 63;
                            blue += color & 31;
                            count++;
                        }
                    }
                    r[column] += red;
                    g[column] += green;
                    b[column] += blue;
                    n[column] += count;
                }
            }
            for (int i = 0; i < width; i++) {
                tiles[row * width + i] = n[i] == 0 ? -1 : r[i] * 255 / (31 * n[i]) << 16 | g[i] * 255 / (63 * n[i]) << 8 | b[i] * 255 / (31 * n[i]);
            }
        }
        return tiles;
    }

    /** Each saved colour in full, and -1 for land nobody has seen. */
    private static final int[] PLAIN = new int[1 << 16];

    static {
        for (int color = 0; color < PLAIN.length; color++) {
            PLAIN[color] = color == 0 ? -1 : (color >> 11) * 255 / 31 << 16 | (color >> 5 & 63) * 255 / 63 << 8 | (color & 31) * 255 / 31;
        }
    }

    private Region last;
    private int lastX;
    private int lastZ;
    private Layer lastLayer;

    private short tile(Layer layer, int x, int z) {
        int rx = x >> 9;
        int rz = z >> 9;
        if (last == null || lastLayer != layer || rx != lastX || rz != lastZ) {
            last = layer.region(rx, rz);
            lastLayer = layer;
            lastX = rx;
            lastZ = rz;
        }
        return last.tiles[(z & 511) * REGION + (x & 511)];
    }

    void save() {
        last = null;
        java.save();
        for (Layer layer : layers.values()) {
            layer.regions.entrySet().removeIf(entry -> {
                Region region = entry.getValue();
                if (region.changed) {
                    long key = entry.getKey();
                    region.changed = !write(layer.folder.resolve("r." + (int) (key >> 32) + "." + (int) key + ".land"), region);
                }
                return !region.changed && tick - region.lastUsed > 20 * 300;
            });
            layer.recorded.long2IntEntrySet().removeIf(entry -> tick - entry.getIntValue() > REFRESH_TICKS);
        }
    }

    /** Everything the old map could contain. A chunk made only of these still has the old colours. */
    private static final Set<Short> OLD_COLORS = new HashSet<>();

    static {
        for (int id = 4; id < 256; id++) {
            int rgb = MapColor.getColorFromPackedId(id);
            OLD_COLORS.add(LandPainter.pack(rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255));
        }
    }

    /**
     * Land explored before the map had real colours is drawn again from the saved world, one chunk at a time and only
     * while the server has time to spare.
     */
    private final class Redraw {
        private static final int GIVE_UP_TICKS = 100;
        private static final long BUSY_NANOS = 35_000_000L;
        private final Deque<Map.Entry<ServerLevel, int[]>> files = new ArrayDeque<>();
        private final Deque<int[]> chunks = new ArrayDeque<>();
        private boolean listed;
        private ServerLevel level;
        private int waited;
        private int done;

        void tick(MinecraftServer server) {
            if (!listed) {
                listed = true;
                for (ServerLevel each : server.getAllLevels()) {
                    if (!each.dimensionType().hasCeiling()) { // there it depends on how high the player was
                        list(each);
                    }
                }
            }
            if (chunks.isEmpty()) {
                if (tick % 20 == 0 && !files.isEmpty()) {
                    Map.Entry<ServerLevel, int[]> next = files.poll();
                    level = next.getKey();
                    find(next.getValue()[0], next.getValue()[1]);
                    if (files.isEmpty() && chunks.isEmpty() && done > 0) {
                        log.info("Redrew {} old map chunks in the new colours", done);
                    }
                }
                return;
            }
            if (server.getAverageTickTimeNanos() > BUSY_NANOS) {
                return;
            }
            int x = chunks.peek()[0];
            int z = chunks.peek()[1];
            Layer layer = layer(level);
            // The chunks to the north and west are needed for the shadows
            boolean ready = load(x, z);
            for (int[] side : new int[][] {{x - 1, z}, {x, z - 1}}) {
                ready &= !known(layer, side[0], side[1]) || load(side[0], side[1]);
            }
            if (!ready && ++waited < GIVE_UP_TICKS) {
                return;
            }
            short[] tiles = new LandPainter(level).surface(x, z);
            if (tiles != null) {
                store(layer, x, z, tiles, false);
                done++;
            }
            chunks.poll();
            waited = 0;
        }

        private boolean load(int x, int z) {
            // This keeps it loaded for a tick or so
            level.getChunkSource().addTicketWithRadius(TicketType.UNKNOWN, new ChunkPos(x, z), 0);
            return level.getChunkSource().getChunkNow(x, z) != null;
        }

        private boolean known(Layer layer, int x, int z) {
            return tile(layer, (x << 4) + 8, (z << 4) + 8) != 0;
        }

        private void list(ServerLevel each) {
            Path place = layer(each).folder;
            if (!Files.isDirectory(place)) {
                return;
            }
            Set<Long> seen = new HashSet<>();
            try (Stream<Path> found = Files.list(place)) {
                found.forEach(file -> {
                    Matcher name = REGION_FILE.matcher(file.getFileName().toString());
                    if (name.matches()) {
                        int[] at = {Integer.parseInt(name.group(1)), Integer.parseInt(name.group(2))};
                        if (seen.add(key(at[0], at[1]))) {
                            files.add(Map.entry(each, at));
                        }
                    }
                });
            } catch (IOException e) {
                log.warn("Could not look for old map files in {}", place, e);
            }
        }

        private void find(int rx, int rz) {
            short[] tiles = layer(level).region(rx, rz).tiles;
            for (int chunk = 0; chunk < 1024; chunk++) {
                int start = (chunk >> 5) * 16 * REGION + (chunk & 31) * 16;
                boolean old = false;
                boolean fresh = false;
                for (int i = 0; i < 256 && !fresh; i++) {
                    short color = tiles[start + (i >> 4) * REGION + (i & 15)];
                    old |= color != 0;
                    fresh = color != 0 && !OLD_COLORS.contains(color);
                }
                if (old && !fresh) {
                    chunks.add(new int[] {(rx << 5) + (chunk & 31), (rz << 5) + (chunk >> 5)});
                }
            }
        }
    }

    private Layer layer(ServerLevel level) {
        String name = level.dimension().identifier().toString().replace(':', '_').replace('/', '_');
        return layers.computeIfAbsent(name, n -> new Layer(folder.resolve(n)));
    }

    private Region read(Path folder, String name) {
        Region region = new Region();
        Path file = folder.resolve(name + ".land");
        Path old = folder.resolve(name + ".map"); // from before the map had real colours
        byte[] bytes = new byte[Files.exists(file) ? region.tiles.length * 2 : region.tiles.length];
        if (!Files.exists(file) && !Files.exists(old)) {
            return region;
        }
        try (DataInputStream in = new DataInputStream(new GZIPInputStream(Files.newInputStream(Files.exists(file) ? file : old)))) {
            in.readFully(bytes);
        } catch (IOException e) {
            log.error("Could not read {}, that part of the map starts empty", file, e);
            return region;
        }
        for (int i = 0; i < region.tiles.length; i++) {
            if (bytes.length > region.tiles.length) {
                region.tiles[i] = (short) (bytes[i * 2] << 8 | bytes[i * 2 + 1] & 0xFF);
            } else if (bytes[i] != 0) {
                int rgb = (bytes[i] & 0xFF) == 251 ? 0 : MapColor.getColorFromPackedId(bytes[i]);
                region.tiles[i] = rgb == 0 ? LandPainter.WALL : LandPainter.pack(rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255);
            }
        }
        return region;
    }

    private boolean write(Path file, Region region) {
        try {
            Files.createDirectories(file.getParent());
            Path temp = file.resolveSibling(file.getFileName() + ".tmp");
            try (OutputStream out = new GZIPOutputStream(Files.newOutputStream(temp))) {
                byte[] bytes = new byte[region.tiles.length * 2];
                for (int i = 0; i < region.tiles.length; i++) {
                    bytes[i * 2] = (byte) (region.tiles[i] >> 8);
                    bytes[i * 2 + 1] = (byte) region.tiles[i];
                }
                out.write(bytes);
            }
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IOException e) {
            log.error("Could not save {}", file, e);
            return false;
        }
    }

    static long key(int x, int z) {
        return (long) x << 32 | z & 0xFFFFFFFFL;
    }
}
