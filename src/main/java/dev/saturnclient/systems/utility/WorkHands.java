package dev.saturnclient.systems.utility;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.utils.combat.AttackUtils;
import dev.saturnclient.utils.player.InventoryUtils;
import dev.saturnclient.utils.player.SlotSelection;
import dev.saturnclient.utils.rotation.MoveFix;
import dev.saturnclient.utils.rotation.Rotation;
import dev.saturnclient.utils.rotation.RotationMode;
import dev.saturnclient.utils.rotation.RotationRaycast;
import dev.saturnclient.utils.rotation.RotationUtils;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Predicate;

/**
 * What a utility bot does with its hands: one job at a time out of digging, clicking on a block, using an entity, hitting
 * and eating. The bot asks for a job every tick; the click itself happens with the next tick's input, after the server
 * knows where the player looks.
 */
final class WorkHands {
    private static final int PRIORITY = 7;
    private static final float DIG_TURN = 55;
    private static final float CLICK_TURN = 120;
    private static final float ON_TARGET = .6f;
    private static final double[] SPOTS = {0, .3, -.3};
    private static final int DENIED_AFTER = 3;
    private static final int REGROW_TICKS = 100;

    /** One right click on a block. {@code above} is the height the feet need first, for placing under oneself. */
    record Click(BlockHitResult hit, Rotation look, boolean sneak, double above, Predicate<BlockHitResult> check) {
        static Click on(Vec3 eyes, BlockHitResult hit, boolean sneak) {
            return new Click(hit, RotationUtils.lookAt(eyes, hit.getLocation()), sneak, Double.NEGATIVE_INFINITY, ignored -> true);
        }
    }

    private enum Job { NONE, DIG, CLICK, TALK, HIT, EAT, THROW }

    private final Map<BlockPos, int[]> broken = new HashMap<>();
    private Job job = Job.NONE;
    private Job lastJob = Job.NONE;
    private BlockPos digging;
    private Vec3 aim;
    private int digSince;
    private double digLimit;
    private Click click;
    private Entity entity;
    private boolean attackKey;
    private boolean useKey;
    private boolean clicked;
    private boolean went;
    private boolean camera = true;
    private int age;

    void reset(Minecraft client) {
        job = lastJob = Job.NONE;
        digging = null;
        aim = null;
        click = null;
        entity = null;
        broken.clear();
        letGo(client);
    }

    void camera(boolean camera) {
        this.camera = camera;
    }

    /** Called before the bot decides what to do in this tick. */
    void begin(Minecraft client) {
        age++;
        job = Job.NONE;
        went = clicked;
        clicked = false;
        if (digging != null && client.level.getBlockState(digging).isAir()) {
            broken.computeIfAbsent(digging, ignored -> new int[2])[1] = age;
            digging = null;
            aim = null;
        }
    }

    /** Called after the bot decided; gives the hotbar back when the hands are free. */
    void end(Minecraft client) {
        if (job != Job.DIG) digging = null;
        if (job == Job.NONE) letGo(client);
        lastJob = job;
    }

    boolean idle() {
        return job == Job.NONE;
    }

    private void letGo(Minecraft client) {
        attack(client, false);
        use(client, false);
        if (client.player != null && SlotSelection.owns(this, client.player.getInventory())) SlotSelection.complete(this, -1);
    }

    // ------------------------------------------------------------------ jobs

    /**
     * Digs a block. Returns false when it cannot be seen or reached from here, or no hotbar slot is free for the tool.
     * What stands in the way has to be dug first; see {@link #inTheWay}.
     */
    boolean dig(Minecraft client, BlockPos pos) {
        LocalPlayer player = client.player;
        BlockState state = client.level.getBlockState(pos);
        if (!pos.equals(digging) || aim == null || !seen(client, player.getEyePosition(), aim, pos)) {
            Vec3 spot = sight(client, player.getEyePosition(), pos, player.blockInteractionRange() - .1);
            if (spot == null) return false;
            aim = spot;
        }
        if (!pos.equals(digging)) {
            digging = pos.immutable();
            digSince = age;
            digLimit = WorkBlocks.digTicks(player, client.level, pos) * 2 + 60;
            int[] before = broken.get(pos);
            if (before != null && age - before[1] < REGROW_TICKS && !(state.getBlock() instanceof FallingBlock)) before[0]++;
        } else if (age - digSince > digLimit) {
            // Nothing happens: the server does not let us.
            broken.computeIfAbsent(digging, ignored -> new int[2])[0] = DENIED_AFTER;
        }
        int tool = WorkBlocks.bestTool(player, state);
        if (tool >= 0 && !hold(client, tool) || !claim(client)) return false;
        job = Job.DIG;
        look(RotationUtils.lookAt(player.getEyePosition(), aim), DIG_TURN);
        return true;
    }

    /** Blocks the server keeps putting back, such as in someone's claim. */
    boolean denied(BlockPos pos) {
        int[] before = broken.get(pos);
        return before != null && before[0] >= DENIED_AFTER;
    }

