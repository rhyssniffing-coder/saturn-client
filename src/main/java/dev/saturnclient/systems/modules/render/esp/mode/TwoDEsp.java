package dev.saturnclient.systems.modules.render.esp.mode;

import dev.saturnclient.renderer.EspProjection;
import dev.saturnclient.renderer.Renderer2D;
import dev.saturnclient.renderer.SaturnStyle;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.settings.PercentSetting;
import dev.saturnclient.systems.modules.render.esp.EspModule;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import org.joml.Matrix4f;

public final class TwoDEsp extends EspMode {
    private final IntSetting thickness = add(new IntSetting("Box width", 1, 1, 4));
    private final PercentSetting fill = add(new PercentSetting("Box fill", 10));
    private final BooleanSetting health = add(new BooleanSetting("Health bar", true));

    public TwoDEsp(EspModule module) {
        super(module, "2D");
    }

    @Override
    public void render(Minecraft client, GuiGraphicsExtractor graphics) {
        var camera = client.gameRenderer.mainCamera();
        var matrix = camera.getViewRotationProjectionMatrix(new Matrix4f());
        float tick = client.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        try (var renderer = new Renderer2D(graphics)) {
            for (var player : client.level.players()) {
                if (!module.shouldRender(player)) {
                    continue;
                }
                var offset = player.getPosition(tick).subtract(player.position());
                var bounds = EspProjection.project(player.getBoundingBox().move(offset), camera.position(), matrix,
                        graphics.guiWidth(), graphics.guiHeight());
                if (bounds != null) {
                    drawBox(renderer, bounds.x(), bounds.y(), bounds.width(), bounds.height(),
                            player.getHealth() / Math.max(1, player.getMaxHealth()), module.color(player));
                }
            }
        }
    }

    public void drawBox(Renderer2D renderer, float x, float y, float width, float height, float healthFraction, int baseColor) {
        int color = SaturnStyle.mix(baseColor, SaturnStyle.ring(), 0.55f);
        if (fill.get() > 0) {
            renderer.fill(x, y, width, height,
                    SaturnStyle.alpha(color, Math.round(255 * fill.get() / 100f)));
        }
        renderer.sdf.border(x - 1, y - 1, width + 2, height + 2, 0, thickness.get() + 2,
                SaturnStyle.alpha(SaturnStyle.panelInset(), 0xCC));
        renderer.sdf.border(x - 1, y - 1, width + 2, height + 2, 0, 1, SaturnStyle.borderSoft());
        renderer.sdf.border(x, y, width, height, 0, thickness.get(), color);
        if (health.get()) {
            float amount = Math.clamp(healthFraction, 0, 1);
            renderer.fill(x - 6, y - 1, 4, height + 2,
                    SaturnStyle.alpha(SaturnStyle.panelInset(), 0xDD));
            int healthy = SaturnStyle.mix(SaturnStyle.good(), SaturnStyle.ring(), 0.35f);
            int healthColor = amount < 0.5f
                    ? SaturnStyle.mix(SaturnStyle.danger(), SaturnStyle.caution(), amount * 2f)
                    : SaturnStyle.mix(SaturnStyle.caution(), healthy, (amount - 0.5f) * 2f);
            renderer.fill(x - 5, y + height * (1 - amount), 2, height * amount, healthColor);
        }
    }

    public void drawBox(Renderer2D renderer, float x, float y, float width, float height, float healthFraction) {
        drawBox(renderer, x, y, width, height, healthFraction, module.color());
    }

    public void applyPreset(int boxWidth, int fillPercent, boolean healthBar) {
        thickness.setValue(boxWidth);
        fill.setValue(fillPercent);
        health.setValue(healthBar);
    }
}
