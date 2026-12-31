package dev.saturnclient.systems.bots;

/** Pure aiming and timing maths used by the bots. */
final class BotMath {
    private static final double PEARL_SPEED = 1.5;
    private static final double PEARL_GRAVITY = 0.03;
    private static final double PEARL_DRAG = 0.99;
    private static final int PEARL_TICKS = 200;

    private BotMath() {
    }

    /** Lowest throw pitch that lands a pearl on a point, or NaN when it is out of range. */
    static float pearlPitch(double horizontal, double rise) {
        double previous = Double.NaN;
        for (float pitch = 60; pitch >= -45; pitch -= 0.5f) {
            double miss = pearlHeight(horizontal, pitch) - rise;
            if (miss >= 0 && previous < 0) return pitch;
            previous = miss;
        }
        return Float.NaN;
    }

    /** Highest throw pitch that still comes down on a point: the pearl goes nearly straight up. */
    static float pearlLob(double horizontal, double rise) {
        for (float pitch = -88; pitch < -50; pitch += 0.5f) if (pearlHeight(horizontal, pitch) >= rise) return pitch;
        return -50;
    }

    /** Ticks a pearl needs to get this far. */
    static int pearlTicks(double horizontal, float pitch) {
        double vx = PEARL_SPEED * Math.cos(Math.toRadians(pitch));
        double x = 0;
        int tick = 0;
        for (; tick < PEARL_TICKS && x < horizontal; tick++) x += vx *= PEARL_DRAG;
        return tick;
    }

    private static double pearlHeight(double horizontal, float pitch) {
        double angle = Math.toRadians(-pitch);
        double vx = PEARL_SPEED * Math.cos(angle);
        double vy = PEARL_SPEED * Math.sin(angle);
        double x = 0;
        double y = 0;
        for (int tick = 0; tick < PEARL_TICKS; tick++) {
            vy = (vy - PEARL_GRAVITY) * PEARL_DRAG;
            vx *= PEARL_DRAG;
            if (x + vx >= horizontal) return y + vy * (horizontal - x) / vx;
            x += vx;
            y += vy;
        }
        return Double.NEGATIVE_INFINITY;
    }

    /** Alternates between running for {@code run} ticks and standing for {@code stand} ticks, starting with a run. */
    static boolean runs(int age, int run, int stand) {
        return Math.floorMod(age, run + stand) < run;
    }

    /** Keeps a low-health state on until health is {@code margin} above the trigger. */
    static boolean latch(boolean on, double value, double trigger, double margin) {
        return on ? value < trigger + margin : value <= trigger;
    }

    /**
     * Side to strafe to, 1 or -1, that walks out of the way an enemy is aiming, or 0 when the aim is dead on.
     *
     * @param aimX enemy look direction, flat
     * @param toX  direction from the enemy to the player, flat
     */
    static int strafeSide(double aimX, double aimZ, double toX, double toZ, double deadOn) {
        double cross = aimX * toZ - aimZ * toX;
        return Math.abs(cross) < deadOn ? 0 : cross > 0 ? -1 : 1;
    }
}
