package dev.saturnclient.systems.modules.render;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.resource.GraphicsResourceAllocator;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import dev.saturnclient.renderer.HandShaderRenderer;
import dev.saturnclient.renderer.ThemeColors;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.phys.Vec3;


import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Expanding rings at your feet on takeoff and landing - pure visual flair that
 * makes jumps readable in third person and for viewers.
 */
public final class JumpCircleModule extends Module {
    private static final long LIFETIME = 850;
    private static final int SEGMENTS = 26;

    private final BooleanSetting onJump = addSetting(new BooleanSetting("On jump", true));
    private final BooleanSetting onLand = addSetting(new BooleanSetting("On land", true));
    private final HandShaderRenderer renderer = new HandShaderRenderer();
    private final List<RingState> rings = new ArrayList<>();
    private boolean wasOnGround = true;

    private record RingState(double x, double y, double z, long createdAt) {
    }

    public JumpCircleModule() {
        super("Jump Circle", "Draws expanding rings at your feet on jumps and landings.", Category.RENDER);
    }

    @Override
    public void tick(Minecraft client) {
        var player = client.player;
        if (player == null || client.level == null) {
            rings.clear();
            wasOnGround = true;
            return;
        }
        boolean onGround = player.onGround();
        long now = System.currentTimeMillis();
        if (wasOnGround && !onGround && player.getDeltaMovement().y > 0 && onJump.get()) {
            rings.add(new RingState(player.getX(), player.getY() + 0.03, player.getZ(), now));
        }
        if (!wasOnGround && onGround && onLand.get()) {
            rings.add(new RingState(player.getX(), player.getY() + 0.03, player.getZ(), now));
        }
        wasOnGround = onGround;
    }

    public void render(CameraRenderState camera, FeatureRenderDispatcher dispatcher, RenderTarget output,
                       GraphicsResourceAllocator allocator) {
        var player = Minecraft.getInstance().player;
        if (!isEnabled() || player == null || camera.isPanoramicMode || rings.isEmpty()) {
            return;
        }
        long now = System.currentTimeMillis();
        Iterator<RingState> iterator = rings.iterator();
        while (iterator.hasNext()) {
            if (now - iterator.next().createdAt() > LIFETIME) iterator.remove();
        }
        if (rings.isEmpty()) return;

        var origin = camera.pos;
        int color = ThemeColors.primary() & 0x00FFFFFF;
        var storage = new SubmitNodeStorage();
        storage.submitCustomGeometry(new PoseStack(), RenderTypes.lightning(), (transform, vertices) -> {
            var pose = transform.pose();
            for (RingState ring : rings) {
                float age = Math.clamp((now - ring.createdAt()) / (float) LIFETIME, 0f, 1f);
                float eased = 1 - (1 - age) * (1 - age) * (1 - age);
                float radius = 0.25f + 1.05f * eased;
                int fill = ((int) ((1 - age) * 165)) << 24 | color;
                float y = (float) (ring.y() - origin.y);
                float previousInnerX = 0;
                float previousInnerZ = 0;
                float previousOuterX = 0;
                float previousOuterZ = 0;
                for (int i = 0; i <= SEGMENTS; i++) {
                    float angle = (float) (Math.PI * 2 * i / SEGMENTS);
                    float outerX = (float) (ring.x() + Math.cos(angle) * radius - origin.x);
                    float outerZ = (float) (ring.z() + Math.sin(angle) * radius - origin.z);
                    float innerX = (float) (ring.x() + Math.cos(angle) * radius * 0.78 - origin.x);
                    float innerZ = (float) (ring.z() + Math.sin(angle) * radius * 0.78 - origin.z);
                    if (i > 0) {
                        quad(vertices, pose, fill,
                                previousInnerX, y, previousInnerZ,
                                previousOuterX, y, previousOuterZ,
                                outerX, y, outerZ,
                                innerX, y, innerZ);
                    }
                    previousInnerX = innerX;
                    previousInnerZ = innerZ;
                    previousOuterX = outerX;
                    previousOuterZ = outerZ;
                }
            }
        });
        renderer.renderDirect(camera, dispatcher, storage, output, allocator);
    }

    private static void quad(VertexConsumer vertices, org.joml.Matrix4f pose, int color,
                             float x1, float y1, float z1, float x2, float y2, float z2,
                             float x3, float y3, float z3, float x4, float y4, float z4) {
        // Both windings: the ring reads from above and below without a cull pass.
        vertices.addVertex(pose, x1, y1, z1).setColor(color);
        vertices.addVertex(pose, x2, y2, z2).setColor(color);
        vertices.addVertex(pose, x3, y3, z3).setColor(color);
        vertices.addVertex(pose, x4, y4, z4).setColor(color);
        vertices.addVertex(pose, x4, y4, z4).setColor(color);
        vertices.addVertex(pose, x3, y3, z3).setColor(color);
        vertices.addVertex(pose, x2, y2, z2).setColor(color);
        vertices.addVertex(pose, x1, y1, z1).setColor(color);
    }

    @Override
    protected void onDisable() {
        rings.clear();
        renderer.requestRelease();
    }
}
