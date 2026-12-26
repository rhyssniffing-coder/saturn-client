package dev.saturnclient.systems.modules.player;

import dev.saturnclient.settings.PercentSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;

/**
 * Raises the brightness the light map is drawn with. Vanilla refuses gamma values above 1, so
 * the value is replaced where the light map reads it and the saved option stays as it was.
 */
public final class FullBrightModule extends Module {
    private static final double MAX_GAMMA = 15.0;

    private final PercentSetting brightness = addSetting(new PercentSetting("Brightness", 100));

    public FullBrightModule() {
        super("Full Bright", "Raises the game's brightness so caves and night are easier to see.", Category.RENDER);
    }

    public double gamma(double original) {
        return isEnabled() ? Math.max(original, MAX_GAMMA * brightness.get() / 100.0) : original;
    }
}
