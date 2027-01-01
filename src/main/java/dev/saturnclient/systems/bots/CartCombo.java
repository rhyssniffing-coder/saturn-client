package dev.saturnclient.systems.bots;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.utils.combat.AnchorDamage;
import dev.saturnclient.utils.player.InventoryUtils;
import dev.saturnclient.utils.player.SlotSelection;
import dev.saturnclient.utils.projectile.BlockCollisions;
import dev.saturnclient.utils.projectile.HeadYaw;
import dev.saturnclient.utils.projectile.ShotBlockers;
import dev.saturnclient.utils.projectile.WeaponShot;
import dev.saturnclient.utils.rotation.MoveFix;
import dev.saturnclient.utils.rotation.Rotation;
import dev.saturnclient.utils.rotation.RotationRaycast;
import dev.saturnclient.utils.rotation.RotationUtils;
import dev.saturnclient.utils.world.BlockPlacement;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.minecart.MinecartTNT;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.BaseRailBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.function.DoublePredicate;

/**
 * The two cart combos, one hotbar step at a time. Insta cart: rail, lob a flaming arrow at it, and put the cart down
 * while the arrow is still in the air. Crossbow cart: rail, cart, fire in front of it, and a bolt through the fire.
 */
final class CartCombo {
    private static final int PRIORITY = 8;
    private static final float TURN_SPEED = 180;
    private static final int STEP_TICKS = 8;
    private static final int DRAW_TICKS = 32;
    /** How long a bolt waits for a clear way to the cart. */
    private static final int BOLT_TICKS = 30;
    private static final int MIN_DRAW = 4;
    private static final int MAX_DRAW = 14;
    /** Switching to the cart, turning to the rail and clicking takes 2 ticks after the shot; the rest is reserve. */
    private static final int CART_LEAD = 5;
    /** A shield blocks from 5 ticks after it was raised, so with one the arrow has to stay up longer. */
    private static final int SHIELD_LEAD = 10;
    private static final int BRACE_TICKS = 14;
    /** Longer is surer, but then the enemy has walked into the way. */
    private static final int HEAD_TICKS = 3;
    private static final double BOW_POWER = 3;
    private static final double REACH_MARGIN = 0.2;
    private static final double LEAD_TICKS = 5;
    private static final double SAFE_DISTANCE = 3.7;
    /** Between these two the blast is weaker and the rail can still be clicked. */
    private static final double NEAR = 3.3;
    private static final double ROOM = 3.7;
    private static final double CLEAR = 6;
    private static final double BLAST_REACH = 3.2;
    /** Knocked back further than this, walking up again takes longer than starting over. */
    private static final double LOST_REACH = 1;
    private static final double TOO_CLOSE = 1.7;
    private static final float SHIELD_FROM = 4;
    private static final float SHIELD_WORTH = 1;
    private static final float SPARE_HEALTH = 3;
    /** How fast a lobbed arrow usually comes down. */
    private static final double LOB_SPEED = 1.5;
    private static final double AVERAGE = 0.5;
    private static final double NEARLY_WORST = 0.9;
    /** A bolt waits this long for the bot to get out of a blast that costs it as much as the enemy. */
    private static final int STEP_BACK_TICKS = 10;
    private static final float CHEAP_BLAST = 5;
    private static final float GOOD_TRADE = 0.6f;
    private static final int CHECKED_SPOTS = 6;
    private static final double PATH_STEP = 0.25;

    private enum Step { RAIL, SHIELD, CART, FIRE, BOLT, DRAW, CART_UNDER_ARROW, BRACE, DONE }

    private final Deque<Step> steps = new ArrayDeque<>();
    private final HeadYaw head = new HeadYaw(HEAD_TICKS);
    private Player enemy;
    private BlockPos rail;
    private BlockPos fire;
    private BlockPlacement.Target shield;
    private CartShot.Lob lob;
    private Rotation aim;
    private boolean silent;
    private boolean drawing;
    private int age;
    private int originalSlot = -1;
    private int selectedSlot = -1;

