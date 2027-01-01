package dev.saturnclient.systems.bots;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.utils.player.InventoryUtils;
import dev.saturnclient.utils.player.SlotSelection;
import dev.saturnclient.utils.projectile.WeaponShot;
import dev.saturnclient.utils.rotation.MoveFix;
import dev.saturnclient.utils.rotation.Rotation;
import dev.saturnclient.utils.rotation.RotationUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/**
 * Pearl catch: an ender pearl thrown up and towards the enemy, then a wind charge that meets it on the way. The pearl
 * hits the charge and takes the bot there, high above the enemy. Both throws are worked out with the game's own
 * projectile movement, so it also works while the bot is moving.
 */
final class BotCatch {
    private static final int ROTATION_PRIORITY = 10;
    private static final float TOLERANCE = 0.4f;
    private static final double CLOSE_ENOUGH = 0.3;
    private static final int TIMEOUT_TICKS = 14;
    private static final int STEADY_TICKS = 3;
    private static final double SPEED = 1.5;
    private static final double GRAVITY = 0.03;
    private static final double DRAG = 0.99;
    /** From working out the second throw to the tick it leaves. */
    private static final int THROW_DELAY = 2;
    private static final int MIN_FLIGHT = 4;
    private static final int MAX_FLIGHT = 24;

    private boolean charge;
    private Rotation aim;
    private Vec3 enemy = Vec3.ZERO;
    private Vec3 pearlStart = Vec3.ZERO;
    private Vec3 pearlSpeed = Vec3.ZERO;
    private int pearlAge;
    private int age;
    private int grounded;
    private int originalSlot = -1;
    private int selectedSlot = -1;

    boolean busy() {
        return originalSlot >= 0;
    }

    boolean begin(Minecraft client, Vec3 target) {
        LocalPlayer player = client.player;
        var inventory = player.getInventory();
        if (busy() || SlotSelection.isOwned() || player.isUsingItem() || player.isHandsBusy()
                || BotItemUse.find(client, stack -> stack.is(Items.ENDER_PEARL)) < 0
                || BotItemUse.find(client, stack -> stack.is(Items.WIND_CHARGE)) < 0 || !SlotSelection.begin(this, inventory)) return false;
        originalSlot = inventory.getSelectedSlot();
        charge = false;
        age = 0;
        grounded = 0;
        select(client, Items.ENDER_PEARL);
        enemy = target;
        aim = lob(player);
        return true;
    }

    /**
     * Nearly straight up, so both fly along the same line and still meet when the connection delays one of them. Thrown
     * like this, a pearl that misses the charge comes down on the enemy and not 50 blocks behind them. The pearl takes
     * over the thrower's own movement, which over such a long flight counts for more than the throw, so that is taken out.
     */
    private Rotation lob(LocalPlayer player) {
        Vec3 offset = enemy.subtract(player.position()).multiply(1, 0, 1);
        double distance = offset.horizontalDistance();
        double speed = SPEED * Math.cos(Math.toRadians(BotMath.pearlLob(distance, enemy.y - player.getEyeY())));
        Vec3 sideways = (distance < 0.01 ? Vec3.ZERO : offset.scale(speed / distance)).subtract(inherited(player).multiply(1, 0, 1));
        double up = Math.sqrt(Math.max(0.5, SPEED * SPEED - sideways.lengthSqr()));
        return RotationUtils.lookAt(Vec3.ZERO, sideways.add(0, up, 0));
    }

    /** Works out the throws with the position the player has now; call once per tick. */
    void tick(Minecraft client) {
        if (!busy()) return;
        if (charge) {
            pearlAge++;
            Rotation meeting = meeting(client.player);
            if (meeting != null) aim = meeting;
        } else {
            aim = lob(client.player);
        }
        SaturnClient.ROTATIONS.requestExact(aim, ROTATION_PRIORITY, MoveFix.SILENT);
    }

