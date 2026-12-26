package dev.saturnclient.systems.bots;

import dev.saturnclient.systems.bots.PathFinder.Cell;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/** Walks the player around walls, over single blocks, and away from lava, fire and long drops. */
final class BotNavigator {
    private static final int SEARCH_LIMIT = 1200;
    private static final int REPLAN_TICKS = 10;
    private static final int RETRY_TICKS = 5;
    private static final int STUCK_TICKS = 12;
    private static final double STUCK_SPEED = 0.03;
    private static final double STEP_HEIGHT = 0.6;
    private static final double ARRIVED = 0.5;
    private static final double[] PROBES = {0.6, 1.2};
    private static final int[] TURNS = {0, 45, -45, 90, -90};

    private List<Cell> path = List.of();
    private int index;
    private int planned = Integer.MIN_VALUE;
    private Vec3 lastPosition;
    private int stuck;

    void reset() {
        path = List.of();
        index = 0;
        planned = Integer.MIN_VALUE;
        lastPosition = null;
        stuck = 0;
    }

    /** Horizontal direction of the next step towards {@code goal}, or zero when no way forward is known. */
    Vec3 towards(LocalPlayer player, ClientLevel level, Vec3 goal, int maxDrop) {
        int age = player.tickCount - planned;
        if (planned == Integer.MIN_VALUE || age < 0 || age >= REPLAN_TICKS
                || age >= RETRY_TICKS && index >= path.size() && player.onGround()) {
            planned = player.tickCount;
            path = PathFinder.find(terrain(level), cell(player.blockPosition()), cell(BlockPos.containing(goal)),
                    maxDrop, SEARCH_LIMIT);
            index = 0;
        }
        while (index < path.size() && arrived(player, path.get(index))) index++;
        if (index >= path.size()) return Vec3.ZERO;
        return flat(center(path.get(index)).subtract(player.position()));
    }

    boolean wantsJump(LocalPlayer player, ClientLevel level) {
        if (index >= path.size()) return false;
        Cell next = path.get(index);
        return surface(level, next) - player.getY() > STEP_HEIGHT
                && center(next).subtract(player.position()).horizontalDistance() < 1.6;
    }

    /** Turns a walking direction away from hazards and drops, or returns zero when every way is dangerous. */
    Vec3 safe(LocalPlayer player, ClientLevel level, Vec3 direction, int maxDrop) {
        if (direction.lengthSqr() < 1.0e-6 || !player.onGround()) return direction;
        for (int turn : TURNS) {
            Vec3 candidate = direction.yRot((float) Math.toRadians(turn));
            if (safeStep(player, level, candidate, maxDrop)) return candidate;
        }
        return Vec3.ZERO;
    }

    /** True once the player has been trying to walk without getting anywhere. */
    boolean stuck(LocalPlayer player, boolean moving) {
        Vec3 position = player.position();
        boolean still = moving && lastPosition != null
                && position.subtract(lastPosition).horizontalDistance() < STUCK_SPEED;
        lastPosition = position;
        stuck = still ? stuck + 1 : 0;
        if (stuck < STUCK_TICKS) return false;
        stuck = 0;
        planned = Integer.MIN_VALUE;
        return true;
    }

    private static boolean safeStep(LocalPlayer player, ClientLevel level, Vec3 direction, int maxDrop) {
        for (double probe : PROBES) {
            var feet = BlockPos.containing(player.getX() + direction.x * probe, player.getY() + 0.1,
                    player.getZ() + direction.z * probe);
            if (harmful(level.getBlockState(feet)) || harmful(level.getBlockState(feet.above()))) return false;
            if (!empty(level, feet)) return true;
            if (!lands(level, feet, maxDrop)) return false;
        }
        return true;
    }

    static boolean lands(ClientLevel level, BlockPos feet, int maxDrop) {
        var cursor = new BlockPos.MutableBlockPos();
        for (int depth = 1; depth <= maxDrop + 1; depth++) {
            cursor.set(feet.getX(), feet.getY() - depth, feet.getZ());
            BlockState state = level.getBlockState(cursor);
            if (harmful(state)) return false;
            if (!empty(level, cursor) || state.getFluidState().is(FluidTags.WATER)) return true;
        }
        return false;
    }

    static PathFinder.Terrain terrain(ClientLevel level) {
        var cursor = new BlockPos.MutableBlockPos();
        return new PathFinder.Terrain() {
            @Override
            public boolean open(int x, int y, int z) {
                cursor.set(x, y, z);
                return level.hasChunkAt(cursor) && !harmful(level.getBlockState(cursor)) && empty(level, cursor);
            }

            @Override
            public boolean support(int x, int y, int z) {
                cursor.set(x, y, z);
                if (!level.hasChunkAt(cursor)) return false;
                BlockState state = level.getBlockState(cursor);
                var shape = state.getCollisionShape(level, cursor);
                return !harmful(state) && !shape.isEmpty() && shape.max(Direction.Axis.Y) <= 1;
            }

            @Override
            public boolean swim(int x, int y, int z) {
                cursor.set(x, y, z);
                return level.hasChunkAt(cursor) && level.getFluidState(cursor).is(FluidTags.WATER);
            }
        };
    }

    static boolean harmful(BlockState state) {
        return state.getFluidState().is(FluidTags.LAVA) || state.getBlock() instanceof BaseFireBlock
                || state.getBlock() instanceof CampfireBlock && state.getValue(CampfireBlock.LIT)
                || state.is(Blocks.MAGMA_BLOCK) || state.is(Blocks.CACTUS) || state.is(Blocks.SWEET_BERRY_BUSH)
                || state.is(Blocks.WITHER_ROSE) || state.is(Blocks.POWDER_SNOW) || state.is(Blocks.COBWEB);
    }

    static boolean empty(ClientLevel level, BlockPos pos) {
        return level.getBlockState(pos).getCollisionShape(level, pos).isEmpty();
    }

    private static double surface(ClientLevel level, Cell cell) {
        var below = new BlockPos(cell.x(), cell.y() - 1, cell.z());
        var shape = level.getBlockState(below).getCollisionShape(level, below);
        return below.getY() + (shape.isEmpty() ? 1 : shape.max(Direction.Axis.Y));
    }

    private static boolean arrived(LocalPlayer player, Cell cell) {
        return center(cell).subtract(player.position()).horizontalDistance() < ARRIVED
                && Math.abs(cell.y() - player.getY()) < 1.1;
    }

    static Vec3 center(Cell cell) {
        return new Vec3(cell.x() + 0.5, cell.y(), cell.z() + 0.5);
    }

    static Cell cell(BlockPos pos) {
        return new Cell(pos.getX(), pos.getY(), pos.getZ());
    }

    static Vec3 flat(Vec3 vector) {
        double length = vector.horizontalDistance();
        return length < 1.0e-4 ? Vec3.ZERO : new Vec3(vector.x / length, 0, vector.z / length);
    }

    /** Movement keys that walk along a world direction while the player faces {@code yaw}. */
    static boolean[] keys(double x, double z, float yaw) {
        double angle = Math.toRadians(yaw);
        double sideways = x * Math.cos(angle) + z * Math.sin(angle);
        double forward = z * Math.cos(angle) - x * Math.sin(angle);
        double threshold = Math.sin(Math.PI / 8);
        return new boolean[]{forward > threshold, forward < -threshold, sideways > threshold, sideways < -threshold};
    }
}
