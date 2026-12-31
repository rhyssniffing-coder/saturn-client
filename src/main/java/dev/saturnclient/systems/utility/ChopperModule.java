package dev.saturnclient.systems.utility;

import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.systems.utility.WorkWalker.Going;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Fells whole trees, climbs up for tall ones, takes its steps away again and plants new saplings. */
public final class ChopperModule extends GatherBotModule {
    private static final int MOST_LOGS = 400;
    private static final int WIDEST = 9;
    private static final int FEWEST_LEAVES = 4;
    private static final int SKIP_TICKS = 2400;
    private static final int GOAL_TICKS = 600;
    private static final int KEEP_SAPLINGS = 64;
    private static final double DROP_RANGE = 10;
    private static final int LOOK_AGAIN = 20;
    private static final int PLANT_TRIES = 4;

    private final IntSetting range = addSetting(new IntSetting("Search range", 32, 8, 96));
    private final BooleanSetting replant = addSetting(new BooleanSetting("Replant saplings", true));
    private final WorkScan scan = new WorkScan(state -> state.is(BlockTags.OVERWORLD_NATURAL_LOGS));
    private final Map<BlockPos, Integer> skipped = new HashMap<>();
    private final Set<BlockPos> steps = new HashSet<>();
    private final Map<BlockPos, Block> toPlant = new HashMap<>();
    private final Map<BlockPos, Integer> planted = new HashMap<>();
    private final Set<BlockPos> tree = new HashSet<>();
    private final Set<BlockPos> later = new HashSet<>();
    private final Map<BlockPos, Block> roots = new HashMap<>();
    private String kind = "";
    private Excavator tidying;
    private BlockPos digging;
    private BlockPos goal;
    private int goalSince;
    private int waits;
    private int lookAt;
    private int felled;
    private int logs;

    public ChopperModule() {
        super("Tree Chopper", "Fells whole trees around you, also tall ones, plants new saplings and brings the wood to a chest. Leaves houses alone.", "wood-chest");
        addShared();
    }

    @Override
    public Item tool() {
        return Items.DIAMOND_AXE;
    }

    @Override
    public Item offhand() {
        return Items.OAK_SAPLING;
    }

    @Override
    protected boolean goods(ItemStack stack) {
        return stack.is(ItemTags.LOGS) || stack.is(ItemTags.SAPLINGS) || stack.is(Items.STICK) || stack.is(Items.APPLE);
    }

    @Override
    protected int keep(ItemStack stack) {
        return replant.get() && stack.is(ItemTags.SAPLINGS) ? KEEP_SAPLINGS : 0;
    }

    private final WorkWalker.Rules rules = new WorkWalker.Rules() {
        @Override
        public boolean mayDig(BlockPos pos, BlockState state) {
            return leaf(state) || tree.contains(pos) || steps.contains(pos);
        }

        @Override
        public boolean mayPlace(BlockPos pos) {
            return tidying == null;
        }

        @Override
        public boolean filler(ItemStack stack) {
            return WorkBlocks.junk(stack) || stack.is(ItemTags.LOGS);
        }

        @Override
        public void placed(BlockPos pos) {
            steps.add(pos.immutable());
        }
    };

    @Override
    protected void started(Minecraft client) {
        super.started(client);
        scan.reset();
        skipped.clear();
        steps.clear();
        toPlant.clear();
        planted.clear();
        tree.clear();
        later.clear();
        roots.clear();
        tidying = null;
        digging = goal = null;
        felled = logs = lookAt = 0;
    }

    @Override
    protected void work(Minecraft client) {
        if (asks()) return;
        scan.tick(level, home, range.get());
        if (!tree.isEmpty()) {
            chop(client);
            return;
        }
        if (tidying != null || !steps.isEmpty()) {
            tidy(client);
            return;
        }
        if (worksIn(client) || store(client, false)) {
            store(client, false);
            return;
        }
        if (!later.isEmpty()) {
            tree.addAll(later);
            later.clear();
            return;
        }
        if (collect(client, DROP_RANGE, rules) || plant(client)) return;
        if (age >= lookAt) {
            lookAt = age + LOOK_AGAIN;
            if (next()) return;
        }
        if (!scan.complete()) {
            say("Looking around", "searching for trees");
        } else if (!collect(client, range.get(), rules) && !store(client, true)) {
            say("Waiting for trees to grow", amount(felled, "trees felled, ") + amount(logs, "logs"));
        }
    }

