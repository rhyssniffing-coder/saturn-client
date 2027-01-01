package dev.saturnclient.systems.modules.render;

import dev.saturnclient.settings.StringSetting;
import dev.saturnclient.renderer.DigitAnimation;
import dev.saturnclient.renderer.FrameClock;
import dev.saturnclient.renderer.TextRenderer;
import dev.saturnclient.renderer.HudBackdrop;
import dev.saturnclient.renderer.HudRevealAnimation;
import dev.saturnclient.renderer.HudStyle;
import dev.saturnclient.renderer.Renderer2D;
import dev.saturnclient.renderer.SaturnStyle;
import dev.saturnclient.renderer.HudPopAnimation;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.systems.hud.PlacedHudElement;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.systems.modules.client.StreamProofModule;
import dev.saturnclient.utils.hud.HudPlacement;
import dev.saturnclient.utils.player.LatencyTracker;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.input.MouseButtonEvent;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.List;
import java.util.ArrayList;
import java.util.Map;
import java.util.HashMap;
import java.util.Comparator;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

public final class WatermarkModule extends Module implements PlacedHudElement {
    private final LatencyTracker latencyTracker = new LatencyTracker();
    private static final float HEIGHT = 30;
    private static final float FONT_SIZE = 16;
    private static final float LABEL_SIZE = 7.5f;
    private static final float CORNER_RADIUS = HudStyle.RADIUS;
    private static final float LEAN = HudStyle.lean(HEIGHT);
    private static final float PADDING = 8;
    /** Blocks lean into each other, with a thin slanted gap between them. */
    private static final float BOX_GAP = 2 - LEAN;
    private static final String BRAND = "SATURN";
    private static final float BRAND_SIZE = 17;
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm:ss");
    private final BooleanSetting fps = addSetting(new BooleanSetting("FPS", true));
    private final BooleanSetting latency = addSetting(new BooleanSetting("Latency", true));
    private final BooleanSetting time = addSetting(new BooleanSetting("Time", true));
    private final BooleanSetting exemptStreamProof = addSetting(new BooleanSetting("Exempt stream proof", false));
    /** Never shown in the menu; it only carries the dragged order into the saved settings. */
    private final StringSetting savedOrder = addSetting(new StringSetting("Badge order", "fps,latency,clock"));
    private final FrameClock clock = new FrameClock();
    private final HudRevealAnimation fpsAnimation = new HudRevealAnimation();
    private final HudRevealAnimation latencyAnimation = new HudRevealAnimation();
    private final HudRevealAnimation timeAnimation = new HudRevealAnimation();
    private float fpsWidth = -1;
    private float latencyWidth = -1;
    private String fpsText = "0";
    private String latencyText = "--";
    private final DigitAnimation fpsDigits = new DigitAnimation(FONT_SIZE);
    private final DigitAnimation latencyDigits = new DigitAnimation(FONT_SIZE);
    private final DigitAnimation timeDigits = new DigitAnimation(FONT_SIZE);
    private String timeText = "00:00:00";
    private long nextInfoUpdate;
    private final HudPlacement placement = new HudPlacement(0, 0, false).withCenterSnap();
    private final HudPopAnimation enablePop = new HudPopAnimation();
    private float width;
    private final List<String> badgeOrder = new ArrayList<>(List.of(
            "fps", "latency", "clock"));
    private final Map<String, BadgeMotion> badgeMotions = new HashMap<>();
    private final Map<String, Bounds> badgeBounds = new HashMap<>();
    private final Map<String, Bounds> badgeTargets = new HashMap<>();
    private String draggedBadge;
    private float badgeGrabX;

    public WatermarkModule() {
        super("Watermark", "Shows FPS, ping, and time in a HUD overlay. Right-drag a badge in chat to reorder them.", Category.RENDER);
        savedOrder.visibleWhen(() -> false);
    }

    @Override
    public void onConfigLoaded() {
        var saved = List.of(savedOrder.get().split(","));
        if (saved.size() == badgeOrder.size() && saved.containsAll(badgeOrder)) {
            badgeOrder.clear();
            badgeOrder.addAll(saved);
        }
    }