    boolean busy() {
        return !steps.isEmpty();
    }

    /** What the current step is for, for the thoughts display. */
    String status() {
        return switch (steps.isEmpty() ? Step.DONE : steps.peek()) {
            case RAIL -> "putting a rail next to them";
            case SHIELD -> "blocking the own blast";
            case CART -> "putting the cart on the rail";
            case FIRE -> "lighting a fire in front of the cart";
            case BOLT -> "shooting through the fire";
            case DRAW -> "lobbing a flaming arrow at the rail";
            case CART_UNDER_ARROW -> "putting the cart under the arrow";
            case BRACE -> "raising the shield against the own blast";
            case DONE -> "switching back";
        };
    }

    /**
     * How to move while the hands are busy, towards the cart (1), away from it (-1) or not at all (0): out of the
     * blast, yet never so far that the rail or the cart can no longer be placed.
     */
    int footwork(LocalPlayer player) {
        if (steps.isEmpty()) return 0;
        double distance = center().subtract(player.position()).horizontalDistance();
        return placing() && distance > ROOM ? 1 : distance < (placing() ? NEAR : CLEAR) ? -1 : 0;
    }

    Vec3 center() {
        return Vec3.atBottomCenterOf(rail);
    }

    /** Looks for a spot next to the target and starts. {@code bolt} picks the crossbow, otherwise the flame bow. */
    boolean begin(Minecraft client, Player target, boolean bolt, boolean blockBlast, boolean silent) {
        var player = client.player;
        if (busy() || SlotSelection.isOwned() || player.isUsingItem() || player.isHandsBusy()) return false;
        this.silent = silent;
        enemy = target;
        if (planWaiting(client, target)) return start(client);
        int tried = 0;
        for (BlockPos spot : spots(client, target)) {
            if (++tried > CHECKED_SPOTS) return false;
            if (!(bolt ? planBolt(client, spot) : planLob(client, spot, blockBlast))) continue;
            return start(client);
        }
        return false;
    }

    private boolean start(Minecraft client) {
        var inventory = client.player.getInventory();
        if (!SlotSelection.begin(this, inventory)) {
            steps.clear();
            return false;
        }
        originalSlot = inventory.getSelectedSlot();
        head.clear();
        enter(client);
        return busy();
    }

    /** A cart that an earlier arrow missed is still there: with the enemy next to it, only the arrow is needed. */
    private boolean planWaiting(Minecraft client, Player target) {
        if (InventoryUtils.findHotbar(client.player.getInventory(), stack -> CartBotModule.flameBow(client, stack)) < 0) return false;
        for (MinecartTNT cart : client.level.getEntitiesOfClass(MinecartTNT.class, target.getBoundingBox().inflate(BLAST_REACH), MinecartTNT::isAlive)) {
            BlockPos spot = cart.blockPosition();
            if (!worth(spot, 0) || !survives(client, spot, null)) continue;
            var shot = lob(client, spot, null, MIN_DRAW, MAX_DRAW, 0);
            if (shot == null) continue;
            plan(client, spot);
            steps.clear();
            lob = shot;
            steps.add(Step.DRAW);
            return true;
        }
        return false;
    }

    /** Whether the enemy will be close enough to the cart in that many ticks for the blast to do real damage. */
    private boolean worth(BlockPos spot, int ticks) {
        Vec3 there = enemy.position().add(WeaponShot.motion(enemy).multiply(ticks, 0, ticks));
        return there.distanceTo(Vec3.atBottomCenterOf(spot)) <= BLAST_REACH;
    }

    /** Whether something still has to be placed, which takes being close enough. */
    private boolean placing() {
        return steps.stream().anyMatch(step -> step != Step.DRAW && step != Step.BOLT && step != Step.BRACE && step != Step.DONE);
    }

    private boolean planBolt(Minecraft client, BlockPos spot) {
        if (!survives(client, spot, null, CartShot.CROSSBOW_SPEED, AVERAGE)) return false;
        BlockPos flame = fireSpot(client, spot);
        if (flame == null) return false;
        plan(client, spot);
        fire = flame;
        if (!cartOn(client, spot)) steps.add(Step.CART);
        steps.add(Step.FIRE);
        steps.add(Step.BOLT);
        return true;
    }

