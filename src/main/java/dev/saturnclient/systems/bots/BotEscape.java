package dev.saturnclient.systems.bots;

import dev.saturnclient.systems.bots.PathFinder.Cell;
import dev.saturnclient.utils.player.FallPrediction;
import dev.saturnclient.utils.projectile.WeaponShot;
import dev.saturnclient.utils.rotation.Rotation;
import dev.saturnclient.utils.rotation.RotationUtils;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Ways out of trouble: where to land, where to hide and where to throw a pearl. */
final class BotEscape {
    private static final int GROUND_SEARCH = 32;
    private static final int[] TURNS = {0, 45, -45, 90, -90, 135, -135, 180};
    private static final int AIR_TICKS = 60;
    private static final double AIR_CONTROL = 0.02;
    private static final double AIR_DRAG = 0.91;
    private static final double FALL_DRAG = 0.98;
    private static final double HALF_WIDTH = 0.29;
    private static final double[][] CORNERS = {{0, 0}, {-HALF_WIDTH, -HALF_WIDTH}, {-HALF_WIDTH, HALF_WIDTH},
            {HALF_WIDTH, -HALF_WIDTH}, {HALF_WIDTH, HALF_WIDTH}};
    private static final int COVER_CELLS = 400;
    private static final int COVER_CHECKS = 24;
    private static final double COVER_BONUS = 10;
    private static final double COVER_DISTANCE = 24;
    private static final double PEARL_SPEED = 1.5;
    private static final double PEARL_GRAVITY = 0.03;
    private static final double PEARL_DRAG = 0.99;
    private static final int PEARL_TICKS = 80;
    /** Switching and aiming before the pearl leaves the hand. */
    private static final int THROW_DELAY = 2;
    private static final int DIRECT_TICKS = 14;
    private static final int PEARL_DROP = 4;
    private static final int[] PEARL_YAWS = {0, 30, -30, 60, -60, 90, -90};
    private static final int[] PEARL_PITCHES = {-38, -22, -8, 8};
    private static final int[] RESCUE_YAWS = {0, 45, -45, 90, -90, 135, -135, 180};
    private static final int[] RESCUE_PITCHES = {-35, -10, 15, 40, 65};

    private BotEscape() {
    }

    /**
     * The way to steer while falling: the wanted direction if it lands safely, else the closest one that does.
     * Null when every way ends in lava, fire, the void or, unless {@code ignoreFall}, a deadly fall.
     */
    static Vec3 steer(Minecraft client, Vec3 wanted, boolean ignoreFall) {
        Vec3 way = steer(client, wanted, ignoreFall, false);
        // Blasts leave small fires everywhere. Worth steering around, not worth a pearl.
        return way != null ? way : steer(client, wanted, ignoreFall, true);
    }

    /** {@code ignoreFire} also accepts landing in a web. */
    private static Vec3 steer(Minecraft client, Vec3 wanted, boolean ignoreFall, boolean ignoreFire) {
        if (landsSafely(client, wanted, ignoreFall, ignoreFire)) return wanted;
        Vec3 base = wanted.lengthSqr() > 1.0e-6 ? wanted : new Vec3(0, 0, 1);
        for (int turn : TURNS) {
            Vec3 way = base.yRot((float) Math.toRadians(turn));
            if (landsSafely(client, way, ignoreFall, ignoreFire)) return way;
        }
        return landsSafely(client, Vec3.ZERO, ignoreFall, ignoreFire) ? Vec3.ZERO : null;
    }

    private static boolean landsSafely(Minecraft client, Vec3 way, boolean ignoreFall, boolean ignoreFire) {
        var player = client.player;
        var level = client.level;
        double x = player.getX();
        double y = player.getY();
        double z = player.getZ();
        double vx = player.getDeltaMovement().x;
        double vy = player.getDeltaMovement().y;
        double vz = player.getDeltaMovement().z;
        double fall = player.fallDistance;
        double gravity = player.getGravity();
        var cursor = new BlockPos.MutableBlockPos();
        for (int tick = 0; tick < AIR_TICKS; tick++) {
            vx += way.x * AIR_CONTROL;
            vz += way.z * AIR_CONTROL;
            if (solid(level, cursor, x + vx, y, z + vz) || solid(level, cursor, x + vx, y + 1.2, z + vz)) vx = vz = 0;
            x += vx;
            z += vz;
            double next = y + vy;
            for (int cell = Mth.floor(y); cell >= Mth.floor(next); cell--) {
                if (cell < level.getMinY()) return false;
                boolean ground = false;
                for (double[] corner : CORNERS) {
                    cursor.set(Mth.floor(x + corner[0]), cell, Mth.floor(z + corner[1]));
                    var state = level.getBlockState(cursor);
                    // Being stuck in a web is worth steering around, but it breaks the fall.
                    if (state.is(Blocks.COBWEB)) return ignoreFire;
                    if (BotNavigator.harmful(state) && !(ignoreFire && state.getBlock() instanceof BaseFireBlock)) return false;
                    if (state.getFluidState().is(FluidTags.WATER)) return true;
                    var shape = state.getCollisionShape(level, cursor);
                    if (shape.isEmpty()) continue;
                    double top = cell + shape.max(Direction.Axis.Y);
                    ground |= top <= y + 1.0e-3 && top >= next;
                }
                if (ground) return ignoreFall || FallPrediction.damage(client, fall + y - next) < player.getHealth() + player.getAbsorptionAmount();
            }
            fall = vy < 0 ? fall - vy : 0;
            y = next;
            vy = (vy - gravity) * FALL_DRAG;
            vx *= AIR_DRAG;
            vz *= AIR_DRAG;
        }
        return true;
    }

