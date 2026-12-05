package dev.saturnclient.systems.modules.combat;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.events.AttackEvent;
import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.PiercingAttackEvent;
import dev.saturnclient.events.PreTickEvent;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.utils.combat.AttackUtils;
import dev.saturnclient.utils.combat.TargetFinder;
import dev.saturnclient.utils.player.AttributeSwap;
import dev.saturnclient.utils.player.Gameplay;
import dev.saturnclient.utils.player.InventoryUtils;
import dev.saturnclient.utils.player.SlotSelection;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;

/**
 * Documented state machine (no bypass claims):
 * <ol>
 *   <li>DETECT: the player hits someone with a spear (normal attack or Lunge pierce);
 *       the target is recorded as pending.</li>
 *   <li>PENDING: wait for {@link SlotSelection} to free up (SpearSwap and friends may
 *       still own it); the pending target expires after {@code OWNERSHIP_WAIT_TICKS}.</li>
 *   <li>ARMED: slot ownership acquired; wait until {@code pendingTick + mace delay}.
 *       With {@code require falling}, wait for a real smash fall, up to a timeout.</li>
 *   <li>STRIKE: swap to the mace, attack the recorded target, schedule restore.</li>
 *   <li>RESTORE: swap the original slot back, release ownership, apply the combo
 *       cooldown. Failures back off instead of re-swapping next tick.</li>
 * </ol>
 */
public final class SpearMaceModule extends Module {
    private static final int RETRY_COOLDOWN_TICKS = 10;
    private static final int FALL_TIMEOUT_TICKS = 20;
    private static final int OWNERSHIP_WAIT_TICKS = 10;
    private final IntSetting maceDelay = addSetting(new IntSetting("Mace delay", 3, 0, 20));
    private final IntSetting swapBackDelay = addSetting(new IntSetting("Swap back delay", 2, 1, 20));
    private final IntSetting range = addSetting(new IntSetting("Range", 6, 1, 6));
    private final BooleanSetting requireFalling = addSetting(new BooleanSetting("Require falling", false));
    private final IntSetting cooldown = addSetting(new IntSetting("Cooldown", 5, 0, 40));
    private Player pendingTarget;
    private LocalPlayer pendingPlayer;
    private long pendingTick;
    private Player armedTarget;
    private LocalPlayer armedPlayer;
    private long armTick;
    private long strikeTick;
    private LocalPlayer swappedPlayer;
    private int originalSlot = -1;
    private int selectedSlot = -1;
    private long ticks;
    private long restoreTick;
    private long retryTick;
    private long nextComboTick;
    private boolean struck;

    public SpearMaceModule() {
        super("Spear Mace Double Tap", "Detects a spear hit, then follows up with a delayed mace strike (double tap).", Category.COMBAT);
    }

    @Override
    protected void onDisable() {
        restore(Minecraft.getInstance());
        pendingTarget = null;
        pendingPlayer = null;
        armedTarget = null;
        armedPlayer = null;
    }

    public void tickSwap(Minecraft client) {
        ticks++;
        if (originalSlot < 0) {
            return;
        }
        boolean expired = !struck && ticks >= armTick + maceDelay.get() + FALL_TIMEOUT_TICKS;
        if (!isCurrentSwap(client) || !swappedPlayer.isAlive() || expired
                || (struck && ticks >= restoreTick)) {
            restore(client);
        }
    }

    @Override
    public void tickInput(Minecraft client) {
        if (originalSlot < 0) {
            tryBegin(client);
            return;
        }
        if (ticks < strikeTick || !isCurrentSwap(client)) {
            return;
        }
        strike(client);
    }

    private void tryBegin(Minecraft client) {
        if (pendingTarget == null) {
            return;
        }
        if (!pendingAlive(client) || !validTarget(client, pendingTarget)
                || ticks >= pendingTick + OWNERSHIP_WAIT_TICKS) {
            dropPending();
            return;
        }
        if (!canAct(client) || SlotSelection.isOwned() || ticks < nextComboTick || ticks < retryTick) {
            return;
        }
        int mace = InventoryUtils.findHotbar(client.player.getInventory(), stack -> stack.is(Items.MACE));
        if (mace < 0 || !AttackUtils.canAttack(client, pendingTarget)) {
            dropPending();
            return;
        }
        beginSwap(client, mace);
    }

    private void beginSwap(Minecraft client, int mace) {
        var inventory = client.player.getInventory();
        if (!SlotSelection.begin(this, inventory)) {
            return;
        }
        swappedPlayer = client.player;
        originalSlot = selectedSlot = inventory.getSelectedSlot();
        armedTarget = pendingTarget;
        armedPlayer = pendingPlayer;
        armTick = pendingTick;
        strikeTick = Math.max(ticks, pendingTick + maceDelay.get());
        struck = false;
        dropPending();
        if (ticks >= strikeTick) {
            strike(client);
        }
    }

