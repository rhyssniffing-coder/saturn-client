package dev.saturnclient.utils.combat;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.ChoiceSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.settings.Setting;
import dev.saturnclient.systems.modules.Module;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Beta combat profiles with explicit apply and revert.
 *
 * <p>Profile keys are module class simple names and setting names are the
 * names shown in the GUI. Every key is validated before any setting is changed;
 * unresolved keys are skipped and reported. Profiles never enable modules and
 * no bypass is claimed.</p>
 */
public final class CombatProfiles {
    public static final List<String> NAMES = List.of(
            "Crystal Balanced",
            "Anchor Balanced",
            "Saturn Guard",
            "Custom",
            "Cluster"
    );

    private static final Map<String, Map<String, Map<String, Object>>> PROFILES = Map.of(
            "Crystal Balanced", Map.of(
                    "CrystalAuraModule", values("Break delay", 2, "Max self damage", 8, "Raycast", "Normal"),
                    "AutoCrystalModule", values("Break delay", 2, "Place delay", 2),
                    "AutoTotemModule", values("Mode", "Inventory"),
                    "CriticalsModule", values("Mode", "Legit"),
                    "VelocityModule", values("Mode", "Conservative")
            ),
            "Anchor Balanced", Map.of(
                    "AutoAnchorModule", values("Place delay", 2, "Switch delay", 2),
                    "AnchorAuraModule", values("Explode delay", 2, "Raycast", "Normal"),
                    "ShieldbreakerModule", values("Swap back delay", 3),
                    "AutoTotemModule", values("Mode", "Inventory")
            ),
            "Saturn Guard", Map.of(
                    "AutoTotemModule", values("Mode", "Inventory"),
                    "CriticalsModule", values("Mode", "Legit"),
                    "VelocityModule", values("Mode", "Conservative"),
                    "CrystalAuraModule", values("Max self damage", 4, "Raycast", "Normal")
            ),
            "Custom", Map.of(
                    "CrystalAuraModule", values("Break delay", 1, "Raycast", "Target"),
                    "AutoCrystalModule", values("Break delay", 1),
                    "AutoTotemModule", values("Mode", "Silent"),
                    "VelocityModule", values("Mode", "Custom")
            ),
            "Cluster", Map.of(
                    "BedMacroModule", values("Place delay", 2, "Self distance", 3, "Cooldown", 1000),
                    "AutoCrystalModule", values("Place delay", 2, "Break delay", 2),
                    "AnchorAuraModule", values("Explode delay", 2),
                    "AutoTotemModule", values("Mode", "Inventory")
            )
    );

    private static List<Change> lastApplied = List.of();
    private static String lastName = "-";

    private CombatProfiles() {
    }

    public static void apply(String profile) {
        Map<String, Map<String, Object>> wanted = profile == null ? null : PROFILES.get(profile);
        if (wanted == null) {
            report("Apply", "Unknown profile", profile == null ? "-" : profile,
                    -1, "unresolved");
            return;
        }

        List<Change> changes = new ArrayList<>();
        List<String> skipped = new ArrayList<>();
        for (var moduleEntry : wanted.entrySet()) {
            String moduleKey = moduleEntry.getKey();
            Module module = module(moduleKey);
            if (module == null) {
                skipped.add(moduleKey + " (module missing)");
                continue;
            }
            for (var settingEntry : moduleEntry.getValue().entrySet()) {
                String settingName = settingEntry.getKey();
                Setting<?> setting = setting(module, settingName);
                if (setting == null) {
                    skipped.add(moduleKey + "/" + settingName + " (setting missing)");
                    continue;
                }
                Change change = compatibleChange(module, setting, settingEntry.getValue());
                if (change == null) {
                    skipped.add(moduleKey + "/" + settingName + " (incompatible value)");
                    continue;
                }
                if (!sameValue(change.previous(), change.target())) {
                    changes.add(change);
                }
            }
        }

        // Validation is complete before any setting is written.
        for (String issue : skipped) {
            report("Apply", "Skipped key", issue, -1, "unresolved");
        }
        for (Change change : changes) {
            change.write(change.target());
        }
        lastApplied = remember(lastApplied, changes);
        lastName = profile;
        report("Apply", "Profile applied", profile, -1, changes.size() + " changed");
    }

    /** Profiles stack: revert always returns to the values from before the first one was applied. */
    private static List<Change> remember(List<Change> earlier, List<Change> latest) {
        Map<Setting<?>, Change> result = new LinkedHashMap<>();
        for (Change change : earlier) result.put(change.setting(), change);
        for (Change change : latest) result.putIfAbsent(change.setting(), change);
        return List.copyOf(result.values());
    }

    public static void revert() {
        if (lastApplied.isEmpty()) {
            report("Revert", "Nothing to revert", lastName, -1, "unchanged");
            return;
        }
        for (int index = lastApplied.size() - 1; index >= 0; index--) {
            Change change = lastApplied.get(index);
            change.write(change.previous());
        }
        int restored = lastApplied.size();
        report("Revert", "Profile reverted", lastName, -1, restored + " restored");
        lastApplied = List.of();
        lastName = "-";
    }

    private static Module module(String simpleName) {
        for (Module module : SaturnClient.MODULES.modules()) {
            if (module.getClass().getSimpleName().equals(simpleName)) {
                return module;
            }
        }
        return null;
    }

    private static Setting<?> setting(Module module, String name) {
        for (Setting<?> setting : module.settings()) {
            if (setting.name().equals(name)) {
                return setting;
            }
        }
        return null;
    }

    private static Change compatibleChange(Module module, Setting<?> setting, Object value) {
        if (setting instanceof IntSetting number && value instanceof Number amount) {
            double raw = amount.doubleValue();
            int target = amount.intValue();
            if (!Double.isFinite(raw) || raw != target || target < number.min() || target > number.max()) {
                return null;
            }
            return new Change(module, setting, number.get(), target,
                    (targetSetting, targetValue) -> ((IntSetting) targetSetting).setValue((Integer) targetValue));
        }
        if (setting instanceof BooleanSetting flag && value instanceof Boolean enabled) {
            return new Change(module, setting, flag.get(), enabled,
                    (targetSetting, targetValue) -> ((BooleanSetting) targetSetting).setValue((Boolean) targetValue));
        }
        if (setting instanceof ChoiceSetting choice && value instanceof String text
                && choice.choices().contains(text)) {
            return new Change(module, setting, choice.selectedChoice(), text,
                    (targetSetting, targetValue) -> ((ChoiceSetting) targetSetting).selectChoice((String) targetValue));
        }
        return null;
    }

    private static boolean sameValue(Object first, Object second) {
        return first != null && first.equals(second);
    }

    private static void report(String action, String result, String target, int slot, String restore) {
        CombatLabState.report("CombatProfiles", action + ": " + result,
                CombatLabState.Phase.IDLE, target, slot, restore);
    }

    private record Change(Module module, Setting<?> setting, Object previous, Object target, Writer writer) {
        void write(Object value) {
            writer.write(setting, value);
        }
    }

    @FunctionalInterface
    private interface Writer {
        void write(Setting<?> setting, Object value);
    }

    private static Map<String, Object> values(Object... pairs) {
        Map<String, Object> result = new java.util.HashMap<>();
        for (int index = 0; index + 1 < pairs.length; index += 2) {
            result.put((String) pairs[index], pairs[index + 1]);
        }
        return result;
    }
}