package dev.saturnclient.systems.modules.combat;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.utils.player.AttributeSwap;
import dev.saturnclient.utils.player.InventoryUtils;
import dev.saturnclient.utils.player.SlotSelection;
import dev.saturnclient.utils.projectile.HeadYaw;
import dev.saturnclient.utils.projectile.ShotBlockers;
import dev.saturnclient.utils.rotation.Rotation;
import dev.saturnclient.utils.rotation.RotationSettings;
import dev.saturnclient.utils.rotation.RotationUtils;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * Documented state machine (no bypass claims):
 * places a rail where you look, a TNT minecart on it, places fire on a block the
 * arrow will pass through, then shoots the cart with a loaded crossbow through the
 * fire — a flaming arrow detonates the TNT cart.
 */
public final class XbowCartModule extends Module {
    private enum State { IDLE, SWITCH_RAIL, SWITCH_CART, SWITCH_FIRE, SWITCH_XBOW, FIRE, DONE }

    private static final int HEAD_TICKS = 5;
    private static final Item[] RAILS = {Items.RAIL, Items.POWERED_RAIL, Items.DETECTOR_RAIL, Items.ACTIVATOR_RAIL};

    private final BooleanSetting silentAim = addSetting(new BooleanSetting("Silent aim", true));
    private final IntSetting silentFov = addSetting(new IntSetting("Silent aim FOV", 60, 10, 180));
    private final IntSetting switchDelay = addSetting(new IntSetting("Switch delay", 1, 0, 10));
    private final RotationSettings rotations = new RotationSettings(this::addSetting);

    private State state = State.IDLE;
    private int x, y, z, wait, aimTries;
    private BlockPos fire;
    private AABB cartBox;
    private List<AABB> people = List.of();
    private float[] shot;
    private final HeadYaw head = new HeadYaw(HEAD_TICKS);
    private long ticks;
    private int originalSlot = -1;

    public XbowCartModule() {
        super("Crossbow Cart", "Places a rail, a TNT minecart and fire, then sets it off with a flaming crossbow shot.", Category.COMBAT);
        silentFov.visibleWhen(silentAim::get);
    }

    @Override
    protected void onEnable() {
        reset();
        var client = Minecraft.getInstance();
        if (client.player == null) {
            return;
        }
        String missing = null;
        if (crossbowSlot(client) == -1) missing = "charged crossbow (arrows)";
        else if (railSlot(client) == -1) missing = "rails";
        else if (cartSlot(client) == -1) missing = "TNT minecart";
        else if (flintSlot(client) == -1) missing = "flint and steel";
        if (missing != null) {
            client.player.sendSystemMessage(net.minecraft.network.chat.Component.literal(
                    "\u00a7c[Saturn]\u00a77 XbowCart needs a " + missing + " in the hotbar"));
            setEnabled(false);
            return;
        }
        if (!SlotSelection.begin(this, client.player.getInventory())) {
            setEnabled(false);
            return;
        }
        originalSlot = client.player.getInventory().getSelectedSlot();
        state = State.SWITCH_RAIL;
    }

    @Override
    protected void onDisable() {
        var client = Minecraft.getInstance();
        if (client.player != null && SlotSelection.owns(this, client.player.getInventory())) {
            if (originalSlot >= 0) AttributeSwap.swap(client, originalSlot);
        }
        SlotSelection.complete(this, -1);
        originalSlot = -1;
        reset();
        SaturnClient.ROTATIONS.clear();
    }

    private void reset() {
        state = State.IDLE;
        fire = null;
        cartBox = null;
        shot = null;
        head.clear();
        people = List.of();
        wait = aimTries = 0;
        // Without this the 80-tick safety guard keeps counting across runs and
        // a re-enabled module turns itself off instantly.
        ticks = 0;
    }

