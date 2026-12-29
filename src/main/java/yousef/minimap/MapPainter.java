package yousef.minimap;

import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;

/**
 * Draws one player's minimap, one colour per tile, north up. On the surface it uses the land the world map has recorded.
 * Underground it shows the floor of the cave the player is in.
 */
final class MapPainter {
    /** Blocks from side to side at zoom 1. */
    static final int ACROSS = 61;
    private static final int UNKNOWN = 0x101014;
    private static final int OUTLINE = 0x141418;
    private static final int HOSTILE = 0xFF2828;
    private static final int CREATURE = 0xFFE13C;
    private static final int FLOOR_TICKS = 20;
    /** How long the player has to be in the dark before the map shows the cave. A roof or a tree isn't one. */
    private static final int CAVE_TICKS = 40;

    /** On bigger tiles a face has to be smaller, or it covers half the map. */
    private static final int SMALL_FACE = 8;
    private static final int MEDIUM_FACE = 12;
    private static final int MOST_FACES = 60;

    private record Floor(int tick, short[] tiles) {}

    /** Only used on the server thread. The faces are few, and stay for good. */
    private static final Map<Faces.Face, Faces.Face> SMALL = new IdentityHashMap<>();
    private static final Map<Faces.Face, Faces.Face> MIDDLE = new IdentityHashMap<>();

    private final Map<Long, Floor> floors = new HashMap<>();
    private ServerLevel floorLevel;
    private int floorFeet;
    private int darkSince = Integer.MIN_VALUE;

    /** The land of one picture: its tiles, the block in its north-west corner, and the tiles per block. */
    private record Land(int[] tiles, double left, double top, double scale) {}

    private Land land(WorldMap world, ServerPlayer player, int size, int zoom, boolean cave, int tick) {
        if (size == Quality.MEDIUM.size) {
            return between(world, player, zoom, cave, tick);
        }
        int across = ACROSS * zoom;
        int blocks = Math.max(1, Math.round((float) across / size));
        int repeat = Math.max(1, size / across);
        // Line tiles up with the world, so the land doesn't shimmer while walking
        int half = size / repeat / 2;
        int left = Math.floorDiv(player.getBlockX(), blocks) - half;
        int top = Math.floorDiv(player.getBlockZ(), blocks) - half;
        int side = size / repeat;
        ServerLevel level = player.level();
        int[] land = cave ? cave(level, left, top, side, blocks, player.getBlockY(), tick) : world.paint(level, left, top, side, side, blocks);
        for (int i = 0; i < land.length; i++) {
            if (land[i] < 0) {
                land[i] = UNKNOWN;
            }
        }
        int[] tiles = land;
        if (repeat > 1) {
            tiles = new int[size * size];
            for (int row = 0; row < size; row++) {
                int from = row / repeat * side;
                for (int column = 0; column < size; column++) {
                    tiles[row * size + column] = land[from + column / repeat];
                }
            }
        }
        return new Land(tiles, left * blocks, top * blocks, (double) repeat / blocks);
    }

    /**
     * The medium picture's tiles don't fit whole blocks: three tiles are two blocks across, or four or eight further away.
     * So this takes the land in cells of one or two blocks and mixes them by how much of each lies in a tile.
     */
    private Land between(WorldMap world, ServerPlayer player, int zoom, boolean cave, int tick) {
        int size = Quality.MEDIUM.size;
        int blocks = Math.max(1, zoom / 2);
        int thirds = zoom == 1 ? 2 : 4; // of a cell, in one tile
        // Lined up with the world here too
        int left = Math.floorDiv(player.getBlockX() * 3, thirds * blocks) - size / 2;
        int top = Math.floorDiv(player.getBlockZ() * 3, thirds * blocks) - size / 2;
        int west = Math.floorDiv(left * thirds, 3);
        int north = Math.floorDiv(top * thirds, 3);
        int side = size * thirds / 3 + 2;
        ServerLevel level = player.level();
        int[] land = cave ? cave(level, west, north, side, blocks, player.getBlockY(), tick) : world.paint(level, west, north, side, side, blocks);
        int[] tiles = new int[size * size];
        for (int row = 0; row < size; row++) {
            int down = (top + row) * thirds - north * 3;
            int upper = Math.min(thirds, 3 - down % 3);
            for (int column = 0; column < size; column++) {
                int over = (left + column) * thirds - west * 3;
                int near = Math.min(thirds, 3 - over % 3);
                int at = down / 3 * side + over / 3;
                tiles[row * size + column] = mix(land, at, side, near, thirds - near, upper, thirds - upper);
            }
        }
        return new Land(tiles, left * thirds * blocks / 3.0, top * thirds * blocks / 3.0, 3.0 / (thirds * blocks));
    }

