package dev.saturnclient.systems.modules.render;

import dev.saturnclient.renderer.DigitAnimation;
import dev.saturnclient.renderer.FrameClock;
import dev.saturnclient.renderer.HudPopAnimation;
import dev.saturnclient.renderer.HudStyle;
import dev.saturnclient.renderer.Renderer2D;
import dev.saturnclient.renderer.SaturnStyle;
import dev.saturnclient.renderer.SpringAnimation;
import dev.saturnclient.renderer.TextRenderer;
import dev.saturnclient.systems.hud.PlacedHudElement;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.utils.hud.HudPlacement;
import dev.saturnclient.utils.player.HorizontalSpeed;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;

import java.util.Locale;

public final class SpeedGraphModule extends Module implements PlacedHudElement {
    private static final int SAMPLES = 100;
    private static final float WIDTH = 176;
    private static final float HEIGHT = 58;
    private static final int BARS = 25;
    private static final float BAR_GAP = 2;
    private static final float BAR_SPACE = 34;
    private static final float FLOOR = 2;
    private static final float RADIUS = HudStyle.RADIUS;
    private static final float FONT_SIZE = 26;
    private static final float LABEL_SIZE = 9;
    private static final float SMOOTHING = 0.3f;
    private static final long VALUE_INTERVAL = 50_000_000L;
    private final HudPlacement placement = new HudPlacement(0, 0.66f, false).withCenterSnap();
    private final SpringAnimation visibility = new SpringAnimation();
    private final SpringAnimation ceiling = new SpringAnimation(1);
    private final FrameClock clock = new FrameClock();
    private final HorizontalSpeed sampler = new HorizontalSpeed();
    private final float[] samples = new float[SAMPLES];
    private int count;
    private int head;
    private float smoothed;
    private float displayed;
    private final DigitAnimation valueDigits = new DigitAnimation(FONT_SIZE);
    private String valueText = "0.0";
    private long nextValueUpdate;
    private LocalPlayer samplePlayer;
    private ClientLevel sampleLevel;

    public SpeedGraphModule() {
        super("Speed Graph", "Graphs your movement speed over time.", Category.RENDER);
    }

    @Override
    public void tick(Minecraft client) {
        if (client.isPaused() || client.player == null || client.level == null) return;
        if (samplePlayer != client.player || sampleLevel != client.level) {
            clearSamples();
            samplePlayer = client.player;
            sampleLevel = client.level;
        }
        sampler.sample(client.player.getX(), client.player.getZ(), client.player.tickCount,
                client.level.tickRateManager().tickrate());
        smoothed = count == 0 ? sampler.speed() : smoothed + (sampler.speed() - smoothed) * SMOOTHING;
        samples[head] = smoothed;
        head = (head + 1) % SAMPLES;
        count = Math.min(count + 1, SAMPLES);
    }

    @Override
    public void render(Minecraft client, GuiGraphicsExtractor graphics) {
        if ((!isEnabled() && visibility.value() == 0) || client.player == null || client.level == null || client.gui.hud.isHidden()) {
            hide();
            return;
        }
        if (!HudPlacement.canDrag(client) || !isEnabled()) stopDragging();
        float delta = clock.nextDelta();
        float reveal = Math.clamp(visibility.update(isEnabled() ? 1 : 0, 20, 0.85f, delta), 0, 1);
        if (!isEnabled() && reveal <= 0.001f) {
            hide();
            return;
        }
        float partial = client.isPaused() ? 0 : client.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        float live = sampler.previousSpeed() + (sampler.speed() - sampler.previousSpeed()) * partial;
        displayed = FrameClock.approach(displayed, live, 30, delta);
        float peak = 1;
        for (int i = 0; i < count; i++) peak = Math.max(peak, sample(i));
        float top = ceiling.update(peak * 1.15f, 12, 1, delta);
        var pose = graphics.pose();
        pose.pushMatrix();
        pose.scale(placement.renderScale(client));
        try {
            placement.updateAnchored(client, WIDTH, HEIGHT, HEIGHT);
            float x = placement.x();
            float y = placement.y();
            HudPopAnimation.pop(pose, reveal, x, y, WIDTH, HEIGHT, placement.touchedEdges());
            try (var renderer = new Renderer2D(graphics, TextRenderer.Font.HITMARKER)) {
                renderer.opacity(reveal);
                // No panel: a big number stands on a row of bars, the newest on the right.
                long now = System.nanoTime();
                if (now >= nextValueUpdate) {
                    valueText = String.format(Locale.ROOT, "%.1f", Math.max(0, displayed));
                    nextValueUpdate = now + VALUE_INTERVAL;
                }
                drawBars(renderer, x, y + HEIGHT, partial, top);
                valueDigits.update(renderer, valueText, delta);
                float valueY = renderer.text.topInBox(y, 22, FONT_SIZE);
                valueDigits.draw(renderer, x + 1.5f, valueY + 1.5f, (glyphX, glyphY) -> 0x90000000);
                valueDigits.draw(renderer, x, valueY, (glyphX, glyphY) -> SaturnStyle.text());
                var small = renderer.text.withFont(TextRenderer.Font.INTER_SEMIBOLD);
                float labelX = x + valueDigits.width() + 6;
                small.draw("BLOCKS / S", labelX, y + 1, LABEL_SIZE, HudStyle.caption(), true);
                small.draw(String.format(Locale.ROOT, "BEST %.1f", count == 0 ? 0 : peak()), labelX, y + 11, LABEL_SIZE, SaturnStyle.text(), true);
            }
        } finally {
            pose.popMatrix();
        }
    }

