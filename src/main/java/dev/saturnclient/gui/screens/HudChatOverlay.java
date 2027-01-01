package dev.saturnclient.gui.screens;

import dev.saturnclient.renderer.FrameClock;
import dev.saturnclient.renderer.Renderer2D;
import dev.saturnclient.renderer.SaturnStyle;
import dev.saturnclient.renderer.TextRenderer;
import dev.saturnclient.audio.SaturnSounds;
import dev.saturnclient.audio.UiSounds;
import dev.saturnclient.systems.hud.HudElement;
import dev.saturnclient.systems.hud.HudOrder;
import dev.saturnclient.systems.hud.PlacedHudElement;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.systems.modules.ModuleManager;


import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import dev.saturnclient.utils.hud.HudPlacement;

import java.util.function.IntSupplier;

public final class HudChatOverlay extends Screen {
    private final ModuleManager manager;
    private final IntSupplier accent;
    private HudElement dragging;
    private HudElement hovered;
    /** Moved with the arrow keys while the mouse stood at this place. */
    private HudElement steered;
    private long steeredAt, mouseAt;
    private final FrameClock clock = new FrameClock();
    /** The frame round the element under the mouse: where it is now and how visible. */
    private float[] frame;
    private HudElement framed, frameOf;
    private float shown;
    /** Seconds for which the name tag still tells the size. */
    private float sizeShown;

    public HudChatOverlay(ModuleManager manager, IntSupplier accent) {
        super(Component.literal("HUD"));
        this.manager = manager;
        this.accent = accent;
    }