    @Override
    public void tick(Minecraft client) {
        if (state == State.IDLE) {
            return;
        }
        var player = client.player;
        if (player == null || client.level == null || client.gameMode == null || ++ticks > 80
                || !SlotSelection.owns(this, player.getInventory())) {
            setEnabled(false);
            return;
        }
        head.watch();
        switch (state) {
            case SWITCH_RAIL -> {
                int rail = railSlot(client);
                if (rail == -1) { setEnabled(false); return; }
                if (client.hitResult instanceof BlockHitResult hit && hit.getDirection() == Direction.UP) {
                    BlockPos base = hit.getBlockPos();
                    x = base.getX();
                    y = base.getY() + 1;
                    z = base.getZ();
                    if (!client.level.getBlockState(base.above()).canBeReplaced()
                            || !inReach(player, x + 0.5, y + 0.5, z + 0.5)) {
                        setEnabled(false);
                        return;
                    }
                    select(client, rail);
                    place(client, new BlockHitResult(new Vec3(x + 0.5, base.getY() + 1.0, z + 0.5),
                            Direction.UP, base, false));
                    wait = switchDelay.get();
                    state = State.SWITCH_CART;
                } else if (++aimTries > 10) {
                    setEnabled(false);
                }
            }
            case SWITCH_CART -> {
                if (wait-- > 0) return;
                int cart = cartSlot(client);
                if (cart == -1 || !inReach(player, x + 0.5, y + 0.5, z + 0.5)) { setEnabled(false); return; }
                select(client, cart);
                interactBlock(client, new BlockHitResult(new Vec3(x + 0.5, y + 0.125, z + 0.5),
                        Direction.UP, new BlockPos(x, y, z), false));
                wait = switchDelay.get();
                state = State.SWITCH_FIRE;
            }
            case SWITCH_FIRE -> {
                if (wait-- > 0) return;
                if (fire == null) {
                    fire = fireSpot(client);
                    if (fire == null) { setEnabled(false); return; }
                }
                int flint = flintSlot(client);
                if (flint == -1) { setEnabled(false); return; }
                BlockPos below = fire.below();
                select(client, flint);
                place(client, new BlockHitResult(new Vec3(below.getX() + 0.5, below.getY() + 1.0, below.getZ() + 0.5),
                        Direction.UP, below, false));
                wait = switchDelay.get();
                state = State.SWITCH_XBOW;
            }
            case SWITCH_XBOW -> {
                if (silentAim.get()) aim(client);
                if (wait-- > 0) return;
                int bow = crossbowSlot(client);
                if (bow == -1) { setEnabled(false); return; }
                select(client, bow);
                state = State.FIRE;
            }
            case FIRE -> {
                if (!player.getMainHandItem().is(Items.CROSSBOW)) {
                    int bow = crossbowSlot(client);
                    if (bow == -1) { setEnabled(false); return; }
                    select(client, bow);
                    return;
                }
                // Until the cart is there the bolt could only hit whoever stands behind it.
                var cart = ShotBlockers.cart(client.level, new Vec3(x + 0.5, y, z + 0.5));
                if (cart == null) return;
                cartBox = cart.getBoundingBox();
                people = ShotBlockers.around(client.level, player);
                if (silentAim.get()) {
                    // Everybody moves, so it is worked out again every tick; without a clear way the shot waits.
                    if (!aim(client)) return;
                }
                float pitch = SaturnClient.ROTATIONS.packetPitch(player.getXRot());
                if (!hits(client, SaturnClient.ROTATIONS.packetYaw(player.getYRot()), pitch, fire)
                        || !head.all(yaw -> hits(client, (float) yaw, pitch, fire))) return;
                var result = client.gameMode.useItem(player, InteractionHand.MAIN_HAND);
                if (result instanceof InteractionResult.Success success
                        && success.swingSource() == InteractionResult.SwingSource.PREDICTED) {
                    player.swing(InteractionHand.MAIN_HAND, player.getMainHandItem().getAttackAnimation(), false);
                }
                state = State.DONE;
            }
            // The switch back goes out a tick after the shot, never together with it.
            case DONE -> setEnabled(false);
            default -> { }
        }
    }

    private void select(Minecraft client, int slot) {
        AttributeSwap.swap(client, slot);
    }

    private void place(Minecraft client, BlockHitResult hit) {
        var player = client.player;
        var result = client.gameMode.useItemOn(player, InteractionHand.MAIN_HAND, hit);
        if (result instanceof InteractionResult.Success success
                && success.swingSource() == InteractionResult.SwingSource.PREDICTED) {
            player.swing(InteractionHand.MAIN_HAND, player.getMainHandItem().getAttackAnimation(), false);
        }
    }

