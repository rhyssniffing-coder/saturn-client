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
import dev.saturnclient.utils.combat.Targets;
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
 * lands one extra axe hit the moment the victim's shield breaks, while they
 * cannot re-block; the axe is only kept in hand long enough for that single
 * hit. No bypass is claimed.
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
    private long stunArmedUntil;
    private int stunClicksLeft;

    public ShieldbreakerModule() {
        super("Shield Breaker", "Swaps to an axe when you hit a shield, then swaps back. Stun adds one more hit when the shield breaks.", Category.COMBAT);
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
        // Long enough for the shield-break message to come back, and no longer.
        stunArmedUntil = ticks + Targets.latencyTicks(client) + 5;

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
        tickStun(client);
        tryRestore(client);
    }

    /** The one punish click after the shield break, on the next tick. */
    private void tickStun(Minecraft client) {
        if (stunClicksLeft <= 0) {
            return;
        }
        if (!stun.get() || stunTargetId < 0 || originalSlot < 0 || !ownsSelection(client)) {
            stunClicksLeft = 0;
            return;
        }
        var player = client.player;
        var target = client.level == null ? null : client.level.getEntity(stunTargetId);
        if (player == null || target == null || !target.isAlive()) {
            stunClicksLeft = 0;
            return;
        }
        if (player.isWithinEntityInteractionRange(target, 0) && AttackUtils.attack(client, target)) {
            CombatLabState.report("Shieldbreaker", "Stun hit", CombatLabState.Phase.ATTACK,
                    target.getName().getString(), axeSlot, "stun");
        }
        // One click, whether it landed or the target slipped away.
        stunClicksLeft = 0;
        stunTargetId = -1;
    }

    private void scheduleRestore() {
        restoreTick = ticks + swapBackDelay.get();
    }

    private void tryRestore(Minecraft client) {
        if (originalSlot < 0 || ticks < restoreTick) {
            return;
        }
        // A high-ping server can deliver the disable sound a tick or two after
        // the swap-back timer: while Stun is armed, hold the axe only long
        // enough for the disable to land and the single punish click to fire.
        if (stun.get() && stunClicksLeft > 0 && ticks <= stunArmedUntil) {
            return;
        }
        if (stun.get() && stunTargetId >= 0 && ticks <= stunArmedUntil) {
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

    /** The axe hit just disabled the target's shield: queue the punish click. */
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
        // One extra axe click on the next tick, while they cannot re-block.
        stunClicksLeft = 1;
    }
}
