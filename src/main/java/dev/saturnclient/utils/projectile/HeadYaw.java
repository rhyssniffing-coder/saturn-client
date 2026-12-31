package dev.saturnclient.utils.projectile;

import dev.saturnclient.SaturnClient;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.function.DoublePredicate;

/**
 * The last yaws the server was told about. It fires a crossbow along the head, and the head only follows the body on
 * its next tick, so a bolt shot right after a turn still flies the old way: at the enemy and not at the cart.
 */
public final class HeadYaw {
    private final Deque<Float> sent = new ArrayDeque<>();
    private final int ticks;

    /** {@code ticks}: one for the head, the rest because a connection can deliver several ticks at once. */
    public HeadYaw(int ticks) {
        this.ticks = ticks;
    }

    /** Call once per tick. */
    public void watch() {
        var rotation = SaturnClient.ROTATIONS.serverRotation();
        if (rotation == null) return;
        sent.addLast(rotation.yaw());
        if (sent.size() > ticks) sent.removeFirst();
    }

    /** Whether the shot is good with every yaw the head could still have. */
    public boolean all(DoublePredicate hits) {
        return sent.size() == ticks && sent.stream().mapToDouble(Float::doubleValue).distinct().allMatch(hits);
    }

    public void clear() {
        sent.clear();
    }
}
