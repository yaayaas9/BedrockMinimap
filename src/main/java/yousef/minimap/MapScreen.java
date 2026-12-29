package yousef.minimap;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import org.geysermc.cumulus.form.CustomForm;
import org.geysermc.cumulus.form.Form;
import org.geysermc.cumulus.form.SimpleForm;
import org.geysermc.geyser.GeyserImpl;
import org.geysermc.geyser.session.GeyserSession;

/** The full-size map. It is an ordinary Bedrock menu that the resource pack lays out differently. */
final class MapScreen {
    /** The screen is a grid of square cells. Each is a button showing its own piece of the map. */
    static final int COLUMNS = 13;
    static final int ROWS = 7;
    /** The pack looks for this at the start of the title. */
    static final String MARK = "bmap:";
    /** Mobs in caves only show when they are this close to the player's height. */
    private static final int NEAR = 24;
    /** Two faces of the same kind are at least this many tiles apart. */
    private static final int APART = 7;
    private static final int MOST = 200;
    /** Further from the middle than this, a cross shows where the middle is. */
    private static final int OFF_CENTRE = 10;
    private static final int UNEXPLORED = 0x0C0C0E;
    /** Blocks per tile, except 0, which is two tiles per block. */
    private static final int[] BLOCKS = {0, 1, 2, 4, 8};
    static final int ZOOMS = BLOCKS.length;
    static final int USUAL_ZOOM = 1;
    private static final String LETTERS = "Letters on the map, one or two of A-Z and 0-9";
    private static final String[] DIRECTIONS = {"north", "north-east", "east", "south-east", "south", "south-west", "west", "north-west"};
    /** Goes after the mark for the light picture, which has tiles twice as big. */
    private static final String LIGHT_MARK = "light:";
    private static final String[] ZOOM_NAMES = {"Closest", "Close", "Middle", "Far", "Farthest"};
    /** These buttons come after the map cells. The pack gives them their own bar, icons and controller shortcuts. */
    private enum Tool {
        ZOOM_OUT("Zoom out"), ZOOM_IN("Zoom in"), FIND_ME("Find me"), WAYPOINTS("Waypoints"), FACES("Faces: off"), CLOSE("Close");

        final String words;

        Tool(String words) {
            this.words = words;
        }
    }

    private static final class View {
        String dimension = "";
        int x;
        int z;
        int zoom;
        boolean sharp;
        boolean faces;

        View(Settings.Choice choice) {
            zoom = choice.mapZoom();
            sharp = choice.mapSharp();
            faces = choice.faces();
        }

        /** Tiles along the side of one button. */
        int cell() {
            return sharp ? 32 : 16;
        }

        int width() {
            return COLUMNS * cell();
        }

        int height() {
            return ROWS * cell();
        }

        /** Blocks per tile, or 0 for two tiles per block. */
        int blocks() {
            return sharp ? BLOCKS[zoom] : Math.max(1, BLOCKS[zoom] * 2);
        }
    }

    private final WorldMap map;
    private final Waypoints waypoints;
    private final Settings settings;
    private final Faces faces = new Faces();
    private final Map<UUID, View> views = new HashMap<>();

    MapScreen(WorldMap map, Waypoints waypoints, Settings settings) {
        this.map = map;
        this.waypoints = waypoints;
        this.settings = settings;
    }

    Faces faces() {
        return faces;
    }

    /** Gets a skin early, so the face is there when someone opens the map. */
    void meet(ServerPlayer player) {
        faces.of(player.getGameProfile());
    }

    void forget(UUID player) {
        views.remove(player);
    }

    void open(ServerPlayer player) {
        View view = new View(settings.get(player.getUUID()));
        views.put(player.getUUID(), view);
        centre(view, player);
        show(player, view);
    }

    private static void centre(View view, ServerPlayer player) {
        view.dimension = dimension(player);
        view.x = player.getBlockX();
        view.z = player.getBlockZ();
    }

    static String dimension(ServerPlayer player) {
        return player.level().dimension().identifier().toString();
    }

    /** Which tile a block falls on. */
    private static int tile(int block, View view) {
        int blocks = view.blocks();
        return blocks == 0 ? block * 2 : Math.floorDiv(block, blocks);
    }

    private static int block(int tile, View view) {
        int blocks = view.blocks();
        return blocks == 0 ? Math.floorDiv(tile, 2) : tile * blocks + blocks / 2;
    }

