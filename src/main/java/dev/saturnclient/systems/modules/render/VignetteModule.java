package dev.saturnclient.systems.modules.render;

import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.OverlayRenderEvent;
import dev.saturnclient.renderer.FrameClock;
import dev.saturnclient.renderer.Renderer2D;
import dev.saturnclient.renderer.SaturnStyle;
import dev.saturnclient.renderer.ThemeColors;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.ColorSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.settings.ModeSetting;
import dev.saturnclient.settings.PercentSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.systems.modules.client.StreamProofModule;

/** Temporally smoothed screen-edge vignette with cardiac low-health pulse and hurt flash. */
public final class VignetteModule extends Module {
    private final PercentSetting intensity = addSetting(new PercentSetting("Intensity", 28));
    private final IntSetting edgeWidth = addSetting(new IntSetting("Edge width", 95, 30, 220));
    private final BooleanSetting lowHealthPulse = addSetting(new BooleanSetting("Low health pulse", true));
    private final IntSetting lowHealthAt = addSetting(new IntSetting("Low health at", 8, 2, 20));
    private final BooleanSetting hurtFlash = addSetting(new BooleanSetting("Hurt flash", true));
    private final ModeSetting colorMode = addSetting(new ModeSetting("Color mode", "Theme", "Theme", "Custom"));
    private final ColorSetting customColor = addSetting(new ColorSetting("Color", 0xFF192341));

    private final FrameClock clock = new FrameClock();
    private float smoothLow;
    private float smoothHurt;
    private float smoothAlpha;
    private float pulseTime;

    public VignetteModule() {
        super("Vignette", "Darkens the screen edges, with a pulse at low health and a flash when you are hurt.",
                Category.RENDER);
        lowHealthAt.visibleWhen(lowHealthPulse::get);
        customColor.visibleWhen(() -> "Custom".equals(colorMode.get()));
    }

    @Override
    protected void onDisable() {
        smoothLow = smoothHurt = smoothAlpha = pulseTime = 0f;
        clock.reset();
    }

    @EventHandler(priority = 5)
    private void onOverlay(OverlayRenderEvent event) {
        if (!isEnabled() || StreamProofModule.hideHud()) return;
        var client = event.client();
        var player = client.player;
        if (player == null || client.level == null || client.gui.hud.isHidden()) return;

        float dt = clock.nextDelta();
        pulseTime += dt;
        float w = event.graphics().guiWidth();
        float h = event.graphics().guiHeight();
        float d = Math.min(edgeWidth.get(), Math.min(w, h) * 0.34f);

        float hp = player.getHealth() + player.getAbsorptionAmount();
        float targetLow = (lowHealthPulse.get() && hp <= lowHealthAt.get())
                ? Math.clamp(1f - (hp / Math.max(1f, lowHealthAt.get())) * 0.45f, 0.45f, 1f) : 0f;
        float targetHurt = (hurtFlash.get() && player.hurtTime > 0)
                ? Math.clamp(player.hurtTime / 10f, 0f, 1f) : 0f;

        smoothLow = FrameClock.approach(smoothLow, targetLow, 7.5f, dt);
        smoothHurt = targetHurt > smoothHurt ? targetHurt : FrameClock.approach(smoothHurt, targetHurt, 10f, dt);

        int base = "Custom".equals(colorMode.get()) ? customColor.get()
                : SaturnStyle.mix(0xFF0A0816, ThemeColors.primary(), 0.35f);
        int danger = 0xFFE62638;
        float dangerMix = Math.max(smoothLow * 0.92f, smoothHurt * 0.85f);
        if (dangerMix > 0.01f) {
            base = SaturnStyle.mix(base, danger, dangerMix);
        }

        double beatT = (pulseTime * 1.45) % 1.0;
        float beat1 = (float) Math.exp(-Math.pow((beatT - 0.16) * 10.0, 2.0));
        float beat2 = (float) Math.exp(-Math.pow((beatT - 0.36) * 12.0, 2.0)) * 0.65f;
        float cardiac = Math.min(1f, beat1 + beat2);

        float targetAlpha = intensity.get() / 100f
                + 0.30f * smoothLow * (0.35f + 0.65f * cardiac)
                + 0.26f * smoothHurt;
        targetAlpha = Math.clamp(targetAlpha, 0.02f, 0.84f);
        smoothAlpha = FrameClock.approach(smoothAlpha, targetAlpha, 12f, dt);
        if (smoothAlpha <= 0.005f || d <= 1f) return;

        int edge = SaturnStyle.alpha(base, smoothAlpha);
        int corner = SaturnStyle.alpha(base, Math.min(0.95f, smoothAlpha * 1.18f));
        int clear = base & 0xFFFFFF;

        try (var renderer = new Renderer2D(event.graphics())) {
            // Top, bottom, left, right edge bands
            renderer.gradient(d, 0, w - d * 2, d, edge, clear, clear, edge, false);
            renderer.gradient(d, h - d, w - d * 2, d, clear, edge, edge, clear, false);
            renderer.gradient(0, d, d, h - d * 2, edge, edge, clear, clear, false);
            renderer.gradient(w - d, d, d, h - d * 2, clear, clear, edge, edge, false);
            // 4 corners
            renderer.gradient(0, 0, d, d, corner, edge, clear, edge, false);
            renderer.gradient(w - d, 0, d, d, edge, clear, edge, corner, false);
            renderer.gradient(0, h - d, d, d, edge, corner, edge, clear, false);
            renderer.gradient(w - d, h - d, d, d, clear, edge, corner, edge, false);
        }
    }
}
