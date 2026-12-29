package yousef.minimap;

import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import java.awt.image.BufferedImage;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.ToIntFunction;
import javax.imageio.ImageIO;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;

/** The small faces on the maps. Mobs have theirs in the mod, and a player's is cut out of their skin. */
final class Faces {
    /** Colours row by row, -1 where nothing is drawn. */
    record Face(int width, int[] colors) {
        /** How far apart two colours are, squared, for one to count twice. */
        private static final double STANDS_OUT = 10000;

        int height() {
            return colors.length / width;
        }

        /**
         * The same face for a map with bigger tiles, where eight of its colours have to fit into so many. The further a
         * colour is from the face's usual one the more it counts, or eyes and mouths would blur away.
         */
        Face shrink(int eight) {
            if (eight >= 8) {
                return this;
            }
            int across = Math.max(1, Math.round(width * eight / 8f));
            int down = Math.max(1, Math.round(height() * eight / 8f));
            int[] small = new int[across * down];
            int usual = usual();
            for (int i = 0; i < small.length; i++) {
                double left = (double) (i % across) * width / across;
                double right = (double) (i % across + 1) * width / across;
                double top = (double) (i / across) * height() / down;
                double bottom = (double) (i / across + 1) * height() / down;
                double r = 0;
                double g = 0;
                double b = 0;
                double drawn = 0;
                double all = 0;
                for (int y = (int) top; y < Math.min(height(), Math.ceil(bottom)); y++) {
                    for (int x = (int) left; x < Math.min(width, Math.ceil(right)); x++) {
                        int color = colors[y * width + x];
                        if (color >= 0) {
                            double share = (Math.min(right, x + 1) - Math.max(left, x)) * (Math.min(bottom, y + 1) - Math.max(top, y));
                            drawn += share;
                            share *= 1 + apart(color, usual) / STANDS_OUT;
                            r += (color >> 16 & 255) * share;
                            g += (color >> 8 & 255) * share;
                            b += (color & 255) * share;
                            all += share;
                        }
                    }
                }
                small[i] = drawn * 2 < (right - left) * (bottom - top) ? -1
                    : (int) (r / all) << 16 | (int) (g / all) << 8 | (int) (b / all);
            }
            return new Face(across, small);
        }

        /** The middle one of its colours, for red, green and blue each. */
        private int usual() {
            int[] drawn = Arrays.stream(colors).filter(color -> color >= 0).toArray();
            int usual = 0;
            for (int shift = 0; shift <= 16; shift += 8) {
                int part = shift;
                usual |= Arrays.stream(drawn).map(color -> color >> part & 255).sorted().skip(drawn.length / 2).findFirst().orElse(0) << part;
            }
            return usual;
        }

        private static double apart(int one, int other) {
            int r = (one >> 16 & 255) - (other >> 16 & 255);
            int g = (one >> 8 & 255) - (other >> 8 & 255);
            int b = (one & 255) - (other & 255);
            return r * r + g * g + b * b;
        }
    }

    private static final String SKINS = "textures.minecraft.net";
    private static final int BIGGEST_SKIN = 1 << 20;
    private static final long TRY_AGAIN = 60_000;
    private static final Map<EntityType<?>, Face> MOBS = new IdentityHashMap<>();

