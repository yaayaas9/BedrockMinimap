package yousef.minimap;

import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;
import org.geysermc.cumulus.form.CustomForm;
import org.geysermc.geyser.GeyserImpl;
import org.geysermc.geyser.session.GeyserSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import yousef.hudshare.TurnAll;

/** A minimap and a world map for Bedrock players: the server draws them and the resource pack shows them. */
public final class BedrockMinimap implements ModInitializer {
    private static final Logger LOG = LoggerFactory.getLogger("Bedrock Minimap");
    private final Settings settings = new Settings(LOG);
    private final Map<UUID, Channel> channels = new HashMap<>();
    private final WorldMap world = new WorldMap(LOG);
    private final Waypoints waypoints = new Waypoints(LOG);
    private final MapScreen screen = new MapScreen(world, waypoints, settings);
    private final Map<UUID, Integer> opening = new HashMap<>();
    /** Players waiting for the menu, with the ticks left. */
    private final Map<UUID, Integer> choosing = new HashMap<>();
    private final Map<UUID, Integer> mapChoosing = new HashMap<>();
    private final Map<UUID, Drawn> drawn = new HashMap<>();
    private boolean broken;

    /** What a player's map was last drawn for. */
    private static final class Drawn {
        final MapPainter painter = new MapPainter();
        long place;
        int backup;
        int[] tiles;
        Settings.Choice choice;
        int tick;
    }

    @Override
    public void onInitialize() {
        BedrockPack.register(LOG);
        CommandRegistrationCallback.EVENT.register((dispatcher, registries, environment) -> {
            var zoom = Commands.literal("zoom");
            for (int blocks : new int[] {1, 2, 4}) {
                zoom.then(Commands.literal(Integer.toString(blocks)).executes(c -> change(c, old -> old.withZoom(blocks))));
            }
            dispatcher.register(Commands.literal("minimap")
                .executes(c -> change(c, old -> old.withOn(!old.on())))
                .then(Commands.literal("on").executes(c -> change(c, old -> old.withOn(true))))
                .then(Commands.literal("off").executes(c -> change(c, old -> old.withOn(false))))
                .then(Commands.literal("custom").executes(this::customize))
                .then(Commands.literal("cus").executes(this::customize))
                .then(zoom));
            dispatcher.register(Commands.literal("map").executes(c -> openMap(c, opening))
                .then(Commands.literal("custom").executes(c -> openMap(c, mapChoosing)))
                .then(Commands.literal("cus").executes(c -> openMap(c, mapChoosing))));
        });
        TurnAll.add("minimap", id -> settings.get(id).on(), (id, on) -> settings.set(id, settings.get(id).withOn(on)));
        ServerLifecycleEvents.SERVER_STARTING.register(server -> {
            Path folder = server.getWorldPath(LevelResource.ROOT);
            settings.load(folder);
            waypoints.load(folder);
            world.open(folder);
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> world.save());
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (entity instanceof ServerPlayer player && channels.containsKey(player.getUUID())) {
                waypoints.add(player.getUUID(), Waypoints.DEATH, MapScreen.dimension(player), player.getBlockX(), player.getBlockY(), player.getBlockZ(), -1);
            }
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> server.execute(() -> {
            drawn.remove(handler.player.getUUID());
            world.forget(handler.player.getUUID());
            screen.forget(handler.player.getUUID());
            opening.remove(handler.player.getUUID());
            choosing.remove(handler.player.getUUID());
            mapChoosing.remove(handler.player.getUUID());
            channels.remove(handler.player.getUUID());
        }));
        ServerTickEvents.END_SERVER_TICK.register(this::tick);
    }

