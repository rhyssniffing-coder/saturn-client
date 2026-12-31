package dev.saturnclient.gui.screens;

import dev.saturnclient.renderer.GuiViewport;
import dev.saturnclient.renderer.Renderer2D;
import dev.saturnclient.renderer.SaturnStyle;
import dev.saturnclient.audio.SaturnSounds;
import dev.saturnclient.audio.UiSounds;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.ModuleManager;
import dev.saturnclient.systems.modules.client.ClickGuiModule;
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
        graphics.nextStratum();
        hudPanel.extractRenderState(graphics, mouseX, mouseY, partialTick);
        try (Renderer2D renderer = new Renderer2D(graphics)) {
            UiFx.draw(renderer, height);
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
        return overlay.mouseScrolled(mouseX, mouseY, horizontal, vertical)
                || super.mouseScrolled(mouseX, mouseY, horizontal, vertical);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        boolean escape = event.key() == InputConstants.KEY_ESCAPE;
        if ((!escape || hudPanel.isTyping()) && hudPanel.keyPressed(event)) return true;
        return super.keyPressed(event);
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
