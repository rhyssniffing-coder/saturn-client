package dev.saturnclient.systems.modules.render;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.ModuleToggleEvent;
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
import dev.saturnclient.systems.modules.client.StreamProofModule;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.systems.modules.client.ClickGuiModule;
import dev.saturnclient.utils.hud.HudPlacement;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class DynamicIslandModule extends Module implements PlacedHudElement {
    private static final float HEIGHT = 24;
    private static final float EXPANDED_HEIGHT = 34;
    private static final float RADIUS = HudStyle.RADIUS;
    /** How far the sides run in towards the bottom; the notch is wide at the screen edge. */
    private static final float TAPER = 0.55f;
    private static final float PADDING = 24;
    private static final float FONT_SIZE = 13;
    private static final float DETAIL_GAP = 12;
    private static final float TIMED_WIDTH = 170;
    private static final float BAR_HEIGHT = 4;
    private static final float BAR_TOP = 23;
    private static final int BAR_BLOCKS = 12;
    private static final float LINE = 2.5f;
    private static final float COUNTER_SPEED = 1000;
    private static final long FINISHED_LINGER = 150_000_000L;
    private static final long DURATION = 1_000_000_000L;
    private static final String BRAND_TEXT = "SATURN  CLIENT";
    private static final Identifier LOGO = SaturnClient.id("icons/saturn-mark.png");
    private static final float LOGO_SIZE = 16;
    private static final float LOGO_GAP = 6;
    private final HudPlacement placement = new HudPlacement(0.5f, 0.016f, false).withCenterSnap();
    private final HudPopAnimation enablePop = new HudPopAnimation(true);
    private final FrameClock clock = new FrameClock();
    private final SpringAnimation width = new SpringAnimation();
    private final SpringAnimation height = new SpringAnimation();
    private final List<Notice> notices = new ArrayList<>();
    private final Map<String, Notice> current = new HashMap<>();
    private final List<Layer> layers = new ArrayList<>();
    private boolean muted;

    public DynamicIslandModule() {
        super("Dynamic Island", "Shows Saturn Client notifications and status in a notch at the top of the screen.", Category.RENDER);
        placement.restore(0.5f, 0.016f, 1, true);
    }

    public void toggled(Module module, boolean enabled) {
        if (muted || !isEnabled() || module == this || module instanceof ClickGuiModule) return;
        var notice = post("module:" + module.name(), module.name());
        notice.detail = enabled ? "On" : "Off";
        notice.toggle = true;
        notice.target = enabled ? 1 : 0;
        notice.accent = false;
        notice.timed = false;
        notice.countdown = -1;
    }


    public void configLoaded(String name) {
        if (!isEnabled()) return;
        var notice = post("config", "Config");
        notice.detail = "Loaded " + name;
        notice.accent = true;
    }

    public void friend(String name, boolean added) {
        if (!isEnabled()) return;
        var notice = post("friend:" + name, name);
        notice.detail = added ? "Added as a friend" : "Removed from friends";
        notice.target = added ? 1 : 0;
        notice.accent = false;
    }

    public void mute(boolean muted) {
        this.muted = muted;
    }

    private void trackDelays() {
        if (muted || !isEnabled()) return;
        long now = System.nanoTime();
        for (var module : SaturnClient.MODULES.modules()) {
            String key = "module:" + module.name();
            long remaining = module.delayRemaining();
            var notice = current.get(key);
            if (remaining <= 0) {
                if (notice != null && notice.timed) {
                    notice.countdown = 0;
                    if (!notice.finished) {
                        notice.finished = true;
                        notice.expires = Math.min(notice.expires, now + FINISHED_LINGER);
                    }
                }
                continue;
            }
            if (notice == null) {
                notice = post(key, module.name());
                notice.detail = "On";
                notice.toggle = true;
                notice.target = 1;
                notice.accent = false;
            }
            long limit = module.delayLimit();
            notice.finished = false;
            notice.timed = true;
            notice.unit = "ms";
            notice.countdownLimit = limit;
            notice.countdown = Math.clamp(remaining, 0, limit);
            notice.expires = now + DURATION;
        }
    }

    private Notice post(String key, String title) {
        var old = current.get(key);
        if (old != null) notices.remove(old);
        var notice = new Notice();
        current.put(key, notice);
        notices.add(notice);
        notice.title = title;
        notice.expires = System.nanoTime() + DURATION;
        return notice;
    }

    private static ClickGuiModule gui() {
        return SaturnClient.MODULES.get(ClickGuiModule.class);
    }

    @Override
    protected boolean announcesToggle() {
        return false;
    }

    @Override
    public void render(Minecraft client, GuiGraphicsExtractor graphics) {
        if (StreamProofModule.hideNotifications()) return;
        draw(client, graphics);
    }

    private void draw(Minecraft client, GuiGraphicsExtractor graphics) {
        if ((!isEnabled() && !enablePop.exiting()) || client.player == null || client.level == null || client.gui.hud.isHidden()) {
            reset();
            return;
        }
        float delta = clock.nextDelta();
        trackDelays();
        long now = System.nanoTime();
        notices.removeIf(notice -> now - notice.expires >= 0);
        current.values().removeIf(notice -> !notices.contains(notice));
        Notice target = notices.isEmpty() ? null : notices.getLast();
        showLayer(target);
        boolean clearing = layers.stream().anyMatch(layer -> layer.leaving);
        for (var layer : layers) {
            layer.fade.update(layer.leaving || layer.notice == null && clearing ? 0 : 1, 44, 1, delta);
        }
        Notice sizing = target;
        if (target == null) {
            for (var layer : layers) if (layer.leaving && layer.notice != null) sizing = layer.notice;
        }
        layers.removeIf(layer -> layer.leaving && layer.fade.value() <= 0.01f);

        var pose = graphics.pose();
        pose.pushMatrix();
        float scale = placement.renderScale(client);
        pose.scale(scale);
        try (var renderer = new Renderer2D(graphics, TextRenderer.Font.HITMARKER)) {
            float contentLeft = PADDING + LOGO_SIZE + LOGO_GAP;
            float digitWidth = 0;
            for (int digit = 0; digit <= 9; digit++) {
                digitWidth = Math.max(digitWidth, renderer.text.measure(Integer.toString(digit), FONT_SIZE).width());
            }
            for (var layer : layers) {
                var notice = layer.notice;
                if (notice == null) continue;
                if (!notice.shown) {
                    notice.state.reset(notice.toggle && !notice.timed ? 1 - notice.target : Math.max(0, notice.target));
                    notice.shown = true;
                }
                if (notice.target >= 0) notice.state.update(notice.target, 30, 1, delta);
                if (notice.timed) {
                    notice.digits.update(renderer, Math.max(0, notice.countdown) + notice.unit, delta);
                    float fill = notice.countdownLimit <= 0 ? 0
                            : Math.clamp(notice.countdown / (float) notice.countdownLimit, 0, 1);
                    if (!notice.filled) {
                        notice.progress.reset(fill);
                        notice.filled = true;
                    }
                    notice.progress.update(fill, 45, 1, delta);
                } else {
                    notice.digits.reset();
                    notice.progress.reset(0);
                    notice.filled = false;
                }
            }
            float brandWidth = renderer.text.measure(BRAND_TEXT, FONT_SIZE).width();
            float targetWidth;
            float targetHeight = HEIGHT;
            if (sizing == null) {
                targetWidth = contentLeft + brandWidth + PADDING;
            } else if (sizing.timed) {
                float counter = Long.toString(sizing.countdownLimit).length() * digitWidth
                        + renderer.text.measure(sizing.unit, FONT_SIZE).width();
                targetWidth = Math.max(TIMED_WIDTH,
                        contentLeft + HudStyle.heavy(renderer, HudStyle.caps(sizing.title)).measure(HudStyle.caps(sizing.title), FONT_SIZE).width() + DETAIL_GAP + counter + PADDING);
                targetHeight = EXPANDED_HEIGHT;
            } else {
                float detail = HudStyle.heavy(renderer, HudStyle.caps(sizing.detail)).measure(HudStyle.caps(sizing.detail), FONT_SIZE).width();
                targetWidth = contentLeft + HudStyle.heavy(renderer, HudStyle.caps(sizing.title)).measure(HudStyle.caps(sizing.title), FONT_SIZE).width() + DETAIL_GAP + detail + PADDING;
            }
            if (width.value() <= 0) {
                width.reset(targetWidth);
                height.reset(targetHeight);
            }
            float panelWidth = Math.max(HEIGHT, width.update(targetWidth, 32, 1, delta));
            float panelHeight = Math.max(HEIGHT, height.update(targetHeight, 32, 1, delta));
            placement.updateAnchored(client, panelWidth, panelHeight, HEIGHT);
            float x = placement.x();
            float y = placement.y();
            enablePop.apply(renderer, x, y, panelWidth, panelHeight, placement.touchedEdges());
            float base = enablePop.value();
            // The notch hangs from the top edge of the screen. Its lower edge shows the state: lit for on, red for off.
            float top = -4;
            float full = y + panelHeight - top;
            float in = panelHeight * TAPER;
            int line = HudStyle.accent();
            float lit = 1;
            for (var layer : layers) {
                var notice = layer.notice;
                if (layer.leaving || notice == null) continue;
                if (notice.toggle && !notice.timed) lit = Math.clamp(notice.state.value(), 0, 1);
            }
            line = SaturnStyle.mix(SaturnStyle.danger(), line, lit);
            notch(renderer, x - 1.5f, panelWidth + 3, top, full + 2, in, 0x50000000);
            notch(renderer, x, panelWidth, top, full, in, SaturnStyle.alpha(HudStyle.base(), 0xF0));
            float slope = in / full * LINE;
            HudStyle.shape(renderer, x + in - slope, x + panelWidth - in + slope, x + in, x + panelWidth - in,
                    y + panelHeight - LINE, LINE, line, line);
            renderer.opacity(base);

            float textTop = renderer.text.topInBox(y - 2, HEIGHT, FONT_SIZE);
            renderer.textures.icon(LOGO, x + PADDING, y - 2 + (HEIGHT - LOGO_SIZE) / 2, LOGO_SIZE, line);

            float left = x + contentLeft;
            float right = x + panelWidth - PADDING;
            try (var clip = renderer.clips.push(left - 1, y, Math.max(0, right - left + 2), panelHeight)) {
                for (var layer : layers) {
                    float opacity = Math.clamp(layer.fade.value(), 0, 1);
                    if (opacity <= 0.001f) continue;
                    float shift = (1 - opacity) * (layer.leaving ? -5 : 5);
                    renderer.opacity(opacity * base);
                    var notice = layer.notice;
                    if (notice == null) {
                        renderer.text.draw(BRAND_TEXT, left, textTop + shift, FONT_SIZE, SaturnStyle.text());
                        continue;
                    }
                    String name = HudStyle.caps(notice.title);
                    var heavy = HudStyle.heavy(renderer, name);
                    heavy.draw(name, left, heavy.topInBox(y - 2, HEIGHT, FONT_SIZE) + shift, FONT_SIZE, SaturnStyle.text());
                    if (notice.timed) {
                        notice.digits.drawRight(renderer, right, textTop + shift, (glyphX, glyphY) -> SaturnStyle.text());
                    } else {
                        String detail = HudStyle.caps(notice.detail);
                        var small = HudStyle.heavy(renderer, detail);
                        small.draw(detail, right - small.measure(detail, FONT_SIZE).width(),
                                small.topInBox(y - 2, HEIGHT, FONT_SIZE) + shift, FONT_SIZE,
                                notice.toggle ? SaturnStyle.mix(HudStyle.readable(SaturnStyle.danger()), HudStyle.accent(), Math.clamp(notice.state.value(), 0, 1))
                                        : notice.accent ? HudStyle.accent() : SaturnStyle.muted());
                    }
                }
            }
            float expanded = Math.clamp((panelHeight - HEIGHT) / (EXPANDED_HEIGHT - HEIGHT), 0, 1);
            if (expanded > 0.001f) {
                float trackX = x + PADDING;
                float trackWidth = panelWidth - PADDING * 2;
                for (var layer : layers) {
                    var notice = layer.notice;
                    float opacity = Math.clamp(layer.fade.value(), 0, 1) * expanded;
                    if (notice == null || !notice.timed || opacity <= 0.001f) continue;
                    renderer.opacity(opacity * base);
                    float barY = y + BAR_TOP + (1 - expanded) * -4;
                    HudStyle.segments(renderer, trackX, barY, trackWidth, BAR_HEIGHT, BAR_BLOCKS, 2, 1, 0x24FFFFFF);
                    HudStyle.segments(renderer, trackX, barY, trackWidth, BAR_HEIGHT, BAR_BLOCKS, 2,
                            Math.clamp(notice.progress.value(), 0, 1), HudStyle.accent());
                }
            }
            renderer.opacity(base);
        } finally {
            pose.popMatrix();
        }
    }

    private static void notch(Renderer2D renderer, float x, float width, float top, float height, float in, int color) {
        HudStyle.shape(renderer, x, x + width, x + in, x + width - in, top, height, color, color);
    }

    private void showLayer(Notice target) {
        if (layers.isEmpty()) {
            var layer = new Layer(target);
            layer.fade.reset(1);
            layers.add(layer);
            return;
        }
        var top = layers.getLast();
        if (top.notice == target && !top.leaving) return;
        Layer existing = null;
        for (var layer : layers) {
            if (layer.notice == target) existing = layer;
            layer.leaving = true;
        }
        if (existing == null) existing = new Layer(target);
        layers.remove(existing);
        existing.leaving = false;
        layers.add(existing);
    }

    private void reset() {
        notices.clear();
        current.clear();
        layers.clear();
        width.reset(0);
        height.reset(0);
        placement.clearSize();
        stopDragging();
        clock.reset();
    }

    @Override
    public boolean visibleForDragging() {
        return false;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event) {
        return false;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event) {
        return false;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        return false;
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
    protected void onEnable() {
        enablePop.reset();
        clock.reset();
        layers.clear();
        width.reset(0);
        height.reset(0);
    }

    @Override
    protected void onDisable() {
        enablePop.close();
        stopDragging();
    }

    @EventHandler(priority = 10)
    private void onModuleToggle(ModuleToggleEvent event) {
        toggled(event.module(), event.enabled());
    }

    private static final class Layer {
        private final Notice notice;
        private final SpringAnimation fade = new SpringAnimation();
        private boolean leaving;

        private Layer(Notice notice) {
            this.notice = notice;
        }
    }

    private static final class Notice {
        private final SpringAnimation state = new SpringAnimation();
        private final SpringAnimation progress = new SpringAnimation();
        private final DigitAnimation digits = new DigitAnimation(FONT_SIZE, COUNTER_SPEED);
        private String title = "";
        private String detail = "";
        private float target = -1;
        private boolean accent;
        private boolean toggle;
        private boolean timed;
        private boolean shown;
        private boolean finished;
        private boolean filled;
        private long countdown = -1;
        private long countdownLimit;
        private String unit = "ms";
        private long expires;
    }
}
