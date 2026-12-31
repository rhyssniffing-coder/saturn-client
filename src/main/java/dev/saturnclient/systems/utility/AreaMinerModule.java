package dev.saturnclient.systems.utility;

import dev.saturnclient.settings.ActionSetting;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.systems.utility.WorkWalker.Going;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Digs out a box between two corners, layer by layer, and picks up what it drops. */
public final class AreaMinerModule extends WorkBotModule {
    private static final String STORE = "area";
    private static final int ITEM_TICKS = 30;
    private static final int LARGEST = 4_000_000;

    private enum Stage { FIRST, SECOND, READY, DIG }

    private final IntSetting deeper = addSetting(new IntSetting("Extra depth", 0, 0, 64));
    private final BooleanSetting collect = addSetting(new BooleanSetting("Collect drops", true));
    private Stage stage = Stage.FIRST;
    private boolean pickNew;
    private BlockPos first;
    private BlockPos second;
    private Excavator digging;
    private int total;
    private boolean sweeping;
    private int item = -1;
    private int itemSince;
    private double itemAway;
    private final Set<Integer> ignored = new HashSet<>();

    public AreaMinerModule() {
        super("Area Miner", "Mines out an area you pick. Click two corners and it digs layer by layer, picks up what it dropped and eats on its own.");
        addSetting(new ActionSetting("Pick a new area", this::pick));
        addShared();
    }

    private void pick() {
        closeMenu();
        if (isEnabled()) setEnabled(false);
        pickNew = true;
        setEnabled(true);
    }

    @Override
    public Item tool() {
        return Items.DIAMOND_PICKAXE;
    }

    @Override
    public Item offhand() {
        return Items.TORCH;
    }

    @Override
    protected void started(Minecraft client) {
        digging = null;
        sweeping = false;
        int[] saved = pickNew ? null : WorkStore.place(STORE, 6);
        pickNew = false;
        if (saved == null) {
            first = second = null;
            stage = Stage.FIRST;
            return;
        }
        first = new BlockPos(saved[0], saved[1], saved[2]);
        second = new BlockPos(saved[3], saved[4], saved[5]);
        total = blocks();
        stage = total == 0 ? Stage.FIRST : Stage.READY;
    }

    @Override
    protected boolean choosing() {
        return stage != Stage.DIG;
    }

    @Override
    protected void chose(Minecraft client, BlockHitResult hit) {
        if (stage == Stage.READY) {
            stage = Stage.DIG;
            digging = new Excavator(this, min(), max(), (pos, state) -> true, new WorkWalker.Rules() {
                @Override
                public boolean mayDig(BlockPos pos, BlockState state) {
                    return false;
                }

                @Override
                public boolean mayPlace(BlockPos pos) {
                    return true;
                }
            });
            return;
        }
        BlockPos corner = corner(hit);
        if (corner == null) {
            hint("Point at a block");
            return;
        }
        if (stage == Stage.FIRST) {
            first = corner;
            stage = Stage.SECOND;
            return;
        }
        second = corner;
        BlockPos min = min(), max = max();
        if ((long) (max.getX() - min.getX() + 1) * (max.getY() - min.getY() + 1) * (max.getZ() - min.getZ() + 1) > LARGEST) {
            tell("that area is too large, pick a smaller one.", false);
            stage = Stage.FIRST;
            return;
        }
        WorkStore.place(STORE, first.getX(), first.getY(), first.getZ(), second.getX(), second.getY(), second.getZ());
        total = blocks();
        stage = Stage.READY;
    }

    @Override
    protected void leftClick(Minecraft client) {
        stage = Stage.FIRST;
        first = second = null;
    }

    /** Sneaking picks the air in front of a block, for corners that are not on the ground. */
    private BlockPos corner(BlockHitResult hit) {
        return hit == null ? null : player.isShiftKeyDown() ? hit.getBlockPos().relative(hit.getDirection()) : hit.getBlockPos();
    }

    private BlockPos min() {
        return new BlockPos(Math.min(first.getX(), second.getX()), Math.max(level.getMinY(), Math.min(first.getY(), second.getY()) - deeper.get()),
                Math.min(first.getZ(), second.getZ()));
    }

    private BlockPos max() {
        return new BlockPos(Math.max(first.getX(), second.getX()), Math.max(first.getY(), second.getY()), Math.max(first.getZ(), second.getZ()));
    }