    private void show(ServerPlayer player, View view) {
        if (!view.dimension.equals(dimension(player))) {
            centre(view, player); // went through a portal with the map open
        }
        int[] tiles = picture(player, view);
        SimpleForm.Builder form = SimpleForm.builder()
            .title(MARK + (view.sharp ? "" : LIGHT_MARK) + place(view.dimension) + "   X: " + view.x + "  Z: " + view.z + "   Zoom: " + ZOOM_NAMES[view.zoom]);
        for (int i = 0; i < COLUMNS * ROWS; i++) {
            form.button(piece(tiles, i % COLUMNS, i / COLUMNS, view.cell()));
        }
        for (Tool tool : Tool.values()) {
            form.button(tool == Tool.FACES && view.faces ? "Faces: on" : tool.words);
        }
        send(player, form.validResultHandler(response -> later(player, p -> press(p, view, response.clickedButtonId()))).build());
    }

    int[] picture(ServerPlayer player, View view) {
        int across = view.width();
        int down = view.height();
        int left = tile(view.x, view) - across / 2;
        int top = tile(view.z, view) - down / 2;
        int[] tiles;
        if (view.blocks() == 0) {
            int fromX = Math.floorDiv(left, 2);
            int fromZ = Math.floorDiv(top, 2);
            int width = across / 2 + 2;
            int[] half = map.paint(player.level(), fromX, fromZ, width, down / 2 + 2, 1);
            tiles = new int[across * down];
            for (int i = 0; i < tiles.length; i++) {
                tiles[i] = half[(Math.floorDiv(top + i / across, 2) - fromZ) * width + Math.floorDiv(left + i % across, 2) - fromX];
            }
        } else {
            tiles = map.paint(player.level(), left, top, across, down, view.blocks());
        }
        Markers markers = new Markers(tiles, across, down, view.sharp ? Quality.HIGH : Quality.NORMAL);
        if (view.faces) {
            mobs(player, view, markers, left, top);
        }
        for (Waypoints.Point point : waypoints.of(player.getUUID())) {
            if (point.dimension().equals(view.dimension)) {
                int x = tile(point.x(), view) - left;
                int y = tile(point.z(), view) - top;
                markers.waypoint(x, y, point);
                markers.name(x, y, view.sharp ? 4 : 2, Markers.nameColor(point), point.name());
            }
        }
        for (ServerPlayer other : player.level().players()) {
            if (MapPainter.shows(player, other)) {
                int x = tile(other.getBlockX(), view) - left;
                int y = tile(other.getBlockZ(), view) - top;
                Faces.Face face = view.faces ? faces.of(other.getGameProfile()) : null;
                if (face == null) {
                    markers.friend(x, y, other.getGameProfile().name());
                } else {
                    markers.face(x, y, face, Markers.WHITE);
                }
                markers.name(x, y, face != null ? 5 : view.sharp ? 4 : 2, Markers.WHITE, other.getGameProfile().name());
            }
        }
        int x = tile(player.getBlockX(), view) - left;
        int y = tile(player.getBlockZ(), view) - top;
        if (Math.max(Math.abs(x - across / 2), Math.abs(y - down / 2)) > OFF_CENTRE) {
            markers.cross(across / 2, down / 2);
        }
        markers.arrow(x, y, player.getYRot());
        markers.name(x, y, view.sharp ? 4 : 3, Markers.WHITE, "You");
        markers.names();
        return tiles;
    }

    /** Mobs in loaded land: those under the open sky, and those about as high as the player. */
    private static void mobs(ServerPlayer player, View view, Markers markers, int left, int top) {
        int blocks = Math.max(1, view.blocks());
        double acrossX = view.width() * blocks / 2.0 + 8;
        double acrossZ = view.height() * blocks / 2.0 + 8;
        ServerLevel level = player.level();
        AABB area = new AABB(view.x - acrossX, level.getMinY() - 64, view.z - acrossZ, view.x + acrossX, level.getMaxY() + 64, view.z + acrossZ);
        List<LivingEntity> found = new ArrayList<>(level.getEntitiesOfClass(LivingEntity.class, area, mob -> !(mob instanceof Player)
            && mob.isAlive() && !mob.isInvisible() && Faces.of(mob.getType()) != null
            && player.getChunkTrackingView().contains(mob.chunkPosition())
            && (Math.abs(mob.getY() - player.getY()) <= NEAR || level.canSeeSky(mob.blockPosition()))));
        for (LivingEntity mob : Faces.thin(found, player, e -> tile(e.getBlockX(), view), e -> tile(e.getBlockZ(), view), APART, MOST)) {
            markers.face(tile(mob.getBlockX(), view) - left, tile(mob.getBlockZ(), view) - top, Faces.of(mob.getType()),
                mob instanceof Enemy ? Markers.RED : Markers.BLACK);
        }
    }

    static String piece(int[] tiles, int column, int row, int cell) {
        StringBuilder out = new StringBuilder(cell * (cell + 1));
        for (int y = 0; y < cell; y++) {
            if (y > 0) {
                out.append('\n');
            }
            for (int x = 0; x < cell; x++) {
                int color = tiles[(row * cell + y) * COLUMNS * cell + column * cell + x];
                out.append(Palette.tile(color == -1 ? UNEXPLORED : color));
            }
        }
        return out.toString();
    }