    private void drawBars(Renderer2D renderer, float x, float bottom, float partial, float ceiling) {
        HudStyle.solid(renderer, x, bottom - FLOOR, WIDTH, FLOOR, HudStyle.accent());
        float lean = HudStyle.lean(BAR_SPACE);
        float each = (WIDTH - lean - BAR_GAP * (BARS - 1)) / BARS;
        float span = (SAMPLES - 2f) / BARS;
        float latest = count - 2 + partial;
        for (int i = 0; i < BARS; i++) {
            float index = latest - (BARS - 1 - i) * span;
            float share = count < 3 || index < 0 ? 0 : Math.clamp(curve(index) / ceiling, 0, 1);
            float height = Math.max(1.5f, share * (BAR_SPACE - FLOOR - 1));
            float age = (float) i / (BARS - 1);
            int color = SaturnStyle.mix(HudStyle.secondary(), HudStyle.accent(), age);
            float left = x + i * (each + BAR_GAP);
            float top = bottom - FLOOR - 1 - height;
            HudStyle.slab(renderer, left + 1, top + 1, each + HudStyle.lean(height), height, 0x50000000);
            HudStyle.slab(renderer, left, top, each + HudStyle.lean(height), height, SaturnStyle.alpha(color, 0.45f + 0.55f * age));
        }
    }

    private float peak() {
        float peak = 0;
        for (int i = 0; i < count; i++) peak = Math.max(peak, sample(i));
        return peak;
    }

    private float curve(float index) {
        float clamped = Math.clamp(index, 0, count - 1);
        int base = (int) Math.floor(clamped);
        float t = clamped - base;
        float p0 = sample(Math.max(base - 1, 0));
        float p1 = sample(base);
        float p2 = sample(Math.min(base + 1, count - 1));
        float p3 = sample(Math.min(base + 2, count - 1));
        float value = 0.5f * (2 * p1 + (p2 - p0) * t + (2 * p0 - 5 * p1 + 4 * p2 - p3) * t * t
                + (3 * p1 - p0 - 3 * p2 + p3) * t * t * t);
        return Math.max(0, value);
    }

    private float sample(int index) {
        int clamped = Math.clamp(index, 0, count - 1);
        float previous = raw(Math.max(clamped - 1, 0));
        float next = raw(Math.min(clamped + 1, count - 1));
        return (previous + raw(clamped) * 2 + next) / 4;
    }

    private float raw(int index) {
        return samples[Math.floorMod(head - count + index, SAMPLES)];
    }

    private void clearSamples() {
        sampler.reset();
        count = 0;
        head = 0;
        smoothed = 0;
        displayed = 0;
        valueText = "0.0";
        nextValueUpdate = 0;
        valueDigits.reset();
        ceiling.reset(1);
    }

    private void hide() {
        visibility.reset(0);
        placement.clearSize();
        stopDragging();
        clock.reset();
    }

    @Override
    public float cornerRadius() {
        return RADIUS;
    }

    @Override
    public HudPlacement placement() {
        return placement;
    }

    @Override
    public boolean visibleForDragging() {
        return isEnabled() && visibility.value() > 0.001f;
    }

    @Override
    protected void onEnable() {
        visibility.reset(0);
        clock.reset();
        clearSamples();
        samplePlayer = null;
        sampleLevel = null;
    }

    @Override
    protected void onDisable() {
        stopDragging();
    }
}
