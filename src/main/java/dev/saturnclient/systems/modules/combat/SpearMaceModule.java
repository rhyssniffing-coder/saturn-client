package dev.saturnclient.systems.modules.combat;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.IncomingPacketEvent;
import dev.saturnclient.events.ManualUseEvent;
import dev.saturnclient.events.PreTickEvent;
import dev.saturnclient.systems.hud.PlacedHudElement;
import dev.saturnclient.utils.hud.HudPlacement;
import dev.saturnclient.mixin.EntityEventPacketAccessor;
import dev.saturnclient.mixin.KeyMappingAccessor;
import dev.saturnclient.mixin.LocalPlayerInputAccess;
import dev.saturnclient.renderer.Renderer2D;
import dev.saturnclient.renderer.TextRenderer;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.settings.ModeSetting;
import dev.saturnclient.settings.RaycastSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.utils.combat.AttackUtils;
import dev.saturnclient.utils.combat.EnemyRaycast;
import dev.saturnclient.utils.combat.ShieldBlockUtils;
import dev.saturnclient.utils.combat.TargetFinder;
import dev.saturnclient.utils.combat.Targets;
import dev.saturnclient.utils.player.AttributeSwap;
import dev.saturnclient.utils.player.Gameplay;
import dev.saturnclient.utils.player.InventoryUtils;
import dev.saturnclient.utils.player.SlotSelection;
import dev.saturnclient.utils.rotation.Rotation;
import dev.saturnclient.utils.rotation.RotationRaycast;
import dev.saturnclient.utils.rotation.RotationSettings;
import dev.saturnclient.utils.rotation.RotationUtils;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.game.ClientboundDamageEventPacket;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MaceItem;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.Locale;
import java.util.Random;
import java.util.function.Predicate;

/**
 * Spear Charge + Mace Smash Double Tap state machine (no bypass claims):
 * <ol>
 *   <li>DETECT: a Spear Charge ({@link DataComponents#KINETIC_WEAPON}) hit lands on a
 *       player (confirmed via {@link ClientboundEntityEventPacket} kinetic hit feedback
 *       and/or {@link ClientboundDamageEventPacket} spear damage), or Full-auto arms a
 *       kinetic charge dive on a valid target.</li>
 *   <li>PENDING: the target is queued until {@link SlotSelection} is free or
 *       {@code OWNERSHIP_WAIT_TICKS} expires.</li>
 *   <li>CHARGING (Full auto): swaps to a {@code KINETIC_WEAPON} spear, holds right-click
 *       while aiming at the target, and waits for kinetic contact.</li>
 *   <li>WAITING_MACE: releases any active spear charge, optionally un-equips Elytra for
 *       a chestplate if enabled, and holds within {@code smashWindow} until the player is
 *       falling past the smash threshold, in Mace reach, and passing raycast (breaking a
 *       raised shield with an axe first if enabled).</li>
 *   <li>RESTORE: restores the original hotbar slot (and Elytra if swapped), releases
 *       {@link SlotSelection}, and applies the combo cooldown.</li>
 * </ol>
 */
public final class SpearMaceModule extends Module implements PlacedHudElement {
    private final HudPlacement placement = new HudPlacement(0.5f, 0.78f, false).withCenterSnap();
    private enum Phase {
        IDLE, CHARGING, WAITING_MACE, STRUCK
    }

    private enum StrikeResult {
        WAITING, STRUCK, FAILED
    }

    private static final byte KINETIC_HIT_EVENT = 2;
    private static final Random RANDOM = new Random();
    private static final int ROTATION_PRIORITY = 2;
    private static final int RETRY_COOLDOWN_TICKS = 10;
    private static final int OWNERSHIP_WAIT_TICKS = 10;
    private static final int CHARGE_TIMEOUT_TICKS = 40;
    private static final int CHEST_MENU_SLOT = 6;
    private static final double MIN_SMASH_FALL = MaceItem.SMASH_ATTACK_FALL_THRESHOLD + 0.01;