    private static boolean solid(ClientLevel level, BlockPos.MutableBlockPos cursor, double x, double y, double z) {
        cursor.set(Mth.floor(x), Mth.floor(y), Mth.floor(z));
        return !level.getBlockState(cursor).getCollisionShape(level, cursor).isEmpty();
    }

    /** Height above the block underneath, or infinity over the void. */
    static double ground(ClientLevel level, LocalPlayer player) {
        var cursor = new BlockPos.MutableBlockPos();
        for (int down = 0; down < GROUND_SEARCH; down++) {
            cursor.set(player.getX(), player.getY() - down, player.getZ());
            if (!BotNavigator.empty(level, cursor)) return player.getY() - cursor.getY() - 1;
        }
        return Double.POSITIVE_INFINITY;
    }

    /** A reachable spot away from the enemy, out of their sight if possible, that they cannot get to first. */
    static Vec3 cover(ClientLevel level, LocalPlayer player, Player enemy, int maxDrop) {
        var terrain = BotNavigator.terrain(level);
        List<Option> options = new ArrayList<>();
        for (var reach : PathFinder.reach(terrain, BotNavigator.cell(player.blockPosition()), maxDrop, COVER_CELLS)) {
            Vec3 spot = BotNavigator.center(reach.cell());
            double away = enemy.position().distanceTo(spot);
            double score = Math.min(away, COVER_DISTANCE) - reach.cost() * 0.4 - (reach.cost() > away ? 12 : 0);
            options.add(new Option(spot, score));
        }
        options.sort(Comparator.comparingDouble(Option::score).reversed());
        Option best = null;
        // Spots out of sight are usually close by, so look at a spread of the list and not only at its top.
        int step = Math.max(1, options.size() / COVER_CHECKS);
        for (int index = 0; index < options.size(); index += step) {
            Option option = options.get(index);
            double score = option.score() + (hidden(level, player, enemy, option.spot()) ? COVER_BONUS : 0);
            if (best == null || score > best.score()) best = new Option(option.spot(), score);
        }
        return best == null ? null : best.spot();
    }

    private record Option(Vec3 spot, double score) {
    }

    static boolean hidden(ClientLevel level, LocalPlayer player, Player enemy, Vec3 spot) {
        Vec3 eyes = enemy.getEyePosition();
        return blocked(level, player, eyes, spot.add(0, 1.6, 0)) && blocked(level, player, eyes, spot.add(0, 0.5, 0));
    }