    @Override
    public void render(Minecraft client, GuiGraphicsExtractor graphics) {
        if (!isEnabled() && !enablePop.exiting()) {
            width = 0;
            placement.clearSize();
        }
        if ((!isEnabled() && !enablePop.exiting()) || client.player == null || client.level == null || client.gui.hud.isHidden()) {
            stopDragging();
            clock.reset();
            return;
        }
        if (!exemptStreamProof.get() && StreamProofModule.hideHud()) {
            stopDragging();
            clock.reset();
            return;
        }
        if (!HudPlacement.canDrag(client)) {
            stopDragging();
        }
        float delta = clock.nextDelta();
        fpsAnimation.update(fps.get(), delta);
        latencyAnimation.update(latency.get(), delta);
        timeAnimation.update(time.get(), delta);
        updateInfo(client);

        float scale = placement.renderScale(client);
        graphics.pose().pushMatrix();
        graphics.pose().scale(scale);
        try (var renderer = new Renderer2D(graphics, TextRenderer.Font.HITMARKER)) {
            fpsDigits.update(renderer, fpsText, delta);
            latencyDigits.update(renderer, latencyText, delta);
            timeDigits.update(renderer, timeText, delta);
            fpsWidth = resize(fpsWidth, fpsDigits.width(), delta);
            latencyWidth = resize(latencyWidth, latencyDigits.width(), delta);
            float timeWidth = timeDigits.width();
            if (draggedBadge != null) {
                var window = client.getWindow();
                reorderBadge((float) client.mouseHandler.getScaledXPos(window) / scale);
            }
            var available = Map.of(
                    "fps", new Segment(fpsText, fpsWidth, "fps", fpsAnimation),
                    "clock", new Segment(timeText, timeWidth, "clock", timeAnimation),
                    "latency", new Segment(latencyText, latencyWidth, "latency", latencyAnimation));
            float brandWidth = renderer.text.measure(BRAND, BRAND_SIZE).width() + PADDING * 2 + LEAN;
            width = brandWidth;
            float preceding = 1;
            for (String id : badgeOrder) {
                Segment segment = available.get(id);
                float amount = segment.animation.space();
                width += (segment.boxWidth() + BOX_GAP * preceding) * amount;
                preceding = Math.max(preceding, amount);
            }
            float height = HEIGHT;
            placement.updateAnchored(client, width, height, HEIGHT);
            enablePop.apply(renderer, placement.x(), placement.y(), width, height, placement.touchedEdges());
            var badges = new ArrayList<Badge>();
            badgeBounds.clear();
            badgeTargets.clear();
            float y = placement.y();
            var window = client.getWindow();
            float mouseX = (float) client.mouseHandler.getScaledXPos(window) / scale;
            float x = placement.x() + brandWidth;
            preceding = 1;
            for (String id : badgeOrder) {
                Segment segment = available.get(id);
                float amount = segment.animation.space();
                float gap = BOX_GAP * preceding * amount;
                float boxWidth = segment.boxWidth() * amount;
                x += gap;
                badgeTargets.put(id, new Bounds(x, y, boxWidth, HEIGHT));
                float targetX = x - placement.x();
                if (id.equals(draggedBadge)) {
                    targetX = Math.clamp(mouseX - badgeGrabX - placement.x(), brandWidth + BOX_GAP, Math.max(brandWidth + BOX_GAP, width - boxWidth));
                }
                var motion = badgeMotions.computeIfAbsent(id, ignored -> new BadgeMotion());
                motion.update(targetX, delta, draggedBadge != null);
                float badgeX = placement.x() + Math.clamp(motion.x, 0, Math.max(0, width - boxWidth));
                badgeBounds.put(id, new Bounds(badgeX, y, boxWidth, HEIGHT));
                badges.add(new Badge(segment, new HudBackdrop.Background(badgeX, y, boxWidth, HEIGHT, CORNER_RADIUS)));
                x += boxWidth;
                preceding = Math.max(preceding, amount);
            }
            if (draggedBadge != null) badges.sort(Comparator.comparing(badge -> badge.segment.icon.equals(draggedBadge)));
            int accent = SaturnStyle.accent();
            HudStyle.solid(renderer, placement.x(), y, brandWidth, HEIGHT, accent);
            renderer.text.centeredInBox(BRAND, placement.x(), y, brandWidth, HEIGHT, BRAND_SIZE, HudStyle.on(accent));
            {
                for (Badge badge : badges) {
                    Segment segment = badge.segment;
                    var box = badge.box;
                    float amount = segment.animation.slide();
                    if (box.width() <= 0 || amount <= 0) continue;
                    renderer.opacity(amount * enablePop.value());
                    HudStyle.solid(renderer, box.x(), box.y(), box.width(), HEIGHT,
                            segment.icon.equals(draggedBadge) ? SaturnStyle.mix(HudStyle.base(), 0xFFFFFFFF, 0.2f) : HudStyle.dark());
                    // A small label on top of a big number, like the figures on a scoreboard.
                    try (var clip = renderer.clips.push(box.x(), box.y(), box.width(), HEIGHT)) {
                        float textX = box.x() + PADDING + LEAN / 2;
                        var small = renderer.text.withFont(TextRenderer.Font.INTER_SEMIBOLD);
                        small.draw(segment.label(), textX + 2.5f, small.topInBox(box.y() + 3, 8, LABEL_SIZE), LABEL_SIZE, HudStyle.caption());
                        float textY = renderer.text.topInBox(box.y() + 11, HEIGHT - 13, FONT_SIZE);
                        TextRenderer.ColorFunction colors = (glyphX, glyphY) -> SaturnStyle.text();
                        switch (segment.icon) {
                            case "fps" -> fpsDigits.draw(renderer, textX, textY, colors);
                            case "latency" -> latencyDigits.draw(renderer, textX, textY, colors);
                            default -> timeDigits.draw(renderer, textX, textY, colors);
                        }
                    }
                    renderer.opacity(enablePop.value());
                }
            }
        } finally {
            graphics.pose().popMatrix();
        }
    }

