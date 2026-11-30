package dev.saturnclient.utils.combat;

import dev.saturnclient.utils.rotation.RotationUtils;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/**
 * Shared FOV cone check for beta combat target selection.
 *
 * <p>The cone supports the full 0-360 degree range. It only reduces mechanical
 * mismatches between the local target list and what the player can see; it does
 * not claim any anticheat bypass.</p>
 */
public final class CombatCone {
    private CombatCone() {
    }

    public static boolean contains(Player viewer, Vec3 point, double fovDegrees) {
        return viewer != null && contains(viewer.getEyePosition(), viewer.getYRot(), point, fovDegrees);
    }

    public static boolean contains(Vec3 eyes, float yaw, Vec3 point, double fovDegrees) {
        if (eyes == null || point == null) {
            return false;
        }
        if (fovDegrees >= 360) {
            return true;
        }
        if (fovDegrees <= 0) {
            return false;
        }
        var aim = RotationUtils.lookAt(eyes, point);
        return Math.abs(RotationUtils.yawDifference(yaw, aim.yaw())) <= fovDegrees / 2.0;
    }
}
