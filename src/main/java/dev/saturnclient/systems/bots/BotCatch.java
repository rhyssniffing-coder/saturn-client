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
    private static final int TIMEOUT_TICKS = 14;
    private static final double SPEED = 1.5;
    private static final double GRAVITY = 0.03;
    private static final double DRAG = 0.99;
    /** From working out the second throw to the tick it leaves. */
    private static final int THROW_DELAY = 2;
    private static final int MIN_FLIGHT = 4;
    private static final int MAX_FLIGHT = 24;
    /** Typical number of ticks until the two meet, for picking the angle. */
    private static final int MEETING_TICKS = 16;
    private static final double MAX_AHEAD = 12;

    private boolean charge;
    private Rotation aim;
    private Vec3 pearlStart = Vec3.ZERO;
    private Vec3 pearlSpeed = Vec3.ZERO;
    private int pearlAge;
    private int age;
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
        select(client, Items.ENDER_PEARL);
        Vec3 offset = target.subtract(player.position()).multiply(1, 0, 1);
        double ahead = Math.min(MAX_AHEAD, offset.horizontalDistance());
        double pitch = Math.toDegrees(Math.acos(Math.clamp(ahead / (SPEED * MEETING_TICKS), 0, 1)));
        aim = new Rotation((float) Math.toDegrees(Math.atan2(-offset.x, offset.z)), (float) -pitch);
        return true;
    }

    /** Works out the throws with the position the player has now; call once per tick. */
    void tick(Minecraft client) {
        if (!busy()) return;
        if (charge) {
            pearlAge++;
            Rotation meeting = meeting(client.player);
            if (meeting != null) aim = meeting;
        }
        SaturnClient.ROTATIONS.requestExact(aim, ROTATION_PRIORITY, MoveFix.SILENT);
    }

    void tickInput(Minecraft client) {
        if (!busy()) return;
        LocalPlayer player = client.player;
        var inventory = player.getInventory();
        if (++age > TIMEOUT_TICKS || !SlotSelection.owns(this, inventory) || inventory.getSelectedSlot() != selectedSlot
                || !player.getMainHandItem().is(charge ? Items.WIND_CHARGE : Items.ENDER_PEARL)) {
            finish(client);
            return;
        }
        Rotation sent = SaturnClient.ROTATIONS.serverRotation();
        if (sent == null || Math.abs(sent.pitch() - aim.pitch()) > TOLERANCE || Math.abs(sent.pitch()) < 89
                && Math.abs(RotationUtils.yawDifference(sent.yaw(), aim.yaw())) > TOLERANCE / Math.max(0.1, Math.cos(Math.toRadians(sent.pitch())))) return;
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
