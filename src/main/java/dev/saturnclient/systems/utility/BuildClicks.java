package dev.saturnclient.systems.utility;

import dev.saturnclient.mixin.BlockItemInvoker;
import dev.saturnclient.utils.rotation.Rotation;
import dev.saturnclient.utils.rotation.RotationUtils;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.Arrays;

/** Finds the click that makes the game place a block exactly as wanted, by asking the block itself what each click would give. */
final class BuildClicks {
    private static final float SHAKE = .6f;
    private static final double[] SPOTS = {0, .3, -.3};
    private static final double[] EDGES = {0, .3, -.3, .45, -.45};

    private BuildClicks() {
    }

    /** What the block sees of the player, but with the look the bot is going to have. */
    private static final class Aimed extends BlockPlaceContext {
        private final Rotation look;
        private final boolean sneak;

        Aimed(LocalPlayer player, ItemStack stack, BlockHitResult hit, Rotation look, boolean sneak) {
            // Set first, because the game already asks while it builds the context.
            this.look = look;
            this.sneak = sneak;
            super(player.level(), player, InteractionHand.MAIN_HAND, stack, hit);
        }

        /** Treats the clicked place as solid although nothing is there yet. */
        void standOn() {
            replaceClicked = false;
        }

        @Override
        public boolean isSecondaryUseActive() {
            return sneak;
        }

        @Override
        public float getRotation() {
            return look.yaw();
        }

        @Override
        public Direction getHorizontalDirection() {
            return Direction.fromYRot(look.yaw());
        }

        @Override
        public Direction getNearestLookingVerticalDirection() {
            return look.pitch() < 0 ? Direction.UP : Direction.DOWN;
        }

        @Override
        public Direction getNearestLookingDirection() {
            return order()[0];
        }

        @Override
        public Direction[] getNearestLookingDirections() {
            Direction[] order = order();
            if (replaceClicked) return order;
            Direction first = getClickedFace().getOpposite();
            int at = Arrays.asList(order).indexOf(first);
            System.arraycopy(order, 0, order, 1, at);
            order[0] = first;
            return order;
        }

        private Direction[] order() {
            Vec3 view = Vec3.directionFromRotation(look.pitch(), look.yaw());
            Direction[] order = Direction.values().clone();
            Arrays.sort(order, java.util.Comparator.comparingDouble(side -> -view.dot(Vec3.atLowerCornerOf(side.getUnitVec3i()))));
            return order;
        }
    }

    /** What would stand there after this click, or null when it would not work. */
    private static BlockState result(LocalPlayer player, ItemStack stack, BlockPos pos, BlockHitResult hit, Rotation look, boolean sneak) {
        var context = new Aimed(player, stack, hit, look, sneak);
        if (!context.getClickedPos().equals(pos) || !context.canPlace()) return null;
        return ((BlockItemInvoker) stack.getItem()).saturn$placementState(context);
    }

    /** Whether a full block on this side would give something to click on for {@code want}. */
    static boolean helps(Minecraft client, BlockPos pos, BlockState want, ItemStack stack, Direction side) {
        if (!(stack.getItem() instanceof BlockItem item)) return false;
        BlockPos support = pos.relative(side);
        Vec3 face = Vec3.atCenterOf(pos).add(side.getStepX() * .5, side.getStepY() * .5, side.getStepZ() * .5);
        boolean blocks = client.player.blocksBuilding;
        client.player.blocksBuilding = false;
        try {
            for (float yaw = 0; yaw < 360; yaw += 90) for (float pitch = -70; pitch <= 70; pitch += 70) for (double up = -.25; up <= .25; up += .5) {
                // The face has to be in front of the eyes.
                if (Vec3.directionFromRotation(pitch, yaw).dot(Vec3.atLowerCornerOf(side.getUnitVec3i())) < .2) continue;
                Vec3 spot = side.getAxis() == Direction.Axis.Y ? face : face.add(0, up, 0);
                var context = new Aimed(client.player, stack, new BlockHitResult(spot, side.getOpposite(), support, false), new Rotation(yaw, pitch), true);
                context.standOn();
                if (good(client.level.getBlockState(pos), ((BlockItemInvoker) item).saturn$placementState(context), want)) return true;
            }
            return false;
        } finally {
            client.player.blocksBuilding = blocks;
        }
    }

    /** The click that plants something at {@code pos}: on top of the ground below it. Null when that cannot be seen or reached. */
    static WorkHands.Click ground(Minecraft client, BlockPos pos, Vec3 eyes, double reach) {
        BlockPos ground = pos.below();
        var shape = client.level.getBlockState(ground).getShape(client.level, ground);
        if (shape.isEmpty()) return null;
        double top = ground.getY() + shape.max(Direction.Axis.Y);
        for (double x : SPOTS) for (double z : SPOTS) {
            Vec3 spot = new Vec3(pos.getX() + .5 + x, top, pos.getZ() + .5 + z);
            if (eyes.distanceToSqr(spot) > reach * reach) continue;
            BlockHitResult hit = WorkHands.clip(client, eyes, spot);
            if (hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(ground) && hit.getDirection() == Direction.UP) return WorkHands.Click.on(eyes, hit, false);
        }
        return null;
    }

    private static boolean good(BlockState have, BlockState result, BlockState want) {
        return result != null && (BuildStates.rail(want) == 2 || BuildStates.rail(result) == BuildStates.rail(want)) && BuildStates.begun(result, want) && BuildStates.amount(result) <= BuildStates.amount(want)
                && (!BuildStates.begun(have, want) || BuildStates.amount(result) > BuildStates.amount(have));
    }