    /** Up to two by two cells, each counting as much as the part of it in the tile. Land nobody has seen doesn't count. */
    private static int mix(int[] land, int at, int side, int near, int far, int upper, int lower) {
        int r = 0;
        int g = 0;
        int b = 0;
        int seen = 0;
        for (int i = 0; i < 4; i++) {
            int share = ((i & 1) == 0 ? near : far) * (i < 2 ? upper : lower);
            if (share == 0) {
                continue;
            }
            int color = land[at + (i & 1) + (i < 2 ? 0 : side)];
            if (color >= 0) {
                r += (color >> 16 & 255) * share;
                g += (color >> 8 & 255) * share;
                b += (color & 255) * share;
                seen += share;
            }
        }
        return seen == 0 ? UNKNOWN : r / seen << 16 | g / seen << 8 | b / seen;
    }

    /** The simple picture that lies under the real one. */
    int[] backup(WorldMap world, ServerPlayer player, Settings.Choice choice, int tick) {
        return land(world, player, Quality.LOW.size, choice.zoom(), inCave(player.level(), player, tick), tick).tiles();
    }

    int[] paint(WorldMap world, Faces faces, List<Waypoints.Point> points, ServerPlayer player, Settings.Choice choice, int tick) {
        int size = choice.quality().size;
        ServerLevel level = player.level();
        Land land = land(world, player, size, choice.zoom(), inCave(level, player, tick), tick);
        int[] tiles = land.tiles();
        double left = land.left();
        double top = land.top();
        double scale = land.scale();
        Markers markers = new Markers(tiles, size, size, choice.quality());
        // The lowest quality has too few tiles for a face
        boolean heads = choice.miniFaces() && choice.quality() != Quality.LOW;
        creatures(tiles, size, left, top, scale, player, heads ? markers : null);
        if (choice.points()) {
            for (Waypoints.Point point : points) {
                if (point.dimension().equals(MapScreen.dimension(player))) {
                    // Further away than the map reaches: show which way it is, at the edge
                    double dx = (point.x() + .5 - left) * scale - size / 2.0;
                    double dy = (point.z() + .5 - top) * scale - size / 2.0;
                    double reach = size / 2.0 - (choice.quality().fine() ? 6 : choice.quality() == Quality.NORMAL ? 4 : 2.5);
                    double away = choice.round() ? Math.hypot(dx, dy) : Math.max(Math.abs(dx), Math.abs(dy));
                    double shrink = away > reach ? reach / away : 1;
                    markers.waypoint((int) Math.floor(size / 2.0 + dx * shrink), (int) Math.floor(size / 2.0 + dy * shrink), point);
                }
            }
        }
        // Players last, so they are never hidden under anything
        for (ServerPlayer other : level.players()) {
            if (shows(player, other)) {
                int x = (int) Math.floor((other.getX() - left) * scale);
                int y = (int) Math.floor((other.getZ() - top) * scale);
                Faces.Face face = heads ? faces.of(other.getGameProfile()) : null;
                if (face == null) {
                    markers.friend(x, y, other.getGameProfile().name());
                } else {
                    markers.face(x, y, fit(face, size), Markers.WHITE);
                }
            }
        }
        return tiles;
    }

    private static Faces.Face fit(Faces.Face face, int size) {
        return size == Quality.HIGH.size ? face
            : size == Quality.MEDIUM.size ? MIDDLE.computeIfAbsent(face, f -> f.shrink(MEDIUM_FACE)) : SMALL.computeIfAbsent(face, f -> f.shrink(SMALL_FACE));
    }

    private boolean inCave(ServerLevel level, ServerPlayer player, int tick) {
        if (!underground(level, player)) {
            darkSince = Integer.MIN_VALUE;
            return false;
        }
        if (darkSince == Integer.MIN_VALUE) {
            darkSince = tick;
        }
        return level.dimensionType().hasCeiling() || tick - darkSince >= CAVE_TICKS;
    }

