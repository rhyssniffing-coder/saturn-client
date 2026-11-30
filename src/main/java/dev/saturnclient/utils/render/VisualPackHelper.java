package dev.saturnclient.utils.render;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.systems.modules.client.ClickGuiModule;
import dev.saturnclient.systems.modules.render.NametagsModule;
import dev.saturnclient.systems.modules.render.esp.EspModule;

import java.util.Locale;

/**
 * Bundles visual-only presentation settings so ESP, nametags and menu theme can be applied
 * together without touching combat settings.
 */
public final class VisualPackHelper {
    public enum Pack {
        MINIMAL,
        TACTICAL,
        CHAOTIC
    }

    private VisualPackHelper() {
    }

    public static String normalize(String name) {
        if (name == null) return "Custom";
        String normalized = name.trim().toUpperCase(Locale.ROOT);
        return switch (normalized) {
            case "MINIMAL" -> "Minimal";
            case "TACTICAL" -> "Tactical";
            case "CHAOTIC" -> "Chaotic";
            default -> "Custom";
        };
    }

    public static void apply(String name) {
        apply(switch (normalize(name)) {
            case "Minimal" -> Pack.MINIMAL;
            case "Tactical" -> Pack.TACTICAL;
            case "Chaotic" -> Pack.CHAOTIC;
            default -> null;
        });
    }

    public static void apply(Pack pack) {
        if (pack == null) return;
        EspModule esp = module(EspModule.class);
        NametagsModule nametags = module(NametagsModule.class);
        ClickGuiModule gui = module(ClickGuiModule.class);

        if (esp != null) {
            esp.getClass(); // keep reference explicit for compile-safe module lookup
            var presetSetting = esp.settings().stream()
                    .filter(s -> "Preset".equals(s.name()))
                    .findFirst();
            presetSetting.ifPresent(setting -> {
                if (setting instanceof dev.saturnclient.settings.ChoiceSetting choice) {
                    choice.selectChoice(switch (pack) {
                        case MINIMAL -> "Minimal";
                        case TACTICAL -> "Tactical";
                        case CHAOTIC -> "Chaotic";
                    });
                }
            });
        }

        if (nametags != null) {
            setBoolean(nametags, "Distance scale", true);
            setBoolean(nametags, "Shadows", pack != Pack.MINIMAL);
        }

        // Menu theme is bundled by name; ClickGuiModule owns theme selection.
        if (gui != null) {
            setMode(gui, "Theme", switch (pack) {
                case MINIMAL -> "Low Motion";
                case TACTICAL -> "Default";
                case CHAOTIC -> "Neon";
            });
        }
    }

    private static <T extends Module> T module(Class<T> type) {
        try {
            return SaturnClient.MODULES.get(type);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static void setBoolean(Module module, String name, boolean value) {
        for (var setting : module.settings()) {
            if (name.equals(setting.name()) && setting instanceof dev.saturnclient.settings.BooleanSetting bool) {
                bool.setValue(value);
                return;
            }
        }
    }

    private static void setMode(Module module, String name, String value) {
        for (var setting : module.settings()) {
            if (name.equals(setting.name()) && setting instanceof dev.saturnclient.settings.ModeSetting mode) {
                mode.selectChoice(value);
                return;
            }
        }
    }
}
