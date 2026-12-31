package dev.saturnclient.systems.utility;

import dev.saturnclient.systems.utility.WorkWalker.Going;
import dev.saturnclient.utils.rotation.RotationUtils;
import dev.saturnclient.utils.world.BlockPlacement;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BiPredicate;

/** Digs everything it is told to out of a box, one layer after another from the top down, and plugs lava that gets in the way. */
final class Excavator {
    enum Progress { WORKING, LAYER_DONE, NO_TOOL, DONE }

    private static final int SAFE_FALL = 3;
    private static final double PLUG_REACH = 4.2;

    private final WorkBotModule bot;
    private final BlockPos min;
    private final BlockPos max;
    private final BiPredicate<BlockPos, BlockState> wanted;
    private final WorkWalker.Rules rules;
    private final List<BlockPos> layer = new ArrayList<>();
    private final Set<BlockPos> skipped = new HashSet<>();
    private final Set<BlockPos> plugged = new HashSet<>();
    private BlockPos current;
    private BlockPos goal;
    private int y;
    private boolean scanned;
    private boolean again;
    private int dug;

    Excavator(WorkBotModule bot, BlockPos min, BlockPos max, BiPredicate<BlockPos, BlockState> wanted, WorkWalker.Rules around) {
        this.bot = bot;
        this.min = min;
        this.max = max;
        this.wanted = wanted;
        y = max.getY();
        rules = new WorkWalker.Rules() {
            @Override
            public boolean mayDig(BlockPos pos, BlockState state) {
                return inside(pos) && wants(pos, state) || around.mayDig(pos, state);
            }

            @Override
            public boolean mayPlace(BlockPos pos) {
                return around.mayPlace(pos);
            }

            @Override
            public boolean filler(ItemStack stack) {
                return around.filler(stack);
            }

            @Override
            public void placed(BlockPos pos) {
                around.placed(pos);
            }
        };
    }

    int layer() {
        return y;
    }

    int dug() {
        return dug;
    }

    /** Blocks that stay because of lava, protection or no way to get there. */
    int left() {
        return skipped.size();
    }

    BlockPos target() {
        return current;
    }

    WorkWalker.Rules rules() {
        return rules;
    }

    private boolean inside(BlockPos pos) {
        return pos.getX() >= min.getX() && pos.getX() <= max.getX() && pos.getY() >= min.getY() && pos.getY() <= max.getY()
                && pos.getZ() >= min.getZ() && pos.getZ() <= max.getZ();
    }

    private boolean wants(BlockPos pos, BlockState state) {
        return !state.isAir() && !state.liquid() && state.getDestroySpeed(bot.level, pos) >= 0 && !WorkBlocks.storage(bot.level, pos)
                && !bot.hands.denied(pos) && wanted.test(pos, state);
    }

    private void scan(ClientLevel level) {
        layer.clear();
        for (int x = min.getX(); x <= max.getX(); x++) {
            for (int z = min.getZ(); z <= max.getZ(); z++) {
                BlockPos pos = new BlockPos(x, y, z);
                if (level.hasChunkAt(pos) && !skipped.contains(pos) && wants(pos, level.getBlockState(pos))) layer.add(pos);
            }
        }
        scanned = true;
    }

    /** One tick of digging. After {@link Progress#LAYER_DONE} the next call goes on with the layer below. */
    Progress tick(Minecraft client) {
        LocalPlayer player = client.player;
        ClientLevel level = client.level;
        if (!scanned) scan(level);
        int before = layer.size();
        layer.removeIf(pos -> skipped.contains(pos) || !wants(pos, level.getBlockState(pos)));
        if (before > layer.size()) dug += before - layer.size();
        if (layer.isEmpty()) return next(client);
        if (plug(client)) return Progress.WORKING;
        if (current != null && (!layer.contains(current) || !diggable(level, current) || !hands(client, current))) current = null;
        if (current != null) return tooled(client);
        current = inReach(client);
        if (current != null) {
            goal = null;
            if (hands(client, current)) return tooled(client);
            current = null;
        }
        travel(client);
        return Progress.WORKING;
    }

    private Progress tooled(Minecraft client) {
        return WorkBlocks.harvestable(client.player, client.level.getBlockState(current)) ? Progress.WORKING : Progress.NO_TOOL;
    }

    private Progress next(Minecraft client) {
        // Sand and gravel may have come down into layers that were already empty.
        scan(client.level);
        if (!layer.isEmpty()) return Progress.WORKING;
        scanned = false;
        current = goal = null;
        if (y > min.getY()) {
            y--;
            return Progress.LAYER_DONE;
        }
        if (again) return Progress.DONE;
        again = true;
        y = max.getY();
        skipped.removeIf(pos -> !bot.hands.denied(pos));
        return Progress.LAYER_DONE;
    }

    private boolean hands(Minecraft client, BlockPos pos) {
        return bot.hands.dig(client, pos);
    }

    private static boolean diggable(ClientLevel level, BlockPos pos) {
        return !WorkBlocks.floods(level, pos, false);
    }

