package dev.saturnclient.systems.modules.render;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.renderer.FrameClock;
import dev.saturnclient.renderer.HudPopAnimation;
import dev.saturnclient.renderer.HudStyle;
import dev.saturnclient.renderer.Renderer2D;
import dev.saturnclient.renderer.SaturnStyle;
import dev.saturnclient.renderer.SpringAnimation;
import net.minecraft.util.ARGB;
import dev.saturnclient.systems.hud.PlacedHudElement;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.systems.modules.client.ClickGuiModule;
import dev.saturnclient.utils.hud.HudPlacement;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;

public final class KeybindHudModule extends Module implements PlacedHudElement {
    private static final float ROW_HEIGHT = 21;
    private static final float BOX_HEIGHT = 18;
    private static final float LEAN = HudStyle.lean(BOX_HEIGHT);
    private static final float KEY_MIN = 20;
    private static final float KEY_PADDING = 5;
    private static final float KEY_SIZE = 12;
    private static final float MAX_BIND_WIDTH = 72;
    private static final float NAME_PADDING = 7;
    private static final float FONT_SIZE = 11.5f;
    private static final String EMPTY = "NO  KEYBINDS  SET";
    private static final float RADIUS = HudStyle.RADIUS;
    private final HudPlacement placement = new HudPlacement(1, 0.6f, false).withCenterSnap();
    private final SpringAnimation visibility = new SpringAnimation();
    private final SpringAnimation widthMotion = new SpringAnimation();
    private final FrameClock clock = new FrameClock();
    private final Map<Module, BindAnimation> animations = new HashMap<>();

    public KeybindHudModule() {
        super("Keybind HUD", "Lists the keybinds of active modules on the HUD.", Category.RENDER);
    }