    private int blocks() {
        int count = 0;
        for (BlockPos pos : BlockPos.betweenClosed(min(), max())) {
            BlockState state = level.getBlockState(pos);
            if (!state.isAir() && !state.liquid() && state.getDestroySpeed(level, pos) >= 0) count++;
        }
        return count;
    }

    private String size() {
        BlockPos min = min(), max = max();
        return max.getX() - min.getX() + 1 + " x " + (max.getZ() - min.getZ() + 1) + " and " + (max.getY() - min.getY() + 1) + " deep";
    }

    @Override
    protected void work(Minecraft client) {
        switch (stage) {
            case FIRST -> {
                hint("Right-click the first corner (sneak for the block in front)");
                say("Pick the first corner", "right-click a block");
            }
            case SECOND -> {
                hint("Right-click the opposite corner");
                say("Pick the opposite corner", "right-click a block");
            }
            case READY -> {
                if (age % 20 == 1) total = blocks();
                hint("Right-click to start, left-click to pick again (" + size() + ")");
                say("Ready", size() + ", " + amount(total, "blocks"));
            }
            case DIG -> dig(client);
        }
    }

    private void dig(Minecraft client) {
        if (sweeping) {
            if (sweep(client)) return;
            sweeping = false;
        }
        switch (digging.tick(client)) {
            case WORKING -> {
                if (!hands.idle() || walker.direction() != Vec3.ZERO) {
                    say("Mining layer " + (max().getY() - digging.layer() + 1) + " of " + (max().getY() - min().getY() + 1), amount(Math.min(total, digging.dug()), "of " + amount(total, "blocks")));
                }
            }
            case LAYER_DONE -> {
                sweeping = collect.get() && !player.getAbilities().instabuild;
                ignored.clear();
                item = -1;
            }
            case NO_TOOL -> finish("stopped because no tool that can mine "
                    + level.getBlockState(digging.target()).getBlock().getName().getString() + " is left. It puts tools away before they break.", false);
            case DONE -> {
                WorkStore.place(STORE);
                finish("done, " + amount(digging.dug(), "blocks") + " mined." + (digging.left() == 0 ? "" : " " + amount(digging.left(), "blocks") + " stayed because of lava or protection."), true);
            }
        }
    }

    /** Walks to dropped items in and around the area. Returns false when there is nothing left to pick up. */
    private boolean sweep(Minecraft client) {
        AABB around = AABB.encapsulatingFullBlocks(min(), max()).inflate(2.5, 1.5, 2.5);
        Entity target = item < 0 ? null : level.getEntity(item);
        if (!(target instanceof ItemEntity) || !target.isAlive() || ignored.contains(item)) {
            target = null;
            double best = Double.MAX_VALUE;
            for (ItemEntity drop : level.getEntitiesOfClass(ItemEntity.class, around)) {
                if (ignored.contains(drop.getId()) || !fits(drop.getItem()) || WorkBlocks.harmful(level.getBlockState(drop.blockPosition()))) continue;
                double distance = drop.distanceToSqr(player);
                if (distance < best) {
                    best = distance;
                    target = drop;
                }
            }
            if (target == null) return false;
            item = target.getId();
            itemSince = age;
            itemAway = Double.MAX_VALUE;
        }
        double away = target.distanceToSqr(player);
        if (away < itemAway - .2) {
            itemAway = away;
            itemSince = age;
        }
        say("Picking up leftovers", ((ItemEntity) target).getItem().getHoverName().getString());
        Vec3 spot = target.position();
        Going going = walker.go(client, "item" + item, at(spot, 1), digging.rules());
        if (going == Going.ARRIVED) walker.drift(player, spot);
        if (going == Going.STUCK || age - itemSince > ITEM_TICKS) ignored.add(item);
        return true;
    }

    @Override
    protected void overlay(WorkRenderer renderer) {
        if (active() != this || first == null) return;
        if (second == null || stage == Stage.SECOND) {
            BlockPos other = corner(pointed(Minecraft.getInstance()));
            renderer.box(AABB.encapsulatingFullBlocks(first, other == null ? first : other), 0xFFFFFFFF, 0x20FFFFFF);
            return;
        }
        renderer.box(AABB.encapsulatingFullBlocks(min(), max()), WorkRenderer.accent(), stage == Stage.READY ? WorkRenderer.accent() & 0x30FFFFFF : 0);
        if (digging != null && digging.target() != null) renderer.block(digging.target(), 0xFFFFFFFF);
    }

    @Override
    public List<String> status() {
        if (active() == this) return super.status();
        return List.of("Turn it on, then click two corners");
    }
}