    private void interactBlock(Minecraft client, BlockHitResult hit) {
        place(client, hit);
    }

    /** Aim point above the cart compensating arrow drop. */
    private Vec3 aimPoint() {
        var player = Minecraft.getInstance().player;
        if (player == null) {
            return null;
        }
        Vec3 eyes = player.getEyePosition();
        Vec3 cart = cartBox == null ? new Vec3(x + 0.5, y + 0.45, z + 0.5) : cartBox.getCenter();
        int flight = (int) Math.ceil(eyes.distanceTo(cart) / 3.15);
        return cart.add(0.0, 0.05 * flight * (flight + 1) / 2.0, 0.0);
    }

    /** Turns to a shot that connects and stays on it for as long as it does. */
    private boolean aim(Minecraft client) {
        if (shot == null || !hits(client, shot[0], shot[1], fire)) shot = findShot(client);
        if (shot != null) rotations.request(client, new Rotation(shot[0], shot[1]), 8);
        return shot != null;
    }

    /** Searches small yaw/pitch offsets for a trajectory the arrow simulation says connects. */
    private float[] findShot(Minecraft client) {
        var player = client.player;
        Vec3 aim = aimPoint();
        if (player == null || aim == null) {
            return null;
        }
        var base = RotationUtils.lookAt(player.getEyePosition(), aim);
        if (Math.abs(RotationUtils.yawDifference(player.getYRot(), base.yaw())) > silentFov.get() / 2f) return null;
        for (float dp = 0; dp <= 10; dp += 0.5f) {
            for (int sign = 1; sign >= -1; sign -= 2) {
                float pitch = Math.clamp(base.pitch() + dp * sign, -89f, 89f);
                if (hits(client, base.yaw(), pitch, fire)) {
                    return new float[]{base.yaw(), pitch};
                }
            }
        }
        for (float dy : new float[]{-2f, 2f, -4f, 4f, -6f, 6f, -8f, 8f}) {
            for (float dp = -10f; dp <= 10f; dp += 0.5f) {
                float yaw = base.yaw() + dy;
                float pitch = Math.clamp(base.pitch() + dp, -89f, 89f);
                if (hits(client, yaw, pitch, fire)) {
                    return new float[]{yaw, pitch};
                }
            }
        }
        return null;
    }

    private double[] launch(float yaw, float pitch) {
        double yawRad = Math.toRadians(yaw), pitchRad = Math.toRadians(pitch);
        double vx = -Math.sin(yawRad) * Math.cos(pitchRad), vy = -Math.sin(pitchRad), vz = Math.cos(yawRad) * Math.cos(pitchRad);
        double length = Math.sqrt(vx * vx + vy * vy + vz * vz);
        var player = Minecraft.getInstance().player;
        vx = vx / length * 3.15;
        vy = vy / length * 3.15;
        vz = vz / length * 3.15;
        vx += player.getDeltaMovement().x;
        vz += player.getDeltaMovement().z;
        if (!player.onGround()) {
            vy += player.getDeltaMovement().y;
        }
        return new double[]{vx, vy, vz};
    }

    /** Simulates the arrow: does it pass the fire block and reach the cart without hitting anything or anybody? */
    private boolean hits(Minecraft client, float yaw, float pitch, BlockPos through) {
        Vec3 eyes = client.player.getEyePosition();
        double px = eyes.x, py = eyes.y - 0.1, pz = eyes.z;
        double[] v = launch(yaw, pitch);
        BlockPos rail = new BlockPos(x, y, z);
        AABB cart = cartBox != null ? cartBox : new AABB(x + 0.01, y + 0.0625, z + 0.01, x + 0.99, y + 0.7625, z + 0.99);
        boolean burning = false;
        for (int tick = 0; tick < 60; tick++) {
            Vec3 from = new Vec3(px, py, pz);
            double speed = Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
            int steps = Math.max(1, (int) Math.ceil(speed / 0.25));
            for (int i = 0; i < steps; i++) {
                Vec3 last = new Vec3(px, py, pz);
                px += v[0] / steps;
                py += v[1] / steps;
                pz += v[2] / steps;
                if (!burning && through != null && new AABB(through).contains(px, py, pz)) {
                    burning = true;
                }
                if (cart.contains(px, py, pz)) {
                    return burning;
                }
                if (ShotBlockers.blocked(people, last, new Vec3(px, py, pz))) {
                    return false;
                }
            }
            var hit = client.level.clip(new ClipContext(from, new Vec3(px, py, pz),
                    ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, client.player));
            if (hit.getType() == HitResult.Type.BLOCK && !hit.getBlockPos().equals(rail)) {
                return false;
            }
            if (py < y - 3) {
                return false;
            }
            v[0] *= 0.99;
            v[2] *= 0.99;
            v[1] = v[1] * 0.99 - 0.05;
        }
        return false;
    }