    @Override
    public void render(Minecraft client, GuiGraphicsExtractor graphics) {
        if ((!isEnabled() && visibility.value() == 0) || client.player == null || client.level == null || client.gui.hud.isHidden()) {
            visibility.reset(0);
            animations.clear();
            widthMotion.reset(0);
            placement.clearSize();
            stopDragging();
            clock.reset();
            return;
        }
        boolean chat = HudPlacement.canDrag(client);
        if (!chat || !isEnabled()) stopDragging();
        float delta = clock.nextDelta();
        var bound = new HashSet<Module>();
        for (var module : SaturnClient.MODULES.modules()) {
            if (!isEnabled() || module instanceof ClickGuiModule || module.bind().get() == -1) continue;
            bound.add(module);
            var animation = animations.computeIfAbsent(module, ignored -> new BindAnimation());
            animation.bind = HudStyle.caps(module.bind().displayValue());
        }
        boolean showing = isEnabled() && (chat || !bound.isEmpty());
        for (var entry : animations.entrySet()) {
            if (!showing) continue;
            var animation = entry.getValue();
            animation.size.update(bound.contains(entry.getKey()) ? 1 : 0, 26, 1, delta);
            animation.enabled.update(entry.getKey().isEnabled() ? 1 : 0, 20, 1, delta);
        }
        animations.entrySet().removeIf(entry -> !bound.contains(entry.getKey()) && entry.getValue().size.value() == 0);
        float reveal = Math.clamp(visibility.update(showing ? 1 : 0, 20, 0.85f, delta), 0, 1);
        if (!showing && reveal <= 0.001f) {
            visibility.reset(0);
            animations.clear();
            widthMotion.reset(0);
            placement.clearSize();
            stopDragging();
            clock.reset();
            return;
        }
        var rows = new ArrayList<>(animations.entrySet());
        rows.sort(Comparator.comparing(entry -> entry.getKey().name(), String.CASE_INSENSITIVE_ORDER));
        float height = 0;
        for (var row : rows) height += ROW_HEIGHT * row.getValue().size.value();
        height = Math.max(BOX_HEIGHT, height - (ROW_HEIGHT - BOX_HEIGHT));
        var pose = graphics.pose();
        pose.pushMatrix();
        pose.scale(placement.renderScale(client));
        try (var renderer = new Renderer2D(graphics)) {
            float keys = KEY_MIN;
            float names = 0;
            for (var row : rows) {
                keys = Math.max(keys, Math.min(MAX_BIND_WIDTH, keyWidth(renderer, row.getValue().bind)));
                names = Math.max(names, renderer.text.measure(row.getKey().name(), FONT_SIZE).width() + NAME_PADDING * 2);
            }
            float targetWidth = rows.isEmpty() ? HudStyle.emptyWidth(renderer, EMPTY, BOX_HEIGHT) : keys + names + LEAN * 2;
            if (widthMotion.value() == 0) widthMotion.reset(targetWidth);
            float width = widthMotion.update(targetWidth, 26, 1, delta);
            placement.updateAnchored(client, width, height, BOX_HEIGHT);
            float x = placement.x();
            float y = placement.y();
            renderer.opacity(reveal);
            HudPopAnimation.pop(pose, reveal, x, y, width, height, placement.touchedEdges());
            if (rows.isEmpty()) HudStyle.empty(renderer, EMPTY, x, y, BOX_HEIGHT);
            // The key leads on a big block; the name hangs off it. Lit blocks are modules that are on.
            boolean left = placement.alignLeft();
            float rowY = y;
            for (var entry : rows) {
                var module = entry.getKey();
                var animation = entry.getValue();
                float amount = animation.size.value();
                float opacity = FrameClock.smoothStep(Math.clamp((amount - 0.2f) / 0.8f, 0, 1));
                try (var rowOpacity = renderer.pushOpacity(opacity)) {
                    float lit = Math.clamp(animation.enabled.value(), 0, 1);
                    float nameBlock = renderer.text.measure(module.name(), FONT_SIZE).width() + NAME_PADDING * 2 + LEAN;
                    float keyBlock = keys + LEAN;
                    float keyX = left ? x : x + width - keyBlock;
                    float nameX = left ? keyX + keyBlock - LEAN + 2 : keyX - nameBlock + LEAN - 2;
                    HudStyle.solid(renderer, nameX, rowY, nameBlock, BOX_HEIGHT, HudStyle.dark());
                    int accent = SaturnStyle.accent();
                    int key = ARGB.srgbLerp(lit, SaturnStyle.mix(HudStyle.base(), 0xFFFFFFFF, 0.16f), accent);
                    HudStyle.solid(renderer, keyX, rowY, keyBlock, BOX_HEIGHT, key);
                    var heavy = HudStyle.heavy(renderer, animation.bind);
                    float bindSize = KEY_SIZE * Math.min(1, (MAX_BIND_WIDTH - KEY_PADDING * 2)
                            / Math.max(1, heavy.measure(animation.bind, KEY_SIZE).width()));
                    heavy.centeredInBox(animation.bind, keyX, rowY, keyBlock, BOX_HEIGHT, bindSize,
                            ARGB.srgbLerp(lit, SaturnStyle.muted(), HudStyle.on(accent)));
                    renderer.text.draw(module.name(), nameX + NAME_PADDING + LEAN / 2, renderer.text.topInBox(rowY, BOX_HEIGHT, FONT_SIZE),
                            FONT_SIZE, ARGB.srgbLerp(lit, SaturnStyle.muted(), SaturnStyle.text()));
                }
                rowY += ROW_HEIGHT * amount;
            }
        } finally {
            pose.popMatrix();
        }
    }

    private static float keyWidth(Renderer2D renderer, String bind) {
        return HudStyle.heavy(renderer, bind).measure(bind, KEY_SIZE).width() + KEY_PADDING * 2;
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
        animations.clear();
        widthMotion.reset(0);
    }

    @Override
    protected void onDisable() {
        stopDragging();
    }

    private static final class BindAnimation {
        private final SpringAnimation size = new SpringAnimation();
        private final SpringAnimation enabled = new SpringAnimation();
        private String bind = "";
    }
}
