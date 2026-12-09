package dev.saturnclient.systems.modules.combat;

import dev.saturnclient.events.AttackEvent;
import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.IncomingPacketEvent;
import dev.saturnclient.events.PreTickEvent;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.utils.combat.AttackUtils;
import dev.saturnclient.utils.combat.CombatLabState;
import dev.saturnclient.utils.combat.ShieldBlockUtils;
import dev.saturnclient.utils.player.InventoryUtils;
import dev.saturnclient.utils.player.SlotSelection;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.player.Player;

import dev.saturnclient.mixin.EntityEventPacketAccessor;

/**
 * Beta module: swaps to an axe on the attack action and restores the original
 * slot on a locally counted tick when ownership is still held. With "Stun" it
 * double clicks the moment the victim's shield is disabled so they cannot
 * re-block and get popped up by the knockback. No bypass is claimed.
 */
public final class ShieldbreakerModule extends Module {
    private static final byte STATUS_SHIELD_DISABLED = 30;
    private final IntSetting swapBackDelay = addSetting(new IntSetting("Swap back delay", 2, 1, 20));
    private final BooleanSetting stun = addSetting(new BooleanSetting("Stun", false));
    private LocalPlayer swappedPlayer;
    private int originalSlot = -1;
    private int axeSlot = -1;
    private long ticks;
    private long restoreTick;
    private int stunTargetId = -1;
    private int stunClicksLeft;
    private long stunArmedUntil;

    public ShieldbreakerModule() {
        super("ShieldBreaker", "Beta axe swap on attack with ownership-checked, tick-based slot restore; no bypass claimed.", Category.COMBAT);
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
        stunTargetId = stun.get() ? entityId : -1;
        stunClicksLeft = 0;
        stunArmedUntil = ticks + 60;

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
        CombatLabState.report("Shieldbreaker", "Axe swap", CombatLabState.Phase.SWAP,
                target.getName().getString(), axe, "owned");
    }

    public void tickSwap(Minecraft client) {
        ticks++;
        validateSwap(client);
        tickStun(client);
        tryRestore(client);
    }

    /**
     * The victim's shield was just disabled: double click while they cannot
     * re-block. The knockback from the extra hits pops them upward.
     */
    private void tickStun(Minecraft client) {
        if (stunClicksLeft <= 0) return;
        if (ticks > stunArmedUntil + 100) {
            stunClicksLeft = 0;
            return;
        }
        var player = client.player;
        var entity = client.level == null ? null : client.level.getEntity(stunArmedTarget());
        if (player == null || entity == null || !entity.isAlive()
                || client.player.distanceToSqr(entity) > 6.5 * 6.5
                || !AttackUtils.canAttack(client, entity)) {
            stunClicksLeft = 0;
            return;
        }
        if (AttackUtils.attack(client, entity)) {
            stunClicksLeft--;
            // Keep the axe in hand until the last stun click has landed.
            restoreTick = Math.max(restoreTick, ticks + swapBackDelay.get());
            if (stunClicksLeft == 0) stunTargetId = -1;
        }
    }

    private int stunArmedTarget() {
        return stunTargetId;
    }

    private void scheduleRestore() {
        restoreTick = ticks + swapBackDelay.get();
    }

    private void tryRestore(Minecraft client) {
        if (originalSlot < 0 || ticks < restoreTick) {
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
            CombatLabState.report("Shieldbreaker", "Slot restored", CombatLabState.Phase.RESTORE,
                    "-", originalSlot, "free");
        }
        clearSwap();
    }

    private void clearSwap() {
        swappedPlayer = null;
        originalSlot = -1;
        axeSlot = -1;
        restoreTick = 0;
    }

    @Override
    protected boolean alwaysListening() {
        return true;
    }

    @EventHandler(priority = 160)
    private void onPreTick(PreTickEvent event) {
        tickSwap(event.client());
    }

    @EventHandler(priority = 60)
    private void onAttack(AttackEvent event) {
        beforeAttack(event.client(), event.entityId());
    }

    /** The axe hit just disabled the target's shield: start the stun double click. */
    @EventHandler(priority = 80)
    private void onIncoming(IncomingPacketEvent event) {
        if (!isEnabled() || !stun.get() || stunTargetId < 0 || stunClicksLeft > 0) return;
        if (!(event.packet() instanceof ClientboundEntityEventPacket status)) return;
        if (((EntityEventPacketAccessor) status).saturn$entityId() != stunTargetId) return;
        if (status.getEventId() != STATUS_SHIELD_DISABLED) return;
        stunClicksLeft = 2;
    }
}