    private void strike(Minecraft client) {
        var player = client.player;
        if (!canAct(client) || player.isUsingItem() || player.isHandsBusy()
                || player.containerMenu != player.inventoryMenu
                || ticks < retryTick || !validTarget(client, armedTarget)) {
            retryTick = ticks + RETRY_COOLDOWN_TICKS;
            restore(client);
            return;
        }
        if (requireFalling.get() && !falling(player)) {
            if (ticks >= armTick + maceDelay.get() + FALL_TIMEOUT_TICKS) {
                restore(client);
            }
            return;
        }
        int mace = InventoryUtils.findHotbar(player.getInventory(), stack -> stack.is(Items.MACE));
        if (mace < 0 || !AttackUtils.canAttack(client, armedTarget)) {
            retryTick = ticks + RETRY_COOLDOWN_TICKS;
            restore(client);
            return;
        }
        selectedSlot = mace;
        if (!AttributeSwap.attackWithSlot(client, armedTarget, mace)) {
            retryTick = ticks + RETRY_COOLDOWN_TICKS;
            restore(client);
            return;
        }
        struck = true;
        restoreTick = ticks + swapBackDelay.get();
    }

    private void dropPending() {
        pendingTarget = null;
        pendingPlayer = null;
    }

    private boolean pendingAlive(Minecraft client) {
        return pendingPlayer != null && client.player == pendingPlayer
                && client.level == pendingPlayer.level();
    }

    private boolean canAct(Minecraft client) {
        return Gameplay.canAct(client) && client.gameMode != null;
    }

    private boolean validTarget(Minecraft client, Player target) {
        return target != null && target.isAlive() && target.level() == client.level
                && TargetFinder.eligible(client, target, false)
                && TargetFinder.hitboxDistanceSqr(client.player.getEyePosition(), target) <= range.get() * range.get();
    }

    private static boolean falling(LocalPlayer player) {
        return !player.onGround() && player.fallDistance >= 1.5 && player.getDeltaMovement().y < 0;
    }

    private boolean isCurrentSwap(Minecraft client) {
        return client.player == swappedPlayer && client.level == swappedPlayer.level()
                && SlotSelection.owns(this, swappedPlayer.getInventory())
                && swappedPlayer.getInventory().getSelectedSlot() == selectedSlot;
    }

    private void restore(Minecraft client) {
        if (originalSlot < 0) {
            return;
        }
        if (isCurrentSwap(client)) {
            AttributeSwap.swap(client, originalSlot);
            selectedSlot = originalSlot;
        }
        SlotSelection.complete(this, -1);
        swappedPlayer = null;
        originalSlot = selectedSlot = -1;
        restoreTick = 0;
        struck = false;
        armedTarget = null;
        armedPlayer = null;
        nextComboTick = Math.max(nextComboTick, ticks + cooldown.get());
    }

    private void detect(Minecraft client, Entity hit) {
        if (!isEnabled() || !(hit instanceof Player target) || client.player == null
                || client.level == null || target == client.player
                || client.player.getMainHandItem() == null
                || !client.player.getMainHandItem().is(ItemTags.SPEARS)) {
            return;
        }
        if (pendingTarget != null || originalSlot >= 0 || armedTarget != null
                || ticks < nextComboTick || ticks < retryTick) {
            return;
        }
        if (!validTarget(client, target)) {
            return;
        }
        if (InventoryUtils.findHotbar(client.player.getInventory(), stack -> stack.is(Items.MACE)) < 0) {
            return;
        }
        SaturnClient.TARGETS.report(target);
        pendingTarget = target;
        pendingPlayer = client.player;
        pendingTick = ticks;
    }

    @EventHandler(priority = 60)
    private void onAttack(AttackEvent event) {
        var hit = event.client().level == null ? null : event.client().level.getEntity(event.entityId());
        detect(event.client(), hit);
    }

    @EventHandler(priority = 60)
    private void onPiercingAttack(PiercingAttackEvent event) {
        var client = event.client();
        var player = client.player;
        if (player == null || client.level == null
                || player.getMainHandItem() == null || !player.getMainHandItem().is(ItemTags.SPEARS)) {
            return;
        }
        Player nearest = TargetFinder.nearest(client, false,
                target -> TargetFinder.hitboxDistanceSqr(player.getEyePosition(), target) <= range.get() * range.get(),
                target -> TargetFinder.hitboxDistanceSqr(player.getEyePosition(), target));
        detect(client, nearest);
    }

    @Override
    protected boolean alwaysListening() {
        return true;
    }

    @EventHandler(priority = 178)
    private void onPreTick(PreTickEvent event) {
        tickSwap(event.client());
    }
}
