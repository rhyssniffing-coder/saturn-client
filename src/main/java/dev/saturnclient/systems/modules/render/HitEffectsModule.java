package dev.saturnclient.systems.modules.render;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.events.AttackEvent;
import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.PiercingAttackEvent;
import dev.saturnclient.renderer.FrameClock;
import dev.saturnclient.renderer.SaturnStyle;
import dev.saturnclient.renderer.ThemeColors;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.ColorSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.settings.ModeSetting;
import dev.saturnclient.settings.PercentSetting;
import dev.saturnclient.settings.SecondsSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.utils.combat.CriticalHitTiming;
import dev.saturnclient.utils.combat.TargetFinder;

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
import net.minecraft.util.ARGB;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.awt.Color;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;
import java.util.Random;

/** Renders additive 3D hit sparks, curved Saturn slash crescents, and impact shockwaves on attacks. */
public final class HitEffectsModule extends Module {
    private static final RenderType GLOW = RenderType.create("saturn_hit_glow",
            RenderSetup.builder(RenderPipeline.builder(RenderPipelines.LIGHTNING_SNIPPET)
                    .withLocation(SaturnClient.id("pipeline/hit_glow"))
                    .withDepthStencilState(Optional.empty()).withCull(false)
                    .withColorTargetState(new ColorTargetState(BlendFunction.LIGHTNING)).build()).createRenderSetup());
    private static final int MAX_EFFECTS = 24;
    private static final int SLASH_STEPS = 16;
    private static final int RING_STEPS = 28;

    private final ModeSetting mode = addSetting(new ModeSetting("Mode", "All", "All", "Sparks", "Slash", "Shockwave"));
    private final IntSetting particleCount = addSetting(new IntSetting("Particle count", 10, 4, 24));
    private final SecondsSetting duration = addSetting(new SecondsSetting("Duration", 5, 2, 15));
    private final PercentSetting scale = addSetting(new PercentSetting("Scale", 100));
    private final BooleanSetting critBoost = addSetting(new BooleanSetting("Crit boost", true));
    private final ModeSetting colorMode = addSetting(new ModeSetting("Color mode", "Theme", "Theme", "Gold", "Rainbow", "Custom"));
    private final ColorSetting customColor = addSetting(new ColorSetting("Color", 0xFF6CD4FF));

    private final List<Impact> impacts = new ArrayList<>();
    private final Random random = new Random();
    private ClientLevel lastLevel;
    private int slashCombo;

    private record Spark(float vx, float vy, float vz, float size, boolean warm) {
    }

    private record Impact(double x, double y, double z, double originX, double originY, double originZ,
                          float yawRad, float pitchRad, float rollRad, boolean reverse,
                          boolean crit, long spawnNanos, List<Spark> sparks) {
    }

    public HitEffectsModule() {
        super("HitEffects", "Spawns 3D spark bursts, crescent slash arcs, and shockwave rings on hits.", Category.RENDER);
        particleCount.visibleWhen(() -> "All".equals(mode.get()) || "Sparks".equals(mode.get()));
        customColor.visibleWhen(() -> "Custom".equals(colorMode.get()));
    }

    @Override
    protected void onDisable() {
        impacts.clear();
        lastLevel = null;
    }

    @EventHandler(priority = 80)
    private void onAttack(AttackEvent event) {
        if (!isEnabled()) return;
        var client = event.client();
        if (client.level == null || client.player == null) return;
        Entity hit = client.level.getEntity(event.entityId());
        if (hit instanceof LivingEntity living) {
            spawn(client, living);
        }
    }

    @EventHandler(priority = 80)
    private void onPiercingAttack(PiercingAttackEvent event) {
        if (!isEnabled()) return;
        var client = event.client();
        if (client.level == null || client.player == null) return;
        var target = TargetFinder.nearest(client, false,
                player -> TargetFinder.hitboxDistanceSqr(client.player.getEyePosition(), player) <= 25,
                player -> TargetFinder.hitboxDistanceSqr(client.player.getEyePosition(), player));
        if (target != null) {
            spawn(client, target);
        }
    }

