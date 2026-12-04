package dev.saturnclient.systems.modules.combat;

import dev.saturnclient.settings.ActionSetting;
import dev.saturnclient.settings.ModeSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.utils.combat.CombatProfiles;

/**
 * Beta combat profiles with explicit, validated Apply and Revert actions.
 *
 * <p>Profiles never enable another module and no bypass is claimed.</p>
 */
public final class CombatProfileModule extends Module {
    private final ModeSetting profile = addSetting(new ModeSetting("Profile", "Saturn Guard",
            CombatProfiles.NAMES.toArray(String[]::new)));
    private final ActionSetting apply = addSetting(new ActionSetting("Apply profile",
            () -> CombatProfiles.apply(profile.get())));
    private final ActionSetting revert = addSetting(new ActionSetting("Revert profile",
            CombatProfiles::revert));

    public CombatProfileModule() {
        super("Combat Profiles", "Beta profiles: validate, apply and revert module settings on demand; no bypass claimed.", Category.COMBAT);
    }
}
