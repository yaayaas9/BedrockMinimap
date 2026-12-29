package yousef.minimap;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * Colours for the world map: each block's average texture colour, tinted by its biome, with sunlit and shaded
 * slopes and see-through water. Colours are 16-bit (5 red, 6 green, 5 blue bits) and 0 means unexplored.
 */
final class LandPainter {
    static final short WALL = pack(18, 16, 20);
    private static final int CAVE_DEPTH = 40;

    private record Tint(int grass, int leaves, int water, int dry) {}

    private static final Map<Block, Integer> COLORS = new IdentityHashMap<>();
    private static final Map<Block, Character> TINTED = new IdentityHashMap<>();
    private static final Map<String, Tint> BIOMES = new HashMap<>();
    private static final Tint PLAINS = new Tint(0x91BD59, 0x77AB2F, 0x3F76E4, 0xA37546);
    private static final int NONE = -1;

    static {
        for (String line : lines("blocks.txt")) {
            String[] p = line.split(" ");
            BuiltInRegistries.BLOCK.getOptional(net.minecraft.resources.Identifier.withDefaultNamespace(p[0])).ifPresent(block -> {
                COLORS.put(block, Integer.parseInt(p[1], 16));
                if (!p[2].equals("-")) {
                    TINTED.put(block, p[2].charAt(0));
                }
            });
        }
        for (String line : lines("biomes.txt")) {
            String[] p = line.split(" ");
            BIOMES.put(p[0], new Tint(Integer.parseInt(p[1], 16), Integer.parseInt(p[2], 16), Integer.parseInt(p[3], 16), Integer.parseInt(p[4], 16)));
        }
    }

    private final ServerLevel level;
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
    private int foundY;

    LandPainter(ServerLevel level) {
        this.level = level;
    }

