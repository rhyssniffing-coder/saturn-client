package dev.saturnclient.systems.modules.player;

import net.minecraft.network.protocol.game.ClientboundPlayerChatPacket;
import net.minecraft.network.protocol.game.ClientboundDisguisedChatPacket;
import net.minecraft.network.chat.Component;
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
        super("Chat Waypoints", "Detects coordinates in chat and creates a waypoint for them.", Category.PLAYER);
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

    @EventHandler(priority = 60)
    private void onIncomingPacket(IncomingPacketEvent event) {
        if (!isEnabled()) {
            return;
        }
        Component message = message(event.packet());
        if (message == null) {
            return;
        }
        String content = message.getString();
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
