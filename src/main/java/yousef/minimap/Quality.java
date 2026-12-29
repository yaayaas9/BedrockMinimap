package yousef.minimap;

import java.util.Locale;
import org.geysermc.api.util.BedrockPlatform;

/** How detailed the minimap is. More tiles look better and cost the player's device more. */
enum Quality {
    LOW("Low, for older consoles", 31, "mapt", "qT", "low", 8, 16),
    NORMAL("Normal", 61, "mapl", "qL", "light", 4, 8),
    /** One layer of tiles, where the normal one needs two, so it has over twice the tiles for about the same work. */
    MEDIUM("Medium, for PS5", 92, "mapm", "qM", "medium", 7, 10),
    HIGH("High", 122, "maph", "qH", "sharp", 4, 8);

    final String words;
    /** Tiles per side. */
    final int size;
    /** Each has its own messages, so the pack does nothing for the ones that are off. */
    final String key;
    final String token;
    final String saved;
    /** Ticks between pictures while the player moves, and while only the mobs do. */
    final int moving;
    final int still;

    Quality(String words, int size, String key, String token, String saved, int moving, int still) {
        this.words = words;
        this.size = size;
        this.key = key;
        this.token = token;
        this.saved = saved;
        this.moving = moving;
        this.still = still;
    }

    /** Whether there are enough tiles for letters and outlines. */
    boolean fine() {
        return size >= MEDIUM.size;
    }

    static Quality read(String saved) {
        for (Quality quality : values()) {
            if (quality.saved.equals(saved)) {
                return quality;
            }
        }
        throw new IllegalArgumentException(saved);
    }

    /**
     * What a player starts with before picking anything. A PS5 logs in as a PS4, and the same goes for the Switch 2 and
     * the Xbox Series, so those are told apart by their name if it says so, or else by their memory.
     */
    static Quality usual(BedrockPlatform device, String model, int memory) {
        String name = model == null ? "" : model.toLowerCase(Locale.ROOT);
        return switch (device) {
            case NX -> memory >= DeviceMemory.MOST || name.matches(".*switch[\\s_]*2.*") ? NORMAL : LOW;
            case PS4 -> memory >= DeviceMemory.MOST || name.matches(".*(playstation|ps)[\\s_]*5.*") ? MEDIUM : LOW;
            // An Xbox One is as old as a PS4
            case XBOX -> memory == 0 || memory >= DeviceMemory.MOST || name.contains("series") ? NORMAL : LOW;
            case GOOGLE, IOS, AMAZON, TVOS -> NORMAL;
            default -> HIGH;
        };
    }
}