    private final ModeSetting mode = addSetting(new ModeSetting("Mode", "Follow-up", "Follow-up", "Full auto"));
    private final IntSetting startDelay = addSetting(new IntSetting("Start delay", 15, 0, 40));
    private final IntSetting maceDelay = addSetting(new IntSetting("Mace delay", 0, 0, 20));
    private final IntSetting fallDistance = addSetting(new IntSetting("Fall distance", 2, 1, 10));
    private final IntSetting smashWindow = addSetting(new IntSetting("Smash window", 20, 1, 60));
    private final BooleanSetting shieldBreaker = addSetting(new BooleanSetting("Shield breaker", true));
    private final IntSetting shieldSwitchDelay = addSetting(new IntSetting("Shield switch delay", 1, 0, 10));
    private final BooleanSetting swapChestplate = addSetting(new BooleanSetting("Swap chestplate", false));
    private final BooleanSetting autoGrab = addSetting(new BooleanSetting("Auto grab", true));
    private final BooleanSetting humanize = addSetting(new BooleanSetting("Humanize", true));
    private final BooleanSetting autoRepeat = addSetting(new BooleanSetting("Auto repeat", true));
    private final IntSetting range = addSetting(new IntSetting("Range", 6, 1, 6));
    private final IntSetting fov = addSetting(new IntSetting("FOV", 360, 10, 360));
    private final RaycastSetting raycast = addSetting(new RaycastSetting());
    private final ModeSetting aimMode = addSetting(new ModeSetting("Aim mode", "Multipoint", "Multipoint", "Head"));
    private final IntSetting swapBackDelay = addSetting(new IntSetting("Swap back delay", 2, 1, 20));
    private final IntSetting cooldown = addSetting(new IntSetting("Cooldown", 5, 0, 40));
    private final BooleanSetting showIndicator = addSetting(new BooleanSetting("Show indicator", true));
    private final RotationSettings rotations = new RotationSettings(this::addSetting);

    private Phase phase = Phase.IDLE;
    private Player pendingTarget;
    private LocalPlayer pendingPlayer;
    private long pendingTick = -1;
    private long pendingKineticTick = -1;
    private long lastChargeUseTick = -1;

    private Player comboTarget;
    private Player seenTarget;
    private long targetSeenTick;
    private LocalPlayer swappedPlayer;
    private int originalSlot = -1;
    private int selectedSlot = -1;
    private boolean holdingUse;
    private boolean suppressHeldUse;
    private boolean swappedElytra;
    private boolean shieldHit;
    private boolean airborneSeen;

    private long ticks;
    private long chargeStartTick;
    private long maceDue;
    private long smashDeadline;
    private long restoreTick;
    private long retryTick;
    private long nextComboTick;
    private long slotChangedTick = -999;
    private Player lastComboTarget;

    public SpearMaceModule() {
        super("Spear Mace Double Tap",
                "Detects a Spear Charge (kinetic) hit and follows up with a falling Mace smash.",
                Category.COMBAT);
        shieldSwitchDelay.visibleWhen(shieldBreaker::get);
        autoRepeat.visibleWhen(this::fullAuto);
    }

    private boolean fullAuto() {
        return "Full auto".equals(mode.get());
    }

    @Override
    protected void onDisable() {
        var client = Minecraft.getInstance();
        releaseUseKey(client);
        suppressHeldUse = false;
        restore(client);
        dropPending();
        comboTarget = null;
        lastComboTarget = null;
        SaturnClient.ROTATIONS.clear();
    }

    // ------------------------------------------------------------- per-tick upkeep

