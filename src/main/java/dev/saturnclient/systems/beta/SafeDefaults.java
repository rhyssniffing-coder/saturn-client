package dev.saturnclient.systems.beta;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.settings.BindSetting;
import dev.saturnclient.settings.Setting;
import dev.saturnclient.settings.StringSetting;
import dev.saturnclient.systems.bots.PvpBotModule;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.systems.modules.client.ClickGuiModule;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/** Restores conservative values and turns off gameplay-affecting modules. */
public final class SafeDefaults {
    /** Shows up in the config list, so the previous setup is one click away. */
    private static final DateTimeFormatter BACKUP_NAME = DateTimeFormatter.ofPattern("'before-reset-'yyyyMMdd-HHmmss");

    public static int apply() {
        try {
            SaturnClient.CONFIGS.saveCopy(LocalDateTime.now().format(BACKUP_NAME));
        } catch (IOException | RuntimeException error) {
            // Without a way back, resetting everything is not safe.
            LoggerFactory.getLogger(SafeDefaults.class).error("Defaults not restored: could not save a backup first", error);
            return 0;
        }
        int disabled = 0;
        PvpBotModule.stopActive();
        for (Module module : SaturnClient.MODULES.modules()) {
            for (Setting<?> setting : module.settings()) {
                if (!(setting instanceof BindSetting || setting instanceof StringSetting)) setting.reset();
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
