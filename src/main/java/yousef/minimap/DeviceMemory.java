package yousef.minimap;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** How much memory a player's device has, which Bedrock says when logging in and Geyser doesn't keep. */
public interface DeviceMemory {
    /** More than 8 GB. Only the newer consoles have that. */
    int MOST = 5;
    Pattern TIER = Pattern.compile("\"MemoryTier\"\\s*:\\s*(\\d)");

    /** From 1, under 1.5 GB, to 5, or 0 if the game didn't say. */
    int minimap$memoryTier();

    /** Reads it from the signed text a game logs in with: three parts with dots between them, the middle one is the data. */
    static int read(String login) {
        try {
            String[] parts = login.split("\\.");
            if (parts.length < 2) {
                return 0;
            }
            Matcher found = TIER.matcher(new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8));
            return found.find() ? Integer.parseInt(found.group(1)) : 0;
        } catch (IllegalArgumentException e) {
            return 0;
        }
    }
}
