package dev.saturnclient.systems.modules.world;

import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;

import java.util.Locale;

public final class TimerModule extends Module {
    private final IntSetting multiplier = addSetting(new IntSetting("Multiplier", 15, 1, 100) {
        @Override
        protected String formatValue(int value) {
            return String.format(Locale.ROOT, "%.1fx", value / 10f);
        }
    });

    public TimerModule() {
        super("Timer", "Runs your game faster or slower than normal. 1.0x is the normal speed; servers may pull you back.", Category.PLAYER);
    }

    public float multiplier() {
        return isEnabled() ? multiplier.get() / 10f : 1f;
    }
}
