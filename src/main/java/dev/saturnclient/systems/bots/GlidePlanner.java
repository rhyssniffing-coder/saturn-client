package dev.saturnclient.systems.bots;

/** Tries out elytra flight paths with the game's own glide physics. Pure maths, so it can be tested on its own. */
final class GlidePlanner {
    private static final int TICKS = 36;
    private static final int[] HOLD_TICKS = {6, 14};
    /** Pitches to try: shares of the steepest climb (negative) and of the steepest dive. */
    private static final float[] STEPS = {-1, -0.7f, -0.35f, 0, 0.35f, 1};
    private static final float[] DETOURS = {20, -20, 45, -45, 80, -80, 130, -130};
    private static final int[] DETOUR_TICKS = {8, 16, 26};
    private static final double GRAVITY = 0.08;
    private static final double ENERGY_WEIGHT = 6;
    /** Height, or speed worth that height, needed for each block still to glide. */
    private static final double ENERGY_PER_BLOCK = 0.25;
    private static final double GOOD_HEIGHT = 20;
    private static final double SUBSTEP = 0.8;
    private static final double ARRIVED = 1000;
    private static final double CRASHED = -1000;

    interface Space {
        /** The gliding player would touch a block or something harmful here. */
        boolean blocked(double x, double y, double z);
    }

    record Flight(double x, double y, double z, double vx, double vy, double vz) {
    }

    /** Target feet position and its horizontal movement per tick. */
    record Goal(double x, double y, double z, double vx, double vz, double drop) {
    }

    record Plan(float yaw, float pitch, double score) {
        boolean crashes() {
            return score < CRASHED / 2;
        }

        boolean arrives() {
            return score > ARRIVED / 2;
        }
    }

    private GlidePlanner() {
    }

    /** How close the player must be, at this speed, to drop onto the target from the glide. */
    static double releaseRadius(double horizontalSpeed) {
        return 1.5 + horizontalSpeed * 5;
    }

    /** Best first move between {@code up} (negative) and {@code down} pitch. Turns aside only when straight on crashes. */
    static Plan plan(Flight start, Goal goal, float up, float down, Space space) {
        float yaw = yawTo(start, goal);
        Plan best = null;
        for (float first : STEPS) {
            for (float second : STEPS) {
                for (int hold : HOLD_TICKS) {
                    best = better(best, start, goal, new Try(yaw, pitch(first, up, down), pitch(second, up, down), hold, false), space);
                    if (first == second) break;
                }
            }
        }
        if (!best.crashes()) return best;
        for (float turn : DETOURS) {
            for (int step = 0; step < STEPS.length * STEPS.length; step += 2) {
                float first = pitch(STEPS[step / STEPS.length], up, down);
                float second = pitch(STEPS[step % STEPS.length], up, down);
                for (int hold : DETOUR_TICKS) {
                    best = better(best, start, goal, new Try(yaw + turn, first, second, hold, true), space);
                    best = better(best, start, goal, new Try(yaw + turn, first, second, hold, false), space);
                }
            }
        }
        return best;
    }

    /** Fly {@code first} for {@code hold} ticks, then {@code second}, turning back to the goal at that point or not. */
    private record Try(float yaw, float first, float second, int hold, boolean turnBack) {
    }

    private static Plan better(Plan best, Flight start, Goal goal, Try attempt, Space space) {
        double score = fly(start, goal, attempt, space);
        return best == null || score > best.score() ? new Plan(attempt.yaw(), attempt.first(), score) : best;
    }

    private static float pitch(float share, float up, float down) {
        return share < 0 ? -share * up : share * down;
    }

    private static float yawTo(Flight from, Goal goal) {
        return (float) Math.toDegrees(Math.atan2(-(goal.x() - from.x()), goal.z() - from.z()));
    }

    private static double fly(Flight flight, Goal goal, Try attempt, Space space) {
        float yaw = attempt.yaw();
        for (int tick = 1; tick <= TICKS; tick++) {
            if (attempt.turnBack() && tick == attempt.hold() + 1) yaw = yawTo(flight, goal);
            Flight next = step(flight, yaw, tick <= attempt.hold() ? attempt.first() : attempt.second());
            double length = Math.sqrt(next.vx() * next.vx() + next.vy() * next.vy() + next.vz() * next.vz());
            int parts = Math.max(1, (int) Math.ceil(length / SUBSTEP));
            for (int part = 1; part <= parts; part++) {
                double share = (double) part / parts;
                if (space.blocked(flight.x() + next.vx() * share, flight.y() + next.vy() * share,
                        flight.z() + next.vz() * share)) return CRASHED + tick;
            }
            flight = next;
            double distance = Math.hypot(goal.x() + goal.vx() * tick - flight.x(), goal.z() + goal.vz() * tick - flight.z());
            if (distance <= releaseRadius(Math.hypot(flight.vx(), flight.vz())) && flight.y() - goal.y() >= goal.drop()) {
                return ARRIVED - tick * 5 + Math.min(flight.y() - goal.y(), GOOD_HEIGHT);
            }
        }
        double distance = Math.hypot(goal.x() + goal.vx() * TICKS - flight.x(), goal.z() + goal.vz() * TICKS - flight.z());
        double speed = flight.vx() * flight.vx() + flight.vy() * flight.vy() + flight.vz() * flight.vz();
        double energy = flight.y() - goal.y() - goal.drop() + speed / (2 * GRAVITY);
        return -distance - ENERGY_WEIGHT * Math.max(0, distance * ENERGY_PER_BLOCK + 1 - energy);
    }

    /** One tick of vanilla gliding. */
    static Flight step(Flight flight, float yaw, float pitch) {
        double turn = Math.toRadians(yaw);
        double tilt = Math.toRadians(pitch);
        double flat = Math.cos(tilt);
        double lookX = -Math.sin(turn);
        double lookZ = Math.cos(turn);
        double speed = Math.hypot(flight.vx(), flight.vz());
        double lift = flat * flat;
        double vx = flight.vx();
        double vy = flight.vy() + GRAVITY * (-1 + lift * 0.75);
        double vz = flight.vz();
        if (vy < 0) {
            double glide = vy * -0.1 * lift;
            vx += lookX * glide;
            vy += glide;
            vz += lookZ * glide;
        }
        if (tilt < 0) {
            double climb = speed * -Math.sin(tilt) * 0.04;
            vx -= lookX * climb;
            vy += climb * 3.2;
            vz -= lookZ * climb;
        }
        vx = (vx + (lookX * speed - vx) * 0.1) * 0.99;
        vy *= 0.98;
        vz = (vz + (lookZ * speed - vz) * 0.1) * 0.99;
        return new Flight(flight.x() + vx, flight.y() + vy, flight.z() + vz, vx, vy, vz);
    }
}
