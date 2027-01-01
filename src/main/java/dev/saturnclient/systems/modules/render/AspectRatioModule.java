package dev.saturnclient.systems.modules.render;

import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.settings.ModeSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;

import java.util.Locale;

public final class AspectRatioModule extends Module {
    private final ModeSetting ratio = addSetting(new ModeSetting("Ratio", "4:3", "4:3", "5:4", "16:10", "16:9", "21:9", "Custom"));
    private final IntSetting custom = addSetting(new IntSetting("Width to height", 150, 50, 300) {
        @Override
        protected String formatValue(int value) {
            return String.format(Locale.ROOT, "%.2f", value / 100.0);
        }
    });

    public AspectRatioModule() {
        super("Aspect Ratio", "Stretches the picture to another aspect ratio, such as 4:3.", Category.RENDER);
        custom.visibleWhen(() -> ratio.get().equals("Custom"));
    }

    public float aspectRatio(float original) {
        if (!isEnabled()) return original;
        return switch (ratio.get()) {
            case "4:3" -> 4f / 3;
            case "5:4" -> 5f / 4;
            case "16:10" -> 16f / 10;
            case "21:9" -> 21f / 9;
            case "Custom" -> Math.max(custom.get(), 10) / 100f;
            default -> 16f / 9;
        };
    }
}