    // ------------------------------------------------------------------ finding a tree

    private static boolean leaf(BlockState state) {
        return state.getBlock() instanceof LeavesBlock && !state.getValue(LeavesBlock.PERSISTENT) || state.is(Blocks.VINE)
                || state.canBeReplaced() && state.getFluidState().isEmpty() && !state.isAir();
    }

    private boolean next() {
        skipped.values().removeIf(until -> until < age);
        BlockPos best = null;
        double closest = Double.MAX_VALUE;
        for (BlockPos pos : scan.found()) {
            double distance = pos.distToCenterSqr(player.getX(), player.getY(), player.getZ());
            if (distance >= closest || skipped.containsKey(pos) || steps.contains(pos) || !root(pos)) continue;
            closest = distance;
            best = pos;
        }
        return best != null && take(best);
    }

    private boolean root(BlockPos pos) {
        return level.getBlockState(pos).is(BlockTags.OVERWORLD_NATURAL_LOGS) && level.getBlockState(pos.below()).is(BlockTags.SUPPORTS_VEGETATION);
    }

    /** Follows the trunk and branches. Without natural leaves, or with planks touching it, it is part of a build. */
    private boolean take(BlockPos root) {
        Block log = level.getBlockState(root).getBlock();
        var found = new HashSet<BlockPos>(Set.of(root));
        var open = new ArrayDeque<BlockPos>(List.of(root));
        var leaves = new HashSet<BlockPos>();
        boolean built = false;
        while (!open.isEmpty() && found.size() < MOST_LOGS) {
            BlockPos pos = open.poll();
            for (BlockPos near : BlockPos.betweenClosed(pos.offset(-1, -1, -1), pos.offset(1, 1, 1))) {
                BlockState state = level.getBlockState(near);
                if (state.is(log)) {
                    if (Math.abs(near.getX() - root.getX()) > WIDEST || Math.abs(near.getZ() - root.getZ()) > WIDEST) continue;
                    BlockPos fixed = near.immutable();
                    if (found.add(fixed)) open.add(fixed);
                } else if (state.getBlock() instanceof LeavesBlock) {
                    if (!state.getValue(LeavesBlock.PERSISTENT)) leaves.add(near.immutable());
                } else if (near.distManhattan(pos) == 1 && (state.is(BlockTags.PLANKS) || state.is(BlockTags.DOORS) || state.is(BlockTags.STAIRS)
                        || state.is(BlockTags.SLABS) || state.is(BlockTags.FENCES))) {
                    built = true;
                }
            }
        }
        if (built || leaves.size() < FEWEST_LEAVES) {
            for (BlockPos pos : found) skipped.put(pos, age + SKIP_TICKS);
            return false;
        }
        tree.addAll(found);
        roots.clear();
        Block sapling = sapling(log);
        for (BlockPos pos : found) if (pos.getY() == root.getY() && root(pos)) roots.put(pos, sapling);
        kind = log.getName().getString();
        digging = goal = null;
        return true;
    }

    private static Block sapling(Block log) {
        String wood = BuiltInRegistries.BLOCK.getKey(log).getPath().replace("_log", "");
        for (Block block : BuiltInRegistries.BLOCK) {
            String name = BuiltInRegistries.BLOCK.getKey(block).getPath();
            if (name.equals(wood + "_sapling") || name.equals(wood + "_propagule")) return block;
        }
        return null;
    }

    // ------------------------------------------------------------------ felling

