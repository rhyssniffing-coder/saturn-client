package dev.saturnclient.systems.bots;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.utils.player.InventoryUtils;
import dev.saturnclient.utils.player.SlotSelection;
import dev.saturnclient.utils.rotation.MoveFix;
import dev.saturnclient.utils.rotation.Rotation;
import dev.saturnclient.utils.rotation.RotationUtils;

import net.minecraft.client.Minecraft;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;

import java.util.function.Predicate;

/** Switches to a hotbar item, waits until the server has the aim, uses it once and switches back. */
final class BotItemUse {
    private static final int ROTATION_PRIORITY = 8;
    private static final int TIMEOUT_TICKS = 12;
    private static final float TOLERANCE = 3;
    private static final float STEEP = 80;

    private Predicate<ItemStack> item;
    private Rotation rotation;
    private boolean jump;
    private boolean jumpNow;
    private boolean used;
    private int originalSlot = -1;
    private int selectedSlot = -1;
    private int age;

    boolean busy() {
        return originalSlot >= 0;
    }

    static int find(Minecraft client, Predicate<ItemStack> item) {
        var player = client.player;
        return InventoryUtils.findHotbar(player.getInventory(),
                stack -> !stack.isEmpty() && item.test(stack) && !player.getCooldowns().isOnCooldown(stack));
    }

    boolean begin(Minecraft client, Predicate<ItemStack> item, Rotation rotation, boolean jump) {
        var player = client.player;
        if (busy() || SlotSelection.isOwned() || player.isUsingItem() || player.isHandsBusy()) return false;
        int slot = find(client, item);
        var inventory = player.getInventory();
        if (slot < 0 || !SlotSelection.begin(this, inventory)) return false;
        originalSlot = inventory.getSelectedSlot();
        selectedSlot = slot;
        SlotSelection.select(this, inventory, slot);
        SlotSelection.syncCarriedItem(client);
        this.item = item;
        this.rotation = rotation;
        this.jump = jump;
        used = false;
        jumpNow = false;
        age = 0;
        return true;
    }

    void tick() {
        if (busy() && !used) SaturnClient.ROTATIONS.requestExact(rotation, ROTATION_PRIORITY, MoveFix.SILENT);
    }

    /** Returns true in the tick the item was used. */
    boolean tickInput(Minecraft client) {
        jumpNow = false;
        if (!busy()) return false;
        var player = client.player;
        var inventory = player.getInventory();
        if (used || ++age > TIMEOUT_TICKS || !SlotSelection.owns(this, inventory)
                || inventory.getSelectedSlot() != selectedSlot || !item.test(player.getMainHandItem())) {
            finish(client);
            return false;
        }
        Rotation sent = SaturnClient.ROTATIONS.serverRotation();
        if (sent == null || Math.abs(sent.pitch() - rotation.pitch()) > TOLERANCE
                || Math.abs(rotation.pitch()) < STEEP
                && Math.abs(RotationUtils.yawDifference(sent.yaw(), rotation.yaw())) > TOLERANCE) {
            return false;
        }
        var animation = player.getMainHandItem().getInteractAnimation();
        used = true;
        if (!(client.gameMode.useItem(player, InteractionHand.MAIN_HAND) instanceof InteractionResult.Success success)) {
            finish(client);
            return false;
        }
        if (success.swingSource() == InteractionResult.SwingSource.PREDICTED) {
            player.swing(InteractionHand.MAIN_HAND, animation, false);
        }
        jumpNow = jump;
        return true;
    }

    boolean jumpNow() {
        return jumpNow;
    }

    void finish(Minecraft client) {
        if (!busy()) return;
        boolean restore = client.player != null && SlotSelection.owns(this, client.player.getInventory())
                && client.player.getInventory().getSelectedSlot() == selectedSlot;
        SlotSelection.complete(this, restore ? originalSlot : -1);
        if (restore) SlotSelection.syncCarriedItem(client);
        originalSlot = selectedSlot = -1;
        jumpNow = false;
        item = null;
    }
}
