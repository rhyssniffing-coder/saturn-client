package dev.saturnclient.systems.modules.player;

import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;

/**
 * Removes the blindness, darkness and nausea effects from the picture. The mixins ask this
 * module while drawing, so the player's own accessibility sliders are never touched.
 */
public final class AntiBlindModule extends Module {
    private final BooleanSetting blindness = addSetting(new BooleanSetting("Blindness", true));
    private final BooleanSetting darkness = addSetting(new BooleanSetting("Darkness", true));
    private final BooleanSetting nausea = addSetting(new BooleanSetting("Nausea", true));

    public AntiBlindModule() {
        super("Anti Blind", "Removes the blindness, darkness and nausea effects from your screen.", Category.RENDER);
    }

    public boolean hidesBlindness() {
        return isEnabled() && blindness.get();
    }

    public boolean hidesDarkness() {
        return isEnabled() && darkness.get();
    }

    public boolean hidesNausea() {
        return isEnabled() && nausea.get();
    }
}