    private boolean planLob(Minecraft client, BlockPos spot, boolean blockBlast) {
        boolean waiting = cartOn(client, spot);
        if (blockBlast && !waiting && holdsShield(client)) {
            var braced = lob(client, spot, null, MIN_DRAW, MAX_DRAW, SHIELD_LEAD);
            if (braced != null) {
                plan(client, spot);
                lob = braced;
                steps.addAll(List.of(Step.DRAW, Step.CART_UNDER_ARROW, Step.BRACE));
                return true;
            }
        }
        var block = blockBlast ? shield(client, spot) : null;
        if (!survives(client, spot, block == null ? null : block.position())) return false;
        var shot = lob(client, spot, block, MIN_DRAW, MAX_DRAW, waiting ? 0 : CART_LEAD);
        if (shot == null && block != null && survives(client, spot, null)) {
            block = null;
            shot = lob(client, spot, null, MIN_DRAW, MAX_DRAW, waiting ? 0 : CART_LEAD);
        }
        if (shot == null) return false;
        plan(client, spot);
        shield = block;
        lob = shot;
        if (block != null) steps.add(Step.SHIELD);
        steps.add(Step.DRAW);
        if (!waiting) steps.add(Step.CART_UNDER_ARROW);
        return true;
    }

    private static boolean holdsShield(Minecraft client) {
        return BotItemUse.find(client, stack -> stack.is(Items.SHIELD)) >= 0;
    }

    private void plan(Minecraft client, BlockPos spot) {
        steps.clear();
        rail = spot;
        fire = null;
        shield = null;
        lob = null;
        if (!(client.level.getBlockState(spot).getBlock() instanceof BaseRailBlock)) steps.add(Step.RAIL);
    }

    /** Free ground around where the target will be, close to them and not too close to the bot. */
    private static List<BlockPos> spots(Minecraft client, Player target) {
        var player = client.player;
        var level = client.level;
        Vec3 eyes = player.getEyePosition();
        double reach = player.blockInteractionRange() - REACH_MARGIN;
        Vec3 enemy = target.position().add(WeaponShot.motion(target).multiply(LEAD_TICKS, 0, LEAD_TICKS));
        BlockPos feet = BlockPos.containing(enemy.x, enemy.y + 0.1, enemy.z);
        List<BlockPos> spots = new ArrayList<>();
        for (BlockPos cell : BlockPos.betweenClosed(feet.offset(-1, -1, -1), feet.offset(1, 1, 1))) {
            var state = level.getBlockState(cell);
            boolean railed = state.getBlock() instanceof BaseRailBlock;
            if (!railed && (!state.canBeReplaced() || !level.getFluidState(cell).isEmpty()
                    || !level.getBlockState(cell.below()).isFaceSturdy(level, cell.below(), Direction.UP))) continue;
            Vec3 floor = Vec3.atBottomCenterOf(cell);
            if (eyes.distanceTo(floor) > reach || floor.subtract(player.position()).horizontalDistance() < TOO_CLOSE) continue;
            var seen = RotationRaycast.blocks(RotationUtils.lookAt(eyes, floor), reach + REACH_MARGIN, ClipContext.Fluid.NONE);
            if (seen == null || !seen.getBlockPos().equals(railed ? cell : cell.below())) continue;
            spots.add(cell.immutable());
        }
        spots.sort(Comparator.comparingDouble(spot -> {
            Vec3 center = Vec3.atBottomCenterOf(spot);
            return center.distanceTo(enemy) + 1.2 * Math.max(0, SAFE_DISTANCE - center.distanceTo(player.position()));
        }));
        return spots;
    }

