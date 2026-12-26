package dev.saturnclient.systems.modules.render;

import dev.saturnclient.settings.BindSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import net.minecraft.client.Minecraft;

/**
 * Smooth hold-to-zoom: scales the camera FOV down while the zoom bind is held, with eased
 * transitions and a lower mouse sensitivity. Scrolling while zoomed changes the strength until
 * the bind is released. The camera and mouse mixins read the values, so no option is changed.
 */
public final class ZoomModule extends Module {
    private static final double SENSITIVITY_SCALE = 0.55;
    private static final float SCROLL_STEP = 1.25f;
    private static final float MAX_FACTOR = 20;

    private final BindSetting holdBind = addSetting(new BindSetting("Zoom bind"));
    private final IntSetting factor = addSetting(new IntSetting("Factor", 4, 1, 10));

    private float current = 1;
    private float previous = 1;
    private float scrolled = 1;
    private boolean holding;

    public ZoomModule() {
        super("Zoom", "Smoothly zooms the camera while the zoom bind is held. Scroll to zoom further in or out.",
                Category.RENDER);
    }

    @Override
    public void tick(Minecraft client) {
        previous = current;
        holding = isHeld(client);
        if (!holding) scrolled = 1;
        float target = holding ? 1f / Math.clamp(factor.get() * scrolled, 1.01f, MAX_FACTOR) : 1f;
        current += (target - current) * 0.3f;
        if (Math.abs(current - target) < 0.001f) current = target;
    }

    @Override
    protected void onDisable() {
        current = previous = scrolled = 1;
        holding = false;
    }

    private boolean isHeld(Minecraft client) {
        return isEnabled() && client.player != null && client.gui.screen() == null && holdBind.isDown();
    }

    /** Consumes the scroll wheel while zoomed. */
    public boolean scroll(double amount) {
        if (!isEnabled() || !holding || amount == 0) return false;
        float next = amount > 0 ? scrolled * SCROLL_STEP : scrolled / SCROLL_STEP;
        scrolled = Math.clamp(next, 1.01f / factor.get(), MAX_FACTOR / factor.get());
        return true;
    }

    /** FOV scale for the current frame. */
    public float fovScale() {
        if (!isEnabled()) return 1f;
        float partial = Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false);
        return Math.clamp(previous + (current - previous) * partial, 0.05f, 1f);
    }

    public double sensitivityScale() {
        return isEnabled() && holding ? SENSITIVITY_SCALE : 1;
    }
}
