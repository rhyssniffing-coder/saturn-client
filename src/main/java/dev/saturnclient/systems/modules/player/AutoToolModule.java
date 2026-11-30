package dev.saturnclient.systems.modules.player;

import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.PreTickEvent;
import dev.saturnclient.events.TickBoundaryEvent;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.utils.player.SlotSelection;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

/**
 * Beta auto-tool: swaps to the best hotbar tool for the locally targeted block and restores the
 * original slot only after observing a real tick boundary.
 */
public final class AutoToolModule extends Module {
    private final BooleanSetting preferCorrectTool = addSetting(new BooleanSetting("Prefer correct tool", true));
    private final BooleanSetting requireAttack = addSetting(new BooleanSetting("Require attack", true));

    private Inventory inventory;
    private BlockPos targetPos;
    private int originalSlot = -1;
    private int selectedSlot = -1;
    private boolean restoreRequested;
    private boolean boundaryObserved;

    public AutoToolModule() {
        super("AutoTool", "Beta: selects a locally best hotbar tool for the aimed block and restores the slot"
                + " after a real tick boundary.", Category.PLAYER);
    }

    @Override
    protected boolean alwaysListening() {
        return true;
    }

    private void prepare(Minecraft client) {
        if (client.player == null || client.level == null || client.player.isSpectator()) {
            requestRestore();
            return;
        }
        Inventory current = client.player.getInventory();
        if (inventory != null && inventory != current) {
            restore();
        }
        if (originalSlot >= 0) {
            if (!SlotSelection.owns(this, inventory)) {
                originalSlot = selectedSlot = -1;
                targetPos = null;
                restoreRequested = boundaryObserved = false;
                return;
            }
            boolean stillMining = (!requireAttack.get() || client.options.keyAttack.isDown())
                    && targetedBlock(client, current) != null
                    && targetedBlock(client, current).equals(targetPos);
            if (!stillMining) {
                requestRestore();
            }
            return;
        }
        if (requireAttack.get() && !client.options.keyAttack.isDown()) return;
        if (SlotSelection.isOwned() && !SlotSelection.owns(this, current)) return;

        BlockPos pos = targetedBlock(client, current);
        if (pos == null) return;
        BlockState state = client.level.getBlockState(pos);
        int best = bestSlot(current, state);
        if (best < 0 || best == current.getSelectedSlot()) return;
        if (!SlotSelection.begin(this, current)) return;

        inventory = current;
        originalSlot = current.getSelectedSlot();
        selectedSlot = best;
        targetPos = pos;
        SlotSelection.select(this, inventory, selectedSlot);
        SlotSelection.syncCarriedItem(client);
        restoreRequested = boundaryObserved = false;
    }

    private BlockPos targetedBlock(Minecraft client, Inventory current) {
        if (!(client.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) {
            return null;
        }
        BlockPos pos = hit.getBlockPos();
        return client.level != null && !client.level.getBlockState(pos).isAir() ? pos : null;
    }

    private int bestSlot(Inventory inventory, BlockState state) {
        int best = -1;
        float bestScore = 0;
        for (int slot = 0; slot < Inventory.getSelectionSize(); slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (stack.isEmpty()) continue;
            float speed = stack.getDestroySpeed(state);
            boolean correct = stack.isCorrectToolForDrops(state);
            if (preferCorrectTool.get() && !correct) continue;
            if (speed <= 1.0F && !correct) continue;
            float score = speed + (correct ? 100.0F : 0.0F);
            if (score > bestScore) {
                bestScore = score;
                best = slot;
            }
        }
        return best;
    }

    private void requestRestore() {
        if (originalSlot >= 0) restoreRequested = true;
    }

    private void onBoundary() {
        if (originalSlot < 0) return;
        if (restoreRequested && !boundaryObserved) {
            boundaryObserved = true;
            return;
        }
        if (restoreRequested) restore();
    }

    private void restore() {
        if (originalSlot < 0) return;
        if (inventory != null && SlotSelection.owns(this, inventory)) {
            SlotSelection.select(this, inventory, originalSlot);
        }
        SlotSelection.complete(this, originalSlot);
        SlotSelection.syncCarriedItem(Minecraft.getInstance());
        inventory = null;
        targetPos = null;
        originalSlot = selectedSlot = -1;
        restoreRequested = boundaryObserved = false;
    }

    @Override
    protected void onDisable() {
        restore();
    }

    @EventHandler(priority = 150)
    private void onPreTick(PreTickEvent event) {
        if (isEnabled()) prepare(event.client());
    }

    @EventHandler(priority = 10)
    private void onTickBoundary(TickBoundaryEvent event) {
        if (isEnabled()) onBoundary();
    }
}
