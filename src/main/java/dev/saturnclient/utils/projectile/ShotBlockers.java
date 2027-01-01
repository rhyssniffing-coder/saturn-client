package dev.saturnclient.utils.projectile;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.vehicle.minecart.MinecartTNT;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.Comparator;
import java.util.List;

/** Everything that would catch an arrow meant for a TNT cart. */
public final class ShotBlockers {
    /** Arrows hit this far around a body. */
    private static final double ARROW_MARGIN = 0.3;
    /** They keep moving while the shot and the news of where they are is on its way. */
    private static final double MOVE_TICKS = 5;
    private static final double RANGE = 10;
    /** In the same time somebody can also stop or turn around. */
    private static final double SIDESTEP = 0.25;
    /** People push carts along, but not further than this before the shot. */
    private static final double PUSHED = 1.5;

    private ShotBlockers() {
    }

    public static List<AABB> around(Level level, Entity shooter) {
        return level.getEntitiesOfClass(LivingEntity.class, shooter.getBoundingBox().inflate(RANGE),
                        other -> other != shooter && other.isAlive() && !other.isSpectator()).stream()
                .map(other -> other.getBoundingBox().inflate(ARROW_MARGIN + SIDESTEP, ARROW_MARGIN, ARROW_MARGIN + SIDESTEP).expandTowards(WeaponShot.motion(other).multiply(MOVE_TICKS, 0, MOVE_TICKS)))
                .toList();
    }

    public static boolean blocked(List<AABB> blockers, Vec3 from, Vec3 to) {
        for (AABB box : blockers) if (box.contains(from) || box.clip(from, to).isPresent()) return true;
        return false;
    }

    /** The cart that was put on this rail, wherever it stands by now, or null while there is none. */
    public static MinecartTNT cart(Level level, Vec3 rail) {
        return level.getEntitiesOfClass(MinecartTNT.class, new AABB(rail, rail).inflate(PUSHED), MinecartTNT::isAlive).stream()
                .min(Comparator.comparingDouble(cart -> cart.distanceToSqr(rail))).orElse(null);
    }
}
