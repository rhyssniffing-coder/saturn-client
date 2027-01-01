package dev.saturnclient.gui.screens;

import dev.saturnclient.renderer.GuiViewport;
import dev.saturnclient.renderer.Renderer2D;
import dev.saturnclient.renderer.SaturnStyle;
import dev.saturnclient.audio.SaturnSounds;
import dev.saturnclient.audio.UiSounds;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.ModuleManager;
import dev.saturnclient.systems.modules.client.ClickGuiModule;
import dev.saturnclient.renderer.FrameClock;
import dev.saturnclient.utils.hud.HudPlacement;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.function.IntSupplier;


public final class HudEditorScreen extends Screen {
    private final ModuleManager manager;
    private final HudChatOverlay overlay;
    private static ClickGuiScreen hudPanel;
    private boolean panelDragging;
    private final Screen returnTo;
    private final boolean switched;
    private final FrameClock clock = new FrameClock();
    /** 0 to 1: how far the panel has made room for the element being dragged. */
    private float aside;

    public HudEditorScreen(ModuleManager manager, IntSupplier accent, Screen returnTo, boolean switched) {
        super(Component.literal("HUD Editor"));
        this.switched = switched;
        this.manager = manager;
        this.returnTo = returnTo;
        overlay = new HudChatOverlay(manager, accent);
        if (hudPanel == null) hudPanel = new ClickGuiScreen(manager, null, accent, new Category[] {Category.HUD}, true);
    }

    public Screen returnTo() {
        return returnTo;
    }

    public static boolean isTyping() {
        HudEditorScreen editor = active();
        return editor != null && hudPanel != null && hudPanel.isTyping();
    }

    public static boolean isBinding() {
        HudEditorScreen editor = active();
        return editor != null && hudPanel != null && hudPanel.isBinding();
    }

    private static HudEditorScreen active() {
        return Minecraft.getInstance().gui.screen() instanceof HudEditorScreen editor ? editor : null;
    }

    @Override
    protected void init() {
        overlay.init(width, height);
        hudPanel.init(width, height);
    }

    @Override
    public void resize(int width, int height) {
        super.resize(width, height);
        overlay.resize(width, height);
        hudPanel.resize(width, height);
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        if (minecraft.level == null) extractPanorama(graphics, partialTick);
    }