    private void chop(Minecraft client) {
        for (Iterator<BlockPos> left = tree.iterator(); left.hasNext(); ) {
            BlockPos pos = left.next();
            if (level.hasChunkAt(pos) && !level.getBlockState(pos).is(BlockTags.OVERWORLD_NATURAL_LOGS)) {
                left.remove();
                logs++;
            } else if (skipped.containsKey(pos) || hands.denied(pos)) {
                left.remove();
            }
        }
        if (tree.isEmpty()) {
            felled++;
            if (replant.get()) {
                roots.forEach((pos, sapling) -> {
                    if (sapling != null && level.getBlockState(pos).canBeReplaced()) toPlant.put(pos, sapling);
                });
            }
            lookAt = 0;
            return;
        }
        say("Chopping " + kind, amount(tree.size(), "logs left"));
        if (emptySlots() == 0 && find(stack -> stack.is(ItemTags.LOGS) && stack.getCount() < stack.getMaxStackSize()) < 0) {
            // Comes back for the rest after a visit to the chest.
            later.addAll(tree);
            tree.clear();
            return;
        }
        if (player.onGround() || player.isInWater() || player.onClimbable()) {
            if (digging != null && tree.contains(digging) && cut(client, digging)) return;
            digging = null;
            for (BlockPos pos : reachable()) {
                if (!cut(client, pos)) continue;
                digging = pos;
                goal = null;
                return;
            }
        } else if (digging != null && tree.contains(digging)) {
            cut(client, digging);
            return;
        }
        travel(client);
    }

    /** What can be reached from here, the least turning first; the log under the feet comes last. */
    private List<BlockPos> reachable() {
        Vec3 eyes = player.getEyePosition(), view = player.getLookAngle();
        double reach = player.blockInteractionRange() + .4;
        var close = new ArrayList<BlockPos>();
        for (BlockPos pos : tree) if (pos.distToCenterSqr(eyes) < reach * reach && !holdsUp(pos)) close.add(pos);
        close.sort(java.util.Comparator.comparingDouble(pos -> {
            Vec3 way = Vec3.atCenterOf(pos).subtract(eyes);
            return -way.normalize().dot(view) + way.length() * .15;
        }));
        if (close.isEmpty()) for (BlockPos pos : tree) if (pos.distToCenterSqr(eyes) < reach * reach && holdsUp(pos) && lands(pos)) close.add(pos);
        return close;
    }

    private boolean holdsUp(BlockPos pos) {
        return pos.getY() < player.getY() && player.getBoundingBox().move(0, -.6, 0).intersects(new AABB(pos));
    }

    private boolean lands(BlockPos pos) {
        for (int drop = 1; drop <= 3; drop++) if (WorkBlocks.floor(level, pos.below(drop)) >= 0) return true;
        return false;
    }

    /** Digs a log, or first the leaves in front of it. */
    private boolean cut(Minecraft client, BlockPos pos) {
        if (hands.dig(client, pos)) return true;
        Vec3 eyes = player.getEyePosition();
        if (!open(client, eyes, pos)) return false;
        BlockPos first = WorkHands.inTheWay(client, eyes, pos);
        return first != null && !holdsUp(first) && rules.mayDig(first, level.getBlockState(first)) && hands.dig(client, first);
    }

    /** Whether nothing but leaves and other logs of this tree is between the eyes and the block. */
    private boolean open(Minecraft client, Vec3 eyes, BlockPos pos) {
        Vec3 middle = Vec3.atCenterOf(pos);
        double length = eyes.distanceTo(middle);
        if (length > player.blockInteractionRange() + .3) return false;
        Vec3 step = middle.subtract(eyes).scale(1 / length);
        for (double way = 0; way < length; way += .1) {
            BlockPos at = BlockPos.containing(eyes.add(step.scale(way)));
            if (at.equals(pos)) return true;
            BlockState state = level.getBlockState(at);
            if (!state.getShape(level, at).isEmpty() && !rules.mayDig(at, state)) return false;
        }
        return true;
    }