    private void press(ServerPlayer player, View view, int cell) {
        if (cell < COLUMNS * ROWS) {
            // Clicked on the map: bring that spot to the middle
            int side = view.cell();
            int x = tile(view.x, view) - view.width() / 2 + cell % COLUMNS * side + side / 2;
            int z = tile(view.z, view) - view.height() / 2 + cell / COLUMNS * side + side / 2;
            view.x = block(x, view);
            view.z = block(z, view);
            show(player, view);
            return;
        }
        switch (Tool.values()[cell - COLUMNS * ROWS]) {
            case ZOOM_IN -> zoom(player, view, -1);
            case ZOOM_OUT -> zoom(player, view, 1);
            case FIND_ME -> centre(view, player);
            case WAYPOINTS -> {
                list(player, view, "");
                return;
            }
            case FACES -> {
                view.faces = !view.faces;
                settings.set(player.getUUID(), settings.get(player.getUUID()).withFaces(view.faces)); // for next time
            }
            case CLOSE -> {
                return;
            }
        }
        show(player, view);
    }

    private void zoom(ServerPlayer player, View view, int change) {
        view.zoom = Math.clamp(view.zoom + change, 0, ZOOMS - 1);
        Settings.Choice choice = settings.get(player.getUUID());
        if (choice.mapZoom() != view.zoom) {
            settings.set(player.getUUID(), choice.withMap(choice.mapSharp(), view.zoom)); // for next time
        }
    }

    private void list(ServerPlayer player, View view, String problem) {
        // The nearest first, and those in other dimensions last
        List<Waypoints.Point> points = new ArrayList<>(waypoints.of(player.getUUID()));
        points.sort(Comparator.comparingDouble(point -> away(player, point)));
        List<Consumer<ServerPlayer>> actions = new ArrayList<>();
        SimpleForm.Builder form = SimpleForm.builder().title("Waypoints")
            .content(problem + (points.isEmpty() ? "You have no waypoints yet." : "Pick one to see it on the map, change how it looks or delete it."));
        form.button("Back to the map");
        actions.add(p -> show(p, view));
        form.button("Add one where I am");
        actions.add(p -> add(p, view, "", Typed.at(p.getBlockX(), p.getBlockY(), p.getBlockZ())));
        if (view.dimension.equals(dimension(player)) && (view.x != player.getBlockX() || view.z != player.getBlockZ())) {
            form.button("Add one at the middle of the map\n" + view.x + ", " + view.z);
            actions.add(p -> add(p, view, "", Typed.at(view.x, ground(p, view), view.z)));
        }
        for (Waypoints.Point point : points) {
            form.button(point.name() + "\n" + where(player, point));
            actions.add(p -> one(p, view, point));
        }
        send(player, form.validResultHandler(response -> later(player, actions.get(response.clickedButtonId()))).build());
    }

    private static double away(ServerPlayer player, Waypoints.Point point) {
        return point.dimension().equals(dimension(player)) ? Math.hypot(point.x() - player.getX(), point.z() - player.getZ()) : Double.MAX_VALUE;
    }

    /** "120 blocks north-east", or its dimension if the player isn't there. */
    static String where(ServerPlayer player, Waypoints.Point point) {
        if (!point.dimension().equals(dimension(player))) {
            return "In the " + place(point.dimension());
        }
        long blocks = Math.round(away(player, point));
        if (blocks < 5) {
            return "Right here";
        }
        double angle = Math.toDegrees(Math.atan2(point.x() + .5 - player.getX(), player.getZ() - point.z() - .5));
        return blocks + " blocks " + DIRECTIONS[Math.floorMod(Math.round(angle / 45), 8)];
    }

    /** The height of the land in the middle of the map, or the player's own if it isn't loaded. */
    private static int ground(ServerPlayer player, View view) {
        ServerLevel level = player.level();
        LevelChunk chunk = level.dimensionType().hasCeiling() ? null : level.getChunkSource().getChunkNow(view.x >> 4, view.z >> 4);
        return chunk == null ? player.getBlockY() : chunk.getHeight(Heightmap.Types.WORLD_SURFACE, view.x & 15, view.z & 15) + 1;
    }

    /** What is in the boxes of the form for a new waypoint. */
    private record Typed(String name, String letters, String x, String y, String z, int color, int ink) {
        static Typed at(int x, int y, int z) {
            return new Typed("", "", String.valueOf(x), String.valueOf(y), String.valueOf(z), 0, 0);
        }
    }