    /** First free block along the arrow path (not next to you) where fire can go. */
    private BlockPos fireSpot(Minecraft client) {
        Vec3 aim = aimPoint();
        if (aim == null) {
            return null;
        }
        var eyes = client.player.getEyePosition();
        var rotation = RotationUtils.lookAt(eyes, aim);
        double px = eyes.x, py = eyes.y - 0.1, pz = eyes.z;
        double[] v = launch(rotation.yaw(), rotation.pitch());
        BlockPos rail = new BlockPos(x, y, z);
        AABB self = client.player.getBoundingBox().inflate(0.3);
        for (int tick = 0; tick < 60; tick++) {
            double speed = Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
            int steps = Math.max(1, (int) Math.ceil(speed / 0.25));
            for (int i = 0; i < steps; i++) {
                px += v[0] / steps;
                py += v[1] / steps;
                pz += v[2] / steps;
                BlockPos pos = BlockPos.containing(px, py, pz);
                if (pos.equals(rail) || pos.equals(rail.above())) {
                    return null;
                }
                if (!self.intersects(new AABB(pos))
                        && inReach(client.player, pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5)
                        && client.level.getBlockState(pos).canBeReplaced()
                        && client.level.getBlockState(pos.below()).isFaceSturdy(client.level, pos.below(), Direction.UP)) {
                    return pos;
                }
            }
            v[0] *= 0.99;
            v[2] *= 0.99;
            v[1] = v[1] * 0.99 - 0.05;
        }
        return null;
    }

    private static boolean inReach(net.minecraft.client.player.LocalPlayer player, double px, double py, double pz) {
        Vec3 eyes = player.getEyePosition();
        double dx = px - eyes.x, dy = py - eyes.y, dz = pz - eyes.z;
        return dx * dx + dy * dy + dz * dz <= 25.0;
    }

    private static int railSlot(Minecraft client) {
        var inventory = client.player.getInventory();
        for (int slot = 0; slot < 9; slot++) {
            Item item = inventory.getItem(slot).getItem();
            for (Item rail : RAILS) {
                if (item == rail) {
                    return slot;
                }
            }
        }
        return -1;
    }

    private static int flintSlot(Minecraft client) {
        var inventory = client.player.getInventory();
        for (int slot = 0; slot < 9; slot++) {
            if (inventory.getItem(slot).is(Items.FLINT_AND_STEEL)) {
                return slot;
            }
        }
        return -1;
    }

    private static int crossbowSlot(Minecraft client) {
        var inventory = client.player.getInventory();
        for (int slot = 0; slot < 9; slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (!stack.is(Items.CROSSBOW)) {
                continue;
            }
            var charged = stack.get(DataComponents.CHARGED_PROJECTILES);
            if (charged == null) {
                continue;
            }
            if (charged.contains(Items.ARROW) || charged.contains(Items.SPECTRAL_ARROW)) {
                return slot;
            }
        }
        return -1;
    }

    /** Hotbar TNT cart, or pulls one from the inventory into a free hotbar slot. */
    private static int cartSlot(Minecraft client) {
        var inventory = client.player.getInventory();
        int hotbar = InventoryUtils.findHotbar(inventory, stack -> stack.is(Items.TNT_MINECART));
        if (hotbar >= 0) {
            return hotbar;
        }
        int stored = InventoryUtils.findInventory(inventory, stack -> stack.is(Items.TNT_MINECART));
        int empty = InventoryUtils.findHotbar(inventory, ItemStack::isEmpty);
        if (stored >= 0 && empty >= 0 && InventoryUtils.swapPlayerInventoryItem(client, stored, empty)) {
            return empty;
        }
        return -1;
    }
}