    static {
        try (InputStream in = Faces.class.getResourceAsStream("/bedrockmap/faces.txt");
             BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            for (String line; (line = reader.readLine()) != null;) {
                String[] p = line.split(" ");
                int[] colors = new int[p[2].length() / 6];
                for (int i = 0; i < colors.length; i++) {
                    String color = p[2].substring(i * 6, i * 6 + 6);
                    colors[i] = color.startsWith(".") ? -1 : Integer.parseInt(color, 16);
                }
                BuiltInRegistries.ENTITY_TYPE.getOptional(Identifier.withDefaultNamespace(p[0]))
                    .ifPresent(type -> MOBS.put(type, new Face(Integer.parseInt(p[1]), colors)));
            }
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Finished skins by address. */
    private final Map<String, Face> players = new ConcurrentHashMap<>();
    /** Addresses that were asked for, and when. Only touched on the server thread. */
    private final Map<String, Long> asked = new HashMap<>();
    private HttpClient web;

    /**
     * The mobs to draw a face for, the nearest last so they end up on top. A herd standing on the same few tiles gets one.
     */
    static List<LivingEntity> thin(List<LivingEntity> found, Entity viewer, ToIntFunction<Entity> x, ToIntFunction<Entity> y, int apart, int most) {
        found.sort(Comparator.comparingDouble(mob -> mob.distanceToSqr(viewer)));
        List<LivingEntity> drawn = new ArrayList<>();
        for (LivingEntity mob : found) {
            boolean crowded = false;
            for (LivingEntity other : drawn) {
                if (other.getType() == mob.getType() && Math.abs(x.applyAsInt(other) - x.applyAsInt(mob)) < apart
                    && Math.abs(y.applyAsInt(other) - y.applyAsInt(mob)) < apart) {
                    crowded = true;
                    break;
                }
            }
            if (!crowded) {
                drawn.add(mob);
                if (drawn.size() == most) {
                    break;
                }
            }
        }
        return drawn.reversed();
    }

    static Face of(EntityType<?> type) {
        return MOBS.get(type);
    }

    /** A player's face, or null while the skin is still on its way or if there is none. */
    Face of(GameProfile profile) {
        String address = address(profile);
        if (address == null) {
            return null;
        }
        Face face = players.get(address);
        long now = System.currentTimeMillis();
        if (face == null && now - asked.getOrDefault(address, 0L) > TRY_AGAIN) {
            asked.put(address, now);
            fetch(address);
        }
        return face;
    }

    /** Where the player's skin is. Only Minecraft's own skin server is ever asked. */
    static String address(GameProfile profile) {
        for (Property property : profile.properties().get("textures")) {
            try {
                String json = new String(Base64.getDecoder().decode(property.value()), StandardCharsets.UTF_8);
                URI skin = URI.create(JsonParser.parseString(json).getAsJsonObject().getAsJsonObject("textures").getAsJsonObject("SKIN").get("url").getAsString());
                if (SKINS.equals(skin.getHost()) && skin.getPath().matches("/texture/[0-9a-fA-F]+")) {
                    return "https://" + SKINS + skin.getPath();
                }
            } catch (RuntimeException e) {
                // No skin in there
            }
        }
        return null;
    }

    private void fetch(String address) {
        if (web == null) {
            web = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
        }
        web.sendAsync(HttpRequest.newBuilder(URI.create(address)).timeout(Duration.ofSeconds(15)).build(), HttpResponse.BodyHandlers.ofByteArray())
            .thenAccept(answer -> {
                Face face = answer.statusCode() == 200 && answer.body().length <= BIGGEST_SKIN ? cut(answer.body()) : null;
                if (face != null) {
                    players.put(address, face);
                }
            });
    }

    /** The front of the head with the hat layer over it, or null if this isn't a skin. */
    static Face cut(byte[] png) {
        BufferedImage skin;
        try {
            skin = ImageIO.read(new ByteArrayInputStream(png));
        } catch (IOException e) {
            return null;
        }
        if (skin == null || skin.getWidth() < 64 || skin.getWidth() > 1024 || skin.getWidth() % 64 != 0 || skin.getHeight() < skin.getWidth() / 2) {
            return null;
        }
        int scale = skin.getWidth() / 64;
        int[] colors = new int[64];
        for (int i = 0; i < 64; i++) {
            int x = i % 8;
            int y = 8 + i / 8;
            int hat = skin.getRGB((40 + x) * scale + scale / 2, y * scale + scale / 2);
            colors[i] = (hat >>> 24 > 127 ? hat : skin.getRGB((8 + x) * scale + scale / 2, y * scale + scale / 2)) & 0xFFFFFF;
        }
        return new Face(8, colors);
    }
}
