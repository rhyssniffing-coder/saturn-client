package dev.saturnclient.systems.modules.client;

import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.systems.modules.ModuleManager;

public final class HudEditorModule extends Module {
    private final ModuleManager manager;

    public HudEditorModule(ModuleManager manager) {
        super("HUD Editor", "Opens the editor for moving, resizing and switching HUD elements.", Category.CLIENT);
        this.manager = manager;
    }

    @Override
    protected boolean announcesToggle() {
        return false;
    }

    @Override
    protected void onEnable() {
        setEnabled(false);
        manager.get(ClickGuiModule.class).openHudEditor();
    }
}
