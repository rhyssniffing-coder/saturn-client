package dev.saturnclient.systems.modules.render;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.resource.GraphicsResourceAllocator;
import net.minecraft.client.renderer.SubmitNodeStorage;
import com.mojang.blaze3d.vertex.PoseStack;

import dev.saturnclient.renderer.HandShaderRenderer;
import dev.saturnclient.renderer.ScreenSpaceLine;
import dev.saturnclient.renderer.ThemeColors;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import org.joml.Matrix4f;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Fading motion trails behind players (optionally yourself): each player's last
 * positions are connected with a screen-space line strip that dissolves over the
 * configured duration.
 */
public final class TrailsModule extends Module {
    private final IntSetting duration = addSetting(new IntSetting("Duration", 700, 200, 1500));
    private final IntSetting width = addSetting(new IntSetting("Width", 2, 1, 8));
    private final BooleanSetting includeSelf = addSetting(new BooleanSetting("Include self", false));
    private final BooleanSetting friends = addSetting(new BooleanSetting("Friend color", true));
    private static final int FRIEND_COLOR = 0x66D98A;
    private final HandShaderRenderer renderer = new HandShaderRenderer();
    private final Map<UUID, Trail> trails = new HashMap<>();

    private record TrailPoint(Vec3 position, long createdAt) {
    }

    private static final class Trail {
        net.minecraft.client.multiplayer.ClientLevel level;
        boolean friend;
        final ArrayDeque<TrailPoint> points = new ArrayDeque<>();
    }

    public TrailsModule() {
        super("Trails", "Draws fading motion trails behind players.", Category.RENDER);
    }

    public void render(CameraRenderState camera, FeatureRenderDispatcher dispatcher, RenderTarget output,
                       GraphicsResourceAllocator allocator) {
        var client = Minecraft.getInstance();
        if (!isEnabled() || client.player == null || client.level == null || camera.isPanoramicMode) {
            trails.clear();
            return;
        }
        long now = System.currentTimeMillis();
        int lifetime = duration.get();

        for (Player player : client.level.players()) {
            if (player == client.player && !includeSelf.get()) continue;
            if (player.isSpectator() || player != client.player && (player.isInvisibleTo(client.player) || dev.saturnclient.utils.combat.Targets.bot(player))) continue;
            var trail = trails.computeIfAbsent(player.getUUID(), ignored -> new Trail());
            trail.level = client.level;
            trail.friend = friends.get() && dev.saturnclient.SaturnClient.FRIENDS.isFriend(player);
            var points = trail.points;
            var position = new Vec3(player.getX(), player.getY() + player.getBbHeight() * 0.5, player.getZ());
            if (points.isEmpty() || points.getLast().position().distanceToSqr(position) > 0.09 * 0.09) {
                points.addLast(new TrailPoint(position, now));
            }
            while (!points.isEmpty() && now - points.getFirst().createdAt() > lifetime) points.removeFirst();
            if (points.size() > 48) points.removeFirst();
        }
        trails.values().removeIf(trail -> trail.level != client.level
                || trail.points.isEmpty() || now - trail.points.getLast().createdAt() > lifetime * 3);

        if (trails.isEmpty()) return;

        var origin = camera.pos;
        var projection = new Matrix4f(camera.projectionMatrix).mul(camera.viewRotationMatrix);
        var inverse = new Matrix4f(projection).invert();
        var window = client.getWindow();
        int pixelsWide = window.getWidth();
        int pixelsTall = window.getHeight();
        int color = ThemeColors.primary() & 0x00FFFFFF;

        var storage = new SubmitNodeStorage();
        storage.submitCustomGeometry(new PoseStack(), net.minecraft.client.renderer.rendertype.RenderTypes.lightning(), (transform, vertices) -> {
            var pose = transform.pose();
            for (Trail trail : trails.values()) {
                List<TrailPoint> points = new ArrayList<>(trail.points);
                if (points.size() < 2) continue;
                Vec3 previous = null;
                for (TrailPoint point : points) {
                    if (previous != null) {
                        float age = Math.clamp((now - point.createdAt()) / (float) lifetime, 0f, 1f);
                        int alpha = (int) ((1 - age) * 150);
                        if (alpha > 4) {
                            Vec3[] corners = ScreenSpaceLine.quad(projection, inverse,
                                    previous.subtract(origin), point.position().subtract(origin),
                                    pixelsWide, pixelsTall, width.get());
                            if (corners != null) {
                                int fill = alpha << 24 | (trail.friend ? FRIEND_COLOR : color);
                                for (Vec3 corner : corners) {
                                    vertices.addVertex(pose, (float) corner.x, (float) corner.y,
                                            (float) corner.z).setColor(fill);
                                }
                                vertices.addVertex(pose, (float) corners[3].x, (float) corners[3].y,
                                        (float) corners[3].z).setColor(fill);
                                vertices.addVertex(pose, (float) corners[2].x, (float) corners[2].y,
                                        (float) corners[2].z).setColor(fill);
                                vertices.addVertex(pose, (float) corners[1].x, (float) corners[1].y,
                                        (float) corners[1].z).setColor(fill);
                                vertices.addVertex(pose, (float) corners[0].x, (float) corners[0].y,
                                        (float) corners[0].z).setColor(fill);
                            }
                        }
                    }
                    previous = point.position();
                }
            }
        });
        renderer.renderDirect(camera, dispatcher, storage, output, allocator);
    }

    @Override
    protected void onDisable() {
        trails.clear();
        renderer.requestRelease();
    }
}
