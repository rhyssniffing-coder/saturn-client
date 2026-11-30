package dev.saturnclient.utils.combat;

import java.util.List;

/**
 * Plain-text state-machine notes for mace and spear beta modules.
 *
 * <p>These notes describe local module state and timing only. They are kept in
 * one place so the Combat Lab panel and module descriptions stay consistent.
 * No bypass is claimed.</p>
 */
public final class WeaponStateDocumentation {
    private WeaponStateDocumentation() {
    }

    public static List<String> autoMace() {
        return List.of(
                "IDLE: watch the current held item and target.",
                "SWAP: take an axe when shield break is needed.",
                "AIM: request a silent rotation toward the strike point.",
                "WAIT: honour switch delay before the mace attack.",
                "ATTACK: send the normal mace attack action.",
                "RESTORE: return the original slot after the action settles."
        );
    }

    public static List<String> spear() {
        return List.of(
                "IDLE: wait for attack strength and a Lunge spear.",
                "SWAP: take the spear and mark slot ownership.",
                "ATTACK: perform the configured piercing attacks.",
                "RESTORE: return the original slot after swap-back delay.",
                "COOLDOWN: optional repeat delay in hold mode."
        );
    }

    public static List<String> diveMace() {
        return List.of(
                "IDLE: no active dive.",
                "TAKEOFF: launch with a rocket and claim slot ownership.",
                "CLIMB: gain the configured height above the target.",
                "DIVE: line up the fall and aim at the predicted point.",
                "STRIKE: use the mace at the valid fall speed.",
                "RECOVER: restore the elytra and original slot."
        );
    }
}