    /** Whether the blast is worth what it does to the bot where it stands now, and not its own death. */
    private boolean affordable(Minecraft client) {
        if (!survives(client, rail, null, CartShot.CROSSBOW_SPEED, NEARLY_WORST)) return false;
        float own = ownDamage(client, rail, null, CartShot.CROSSBOW_SPEED, AVERAGE);
        return own <= CHEAP_BLAST || age > STEP_BACK_TICKS
                || own < GOOD_TRADE * AnchorDamage.cartHealthDamage(client, enemy, CartShot.cart(rail).getBottomCenter(), null, Shapes.block(),
                CartShot.CROSSBOW_SPEED, AVERAGE);
    }

    private static float ownDamage(Minecraft client, BlockPos spot, BlockPos block, double arrowSpeed, double luck) {
        return AnchorDamage.cartHealthDamage(client, client.player, CartShot.cart(spot).getBottomCenter(), block, Shapes.block(), arrowSpeed, luck);
    }

    /** For the lobbed arrow, which arrives slowly. */
    private static boolean survives(Minecraft client, BlockPos spot, BlockPos block) {
        return survives(client, spot, block, LOB_SPEED, NEARLY_WORST);
    }

    private static boolean survives(Minecraft client, BlockPos spot, BlockPos block, double arrowSpeed, double luck) {
        var player = client.player;
        return player.getOffhandItem().is(Items.TOTEM_OF_UNDYING)
                || ownDamage(client, spot, block, arrowSpeed, luck) + SPARE_HEALTH < player.getHealth() + player.getAbsorptionAmount();
    }

    /** The block next to the cart that keeps the most of the blast off the bot, or null when none helps enough. */
    private static BlockPlacement.Target shield(Minecraft client, BlockPos spot) {
        Item item = shieldItem(client);
        float open = ownDamage(client, spot, null, LOB_SPEED, AVERAGE);
        if (item == null || open < SHIELD_FROM) return null;
        BlockPlacement.Target best = null;
        float bestDamage = open - SHIELD_WORTH;
        for (Direction side : Direction.Plane.HORIZONTAL) {
            BlockPos cell = spot.relative(side);
            if (!client.level.getBlockState(cell).canBeReplaced() || !client.level.getEntities(null, new AABB(cell)).isEmpty()) continue;
            float damage = ownDamage(client, spot, cell, LOB_SPEED, AVERAGE);
            if (damage >= bestDamage) continue;
            var found = BlockPlacement.find(client, cell, item, client.player.getEyePosition(), false);
            if (found == null || !seesRail(client, spot, cell)) continue;
            best = found;
            bestDamage = damage;
        }
        return best;
    }

    /** The cart still has to be placed over the block. */
    private static boolean seesRail(Minecraft client, BlockPos spot, BlockPos block) {
        return new AABB(block).clip(client.player.getEyePosition(), railPoint(spot)).isEmpty();
    }

    private static Item shieldItem(Minecraft client) {
        var inventory = client.player.getInventory();
        for (Item item : List.of(Items.OBSIDIAN, Items.CRYING_OBSIDIAN)) {
            if (InventoryUtils.findHotbar(inventory, item) >= 0) return item;
        }
        int slot = InventoryUtils.findHotbar(inventory, stack -> BlockPlacement.placeable(stack) && !stack.is(Items.TNT));
        return slot < 0 ? null : inventory.getItem(slot).getItem();
    }

    /** The free block closest to the cart that the bolt goes through on its way down. */
    private static BlockPos fireSpot(Minecraft client, BlockPos spot) {
        var player = client.player;
        var level = client.level;
        Vec3 center = Vec3.atBottomCenterOf(spot);
        Vec3 back = BotNavigator.flat(player.position().subtract(center));
        double distance = player.position().subtract(center).horizontalDistance();
        BlockPos last = spot;
        for (double step = 0.5; step < distance; step += PATH_STEP) {
            Vec3 point = center.add(back.scale(step));
            BlockPos cell = BlockPos.containing(point.x, spot.getY() + 0.1, point.z);
            if (cell.equals(last)) continue;
            last = cell;
            if (!level.getBlockState(cell).isAir() || !level.getBlockState(cell.below()).isFaceSturdy(level, cell.below(), Direction.UP)
                    || new AABB(cell).intersects(player.getBoundingBox().inflate(0.2))) continue;
            if (bolt(client, spot, cell) != null) return cell;
        }
        return null;
    }

