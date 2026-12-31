package dev.saturnclient.systems.utility;

import dev.saturnclient.systems.utility.WorkPath.Cell;
import dev.saturnclient.utils.rotation.Rotation;
import dev.saturnclient.utils.rotation.RotationUtils;
import dev.saturnclient.utils.world.BlockPlacement;

import it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Takes the player along a {@link WorkPath}: walks, jumps, opens doors, digs, bridges gaps and builds steps under its feet. */
final class WorkWalker {
    private static final int SEARCH_LIMIT = 7000;
    private static final int STEP_TICKS = 50;
    private static final int GIVE_UP = 4;
    private static final int BLOCKED_TICKS = 400;
    private static final double SLOWEST_DIG = 400;
    private static final double STEER = .12;

    enum Going { MOVING, ARRIVED, STUCK }

    /** What the bot allows itself to change on the way. */
    interface Rules {
        boolean mayDig(BlockPos pos, BlockState state);

        boolean mayPlace(BlockPos pos);

        /** A block may still be used as a step only if this item is not needed for something better. */
        default boolean filler(ItemStack stack) {
            return WorkBlocks.junk(stack);
        }

        default void placed(BlockPos pos) {
        }
    }

    static final Rules WALK_ONLY = new Rules() {
        @Override
        public boolean mayDig(BlockPos pos, BlockState state) {
            return false;
        }

        @Override
        public boolean mayPlace(BlockPos pos) {
            return false;
        }
    };

    private final WorkHands hands;
    private final Map<BlockPos, Integer> blocked = new HashMap<>();
    private Object key;
    private Cell start;
    private List<Cell> cells = List.of();
    private int index;
    private int stepSince;
    private int fails;
    private int advanced;
    private int patience;
    private double nearest;
    private Vec3 direction = Vec3.ZERO;
    private boolean jump;
    private boolean sneak;
    private boolean sprint;
    private int age;

    WorkWalker(WorkHands hands) {
        this.hands = hands;
    }

    void reset() {
        key = null;
        cells = List.of();
        fails = 0;
        blocked.clear();
        rest();
    }

    /** Called before the bot decides, so it stands still unless it asks to go somewhere. */
    void rest() {
        direction = Vec3.ZERO;
        jump = sneak = sprint = false;
        age++;
    }

    /** The remaining cells, for drawing the way ahead. */
    List<Cell> ahead() {
        return key == null || index >= cells.size() ? List.of() : cells.subList(index, cells.size());
    }

    Vec3 direction() {
        return direction;
    }

    boolean jumps() {
        return jump;
    }

    boolean sneaks() {
        return sneak;
    }

    boolean sprints() {
        return sprint;
    }

    void jump() {
        jump = true;
    }

    /** The cell the feet are in. Slabs, paths and farmland count as the floor below it. */
    static Cell cell(LocalPlayer player) {
        BlockPos pos = BlockPos.containing(player.getX(), player.getY() + .1, player.getZ());
        if (!WorkBlocks.open((ClientLevel) player.level(), pos) && WorkBlocks.floor((ClientLevel) player.level(), pos) >= 0
                && player.getY() - pos.getY() > .3) pos = pos.above();
        return new Cell(pos.getX(), pos.getY(), pos.getZ());
    }

    /**
     * One step towards the goal. {@code name} tells goals apart: the way is planned again as soon as it changes.
     */
    Going go(Minecraft client, Object name, WorkPath.Goal goal, Rules rules) {
        LocalPlayer player = client.player;
        Cell here = cell(player);
        boolean standing = player.onGround() || player.isInWater() || player.onClimbable();
        if (!Objects.equals(name, key)) {
            key = name;
            cells = List.of();
            fails = 0;
            nearest = Double.MAX_VALUE;
        }
        if (standing && goal.reached(here)) {
            key = null;
            return Going.ARRIVED;
        }
        while (index < cells.size() && reached(player, here, standing)) {
            index++;
            stepSince = age;
            if (++advanced % 6 == 0) fails = 0;
        }
        if (fails >= GIVE_UP) {
            key = null;
            return Going.STUCK;
        }
        if (standing && (index >= cells.size() || lost(here))) {
            if (!plan(client, here, goal, rules)) return Going.STUCK;
        }
        if (index >= cells.size()) return Going.MOVING;
        if (age - stepSince > STEP_TICKS + patience) {
            Cell next = cells.get(index);
            blocked.put(new BlockPos(next.x(), next.y(), next.z()), age + BLOCKED_TICKS);
            if (++fails >= GIVE_UP || !plan(client, here, goal, rules)) {
                key = null;
                return Going.STUCK;
            }
            if (index >= cells.size()) return Going.MOVING;
        }
        step(client, player, here, rules);
        return Going.MOVING;
    }