    /** Right-clicks a block with the item in this inventory slot, or with whatever is held for -1. */
    boolean click(Minecraft client, int slot, Click wanted) {
        if (slot >= 0 && !hold(client, slot) || !claim(client)) return false;
        job = Job.CLICK;
        click = wanted;
        look(wanted.look(), CLICK_TURN);
        return true;
    }

    /** Opens or uses a block by hand. */
    boolean use(Minecraft client, BlockPos pos) {
        Vec3 eyes = client.player.getEyePosition();
        Vec3 spot = sight(client, eyes, pos, client.player.blockInteractionRange() - .1);
        if (spot == null) return false;
        BlockHitResult hit = clip(client, eyes, spot);
        return click(client, -1, Click.on(eyes, hit, false));
    }

    boolean talk(Minecraft client, Entity other) {
        if (!claim(client)) return false;
        job = Job.TALK;
        entity = other;
        look(RotationUtils.lookAt(client.player.getEyePosition(), other.getBoundingBox().getCenter().add(0, other.getBbHeight() * .25, 0)), CLICK_TURN);
        return true;
    }

    boolean hit(Minecraft client, Entity other, int weapon) {
        if (weapon >= 0 && !hold(client, weapon) || !claim(client)) return false;
        job = Job.HIT;
        entity = other;
        look(RotationUtils.lookAt(client.player.getEyePosition(), AttackUtils.aimPoint(other, client.player.getEyePosition(), false, .2)), CLICK_TURN);
        return true;
    }

    /** Eats or drinks from this inventory slot for as long as it is asked for. */
    boolean eat(Minecraft client, int slot) {
        if (!hold(client, slot)) return false;
        job = Job.EAT;
        return true;
    }

    /** Uses the item in this inventory slot straight down, for throwing bottles at one's own feet. */
    boolean throwDown(Minecraft client, int slot) {
        if (!hold(client, slot)) return false;
        job = Job.THROW;
        look(new Rotation(client.player.getYRot(), 90), CLICK_TURN);
        return true;
    }

    void look(Rotation rotation, float speed) {
        SaturnClient.ROTATIONS.request(rotation, speed, PRIORITY, camera ? RotationMode.CHANGE_LOOK : RotationMode.SILENT,
                camera ? MoveFix.OFF : MoveFix.SILENT);
    }

    boolean sneaks() {
        return job == Job.CLICK && click.sneak();
    }

    /** True in the tick after a click went out. */
    boolean clicked() {
        return went;
    }

    // ------------------------------------------------------------------ input

    void tickInput(Minecraft client) {
        LocalPlayer player = client.player;
        attack(client, job == Job.DIG && digging != null && client.hitResult instanceof BlockHitResult hit
                && hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(digging) && SlotSelection.owns(this, player.getInventory()));
        if (job == Job.EAT) {
            use(client, true);
            if (!player.isUsingItem()) client.gameMode.useItem(player, InteractionHand.MAIN_HAND);
            return;
        }
        use(client, false);
        if (clicked || !SlotSelection.owns(this, player.getInventory())) return;
        Rotation sent = SaturnClient.ROTATIONS.serverRotation();
        if (sent == null) return;
        if (job == Job.CLICK) {
            if (player.isShiftKeyDown() != click.sneak() || player.getY() < click.above() || off(sent, click.look())) return;
            BlockHitResult hit = RotationRaycast.blocks(sent, player.blockInteractionRange(), ClipContext.Fluid.NONE);
            if (hit == null || hit.getType() != HitResult.Type.BLOCK || !hit.getBlockPos().equals(click.hit().getBlockPos())
                    || hit.getDirection() != click.hit().getDirection() || !click.check().test(hit)) return;
            var animation = player.getMainHandItem().getInteractAnimation();
            clicked = true;
            if (client.gameMode.useItemOn(player, InteractionHand.MAIN_HAND, hit) instanceof InteractionResult.Success success
                    && success.swingSource() == InteractionResult.SwingSource.PREDICTED) {
                player.swing(InteractionHand.MAIN_HAND, animation, false);
            }
        } else if (job == Job.THROW) {
            if (sent.pitch() < 85 || age % 3 != 0) return;
            clicked = true;
            client.gameMode.useItem(player, InteractionHand.MAIN_HAND);
        } else if (job == Job.TALK) {
            var hit = RotationRaycast.entities(sent, player.entityInteractionRange(), other -> other == entity);
            if (hit == null) return;
            clicked = true;
            client.gameMode.interact(player, entity, new EntityHitResult(entity, hit.getLocation()), InteractionHand.MAIN_HAND);
        } else if (job == Job.HIT && entity.isAlive() && AttackUtils.fullStrength(player)) {
            var hit = RotationRaycast.entities(sent, player.entityInteractionRange(), other -> other == entity);
            if (hit == null) return;
            clicked = true;
            AttackUtils.attack(client, entity);
        }
    }