    private BlockPos inReach(Minecraft client) {
        LocalPlayer player = client.player;
        ClientLevel level = client.level;
        if (!player.onGround() && !player.isInWater()) return null;
        Vec3 eyes = player.getEyePosition();
        double reach = player.blockInteractionRange() - .1;
        var close = new ArrayList<BlockPos>();
        for (BlockPos pos : layer) if (pos.distToCenterSqr(eyes.x, eyes.y, eyes.z) < (reach + .8) * (reach + .8)) close.add(pos);
        // The least turning first, so the camera sweeps instead of jumping around.
        var view = player.getLookAngle();
        close.sort(java.util.Comparator.comparingDouble(pos -> {
            Vec3 way = Vec3.atCenterOf(pos).subtract(eyes);
            return -way.normalize().dot(view) + way.length() * .15;
        }));
        BlockPos floor = null;
        for (BlockPos pos : close) {
            if (!diggable(level, pos)) continue;
            if (holdsUp(player, pos)) {
                floor = pos;
                continue;
            }
            if (WorkHands.sight(client, eyes, pos, reach) != null) return pos;
        }
        return floor != null && layer.size() <= 4 && lands(level, floor) && WorkHands.sight(client, eyes, floor, reach) != null ? floor : null;
    }

    private static boolean holdsUp(LocalPlayer player, BlockPos pos) {
        return pos.getY() < player.getY() && player.getBoundingBox().move(0, -.6, 0).intersects(new net.minecraft.world.phys.AABB(pos));
    }

    private static boolean lands(ClientLevel level, BlockPos floor) {
        for (int drop = 1; drop <= SAFE_FALL; drop++) {
            BlockPos below = floor.below(drop);
            BlockState state = level.getBlockState(below);
            if (WorkBlocks.harmful(state)) return false;
            if (WorkBlocks.floor(level, below) >= 0 || WorkBlocks.water(state)) return true;
        }
        return false;
    }

    private void travel(Minecraft client) {
        if (goal == null || !layer.contains(goal)) {
            goal = null;
            double best = Double.MAX_VALUE;
            for (BlockPos pos : layer) {
                double distance = pos.distToCenterSqr(client.player.getX(), client.player.getY(), client.player.getZ()) + (diggable(client.level, pos) ? 0 : 400);
                if (distance < best) {
                    best = distance;
                    goal = pos;
                }
            }
        }
        if (!diggable(client.level, goal)) {
            skipped.add(goal);
            return;
        }
        BlockPos pos = goal;
        WorkPath.Goal reaching = bot.reaching(client, pos);
        Going going = bot.walker.go(client, pos, reaching, rules);
        if (going == Going.STUCK) skipped.add(pos);
        // Standing on the last block, or it can only be seen in theory.
        else if (going == Going.ARRIVED && !hands(client, pos)) {
            if (++waits > 20) {
                skipped.add(pos);
                waits = 0;
            }
        } else waits = 0;
    }

    private int waits;

    // ------------------------------------------------------------------ lava

    /** Fills the lava in and right next to this layer before anything beside it is dug. */
    private boolean plug(Minecraft client) {
        ClientLevel level = client.level;
        if (lava == null || !source(level, lava)) {
            if (lava == null && client.player.tickCount % 10 != 0) return false;
            lava = null;
            if (WorkWalker.filler(client.player, rules) < 0) return false;
            double best = Double.MAX_VALUE;
            for (BlockPos pos : BlockPos.betweenClosed(min.getX() - 1, y, min.getZ() - 1, max.getX() + 1, y + 1, max.getZ() + 1)) {
                double distance = pos.distToCenterSqr(client.player.getX(), client.player.getY(), client.player.getZ());
                if (distance < best && source(level, pos) && !plugged.contains(pos)) {
                    best = distance;
                    lava = pos.immutable();
                }
            }
            if (lava == null) return false;
        }
        if (fill(client, client.player.getEyePosition(), lava)) return true;
        int slot = WorkWalker.filler(client.player, rules);
        BlockPos pos = lava;
        Going going = slot < 0 ? Going.STUCK : bot.walker.go(client, "lava" + pos, new WorkPath.Goal() {
            @Override
            public boolean reached(WorkPath.Cell cell) {
                Vec3 eyes = bot.eyes(cell);
                return eyes.distanceTo(Vec3.atCenterOf(pos)) <= PLUG_REACH
                        && BlockPlacement.find(client, pos, client.player.getInventory().getItem(slot).getItem(), eyes, false) != null;
            }

            @Override
            public double estimate(WorkPath.Cell cell) {
                return Math.max(0, WorkPath.estimate(cell.x() - pos.getX(), cell.y() + 1 - pos.getY(), cell.z() - pos.getZ()) - 12);
            }
        }, rules);
        bot.say("Plugging lava", "so it cannot run into the work");
        if (going == Going.STUCK || going == Going.ARRIVED && ++plugWaits > 20) {
            plugged.add(pos);
            lava = null;
            plugWaits = 0;
            return false;
        }
        return true;
    }

    private BlockPos lava;
    private int plugWaits;

    private static boolean source(ClientLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        return WorkBlocks.lava(state) && state.getFluidState().isSource();
    }

    private boolean fill(Minecraft client, Vec3 eyes, BlockPos pos) {
        if (eyes.distanceTo(Vec3.atCenterOf(pos)) > PLUG_REACH) return false;
        int slot = WorkWalker.filler(client.player, rules);
        if (slot < 0) return false;
        var target = BlockPlacement.find(client, pos, client.player.getInventory().getItem(slot).getItem(), eyes, false);
        if (target == null) return false;
        bot.say("Plugging lava", "so it cannot run into the work");
        return bot.hands.click(client, slot, new WorkHands.Click(target.hit(), RotationUtils.lookAt(eyes, target.hit().getLocation()), true,
                Double.NEGATIVE_INFINITY, ignored -> true));
    }
}