    private boolean plan(Minecraft client, Cell here, WorkPath.Goal goal, Rules rules) {
        blocked.values().removeIf(until -> until < age);
        WorkPath.Route route = WorkPath.find(new Land(client, rules), here, goal, SEARCH_LIMIT);
        cells = route.cells();
        start = here;
        index = 0;
        stepSince = age;
        patience = 0;
        if (route.complete()) return true;
        // Half a way is fine as long as each one ends closer than the last.
        double left = cells.isEmpty() ? Double.MAX_VALUE : goal.estimate(cells.getLast());
        if (left > nearest - 3 || cells.isEmpty()) {
            key = null;
            return false;
        }
        nearest = left;
        return true;
    }

    private boolean reached(LocalPlayer player, Cell here, boolean standing) {
        Cell next = cells.get(index);
        if (!here.equals(next)) return false;
        double away = Math.hypot(next.x() + .5 - player.getX(), next.z() + .5 - player.getZ());
        Cell before = index == 0 ? start : cells.get(index - 1);
        boolean rises = next.y() > before.y();
        if (rises && !standing) return false;
        boolean straight = index + 1 < cells.size() && cells.get(index + 1).y() == next.y();
        return away < (straight ? .5 : .28);
    }

    private boolean lost(Cell here) {
        if (index >= cells.size()) return true;
        Cell next = cells.get(index);
        Cell before = index == 0 ? start : cells.get(index - 1);
        if (here.equals(next) || here.equals(before)) return false;
        return Math.abs(here.x() - next.x()) + Math.abs(here.z() - next.z()) > 2 || here.y() < Math.min(next.y(), before.y())
                || here.y() > Math.max(next.y(), before.y()) + 1;
    }

    private void step(Minecraft client, LocalPlayer player, Cell here, Rules rules) {
        Cell next = cells.get(index);
        Cell from = index == 0 ? start : cells.get(index - 1);
        ClientLevel level = client.level;
        boolean straightUp = next.x() == from.x() && next.z() == from.z() && next.y() > from.y();
        BlockPos obstacle = obstacle(level, from, next);
        if (obstacle != null) {
            BlockState state = level.getBlockState(obstacle);
            if (WorkBlocks.shutDoor(state)) {
                if (!hands.use(client, obstacle)) towards(player, from);
                return;
            }
            if (WorkBlocks.harmful(state) || !rules.mayDig(obstacle, state) || WorkBlocks.floods(level, obstacle, false)) {
                replan();
                return;
            }
            patience = (int) Math.min(SLOWEST_DIG * 2, WorkBlocks.digTicks(player, level, obstacle) * 2 + 20);
            if (!hands.dig(client, obstacle)) {
                BlockPos first = WorkHands.inTheWay(client, player.getEyePosition(), obstacle);
                if (first == null || !rules.mayDig(first, level.getBlockState(first)) || !hands.dig(client, first)) towards(player, from);
            } else if (player.onGround() && off(player, from) > .3) {
                towards(player, from);
            }
            return;
        }
        boolean wet = level.getFluidState(new BlockPos(from.x(), from.y(), from.z())).is(FluidTags.WATER);
        boolean ladder = level.getBlockState(new BlockPos(from.x(), from.y(), from.z())).is(BlockTags.CLIMBABLE);
        if (straightUp && !wet && !ladder) {
            pillar(client, player, from, rules);
            return;
        }
        BlockPos floor = new BlockPos(next.x(), next.y() - 1, next.z());
        if (next.y() == from.y() && needsFloor(level, floor)) {
            bridge(client, player, next, floor, rules);
            return;
        }
        towards(player, next);
        double away = off(player, next);
        if (next.y() > from.y()) {
            jump = wet || ladder || player.onGround() && player.getY() < next.y() - .3 && away < 1.45;
        } else if (player.isInWater()) {
            if (next.y() < from.y()) sneak = true;
            else jump = player.getY() < next.y() + .3;
        }
        sprint = straightAhead(level, from) && player.getFoodData().getFoodLevel() > 6;
        // Pushing against a block we should be able to step onto.
        if (player.horizontalCollision && player.onGround() && next.y() == from.y() && age - stepSince > 15) jump = true;
    }

