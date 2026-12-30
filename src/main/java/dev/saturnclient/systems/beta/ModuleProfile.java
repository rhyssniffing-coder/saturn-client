package dev.saturnclient.systems.beta;

import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;

import java.util.Locale;

/**
 * Conservative beta metadata for the ClickGUI detail pane.
 *
 * Values come from a module's category and description; this is not a per-module audit.
 */
public final class ModuleProfile {
    public record Info(String writes, String status, String tag, boolean newInBeta, boolean risky) {
    }

    private static final String STATUS = BetaBuildInfo.version();

    public static Info of(Module module) {
        String description = module.description() == null ? "" : module.description().trim();
        Category category = module.category();
        return new Info(writes(category, description), STATUS, categoryTag(module),
                description.toLowerCase(Locale.ROOT).contains("new in beta"), risky(category, description));
    }

    public static String categoryTag(Module module) {
        return module.category().name().toLowerCase(Locale.ROOT);
    }

    /** Plain-language tooltip: beta build and no bypass claim. */
    public static String tooltip(Module module) {
        Info info = of(module);
        return "Saturn Client " + BetaBuildInfo.version() + ". " + info.writes()
                + ". Effects are grouped by category, not audited per module. No anticheat bypass is claimed.";
    }

    private static String writes(Category category, String description) {
        String text = description.toLowerCase(Locale.ROOT);
        if (category == Category.COMBAT || category == Category.MOVEMENT || category == Category.BOTS
                || text.contains("packet") || text.contains("rotation") || text.contains("input")) {
            return "May affect input, state or packets (not audited)";
        }
        if (category == Category.CLIENT || category == Category.CONFIG) {
            return "Local client UI/settings (not audited)";
        }
        if (category == Category.RENDER || category == Category.HUD
                || text.contains("visual") || text.contains("overlay")) {
            return "Local visuals/overlay only (not audited)";
        }
        return "Local player state (not audited)";
    }

    private static boolean risky(Category category, String description) {
        if (category == Category.COMBAT || category == Category.MOVEMENT || category == Category.BOTS) return true;
        String text = description.toLowerCase(Locale.ROOT);
        return text.contains("packet") || text.contains("rotation") || text.contains("input");
    }

    private ModuleProfile() {
    }
}
