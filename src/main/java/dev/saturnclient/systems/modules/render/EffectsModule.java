package dev.saturnclient.systems.modules.render;

import dev.saturnclient.renderer.DigitAnimation;
import dev.saturnclient.renderer.FrameClock;
import dev.saturnclient.renderer.HudPopAnimation;
import dev.saturnclient.renderer.HudStyle;
import dev.saturnclient.renderer.Renderer2D;
import dev.saturnclient.renderer.SaturnStyle;
import dev.saturnclient.renderer.SpringAnimation;
import dev.saturnclient.renderer.TextRenderer;
import dev.saturnclient.renderer.PixelSnap;
import dev.saturnclient.systems.hud.PlacedHudElement;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.utils.hud.HudPlacement;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.world.effect.MobEffectInstance;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;

public final class EffectsModule extends Module implements PlacedHudElement {
    private static final float TILE_WIDTH = 48;
    private static final float TILE_HEIGHT = 48;
    private static final float LEAN = HudStyle.lean(TILE_HEIGHT);
    private static final float STEP = TILE_WIDTH - LEAN + 3;
    private static final int PER_LINE = 6;
    private static final float LINE_GAP = 4;
    private static final float ICON_SIZE = 18;
    private static final float FONT_SIZE = 10.5f;
    private static final float LEVEL_SIZE = 9;
    private static final float EMPTY_HEIGHT = 18;
    private static final String EMPTY = "NO  EFFECTS";
    private static final int ENDING_TICKS = 200;
    private static final float CORNER_RADIUS = HudStyle.RADIUS;
    private final HudPlacement placement = new HudPlacement(1, 0.35f, false).withCenterSnap();
    private final SpringAnimation visibility = new SpringAnimation();
    private final SpringAnimation widthMotion = new SpringAnimation();
    private final FrameClock clock = new FrameClock();
    private final Map<String, EffectAnimation> effectAnimations = new HashMap<>();

    public EffectsModule() {
        super("Effects HUD", "Shows your active potion effects and how long they last.", Category.RENDER);
    }

    @Override
    public void render(Minecraft client, GuiGraphicsExtractor graphics) {
        if (!isEnabled() && visibility.value() == 0) {
            placement.clearSize();
            stopDragging();
            clock.reset();
            return;
        }
        if (client.player == null || client.level == null || client.gui.hud.isHidden()) {
            placement.clearSize();
            stopDragging();
            effectAnimations.clear();
            visibility.reset(0);
            widthMotion.reset(0);
            clock.reset();
            return;
        }
        boolean chat = HudPlacement.canDrag(client);
        if (!chat || !isEnabled()) stopDragging();
        float delta = clock.nextDelta();

        var active = new HashSet<String>();
        float tickRate = client.level.tickRateManager().tickrate();
        for (var effect : client.player.getActiveEffects()) {
            if (!isEnabled()) break;
            String id = effect.getEffect().getRegisteredName();
            active.add(id);
            var animation = effectAnimations.computeIfAbsent(id, ignored -> new EffectAnimation());
            animation.row = new EffectRow(effect, effectName(effect), timeLeft(effect, tickRate));
        }
        boolean showing = isEnabled() && (chat || !active.isEmpty());
        for (var entry : effectAnimations.entrySet()) {
            if (!showing) continue;
            var animation = entry.getValue();
            animation.update(active.contains(entry.getKey()), delta);
        }
        effectAnimations.entrySet().removeIf(entry -> !active.contains(entry.getKey())
                && entry.getValue().progress == 0 && entry.getValue().space() == 0);
        float reveal = Math.clamp(visibility.update(showing ? 1 : 0, 20, 0.85f, delta), 0, 1);
        if (!showing && reveal <= 0.001f) {
            visibility.reset(0);
            widthMotion.reset(0);
            effectAnimations.clear();
            placement.clearSize();
            stopDragging();
            clock.reset();
            return;
        }
        var rows = new ArrayList<>(effectAnimations.values());
        rows.sort(Comparator.comparing((EffectAnimation animation) -> animation.row.name())
                .thenComparing(animation -> animation.row.effect().getEffect().getRegisteredName()));

        var pose = graphics.pose();
        pose.pushMatrix();
        float scale = placement.renderScale(client);
        pose.scale(scale);
        try (var renderer = new Renderer2D(graphics, TextRenderer.Font.HITMARKER)) {
            float tiles = 0;
            for (var animation : rows) tiles += animation.space();
            int lines = Math.max(1, (rows.size() + PER_LINE - 1) / PER_LINE);
            float across = Math.min(PER_LINE, tiles);
            float targetWidth = rows.isEmpty() ? HudStyle.emptyWidth(renderer, EMPTY, EMPTY_HEIGHT) : Math.max(1, across) * STEP + LEAN - 3;
            if (widthMotion.value() == 0) widthMotion.reset(targetWidth);
            float width = widthMotion.update(targetWidth, 26, 1, delta);
            float height = rows.isEmpty() ? EMPTY_HEIGHT : lines * (TILE_HEIGHT + LINE_GAP) - LINE_GAP;
            placement.updateAnchored(client, width, height, rows.isEmpty() ? EMPTY_HEIGHT : TILE_HEIGHT);
            float x = placement.x();
            float y = placement.y();
            renderer.opacity(reveal);
            HudPopAnimation.pop(pose, reveal, x, y, width, height, placement.touchedEdges());
            if (rows.isEmpty()) HudStyle.empty(renderer, EMPTY, x, y, EMPTY_HEIGHT);
            // One tile for each effect. Its colour drains out of the tile as the time runs down.
            float offset = 0;
            int index = 0;
            for (var animation : rows) {
                if (index > 0 && index % PER_LINE == 0) offset = 0;
                float tileX = x + offset;
                float tileY = y + index / PER_LINE * (TILE_HEIGHT + LINE_GAP);
                offset += STEP * animation.space();
                index++;
                var row = animation.row;
                float opacity = animation.opacity();
                try (var tileOpacity = renderer.pushOpacity(opacity)) {
                    int left = row.effect().isInfiniteDuration() ? Integer.MAX_VALUE : row.effect().getDuration();
                    boolean ending = left < ENDING_TICKS;
                    int tint = ending ? SaturnStyle.danger() : HudStyle.readable(row.effect().getEffect().value().getColor() | 0xFF000000);
                    HudStyle.solid(renderer, tileX, tileY, TILE_WIDTH, TILE_HEIGHT, HudStyle.dark());
                    float filled = TILE_HEIGHT * animation.remaining(left);
                    if (filled > 0.5f) {
                        HudStyle.slab(renderer, tileX, tileY + TILE_HEIGHT - filled, TILE_WIDTH - LEAN + HudStyle.lean(filled), filled,
                                SaturnStyle.alpha(tint, 0x5C));
                    }
                    HudStyle.slab(renderer, tileX, tileY + TILE_HEIGHT - 2, TILE_WIDTH - LEAN + HudStyle.lean(2), 2, tint);
                    float iconX = tileX + TILE_WIDTH / 2 - ICON_SIZE / 2 + 1.5f;
                    float iconY = tileY + 7;
                    if (reveal >= 0.999f) {
                        PixelSnap.push(graphics, iconX, iconY, ICON_SIZE);
                    } else {
                        pose.pushMatrix();
                        pose.translate(iconX + ICON_SIZE / 2, iconY + ICON_SIZE / 2);
                        pose.scale(PixelSnap.ratio(scale, ICON_SIZE));
                        pose.translate(-ICON_SIZE / 2, -ICON_SIZE / 2);
                    }
                    try {
                        graphics.blitSprite(RenderPipelines.GUI_TEXTURED, Hud.getMobEffectSprite(row.effect().getEffect()),
                                0, 0, (int) ICON_SIZE, (int) ICON_SIZE,
                                SaturnStyle.alpha(0xFFFFFFFF, Math.round(opacity * reveal * 255)));
                    } finally {
                        pose.popMatrix();
                    }
                    if (row.effect().getAmplifier() > 0) {
                        String level = Integer.toString(row.effect().getAmplifier() + 1);
                        renderer.text.draw(level, iconX + ICON_SIZE - 1, iconY + ICON_SIZE - LEVEL_SIZE + 1, LEVEL_SIZE, 0xFFFFFFFF, true);
                    }
                    animation.timer.update(renderer, row.timer(), delta);
                    animation.timer.draw(renderer, tileX + (TILE_WIDTH - LEAN) / 2 + HudStyle.lean(12) - animation.timer.width() / 2,
                            renderer.text.topInBox(tileY + 29, 14, FONT_SIZE),
                            (glyphX, glyphY) -> ending ? HudStyle.readable(SaturnStyle.danger()) : 0xFFFFFFFF);
                }
            }
        } finally {
            pose.popMatrix();
        }
    }

