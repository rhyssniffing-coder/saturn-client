package dev.saturnclient.systems.bots;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.utils.player.InventoryUtils;
import dev.saturnclient.utils.player.SlotSelection;
import dev.saturnclient.utils.rotation.MoveFix;
import dev.saturnclient.utils.rotation.RotationRaycast;
import dev.saturnclient.utils.rotation.RotationUtils;
import dev.saturnclient.utils.world.BlockPlacement;

import net.minecraft.client.Minecraft;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.level.ClipContext;

/** Places one block from the hotbar: switch, aim, wait until the server has the aim, click, switch back. */
final class BotPlace {
    private static final int ROTATION_PRIORITY = 8;
    private static final int TIMEOUT_TICKS = 8;

    private BlockPlacement.Target target;
    private int originalSlot;
    private int selectedSlot;
    private int age;
    private boolean used;

    boolean busy() {
        return target != null;
    }

    boolean begin(Minecraft client, BlockPlacement.Target wanted) {
        var player = client.player;
        var inventory = player.getInventory();
        if (wanted == null || busy() || SlotSelection.isOwned() || player.isUsingItem() || player.isHandsBusy()) return false;
        int slot = InventoryUtils.findHotbar(inventory, wanted.item());
        if (slot < 0 || !SlotSelection.begin(this, inventory)) return false;
        originalSlot = inventory.getSelectedSlot();
        selectedSlot = slot;
        SlotSelection.select(this, inventory, slot);
        SlotSelection.syncCarriedItem(client);
        target = wanted;
        age = 0;
        used = false;
        return true;
    }

    void tick(Minecraft client) {
        if (!busy() || used) return;
        SaturnClient.ROTATIONS.requestExact(RotationUtils.lookAt(client.player.getEyePosition(), target.aim()),
                ROTATION_PRIORITY, MoveFix.SILENT);
    }

    /** Returns true in the tick the block was placed. */
    boolean tickInput(Minecraft client) {
        if (!busy()) return false;
        var player = client.player;
        var inventory = player.getInventory();
        if (used || ++age > TIMEOUT_TICKS || !SlotSelection.owns(this, inventory) || inventory.getSelectedSlot() != selectedSlot
                || !player.getMainHandItem().is(target.item()) || !client.level.getBlockState(target.position()).canBeReplaced()) {
            finish(client);
            return false;
        }
        var sent = SaturnClient.ROTATIONS.serverRotation();
        if (sent == null) return false;
        var hit = RotationRaycast.blocks(sent, player.blockInteractionRange(), ClipContext.Fluid.NONE);
        if (!BlockPlacement.matches(target, hit)) return false;
        var animation = player.getMainHandItem().getInteractAnimation();
        used = true;
        if (!(client.gameMode.useItemOn(player, InteractionHand.MAIN_HAND, hit) instanceof InteractionResult.Success success)) {
            finish(client);
            return false;
        }
        if (success.swingSource() == InteractionResult.SwingSource.PREDICTED) {
            player.swing(InteractionHand.MAIN_HAND, animation, false);
        }
        return true;
    }

    void finish(Minecraft client) {
        if (!busy()) return;
        target = null;
        boolean restore = client.player != null && SlotSelection.owns(this, client.player.getInventory())
                && client.player.getInventory().getSelectedSlot() == selectedSlot;
        SlotSelection.complete(this, restore ? originalSlot : -1);
        if (restore) SlotSelection.syncCarriedItem(client);
    }
}