    private void replan() {
        cells = List.of();
        index = 0;
        fails++;
    }

    private static boolean needsFloor(ClientLevel level, BlockPos floor) {
        return WorkBlocks.floor(level, floor) < 0 && !WorkBlocks.water(level.getBlockState(floor)) && !WorkBlocks.water(level.getBlockState(floor.above()))
                && !level.getBlockState(floor.above()).is(BlockTags.CLIMBABLE);
    }

    private void bridge(Minecraft client, LocalPlayer player, Cell next, BlockPos floor, Rules rules) {
        sneak = true;
        int slot = filler(player, rules);
        if (slot < 0 || !rules.mayPlace(floor)) {
            replan();
            return;
        }
        ItemStack stack = player.getInventory().getItem(slot);
        var target = BlockPlacement.find(client, floor, stack.getItem(), player.getEyePosition(), false);
        if (target == null) {
            towards(player, next);
            return;
        }
        if (hands.click(client, slot, WorkHands.Click.on(player.getEyePosition(), target.hit(), true))) rules.placed(floor);
    }

    private void pillar(Minecraft client, LocalPlayer player, Cell from, Rules rules) {
        BlockPos feet = new BlockPos(from.x(), from.y(), from.z());
        int slot = filler(player, rules);
        if (slot < 0 || !rules.mayPlace(feet)) {
            replan();
            return;
        }
        if (off(player, from) > .2) towards(player, from);
        if (off(player, from) > .3) return;
        BlockPos ground = feet.below();
        var hit = new BlockHitResult(new Vec3(player.getX(), from.y(), player.getZ()), Direction.UP, ground, false);
        var click = new WorkHands.Click(hit, new Rotation(player.getYRot(), 90), true, from.y() + 1.0, ignored -> true);
        if (!hands.click(client, slot, click)) return;
        rules.placed(feet);
        jump = player.onGround();
    }

    /** The first block on this step that has to go, or a shut door; null when the way is free. */
    private static BlockPos obstacle(ClientLevel level, Cell from, Cell to) {
        int top = from.y() + 1;
        if (from.x() != to.x() && from.z() != to.z()) return null;
        if (from.x() == to.x() && from.z() == to.z()) {
            return blocked(level, to.y() > from.y() ? new BlockPos(from.x(), from.y() + 2, from.z()) : new BlockPos(to.x(), to.y(), to.z()));
        }
        if (to.y() > from.y()) {
            BlockPos head = blocked(level, new BlockPos(from.x(), from.y() + 2, from.z()));
            if (head != null) return head;
            top = to.y() + 1;
        }
        for (int y = top; y >= to.y(); y--) {
            BlockPos block = blocked(level, new BlockPos(to.x(), y, to.z()));
            if (block != null) return block;
        }
        return null;
    }

    private static BlockPos blocked(ClientLevel level, BlockPos pos) {
        return WorkBlocks.open(level, pos) || WorkBlocks.openDoor(level.getBlockState(pos)) ? null : pos;
    }

    private boolean straightAhead(ClientLevel level, Cell from) {
        if (index + 3 >= cells.size()) return false;
        Cell first = cells.get(index);
        int dx = first.x() - from.x(), dz = first.z() - from.z();
        Cell last = from;
        for (int i = index; i < index + 3; i++) {
            Cell cell = cells.get(i);
            if (cell.y() != from.y() || cell.x() - last.x() != dx || cell.z() - last.z() != dz || obstacle(level, last, cell) != null
                    || needsFloor(level, new BlockPos(cell.x(), cell.y() - 1, cell.z()))) return false;
            last = cell;
        }
        return true;
    }

    private static double off(LocalPlayer player, Cell cell) {
        return Math.hypot(cell.x() + .5 - player.getX(), cell.z() + .5 - player.getZ());
    }

    private void towards(LocalPlayer player, Cell cell) {
        Vec3 way = new Vec3(cell.x() + .5 - player.getX(), 0, cell.z() + .5 - player.getZ());
        double length = way.length();
        direction = length < STEER ? Vec3.ZERO : way.scale(1 / length);
    }

    /** Walks straight at a point nearby, without planning. */
    void drift(LocalPlayer player, Vec3 point) {
        Vec3 way = new Vec3(point.x - player.getX(), 0, point.z - player.getZ());
        direction = way.length() < STEER ? Vec3.ZERO : way.normalize();
    }

