package dev.saturnclient.systems.modules.player;

import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;

import net.minecraft.client.Minecraft;

/**
 * Temporarily applies a custom field of view and restores the player's own
 * FOV setting on disable.
 */
public final class CustomFovModule extends Module {
    private final IntSetting fov = addSetting(new IntSetting("FOV", 90, 30, 150));

    private int originalFov = 70;
    private boolean captured;

    public CustomFovModule() {
        super("Custom FOV", "Sets a custom field of view while enabled and restores the original on disable.",
                Category.PLAYER);
    }

    @Override
    protected void onEnable() {
        var options = Minecraft.getInstance().options;
        originalFov = options.fov().get();
        captured = true;
        options.fov().set(fov.get());
    }

    @Override
    protected void onDisable() {
        var options = Minecraft.getInstance().options;
        options.fov().set(captured ? originalFov : 70);
        captured = false;
    }

    @Override
    public void tick(Minecraft client) {
        var options = Minecraft.getInstance().options;
        if (options.fov().get() != fov.get()) {
            options.fov().set(fov.get());
        }
    }
}
