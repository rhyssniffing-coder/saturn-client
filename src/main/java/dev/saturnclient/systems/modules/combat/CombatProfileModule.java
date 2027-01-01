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
    private final ModeSetting profile = addSetting(new ModeSetting("Profile", "Careful",
            CombatProfiles.NAMES.toArray(String[]::new)).retired("Crystal Balanced", "Crystal").retired("Anchor Balanced", "Anchor")
            .retired("Saturn Guard", "Careful").retired("Custom", "Aggressive").retired("Cluster", "Beds"));
    private final ActionSetting apply = addSetting(new ActionSetting("Apply profile",
            () -> CombatProfiles.apply(profile.get())));
    private final ActionSetting revert = addSetting(new ActionSetting("Revert profile",
            CombatProfiles::revert));

    public CombatProfileModule() {
        super("Combat Profiles", "Applies a ready-made set of combat settings, and can put your old ones back.", Category.COMBAT);
    }
}
