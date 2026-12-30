package yousef.minimap;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.loader.api.FabricLoader;
import org.geysermc.geyser.api.GeyserApi;
import org.geysermc.geyser.api.event.EventRegistrar;
import org.geysermc.geyser.api.event.lifecycle.GeyserDefineResourcePacksEvent;
import org.geysermc.geyser.api.pack.PackCodec;
import org.geysermc.geyser.api.pack.ResourcePack;
import org.slf4j.Logger;

/** Gives Geyser the resource pack that comes inside this mod, so nobody has to install it by hand. */
final class BedrockPack {
    private static final String FILE = "Bedrock_Minimap.mcpack";
    private final Logger log;
    private boolean listening;

    private BedrockPack(Logger log) {
        this.log = log;
    }

    /** Geyser loads its packs when the server has started, so listening from just before that is early enough. */
    static void register(Logger log) {
        BedrockPack pack = new BedrockPack(log);
        ServerLifecycleEvents.SERVER_STARTING.register(server -> pack.listen());
    }

    private void listen() {
        if (listening) {
            return;
        }
        // Geyser is missing here when its own config could not be read
        if (GeyserApi.api() == null) {
            log.error("Geyser did not start, so Bedrock players won't get the resource pack");
            return;
        }
        GeyserApi.api().eventBus().subscribe(EventRegistrar.of(this), GeyserDefineResourcePacksEvent.class, this::add);
        listening = true;
    }

    private void add(GeyserDefineResourcePacksEvent event) {
        try {
            ResourcePack pack = ResourcePack.create(PackCodec.path(unpack()));
            // A copy in Geyser's packs folder can be from another version than this mod
            if (event.resourcePacks().stream().anyMatch(other -> other.uuid().equals(pack.uuid()))) {
                event.unregister(pack.uuid());
                log.info("{} comes with its mod now, so its copy in Geyser's packs folder can be deleted", pack.manifest().header().name());
            }
            event.register(pack);
            log.info("Added resource pack {} {}", pack.manifest().header().name(), pack.manifest().header().version());
        } catch (IOException | RuntimeException e) {
            log.error("Could not add the resource pack for Bedrock players", e);
        }
    }

    private static Path unpack() throws IOException {
        Path file = FabricLoader.getInstance().getConfigDir().resolve("bedrock-minimap").resolve(FILE);
        try (InputStream in = BedrockPack.class.getResourceAsStream("/" + FILE)) {
            if (in == null) {
                throw new IOException(FILE + " is missing from the mod");
            }
            byte[] pack = in.readAllBytes();
            if (!Files.exists(file) || !Arrays.equals(pack, Files.readAllBytes(file))) {
                Files.createDirectories(file.getParent());
                Files.write(file, pack);
            }
        }
        return file;
    }
}