    private static Rotation bolt(Minecraft client, BlockPos spot, BlockPos fire) {
        return CartShot.bolt(start(client.player), cartBox(client, spot), new AABB(fire), ShotBlockers.around(client.level, client.player),
                new BlockCollisions(client.level, client.player));
    }

    /** Where the cart is now, because people push it, or where it will be once it is placed. */
    private static AABB cartBox(Minecraft client, BlockPos spot) {
        var cart = ShotBlockers.cart(client.level, Vec3.atBottomCenterOf(spot));
        return cart == null ? CartShot.cart(spot) : cart.getBoundingBox();
    }

    /** Whether a bolt at the angle it would go out with now hits the cart. Without a cart it would only hit the enemy. */
    private boolean hitsCart(Minecraft client) {
        var player = client.player;
        if (ShotBlockers.cart(client.level, Vec3.atBottomCenterOf(rail)) == null) return false;
        float pitch = SaturnClient.ROTATIONS.packetPitch(player.getXRot());
        AABB cart = cartBox(client, rail);
        var people = ShotBlockers.around(client.level, player);
        var world = new BlockCollisions(client.level, player);
        DoublePredicate hits = yaw -> CartShot.bolts(start(player), (float) yaw, pitch, cart, new AABB(fire), people, world);
        return hits.test(SaturnClient.ROTATIONS.packetYaw(player.getYRot())) && head.all(hits);
    }

    private static CartShot.Lob lob(Minecraft client, BlockPos spot, BlockPlacement.Target block, int minDraw, int maxDraw, int minFlight) {
        return CartShot.lob(start(client.player), new WeaponShot(0, 0, true).inherited(client.player), CartShot.cart(spot),
                block == null ? null : new AABB(block.position()), minDraw, maxDraw, minFlight,
                draw -> BowItem.getPowerForTime(draw) * BOW_POWER, new BlockCollisions(client.level, client.player));
    }

    private static Vec3 start(LocalPlayer player) {
        return player.getEyePosition().add(0, -WeaponShot.SPAWN_OFFSET, 0);
    }

    private static boolean cartOn(Minecraft client, BlockPos spot) {
        return !client.level.getEntitiesOfClass(MinecartTNT.class, new AABB(spot), MinecartTNT::isAlive).isEmpty();
    }

    private static Vec3 railPoint(BlockPos spot) {
        return Vec3.atBottomCenterOf(spot).add(0, 0.05, 0);
    }

    /** Takes the item of the next step into the hand and works out where to look. */
    private void enter(Minecraft client) {
        age = 0;
        Step step = steps.peek();
        if (step == null || step == Step.DONE) return;
        var inventory = client.player.getInventory();
        int slot = InventoryUtils.findHotbar(inventory, stack -> uses(client, step, stack));
        if (slot < 0) {
            finish(client);
            return;
        }
        if (slot != inventory.getSelectedSlot()) {
            SlotSelection.select(this, inventory, slot);
            SlotSelection.syncCarriedItem(client);
        }
        selectedSlot = slot;
        point(client);
    }

    private boolean uses(Minecraft client, Step step, ItemStack stack) {
        return switch (step) {
            case RAIL -> CartBotModule.rail(stack);
            case SHIELD -> stack.is(shield.item());
            case CART, CART_UNDER_ARROW -> stack.is(Items.TNT_MINECART);
            case FIRE -> stack.is(Items.FLINT_AND_STEEL);
            case BOLT -> CartBotModule.loaded(stack);
            case DRAW -> CartBotModule.flameBow(client, stack);
            case BRACE -> stack.is(Items.SHIELD);
            case DONE -> false;
        };
    }