    static int filler(LocalPlayer player, Rules rules) {
        var items = player.getInventory().getNonEquipmentItems();
        int best = -1;
        double softest = Double.MAX_VALUE;
        for (int slot = 0; slot < items.size(); slot++) {
            ItemStack stack = items.get(slot);
            if (stack.isEmpty() || !(stack.getItem() instanceof BlockItem) || !BlockPlacement.placeable(stack) || !rules.filler(stack)) continue;
            // What is quick to take away again, and in the hotbar if there is a choice.
            BlockState state = ((BlockItem) stack.getItem()).getBlock().defaultBlockState();
            double hardness = state.getDestroySpeed(player.level(), BlockPos.ZERO) * (WorkBlocks.harvestable(player, state) ? 1 : 4) + (slot < 9 ? 0 : .1);
            if (hardness < softest) {
                softest = hardness;
                best = slot;
            }
        }
        return best;
    }

    /** The loaded world with the bot's rules, remembered for the length of one search. */
    private final class Land implements WorkPath.Terrain {
        private final ClientLevel level;
        private final LocalPlayer player;
        private final Rules rules;
        private final boolean canPlace;
        private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        private final Long2DoubleOpenHashMap clear = new Long2DoubleOpenHashMap();
        private final Long2DoubleOpenHashMap floor = new Long2DoubleOpenHashMap();

        Land(Minecraft client, Rules rules) {
            level = client.level;
            player = client.player;
            this.rules = rules;
            canPlace = filler(player, rules) >= 0;
            clear.defaultReturnValue(Double.NaN);
            floor.defaultReturnValue(Double.NaN);
        }

        @Override
        public double clear(int x, int y, int z) {
            long at = BlockPos.asLong(x, y, z);
            double known = clear.get(at);
            if (known == known) return known;
            double cost = look(cursor.set(x, y, z));
            clear.put(at, cost);
            return cost;
        }

        private double look(BlockPos pos) {
            if (!level.hasChunkAt(pos) || blocked.containsKey(pos)) return WorkPath.NO;
            BlockState state = level.getBlockState(pos);
            // Lava beside or above a cell flows into it sooner or later.
            if (WorkBlocks.harmful(state) || WorkBlocks.open(level, pos) && WorkBlocks.floods(level, pos, false)) return WorkPath.NO;
            if (state.isAir()) return 0;
            if (WorkBlocks.open(level, pos)) return WorkBlocks.water(state) ? 1.5 : 0;
            if (WorkBlocks.openDoor(state)) return 1;
            if (WorkBlocks.shutDoor(state)) return 8;
            if (hands.denied(pos) || !rules.mayDig(pos, state) || WorkBlocks.floods(level, pos, false)) return WorkPath.NO;
            double ticks = WorkBlocks.digTicks(player, level, pos) + 3;
            if (WorkBlocks.floods(level, pos, true)) ticks += 40;
            if (level.getBlockState(pos.above()).getBlock() instanceof FallingBlock) ticks += 20;
            return ticks > SLOWEST_DIG ? WorkPath.NO : ticks;
        }

        @Override
        public double floor(int x, int y, int z) {
            long at = BlockPos.asLong(x, y, z);
            double known = floor.get(at);
            if (known == known) return known;
            double top = level.hasChunkAt(cursor.set(x, y, z)) ? WorkBlocks.floor(level, cursor) : -1;
            floor.put(at, top);
            return top;
        }

        @Override
        public boolean water(int x, int y, int z) {
            return WorkBlocks.water(level.getBlockState(cursor.set(x, y, z)));
        }

        @Override
        public boolean ladder(int x, int y, int z) {
            return level.getBlockState(cursor.set(x, y, z)).is(BlockTags.CLIMBABLE);
        }

        @Override
        public boolean farmland(int x, int y, int z) {
            return level.getBlockState(cursor.set(x, y, z)).is(net.minecraft.world.level.block.Blocks.FARMLAND);
        }

        @Override
        public double place(int x, int y, int z) {
            if (!canPlace || !level.hasChunkAt(cursor.set(x, y, z))) return WorkPath.NO;
            BlockState state = level.getBlockState(cursor);
            return state.canBeReplaced() && !WorkBlocks.lava(state) && rules.mayPlace(cursor) ? 8 : WorkPath.NO;
        }
    }
}
