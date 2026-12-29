package yousef.minimap;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.server.level.ServerLevel;

/** The chunks where a block has changed since the map last drew them. Only used on the server thread. */
public final class Changes {
    private static final Map<ServerLevel, LongOpenHashSet> CHUNKS = new HashMap<>();

    private Changes() {}

    /** The chunks to the south and east take their shadows from this one's edge. */
    public static void add(ServerLevel level, int x, int z) {
        if (!level.getServer().isSameThread()) {
            return;
        }
        LongOpenHashSet chunks = CHUNKS.computeIfAbsent(level, k -> new LongOpenHashSet());
        chunks.add(WorldMap.key(x >> 4, z >> 4));
        if ((x & 15) == 15) {
            chunks.add(WorldMap.key((x >> 4) + 1, z >> 4));
        }
        if ((z & 15) == 15) {
            chunks.add(WorldMap.key(x >> 4, (z >> 4) + 1));
        }
    }

    /** Takes out one of the nine chunks around the given one, as its number from 0 to 8, or -1 if none changed. */
    static int near(ServerLevel level, int x, int z, int first) {
        LongOpenHashSet chunks = CHUNKS.get(level);
        if (chunks == null || chunks.isEmpty()) {
            return -1;
        }
        for (int k = 0; k < 9; k++) {
            int i = (first + k) % 9; // a different first one each time, so a busy chunk can't keep the others waiting
            if (chunks.remove(WorldMap.key(x + i % 3 - 1, z + i / 3 - 1))) {
                return i;
            }
        }
        return -1;
    }

    /** The ones nobody is near. The map looks at all land around players again every minute anyway. */
    static void clear() {
        CHUNKS.clear();
    }
}
