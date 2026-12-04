package dev.saturnclient.systems.modules.player;

import dev.saturnclient.settings.PercentSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;

import net.minecraft.client.Minecraft;

/**
 * Raises the vanilla gamma option while enabled and restores the user's
 * original value when turned off. No world or render state is modified.
 */
public final class FullBrightModule extends Module {
    private static final double MAX_GAMMA = 15.0;

    private final PercentSetting brightness = addSetting(new PercentSetting("Brightness", 100));

    private double originalGamma = 1.0;
    private boolean captured;

    public FullBrightModule() {
        super("Full Bright", "Raises the game's brightness so caves and night are easier to see.", Category.PLAYER);
    }

    @Override
    protected void onEnable() {
        originalGamma = Minecraft.getInstance().options.gamma().get();
        captured = true;
        apply();
    }

    @Override
    protected void onDisable() {
        var options = Minecraft.getInstance().options;
        options.gamma().set(captured ? originalGamma : 1.0);
        captured = false;
    }

    @Override
    public void tick(Minecraft client) {
        apply();
    }

    private void apply() {
        double value = MAX_GAMMA * (brightness.get() / 100.0);
        var options = Minecraft.getInstance().options;
        if (options.gamma().get() != value) {
            options.gamma().set(value);
        }
    }
}