    public void tickSwap(Minecraft client) {
        ticks++;
        var use = client.options.keyUse;
        if (!use.isDown() || ((KeyMappingAccessor) use).saturn$getPendingClicks() > 0) {
            suppressHeldUse = false;
        }
        var player = client.player;
        if (player != null && isChargingSpear(player)) {
            lastChargeUseTick = ticks;
        }
        if (phase == Phase.IDLE || originalSlot < 0) {
            return;
        }
        if (!isCurrentSwap(client) || !swappedPlayer.isAlive()) {
            restore(client);
            return;
        }
        if (phase == Phase.STRUCK && ticks >= restoreTick) {
            restore(client);
            return;
        }
        if (phase == Phase.WAITING_MACE) {
            if (!swappedPlayer.onGround()) {
                airborneSeen = true;
            }
            if (ticks >= smashDeadline || (airborneSeen && swappedPlayer.onGround())) {
                retryTick = ticks + RETRY_COOLDOWN_TICKS;
                restore(client);
            }
        }
    }

    @Override
    public void tick(Minecraft client) {
        if (client.player == null || client.level == null) {
            return;
        }
        if (phase == Phase.STRUCK) {
            return;
        }
        Player target = comboTarget != null ? comboTarget : pendingTarget;
        if (target == null && fullAuto() && canAct(client) && canAutoChargeNow(client)) {
            target = findTarget(client);
        }
        if (target == null || !validTarget(client, target)) {
            return;
        }
        SaturnClient.TARGETS.report(target);
        var eyes = client.player.getEyePosition();
        var aim = aimPoint(target, eyes);
        rotations.request(client, RotationUtils.lookAt(eyes, aim), ROTATION_PRIORITY);
    }

    @Override
    public void tickInput(Minecraft client) {
        var player = client.player;
        if (player == null || client.level == null || client.gameMode == null) {
            return;
        }

        if (pendingKineticTick >= 0) {
            if (ticks - pendingKineticTick <= 1 && pendingTarget == null && phase == Phase.IDLE) {
                Player fallback = findKineticHitTarget(client);
                if (fallback != null) {
                    queueFollowUp(client, fallback);
                }
            }
            pendingKineticTick = -1;
        }

        if (phase == Phase.IDLE) {
            if (pendingTarget != null) {
                tryBeginFollowUp(client);
            } else if (fullAuto()) {
                tryBeginFullAuto(client);
            }
            return;
        }

        if (phase == Phase.CHARGING) {
            tickCharging(client);
            return;
        }

        if (phase == Phase.WAITING_MACE) {
            tickWaitingMace(client);
        }
    }

    // ------------------------------------------------------------------ idle phase

    private void tryBeginFollowUp(Minecraft client) {
        if (!pendingAlive(client) || !validTarget(client, pendingTarget)
                || ticks >= pendingTick + OWNERSHIP_WAIT_TICKS) {
            dropPending();
            return;
        }
        if (!canAct(client) || SlotSelection.isOwned() || ticks < nextComboTick || ticks < retryTick) {
            return;
        }
        if (!maceAvailable(client)) {
            dropPending();
            return;
        }
        beginWaitingMace(client, pendingTarget);
    }

    private void tryBeginFullAuto(Minecraft client) {
        if (!canAct(client) || SlotSelection.isOwned() || ticks < nextComboTick || ticks < retryTick
                || !canAutoChargeNow(client) || client.player.isUsingItem() || client.player.isHandsBusy()) {
            return;
        }
        Player target = findTarget(client);
        if (target == null) {
            seenTarget = null;
            return;
        }
        // Grace period after a target appears: never machine-fire the instant a duel loads.
        if (target != seenTarget) {
            seenTarget = target;
            targetSeenTick = ticks;
        }
        if (ticks - targetSeenTick < startDelay.get()) {
            return;
        }
        if (!autoRepeat.get() && target == lastComboTarget
                || !maceAvailable(client) || !spearAvailable(client)) {
            return;
        }
        var inventory = client.player.getInventory();
        int spear = findChargeSpear(client);
        if (spear < 0 || !SlotSelection.begin(this, inventory)) {
            return;
        }
        swappedPlayer = client.player;
        originalSlot = inventory.getSelectedSlot();
        selectedSlot = spear;
        comboTarget = target;
        shieldHit = false;
        airborneSeen = !client.player.onGround();
        dropPending();

        if (!AttributeSwap.swap(client, spear)
                || !(client.gameMode.useItem(client.player, InteractionHand.MAIN_HAND) instanceof InteractionResult.Success)) {
            retryTick = ticks + RETRY_COOLDOWN_TICKS;
            restore(client);
            return;
        }
        holdingUse = true;
        client.options.keyUse.setDown(true);
        chargeStartTick = ticks;
        lastChargeUseTick = ticks;
        phase = Phase.CHARGING;
    }

