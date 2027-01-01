package dev.saturnclient.systems.modules.player;

import net.minecraft.network.protocol.game.ClientboundAddEntityMotionPacket;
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

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundExplodePacket;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.phys.Vec3;
import net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerChatPacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;

/**
 * Local packet sanity filters. This module only drops malformed or oversized data before the
 * client parses it further; it is not a verified anticheat bypass and makes no server-side claims.
 */
public final class AntiCrashModule extends Module {
    private static final float MAX_RADIUS = 200;
    private static final double MAX_PUSH = 100;
    private static final long NOTICE_GAP = 5_000_000_000L;
    private final BooleanSetting filterChat = addSetting(new BooleanSetting("Filter chat", true));
    private final BooleanSetting filterContainers = addSetting(new BooleanSetting("Filter containers", true));
    private final BooleanSetting filterStrings = addSetting(new BooleanSetting("Filter titles and tab", true));
    private final BooleanSetting rateLimit = addSetting(new BooleanSetting("Rate limit", false));
    private final IntSetting maxChatChars = addSetting(new IntSetting("Max chat chars", 4096, 4096, 32768));
    private final IntSetting maxContainerItems = addSetting(new IntSetting("Max container items", 256, 32, 2048));
    private final IntSetting maxPacketChars = addSetting(new IntSetting("Max title chars", 8192, 512, 65536));
    private final IntSetting maxPacketsPerSecond = addSetting(new IntSetting("Max packets/s", 1200, 100, 10000));
    private final BooleanSetting filterParticles = addSetting(new BooleanSetting("Filter particles", true));
    private final IntSetting maxParticles = addSetting(new IntSetting("Max particles/s", 10000, 500, 100000));
    private final BooleanSetting filterExplosions = addSetting(new BooleanSetting("Filter explosions", true));
    private final BooleanSetting filterEntities = addSetting(new BooleanSetting("Filter entity spam", true));
    private final IntSetting maxEntities = addSetting(new IntSetting("Max new entities/s", 3000, 200, 20000));
    private final BooleanSetting notify = addSetting(new BooleanSetting("Say what was blocked", true));

    private long windowStart;
    private int windowCount;
    private long particles;
    private int entities;
    private long lastNotice;

    public AntiCrashModule() {
        super("Anti Crash", "Blocks data meant to freeze or crash your game: huge chat and titles, particle floods,"
                + " impossible explosions and entity spam.", Category.PLAYER);
    }

    @Override
    protected void onEnable() {
        resetWindow();
    }

    private void resetWindow() {
        windowStart = System.nanoTime();
        windowCount = 0;
        particles = 0;
        entities = 0;
    }

    /** What is wrong with this packet, or null when it may pass. */
    private String problem(Object packet) {
        if (System.nanoTime() - windowStart >= 1_000_000_000L) resetWindow();
        if (filterChat.get() && oversizedChat(packet)) return "a very long chat message";
        if (filterContainers.get() && oversizedContainer(packet)) return "an oversized container";
        if (filterStrings.get() && oversizedTitle(packet)) return "a very long title or tab list";
        if (filterParticles.get() && particleFlood(packet)) return "a particle flood";
        if (filterExplosions.get() && absurdExplosion(packet)) return "an impossible explosion";
        if (filterEntities.get() && entitySpam(packet)) return "entity spam";
        return rateLimit.get() && ++windowCount > maxPacketsPerSecond.get() ? "too many packets" : null;
    }

    private boolean particleFlood(Object packet) {
        if (!(packet instanceof ClientboundLevelParticlesPacket spawn)) return false;
        long count = Math.max(1, spawn.count());
        if (count < 0 || particles + count > maxParticles.get()) return true;
        particles += count;
        return false;
    }

    /** A blast or push far beyond anything the game makes; normal TNT and wind charges stay well below. */
    private static boolean absurdExplosion(Object packet) {
        if (packet instanceof ClientboundExplodePacket blast) {
            return !finite(blast.center()) || !Float.isFinite(blast.radius()) || blast.radius() > MAX_RADIUS;
        }
        return packet instanceof ClientboundAddEntityMotionPacket push
                && (!finite(push.impulse()) || push.impulse().lengthSqr() > MAX_PUSH * MAX_PUSH);
    }

    private static boolean finite(Vec3 vector) {
        return Double.isFinite(vector.x) && Double.isFinite(vector.y) && Double.isFinite(vector.z);
    }

    /** Players are never dropped, so nobody turns invisible in a crowded lobby. */
    private boolean entitySpam(Object packet) {
        return packet instanceof ClientboundAddEntityPacket spawn && spawn.getType() != EntityTypes.PLAYER
                && ++entities > maxEntities.get();
    }

    private void announce(String problem) {
        var player = Minecraft.getInstance().player;
        long now = System.nanoTime();
        if (!notify.get() || player == null || lastNotice != 0 && now - lastNotice < NOTICE_GAP) return;
        lastNotice = now;
        player.sendSystemMessage(Component.literal("\u00a7c[Saturn]\u00a77 Anti Crash blocked " + problem + "."));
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

    @EventHandler(priority = 10)
    private void onIncomingPacket(IncomingPacketEvent event) {
        if (!isEnabled()) return;
        String problem = problem(event.packet());
        if (problem == null) return;
        event.cancel();
        announce(problem);
    }
}
