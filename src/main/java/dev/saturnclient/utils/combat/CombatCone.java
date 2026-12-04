package dev.saturnclient.utils.combat;

import dev.saturnclient.utils.rotation.Rotation;
import dev.saturnclient.utils.rotation.RotationUtils;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/**
 * Shared FOV cone check for beta combat target selection.
 *
 * <p>The cone uses yaw and pitch from the same convention as
 * {@link RotationUtils#lookAt}, so it is a real 3D cone over 0-360 degrees.
 * Local diagnostic aid only; no bypass is claimed.</p>
 */
public final class CombatCone {
    private CombatCone() {
    }

    public static boolean contains(Player viewer, Vec3 point, double fovDegrees) {
        if (viewer == null) {
            return false;
        }
        return contains(new Rotation(viewer.getYRot(), viewer.getXRot()),
                viewer.getEyePosition(), point, fovDegrees);
    }

    /**
     * Compatibility overload for callers that only have a yaw. Pitch is treated
     * as level; new code should pass the full {@link Rotation}.
     */
    public static boolean contains(Vec3 eyes, float yaw, Vec3 point, double fovDegrees) {
        return contains(new Rotation(yaw, 0), eyes, point, fovDegrees);
    }

    public static boolean contains(Rotation rotation, Vec3 eyes, Vec3 point, double fovDegrees) {
        if (rotation == null || eyes == null || point == null || !Double.isFinite(fovDegrees)) {
            return false;
        }
        if (fovDegrees >= 360) {
            return true;
        }
        if (fovDegrees <= 0 || eyes.distanceToSqr(point) < 1e-12) {
            return false;
        }

        double halfAngle = Math.toRadians(Math.min(180, fovDegrees) / 2.0);
        Vec3 forward = rotation.direction().normalize();
        Vec3 towards = RotationUtils.lookAt(eyes, point).direction().normalize();
        return forward.dot(towards) >= Math.cos(halfAngle);
    }
}
