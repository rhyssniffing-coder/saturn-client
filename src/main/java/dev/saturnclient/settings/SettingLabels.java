package dev.saturnclient.settings;

import java.util.Map;
import java.util.regex.Pattern;

/** Turns setting names and choices, which configs store as they are, into evenly written labels. */
public final class SettingLabels {
    private static final Pattern PLAIN_WORD = Pattern.compile("[A-Z][a-z]+");
    private static final Map<String, String> FIXED = Map.ofEntries(
            Map.entry("Movefix", "Move fix"),
            Map.entry("Movefix mode", "Move fix mode"),
            Map.entry("S tap ticks", "S-Tap ticks"),
            Map.entry("Obby", "Place obsidian"),
            Map.entry("FastSpear", "Fast spear"),
            Map.entry("MenuBackground", "Menu background"),
            Map.entry("Only KillAura", "Only Kill Aura"),
            Map.entry("Ignore when AutoTrap trapping", "Ignore while Auto Trap is trapping"),
            Map.entry("Allow gapples", "Allow golden apples"),
            Map.entry("Gapple health", "Golden apple health"),
            Map.entry("Sprint / KB hits only", "Sprint and knockback hits only"),
            Map.entry("360 silent", "360 silently"),
            Map.entry("Stream safe local", "Hide when streaming"),
            Map.entry("SprintTap", "Sprint Tap"),
            Map.entry("WTap", "W-Tap"),
            Map.entry("STap", "S-Tap"),
            Map.entry("Sky Saturn", "Sky Saturn"));

    /** Sentence case: "Only On Shield Break" becomes "Only on shield break"; FOV, HUD and the like stay. */
    static String of(String name) {
        String fixed = FIXED.get(name);
        if (fixed != null) return fixed;
        String[] words = name.split(" ");
        for (int i = 1; i < words.length; i++) {
            if (PLAIN_WORD.matcher(words[i]).matches() && !words[i - 1].endsWith(".")) words[i] = words[i].toLowerCase(java.util.Locale.ROOT);
        }
        return String.join(" ", words);
    }

    /** Label of one choice; most choices are shown as they are. */
    public static String choice(String choice) {
        return FIXED.getOrDefault(choice, choice);
    }

    private SettingLabels() {
    }
}
