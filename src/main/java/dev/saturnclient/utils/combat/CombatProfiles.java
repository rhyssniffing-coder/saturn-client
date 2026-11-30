package dev.saturnclient.utils.combat;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.ChoiceSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.systems.modules.Module;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Local-only combat profile definitions used by the Combat Profiles module.
 *
 * <p>Profiles write ordinary module settings by name. They never enable a
 * module automatically and never claim an anticheat bypass; the intent is to
 * reduce mechanical mismatches while keeping beta defaults conservative.</p>
 */
public final class CombatProfiles {
    public static final List<String> NAMES = List.of(
            "Crystal Balanced",
            "Anchor Balanced",
            "Saturn Guard",
            "Local Unrestricted (opt-in)",
            "Donut Cluster (opt-in)"
    );

    private static final Map<String, Map<String, Map<String, Object>>> PROFILES = Map.of(
            "Crystal Balanced", Map.of(
                    "CrystalAura", values("Break delay", 2, "Max self damage", 8, "Raycast", "Normal"),
                    "AutoCrystal", values("Break delay", 2, "Place delay", 2),
                    "AutoTotem", values("Mode", "Inventory"),
                    "Criticals", values("Mode", "Legit"),
                    "Velocity", values("Mode", "Conservative"),
                    "StunCob", values("FOV", 180)
            ),
            "Anchor Balanced", Map.of(
                    "AutoAnchor", values("Place delay", 2, "Switch delay", 2),
                    "AnchorAura", values("Explode delay", 2, "Raycast", "Normal"),
                    "ShieldBreaker", values("Swap back delay", 3),
                    "AutoTotem", values("Mode", "Inventory")
            ),
            "Saturn Guard", Map.of(
                    "AutoTotem", values("Mode", "Inventory"),
                    "Criticals", values("Mode", "Legit"),
                    "Velocity", values("Mode", "Conservative"),
                    "CrystalAura", values("Max self damage", 4, "Raycast", "Normal"),
                    "StunCob", values("FOV", 120)
            ),
            "Local Unrestricted (opt-in)", Map.of(
                    "CrystalAura", values("Break delay", 1, "Raycast", "Target"),
                    "AutoCrystal", values("Break delay", 1),
                    "AutoTotem", values("Mode", "Silent"),
                    "Velocity", values("Mode", "Custom")
            ),
            "Donut Cluster (opt-in)", Map.of(
                    "Bed Macro", values("Timing", "Next tick", "Self distance", 5, "Require air above", true),
                    "AutoCrystal", values("Place delay", 2, "Break delay", 2),
                    "AnchorAura", values("Explode delay", 2),
                    "AutoTotem", values("Mode", "Inventory")
            )
    );

    private CombatProfiles() {
    }

    public static void apply(String profile) {
        var changes = PROFILES.get(profile);
        if (changes == null) {
            return;
        }
        for (Module module : SaturnClient.MODULES.modules()) {
            var wanted = changes.get(module.name());
            if (wanted == null) {
                continue;
            }
            for (var setting : module.settings()) {
                Object value = wanted.get(setting.name());
                if (value == null) {
                    continue;
                }
                if (setting instanceof IntSetting number && value instanceof Number amount) {
                    number.setValue(amount.intValue());
                } else if (setting instanceof BooleanSetting flag && value instanceof Boolean enabled) {
                    flag.setValue(enabled);
                } else if (setting instanceof ChoiceSetting choice && value instanceof String text
                        && choice.choices().contains(text)) {
                    choice.selectChoice(text);
                }
            }
        }
        CombatLabState.report("Profile applied: " + profile, CombatLabState.Phase.IDLE, "-", -1, "unchanged");
    }

    private static Map<String, Object> values(Object... pairs) {
        Map<String, Object> result = new HashMap<>();
        for (int index = 0; index + 1 < pairs.length; index += 2) {
            result.put((String) pairs[index], pairs[index + 1]);
        }
        return result;
    }
}