    private void spawn(Minecraft client, LivingEntity target) {
        var player = client.player;
        boolean crit = critBoost.get() && (CriticalHitTiming.wouldCritical(player, false)
                || (!player.onGround() && !player.isFallFlying() && player.fallDistance > 1.5
                && player.getMainHandItem().is(Items.MACE)));
        int count = ("All".equals(mode.get()) || "Sparks".equals(mode.get()))
                ? particleCount.get() + (crit ? 4 : 0) : 0;
        List<Spark> sparks = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            double theta = random.nextDouble() * Math.PI * 2;
            double speed = (1.6 + random.nextDouble() * 2.2) * (crit ? 1.25 : 1.0);
            float vx = (float) (Math.cos(theta) * speed);
            float vz = (float) (Math.sin(theta) * speed);
            float vy = (float) (0.7 + random.nextDouble() * 1.9);
            float size = 0.055f + random.nextFloat() * 0.045f;
            sparks.add(new Spark(vx, vy, vz, size, (i & 1) == 0));
        }
        float[] rolls = {0.42f, -0.45f, 0.12f, -0.68f};
        float roll = rolls[slashCombo % rolls.length];
        boolean reverse = (slashCombo & 1) == 1;
        slashCombo++;
        Vec3 center = target.position().add(0, target.getBbHeight() * 0.56, 0);
        Vec3 eyes = player.getEyePosition().add(0, -0.14, 0);
        if (impacts.size() >= MAX_EFFECTS) impacts.removeFirst();
        impacts.add(new Impact(center.x, center.y, center.z, eyes.x, eyes.y, eyes.z,
                (float) Math.toRadians(player.getYRot()), (float) Math.toRadians(player.getXRot()),
                roll, reverse, crit, System.nanoTime(), sparks));
    }

    public void submit(PoseStack pose, LevelRenderState state, SubmitNodeCollector collector) {
        if (!isEnabled() || state.cameraRenderState.isPanoramicMode) return;
        var client = Minecraft.getInstance();
        if (client.level == null || client.player == null || client.gui.hud.isHidden()) {
            impacts.clear();
            lastLevel = null;
            return;
        }
        if (lastLevel != client.level) {
            lastLevel = client.level;
            impacts.clear();
            return;
        }
        if (impacts.isEmpty()) return;

        long now = System.nanoTime();
        double maxAge = Math.max(0.15, duration.seconds());
        float sc = scale.get() / 100f;
        Vec3 cam = state.cameraRenderState.pos;
        var rightVec = new Vector3f(1, 0, 0).rotate(state.cameraRenderState.orientation);
        var upVec = new Vector3f(0, 1, 0).rotate(state.cameraRenderState.orientation);
        Vec3 right = new Vec3(rightVec.x, rightVec.y, rightVec.z);
        Vec3 up = new Vec3(upVec.x, upVec.y, upVec.z);
        int baseColor = resolveColor(now);
        String activeMode = mode.get();
        boolean drawSparks = "All".equals(activeMode) || "Sparks".equals(activeMode);
        boolean drawSlash = "All".equals(activeMode) || "Slash".equals(activeMode);
        boolean drawShockwave = "All".equals(activeMode) || "Shockwave".equals(activeMode);

        Iterator<Impact> it = impacts.iterator();
        while (it.hasNext()) {
            Impact impact = it.next();
            float t = (float) ((now - impact.spawnNanos) * 1.0e-9 / maxAge);
            if (t >= 1f) {
                it.remove();
                continue;
            }
            float ease = 1f - (1f - t) * (1f - t);
            float fade = (1f - t) * (1f - t * 0.25f);
            int primary = impact.crit ? ARGB.srgbLerp(0.45f, baseColor, SaturnStyle.ring()) : baseColor;
            int hot = ARGB.srgbLerp(0.65f, primary, 0xFFFFFFFF);
            double ageSec = t * maxAge;

            collector.submitCustomGeometry(pose, GLOW, (transform, vertices) -> {
                Matrix4f matrix = transform.pose();
                Vec3 hitCenter = new Vec3(impact.x - cam.x, impact.y - cam.y, impact.z - cam.z);

                if (drawShockwave) {
                    float ringR = (0.28f + ease * (impact.crit ? 1.55f : 1.15f)) * sc;
                    float width = (0.045f * (1f - t * 0.55f)) * sc;
                    ringRibbon(vertices, matrix, hitCenter, ringR, width,
                            ARGB.multiplyAlpha(hot, 0.85f * fade), ARGB.multiplyAlpha(primary, 0.30f * fade));
                }

                if (drawSparks) {
                    for (Spark spark : impact.sparks) {
                        double sx = hitCenter.x + spark.vx * ageSec * sc;
                        double sy = hitCenter.y + (spark.vy * ageSec - 2.6 * ageSec * ageSec) * sc;
                        double sz = hitCenter.z + spark.vz * ageSec * sc;
                        Vec3 pos = new Vec3(sx, sy, sz);
                        float size = spark.size * sc * (1f - t * 0.65f);
                        int spCol = spark.warm ? primary : ThemeColors.secondary();
                        sparkQuad(vertices, matrix, pos, right, up, size * 1.9f, ARGB.multiplyAlpha(spCol, 0.65f * fade));
                        sparkQuad(vertices, matrix, pos, right, up, size * 0.72f, ARGB.multiplyAlpha(0xFFFFFFFF, 0.92f * fade));
                    }
                }

                if (drawSlash && t < 0.75f) {
                    float st = t / 0.75f;
                    float sFade = 1f - FrameClock.smoothStep(st);
                    drawSlashArc(vertices, matrix, impact, cam, sc, st, sFade, primary, hot);
                }
            });
        }
    }

    private static void drawSlashArc(VertexConsumer v, Matrix4f m, Impact impact, Vec3 cam, float sc,
                                     float t, float fade, int primary, int hot) {
        double ox = impact.originX - cam.x;
        double oy = impact.originY - cam.y;
        double oz = impact.originZ - cam.z;
        double cosY = Math.cos(impact.yawRad), sinY = Math.sin(impact.yawRad);
        double cosP = Math.cos(impact.pitchRad), sinP = Math.sin(impact.pitchRad);
        // Forward vector from yaw/pitch
        Vec3 fwd = new Vec3(-sinY * cosP, -sinP, cosY * cosP).normalize();
        Vec3 baseRight = new Vec3(cosY, 0, sinY).normalize();
        Vec3 baseUp = fwd.cross(baseRight).normalize();
        double cosR = Math.cos(impact.rollRad), sinR = Math.sin(impact.rollRad);
        Vec3 rAxis = baseRight.scale(cosR).add(baseUp.scale(sinR));

        double rOuter = (1.45 + (impact.crit ? 0.25 : 0)) * sc;
        double span = Math.toRadians(128);
        double head = Math.min(1.0, t * 2.1);
        double tail = Math.max(0.0, t * 1.4 - 0.35);
        if (head <= tail + 0.02) return;
        double dir = impact.reverse ? -1.0 : 1.0;

        for (int i = 0; i < SLASH_STEPS; i++) {
            double u0 = tail + (head - tail) * (i / (double) SLASH_STEPS);
            double u1 = tail + (head - tail) * ((i + 1) / (double) SLASH_STEPS);
            double a0 = dir * (-span * 0.5 + u0 * span);
            double a1 = dir * (-span * 0.5 + u1 * span);
            double l0 = Math.sin(Math.PI * ((u0 - tail) / Math.max(0.01, head - tail)));
            double l1 = Math.sin(Math.PI * ((u1 - tail) / Math.max(0.01, head - tail)));

            Vec3 d0 = fwd.scale(Math.cos(a0)).add(rAxis.scale(Math.sin(a0)));
            Vec3 d1 = fwd.scale(Math.cos(a1)).add(rAxis.scale(Math.sin(a1)));
            double rIn0 = rOuter * (1.0 - 0.30 * l0);
            double rIn1 = rOuter * (1.0 - 0.30 * l1);

            int cOuter0 = ARGB.multiplyAlpha(hot, (float) (0.95 * fade * l0));
            int cOuter1 = ARGB.multiplyAlpha(hot, (float) (0.95 * fade * l1));
            int cInner = ARGB.multiplyAlpha(primary, 0f);

            v.addVertex(m, (float) (ox + d0.x * rOuter), (float) (oy + d0.y * rOuter), (float) (oz + d0.z * rOuter)).setColor(cOuter0);
            v.addVertex(m, (float) (ox + d1.x * rOuter), (float) (oy + d1.y * rOuter), (float) (oz + d1.z * rOuter)).setColor(cOuter1);
            v.addVertex(m, (float) (ox + d1.x * rIn1), (float) (oy + d1.y * rIn1), (float) (oz + d1.z * rIn1)).setColor(cInner);
            v.addVertex(m, (float) (ox + d0.x * rIn0), (float) (oy + d0.y * rIn0), (float) (oz + d0.z * rIn0)).setColor(cInner);
        }
    }

    private int resolveColor(long nowNanos) {
        return switch (colorMode.get()) {
            case "Gold" -> SaturnStyle.ring();
            case "Rainbow" -> {
                float hue = (float) (((nowNanos * 1.0e-9) * 0.35) % 1.0);
                yield Color.HSBtoRGB(hue, 0.85f, 1.0f) | 0xFF000000;
            }
            case "Custom" -> customColor.get();
            default -> ThemeColors.primary();
        };
    }

    private static void ringRibbon(VertexConsumer v, Matrix4f m, Vec3 center, float radius, float halfWidth,
                                   int innerCol, int outerCol) {
        float innerR = Math.max(0.05f, radius - halfWidth);
        float outerR = radius + halfWidth;
        for (int i = 0; i < RING_STEPS; i++) {
            double a0 = i * Math.PI * 2 / RING_STEPS;
            double a1 = (i + 1) * Math.PI * 2 / RING_STEPS;
            float c0 = (float) Math.cos(a0), s0 = (float) Math.sin(a0);
            float c1 = (float) Math.cos(a1), s1 = (float) Math.sin(a1);
            v.addVertex(m, (float) center.x + c0 * innerR, (float) center.y, (float) center.z + s0 * innerR).setColor(innerCol);
            v.addVertex(m, (float) center.x + c0 * outerR, (float) center.y, (float) center.z + s0 * outerR).setColor(outerCol);
            v.addVertex(m, (float) center.x + c1 * outerR, (float) center.y, (float) center.z + s1 * outerR).setColor(outerCol);
            v.addVertex(m, (float) center.x + c1 * innerR, (float) center.y, (float) center.z + s1 * innerR).setColor(innerCol);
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
