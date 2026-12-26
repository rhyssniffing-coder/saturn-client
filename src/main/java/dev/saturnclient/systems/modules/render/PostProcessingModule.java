package dev.saturnclient.systems.modules.render;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;

public final class PostProcessingModule extends Module {
    public PostProcessingModule() {
        super("Post Processing", "Adds blur and fades to the HUD and menus. Turning it off also hides Anime Sky, Fog and Ambience.", Category.CLIENT);
        setEnabled(true);
    }

    public static boolean active() {
        var module = SaturnClient.MODULES.get(PostProcessingModule.class);
        return module == null || module.isEnabled();
    }
}
