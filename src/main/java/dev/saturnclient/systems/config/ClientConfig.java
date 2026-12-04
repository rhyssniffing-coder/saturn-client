package dev.saturnclient.systems.config;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.Setting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;

import java.util.ArrayList;
import java.util.List;

/**
 * Client-level configuration that persists across sessions.
 */
public class ClientConfig extends Module {
    public final BooleanSetting classicMenu = addSetting(new BooleanSetting("Classic menu", false));
    
    public ClientConfig() {
        super("ClientConfig", "Client-wide configuration settings.", Category.CONFIG);
        setEnabled(true);
    }
    
    @Override
    public boolean alwaysListening() {
        return true;
    }
    
    // No tick methods needed for this config module
}