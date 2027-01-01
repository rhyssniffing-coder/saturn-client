package dev.saturnclient.systems.bots;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.utils.rotation.RotationUtils;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/** Gets out of a hole that no path leads out of, such as a deep crater, by digging one stair after another. */
final class BotDig {
    /** Below the aim for throwing something, or a potion would wait for the digging and the digging for the potion. */
    private static final int ROTATION_PRIORITY = 7;
    private static final int TRAPPED_TICKS = 20;
    /** Mining progress per tick below this means tough blocks, like obsidian without a pickaxe. */
    private static final float SLOWEST = 0.01f;

    private int trapped;
    private boolean mining;
    private boolean jump;
    private Vec3 climbing = Vec3.ZERO;

    /** Way to walk while climbing out, or zero. {@code stuck} is whether there is still no path. */
    Vec3 tick(Minecraft client, boolean stuck, Vec3 towards) {
        LocalPlayer player = client.player;
        jump = false;
        if (!stuck) {
            stop(client);
            return Vec3.ZERO;
        }
        if (++trapped < TRAPPED_TICKS) return Vec3.ZERO;
        if (!player.onGround()) {
            mine(client, false);
            return climbing;
        }
        climbing = Vec3.ZERO;
        Direction way = way(client.level, player, towards);
        if (way == null) {
            mine(client, false);
            return Vec3.ZERO;
        }
        BlockPos next = blocked(client.level, player.blockPosition(), way);
        if (next == null) {
            mine(client, false);
            jump = true;
            climbing = Vec3.atLowerCornerOf(way.getUnitVec3i());
            return climbing;
        }
        SaturnClient.ROTATIONS.request(RotationUtils.lookAt(player.getEyePosition(), Vec3.atCenterOf(next)), 45, ROTATION_PRIORITY);
        mine(client, client.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
                && room(player.blockPosition(), way).contains(hit.getBlockPos()));
        return Vec3.ZERO;
    }

    boolean jump() {
        return jump;
    }

    boolean mining() {
        return mining;
    }

    void stop(Minecraft client) {
        trapped = 0;
        climbing = Vec3.ZERO;
        jump = false;
        mine(client, false);
    }

    private void mine(Minecraft client, boolean down) {
        // The game breaks blocks only while the attack key is held.
        if (down || mining) client.options.keyAttack.setDown(down);
        mining = down;
    }

    /** The side with the least to dig through, towards the enemy if there is a choice. */
    private static Direction way(ClientLevel level, LocalPlayer player, Vec3 towards) {
        Direction best = null;
        double bestScore = 0;
        for (Direction side : Direction.Plane.HORIZONTAL) {
            BlockPos step = player.blockPosition().relative(side);
            if (BotNavigator.empty(level, step) || !diggable(level, player, side)) continue;
            double work = room(player.blockPosition(), side).stream().filter(pos -> !BotNavigator.empty(level, pos)).count();
            double score = -work + 0.5 * towards.dot(Vec3.atLowerCornerOf(side.getUnitVec3i()));
            if (best == null || score > bestScore) {
                best = side;
                bestScore = score;
            }
        }
        return best;
    }

    private static boolean diggable(ClientLevel level, LocalPlayer player, Direction side) {
        for (BlockPos pos : room(player.blockPosition(), side)) {
            if (!BotNavigator.empty(level, pos) && level.getBlockState(pos).getDestroyProgress(player, level, pos) < SLOWEST) return false;
        }
        return true;
    }

    private static BlockPos blocked(ClientLevel level, BlockPos feet, Direction side) {
        for (BlockPos pos : room(feet, side)) if (!BotNavigator.empty(level, pos)) return pos;
        return null;
    }

    /** What has to be free to jump onto the next block; the closest to the eyes first. */
    private static List<BlockPos> room(BlockPos feet, Direction side) {
        BlockPos step = feet.relative(side);
        return List.of(step.above(), feet.above(2), step.above(2));
    }
}
