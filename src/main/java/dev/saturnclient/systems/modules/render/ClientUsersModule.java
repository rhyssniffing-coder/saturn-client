package dev.saturnclient.systems.modules.render;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.OverlayRenderEvent;
import dev.saturnclient.renderer.DistanceScale;
import dev.saturnclient.renderer.Renderer2D;
import dev.saturnclient.renderer.SaturnStyle;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.utils.combat.Targets;
import dev.saturnclient.utils.hud.HudPlacement;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.entity.EntityAttachment;
import net.minecraft.world.entity.player.Player;
import org.joml.Matrix4f;
import org.joml.Vector4f;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Local-only client user tags. Presence relay is intentionally opt-in and not networked by default.
 */
public final class ClientUsersModule extends Module {
    private static final float FONT_SIZE = 13f;
    private static final float TAG_LIFT = 0.72f;
    private final BooleanSetting self = addSetting(new BooleanSetting("Show self", true));
    private final BooleanSetting friends = addSetting(new BooleanSetting("Show friends", true));
    private final BooleanSetting shareOutfitCode = addSetting(new BooleanSetting("Share outfit code", false));
    private final BooleanSetting presenceRelayOptIn = addSetting(new BooleanSetting("Presence relay opt-in", false));
    private final Set<String> localClientUsers = new HashSet<>();

    public ClientUsersModule() {
        super("Client Users", "Shows local-only client user tags over heads. Presence sharing is opt-in and disabled by default.", Category.RENDER);
    }

    public void markLocalClientUser(String name) {
        if (name == null || name.isBlank()) return;
        localClientUsers.add(name.toLowerCase(Locale.ROOT));
    }

    private boolean isClientUser(Player player, Minecraft client) {
        if (player == client.player) return self.get();
        String key = player.getGameProfile().name().toLowerCase(Locale.ROOT);
        if (localClientUsers.contains(key)) return true;
        return friends.get() && SaturnClient.FRIENDS.isFriend(player);
    }

    public void render(Minecraft client, GuiGraphicsExtractor graphics) {
        if (!isEnabled() || client.player == null || client.level == null || client.gui.hud.isHidden()) return;
        var camera = client.gameRenderer.mainCamera();
        var matrix = camera.getViewRotationProjectionMatrix(new Matrix4f());
        float tick = client.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        float scale = HudPlacement.scale(client);
        float viewportWidth = graphics.guiWidth() / scale;
        float viewportHeight = graphics.guiHeight() / scale;
        var pose = graphics.pose();
        pose.pushMatrix();
        pose.scale(scale);
        try (var renderer = new Renderer2D(graphics)) {
            for (Player player : client.level.players()) {
                if (!player.isAlive() || player.isSpectator() || Targets.bot(player)) continue;
                if (player.isInvisibleTo(client.player) && player != client.player) continue;
                if (!isClientUser(player, client)) continue;

                var attachment = player.getAttachments().getNullable(EntityAttachment.NAME_TAG, 0, player.getYRot(tick));
                double lift = (attachment == null ? player.getBbHeight() : attachment.y) + TAG_LIFT;
                var anchor = player.getPosition(tick).add(0, lift, 0).subtract(camera.position());
                var projected = matrix.transform(new Vector4f((float) anchor.x, (float) anchor.y, (float) anchor.z, 1));
                if (!projected.isFinite() || projected.w <= 0.001f) continue;
                float centerX = (projected.x / projected.w + 1) * viewportWidth / 2;
                float bottomY = (1 - projected.y / projected.w) * viewportHeight / 2;
                if (centerX < 0 || centerX > viewportWidth || bottomY < 0 || bottomY > viewportHeight) continue;

                String tag = presenceRelayOptIn.get() && shareOutfitCode.get() ? "Saturn User" : "Saturn User";
                float depth = DistanceScale.depth(projected.w, matrix);
                drawTag(renderer, tag, centerX, bottomY, depth);
            }
        } finally {
            pose.popMatrix();
        }
    }

    private static void drawTag(Renderer2D renderer, String text, float centerX, float bottomY, float depth) {
        var pose = renderer.graphics().pose();
        pose.pushMatrix();
        try {
            pose.translate(centerX, bottomY);
            pose.scale(DistanceScale.atDepth(depth, 3.5f));
            float width = renderer.text.measure(text, FONT_SIZE).width();
            float x = -width / 2f;
            float top = -renderer.text.lineHeight(FONT_SIZE) - 12;
            renderer.text.draw(text, x, top, FONT_SIZE, SaturnStyle.mix(SaturnStyle.accent(), SaturnStyle.text(), 0.35f), true);
        } finally {
            pose.popMatrix();
        }
    }

    @EventHandler(priority = 28)
    private void onOverlayRender(OverlayRenderEvent event) {
        render(event.client(), event.graphics());
    }
}