    void tickInput(Minecraft client) {
        if (!busy()) return;
        LocalPlayer player = client.player;
        var inventory = player.getInventory();
        grounded = player.onGround() ? grounded + 1 : 0;
        if (++age > TIMEOUT_TICKS || !SlotSelection.owns(this, inventory) || inventory.getSelectedSlot() != selectedSlot
                || !player.getMainHandItem().is(charge ? Items.WIND_CHARGE : Items.ENDER_PEARL)) {
            finish(client);
            return;
        }
        Rotation sent = SaturnClient.ROTATIONS.serverRotation();
        if (sent == null) return;
        // Both move while aiming, so the charge goes out as soon as the angle the server knows is good enough.
        if (charge ? miss(player, sent) > CLOSE_ENOUGH : Math.abs(sent.pitch() - aim.pitch()) > TOLERANCE || Math.abs(sent.pitch()) < 89
                && Math.abs(RotationUtils.yawDifference(sent.yaw(), aim.yaw())) > TOLERANCE / Math.max(0.1, Math.cos(Math.toRadians(sent.pitch())))) return;
        // The server still adds the last jump for a moment, which would carry the pearl far past the charge.
        if (!charge && grounded < STEADY_TICKS) return;
        Vec3 inherited = inherited(player);
        var animation = player.getMainHandItem().getInteractAnimation();
        if (!(client.gameMode.useItem(player, InteractionHand.MAIN_HAND) instanceof InteractionResult.Success success)) {
            finish(client);
            return;
        }
        if (success.swingSource() == InteractionResult.SwingSource.PREDICTED) player.swing(InteractionHand.MAIN_HAND, animation, false);
        if (charge) {
            finish(client);
            return;
        }
        pearlStart = player.getEyePosition().add(0, -WeaponShot.SPAWN_OFFSET, 0);
        pearlSpeed = sent.direction().scale(SPEED).add(inherited);
        pearlAge = 0;
        charge = true;
        select(client, Items.WIND_CHARGE);
    }

    /** Direction of a wind charge that is where the pearl is, as early as possible. */
    private Rotation meeting(LocalPlayer player) {
        Vec3 inherited = inherited(player);
        Vec3 eyes = player.getEyePosition().add(player.getDeltaMovement().multiply(THROW_DELAY - 1, player.onGround() ? 0 : THROW_DELAY - 1, THROW_DELAY - 1));
        Vec3 pearl = pearlStart;
        Vec3 speed = pearlSpeed;
        Vec3 best = null;
        double bestError = Double.MAX_VALUE;
        for (int tick = 1; tick <= pearlAge + THROW_DELAY + MAX_FLIGHT; tick++) {
            speed = speed.add(0, -GRAVITY, 0).scale(DRAG);
            pearl = pearl.add(speed);
            int flight = tick - pearlAge - THROW_DELAY + 1;
            if (flight < MIN_FLIGHT) continue;
            Vec3 needed = pearl.subtract(eyes).scale(1.0 / flight).subtract(inherited);
            double error = Math.abs(needed.length() - SPEED);
            if (error >= bestError) continue;
            bestError = error;
            best = needed;
        }
        if (best == null) return null;
        return RotationUtils.lookAt(Vec3.ZERO, best);
    }

    /** How close a charge thrown now at this angle comes to the pearl. */
    private double miss(LocalPlayer player, Rotation sent) {
        Vec3 charged = player.getEyePosition();
        Vec3 motion = sent.direction().scale(SPEED).add(inherited(player));
        Vec3 pearl = pearlStart;
        Vec3 speed = pearlSpeed;
        double closest = Double.MAX_VALUE;
        for (int tick = 1; tick <= pearlAge + MAX_FLIGHT; tick++) {
            speed = speed.add(0, -GRAVITY, 0).scale(DRAG);
            pearl = pearl.add(speed);
            if (tick <= pearlAge) continue;
            charged = charged.add(motion);
            if (tick < pearlAge + MIN_FLIGHT) continue;
            // Along the line of flight they pass through each other, so only the sideways distance has to fit.
            Vec3 apart = pearl.subtract(charged);
            double along = apart.dot(motion.normalize());
            if (Math.abs(along) <= SPEED) closest = Math.min(closest, apart.subtract(motion.normalize().scale(along)).length());
        }
        return closest;
    }

    /** What a thrown item takes over from the movement of the thrower. */
    private static Vec3 inherited(LocalPlayer player) {
        Vec3 motion = WeaponShot.motion(player);
        return player.onGround() ? motion.multiply(1, 0, 1) : motion;
    }

    private void select(Minecraft client, Item item) {
        var inventory = client.player.getInventory();
        selectedSlot = InventoryUtils.findHotbar(inventory, item);
        if (selectedSlot < 0) return;
        SlotSelection.select(this, inventory, selectedSlot);
        SlotSelection.syncCarriedItem(client);
    }

    void finish(Minecraft client) {
        if (!busy()) return;
        boolean restore = client.player != null && SlotSelection.owns(this, client.player.getInventory())
                && client.player.getInventory().getSelectedSlot() == selectedSlot;
        SlotSelection.complete(this, restore ? originalSlot : -1);
        if (restore) SlotSelection.syncCarriedItem(client);
        originalSlot = selectedSlot = -1;
    }
}