    private void travel(Minecraft client) {
        if (goal == null || !tree.contains(goal)) {
            goal = null;
            goalSince = age;
            waits = 0;
            double best = Double.MAX_VALUE;
            for (BlockPos pos : tree) {
                double distance = pos.distToCenterSqr(player.getX(), player.getY() + 1, player.getZ());
                if (distance < best) {
                    best = distance;
                    goal = pos;
                }
            }
        }
        BlockPos pos = goal;
        Going going = walker.go(client, pos, new WorkPath.Goal() {
            @Override
            public boolean reached(WorkPath.Cell cell) {
                if (cell.x() == pos.getX() && cell.z() == pos.getZ() && cell.y() - 1 == pos.getY()) return false;
                return open(client, eyes(cell), pos);
            }

            @Override
            public double estimate(WorkPath.Cell cell) {
                return Math.max(0, WorkPath.estimate(cell.x() - pos.getX(), cell.y() + 1 - pos.getY(), cell.z() - pos.getZ()) - 12);
            }
        }, rules);
        if (going == Going.STUCK || going == Going.ARRIVED && ++waits > 20 || age - goalSince > GOAL_TICKS) skipped.put(pos, age + SKIP_TICKS);
    }

    /** Takes away the blocks it stood on to get up. */
    private void tidy(Minecraft client) {
        if (tidying == null) {
            steps.removeIf(pos -> level.getBlockState(pos).canBeReplaced());
            if (steps.isEmpty()) return;
            AABB box = new AABB(steps.iterator().next());
            for (BlockPos pos : steps) box = box.minmax(new AABB(pos));
            tidying = new Excavator(this, BlockPos.containing(box.minX + .5, box.minY + .5, box.minZ + .5),
                    BlockPos.containing(box.maxX - .5, box.maxY - .5, box.maxZ - .5), (pos, state) -> steps.contains(pos), rules);
        }
        say("Climbing down", "taking its steps away");
        var progress = tidying.tick(client);
        if (progress != Excavator.Progress.DONE && progress != Excavator.Progress.NO_TOOL) return;
        steps.clear();
        tidying = null;
    }

    // ------------------------------------------------------------------ planting

    private boolean plant(Minecraft client) {
        toPlant.keySet().removeIf(pos -> level.hasChunkAt(pos) && (!level.getBlockState(pos).canBeReplaced()
                || !level.getBlockState(pos.below()).is(BlockTags.SUPPORTS_VEGETATION)) || planted.getOrDefault(pos, 0) > PLANT_TRIES);
        BlockPos best = null;
        for (var entry : toPlant.entrySet()) {
            // A second one planted close by would only help trees that grow from four.
            if (find(stack -> stack.is(entry.getValue().asItem())) < 0 || skipped.containsKey(entry.getKey())) continue;
            if (best == null || entry.getKey().distSqr(player.blockPosition()) < best.distSqr(player.blockPosition())) best = entry.getKey();
        }
        if (best == null) return false;
        BlockPos pos = best;
        Block sapling = toPlant.get(pos);
        say("Planting", sapling.getName().getString());
        BlockState there = level.getBlockState(pos);
        if (!there.isAir()) {
            if (hands.dig(client, pos)) return true;
        } else {
            var click = BuildClicks.ground(client, pos, player.getEyePosition(), player.blockInteractionRange() - .2);
            if (click != null && hands.click(client, find(stack -> stack.is(sapling.asItem())), click)) {
                if (hands.clicked()) planted.merge(pos, 1, Integer::sum);
                return true;
            }
        }
        Going going = walker.go(client, "plant" + pos.toShortString(), there.isAir() ? planting(client, pos) : reaching(client, pos), rules);
        if (going == Going.STUCK) skipped.put(pos, age + SKIP_TICKS);
        return true;
    }

    @Override
    protected void overlay(WorkRenderer renderer) {
        super.overlay(renderer);
        if (active() != this) return;
        int shown = 0;
        for (BlockPos pos : tree) if (shown++ < 80) renderer.block(pos, WorkRenderer.accent());
    }
}