    private static boolean underground(ServerLevel level, ServerPlayer player) {
        if (level.dimensionType().hasCeiling()) {
            return true;
        }
        BlockPos eyes = BlockPos.containing(player.getEyePosition());
        return level.dimensionType().hasSkyLight() && level.getBrightness(LightLayer.SKY, eyes) == 0
            && level.getHeight(Heightmap.Types.WORLD_SURFACE, eyes.getX(), eyes.getZ()) > eyes.getY() + 1;
    }

    private int[] cave(ServerLevel level, int left, int top, int side, int blocks, int feet, int tick) {
        if (level != floorLevel || feet != floorFeet) {
            floors.clear();
            floorLevel = level;
            floorFeet = feet;
        } else {
            floors.values().removeIf(floor -> tick - floor.tick() >= FLOOR_TICKS);
        }
        LandPainter painter = new LandPainter(level);
        int[] tiles = new int[side * side];
        for (int i = 0; i < tiles.length; i++) {
            int x = (left + i % side) * blocks;
            int z = (top + i / side) * blocks;
            // Chunks that aren't loaded are remembered as null for a moment too
            Floor floor = floors.get(WorldMap.key(x >> 4, z >> 4));
            if (floor == null) {
                floor = new Floor(tick, painter.floor(x >> 4, z >> 4, feet));
                floors.put(WorldMap.key(x >> 4, z >> 4), floor);
            }
            short color = floor.tiles() == null ? 0 : floor.tiles()[(z & 15) << 4 | x & 15];
            tiles[i] = color == 0 ? -1 : LandPainter.unpack(color);
        }
        return tiles;
    }

    private static void creatures(int[] tiles, int size, double left, double top, double scale, ServerPlayer viewer, Markers markers) {
        double reach = size / scale / 2 + 2;
        AABB area = viewer.getBoundingBox().inflate(reach, 24, reach);
        List<LivingEntity> near = viewer.level().getEntitiesOfClass(LivingEntity.class, area,
            e -> e != viewer && e.isAlive() && !e.isInvisible() && !e.isSpectator() && !(e instanceof ArmorStand));
        if (markers != null) {
            near.removeIf(entity -> entity instanceof Player);
            near = Faces.thin(near, viewer, e -> (int) Math.floor((e.getX() - left) * scale), e -> (int) Math.floor((e.getZ() - top) * scale),
                SMALL_FACE, MOST_FACES);
        }
        for (LivingEntity entity : near) {
            Faces.Face face = markers == null ? null : Faces.of(entity.getType());
            if (face != null) {
                markers.face((int) Math.floor((entity.getX() - left) * scale), (int) Math.floor((entity.getZ() - top) * scale), fit(face, size),
                    entity instanceof Enemy ? Markers.RED : Markers.BLACK);
            } else if (!(entity instanceof Player)) {
                dot(tiles, size, left, top, scale, entity, entity instanceof Enemy ? HOSTILE : CREATURE);
            }
        }
    }

    /** Whether one player's maps show another: not while they crouch or hide, or outside the viewer's render distance. */
    static boolean shows(ServerPlayer viewer, ServerPlayer other) {
        return other != viewer && other.isAlive() && !other.isInvisible() && !other.isSpectator() && !other.isShiftKeyDown() && !other.isCrouching()
            && viewer.getChunkTrackingView().contains(other.chunkPosition());
    }

    /** A small outlined diamond, or with bigger tiles just two by two of them, or one. */
    private static void dot(int[] tiles, int size, double left, double top, double scale, LivingEntity entity, int color) {
        int column = (int) Math.floor((entity.getX() - left) * scale);
        int row = (int) Math.floor((entity.getZ() - top) * scale);
        boolean sharp = size >= Quality.MEDIUM.size;
        int from = sharp ? -2 : size == Quality.LOW.size ? 0 : -1;
        for (int dy = from; dy <= (sharp ? 2 : 0); dy++) {
            for (int dx = from; dx <= (sharp ? 2 : 0); dx++) {
                int away = Math.abs(dx) + Math.abs(dy);
                int x = column + dx;
                int y = row + dy;
                if (x >= 0 && y >= 0 && x < size && y < size && (!sharp || away <= 2)) {
                    tiles[y * size + x] = sharp && away == 2 ? OUTLINE : color;
                }
            }
        }
    }
}