    private void beginWaitingMace(Minecraft client, Player target) {
        var player = client.player;
        var inventory = player.getInventory();
        if (!SlotSelection.begin(this, inventory)) {
            return;
        }
        swappedPlayer = player;
        originalSlot = selectedSlot = inventory.getSelectedSlot();
        comboTarget = target;
        shieldHit = false;
        airborneSeen = !player.onGround();
        dropPending();

        releaseActiveSpear(client);
        suppressHeldUse = client.options.keyUse.isDown();
        enterWaitingMace(client);
    }

    private void enterWaitingMace(Minecraft client) {
        releaseUseKey(client);
        phase = Phase.WAITING_MACE;
        maceDue = ticks + maceDelay.get() + (humanize.get() ? RANDOM.nextInt(2) : 0);
        smashDeadline = maceDue + smashWindow.get();
    }

    // -------------------------------------------------------------- charging phase

    private void tickCharging(Minecraft client) {
        var player = client.player;
        if (!canAct(client) || player.isHandsBusy()
                || player.containerMenu != player.inventoryMenu
                || !validTarget(client, comboTarget)
                || ticks >= chargeStartTick + CHARGE_TIMEOUT_TICKS) {
            retryTick = ticks + RETRY_COOLDOWN_TICKS;
            restore(client);
            return;
        }
        if (!player.isUsingItem() || !isKineticSpear(player.getUseItem())) {
            // Player released or charge ended without confirmed hit: abort cleanly.
            retryTick = ticks + RETRY_COOLDOWN_TICKS;
            restore(client);
            return;
        }
        client.options.keyUse.setDown(true);
        holdingUse = true;
        lastChargeUseTick = ticks;
    }

    // --------------------------------------------------------- waiting-mace phase

    private void tickWaitingMace(Minecraft client) {
        var player = client.player;
        if (!canAct(client) || player.isHandsBusy()
                || player.containerMenu != player.inventoryMenu
                || ticks < retryTick || !validTarget(client, comboTarget)) {
            retryTick = ticks + RETRY_COOLDOWN_TICKS;
            restore(client);
            return;
        }

        if (isChargingSpear(player)) {
            releaseActiveSpear(client);
        } else if (player.isUsingItem()) {
            // Don't interrupt unrelated item use (e.g. eating) if it somehow started.
            return;
        }

        if (ticks < maceDue) {
            return;
        }

        if (swapChestplate.get() && player.isFallFlying() && !swappedElytra) {
            tryUnequipElytra(client);
        }

        if (!canSmash(player)) {
            return;
        }

        if (shieldBreaker.get() && !shieldHit && ShieldBlockUtils.wouldBlockAttack(client, comboTarget)) {
            int axe = InventoryUtils.findHotbar(player.getInventory(), stack -> stack.is(ItemTags.AXES));
            if (axe >= 0) {
                switch (tryWeaponStrike(client, axe, comboTarget)) {
                    case WAITING -> {
                        return;
                    }
                    case FAILED -> {
                        retryTick = ticks + RETRY_COOLDOWN_TICKS;
                        restore(client);
                        return;
                    }
                    case STRUCK -> {
                        shieldHit = true;
                        maceDue = ticks + shieldSwitchDelay.get();
                        smashDeadline = Math.max(smashDeadline, maceDue + smashWindow.get());
                        return;
                    }
                }
            }
        }

        int mace = InventoryUtils.findHotbar(player.getInventory(), stack -> stack.is(Items.MACE));
        if (mace < 0 || !AttackUtils.canAttack(client, comboTarget)) {
            retryTick = ticks + RETRY_COOLDOWN_TICKS;
            restore(client);
            return;
        }

        switch (tryWeaponStrike(client, mace, comboTarget)) {
            case WAITING -> {
            }
            case FAILED -> {
                retryTick = ticks + RETRY_COOLDOWN_TICKS;
                restore(client);
            }
            case STRUCK -> {
                phase = Phase.STRUCK;
                restoreTick = ticks + swapBackDelay.get();
            }
        }
    }