    private boolean editable(Module module) {
        return module.isEnabled() && module instanceof HudElement
                && (!(module instanceof PlacedHudElement placed) || placed.visibleForDragging());
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics) {
        int mouseX = graphics.mouseX(), mouseY = graphics.mouseY();
        mouseAt = (long) mouseX << 32 | mouseY & 0xFFFFFFFFL;
        if (minecraft.player == null || minecraft.gui.hud.isHidden()) return;
        float scale = HudPlacement.scale(minecraft);
        graphics.pose().pushMatrix();
        graphics.pose().scale(scale);
        try (var renderer = new Renderer2D(graphics)) {
            HudElement selected = dragging != null ? dragging : steered != null && steeredAt == mouseAt ? steered : topAt(mouseX, mouseY);
            float delta = clock.nextDelta();
            sizeShown = Math.max(0, sizeShown - delta);
            boolean still = dev.saturnclient.SaturnClient.MODULES.get(dev.saturnclient.systems.modules.client.ClickGuiModule.class).reduceMotion();
            if (selected != null && selected != hovered && frame == null) shown = 0;
            shown = still ? selected == null ? 0 : 1 : FrameClock.approach(shown, selected == null ? 0 : 1, 16, delta);
            if (selected != null) framed = selected;
            if (framed == null || shown < .02f) {
                frame = null;
            } else {
                try (var fade = renderer.pushOpacity(shown)) {
                    outline(renderer, framed, scale, still ? 1 : delta);
                }
            }
            if (selected != null && selected != hovered) UiSounds.play(SaturnSounds.HOVER);
            hovered = selected;
        } finally {
            graphics.pose().popMatrix();
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (minecraft.player == null || minecraft.gui.hud.isHidden()) return false;
        HudElement hud = topAt(event.x(), event.y());
        if (hud == null || !hud.mouseClicked(event)) return false;
        dragging = hud;
        UiFx.tap(event.x(), event.y());
        HudOrder.raise(hud);
        UiSounds.play(SaturnSounds.KEY_LATCH);
        return true;
    }

    boolean holding() {
        return dragging != null;
    }

    private PlacedHudElement reachable() {
        return (dragging != null ? dragging : hovered) instanceof PlacedHudElement placed ? placed : null;
    }

    /** The wheel over an element changes its size, without having to hold it. Only in the HUD editor; in chat the wheel belongs to the chat. */
    boolean resizeHovered(double amount) {
        PlacedHudElement placed = reachable();
        if (placed == null || amount == 0) return false;
        float before = placed.placement().targetSize();
        placed.placement().resize(amount);
        if (placed.placement().targetSize() != before) UiSounds.slide(placed, (placed.placement().targetSize() - 0.5f) / 2);
        sizeShown = 1.2f;
        return true;
    }

    boolean nudgeHovered(float stepX, float stepY) {
        PlacedHudElement placed = reachable();
        if (placed == null) return false;
        placed.placement().nudge(stepX, stepY);
        // It may leave the mouse behind; the keys keep steering it until the mouse moves.
        steered = (HudElement) placed;
        steeredAt = mouseAt;
        UiSounds.play(SaturnSounds.SLIDER);
        return true;
    }

    boolean resetHovered() {
        PlacedHudElement placed = reachable();
        if (placed == null || placed.placement().targetSize() == 1) return false;
        placed.placement().resetSize();
        sizeShown = 1.2f;
        UiSounds.play(SaturnSounds.SWIPE);
        return true;
    }

    private HudElement topAt(double x, double y) {
        var ordered = HudOrder.ordered(manager.modules());
        for (int i = ordered.size() - 1; i >= 0; i--) {
            HudElement hud = ordered.get(i);
            if (hud instanceof Module module && editable(module) && contains(hud, x, y)) return hud;
        }
        return null;
    }

    private static boolean contains(HudElement hud, double x, double y) {
        return hud.editorBounds().contains(x, y);
    }

    private void outline(Renderer2D renderer, HudElement hud, float scale, float delta) {
        var bounds = hud.editorBounds();
        float left = bounds.x() / scale;
        float top = bounds.y() / scale;
        float right = (bounds.x() + bounds.width()) / scale;
        float bottom = (bounds.y() + bounds.height()) / scale;
        int glow = accent.getAsInt() | 0xFF000000;
        boolean held = hud == dragging;
        // The frame glides from one element to the next; one that is held keeps it tight.
        float[] goal = {left, top, right, bottom};
        if (frame == null || held && frameOf == hud) frame = goal;
        else for (int i = 0; i < 4; i++) frame[i] = FrameClock.approach(frame[i], goal[i], 24, delta);
        frameOf = hud;
        left = frame[0];
        top = frame[1];
        right = frame[2];
        bottom = frame[3];
        float width = right - left, height = bottom - top;
        if (hud instanceof PlacedHudElement placed) {
            float radius = Math.min(placed.cornerRadius() * placed.placement().currentScale() / scale, Math.min(width, height) / 2);
            // Rings outside the element, so what it shows keeps its own colours.
            for (int ring = 1; ring <= 3; ring++) {
                float out = ring * 1.2f;
                renderer.sdf.border(left - out, top - out, width + out * 2, height + out * 2, radius + out, 1.2f,
                        SaturnStyle.alpha(glow, (held ? 0.55f : 0.32f) / ring));
            }
            renderer.sdf.dockedBorder(left, top, width, height, radius, 1.2f, held ? glow : 0xE6FFFFFF, 0);
        } else {
            renderer.sdf.dockedBorder(left, top, width, height, 0, 1.2f, held ? glow : 0xE6FFFFFF, 0);
        }
        // Name tag above the element, or below it at the top of the screen.
        if (!(hud instanceof Module module)) return;
        TextRenderer bold = renderer.text.withFont(TextRenderer.Font.INTER_SEMIBOLD);
        String tag = module.name();
        if (hud instanceof PlacedHudElement placed && (sizeShown > 0 || placed.placement().targetSize() != 1)) {
            tag += "  " + Math.round(placed.placement().targetSize() * 100) + "%";
        }
        float size = 8, tagWidth = bold.measure(tag, size).width() + 12, tagHeight = 14;
        float tagX = Math.clamp(left, 2, Math.max(2, this.width / scale - tagWidth - 2));
        float tagY = top - tagHeight - 4 < 2 ? bottom + 4 : top - tagHeight - 4;
        renderer.sdf.roundedRect(tagX, tagY, tagWidth, tagHeight, 5, 0xE60D0D13);
        renderer.sdf.border(tagX, tagY, tagWidth, tagHeight, 5, 0.8f, 0x80FFFFFF);
        bold.draw(tag, tagX + 6, tagY + tagHeight / 2 - bold.lineHeight(size) / 2, size, 0xFFFFFFFF);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double deltaX, double deltaY) {
        if (dragging != null) return dragging.mouseDragged(event);
        return super.mouseDragged(event, deltaX, deltaY);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        if (dragging instanceof PlacedHudElement placed) {
            placed.placement().resize(vertical);
            UiSounds.play(SaturnSounds.SLIDER);
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (dragging != null && dragging.mouseReleased(event)) {
            UiSounds.play(SaturnSounds.SLIDER, .85f);
            UiFx.on(event.x(), event.y());
            dragging = null;
            return true;
        }
        return super.mouseReleased(event);
    }

    @Override
    public void removed() {
        if (dragging != null) dragging.stopDragging();
        dragging = null;
        hovered = null;
        for (Module module : manager.modules()) {
            if (module instanceof HudElement hud) hud.stopDragging();
        }
        super.removed();
    }
}