    /** The colours of a loaded chunk seen from above, or null if it isn't loaded. */
    short[] surface(int cx, int cz) {
        LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
        if (chunk == null) {
            return null;
        }
        int[] north = edge(cx, cz - 1, true);
        int[] west = edge(cx - 1, cz, false);
        int[] heights = new int[256];
        short[] out = new short[256];
        for (int i = 0; i < 256; i++) {
            int x = i & 15;
            int z = i >> 4;
            int color = column(chunk, (cx << 4) + x, (cz << 4) + z, chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x, z), level.getMinY());
            int y = heights[i] = foundY;
            if (color == NONE) {
                continue;
            }
            int n = z > 0 ? heights[i - 16] : north == null ? y : north[x];
            int w = x > 0 ? heights[i - 1] : west == null ? y : west[z];
            out[i] = shade(color, y, n, w);
        }
        return out;
    }

    /** The floor around a height, for dimensions with a roof. */
    short[] floor(int cx, int cz, int feet) {
        LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
        if (chunk == null) {
            return null;
        }
        short[] out = new short[256];
        for (int i = 0; i < 256; i++) {
            int x = (cx << 4) + (i & 15);
            int z = (cz << 4) + (i >> 4);
            int y = feet + 2;
            while (y > feet && blocked(chunk, x, y, z)) {
                y--;
            }
            if (blocked(chunk, x, y, z)) {
                out[i] = WALL;
                continue;
            }
            int color = column(chunk, x, z, y, Math.max(level.getMinY(), feet - CAVE_DEPTH));
            if (color != NONE) {
                float light = Math.clamp(1f + (foundY - feet + 1) * .035f, .4f, 1.15f);
                out[i] = scale(color, light);
            }
        }
        return out;
    }

    /** The first thing with a colour at or below a height. Sets foundY to its height. */
    private int column(LevelChunk chunk, int x, int z, int from, int bottom) {
        for (int y = from; y >= bottom; y--) {
            BlockState state = chunk.getBlockState(pos.set(x, y, z));
            if (state.isAir()) {
                continue;
            }
            if (state.getFluidState().is(FluidTags.WATER) && !state.isRedstoneConductor(level, pos)) {
                foundY = y;
                return water(chunk, x, y, z, bottom);
            }
            Integer color = COLORS.get(state.getBlock());
            if (color == null) {
                continue; // grass tufts and other things that would only make the map noisy
            }
            foundY = state.getCollisionShape(level, pos).isEmpty() ? y - 1 : y;
            return tint(chunk, state.getBlock(), color, x, y, z);
        }
        foundY = bottom;
        return NONE;
    }

    private int water(LevelChunk chunk, int x, int top, int z, int bottom) {
        int y = top;
        while (y > bottom && top - y < 24 && chunk.getBlockState(pos.set(x, y, z)).getFluidState().is(FluidTags.WATER)) {
            y--;
        }
        BlockState below = chunk.getBlockState(pos.set(x, y, z));
        int bed = tint(chunk, below.getBlock(), COLORS.getOrDefault(below.getBlock(), 0x868686), x, y, z);
        int water = multiply(0xBCBCBC, biome(chunk, x, top, z).water());
        int depth = top - y;
        float strength = Math.min(.93f, .52f + depth * .045f);
        float dark = 1f - Math.min(.3f, depth * .013f);
        int r = (int) (((water >> 16 & 255) * strength + (bed >> 16 & 255) * (1 - strength)) * dark);
        int g = (int) (((water >> 8 & 255) * strength + (bed >> 8 & 255) * (1 - strength)) * dark);
        int b = (int) (((water & 255) * strength + (bed & 255) * (1 - strength)) * dark);
        return r << 16 | g << 8 | b;
    }

    private int tint(LevelChunk chunk, Block block, int color, int x, int y, int z) {
        Character kind = TINTED.get(block);
        if (kind == null) {
            return color;
        }
        Tint tint = biome(chunk, x, y, z);
        return multiply(color, switch (kind) {
            case 'g' -> tint.grass();
            case 'f' -> tint.leaves();
            case 'w' -> tint.water();
            default -> tint.dry();
        });
    }

    private static Tint biome(LevelChunk chunk, int x, int y, int z) {
        return chunk.getBiome(x, y, z).unwrapKey()
            .map(key -> BIOMES.getOrDefault(key.identifier().toString(), PLAINS)).orElse(PLAINS);
    }

    private boolean blocked(LevelChunk chunk, int x, int y, int z) {
        return chunk.getBlockState(pos.set(x, y, z)).isRedstoneConductor(level, pos);
    }

    /** Heights along the side of the next chunk, so slopes don't break at chunk borders. */
    private int[] edge(int cx, int cz, boolean south) {
        LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
        if (chunk == null) {
            return null;
        }
        int[] heights = new int[16];
        for (int i = 0; i < 16; i++) {
            int x = south ? i : 15;
            int z = south ? 15 : i;
            column(chunk, (cx << 4) + x, (cz << 4) + z, chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x, z), level.getMinY());
            heights[i] = foundY;
        }
        return heights;
    }

    /** Light comes from the north-west, and higher land is a little brighter. */
    private short shade(int color, int y, int north, int west) {
        int slope = Math.clamp(y - north, -4, 4) + Math.clamp(y - west, -4, 4);
        float light = 1f + (slope > 0 ? Math.min(.2f, slope * .06f) : Math.max(-.38f, slope * .075f));
        light *= 1.13f * Math.clamp(1f + (y - 70) * .0022f, .88f, 1.12f);
        return scale(color, light);
    }

    private static short scale(int color, float light) {
        return pack(Math.min(255, (int) ((color >> 16 & 255) * light)), Math.min(255, (int) ((color >> 8 & 255) * light)),
            Math.min(255, (int) ((color & 255) * light)));
    }

    private static int multiply(int a, int b) {
        return (a >> 16 & 255) * (b >> 16 & 255) / 255 << 16 | (a >> 8 & 255) * (b >> 8 & 255) / 255 << 8 | (a & 255) * (b & 255) / 255;
    }

    static short pack(int r, int g, int b) {
        int packed = r >> 3 << 11 | g >> 2 << 5 | b >> 3;
        return (short) (packed == 0 ? 1 : packed);
    }

    static int unpack(short color) {
        int r = color >> 11 & 31;
        int g = color >> 5 & 63;
        int b = color & 31;
        return (r << 3 | r >> 2) << 16 | (g << 2 | g >> 4) << 8 | b << 3 | b >> 2;
    }

    private static Iterable<String> lines(String name) {
        try (BufferedReader in = new BufferedReader(new InputStreamReader(
            LandPainter.class.getResourceAsStream("/bedrockmap/" + name), StandardCharsets.UTF_8))) {
            return in.lines().filter(l -> !l.isBlank()).toList();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
