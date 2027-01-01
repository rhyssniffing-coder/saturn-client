package dev.saturnclient.systems.modules.player;

import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.IncomingPacketEvent;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.systems.modules.render.WaypointsModule;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundDisguisedChatPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerChatPacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;

import java.util.regex.Pattern;

/** Reads coordinates out of chat and drops a waypoint on them. */
public final class ChatWaypointsModule extends Module {
    private static final String SPLIT = "(?:\\s*[,;|/]\\s*|\\s+)";
    /** "x:123 y:64 z:-321", "X=123, Z=-321"; the letters make it certain, so y may be missing. */
    private static final Pattern LABELLED = Pattern.compile("(?i)\\bx\\s*[:=]?\\s*(-?\\d{1,8})(?:\\.\\d+)?" + SPLIT
            + "(?:y\\s*[:=]?\\s*(-?\\d{1,3})(?:\\.\\d+)?" + SPLIT + ")?z\\s*[:=]?\\s*(-?\\d{1,8})(?![\\d])");
    /** "123 64 -321", "123, 64, -321", "[123, 64, -321]". */
    private static final Pattern PLAIN = Pattern.compile("(?<![\\d.:/+-])(-?\\d{1,8})(?:\\.\\d+)?(\\s*[,;|]\\s*|\\s+)"
            + "(-?\\d{1,3})(?:\\.\\d+)?(?:\\s*[,;|]\\s*|\\s+)(-?\\d{1,8})(?:\\.\\d+)?(?![\\d:/%]|\\s*[,;|]?\\s+-?\\d)");
    /** "coords 1200 -3400": only two numbers, but the writer says what they are. */
    private static final Pattern NAMED = Pattern.compile("(?i)\\b(?:coords?|cords?|coordinates)\\b\\s*(?:are|is)?\\s*[:=]?\\s*"
            + "(-?\\d{1,8})(?:\\s*[,;|]\\s*|\\s+)(-?\\d{1,8})(?![\\d.:/])(?!\\s*[,;|]?\\s*-?\\d)");
    /** Three bare numbers near zero are mostly scores, prices or times. */
    private static final int FAR = 100;

    public ChatWaypointsModule() {
        super("Chat Waypoints", "Turns coordinates people write in chat into waypoints, such as 120 64 -300 or X: 120 Z: -300.", Category.PLAYER);
    }

    /** Chat lines only; action bar text (coordinate displays) updates constantly. */
    private static Component message(Object packet) {
        return switch (packet) {
            case ClientboundSystemChatPacket system -> system.overlay() ? null : system.content();
            case ClientboundDisguisedChatPacket disguised -> disguised.message();
            case ClientboundPlayerChatPacket player -> player.unsignedContent()
                    .orElseGet(() -> Component.literal(player.body().content()));
            default -> null;
        };
    }

    /** The x, y and z written in a chat line, with a null y when only x and z were given, or null for none. */
    public static Integer[] coordinates(String line) {
        if (line.length() > 120 || line.contains("http")) return null;
        var labelled = LABELLED.matcher(line);
        if (labelled.find()) {
            return valid(Integer.valueOf(labelled.group(1)),
                    labelled.group(2) == null ? null : Integer.valueOf(labelled.group(2)), Integer.valueOf(labelled.group(3)));
        }
        var named = NAMED.matcher(line);
        if (named.find()) return valid(Integer.parseInt(named.group(1)), null, Integer.parseInt(named.group(2)));
        var plain = PLAIN.matcher(line);
        if (!plain.find()) return null;
        int x = Integer.parseInt(plain.group(1));
        int z = Integer.parseInt(plain.group(4));
        if (Math.abs(x) < FAR && Math.abs(z) < FAR) return null;
        return valid(x, Integer.valueOf(plain.group(3)), z);
    }

    private static Integer[] valid(int x, Integer y, int z) {
        boolean inside = Math.abs(x) <= 30_000_000 && Math.abs(z) <= 30_000_000 && (y == null || y >= -64 && y <= 400);
        return inside ? new Integer[]{x, y, z} : null;
    }

    @EventHandler(priority = 60)
    private void onIncomingPacket(IncomingPacketEvent event) {
        if (!isEnabled()) return;
        Component message = message(event.packet());
        Integer[] found = message == null ? null : coordinates(message.getString());
        if (found == null) return;
        var player = Minecraft.getInstance().player;
        if (player == null) return;
        WaypointsModule.addChatWaypoint(found[0], found[1] == null ? player.getBlockY() : found[1], found[2]);
    }
}
