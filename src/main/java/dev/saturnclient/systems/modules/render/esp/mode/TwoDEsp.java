package dev.saturnclient.systems.modules.render.esp.mode;

import java.util.HashSet;
import dev.saturnclient.renderer.EspProjection;
import dev.saturnclient.renderer.FrameClock;
import dev.saturnclient.renderer.Renderer2D;
import dev.saturnclient.renderer.SaturnStyle;
import dev.saturnclient.renderer.ThemeColors;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.settings.ModeSetting;
import dev.saturnclient.settings.PercentSetting;
import dev.saturnclient.systems.modules.render.esp.EspModule;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.util.ARGB;

import org.joml.Matrix4f;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

public final class TwoDEsp extends EspMode {
    private final ModeSetting style = add(new ModeSetting("Style", "Corners", "Full", "Corners", "Rounded"));
    private final IntSetting rounding = add(new IntSetting("Rounding", 4, 0, 10));
    private final IntSetting thickness = add(new IntSetting("Box width", 1, 1, 4));
    private final PercentSetting fill = add(new PercentSetting("Box fill", 10));
    private final BooleanSetting outerGlow = add(new BooleanSetting("Outer glow", true));
    private final BooleanSetting gradient = add(new BooleanSetting("Gradient", true));
    private final BooleanSetting animated = add(new BooleanSetting("Animated", true));
    private final BooleanSetting health = add(new BooleanSetting("Health bar", true));
    private final BooleanSetting healthText = add(new BooleanSetting("Health text", false));

    private final FrameClock clock = new FrameClock();
    private final Map<UUID, Float> smoothHealth = new HashMap<>();
    private float phase;

    public TwoDEsp(EspModule module) {
        super(module, "2D");
        rounding.visibleAlsoWhen(() -> "Rounded".equals(style.get()));
        animated.visibleAlsoWhen(gradient::get);
        healthText.visibleAlsoWhen(health::get);
    }

    @Override
    public void disable() {
        smoothHealth.clear();
        clock.reset();
    }

    @Override
    public void render(Minecraft client, GuiGraphicsExtractor graphics) {
        float delta = clock.nextDelta();
        if (animated.get()) {
            phase = (phase + delta * 0.45f) % 1f;
        }
        if (smoothHealth.size() > client.level.players().size()) {
            var present = new HashSet<UUID>();
            for (var player : client.level.players()) present.add(player.getUUID());
            smoothHealth.keySet().retainAll(present);
        }
        var camera = client.gameRenderer.mainCamera();
        var matrix = camera.getViewRotationProjectionMatrix(new Matrix4f());
        float tick = client.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        try (var renderer = new Renderer2D(graphics)) {
            for (var player : client.level.players()) {
                if (!module.shouldRender(player)) {
                    smoothHealth.remove(player.getUUID());
                    continue;
                }
                var offset = player.getPosition(tick).subtract(player.position());
                var bounds = EspProjection.project(player.getBoundingBox().move(offset), camera.position(), matrix,
                        graphics.guiWidth(), graphics.guiHeight());
                if (bounds == null) continue;

                float targetHp = Math.clamp(player.getHealth() / Math.max(1f, player.getMaxHealth()), 0f, 1f);
                float smoothed = smoothHealth.compute(player.getUUID(), (id, prev) ->
                        prev == null ? targetHp : FrameClock.approach(prev, targetHp, 14f, delta));
                float totalHp = player.getHealth() + player.getAbsorptionAmount();
                drawBox(renderer, bounds.x(), bounds.y(), bounds.width(), bounds.height(),
                        smoothed, totalHp, module.color(player));
            }
        }
    }

    public void drawBox(Renderer2D renderer, float x, float y, float width, float height, float healthFraction, int baseColor) {
        drawBox(renderer, x, y, width, height, healthFraction, -1f, baseColor);
    }

