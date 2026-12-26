package dev.saturnclient.systems.modules.player;

import net.minecraft.network.protocol.game.ClientboundTabListPacket;
import net.minecraft.network.protocol.game.ClientboundSetActionBarTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.IncomingPacketEvent;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;

import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerChatPacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;

/**
 * Local packet sanity filters. This module only drops malformed or oversized data before the
 * client parses it further; it is not a verified anticheat bypass and makes no server-side claims.
 */
public final class AntiCrashModule extends Module {
    private final BooleanSetting filterChat = addSetting(new BooleanSetting("Filter chat", true));
    private final BooleanSetting filterContainers = addSetting(new BooleanSetting("Filter containers", true));
    private final BooleanSetting filterStrings = addSetting(new BooleanSetting("Filter titles and tab", true));
    private final BooleanSetting rateLimit = addSetting(new BooleanSetting("Rate limit", false));
    private final IntSetting maxChatChars = addSetting(new IntSetting("Max chat chars", 512, 64, 8192));
    private final IntSetting maxContainerItems = addSetting(new IntSetting("Max container items", 256, 32, 2048));
    private final IntSetting maxPacketChars = addSetting(new IntSetting("Max title chars", 8192, 512, 65536));
    private final IntSetting maxPacketsPerSecond = addSetting(new IntSetting("Max packets/s", 1200, 100, 10000));

    private long windowStart;
    private int windowCount;

    public AntiCrashModule() {
        super("Anti Crash", "Drops oversized chat, title, tab list and container data that is meant to freeze"
                + " or crash your game.", Category.PLAYER);
    }

    @Override
    protected void onEnable() {
        resetWindow();
    }

    private void resetWindow() {
        windowStart = System.nanoTime();
        windowCount = 0;
    }

    private boolean shouldCancel(IncomingPacketEvent event) {
        var packet = event.packet();
        if (filterChat.get() && oversizedChat(packet)) return true;
        if (filterContainers.get() && oversizedContainer(packet)) return true;
        if (filterStrings.get() && oversizedTitle(packet)) return true;
        return rateLimit.get() && exceededRate();
    }

    private boolean oversizedChat(Object packet) {
        int limit = maxChatChars.get();
        if (packet instanceof ClientboundSystemChatPacket chat) {
            return length(chat.content()) > limit;
        }
        if (packet instanceof ClientboundPlayerChatPacket chat) {
            return chat.body().content().length() > limit
                    || length(chat.unsignedContent().orElse(null)) > limit;
        }
        return false;
    }

    /** Only text the game would lay out on screen; other packets are large for good reasons. */
    private boolean oversizedTitle(Object packet) {
        int limit = maxPacketChars.get();
        return switch (packet) {
            case ClientboundSetTitleTextPacket title -> length(title.text()) > limit;
            case ClientboundSetSubtitleTextPacket subtitle -> length(subtitle.text()) > limit;
            case ClientboundSetActionBarTextPacket bar -> length(bar.text()) > limit;
            case ClientboundTabListPacket tab -> length(tab.header()) > limit || length(tab.footer()) > limit;
            default -> false;
        };
    }

    private boolean oversizedContainer(Object packet) {
        return packet instanceof ClientboundContainerSetContentPacket content
                && content.items().size() > maxContainerItems.get();
    }

    private static int length(Component component) {
        return component == null ? 0 : component.getString().length();
    }

    private boolean exceededRate() {
        long now = System.nanoTime();
        if (now - windowStart >= 1_000_000_000L) {
            resetWindow();
        }
        return ++windowCount > maxPacketsPerSecond.get();
    }

    @EventHandler(priority = 10)
    private void onIncomingPacket(IncomingPacketEvent event) {
        if (isEnabled() && shouldCancel(event)) event.cancel();
    }
}
