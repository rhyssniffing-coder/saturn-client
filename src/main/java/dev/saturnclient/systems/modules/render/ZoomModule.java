package dev.saturnclient.systems.modules.render;

import dev.saturnclient.settings.BindSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;

import net.minecraft.client.Minecraft;

/**
 * Smooth hold-to-zoom: scales the camera FOV down while the zoom bind is held,
 * with eased transitions, a reduced mouse sensitivity while zoomed, and scroll
 * to fine-tune the factor. The FOV scaling itself happens in the camera mixin.
 */
public final class ZoomModule extends Module {
    private static final float SENSITIVITY_SCALE = 0.55f;

    private final BindSetting holdBind = addSetting(new BindSetting("Zoom bind"));
    private final IntSetting factor = addSetting(new IntSetting("Factor", 4, 1, 10));

    private float current = 1;
    private float previous = 1;
    private double originalSensitivity = -1;

    public ZoomModule() {
        super("Zoom", "Smoothly zooms the camera while the zoom bind is held.", Category.RENDER);
    }

    @Override
    public void tick(Minecraft client) {
        previous = current;
        boolean holding = isHeld(client);
        float target = holding ? 1f / Math.max(1.01f, factor.get()) : 1f;
        current += (target - current) * 0.3f;
        if (Math.abs(current - target) < 0.001f) current = target;
        updateSensitivity(client, holding);
    }

    @Override
    protected void onDisable() {
        current = previous = 1;
        restoreSensitivity(Minecraft.getInstance());
    }

    private boolean isHeld(Minecraft client) {
        return isEnabled() && client.player != null && client.gui.screen() == null && holdBind.isDown();
    }

    /** Interpolated FOV scale for the current frame. */
    public float fovScale() {
        if (!isEnabled()) return 1f;
        return Math.clamp(previous + (current - previous) * 0.5f, 0.05f, 1f);
    }

    private void updateSensitivity(Minecraft client, boolean holding) {
        var options = client.options;
        if (holding && originalSensitivity < 0) {
            originalSensitivity = options.sensitivity().get();
            options.sensitivity().set(originalSensitivity * SENSITIVITY_SCALE);
        } else if (!holding && originalSensitivity >= 0) {
            restoreSensitivity(client);
        }
    }

    private void restoreSensitivity(Minecraft client) {
        if (originalSensitivity >= 0) {
            client.options.sensitivity().set(originalSensitivity);
            originalSensitivity = -1;
        }
    }
}
