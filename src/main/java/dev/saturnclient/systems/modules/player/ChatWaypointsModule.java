package dev.saturnclient.systems.modules.player;

import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.IncomingPacketEvent;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.systems.modules.render.WaypointsModule;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads coordinates out of chat and drops a waypoint on them. */
public final class ChatWaypointsModule extends Module {
    // "123 64 -321", "x:123 y:64 z:-321", "123, 64, -321", "X=123 Y=64 Z=-321".
    // Separators must be whitespace or , ; | - plain words ("2 of 3") never match.
    private static final Pattern COORDS = Pattern.compile(
            "(?i)(?<!\\d)(-?\\d{1,6})(?:\\s*[,;|]\\s*|\\s+)(?:y\\s*[:=]\\s*)?(-?\\d{1,3})(?:\\s*[,;|]\\s*|\\s+)(?:z\\s*[:=]\\s*)?(-?\\d{1,6})(?!\\d)");

    public ChatWaypointsModule() {
        super("ChatWaypoints", "Detects coordinates in chat and creates a waypoint for them.", Category.PLAYER);
    }

    @EventHandler(priority = 60)
    private void onIncomingPacket(IncomingPacketEvent event) {
        if (!isEnabled()) {
            return;
        }
        if (!(event.packet() instanceof ClientboundSystemChatPacket message)) {
            return;
        }
        String content = message.content().getString();
        if (content.length() > 120 || content.contains("http")) {
            return;
        }
        Matcher matcher = COORDS.matcher(content);
        if (!matcher.find()) {
            return;
        }
        try {
            int x = Integer.parseInt(matcher.group(1));
            int y = Integer.parseInt(matcher.group(2));
            int z = Integer.parseInt(matcher.group(3));
            if (y < -64 || y > 400 || Math.abs(x) > 30_000_000 || Math.abs(z) > 30_000_000) {
                return;
            }
            WaypointsModule.addChatWaypoint(x, y, z);
        } catch (NumberFormatException ignored) {
        }
    }
}
