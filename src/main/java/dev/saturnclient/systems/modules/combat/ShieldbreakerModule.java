package dev.saturnclient.systems.modules.combat;

import dev.saturnclient.events.AttackEvent;
import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.PreTickEvent;
import dev.saturnclient.events.TickBoundaryEvent;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.utils.combat.CombatLabState;
import dev.saturnclient.utils.combat.ShieldBlockUtils;
import dev.saturnclient.utils.player.InventoryUtils;
import dev.saturnclient.utils.player.SlotSelection;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.player.Player;

/**
 * Swaps to an axe on the attack action and restores the original slot only
 * after a real tick boundary. Local beta logic for reducing mechanical
 * mismatches; no bypass is claimed.
 */
public final class ShieldbreakerModule extends Module {
    private final IntSetting swapBackDelay = addSetting(new IntSetting("Swap back delay", 2, 1, 20));
    private LocalPlayer swappedPlayer;
    private int originalSlot = -1;
    private int axeSlot = -1;
    private long ticks;
    private long tickBoundary;
    private long restoreTick;
    private long restoreBoundary = -1;

    public ShieldbreakerModule() {
        super("ShieldBreaker", "Swaps to an axe on attack and restores after a tick boundary, reducing mechanical mismatches; no bypass claimed.", Category.COMBAT);
    }

    public void beforeAttack(Minecraft client, int entityId) {
        if (SlotSelection.isOwned() && !ownsSelection(client)) {
            return;
        }
        var player = client.player;
        if (!isEnabled() || player == null || client.level == null || client.gameMode == null || player.isSpectator()) {
            return;
        }
        var entity = client.level.getEntity(entityId);
        if (!(entity instanceof Player target) || target == player || !target.isAlive()
                || !ShieldBlockUtils.wouldBlockAttack(client, target)) {
            return;
        }

        validateSwap(client);
        var inventory = player.getInventory();
        int selected = inventory.getSelectedSlot();
        if (inventory.getItem(selected).is(ItemTags.AXES)) {
            if (originalSlot >= 0) {
                scheduleRestore();
            }
            return;
        }

        int axe = InventoryUtils.findHotbar(player.getInventory(), stack -> stack.is(ItemTags.AXES));
        if (axe < 0 || !SlotSelection.begin(this, inventory)) {
            return;
        }
        if (!SlotSelection.select(this, inventory, axe)) {
            SlotSelection.complete(this, -1);
            return;
        }
        SlotSelection.syncCarriedItem(client);
        swappedPlayer = player;
        originalSlot = selected;
        axeSlot = axe;
        scheduleRestore();
        CombatLabState.report("Axe swap on attack", CombatLabState.Phase.SWAP,
                target.getName().getString(), axe, "owned");
    }

    public void tickSwap(Minecraft client) {
        ticks++;
        CombatLabState.tick(ticks);
        validateSwap(client);
        tryRestore(client);
    }

    private void scheduleRestore() {
        restoreTick = ticks + swapBackDelay.get();
        restoreBoundary = tickBoundary;
    }

    private void tryRestore(Minecraft client) {
        if (originalSlot < 0 || ticks < restoreTick || tickBoundary <= restoreBoundary) {
            return;
        }
        restore(client);
    }

    private void validateSwap(Minecraft client) {
        if (originalSlot < 0) {
            return;
        }
        if (!ownsSelection(client) || swappedPlayer.getInventory().getSelectedSlot() != axeSlot) {
            if (client.player != null && SlotSelection.owns(this, client.player.getInventory())) {
                SlotSelection.complete(this, -1);
                SlotSelection.syncCarriedItem(client);
            }
            clearSwap();
        }
    }

    private boolean ownsSelection(Minecraft client) {
        return swappedPlayer != null && client.player == swappedPlayer && client.level == swappedPlayer.level()
                && SlotSelection.owns(this, swappedPlayer.getInventory());
    }

    @Override
    protected void onDisable() {
        var client = Minecraft.getInstance();
        if (client.player != null && ownsSelection(client)) {
            restore(client);
        } else {
            clearSwap();
        }
    }

    private void restore(Minecraft client) {
        if (ownsSelection(client)) {
            SlotSelection.complete(this, originalSlot);
            SlotSelection.syncCarriedItem(client);
            CombatLabState.report("Slot restored", CombatLabState.Phase.RESTORE, "-", originalSlot, "free");
        }
        clearSwap();
    }

    private void clearSwap() {
        swappedPlayer = null;
        originalSlot = -1;
        axeSlot = -1;
        restoreTick = 0;
        restoreBoundary = -1;
    }

    @Override
    protected boolean alwaysListening() {
        return true;
    }

    @EventHandler(priority = 160)
    private void onPreTick(PreTickEvent event) {
        tickSwap(event.client());
    }

    @EventHandler(priority = 70)
    private void onTickBoundary(TickBoundaryEvent event) {
        tickBoundary++;
        CombatLabState.boundary(tickBoundary);
        tryRestore(Minecraft.getInstance());
    }

    @EventHandler(priority = 60)
    private void onAttack(AttackEvent event) {
        beforeAttack(event.client(), event.entityId());
    }
}