    /** Short enough for a tile: 45, 1:20, 12:05, then whole minutes. */
    private static String timeLeft(MobEffectInstance effect, float tickRate) {
        if (effect.isInfiniteDuration()) return "INF";
        int seconds = Math.max(0, (int) (effect.getDuration() / Math.max(1, tickRate)));
        if (seconds >= 3600) return Math.min(9999, seconds / 60) + "M";
        return seconds >= 60 ? String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60) : Integer.toString(seconds);
    }

    private static String effectName(MobEffectInstance effect) {
        String name = effect.getEffect().value().getDisplayName().getString();
        if (effect.getAmplifier() > 0) {
            int level = effect.getAmplifier() + 1;
            name += " " + (level <= 10 ? Component.translatable("enchantment.level." + level).getString() : level);
        }
        return name;
    }

    @Override
    public float cornerRadius() {
        return CORNER_RADIUS;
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
        widthMotion.reset(0);
        clock.reset();
        effectAnimations.clear();
    }

    @Override
    protected void onDisable() {
        stopDragging();
    }

    private record EffectRow(MobEffectInstance effect, String name, String timer) {
    }

    private static final class EffectAnimation {
        private static final float DURATION = 0.22f;
        private final SpringAnimation size = new SpringAnimation();
        private final DigitAnimation timer = new DigitAnimation(FONT_SIZE);
        private float progress;
        private EffectRow row;
        private int longest = 1;

        /** Share of the longest time this effect has shown, so a fresh potion starts with a full bar. */
        private float remaining(int ticks) {
            if (ticks == Integer.MAX_VALUE) return 1;
            longest = Math.max(longest, ticks);
            return Math.clamp(ticks / (float) longest, 0, 1);
        }

        private void update(boolean active, float delta) {
            progress = Math.clamp(progress + (active ? delta : -delta) / DURATION, 0, 1);
            size.update(active ? 1 : 0, 26, 1, delta);
        }

        private float space() {
            return Math.clamp(size.value(), 0, 1);
        }

        private float opacity() {
            return FrameClock.smoothStep(Math.clamp((progress - 0.25f) / 0.75f, 0, 1));
        }
    }
}
