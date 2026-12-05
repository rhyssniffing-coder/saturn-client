package dev.saturnclient.systems.modules.render;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.IncomingPacketEvent;
import dev.saturnclient.mixin.EntityEventPacketAccessor;
import dev.saturnclient.renderer.FrameClock;
import dev.saturnclient.renderer.SaturnStyle;
import dev.saturnclient.renderer.ThemeColors;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.ColorSetting;
import dev.saturnclient.settings.ModeSetting;
import dev.saturnclient.settings.PercentSetting;
import dev.saturnclient.settings.SecondsSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.util.ARGB;
import net.minecraft.world.entity.EntityEvent;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;

/** Renders an ascending Saturn soul echo, shockwave ring, and orbiting sparks on totem pops. */
public final class TotemPopChamsModule extends Module {
    private static final RenderType FILL_DEPTH = RenderType.create("saturn_totem_fill_depth",
            RenderSetup.builder(RenderPipeline.builder(RenderPipelines.LIGHTNING_SNIPPET)
                    .withLocation(SaturnClient.id("pipeline/totem_fill_depth"))
                    .withCull(false)
                    .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT)).build()).createRenderSetup());
    private static final RenderType FILL_XRAY = RenderType.create("saturn_totem_fill_xray",
            RenderSetup.builder(RenderPipeline.builder(RenderPipelines.LIGHTNING_SNIPPET)
                    .withLocation(SaturnClient.id("pipeline/totem_fill_xray"))
                    .withDepthStencilState(Optional.empty()).withCull(false)
                    .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT)).build()).createRenderSetup());
    private static final RenderType GLOW_DEPTH = RenderType.create("saturn_totem_glow_depth",
            RenderSetup.builder(RenderPipeline.builder(RenderPipelines.LIGHTNING_SNIPPET)
                    .withLocation(SaturnClient.id("pipeline/totem_glow_depth"))
                    .withCull(false)
                    .withColorTargetState(new ColorTargetState(BlendFunction.LIGHTNING)).build()).createRenderSetup());
    private static final RenderType GLOW_XRAY = RenderType.create("saturn_totem_glow_xray",
            RenderSetup.builder(RenderPipeline.builder(RenderPipelines.LIGHTNING_SNIPPET)
                    .withLocation(SaturnClient.id("pipeline/totem_glow_xray"))
                    .withDepthStencilState(Optional.empty()).withCull(false)
                    .withColorTargetState(new ColorTargetState(BlendFunction.LIGHTNING)).build()).createRenderSetup());

    private static final int RING_SEGMENTS = 36;
    private static final int MAX_ECHOES = 16;

    private final SecondsSetting duration = addSetting(new SecondsSetting("Duration", 16, 4, 40));
    private final PercentSetting floatSpeed = addSetting(new PercentSetting("Float speed", 115));
    private final BooleanSetting expand = addSetting(new BooleanSetting("Expand fade", true));
    private final BooleanSetting throughWalls = addSetting(new BooleanSetting("Through walls", true));
    private final ModeSetting colorMode = addSetting(new ModeSetting("Color mode", "Theme", "Theme", "Gold", "Custom"));
    private final ColorSetting customColor = addSetting(new ColorSetting("Color", 0xFF5AF0C8));

    private final List<PopEcho> echoes = new ArrayList<>();
    private ClientLevel lastLevel;

    private record PopEcho(double x, double y, double z, float width, float height, long spawnNanos, long seed) {
    }

    public TotemPopChamsModule() {
        super("TotemPopChams", "Renders an ascending holographic soul echo and shockwave ring when a player pops a totem.",
                Category.RENDER);
        customColor.visibleWhen(() -> "Custom".equals(colorMode.get()));
    }

    @Override
    protected void onDisable() {
        echoes.clear();
        lastLevel = null;
    }

    @EventHandler(priority = 60)
    private void onIncomingPacket(IncomingPacketEvent event) {
        if (!isEnabled() || !(event.packet() instanceof ClientboundEntityEventPacket packet)) return;
        if (packet.getEventId() != EntityEvent.PROTECTED_FROM_DEATH) return;
        var client = Minecraft.getInstance();
        if (client.level == null || client.player == null) return;
        if (client.level.getEntity(((EntityEventPacketAccessor) packet).saturn$entityId()) instanceof Player player) {
            if (player == client.player && client.options.getCameraType().isFirstPerson()) return;
            if (echoes.size() >= MAX_ECHOES) echoes.removeFirst();
            long seed = Double.doubleToLongBits(player.getX() * 19.0 + player.getZ() * 37.0) ^ System.nanoTime();
            echoes.add(new PopEcho(player.getX(), player.getY(), player.getZ(),
                    player.getBbWidth(), player.getBbHeight(), System.nanoTime(), seed));
        }
    }

    public void submit(PoseStack pose, LevelRenderState state, SubmitNodeCollector collector) {
        if (!isEnabled() || state.cameraRenderState.isPanoramicMode) return;
        var client = Minecraft.getInstance();
        if (client.level == null || client.player == null || client.gui.hud.isHidden()) {
            echoes.clear();
            lastLevel = null;
            return;
        }
        if (lastLevel != client.level) {
            lastLevel = client.level;
            echoes.clear();
            return;
        }
        if (echoes.isEmpty()) return;

        long now = System.nanoTime();
        double maxAge = Math.max(0.25, duration.seconds());
        int base = resolveColor();
        int hot = ARGB.srgbLerp(0.55f, base, 0xFFFFFFFF);
        RenderType fillType = throughWalls.get() ? FILL_XRAY : FILL_DEPTH;
        RenderType glowType = throughWalls.get() ? GLOW_XRAY : GLOW_DEPTH;
        Vec3 cam = state.cameraRenderState.pos;

        var rightVec = new Vector3f(1, 0, 0).rotate(state.cameraRenderState.orientation);
        var upVec = new Vector3f(0, 1, 0).rotate(state.cameraRenderState.orientation);
        Vec3 right = new Vec3(rightVec.x, rightVec.y, rightVec.z);
        Vec3 up = new Vec3(upVec.x, upVec.y, upVec.z);

        Iterator<PopEcho> it = echoes.iterator();
        while (it.hasNext()) {
            PopEcho echo = it.next();
            float t = (float) ((now - echo.spawnNanos) * 1.0e-9 / maxAge);
            if (t >= 1f) {
                it.remove();
                continue;
            }
            float ease = 1f - (1f - t) * (1f - t) * (1f - t);
            float fade = (1f - t) * (1f - t * 0.3f);
            double lift = ease * 1.6 * (floatSpeed.get() / 100.0);
            double grow = expand.get() ? ease * 0.22 : 0.0;
            float hw = (float) (echo.width * 0.5 + grow);
            float bx = (float) (echo.x - cam.x);
            float by = (float) (echo.y - cam.y);
            float bz = (float) (echo.z - cam.z);
            float yMin = (float) (by + lift);
            float yMax = (float) (by + echo.height + lift + grow * 0.55);

            int botColor = ARGB.multiplyAlpha(base, 0.36f * fade);
            int topColor = ARGB.multiplyAlpha(hot, 0.56f * fade);
            int rimColor = ARGB.multiplyAlpha(hot, 0.90f * fade);

            collector.submitCustomGeometry(pose, fillType, (transform, vertices) -> {
                Matrix4f matrix = transform.pose();
                float x1 = bx - hw, z1 = bz - hw;
                float x2 = bx + hw, z2 = bz + hw;
                // Holographic column faces
                quad(vertices, matrix, x1, yMin, z1, x2, yMin, z1, x2, yMax, z1, x1, yMax, z1, botColor, topColor);
                quad(vertices, matrix, x2, yMin, z1, x2, yMin, z2, x2, yMax, z2, x2, yMax, z1, botColor, topColor);
                quad(vertices, matrix, x2, yMin, z2, x1, yMin, z2, x1, yMax, z2, x2, yMax, z2, botColor, topColor);
                quad(vertices, matrix, x1, yMin, z2, x1, yMin, z1, x1, yMax, z1, x1, yMax, z2, botColor, topColor);
                // Top and bottom caps
                quad(vertices, matrix, x1, yMax, z1, x2, yMax, z1, x2, yMax, z2, x1, yMax, z2, topColor, topColor);
                quad(vertices, matrix, x1, yMin, z2, x2, yMin, z2, x2, yMin, z1, x1, yMin, z1, botColor, botColor);
            });

            collector.submitCustomGeometry(pose, glowType, (transform, vertices) -> {
                Matrix4f matrix = transform.pose();
                // Expanding ground shockwave ring
                float ringR = 0.42f + ease * 1.85f;
                ringRibbon(vertices, matrix, bx, by + 0.04f, bz, ringR, 0.045f, rimColor, ARGB.multiplyAlpha(base, 0.45f * fade));
                // Ascending Saturn halo ring above the echo
                ringRibbon(vertices, matrix, bx, yMax + 0.14f, bz, hw * 1.08f, 0.03f, rimColor, ARGB.multiplyAlpha(base, 0.7f * fade));
                // Spiraling soul embers
                for (int k = 0; k < 6; k++) {
                    double ang = ((echo.seed + k * 2654435761L) & 0xFFFF) / 65535.0 * Math.PI * 2.0 + t * 3.8;
                    double rad = hw + 0.18 + ease * 0.48;
                    Vec3 spark = new Vec3(bx + Math.cos(ang) * rad,
                            yMin + (k / 6.0) * (yMax - yMin) + ease * 0.45,
                            bz + Math.sin(ang) * rad);
                    int spCol = (k & 1) == 0 ? SaturnStyle.ring() : hot;
                    sparkQuad(vertices, matrix, spark, right, up, 0.095f * fade, ARGB.multiplyAlpha(spCol, 0.82f * fade));
                    sparkQuad(vertices, matrix, spark, right, up, 0.038f * fade, ARGB.multiplyAlpha(0xFFFFFFFF, 0.92f * fade));
                }
            });
        }
    }

    private int resolveColor() {
        return switch (colorMode.get()) {
            case "Gold" -> SaturnStyle.ring();
            case "Custom" -> customColor.get();
            default -> ThemeColors.primary();
        };
    }

    private static void quad(VertexConsumer v, Matrix4f m,
                             float x1, float y1, float z1, float x2, float y2, float z2,
                             float x3, float y3, float z3, float x4, float y4, float z4,
                             int botCol, int topCol) {
        v.addVertex(m, x1, y1, z1).setColor(botCol);
        v.addVertex(m, x2, y2, z2).setColor(botCol);
        v.addVertex(m, x3, y3, z3).setColor(topCol);
        v.addVertex(m, x4, y4, z4).setColor(topCol);
    }

    private static void ringRibbon(VertexConsumer v, Matrix4f m, float cx, float y, float cz,
                                   float radius, float halfWidth, int innerCol, int outerCol) {
        float innerR = Math.max(0.05f, radius - halfWidth);
        float outerR = radius + halfWidth;
        for (int i = 0; i < RING_SEGMENTS; i++) {
            double a0 = i * Math.PI * 2 / RING_SEGMENTS;
            double a1 = (i + 1) * Math.PI * 2 / RING_SEGMENTS;
            float c0 = (float) Math.cos(a0), s0 = (float) Math.sin(a0);
            float c1 = (float) Math.cos(a1), s1 = (float) Math.sin(a1);
            v.addVertex(m, cx + c0 * innerR, y, cz + s0 * innerR).setColor(innerCol);
            v.addVertex(m, cx + c0 * outerR, y, cz + s0 * outerR).setColor(outerCol);
            v.addVertex(m, cx + c1 * outerR, y, cz + s1 * outerR).setColor(outerCol);
            v.addVertex(m, cx + c1 * innerR, y, cz + s1 * innerR).setColor(innerCol);
        }
    }

    private static void sparkQuad(VertexConsumer v, Matrix4f m, Vec3 center, Vec3 right, Vec3 up, float halfSize, int color) {
        Vec3 r = right.scale(halfSize);
        Vec3 u = up.scale(halfSize);
        v.addVertex(m, (float) (center.x - r.x - u.x), (float) (center.y - r.y - u.y), (float) (center.z - r.z - u.z)).setColor(color);
        v.addVertex(m, (float) (center.x - r.x + u.x), (float) (center.y - r.y + u.y), (float) (center.z - r.z + u.z)).setColor(color);
        v.addVertex(m, (float) (center.x + r.x + u.x), (float) (center.y + r.y + u.y), (float) (center.z + r.z + u.z)).setColor(color);
        v.addVertex(m, (float) (center.x + r.x - u.x), (float) (center.y + r.y - u.y), (float) (center.z + r.z - u.z)).setColor(color);
    }
}