    private static boolean off(Rotation sent, Rotation wanted) {
        return Math.abs(sent.pitch() - wanted.pitch()) > ON_TARGET || Math.abs(wanted.pitch()) < 85
                && Math.abs(RotationUtils.yawDifference(sent.yaw(), wanted.yaw())) > ON_TARGET;
    }

    private void attack(Minecraft client, boolean down) {
        // The game breaks blocks only while the attack key is held.
        if (down || attackKey) client.options.keyAttack.setDown(down);
        attackKey = down;
    }

    private void use(Minecraft client, boolean down) {
        if (down || useKey) client.options.keyUse.setDown(down);
        useKey = down;
    }

    // ------------------------------------------------------------------ items

    private boolean claim(Minecraft client) {
        return SlotSelection.begin(this, client.player.getInventory());
    }

    /** Takes an item from anywhere in the inventory into the hand. */
    private boolean hold(Minecraft client, int slot) {
        Inventory inventory = client.player.getInventory();
        if (!claim(client)) return false;
        if (!Inventory.isHotbarSlot(slot)) {
            int free = spare(inventory);
            if (!client.player.inventoryMenu.getCarried().isEmpty() || !InventoryUtils.swapPlayerInventoryItem(client, slot, free)) return false;
            slot = free;
        }
        if (inventory.getSelectedSlot() != slot) {
            SlotSelection.select(this, inventory, slot);
            SlotSelection.syncCarriedItem(client);
        }
        return true;
    }

    /** The hotbar slot whose item is missed the least. */
    private static int spare(Inventory inventory) {
        int best = 8;
        int bestWorth = Integer.MAX_VALUE;
        for (int slot = 0; slot < Inventory.getSelectionSize(); slot++) {
            ItemStack stack = inventory.getItem(slot);
            int worth = stack.isEmpty() ? 0 : WorkBlocks.junk(stack) ? 1 : stack.isDamageableItem() ? 5
                    : stack.has(DataComponents.FOOD) ? 4 : stack.getItem() instanceof BlockItem ? 2 : 3;
            if (worth < bestWorth) {
                bestWorth = worth;
                best = slot;
            }
        }
        return best;
    }

    // ------------------------------------------------------------------ sight

    /** A point of the block that is visible from {@code eyes}, or null. */
    static Vec3 sight(Minecraft client, Vec3 eyes, BlockPos pos, double reach) {
        var shape = client.level.getBlockState(pos).getShape(client.level, pos);
        if (shape.isEmpty()) return null;
        AABB box = shape.bounds().move(pos);
        if (RotationUtils.nearestPoint(eyes, box).distanceTo(eyes) > reach) return null;
        Vec3 center = box.getCenter();
        if (inReach(eyes, center, reach + .5) && seen(client, eyes, center, pos)) return clip(client, eyes, center).getLocation();
        for (Direction side : Direction.values()) {
            // Only sides that face the eyes can be seen.
            Vec3 face = center.add(side.getStepX() * box.getXsize() / 2, side.getStepY() * box.getYsize() / 2, side.getStepZ() * box.getZsize() / 2);
            if (eyes.subtract(face).dot(Vec3.atLowerCornerOf(side.getUnitVec3i())) <= 0) continue;
            for (double first : SPOTS) {
                for (double second : SPOTS) {
                    Vec3 spot = face.add(offset(side.getAxis(), first * box.getXsize(), second * box.getYsize(), second * box.getZsize(), first * box.getZsize()));
                    if (inReach(eyes, spot, reach) && seen(client, eyes, spot, pos)) return spot;
                }
            }
        }
        return null;
    }

    private static Vec3 offset(Direction.Axis axis, double x, double y, double z, double zForX) {
        return switch (axis) {
            case X -> new Vec3(0, y, zForX);
            case Y -> new Vec3(x, 0, z);
            case Z -> new Vec3(x, y, 0);
        };
    }

    private static boolean inReach(Vec3 eyes, Vec3 spot, double reach) {
        return eyes.distanceToSqr(spot) <= reach * reach;
    }

    private static boolean seen(Minecraft client, Vec3 eyes, Vec3 spot, BlockPos pos) {
        BlockHitResult hit = clip(client, eyes, spot);
        return hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(pos);
    }

    /** First block between the eyes and the middle of {@code pos}, or null when nothing blocks the view. */
    static BlockPos inTheWay(Minecraft client, Vec3 eyes, BlockPos pos) {
        BlockHitResult hit = clip(client, eyes, Vec3.atCenterOf(pos));
        return hit.getType() == HitResult.Type.BLOCK && !hit.getBlockPos().equals(pos) ? hit.getBlockPos() : null;
    }

    /** Looks a little past the point, so a spot right on a face still hits it. */
    static BlockHitResult clip(Minecraft client, Vec3 eyes, Vec3 spot) {
        Vec3 past = spot.add(spot.subtract(eyes).normalize().scale(.05));
        return client.level.clip(new ClipContext(eyes, past, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, client.player));
    }
}
