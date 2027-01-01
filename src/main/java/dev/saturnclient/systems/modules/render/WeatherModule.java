package dev.saturnclient.systems.modules.render;

import dev.saturnclient.settings.ModeSetting;
import dev.saturnclient.settings.PercentSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;

/** Changes the weather you see. The real weather still decides things like Riptide. */
public final class WeatherModule extends Module {
    private final ModeSetting weather = addSetting(new ModeSetting("Weather", "Clear", "Clear", "Rain", "Thunder"));
    private final PercentSetting strength = addSetting(new PercentSetting("Strength", 100));

    public WeatherModule() {
        super("Weather Changer", "Shows clear sky, rain or a thunderstorm, whatever the server's weather is.", Category.RENDER);
        strength.visibleWhen(() -> !weather.get().equals("Clear"));
    }

    public float rain(float real) {
        if (!isEnabled()) return real;
        return weather.get().equals("Clear") ? 0 : strength.get() / 100f;
    }

    public float thunder(float real) {
        if (!isEnabled()) return real;
        return weather.get().equals("Thunder") ? strength.get() / 100f : 0;
    }
}
