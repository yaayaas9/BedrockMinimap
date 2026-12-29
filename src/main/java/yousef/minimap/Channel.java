package yousef.minimap;

import java.util.function.Supplier;
import java.util.regex.Pattern;
import org.geysermc.geyser.session.GeyserSession;
import yousef.hudshare.HudShare;

/**
 * Puts one player's arrow and settings in the message all HUD mods share, and hands over the map's pictures, which are
 * big and go out alone. Only touched on the player's Geyser thread.
 */
final class Channel {
    static final int BACKUP_TICKS = 60;
    /** A simple picture of just the land under the real one. If the game ever loses that, this shows and not black. */
    private static final String BACKUP = "mapb";
    private static final Pattern TOKEN = Pattern.compile("m1d[0-9]{2}|m[0LR]|q[A-Z]|s[A-Z]");

    final GeyserSession session;
    private String last = "";
    private String tokens = "";

    Channel(GeyserSession session) {
        this.session = session;
    }

    /** Every tick, with the arrow and settings, and a new picture for one of the keys and a new backup, or null if there isn't one yet. */
    void tick(String text, String key, Supplier<String> picture, Supplier<String> land) {
        if (!text.equals(last)) {
            last = text;
            tokens = TOKEN.matcher(text).replaceAll("x$0");
        }
        HudShare.small(session, "minimap", text, tokens, "");
        if (key == null || picture != null) {
            for (Quality quality : Quality.values()) {
                HudShare.picture(session, quality.key, quality.key.equals(key) ? picture.get() : null, false);
            }
        }
        if (key == null || land != null) {
            HudShare.picture(session, BACKUP, key == null ? null : land.get(), true);
        }
    }
}
