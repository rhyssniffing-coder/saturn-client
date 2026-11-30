package dev.saturnclient.systems.beta;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.settings.BindSetting;
import dev.saturnclient.settings.Setting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.systems.modules.client.ClickGuiModule;

/** Restores conservative values and turns off gameplay-affecting modules. */
public final class SafeDefaults {
    public static int apply() {
        int disabled = 0;
        for (Module module : SaturnClient.MODULES.modules()) {
            for (Setting<?> setting : module.settings()) {
                if (!(setting instanceof BindSetting)) setting.reset();
            }
            if (module instanceof ClickGuiModule) continue;
            boolean gameplay = module.category() == Category.COMBAT || module.category() == Category.MOVEMENT;
            boolean risky = ModuleProfile.of(module).risky();
            if ((gameplay || risky) && module.isEnabled()) {
                module.setEnabled(false);
                disabled++;
            }
        }
        ClickGuiModule gui = SaturnClient.MODULES.get(ClickGuiModule.class);
        if (gui != null) gui.applyBetaSafeDefaults();
        return disabled;
    }

    private SafeDefaults() {
    }
}