    private int openMap(CommandContext<CommandSourceStack> context, Map<UUID, Integer> waiting) throws CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        if (!channels.containsKey(player.getUUID())) {
            context.getSource().sendFailure(Component.literal("This map is for Bedrock players. On Java, use Xaero's World Map."));
            return 0;
        }
        waiting.put(player.getUUID(), 5); // the chat screen has to close first
        return 1;
    }

    private int customize(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        if (!channels.containsKey(player.getUUID())) {
            context.getSource().sendFailure(Component.literal("This minimap is for Bedrock players. On Java, use Xaero's Minimap."));
            return 0;
        }
        choosing.put(player.getUUID(), 5); // the chat screen has to close first
        return 1;
    }

    private void menu(MinecraftServer server, GeyserSession session, UUID id) {
        Settings.Choice old = settings.get(id);
        session.sendForm(CustomForm.builder().title("Minimap")
            .dropdown("Where to show it", old.left() ? 1 : 0, "Right", "Left")
            .dropdown("Zoom", old.zoom() / 2, "Close, 61 blocks", "Normal, 122 blocks", "Far, 244 blocks")
            .dropdown("Quality", old.quality().ordinal(), Arrays.stream(Quality.values()).map(quality -> quality.words).toArray(String[]::new))
            .dropdown("Shape", old.round() ? 1 : 0, "Square", "Circle")
            .toggle("Show my waypoints", old.points())
            .dropdown("Faces (not on Low quality)", old.miniFaces().ordinal(), Arrays.stream(Settings.MiniFaces.values()).map(faces -> faces.words).toArray(String[]::new))
            .validResultHandler(response -> {
                Settings.Choice picked = new Settings.Choice(true, 1 << response.asDropdown(1), response.asDropdown(0) == 1,
                    Quality.values()[response.asDropdown(2)], response.asDropdown(3) == 1, response.asToggle(4), old.mapSharp(), old.mapZoom(), old.faces(),
                    Settings.MiniFaces.values()[response.asDropdown(5)]);
                // Answers arrive on Geyser's thread
                server.execute(() -> settings.set(id, picked));
            }).build());
    }

    private void mapMenu(MinecraftServer server, GeyserSession session, UUID id) {
        session.sendForm(CustomForm.builder().title("World map")
            .dropdown("Quality", settings.get(id).mapSharp() ? 1 : 0, "Normal", "High")
            .validResultHandler(response -> server.execute(() -> {
                Settings.Choice old = settings.get(id);
                settings.set(id, old.withMap(response.asDropdown(0) == 1, old.mapZoom()));
            })).build());
    }

    private int change(CommandContext<CommandSourceStack> context, UnaryOperator<Settings.Choice> how) throws CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        if (!channels.containsKey(player.getUUID())) {
            context.getSource().sendFailure(Component.literal("This minimap is for Bedrock players. On Java, use Xaero's Minimap."));
            return 0;
        }
        Settings.Choice choice = how.apply(settings.get(player.getUUID()));
        settings.set(player.getUUID(), choice);
        context.getSource().sendSuccess(() -> Component.literal(choice.on()
            ? "Minimap on. It shows " + MapPainter.ACROSS * choice.zoom() + " blocks across."
            : "Minimap off."), false);
        return 1;
    }

    private void tick(MinecraftServer server) {
        if (broken) {
            return;
        }
        try {
            GeyserImpl geyser = GeyserImpl.getInstance();
            if (geyser == null) {
                return;
            }
            world.tick(server.getPlayerList().getPlayers());
            opening.entrySet().removeIf(entry -> {
                entry.setValue(entry.getValue() - 1);
                ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
                if (entry.getValue() <= 0 && player != null) {
                    screen.open(player);
                }
                return entry.getValue() <= 0;
            });
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                UUID id = player.getUUID();
                if (server.getTickCount() % 100 == 0) {
                    screen.meet(player); // Java players too, and again if they change their skin
                }
                GeyserSession session = geyser.connectionByUuid(id);
                if (session == null) {
                    continue; // Java player
                }
                Channel channel = channels.get(id);
                if (channel == null || channel.session != session) {
                    channel = new Channel(session);
                    String model = session.getClientData().getDeviceModel();
                    int memory = (Object) session.getClientData() instanceof DeviceMemory device ? device.minimap$memoryTier() : 0;
                    Quality usual = Quality.usual(session.platform(), model, memory);
                    settings.device(id, usual);
                    LOG.info("{} plays on {} (model {}, memory tier {}), where the minimap starts on {}", player.getGameProfile().name(),
                        session.platform(), model, memory, usual);
                    channels.put(id, channel);
                }
                Integer mapLeft = mapChoosing.computeIfPresent(id, (k, ticks) -> ticks - 1);
                if (mapLeft != null && mapLeft <= 0) {
                    mapChoosing.remove(id);
                    mapMenu(server, session, id);
                }
                Integer left = choosing.computeIfPresent(id, (k, ticks) -> ticks - 1);
                if (left != null && left <= 0) {
                    choosing.remove(id);
                    menu(server, session, id);
                }
                Settings.Choice choice = settings.get(id);
                String head = choice.on() ? MapText.head(choice, player.getYRot()) : MapText.OFF;
                String key = !choice.on() ? null : choice.quality().key;
                Supplier<String> picture = choice.on() ? draw(player, choice, server.getTickCount()) : null;
                Supplier<String> land = choice.on() ? backup(player, choice, server.getTickCount()) : null;
                if (!choice.on()) {
                    drawn.remove(id); // so it is drawn again when it comes back
                }
                Channel target = channel;
                session.ensureInEventLoop(() -> target.tick(head, key, picture, land));
            }
        } catch (LinkageError e) {
            broken = true;
            LOG.error("This Geyser version changed something the minimap needs, so it is off", e);
        }
    }

    /** Turning the tiles into text is left to the player's own Geyser thread, so it doesn't slow the server down. */
    private Supplier<String> backup(ServerPlayer player, Settings.Choice choice, int tick) {
        Drawn last = drawn.computeIfAbsent(player.getUUID(), k -> new Drawn());
        if (tick - last.backup < Channel.BACKUP_TICKS) {
            return null;
        }
        last.backup = tick;
        int[] tiles = last.painter.backup(world, player, choice, tick);
        return () -> MapText.picture(tiles, Quality.LOW.size, choice.round());
    }

    /** The new picture, or null if it isn't time for one yet. */
    private Supplier<String> draw(ServerPlayer player, Settings.Choice choice, int tick) {
        Drawn last = drawn.computeIfAbsent(player.getUUID(), k -> new Drawn());
        long place = player.blockPosition().asLong();
        if (tick - last.tick < (place != last.place ? choice.quality().moving : choice.quality().still)) {
            return null;
        }
        last.place = place;
        last.tick = tick;
        int[] tiles = last.painter.paint(world, screen.faces(), waypoints.of(player.getUUID()), player, choice, tick);
        if (choice.equals(last.choice) && Arrays.equals(tiles, last.tiles)) {
            return null; // nothing on it moved
        }
        last.choice = choice;
        last.tiles = tiles;
        return () -> MapText.picture(tiles, choice.quality().size, choice.round());
    }
}
