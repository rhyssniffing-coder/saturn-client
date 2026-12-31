package dev.saturnclient.systems.bots;

import dev.saturnclient.settings.Setting;

/** Lets a module fold away the settings most players never need. The Bots page keeps them closed under "Advanced". */
public interface AdvancedSettings {
    boolean advanced(Setting<?> setting);
}