    private void point(Minecraft client) {
        Vec3 eyes = client.player.getEyePosition();
        aim = switch (steps.peek()) {
            case RAIL -> RotationUtils.lookAt(eyes, Vec3.atBottomCenterOf(rail));
            case SHIELD -> RotationUtils.lookAt(eyes, shield.aim());
            case CART, CART_UNDER_ARROW, BRACE -> RotationUtils.lookAt(eyes, railPoint(rail));
            case FIRE -> RotationUtils.lookAt(eyes, Vec3.atBottomCenterOf(fire));
            case BOLT -> bolt(client, rail, fire);
            case DRAW -> lob.rotation();
            case DONE -> aim;
        };
    }

    /** Turns to the current step. Without silent aim the camera itself turns, so every placement can be seen. */
    void tick(Minecraft client) {
        if (!busy() || steps.peek() == Step.DONE) return;
        head.watch();
        if (steps.peek() == Step.DRAW) aimLob(client);
        else point(client);
        // With somebody in the way of the bolt it keeps looking at the cart until they step aside.
        if (aim == null && steps.peek() == Step.BOLT) aim = RotationUtils.lookAt(client.player.getEyePosition(), cartBox(client, rail).getCenter());
        if (aim == null) {
            finish(client);
            return;
        }
        if (silent) SaturnClient.ROTATIONS.requestExact(aim, PRIORITY, MoveFix.SILENT);
        else SaturnClient.ROTATIONS.request(aim, TURN_SPEED, PRIORITY);
    }

    /** Knockback moves the bot while it draws, so the shot is worked out again for the draw it will really have. */
    private void aimLob(Minecraft client) {
        int drawn = drawing ? client.player.getTicksUsingItem() : 0;
        // An aim set now is the one the server has when the bow is drawn one tick further.
        int draw = Math.max(lob.draw(), drawn + 1);
        int least = leastFlight();
        var next = lob(client, rail, shield, draw, draw, least);
        if (next == null) next = lob(client, rail, shield, draw, draw + 4, least);
        if (next != null) lob = next;
        aim = lob.rotation();
    }

    void tickInput(Minecraft client) {
        if (!busy()) return;
        var player = client.player;
        var inventory = player.getInventory();
        if (steps.peek() == Step.DONE || ++age > limit(steps.peek())
                || !SlotSelection.owns(this, inventory) || inventory.getSelectedSlot() != selectedSlot
                || !uses(client, steps.peek(), player.getMainHandItem())
                || placing() && player.getEyePosition().distanceTo(railPoint(rail)) > player.blockInteractionRange() + LOST_REACH
                || placesCart(steps.peek()) && !worth(rail, CART_LEAD)) {
            finish(client);
            return;
        }
        Rotation sent = SaturnClient.ROTATIONS.serverRotation();
        if (sent == null || aim == null) return;
        boolean done = switch (steps.peek()) {
            case DRAW -> draw(client, sent);
            case BOLT -> affordable(client) && hitsCart(client) && shoot(client);
            case BRACE -> brace(client);
            default -> place(client, sent);
        };
        if (!done || !busy()) return;
        steps.poll();
        // The switch back goes out a tick after the last click, never together with it.
        if (steps.isEmpty()) steps.add(Step.DONE);
        enter(client);
    }

    /** The step that spends a cart. One that would go off with nobody next to it is better kept. */
    private static boolean placesCart(Step step) {
        return step == Step.CART || step == Step.CART_UNDER_ARROW;
    }

    private boolean place(Minecraft client, Rotation sent) {
        var player = client.player;
        var hit = RotationRaycast.blocks(sent, player.blockInteractionRange(), ClipContext.Fluid.NONE);
        if (hit == null || hit.getType() != HitResult.Type.BLOCK || !onTarget(hit)) return false;
        var animation = player.getMainHandItem().getInteractAnimation();
        if (!(client.gameMode.useItemOn(player, InteractionHand.MAIN_HAND, hit) instanceof InteractionResult.Success success)) {
            return false;
        }
        if (success.swingSource() == InteractionResult.SwingSource.PREDICTED) player.swing(InteractionHand.MAIN_HAND, animation, false);
        return true;
    }