    private void drawBox(Renderer2D renderer, float x, float y, float width, float height,
                         float healthFraction, float rawHp, int baseColor) {
        int primary = SaturnStyle.mix(baseColor, SaturnStyle.ring(), 0.40f);
        int secondary = SaturnStyle.mix(ThemeColors.secondary(), primary, 0.35f);
        float radius = "Rounded".equals(style.get()) ? Math.min(rounding.get(), Math.min(width, height) * 0.4f) : 0f;
        float line = thickness.get();

        int cTL = primary;
        int cTR = gradient.get() ? secondary : primary;
        int cBR = gradient.get() ? primary : primary;
        int cBL = gradient.get() ? secondary : primary;
        if (gradient.get() && animated.get()) {
            float s0 = 0.5f + 0.5f * (float) Math.sin(phase * Math.PI * 2);
            float s1 = 0.5f + 0.5f * (float) Math.cos(phase * Math.PI * 2);
            cTL = ARGB.srgbLerp(s0, primary, secondary);
            cTR = ARGB.srgbLerp(s1, primary, secondary);
            cBR = ARGB.srgbLerp(1f - s0, primary, secondary);
            cBL = ARGB.srgbLerp(1f - s1, primary, secondary);
        }

        if (outerGlow.get()) {
            renderer.sdf.shadow(x, y, width, height, radius, 6f, SaturnStyle.alpha(cTL, 0x36));
        }

        if (fill.get() > 0) {
            int alpha = Math.round(255 * fill.get() / 100f);
            if (radius > 0) {
                renderer.sdf.roundedRect(x, y, width, height, radius, SaturnStyle.alpha(cTL, alpha));
            } else if (gradient.get()) {
                renderer.gradient(x, y, width, height,
                        SaturnStyle.alpha(cTL, alpha), SaturnStyle.alpha(cBL, alpha),
                        SaturnStyle.alpha(cBR, alpha), SaturnStyle.alpha(cTR, alpha), false);
            } else {
                renderer.fill(x, y, width, height, SaturnStyle.alpha(cTL, alpha));
            }
        }

        if ("Corners".equals(style.get())) {
            drawCorners(renderer, x, y, width, height, line, cTL, cTR, cBR, cBL);
        } else {
            renderer.sdf.border(x - 1, y - 1, width + 2, height + 2, radius, line + 2,
                    SaturnStyle.alpha(SaturnStyle.panelInset(), 0xCC));
            if (gradient.get()) {
                renderer.sdf.gradientBorder(x, y, width, height, radius, line, cTL, cBL, cBR, cTR);
            } else {
                renderer.sdf.border(x, y, width, height, radius, line, cTL);
            }
        }

        if (health.get()) {
            float amount = Math.clamp(healthFraction, 0f, 1f);
            float barX = x - 6;
            float barW = 3;
            renderer.sdf.roundedRect(barX - 1, y - 1, barW + 2, height + 2, 1.5f,
                    SaturnStyle.alpha(SaturnStyle.panelInset(), 0xDD));
            int healthy = SaturnStyle.mix(SaturnStyle.good(), SaturnStyle.ring(), 0.35f);
            int healthColor = amount < 0.5f
                    ? SaturnStyle.mix(SaturnStyle.danger(), SaturnStyle.caution(), amount * 2f)
                    : SaturnStyle.mix(SaturnStyle.caution(), healthy, (amount - 0.5f) * 2f);
            float filledH = Math.max(1f, height * amount);
            if (amount > 0.01f) {
                renderer.sdf.roundedRect(barX, y + height - filledH, barW, filledH, 1f, healthColor);
            }
            if (healthText.get() && rawHp >= 0) {
                String hpLabel = rawHp == Math.round(rawHp)
                        ? Integer.toString(Math.round(rawHp))
                        : String.format(Locale.ROOT, "%.1f", rawHp);
                float txtSize = 7.5f;
                float tw = renderer.text.measure(hpLabel, txtSize).width();
                renderer.text.draw(hpLabel, barX - tw - 2, y + height - filledH - txtSize * 0.4f, txtSize, healthColor, true);
            }
        }
    }

    private static void drawCorners(Renderer2D renderer, float x, float y, float w, float h, float line,
                                    int cTL, int cTR, int cBR, int cBL) {
        float cx = Math.min(w * 0.28f, 14f);
        float cy = Math.min(h * 0.22f, 14f);
        int back = SaturnStyle.alpha(SaturnStyle.panelInset(), 0xCC);
        float halfBack = line + 1.4f;
        // Backing outline for contrast
        cornerSegments(renderer, x, y, w, h, cx, cy, halfBack, back, back, back, back);
        // Colored foreground brackets
        cornerSegments(renderer, x, y, w, h, cx, cy, Math.max(0.8f, line * 0.7f), cTL, cTR, cBR, cBL);
    }

    private static void cornerSegments(Renderer2D r, float x, float y, float w, float h, float cx, float cy,
                                       float radius, int cTL, int cTR, int cBR, int cBL) {
        // Top-left
        r.sdf.roundLine(x, y, x + cx, y, radius, cTL);
        r.sdf.roundLine(x, y, x, y + cy, radius, cTL);
        // Top-right
        r.sdf.roundLine(x + w - cx, y, x + w, y, radius, cTR);
        r.sdf.roundLine(x + w, y, x + w, y + cy, radius, cTR);
        // Bottom-right
        r.sdf.roundLine(x + w - cx, y + h, x + w, y + h, radius, cBR);
        r.sdf.roundLine(x + w, y + h - cy, x + w, y + h, radius, cBR);
        // Bottom-left
        r.sdf.roundLine(x, y + h, x + cx, y + h, radius, cBL);
        r.sdf.roundLine(x, y + h - cy, x, y + h, radius, cBL);
    }

    public void drawBox(Renderer2D renderer, float x, float y, float width, float height, float healthFraction) {
        drawBox(renderer, x, y, width, height, healthFraction, module.color());
    }

    public void applyPreset(int boxWidth, int fillPercent, boolean healthBar) {
        thickness.setValue(boxWidth);
        fill.setValue(fillPercent);
        health.setValue(healthBar);
    }
}
