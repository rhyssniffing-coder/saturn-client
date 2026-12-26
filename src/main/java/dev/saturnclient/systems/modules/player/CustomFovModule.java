package dev.saturnclient.systems.modules.player;

import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;

/**
 * Replaces the field of view where the camera reads it. Vanilla only stores 30 to 110, so
 * writing wider values into the option would be refused.
 */
public final class CustomFovModule extends Module {
    private final IntSetting fov = addSetting(new IntSetting("FOV", 90, 30, 150));

    public CustomFovModule() {
        super("Custom FOV", "Sets a custom field of view while enabled, including wider than the game allows.",
                Category.RENDER);
    }

    public int fov(int original) {
        return isEnabled() ? fov.get() : original;
    }
}