    private StrikeResult tryWeaponStrike(Minecraft client, int slot, Player target) {
        var player = client.player;
        ItemStack weapon = player.getInventory().getItem(slot);
        if (!inWeaponRange(player, weapon, target)) {
            return StrikeResult.WAITING;
        }
        if (selectedSlot != slot) {
            if (!AttributeSwap.swap(client, slot)) {
                return StrikeResult.FAILED;
            }
            selectedSlot = slot;
            slotChangedTick = ticks;
            // Never send the attack on the same tick as the carried-item change.
            return StrikeResult.WAITING;
        }
        if (humanize.get()) {
            if (ticks - slotChangedTick < 1) {
                return StrikeResult.WAITING;
            }
            // Flag magnet: attacks while the vanilla charge is still refilling.
            if (player.getAttackStrengthScale(0) < 0.9f) {
                return StrikeResult.WAITING;
            }
        }
        if (!raycastPasses(client, target)) {
            return StrikeResult.WAITING;
        }
        return AttackUtils.attack(client, target) ? StrikeResult.STRUCK : StrikeResult.FAILED;
    }

    // ------------------------------------------------------------------ restore

    private void restore(Minecraft client) {
        releaseUseKey(client);
        if (originalSlot < 0) {
            phase = Phase.IDLE;
            return;
        }
        var player = client.player;
        if (player != null && player == swappedPlayer && player.level() == swappedPlayer.level()
                && isChargingSpear(player) && client.gameMode != null) {
            client.gameMode.releaseUsingItem(player);
        }
        if (swappedElytra && player != null && player == swappedPlayer && player.level() == swappedPlayer.level()
                && !player.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA)) {
            swapChestItem(client, SpearMaceModule::usableElytra);
        }
        if (isCurrentSwap(client)) {
            AttributeSwap.swap(client, originalSlot);
            selectedSlot = originalSlot;
        }
        SlotSelection.complete(this, -1);
        swappedPlayer = null;
        originalSlot = selectedSlot = -1;
        swappedElytra = false;
        shieldHit = false;
        airborneSeen = false;
        chargeStartTick = 0;
        maceDue = 0;
        smashDeadline = 0;
        restoreTick = 0;
        lastComboTarget = comboTarget;
        comboTarget = null;
        phase = Phase.IDLE;
        nextComboTick = Math.max(nextComboTick, ticks + cooldown.get());
    }

    private void releaseActiveSpear(Minecraft client) {
        var player = client.player;
        if (player != null && client.gameMode != null && isChargingSpear(player)) {
            client.gameMode.releaseUsingItem(player);
        }
        releaseUseKey(client);
    }

    private void releaseUseKey(Minecraft client) {
        if (holdingUse) {
            client.options.keyUse.setDown(false);
            holdingUse = false;
        }
    }

    // ------------------------------------------------------------------- helpers

    private void onKineticHitDetected(Minecraft client, Player explicitTarget) {
        if (!isEnabled() || client.player == null || client.level == null) {
            return;
        }
        if (phase == Phase.CHARGING) {
            Player hit = explicitTarget != null && validTarget(client, explicitTarget)
                    ? explicitTarget : comboTarget;
            if (hit != null && validTarget(client, hit)) {
                comboTarget = hit;
                SaturnClient.TARGETS.report(hit);
                releaseActiveSpear(client);
                enterWaitingMace(client);
            }
            return;
        }
        if (phase != Phase.IDLE || pendingTarget != null || originalSlot >= 0
                || ticks < nextComboTick || ticks < retryTick) {
            return;
        }
        if (explicitTarget != null) {
            queueFollowUp(client, explicitTarget);
        } else {
            pendingKineticTick = ticks;
        }
    }

    private void queueFollowUp(Minecraft client, Player target) {
        if (!validTarget(client, target) || pendingTarget != null || phase != Phase.IDLE) {
            return;
        }
        SaturnClient.TARGETS.report(target);
        pendingTarget = target;
        pendingPlayer = client.player;
        pendingTick = ticks;
        pendingKineticTick = -1;
    }

    private Player findKineticHitTarget(Minecraft client) {
        var player = client.player;
        if (player == null || client.level == null) {
            return null;
        }
        var eyes = player.getEyePosition();
        Rotation look = rotations.current(client);
        EntityHitResult rayHit = RotationRaycast.entities(look, range.get(),
                entity -> entity instanceof Player other && validTarget(client, other));
        if (rayHit != null && rayHit.getEntity() instanceof Player aimed) {
            return aimed;
        }
        return TargetFinder.nearest(client, raycast.target(),
                target -> validTarget(client, target) && inCone(player, target),
                target -> {
                    double dist = TargetFinder.hitboxDistanceSqr(eyes, target);
                    return target.hurtTime >= 8 ? dist * 0.25 : dist;
                });
    }

    private boolean maceAvailable(Minecraft client) {
        return ensureHotbar(client, stack -> stack.is(Items.MACE));
    }

    private boolean spearAvailable(Minecraft client) {
        return ensureHotbar(client, SpearMaceModule::isKineticSpear);
    }

    private boolean ensureHotbar(Minecraft client, Predicate<ItemStack> matches) {
        var inventory = client.player.getInventory();
        if (InventoryUtils.findHotbar(inventory, matches) >= 0) {
            return true;
        }
        if (!autoGrab.get()) {
            return false;
        }
        int stored = InventoryUtils.findInventory(inventory, matches);
        int empty = InventoryUtils.findHotbar(inventory, ItemStack::isEmpty);
        return stored >= 0 && empty >= 0
                && InventoryUtils.swapPlayerInventoryItem(client, stored, empty);
    }

    private int findChargeSpear(Minecraft client) {
        return InventoryUtils.findHotbar(client.player.getInventory(), SpearMaceModule::isKineticSpear);
    }

    private static boolean isKineticSpear(ItemStack stack) {
        return stack != null && !stack.isEmpty()
                && stack.is(ItemTags.SPEARS)
                && stack.has(DataComponents.KINETIC_WEAPON);
    }

    private static boolean isChargingSpear(LocalPlayer player) {
        return player != null && player.isUsingItem() && isKineticSpear(player.getUseItem());
    }

    private boolean recentlyCharged(LocalPlayer player) {
        int grace = Math.max(4, Targets.latencyTicks(Minecraft.getInstance()) + 3);
        return isChargingSpear(player) || (lastChargeUseTick >= 0 && ticks - lastChargeUseTick <= grace);
    }

    private boolean canAutoChargeNow(Minecraft client) {
        var player = client.player;
        return player != null && (!player.onGround() || player.isFallFlying() || player.isSprinting());
    }

    private boolean canSmash(LocalPlayer player) {
        double requiredFall = Math.max(MIN_SMASH_FALL, fallDistance.get());
        return !player.onGround()
                && !player.isFallFlying()
                && player.fallDistance >= requiredFall
                && player.getDeltaMovement().y < 0;
    }

    private static boolean inWeaponRange(LocalPlayer player, ItemStack weapon, Player target) {
        var attackRange = weapon.get(DataComponents.ATTACK_RANGE);
        return attackRange != null
                ? attackRange.isInRange(player, target.getBoundingBox(), 0)
                : player.isWithinEntityInteractionRange(target, 0);
    }

    private boolean raycastPasses(Minecraft client, Player target) {
        Rotation rotation = rotations.current(client);
        var hit = raycast.target()
                ? EnemyRaycast.trace(client, target, rotation)
                : RotationRaycast.traceHeldItem(rotation, 1);
        return hit instanceof EntityHitResult entityHit && entityHit.getEntity() == target;
    }

    private void tryUnequipElytra(Minecraft client) {
        if (swapChestItem(client, SpearMaceModule::isChestplate)) {
            swappedElytra = true;
        }
    }

    private boolean swapChestItem(Minecraft client, Predicate<ItemStack> predicate) {
        var player = client.player;
        if (player == null || client.gameMode == null || player.isUsingItem() || player.isHandsBusy()) {
            return false;
        }
        var inventory = player.getInventory();
        int slot = InventoryUtils.findHotbar(inventory, predicate);
        if (slot < 0) {
            return false;
        }
        if (slot != inventory.getSelectedSlot() && quiet(player) && player.containerMenu == player.inventoryMenu) {
            client.gameMode.handleContainerInput(player.inventoryMenu.containerId,
                    CHEST_MENU_SLOT, slot, ContainerInput.SWAP, player);
            return true;
        }
        int previous = selectedSlot;
        if (!AttributeSwap.swap(client, slot)) {
            return false;
        }
        selectedSlot = slot;
        var animation = player.getMainHandItem().getInteractAnimation();
        if (client.gameMode.useItem(player, InteractionHand.MAIN_HAND) instanceof InteractionResult.Success success) {
            if (success.swingSource() == InteractionResult.SwingSource.PREDICTED) {
                player.swing(InteractionHand.MAIN_HAND, animation, false);
            }
            player.itemUsed(InteractionHand.MAIN_HAND);
        }
        if (previous >= 0 && previous != slot && AttributeSwap.swap(client, previous)) {
            selectedSlot = previous;
        }
        return true;
    }

    private static boolean quiet(LocalPlayer player) {
        var sent = ((LocalPlayerInputAccess) player).saturn$lastSentInput();
        return !player.isSprinting() && !player.isShiftKeyDown() && !sent.shift()
                && !sent.forward() && !sent.backward() && !sent.left() && !sent.right();
    }

    private static boolean isChestplate(ItemStack stack) {
        return stack.is(ItemTags.CHEST_ARMOR) && !stack.is(Items.ELYTRA);
    }

    private static boolean usableElytra(ItemStack stack) {
        return stack.is(Items.ELYTRA) && LivingEntity.canGlideUsing(stack, EquipmentSlot.CHEST);
    }

    private boolean canAct(Minecraft client) {
        return Gameplay.canAct(client) && client.gameMode != null;
    }

    private boolean validTarget(Minecraft client, Player target) {
        return target != null && target.isAlive() && target.level() == client.level
                && TargetFinder.eligible(client, target, raycast.target())
                && TargetFinder.hitboxDistanceSqr(client.player.getEyePosition(), target) <= range.get() * range.get();
    }

    private boolean inCone(LocalPlayer player, Player target) {
        var eyes = player.getEyePosition();
        return Math.abs(RotationUtils.yawDifference(player.getYRot(),
                RotationUtils.lookAt(eyes, aimPoint(target, eyes)).yaw())) <= fov.get() / 2f;
    }

    private Player findTarget(Minecraft client) {
        var eyes = client.player.getEyePosition();
        return TargetFinder.nearest(client, raycast.target(),
                target -> TargetFinder.hitboxDistanceSqr(eyes, target) <= range.get() * range.get()
                        && inCone(client.player, target),
                target -> TargetFinder.hitboxDistanceSqr(eyes, target));
    }

    private Vec3 aimPoint(Player target, Vec3 eyes) {
        return AttackUtils.aimPoint(target, eyes, "Head".equals(aimMode.get()), 0);
    }

    private boolean pendingAlive(Minecraft client) {
        return pendingPlayer != null && client.player == pendingPlayer
                && client.level == pendingPlayer.level();
    }

    private void dropPending() {
        pendingTarget = null;
        pendingPlayer = null;
        pendingTick = -1;
        pendingKineticTick = -1;
    }

    private boolean isCurrentSwap(Minecraft client) {
        return swappedPlayer != null && client.player == swappedPlayer && client.level == swappedPlayer.level()
                && SlotSelection.owns(this, swappedPlayer.getInventory())
                && swappedPlayer.getInventory().getSelectedSlot() == selectedSlot;
    }

    // -------------------------------------------------------------------- events

    @EventHandler(priority = 60)
    private void onIncomingPacket(IncomingPacketEvent event) {
        if (!isEnabled()) {
            return;
        }
        var client = Minecraft.getInstance();
        var player = client.player;
        if (player == null || client.level == null) {
            return;
        }
        if (event.packet() instanceof ClientboundDamageEventPacket damage) {
            if ((damage.sourceCauseId() == player.getId() || damage.sourceDirectId() == player.getId())
                    && damage.sourceType().is(DamageTypes.SPEAR)
                    && (phase == Phase.CHARGING || recentlyCharged(player))) {
                if (client.level.getEntity(damage.entityId()) instanceof Player victim) {
                    onKineticHitDetected(client, victim);
                }
            }
            return;
        }
        if (event.packet() instanceof ClientboundEntityEventPacket entityEvent
                && entityEvent.getEventId() == KINETIC_HIT_EVENT
                && ((EntityEventPacketAccessor) entityEvent).saturn$entityId() == player.getId()
                && (phase == Phase.CHARGING || recentlyCharged(player))) {
            onKineticHitDetected(client, null);
        }
    }

    @EventHandler(priority = 60)
    private void onManualUse(ManualUseEvent event) {
        if (isEnabled() && (phase == Phase.WAITING_MACE || phase == Phase.STRUCK || suppressHeldUse)) {
            event.cancel();
        }
    }

    @Override
    public void render(Minecraft client, net.minecraft.client.gui.GuiGraphicsExtractor graphics) {
        if (!showIndicator.get()) {
            return;
        }
        String text = indicatorText(client);
        if (text == null) {
            return;
        }
        try (Renderer2D r = new Renderer2D(graphics, TextRenderer.Font.INTER)) {
            float size = 8;
            float width = r.text.measure(text, size).width();
            float height = r.text.lineHeight(size);
            placement.clearSize();
            placement.updateAnchored(client, width, height, height);
            r.text.draw(text, placement.x(), placement.y(), size, 0xFFFFFFFF, true);
        }
    }

    @Override
    public HudPlacement placement() {
        return placement;
    }

    private String indicatorText(Minecraft client) {
        if (phase == Phase.STRUCK) {
            return "MACE OFF";
        }
        if (phase == Phase.CHARGING) {
            return "CHARGING SPEAR";
        }
        if (phase == Phase.WAITING_MACE && comboTarget != null) {
            if (shieldHit) {
                return "SHIELD BROKEN - MACE SOON";
            }
            if (ticks < maceDue) {
                return String.format(Locale.ROOT, "MACE IN %.1fs", Math.max(0, maceDue - ticks) / 20f);
            }
            var player = client.player;
            if (player != null) {
                if (!canSmash(player)) {
                    return "WAITING FOR SMASH";
                }
                int mace = InventoryUtils.findHotbar(player.getInventory(), stack -> stack.is(Items.MACE));
                if (mace >= 0 && !inWeaponRange(player, player.getInventory().getItem(mace), comboTarget)) {
                    return "WAITING FOR REACH";
                }
            }
            return "MACE READY";
        }
        if (pendingTarget != null) {
            return "SPEAR HIT - QUEUED";
        }
        return null;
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
