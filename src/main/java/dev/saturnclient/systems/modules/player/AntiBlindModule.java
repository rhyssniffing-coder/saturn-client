package dev.saturnclient.systems.modules.player;

import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;

import net.minecraft.client.Minecraft;

/**
 * Suppresses the darkness and nausea screen distortion while enabled, then
 * restores the player's accessibility sliders on disable.
 */
public final class AntiBlindModule extends Module {
    private final BooleanSetting darkness = addSetting(new BooleanSetting("Darkness", true));
    private final BooleanSetting nausea = addSetting(new BooleanSetting("Nausea", true));

    private double originalDarkness = 1.0;
    private double originalNausea = 1.0;
    private boolean captured;

    public AntiBlindModule() {
        super("Anti Blind", "Reduces darkness and nausea screen effects while enabled.", Category.PLAYER);
    }

    @Override
    protected void onEnable() {
        var options = Minecraft.getInstance().options;
        originalDarkness = options.darknessEffectScale().get();
        originalNausea = options.screenEffectScale().get();
        captured = true;
        apply();
    }

    @Override
    protected void onDisable() {
        var options = Minecraft.getInstance().options;
        options.darknessEffectScale().set(captured ? originalDarkness : 1.0);
        options.screenEffectScale().set(captured ? originalNausea : 1.0);
        captured = false;
    }

    @Override
    public void tick(Minecraft client) {
        apply();
    }

    private void apply() {
        var options = Minecraft.getInstance().options;
        options.darknessEffectScale().set(darkness.get() ? 0.0 : originalDarkness);
        options.screenEffectScale().set(nausea.get() ? 0.0 : originalNausea);
    }
}