    /** Sneaking keeps chests and doors shut, but candles only join up without it. */
    static boolean sneaks(BlockState have, BlockState want) {
        return !BuildStates.begun(have, want) && !BuildStates.joins(want);
    }

    /** Whether some click works from {@code eyes}, no matter where the player is standing in the way right now. */
    static boolean plan(Minecraft client, BlockPos pos, BlockState want, ItemStack stack, Vec3 eyes) {
        boolean blocks = client.player.blocksBuilding;
        client.player.blocksBuilding = false;
        try {
            return find(client, pos, want, stack, eyes) != null;
        } finally {
            client.player.blocksBuilding = blocks;
        }
    }

    /** The click for one block seen from {@code eyes}, or null when none works from there. */
    static WorkHands.Click find(Minecraft client, BlockPos pos, BlockState want, ItemStack stack, Vec3 eyes) {
        LocalPlayer player = client.player;
        double reach = player.blockInteractionRange() - .1;
        if (!(stack.getItem() instanceof BlockItem) || eyes.distanceTo(Vec3.atCenterOf(pos)) > reach + 1) return null;
        BlockState have = client.level.getBlockState(pos);
        boolean more = BuildStates.begun(have, want);
        if (!more && !have.canBeReplaced()) return null;
        if (want.getBlock() instanceof FallingBlock && FallingBlock.isFree(client.level.getBlockState(pos.below()))) return null;
        if (more && want.getBlock() instanceof net.minecraft.world.level.block.FlowerPotBlock) {
            // Not placed but planted.
            Vec3 spot = WorkHands.sight(client, eyes, pos, reach);
            return spot == null ? null : WorkHands.Click.on(eyes, WorkHands.clip(client, eyes, spot), false);
        }
        boolean sneak = sneaks(have, want);
        // Onto the block that is there already, or onto the grass that gives way.
        if (!have.getShape(client.level, pos).isEmpty()) {
            for (Direction side : Direction.values()) {
                var click = onFace(client, pos, pos, side, have, want, stack, eyes, reach, sneak);
                if (click != null) return click;
            }
        }
        if (more && !want.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.SLAB_TYPE)) return null;
        for (Direction side : Direction.values()) {
            BlockPos support = pos.relative(side);
            BlockState state = client.level.getBlockState(support);
            if (state.canBeReplaced() || !sneak && reacts(state)) continue;
            var click = onFace(client, support, pos, side.getOpposite(), have, want, stack, eyes, reach, sneak);
            if (click != null) return click;
        }
        return null;
    }

    /** Blocks that open or change when clicked without sneaking. */
    private static boolean reacts(BlockState state) {
        return state.hasBlockEntity() || BuildStates.byHand(state.getBlock());
    }

    /** The head never points exactly where it should, so the click has to work a little to each side too. */
    private static boolean steady(Minecraft client, BlockPos clicked, BlockPos pos, Direction side, BlockState have, BlockState want,
                                  ItemStack stack, Vec3 eyes, Rotation look, boolean sneak) {
        for (int turn = -1; turn <= 1; turn += 2) {
            var near = new Rotation(look.yaw() + turn * SHAKE, Math.clamp(look.pitch() + turn * SHAKE, -90, 90));
            BlockHitResult hit = WorkHands.clip(client, eyes, eyes.add(Vec3.directionFromRotation(near.pitch(), near.yaw()).scale(client.player.blockInteractionRange())));
            if (hit.getType() != HitResult.Type.BLOCK || !hit.getBlockPos().equals(clicked) || hit.getDirection() != side
                    || !good(have, result(client.player, stack, pos, hit, near, sneak), want)) return false;
        }
        return true;
    }

    private static WorkHands.Click onFace(Minecraft client, BlockPos clicked, BlockPos pos, Direction side, BlockState have, BlockState want,
                                          ItemStack stack, Vec3 eyes, double reach, boolean sneak) {
        var shape = client.level.getBlockState(clicked).getShape(client.level, clicked);
        if (shape.isEmpty()) return null;
        var box = shape.bounds().move(clicked);
        Vec3 middle = box.getCenter();
        Vec3 face = middle.add(side.getStepX() * box.getXsize() / 2, side.getStepY() * box.getYsize() / 2, side.getStepZ() * box.getZsize() / 2);
        if (eyes.subtract(face).dot(Vec3.atLowerCornerOf(side.getUnitVec3i())) <= 0) return null;
        double[] spots = BuildStates.fromBelow(want) ? EDGES : SPOTS;
        for (double first : spots) {
            for (double second : spots) {
                Vec3 spot = face.add(side.getAxis() == Direction.Axis.X ? 0 : first * box.getXsize(),
                        side.getAxis() == Direction.Axis.Y ? 0 : second * box.getYsize(),
                        side.getAxis() == Direction.Axis.Z ? 0 : (side.getAxis() == Direction.Axis.X ? first : second) * box.getZsize());
                if (eyes.distanceToSqr(spot) > reach * reach) continue;
                BlockHitResult hit = WorkHands.clip(client, eyes, spot);
                if (hit.getType() != HitResult.Type.BLOCK || !hit.getBlockPos().equals(clicked) || hit.getDirection() != side) continue;
                Rotation look = RotationUtils.lookAt(eyes, hit.getLocation());
                if (!good(have, result(client.player, stack, pos, hit, look, sneak), want)
                        || !steady(client, clicked, pos, side, have, want, stack, eyes, look, sneak)) continue;
                return new WorkHands.Click(hit, look, sneak, Double.NEGATIVE_INFINITY,
                        real -> good(client.level.getBlockState(pos), result(client.player, stack, pos, real, look, sneak), want));
            }
        }
        return null;
    }
}
