package dev.saturnclient.systems.bots;

import dev.saturnclient.utils.projectile.ProjectileTrajectory;
import dev.saturnclient.utils.projectile.ShotBlockers;
import dev.saturnclient.utils.rotation.Rotation;
import dev.saturnclient.utils.rotation.RotationUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.IntToDoubleFunction;

/** Arrow paths for TNT carts: lobs that land on a cart that is not there yet, and bolts through a fire. */
final class CartShot {
    private static final double GRAVITY = 0.05;
    private static final double DRAG = 0.99;
    private static final double CROSSBOW_SPEED = 3.15;
    private static final double CART_BOTTOM = 0.0625;
    private static final double CART_TOP = 0.7625;
    private static final double CART_MARGIN = 0.01;
    private static final int MAX_FLIGHT = 30;
    private static final int STEEPEST = -89;
    private static final int FLATTEST = 60;
    /** The arrow leaves with a small random error, so a shot counts only when its neighbours hit as well. */
    private static final float SPREAD = 1;
    private static final int CHECKED_LOBS = 30;
    private static final double BOLT_SEARCH = 14;
    private static final double BOLT_STEP = 0.5;
    /** Aiming at a corner of the cart gets past somebody who stands half in front of it. */
    private static final float[] BOLT_TURNS = {0, -3, 3, -6, 6, -9, 9};

    record Lob(Rotation rotation, int draw, int flight) {
        int total() {
            return draw + flight;
        }
    }

    private CartShot() {
    }

    static AABB cart(BlockPos rail) {
        return new AABB(rail.getX() + CART_MARGIN, rail.getY() + CART_BOTTOM, rail.getZ() + CART_MARGIN,
                rail.getX() + 1 - CART_MARGIN, rail.getY() + CART_TOP, rail.getZ() + 1 - CART_MARGIN);
    }

    /**
     * The tick in which the arrow reaches the cart, or -1. With {@code fire} it must be lit on the way.
     * {@code world}, which may be null, and {@code walls} stop the arrow.
     */
    static int flight(Vec3 start, Vec3 velocity, AABB cart, AABB fire, List<AABB> walls, ProjectileTrajectory.Environment world) {
        Vec3 position = start;
        boolean lit = fire == null;
        for (int tick = 0; tick < MAX_FLIGHT; tick++) {
            Vec3 end = position.add(velocity);
            var block = world == null ? null : world.collide(position, end, tick);
            Vec3 stop = block == null ? end : block.position();
            Vec3 reached = enters(cart, position, stop);
            Vec3 last = reached == null ? stop : reached;
            if (ShotBlockers.blocked(walls, position, last)) return -1;
            lit |= fire != null && enters(fire, position, last) != null;
            if (reached != null) return lit ? tick : -1;
            if (block != null || end.y < cart.minY - 1 && velocity.y < 0) return -1;
            position = end;
            velocity = velocity.scale(DRAG).add(0, -GRAVITY, 0);
        }
        return -1;
    }

    private static Vec3 enters(AABB box, Vec3 from, Vec3 to) {
        return box.contains(from) ? from : box.clip(from, to).orElse(null);
    }

    /** The quickest bow shot that is in the air for at least {@code minFlight} ticks, with a draw in the given range. */
    static Lob lob(Vec3 start, Vec3 inherited, AABB cart, AABB wall, int minDraw, int maxDraw, int minFlight,
                   IntToDoubleFunction speed, ProjectileTrajectory.Environment world) {
        float yaw = RotationUtils.lookAt(start, cart.getCenter()).yaw();
        List<Lob> lobs = new ArrayList<>();
        List<AABB> walls = wall == null ? List.of() : List.of(wall);
        for (int draw = minDraw; draw <= maxDraw; draw++) {
            double power = speed.applyAsDouble(draw);
            int[] flights = new int[FLATTEST - STEEPEST + 1];
            for (int pitch = STEEPEST; pitch <= FLATTEST; pitch++) {
                Vec3 velocity = Vec3.directionFromRotation(pitch, yaw).scale(power).add(inherited);
                flights[pitch - STEEPEST] = flight(start, velocity, cart, null, walls, null);
            }
            for (int index = (int) SPREAD; index < flights.length - SPREAD; index++) {
                if (flights[index] < minFlight || flights[index - (int) SPREAD] < 0 || flights[index + (int) SPREAD] < 0) continue;
                lobs.add(new Lob(new Rotation(yaw, index + STEEPEST), draw, flights[index]));
            }
        }
        lobs.sort(Comparator.comparingInt(Lob::total));
        for (Lob lob : lobs.subList(0, Math.min(CHECKED_LOBS, lobs.size()))) {
            Vec3 velocity = Vec3.directionFromRotation(lob.rotation().pitch(), lob.rotation().yaw()).scale(speed.applyAsDouble(lob.draw())).add(inherited);
            if (flight(start, velocity, cart, null, walls, world) >= minFlight) return lob;
        }
        return null;
    }

    /** A crossbow aim that goes through the fire and into the cart without anybody in the way, or null. */
    static Rotation bolt(Vec3 start, AABB cart, AABB fire, List<AABB> people, ProjectileTrajectory.Environment world) {
        for (float turn : BOLT_TURNS) {
            var found = bolt(start, turn, cart, fire, people, world);
            if (found != null) return found;
        }
        return null;
    }

    private static Rotation bolt(Vec3 start, float turn, AABB cart, AABB fire, List<AABB> people, ProjectileTrajectory.Environment world) {
        Rotation straight = RotationUtils.lookAt(start, cart.getCenter());
        Rotation fallback = null;
        for (double offset = 0; offset <= BOLT_SEARCH; offset += BOLT_STEP) {
            for (int sign = 1; sign >= -1; sign -= 2) {
                float pitch = (float) Math.clamp(straight.pitch() + offset * sign, -89, 89);
                float yaw = straight.yaw() + turn;
                if (!bolts(start, yaw, pitch, cart, fire, people, world)) continue;
                var found = new Rotation(yaw, pitch);
                if (bolts(start, yaw, pitch - SPREAD, cart, fire, people, world)
                        && bolts(start, yaw, pitch + SPREAD, cart, fire, people, world)) return found;
                if (fallback == null) fallback = found;
            }
        }
        return fallback;
    }

    static boolean bolts(Vec3 start, float yaw, float pitch, AABB cart, AABB fire, List<AABB> people, ProjectileTrajectory.Environment world) {
        return flight(start, Vec3.directionFromRotation(pitch, yaw).scale(CROSSBOW_SPEED), cart, fire, people, world) >= 0;
    }
}
