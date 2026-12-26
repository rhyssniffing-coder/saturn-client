package dev.saturnclient.systems.modules.client;

import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.systems.modules.ModuleManager;

import com.mojang.blaze3d.platform.InputConstants;

public final class CycleThemeModule extends Module {
    private final ModuleManager manager;

    public CycleThemeModule(ModuleManager manager) {
        super("Cycle Theme", "Switches to the next Saturn Client theme each time you press its bind.", Category.CLIENT);
        this.manager = manager;
    }

    @Override
    protected boolean announcesToggle() {
        return false;
    }

    @Override
    protected void onEnable() {
        setEnabled(false);
        manager.get(ClickGuiModule.class).cycleTheme();
    }
}
