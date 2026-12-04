package dev.saturnclient.systems.modules.render;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.OverlayRenderEvent;
import dev.saturnclient.renderer.Renderer2D;
import dev.saturnclient.renderer.SaturnStyle;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.ColorSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.utils.hud.HudPlacement;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.debug.DebugScreenEntries;

public final class CrosshairModule extends Module {
    private final ColorSetting color = addSetting(new ColorSetting("Color", 0xFFFFFFFF));
    private final IntSetting gap = addSetting(new IntSetting("Gap", 2, 0, 16));
    private final IntSetting length = addSetting(new IntSetting("Length", 4, 1, 24));
    private final IntSetting thickness = addSetting(new IntSetting("Thickness", 1, 1, 6));
    private final BooleanSetting dot = addSetting(new BooleanSetting("Dot", false));
    private final IntSetting dotSize = addSetting(new IntSetting("Dot size", 1, 1, 6) {
        @Override
        public boolean isVisible() {
            return dot.get();
        }
    });
    private final BooleanSetting outline = addSetting(new BooleanSetting("Outline", true));
    private final IntSetting outlineWidth = addSetting(new IntSetting("Outline width", 1, 1, 3) {
        @Override
        public boolean isVisible() {
            return outline.get();
        }
    });

    public CrosshairModule() {
        super("Crosshair", "Draws a customizable crosshair with color, gap, dot and outline controls.", Category.RENDER);
    }

    /** True only when this module replaces the vanilla crosshair on the next HUD pass. */
    public static boolean shouldReplaceVanilla(Minecraft client) {
        CrosshairModule module = SaturnClient.MODULES.get(CrosshairModule.class);
        return module.canDraw(client) && !debug3DCrosshair(client);
    }

    private boolean canDraw(Minecraft client) {
        return isEnabled() && client.player != null && client.level != null && !client.gui.hud.isHidden()
                && (client.gui.screen() == null || HudPlacement.canDrag(client));
    }

    /** F3's 3D crosshair is a debug aid and must keep drawing. */
    private static boolean debug3DCrosshair(Minecraft client) {
        return client.debugEntries != null
                && client.debugEntries.isCurrentlyEnabled(DebugScreenEntries.THREE_DIMENSIONAL_CROSSHAIR);
    }

    public void render(Minecraft client, GuiGraphicsExtractor graphics) {
        if (!canDraw(client) || debug3DCrosshair(client)) return;

        float scale = HudPlacement.scale(client);
        float centerX = graphics.guiWidth() / scale / 2f;
        float centerY = graphics.guiHeight() / scale / 2f;
        int main = color.get() | 0xFF000000;
        int outlineColor = SaturnStyle.alpha(SaturnStyle.panelInset(), 0xE6);
        int gapValue = gap.get();
        int len = length.get();
        int thick = thickness.get();

        var pose = graphics.pose();
        pose.pushMatrix();
        pose.scale(scale);
        try (var renderer = new Renderer2D(graphics)) {
            drawArm(renderer, centerX - gapValue - len, centerY - thick / 2f, len, thick, main, outlineColor);
            drawArm(renderer, centerX + gapValue, centerY - thick / 2f, len, thick, main, outlineColor);
            drawArm(renderer, centerX - thick / 2f, centerY - gapValue - len, thick, len, main, outlineColor);
            drawArm(renderer, centerX - thick / 2f, centerY + gapValue, thick, len, main, outlineColor);
            if (dot.get()) {
                int d = dotSize.get();
                float dotX = centerX - d / 2f;
                float dotY = centerY - d / 2f;
                if (outline.get()) {
                    int o = outlineWidth.get();
                    renderer.fill(dotX - o, dotY - o, d + o * 2f, d + o * 2f, outlineColor);
                }
                renderer.fill(dotX, dotY, d, d, main);
            }
        } finally {
            pose.popMatrix();
        }
    }

    private void drawArm(Renderer2D renderer, float x, float y, float width, float height, int main, int outlineColor) {
        if (outline.get()) {
            int o = outlineWidth.get();
            renderer.fill(x - o, y - o, width + o * 2f, height + o * 2f, outlineColor);
        }
        renderer.fill(x, y, width, height, main);
    }

    @EventHandler(priority = 15)
    private void onOverlayRender(OverlayRenderEvent event) {
        render(event.client(), event.graphics());
    }
}