    /** After a mistake the boxes start with what was typed. */
    private void add(ServerPlayer player, View view, String problem, Typed typed) {
        send(player, CustomForm.builder().title("New waypoint")
            .label(problem + "Give it a name. The numbers are where it goes.")
            .input("Name", "Home", typed.name())
            .input(LETTERS, "From the name", typed.letters())
            .input("X", "0", typed.x())
            .input("Y", "64", typed.y())
            .input("Z", "0", typed.z())
            .dropdown("Colour", colors("Automatic"), typed.color())
            .dropdown("Colour of the letters", colors("Automatic"), typed.ink())
            .validResultHandler(response -> {
                Typed now = new Typed(text(response.asInput(1)), text(response.asInput(2)), text(response.asInput(3)), text(response.asInput(4)),
                    text(response.asInput(5)), response.asDropdown(6), response.asDropdown(7));
                later(player, p -> {
                    int atX;
                    int atY;
                    int atZ;
                    try {
                        atX = number(now.x());
                        atY = number(now.y());
                        atZ = number(now.z());
                    } catch (NumberFormatException e) {
                        add(p, view, "X, Y and Z have to be numbers, like -120.\n\n", now);
                        return;
                    }
                    if (waypoints.add(p.getUUID(), now.name(), dimension(p), atX, atY, atZ, now.color() - 1, now.ink() - 1, now.letters())) {
                        view.dimension = dimension(p);
                        view.x = atX;
                        view.z = atZ;
                        show(p, view);
                    } else {
                        list(p, view, "You already have " + Waypoints.LIMIT + " waypoints, which is the most. Delete one first.\n\n");
                    }
                });
            }).build());
    }

    private static String text(String answer) {
        return answer == null ? "" : answer.strip();
    }

    /** A block position, also from "12.7", and never outside the world. */
    private static int number(String text) {
        double value = Double.parseDouble(text);
        if (!Double.isFinite(value)) {
            throw new NumberFormatException(text);
        }
        return (int) Math.floor(Math.clamp(value, -30_000_000, 30_000_000));
    }

    private static List<String> colors(String first) {
        List<String> names = new ArrayList<>();
        if (first != null) {
            names.add(first);
        }
        names.addAll(List.of(Markers.COLOR_NAMES));
        return names;
    }

    private void restyle(ServerPlayer player, View view, Waypoints.Point point) {
        send(player, CustomForm.builder().title(point.name())
            .dropdown("Colour", colors(null), Math.floorMod(point.color(), Markers.COLOR_NAMES.length))
            .dropdown("Colour of the letters", colors("Automatic"), point.ink() < 0 ? 0 : 1 + point.ink() % Markers.COLOR_NAMES.length)
            .input(LETTERS, "From the name", point.letters())
            .validResultHandler(response -> later(player, p -> {
                waypoints.restyle(p.getUUID(), point, response.asDropdown(0), response.asDropdown(1) - 1, text(response.asInput(2)));
                list(p, view, "");
            })).build());
    }

    private void one(ServerPlayer player, View view, Waypoints.Point point) {
        send(player, SimpleForm.builder().title(point.name())
            .content(where(player, point) + "\n" + point.x() + ", " + point.y() + ", " + point.z())
            .button("Show on the map").button("Change colours and letters").button("Delete").button("Back")
            .validResultHandler(response -> later(player, p -> {
                switch (response.clickedButtonId()) {
                    case 0 -> {
                        if (point.dimension().equals(dimension(p))) {
                            view.dimension = point.dimension();
                            view.x = point.x();
                            view.z = point.z();
                            show(p, view);
                        } else {
                            p.sendSystemMessage(net.minecraft.network.chat.Component.literal(
                                "That one is in the " + place(point.dimension()) + ". Go there to see it on the map."));
                        }
                    }
                    case 1 -> restyle(p, view, point);
                    case 2 -> {
                        waypoints.remove(p.getUUID(), point);
                        list(p, view, "");
                    }
                    default -> list(p, view, "");
                }
            })).build());
    }

    private static String place(String dimension) {
        return switch (dimension) {
            case "minecraft:overworld" -> "Overworld";
            case "minecraft:the_nether" -> "Nether";
            case "minecraft:the_end" -> "End";
            default -> dimension.substring(dimension.indexOf(':') + 1);
        };
    }

    private static void send(ServerPlayer player, Form form) {
        GeyserSession session = GeyserImpl.getInstance().connectionByUuid(player.getUUID());
        if (session != null) {
            session.sendForm(form);
        }
    }

    /** Menu answers arrive on Geyser's thread, and the player may have died or left since. */
    private static void later(ServerPlayer player, Consumer<ServerPlayer> action) {
        MinecraftServer server = player.level().getServer();
        server.execute(() -> {
            ServerPlayer now = server.getPlayerList().getPlayer(player.getUUID());
            if (now != null) {
                action.accept(now);
            }
        });
    }
}
