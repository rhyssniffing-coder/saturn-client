package dev.saturnclient.systems.modules.combat;

import dev.saturnclient.events.AttackEvent;
import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.IncomingPacketEvent;
import dev.saturnclient.events.PreTickEvent;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.utils.combat.CombatLabState;
import dev.saturnclient.utils.combat.ShieldBlockUtils;
import dev.saturnclient.utils.player.InventoryUtils;
import dev.saturnclient.utils.player.SlotSelection;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.player.Player;

import dev.saturnclient.mixin.EntityEventPacketAccessor;

/**
 * Beta module: swaps to an axe on the attack action and restores the original
 * slot on a locally counted tick when ownership is still held. With "Stun" it
 * holds the axe in hand for the whole shield-disable window after the victim's
 * shield breaks, so the player's own follow-up clicks finish the combo while
 * the victim cannot re-block. It never clicks for the player; every attack is
 * their own input. No bypass is claimed.
 */
public final class ShieldbreakerModule extends Module {
    private static final byte STATUS_SHIELD_DISABLED = 30;
    /** Vanilla axe shield-disable length: the window worth holding the axe for. */
    private static final int DISABLE_WINDOW_TICKS = 100;
    private final IntSetting swapBackDelay = addSetting(new IntSetting("Swap back delay", 2, 1, 20));
    private final BooleanSetting stun = addSetting(new BooleanSetting("Stun", false));
    private LocalPlayer swappedPlayer;
    private int originalSlot = -1;
    private int axeSlot = -1;
    private long ticks;
    private long restoreTick;
    private int stunTargetId = -1;
    private long stunArmedUntil;
    private long stunHoldUntil;

    public ShieldbreakerModule() {
        super("ShieldBreaker", "Beta axe swap on attack with ownership-checked, tick-based slot restore; Stun holds the axe through the disable window and never clicks for you. No bypass claimed.", Category.COMBAT);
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
        // The arm window only covers the trip time of the disable signal; past
        // that a stale target must not extend any hold.
        if (stunTargetId >= 0 && ticks > stunArmedUntil) {
            stunTargetId = -1;
        }
        tryRestore(client);
    }

    private void scheduleRestore() {
        restoreTick = ticks + swapBackDelay.get();
    }

    private void tryRestore(Minecraft client) {
        if (originalSlot < 0 || ticks < restoreTick) {
            return;
        }
        // A high-ping server can deliver the disable sound a tick or two after
        // the swap-back timer, so hold the axe through that first second. Once
        // the disable lands, hold it for the whole disable window: the clicks
        // that matter during a stun are the player's own, and they only count
        // while the axe is in hand.
        if (stunTargetId >= 0 && ticks <= stunArmedUntil - 40) {
            return;
        }
        if (stun.get() && ticks < stunHoldUntil) {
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

    /** The axe hit just disabled the target's shield: hold the axe through the window. */
    @EventHandler(priority = 80)
    private void onIncoming(IncomingPacketEvent event) {
        if (!isEnabled() || !stun.get() || stunTargetId < 0) return;
        if (event.packet() instanceof ClientboundEntityEventPacket status) {
            if (((EntityEventPacketAccessor) status).saturn$entityId() == stunTargetId
                    && status.getEventId() == STATUS_SHIELD_DISABLED) {
                beginStun();
            }
            return;
        }
        // Current versions ship the axe disable as a plain sound at the victim
        // (the shield's BlocksAttacks disable sound) instead of entity event
        // 30, so match that sound to the armed target by position.
        if (event.packet() instanceof ClientboundSoundPacket sound
                && sound.getSound() == SoundEvents.SHIELD_BREAK) {
            var client = Minecraft.getInstance();
            var entity = client.level == null ? null : client.level.getEntity(stunTargetId);
            if (entity != null && entity.distanceToSqr(sound.getX(), sound.getY(), sound.getZ()) < 3.0 * 3.0) {
                beginStun();
            }
        }
    }

    private void beginStun() {
        stunHoldUntil = ticks + DISABLE_WINDOW_TICKS;
    }
}