    private boolean onTarget(BlockHitResult hit) {
        return switch (steps.peek()) {
            case RAIL -> hit.getBlockPos().equals(rail.below()) && hit.getDirection() == Direction.UP;
            case SHIELD -> BlockPlacement.matches(shield, hit);
            case FIRE -> hit.getBlockPos().equals(fire.below()) && hit.getDirection() == Direction.UP;
            default -> hit.getBlockPos().equals(rail);
        };
    }

    private boolean shoot(Minecraft client) {
        var player = client.player;
        if (!(client.gameMode.useItem(player, InteractionHand.MAIN_HAND) instanceof InteractionResult.Success success)) return false;
        if (success.swingSource() == InteractionResult.SwingSource.PREDICTED) {
            player.swing(InteractionHand.MAIN_HAND, player.getMainHandItem().getAttackAnimation(), false);
        }
        return true;
    }

    /** Returns true in the tick the arrow leaves. */
    private boolean draw(Minecraft client, Rotation sent) {
        var player = client.player;
        if (!drawing) {
            client.gameMode.useItem(player, InteractionHand.MAIN_HAND);
            drawing = player.isUsingItem();
            if (drawing) client.options.keyUse.setDown(true);
            else finish(client);
            return false;
        }
        if (!player.isUsingItem()) {
            finish(client);
            return false;
        }
        client.options.keyUse.setDown(true);
        // Knocked next to the rail while drawing: the block or the shield may still keep the blast off.
        if (shield == null && !steps.contains(Step.BRACE) && !survives(client, rail, null)) return false;
        if (!placing() && !worth(rail, 2) || !lands(client, sent, player.getTicksUsingItem())) return false;
        stopDrawing(client);
        return true;
    }

    private int leastFlight() {
        return steps.contains(Step.BRACE) ? SHIELD_LEAD : steps.contains(Step.CART_UNDER_ARROW) ? CART_LEAD : 0;
    }

    /** Whether an arrow let go right now, along the rotation the server knows, comes down on the cart in time. */
    private boolean lands(Minecraft client, Rotation sent, int drawn) {
        if (drawn < MIN_DRAW) return false;
        Vec3 velocity = sent.direction().scale(BowItem.getPowerForTime(drawn) * BOW_POWER)
                .add(new WeaponShot(0, 0, true).inherited(client.player));
        return CartShot.flight(start(client.player), velocity, CartShot.cart(rail), null,
                shield == null ? List.of() : List.of(new AABB(shield.position())), new BlockCollisions(client.level, client.player)) >= leastFlight();
    }

    private static int limit(Step step) {
        return step == Step.DRAW ? DRAW_TICKS : step == Step.BRACE ? BRACE_TICKS : step == Step.BOLT ? BOLT_TICKS : STEP_TICKS;
    }

    /** Holds the shield up until the cart is gone. */
    private boolean brace(Minecraft client) {
        if (age > CART_LEAD && !cartOn(client, rail)) {
            stopDrawing(client);
            return true;
        }
        if (!client.player.isUsingItem()) client.gameMode.useItem(client.player, InteractionHand.MAIN_HAND);
        drawing = true;
        client.options.keyUse.setDown(true);
        return false;
    }

    private void stopDrawing(Minecraft client) {
        if (!drawing) return;
        drawing = false;
        client.options.keyUse.setDown(false);
        if (client.player != null && client.gameMode != null && client.player.isUsingItem()) client.gameMode.releaseUsingItem(client.player);
    }

    void finish(Minecraft client) {
        stopDrawing(client);
        steps.clear();
        if (selectedSlot < 0 && originalSlot < 0) return;
        boolean restore = client.player != null && SlotSelection.owns(this, client.player.getInventory())
                && client.player.getInventory().getSelectedSlot() == selectedSlot;
        SlotSelection.complete(this, restore ? originalSlot : -1);
        if (restore) SlotSelection.syncCarriedItem(client);
        originalSlot = selectedSlot = -1;
    }
}
