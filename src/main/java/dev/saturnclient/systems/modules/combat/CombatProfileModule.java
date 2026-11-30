package dev.saturnclient.systems.modules.combat;

import dev.saturnclient.settings.ActionSetting;
import dev.saturnclient.settings.ModeSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.utils.combat.CombatProfiles;

/**
 * Applies local-only combat settings of reducing mechanical mismatches.
 *
 * <p>Profiles are explicit opt-ins and never enable another module. No anticheat
 * bypass is claimed.</p>
 */
public final class CombatProfileModule extends Module {
    private final ModeSetting profile = addSetting(new ModeSetting("Profile", "Saturn Guard",
            CombatProfiles.NAMES.toArray(String[]::new)));
    private final ActionSetting apply = addSetting(new ActionSetting("Apply profile",
            () -> CombatProfiles.apply(profile.get())));

    public CombatProfileModule() {
        super("Combat Profiles", "Beta-local profiles for reducing mechanical mismatches; no bypass claimed.", Category.COMBAT);
        profile.onChanged(next -> {
            if (isEnabled()) {
                CombatProfiles.apply(next);
            }
        });
    }

    @Override
    protected void onEnable() {
        CombatProfiles.apply(profile.get());
    }
}
