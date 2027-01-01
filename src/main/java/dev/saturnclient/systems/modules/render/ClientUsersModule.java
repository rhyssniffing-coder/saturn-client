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

/**
 * Local-only client user tags. Nothing is networked.
 */
public final class ClientUsersModule extends Module {
    private static final float FONT_SIZE = 13f;
    private static final float TAG_LIFT = 0.72f;
    private static final float TAG_ROWS = 24;
    private final BooleanSetting self = addSetting(new BooleanSetting("Show self", true));
    private final BooleanSetting friends = addSetting(new BooleanSetting("Show friends", true));

    public ClientUsersModule() {
        super("Friend Tags", "Shows a tag above you and your friends. Only you see it, and nothing is sent.", Category.RENDER);
    }

    private boolean isClientUser(Player player, Minecraft client) {
        if (player == client.player) return self.get();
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
        boolean tags = SaturnClient.MODULES.get(NametagsModule.class).isEnabled();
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

                // Saturn's own name tags are two rows high.
                if (tags && player != client.player) bottomY -= TAG_ROWS * DistanceScale.atDepth(DistanceScale.depth(projected.w, matrix), 3.5f);
                float depth = DistanceScale.depth(projected.w, matrix);
                drawTag(renderer, player == client.player ? "Saturn User" : "Friend", centerX, bottomY, depth);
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