    private static boolean blocked(ClientLevel level, LocalPlayer player, Vec3 from, Vec3 to) {
        return level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player))
                .getType() != HitResult.Type.MISS;
    }

    private static final double ESCAPE_ENOUGH = 30;

    /** Throw that lands safely and far enough from the enemy to heal, but not so far that the fight is lost, or null when none gains enough distance. */
    static Rotation pearlAway(ClientLevel level, LocalPlayer player, Player enemy) {
        Vec3 away = player.position().subtract(enemy.position());
        float yaw = (float) Math.toDegrees(Math.atan2(-away.x, away.z));
        Rotation best = null;
        double bestScore = Math.min(ESCAPE_ENOUGH, player.distanceTo(enemy)) + 8;
        for (int turn : PEARL_YAWS) {
            for (int pitch : PEARL_PITCHES) {
                var throwing = new Rotation(Mth.wrapDegrees(yaw + turn), pitch);
                Vec3 landing = pearlLanding(level, player, throwing);
                if (landing == null) continue;
                double score = ESCAPE_ENOUGH - Math.abs(ESCAPE_ENOUGH - landing.distanceTo(enemy.position())) + (hidden(level, player, enemy, landing) ? 8 : 0);
                if (score > bestScore) {
                    bestScore = score;
                    best = throwing;
                }
            }
        }
        return best;
    }

    /** Throw onto the nearest safe ground, for when the player is falling towards something deadly. */
    static Rotation pearlToSafety(ClientLevel level, LocalPlayer player) {
        Rotation best = null;
        double nearest = Double.POSITIVE_INFINITY;
        for (int turn : RESCUE_YAWS) {
            for (int pitch : RESCUE_PITCHES) {
                var throwing = new Rotation(Mth.wrapDegrees(player.getYRot() + turn), pitch);
                Vec3 landing = pearlLanding(level, player, throwing);
                if (landing == null) continue;
                double distance = landing.distanceTo(player.position());
                if (distance < nearest) {
                    nearest = distance;
                    best = throwing;
                }
            }
        }
        return best;
    }

    /**
     * Throw that lands on somebody at {@code spot} who moves by {@code motion} per tick, or null when nothing comes
     * within {@code miss} blocks. {@code lead} limits how many ticks of their movement count.
     */
    static Rotation pearlOnto(ClientLevel level, LocalPlayer player, Vec3 spot, Vec3 motion, int lead, double miss) {
        Vec3 eyes = player.getEyePosition();
        Vec3 goal = spot;
        Rotation throwing = null;
        for (int round = 0; round < 3; round++) {
            Vec3 offset = goal.subtract(eyes);
            float pitch = BotMath.pearlPitch(offset.horizontalDistance(), offset.y);
            if (Float.isNaN(pitch)) return null;
            throwing = new Rotation((float) Math.toDegrees(Math.atan2(-offset.x, offset.z)), pitch);
            goal = spot.add(motion.scale(Math.min(lead, BotMath.pearlTicks(offset.horizontalDistance(), pitch))));
        }
        Vec3 landing = pearlLanding(level, player, throwing);
        return landing != null && landing.distanceTo(goal) <= miss ? throwing : null;
    }

    /** Angle of a pearl straight at somebody in the air, or null when the bot's own movement would carry it past them. */
    static Rotation pearlAt(LocalPlayer player, Player target) {
        Vec3 inherited = WeaponShot.motion(player);
        Vec3 from = player.getEyePosition().add(inherited.scale(THROW_DELAY));
        Vec3 motion = WeaponShot.motion(target);
        for (int flight = 2; flight <= DIRECT_TICKS; flight++) {
            Vec3 there = target.getBoundingBox().getCenter().add(motion.scale(flight + THROW_DELAY));
            Vec3 needed = there.subtract(from).scale(1.0 / flight).add(0, PEARL_GRAVITY * flight / 2, 0).subtract(inherited);
            if (needed.length() <= PEARL_SPEED) return RotationUtils.lookAt(Vec3.ZERO, needed);
        }
        return null;
    }

    private static Vec3 pearlLanding(ClientLevel level, LocalPlayer player, Rotation throwing) {
        Vec3 motion = WeaponShot.motion(player);
        return landing(level, player, player.getEyePosition().subtract(0, 0.1, 0),
                throwing.direction().scale(PEARL_SPEED).add(motion.x, player.onGround() ? 0 : motion.y, motion.z));
    }

    /** Where a pearl at {@code position} comes down, or null when nobody can stand there. */
    static Vec3 landing(ClientLevel level, LocalPlayer player, Vec3 position, Vec3 velocity) {
        for (int tick = 0; tick < PEARL_TICKS; tick++) {
            velocity = velocity.subtract(0, PEARL_GRAVITY, 0).scale(PEARL_DRAG);
            Vec3 next = position.add(velocity);
            if (next.y < level.getMinY() || !level.hasChunkAt(BlockPos.containing(next))) return null;
            var hit = level.clip(new ClipContext(position, next, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
            Vec3 end = hit.getType() == HitResult.Type.MISS ? next : hit.getLocation();
            if (level.getFluidState(BlockPos.containing(end)).is(FluidTags.LAVA)) return null;
            if (hit.getType() != HitResult.Type.MISS) {
                Vec3 beside = end.add(Vec3.atLowerCornerOf(hit.getDirection().getUnitVec3i()).scale(0.35));
                return standable(level, BlockPos.containing(beside)) ? beside : null;
            }
            position = next;
        }
        return null;
    }

    private static boolean standable(ClientLevel level, BlockPos cell) {
        Cell at = BotNavigator.cell(cell);
        var terrain = BotNavigator.terrain(level);
        return terrain.open(at.x(), at.y(), at.z()) && terrain.open(at.x(), at.y() + 1, at.z())
                && BotNavigator.lands(level, cell, PEARL_DROP);
    }
}
