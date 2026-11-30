package dev.saturnclient.systems.beta;

import dev.saturnclient.systems.modules.Module;

import java.util.Locale;
import java.util.Map;

/**
 * Conservative, human-readable beta metadata for the ClickGUI detail pane.
 *
 * Nothing here claims an anticheat bypass. "What it writes" is an explicit,
 * hand-reviewed list for modules whose behaviour is known; unreviewed modules
 * are labelled honestly instead of being guessed.
 */
public final class ModuleProfile {
    public record Info(String writes, String status, String tag, boolean newInBeta, boolean risky) {
    }

    private static final Info DEFAULT = new Info("Not audited", "Beta", "general", false, false);

    private static final Map<String, Info> PROFILES = Map.ofEntries(
            Map.entry("StunCobModule", new Info("Inventory slot, raycast, packet", "Experimental", "combat", true, true)),
            Map.entry("ShieldbreakerModule", new Info("Inventory slot, packet", "Experimental", "combat", true, true)),
            Map.entry("AnchorAuraModule", new Info("Raycast, packet", "Beta", "combat", true, true)),
            Map.entry("AutoAnchorModule", new Info("Inventory slot, raycast, packet", "Beta", "combat", true, true)),
            Map.entry("AutoTotemModule", new Info("Inventory slot", "Beta", "combat", false, true)),
            Map.entry("CriticalsModule", new Info("Packet (timing only)", "Beta", "combat", false, true)),
            Map.entry("VelocityModule", new Info("Packet (input timing)", "Beta", "combat", true, true)),
            Map.entry("AutoCrystalModule", new Info("Raycast, packet", "Beta", "combat", false, true)),
            Map.entry("CrystalAuraModule", new Info("Raycast, packet", "Beta", "combat", false, true)),
            Map.entry("AimbotModule", new Info("Raycast, packet (rotation)", "Beta", "combat", false, true)),
            Map.entry("KillauraModule", new Info("Raycast, packet", "Beta", "combat", false, true)),
            Map.entry("FastPlaceModule", new Info("Raycast, inventory slot", "Beta", "player", true, true)),
            Map.entry("BedMacroModule", new Info("Inventory slot, raycast, packet", "Experimental", "combat", true, true)),
            Map.entry("StunSlamModule", new Info("Inventory slot, raycast, packet", "Experimental", "combat", true, true)),
            Map.entry("RotationPlaceModule", new Info("Raycast, rotation packet", "Beta", "combat", true, true)),
            Map.entry("TapTimingModule", new Info("Mouse input timing", "Experimental", "combat", true, true)),
            Map.entry("BlockHitModule", new Info("Mouse input timing", "Experimental", "combat", true, true)),
            Map.entry("ClickerModule", new Info("Mouse input timing", "Experimental", "combat", true, true)),
            Map.entry("BurstClickerModule", new Info("Mouse input timing", "Experimental", "combat", true, true)),
            Map.entry("CombatDebugModule", new Info("Nothing (local debug overlay)", "Beta", "combat", true, false)),
            Map.entry("CombatLabModule", new Info("Nothing (local debug overlay)", "Beta", "combat", true, false)),
            Map.entry("CombatProfileModule", new Info("Module settings (local)", "Beta", "combat", true, false)),
            Map.entry("ScaffoldModule", new Info("Raycast, inventory slot, rotation (technique-dependent)", "Beta", "movement", true, true)),
            Map.entry("FlyModule", new Info("Local motion (no packet writes)", "Beta", "movement", true, true)),
            Map.entry("SpeedModule", new Info("Local input/motion (no packet writes)", "Beta", "movement", false, true)),
            Map.entry("LongJumpModule", new Info("Local motion (no packet writes)", "Beta", "movement", true, true)),
            Map.entry("PulseModule", new Info("Nothing (local world reads)", "Beta", "player", true, false)),
            Map.entry("AutoToolModule", new Info("Inventory slot", "Beta", "player", true, true)),
            Map.entry("AntiCrashModule", new Info("Nothing (drops client-side packets)", "Beta", "player", true, false)),
            Map.entry("WaypointsModule", new Info("Nothing (local files)", "Beta", "render", true, false)),
            Map.entry("MinimapModule", new Info("Nothing (local world reads)", "Beta", "render", true, false)),
            Map.entry("CrosshairModule", new Info("Nothing (local overlay)", "Beta", "render", true, false)),
            Map.entry("ClientUsersModule", new Info("Nothing (local tags; presence relay opt-in)", "Beta", "render", true, false)),
            Map.entry("AmbienceModule", new Info("Nothing (local visuals/audio)", "Beta", "render", true, false)),
            Map.entry("NametagsModule", new Info("Nothing (local overlay)", "Beta", "render", false, false)),
            Map.entry("TrajectoryModule", new Info("Nothing (local overlay)", "Beta", "render", false, false)),
            Map.entry("FreecamModule", new Info("Nothing (visual only)", "Beta", "render", false, false)),
            Map.entry("FreelookModule", new Info("Nothing (visual only)", "Beta", "render", false, false)),
            Map.entry("CinematicMenuModule", new Info("Nothing (local visuals)", "Beta", "menu", true, false)),
            Map.entry("StreamProofModule", new Info("Nothing (local hide)", "Beta", "client", false, false)),
            Map.entry("ClickGuiModule", new Info("Mouse, keyboard", "Beta", "client", false, false)));

    public static Info of(Module module) {
        Info explicit = PROFILES.get(module.getClass().getSimpleName());
        if (explicit != null) return explicit;
        return new Info(DEFAULT.writes(), DEFAULT.status(), categoryTag(module), false, false);
    }

    public static String categoryTag(Module module) {
        return module.category().name().toLowerCase(Locale.ROOT);
    }

    /** Plain-language tooltip: mechanical mismatch reduction, never a bypass claim. */
    public static String tooltip(Module module) {
        Info info = of(module);
        return "Reduces mechanical mismatches; no bypass claimed. Writes: " + info.writes()
                + ". Status: " + info.status() + ".";
    }

    private ModuleProfile() {
    }
}