    public static void drawGrid(Minecraft client, GuiGraphicsExtractor graphics) {
        float scale = HudPlacement.scale(client);
        var viewport = GuiViewport.atScale(client, scale);
        float line = 1 / Math.max(client.getWindow().getGuiScale() * scale, 0.0001f);
        int minor = 0x0FFFFFFF;
        int major = SaturnStyle.alpha(SaturnStyle.accent(), 0x34);
        int columns = (int) Math.ceil(viewport.width() / HudPlacement.GRID);
        int rows = (int) Math.ceil(viewport.height() / HudPlacement.GRID);
        graphics.pose().pushMatrix();
        graphics.pose().scale(scale);
        try (Renderer2D renderer = new Renderer2D(graphics)) {
            for (int i = 1; i < columns; i++) {
                renderer.fill(i * HudPlacement.GRID, 0, line, viewport.height(), i % 4 == 0 ? major : minor);
            }
            for (int i = 1; i < rows; i++) {
                renderer.fill(0, i * HudPlacement.GRID, viewport.width(), line, i % 4 == 0 ? major : minor);
            }
        } finally {
            graphics.pose().popMatrix();
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        boolean overPanel = panelDragging || hudPanel.contains(mouseX, mouseY);
        overlay.extractRenderState(graphics, overPanel ? -1 : mouseX, overPanel ? -1 : mouseY, partialTick);
        // The panel gets out of the way while an element is held, so the place under it can be seen.
        float delta = clock.nextDelta();
        boolean still = dev.saturnclient.SaturnClient.MODULES.get(dev.saturnclient.systems.modules.client.ClickGuiModule.class).reduceMotion();
        aside = still ? overlay.holding() ? 1 : 0 : FrameClock.approach(aside, overlay.holding() ? 1 : 0, 14, delta);
        hudPanel.presence = 1 - .9f * aside;
        graphics.nextStratum();
        hudPanel.extractRenderState(graphics, mouseX, mouseY, partialTick);
        try (Renderer2D renderer = new Renderer2D(graphics)) {
            try (var fade = renderer.pushOpacity(1 - aside)) {
                drawHelp(renderer);
            }
            UiFx.draw(renderer, height);
        }
    }

    private static final String[] HELP = {"DRAG", "Move", "SCROLL", "Resize", "ARROWS", "Nudge", "SHIFT", "No grid", "R", "Normal size", "ESC", "Done"};

    /** One quiet line above the hotbar that tells what the mouse and the keys do here. It leaves while something is dragged. */
    private void drawHelp(Renderer2D renderer) {
        if (minecraft.player == null || aside > .98f) return;
        float s = Math.clamp(Math.min(width / 960f, height / 540f), .7f, 1.5f), h = 20 * s, pad = 10 * s;
        var bold = PageStyle.semibold(renderer);
        float w = pad * 2 - 12 * s;
        for (int i = 0; i < HELP.length; i += 2) {
            w += bold.measure(HELP[i], 7.5f * s).width() + 9 * s + 5 * s + renderer.text.measure(HELP[i + 1], 9 * s).width() + 12 * s;
        }
        float x = (width - w) / 2, y = height - h - 56 * s;
        renderer.graphics().nextStratum();
        renderer.sdf.shadow(x, y + 2 * s, w, h, h / 2, 10 * s, 0x66000000);
        renderer.sdf.roundedRect(x, y, w, h, h / 2, 0xE60D0D13);
        renderer.sdf.border(x, y, w, h, h / 2, .8f * s, 0x40FFFFFF);
        x += pad;
        for (int i = 0; i < HELP.length; i += 2) {
            float key = bold.measure(HELP[i], 7.5f * s).width() + 9 * s;
            renderer.sdf.roundedRect(x, y + 4 * s, key, h - 8 * s, 4 * s, 0x2EFFFFFF);
            bold.centeredInBox(HELP[i], x, y + 4 * s, key, h - 8 * s, 7.5f * s, 0xFFFFFFFF);
            x += key + 5 * s;
            renderer.text.draw(HELP[i + 1], x, renderer.text.topInBox(y, h, 9 * s), 9 * s, 0xFFC4C6D4);
            x += renderer.text.measure(HELP[i + 1], 9 * s).width() + 12 * s;
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (hudPanel.contains(event.x(), event.y()) || hudPanel.isTyping()) {
            panelDragging = true;
            UiFx.tap(event.x(), event.y());
            return hudPanel.mouseClicked(event, doubleClick);
        }
        return overlay.mouseClicked(event, doubleClick) || super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double deltaX, double deltaY) {
        if (panelDragging) return hudPanel.mouseDragged(event, deltaX, deltaY);
        return overlay.mouseDragged(event, deltaX, deltaY) || super.mouseDragged(event, deltaX, deltaY);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (panelDragging) {
            panelDragging = false;
            return hudPanel.mouseReleased(event);
        }
        return overlay.mouseReleased(event) || super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        if (hudPanel.contains(mouseX, mouseY)) return hudPanel.mouseScrolled(mouseX, mouseY, horizontal, vertical);
        return overlay.resizeHovered(vertical)
                || super.mouseScrolled(mouseX, mouseY, horizontal, vertical);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        boolean escape = event.key() == InputConstants.KEY_ESCAPE;
        if ((!escape || hudPanel.isTyping()) && hudPanel.keyPressed(event)) return true;
        float step = event.hasShiftDown() ? 8 : 1;
        boolean used = switch (event.key()) {
            case InputConstants.KEY_LEFT -> overlay.nudgeHovered(-step, 0);
            case InputConstants.KEY_RIGHT -> overlay.nudgeHovered(step, 0);
            case InputConstants.KEY_UP -> overlay.nudgeHovered(0, -step);
            case InputConstants.KEY_DOWN -> overlay.nudgeHovered(0, step);
            case InputConstants.KEY_R -> overlay.resetHovered();
            default -> false;
        };
        return used || super.keyPressed(event);
    }

    @Override
    public boolean keyReleased(KeyEvent event) {
        return hudPanel.keyReleased(event) || super.keyReleased(event);
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        return hudPanel.charTyped(event) || super.charTyped(event);
    }

    @Override
    public void tick() {
        super.tick();
        hudPanel.tick();
    }

    @Override
    public void removed() {
        overlay.removed();
        hudPanel.removed();
        super.removed();
    }

    @Override
    public void onClose() {
        if (switched) manager.get(ClickGuiModule.class).returnFromHudEditor();
        else exit();
    }

    public void exit() {
        UiSounds.play(SaturnSounds.PANEL_CLOSE);
        minecraft.gui.setScreen(returnTo);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