    private void reorderBadge(float mouseX) {
        if (draggedBadge == null) return;
        Bounds dragged = badgeBounds.get(draggedBadge);
        if (dragged == null) return;
        float centerX = mouseX - badgeGrabX + dragged.width() / 2;
        badgeOrder.remove(draggedBadge);
        int insertion = badgeOrder.size();
        for (int i = 0; i < badgeOrder.size(); i++) {
            Bounds bounds = badgeTargets.get(badgeOrder.get(i));
            if (bounds == null || bounds.width() <= 0) continue;
            float middle = bounds.x() + bounds.width() / 2;
            if (centerX < middle) {
                insertion = i;
                break;
            }
        }
        badgeOrder.add(insertion, draggedBadge);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event) {
        var client = Minecraft.getInstance();
        if (event.button() != InputConstants.MOUSE_BUTTON_RIGHT) return PlacedHudElement.super.mouseClicked(event);
        if (!isEnabled() || client.player == null || client.gui.hud.isHidden() || !HudPlacement.canDrag(client)) return false;
        float scale = placement.renderScale(client);
        float x = (float) event.x() / scale;
        float y = (float) event.y() / scale;
        for (var entry : badgeBounds.entrySet()) {
            if (!entry.getValue().contains(x, y)) continue;
            draggedBadge = entry.getKey();
            badgeGrabX = x - entry.getValue().x();
            placement.stopDragging();
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event) {
        if (draggedBadge == null) return PlacedHudElement.super.mouseDragged(event);
        if (event.button() != InputConstants.MOUSE_BUTTON_RIGHT) return false;
        float scale = placement.renderScale(Minecraft.getInstance());
        reorderBadge((float) event.x() / scale);
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (draggedBadge == null) return PlacedHudElement.super.mouseReleased(event);
        if (event.button() != InputConstants.MOUSE_BUTTON_RIGHT) return false;
        float scale = placement.renderScale(Minecraft.getInstance());
        reorderBadge((float) event.x() / scale);
        draggedBadge = null;
        savedOrder.setValue(String.join(",", badgeOrder));
        return true;
    }

    @Override
    public void stopDragging() {
        PlacedHudElement.super.stopDragging();
        draggedBadge = null;
    }

    private record Badge(Segment segment, HudBackdrop.Background box) {
    }

    private static final class BadgeMotion {
        float x;
        boolean initialized;

        void update(float targetX, float delta, boolean reordering) {
            if (!initialized || !reordering) {
                x = targetX;
                initialized = true;
            } else {
                x = FrameClock.approach(x, targetX, 45, delta);
            }
        }
    }

    private void updateInfo(Minecraft client) {
        latencyTracker.update(client, isEnabled() && latency.get());
        long now = System.nanoTime();
        if (now < nextInfoUpdate) {
            return;
        }
        fpsText = Math.max(0, client.getFps()) + "";
        long ping = latencyTracker.milliseconds(client);
        latencyText = ping < 0 ? "--" : Long.toString(ping);
        timeText = LocalTime.now().format(TIME_FORMAT);
        nextInfoUpdate = now + 250_000_000L;
    }

    public void onLatencyPong(ClientPacketListener source, long token) {
        latencyTracker.onPong(source, token);
    }

    private record Segment(String text, float textWidth, String icon, HudRevealAnimation animation) {
        float boxWidth() {
            return Math.max(26, textWidth) + PADDING * 2 + LEAN;
        }

        String label() {
            return switch (icon) {
                case "fps" -> "FPS";
                case "latency" -> "PING";
                default -> "TIME";
            };
        }
    }

    private float resize(float current, float target, float delta) {
        if (current < 0) return target;
        float next = FrameClock.approach(current, target, 45, delta);
        return Math.abs(next - target) < 0.1f ? target : next;
    }

    @Override
    protected void onEnable() {
        latencyTracker.reset();
        enablePop.reset();
        badgeMotions.clear();
        badgeBounds.clear();
        badgeTargets.clear();
        fpsAnimation.reset(fps.get());
        latencyAnimation.reset(latency.get());
        timeAnimation.reset(time.get());
        fpsWidth = -1;
        latencyWidth = -1;
        nextInfoUpdate = 0;
        fpsDigits.reset();
        latencyDigits.reset();
        timeDigits.reset();
        clock.reset();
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
    protected void onDisable() {
        latencyTracker.reset();
        enablePop.close();
        stopDragging();
    }
}
