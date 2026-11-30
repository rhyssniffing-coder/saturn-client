package dev.saturnclient.systems.modules.combat;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.events.AttackEvent;
import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.ManualUseEvent;
import dev.saturnclient.events.PreTickEvent;
import dev.saturnclient.events.TickBoundaryEvent;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.settings.MillisecondsSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.utils.combat.AttackUtils;
import dev.saturnclient.utils.combat.ShieldBlockUtils;
import dev.saturnclient.utils.combat.TargetFinder;
import dev.saturnclient.utils.combat.Targets;
import dev.saturnclient.utils.combat.WebCatchPrediction;
import dev.saturnclient.utils.player.AttributeSwap;
import dev.saturnclient.utils.player.Gameplay;
import dev.saturnclient.utils.player.InventoryUtils;
import dev.saturnclient.utils.player.SlotSelection;
import dev.saturnclient.utils.rotation.RotationRaycast;
import dev.saturnclient.utils.rotation.RotationUtils;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.concurrent.ThreadLocalRandom;

public final class StunCobModule extends Module {
    private static final int ROTATION_PRIORITY = 8;
    private static final double GRAVITY = 0.08;
    private static final double LIFT_VELOCITY = 0.42;
    private static final double PUSH_VELOCITY = 0.32;

    private final IntSetting range = addSetting(new IntSetting("Range", 3, 1, 6));
    private final IntSetting fov = addSetting(new IntSetting("FOV", 360, 0, 360));
    private final BooleanSetting shieldCheck = addSetting(new BooleanSetting("Shield check", true));
    private final MillisecondsSetting doubleClickDelay = addSetting(new MillisecondsSetting("Double-click delay", 50, 0, 500));
    private final MillisecondsSetting shieldBreakDelay = addSetting(new MillisecondsSetting("Shield break delay", 150, 0, 1000));
    private final MillisecondsSetting liftTime = addSetting(new MillisecondsSetting("Lift time", 400, 0, 2000));
    private final MillisecondsSetting webDelay = addSetting(new MillisecondsSetting("Web delay", 250, 0, 2000));
    private final IntSetting switchDelay = addSetting(new IntSetting("Switch delay", 1, 0, 10));
    private final MillisecondsSetting cooldown = addSetting(new MillisecondsSetting("Cooldown", 500, 0, 5000));
    private final BooleanSetting pauseOtherTraps = addSetting(new BooleanSetting("Pause other traps", true));
    private final BooleanSetting friendSafe = addSetting(new BooleanSetting("Friend safe", true));

    private enum Phase { IDLE, FIRST, SECOND, LIFT, WEB }

    private record Lift(AABB box, Vec3 velocity, int peakTicks, long endTick) {
    }

    private record WebTarget(BlockPos position, BlockHitResult hit, Vec3 aim) {
    }

    private Phase phase = Phase.IDLE;
    private Player target;
    private Lift lift;
    private WebTarget webTarget;
    private Player swappedPlayer;
    private int originalSlot = -1;
    private int selectedSlot = -1;
    private long ticks;
    private long tickBoundary;
    private long nextAttackTick;
    private long webAtTick;
    private long webReadyTick;
    private long webSwitchTick = -1;
    private long nextStartTick;
    private long placementBoundary = -1;
    private boolean restorePending;
    private boolean attackSwapFailed;

    public StunCobModule() {
        super("Stun Cob", "Breaks a shielding target's guard with a quick double axe hit, then traps the lifted target in a cobweb.", Category.COMBAT);
        friendSafe.visibleWhen(() -> false);
        pauseOtherTraps.visibleWhen(() -> false);
    }

    @Override
    protected void onDisable() {
        restore(Minecraft.getInstance());
        clearChain();
        SaturnClient.ROTATIONS.clear();
    }

    @Override
    public long delayRemaining() {
        if (!isEnabled() || phase != Phase.IDLE || ticks >= nextStartTick) return -1;
        return (nextStartTick - ticks) * 50L;
    }

    @Override
    public long delayLimit() {
        return cooldown.get();
    }

    @Override
    public void tick(Minecraft client) {
        if (!isEnabled() || !active(client)) {
            if (phase != Phase.IDLE) reset(client);
            return;
        }
        if (phase == Phase.IDLE) {
            if (!restorePending && ticks >= nextStartTick) begin(client);
            return;
        }
        if (phase == Phase.LIFT) {
            if (ticks > lift.endTick + 2) {
                reset(client);
                return;
            }
            if (ticks >= webAtTick) {
                var placement = findWebTarget(client);
                if (placement == null) {
                    reset(client);
                    return;
                }
                webTarget = placement;
                phase = Phase.WEB;
                SaturnClient.TARGETS.report(target);
                requestAim(client, placement.aim());
                webReadyTick = ticks + 1;
            }
        }
    }

    @Override
    public void tickInput(Minecraft client) {
        if (!isEnabled() || !active(client) || SlotSelection.isOwned() && !ownsSelection(client)) {
            if (phase != Phase.IDLE) reset(client);
            return;
        }
        if (phase == Phase.FIRST || phase == Phase.SECOND) {
            if (!ownsSelection(client) || !validTarget(client)) {
                reset(client);
                return;
            }
            if (phase == Phase.FIRST) {
                if (!swing(client)) return;
                phase = Phase.SECOND;
                nextAttackTick = ticks + shieldBreakTicks();
            } else if (ticks >= nextAttackTick) {
                if (!swing(client)) return;
                startLift(client);
            }
            return;
        }
        if (phase == Phase.WEB && webTarget != null) {
            placeWeb(client);
        }
    }

    private void begin(Minecraft client) {
        var player = client.player;
        var inventory = player.getInventory();
        int axe = InventoryUtils.findHotbar(inventory, stack -> stack.is(ItemTags.AXES));
        if (axe < 0 || InventoryUtils.findHotbar(inventory, Items.COBWEB) < 0) return;
        var candidate = findTarget(client);
        if (candidate == null) return;
        if (!SlotSelection.begin(this, inventory)) return;

        target = candidate;
        swappedPlayer = player;
        originalSlot = inventory.getSelectedSlot();
        selectedSlot = -1;
        phase = Phase.FIRST;
        SaturnClient.TARGETS.report(target);
        requestAim(client, aimPoint(client, target));
    }

    private Player findTarget(Minecraft client) {
        var player = client.player;
        double reach = Math.min(range.get(), player.entityInteractionRange());
        double maxDistance = reach * reach;
        var eyes = player.getEyePosition();
        return TargetFinder.nearest(client, false, candidate -> {
            if (!friendSafe.get() || !Targets.attackable(client, candidate)
                    || !TargetFinder.eligible(client, candidate, false)
                    || TargetFinder.hitboxDistanceSqr(eyes, candidate) > maxDistance) {
                return false;
            }
            var point = aimPoint(client, candidate);
            if (eyes.distanceToSqr(point) < 1.0e-8
                    || Math.abs(RotationUtils.yawDifference(player.getYRot(),
                            RotationUtils.lookAt(eyes, point).yaw())) > fov.get() / 2f) {
                return false;
            }
            return !shieldCheck.get() || ShieldBlockUtils.wouldBlockAttack(client, candidate);
        }, candidate -> TargetFinder.hitboxDistanceSqr(eyes, candidate));
    }

    // Mirrors Shieldbreaker: swap to the axe on the attack packet itself, not several ticks early.
    private void beforeAttack(Minecraft client, int entityId) {
        if (target == null || entityId != target.getId()
                || phase != Phase.FIRST && phase != Phase.SECOND) {
            return;
        }
        if (!ownsSelection(client)) {
            attackSwapFailed = true;
            return;
        }
        var inventory = client.player.getInventory();
        int axe = InventoryUtils.findHotbar(inventory, stack -> stack.is(ItemTags.AXES));
        if (axe < 0 || !AttributeSwap.swap(client, axe)) {
            attackSwapFailed = true;
            return;
        }
        selectedSlot = axe;
        if (inventory.getSelectedSlot() != axe || !SlotSelection.owns(this, inventory)) {
            attackSwapFailed = true;
        }
    }

    private boolean swing(Minecraft client) {
        attackSwapFailed = false;
        if (!validTarget(client) || !AttackUtils.attack(client, target)) {
            reset(client);
            return false;
        }
        if (attackSwapFailed) {
            reset(client, true);
            return false;
        }
        SaturnClient.TARGETS.report(target);
        return true;
    }

    // The lift is a local prediction only: no packets or entity positions are changed. The server still decides the real knockback.
    private void startLift(Minecraft client) {
        var player = client.player;
        Vec3 away = target.position().subtract(player.position());
        away = new Vec3(away.x, 0, away.z);
        if (away.lengthSqr() < 1.0e-8) {
            away = target.getLookAngle().scale(-1);
            away = new Vec3(away.x, 0, away.z);
        }
        if (away.lengthSqr() < 1.0e-8) away = new Vec3(1, 0, 0);
        Vec3 drift = target.getDeltaMovement().scale(0.25);
        Vec3 velocity = away.normalize().scale(PUSH_VELOCITY).add(drift).add(new Vec3(0, LIFT_VELOCITY, 0));
        int duration = ticks(liftTime.get());
        int peak = Math.min(ticks(webDelay.get()), duration);
        lift = new Lift(target.getBoundingBox(), velocity, peak, ticks + duration);
        webAtTick = ticks + peak;
        phase = Phase.LIFT;

        // Ownership stays with this module through the web placement so AutoWeb/AutoTrap
        // cannot change the held item between the two axe hits and the cobweb.
    }

    private WebTarget findWebTarget(Minecraft client) {
        if (lift == null || InventoryUtils.findHotbar(client.player.getInventory(), Items.COBWEB) < 0) return null;
        var eyes = client.player.getEyePosition();
        // Catch the cell the target's feet fall into. Predicting from the full body box lets a
        // head-height cell intersect the path, which makes the web go above the target.
        var body = lift.box();
        var feetBox = new AABB(body.minX, body.minY, body.minZ,
                body.maxX, body.minY + 0.05, body.maxZ);
        var path = WebCatchPrediction.path(feetBox, lift.velocity(), GRAVITY, lift.peakTicks());
        WebTarget best = null;
        double bestDistance = Double.POSITIVE_INFINITY;
        for (int index = 0; index < Math.min(3, path.size()); index++) {
            var step = path.get(index);
            var predicted = step.from().minmax(step.to());
            var minimum = BlockPos.containing(predicted.minX, predicted.minY, predicted.minZ);
            var maximum = BlockPos.containing(predicted.maxX - 1.0e-7, predicted.maxY - 1.0e-7, predicted.maxZ - 1.0e-7);
            for (var pos : BlockPos.betweenClosed(minimum, maximum)) {
                if (!client.player.isWithinBlockInteractionRange(pos, 0)
                        || !client.level.getBlockState(pos).canBeReplaced()
                        || !WebCatchPrediction.intersects(new AABB(pos), step)) {
                    continue;
                }
                var placement = webPlacement(client, pos);
                if (placement == null) continue;
                double distance = eyes.distanceToSqr(placement.aim());
                if (distance < bestDistance) {
                    best = placement;
                    bestDistance = distance;
                }
            }
        }
        return best;
    }

    private WebTarget webPlacement(Minecraft client, BlockPos pos) {
        var eyes = client.player.getEyePosition();
        WebTarget best = null;
        double bestDistance = Double.POSITIVE_INFINITY;
        for (var direction : Direction.values()) {
            var support = pos.relative(direction);
            var state = client.level.getBlockState(support);
            if (state.canBeReplaced() || state.getShape(client.level, support).isEmpty()) continue;
            var aim = Vec3.atCenterOf(pos).add(direction.getStepX() * 0.5,
                    direction.getStepY() * 0.5, direction.getStepZ() * 0.5);
            // The server checks the first block in the whole world at the sent rotation,
            // not just the support we want. A nearer block would make this a RotationPlace.
            var hit = RotationRaycast.blocks(RotationUtils.lookAt(eyes, aim),
                    client.player.blockInteractionRange(), ClipContext.Fluid.NONE);
            if (hit.getType() != HitResult.Type.BLOCK || !hit.getBlockPos().equals(support)
                    || hit.getDirection() != direction.getOpposite()
                    || !hit.getBlockPos().relative(hit.getDirection()).equals(pos)) {
                continue;
            }
            double distance = eyes.distanceToSqr(hit.getLocation());
            if (distance < bestDistance) {
                best = new WebTarget(pos.immutable(), hit, hit.getLocation());
                bestDistance = distance;
            }
        }
        return best;
    }

    private void placeWeb(Minecraft client) {
        if (!ensureWebSlot(client) || !validTarget(client)) {
            reset(client);
            return;
        }
        var player = client.player;
        var inventory = player.getInventory();
        if (inventory.getSelectedSlot() != selectedSlot || !SlotSelection.owns(this, inventory)) {
            reset(client);
            return;
        }
        if (webSwitchTick >= 0 && ticks - webSwitchTick < switchDelay.get()) return;
        if (ticks < webReadyTick) return;
        var rotation = SaturnClient.ROTATIONS.packetRotation();
        if (rotation == null) return;
        var hit = RotationRaycast.blocks(rotation, player.blockInteractionRange(), ClipContext.Fluid.NONE);
        if (!matches(webTarget, hit)) {
            reset(client);
            return;
        }

        var stack = player.getMainHandItem();
        int count = stack.getCount();
        var animation = stack.getInteractAnimation();
        var result = client.gameMode.useItemOn(player, InteractionHand.MAIN_HAND, hit);
        if (result instanceof InteractionResult.Success success
                && success.swingSource() == InteractionResult.SwingSource.PREDICTED) {
            player.swing(InteractionHand.MAIN_HAND, animation, false);
            if (!stack.isEmpty() && (stack.getCount() != count || player.hasInfiniteMaterials())) {
                player.itemUsed(InteractionHand.MAIN_HAND);
            }
        }
        // A use-item packet was actually sent. Restore only after the next tick boundary.
        reset(client, true);
    }

    private boolean ensureWebSlot(Minecraft client) {
        if (!ownsSelection(client)) return false;
        var inventory = client.player.getInventory();
        int web = InventoryUtils.findHotbar(inventory, Items.COBWEB);
        if (web < 0) return false;
        selectedSlot = web;
        if (inventory.getSelectedSlot() != web) {
            SlotSelection.select(this, inventory, web);
            SlotSelection.syncCarriedItem(client);
            webSwitchTick = ticks;
        }
        return inventory.getSelectedSlot() == web && SlotSelection.owns(this, inventory);
    }

    private boolean matches(WebTarget target, BlockHitResult hit) {
        return hit != null && hit.getType() == HitResult.Type.BLOCK
                && hit.getBlockPos().equals(target.hit().getBlockPos())
                && hit.getDirection() == target.hit().getDirection()
                && hit.getBlockPos().relative(hit.getDirection()).equals(target.position());
    }

    private void requestAim(Minecraft client, Vec3 aim) {
        var rotation = RotationUtils.lookAt(client.player.getEyePosition(), aim);
        SaturnClient.ROTATIONS.requestSilent(rotation, 180, ROTATION_PRIORITY);
    }

    private Vec3 aimPoint(Minecraft client, Player player) {
        return AttackUtils.aimPoint(player, client.player.getEyePosition(), false, 0);
    }

    private boolean validTarget(Minecraft client) {
        return friendSafe.get() && target != null && Targets.attackable(client, target)
                && TargetFinder.eligible(client, target, false) && inRange(client, target);
    }

    private boolean inRange(Minecraft client, Player player) {
        var eyes = client.player.getEyePosition();
        double reach = Math.min(range.get(), client.player.entityInteractionRange());
        return TargetFinder.hitboxDistanceSqr(eyes, player) <= reach * reach;
    }

    private boolean ownsSelection(Minecraft client) {
        return swappedPlayer != null && client.player == swappedPlayer && client.level == swappedPlayer.level()
                && SlotSelection.owns(this, swappedPlayer.getInventory());
    }

    private static boolean active(Minecraft client) {
        var player = client.player;
        return player != null && client.level != null && client.gameMode != null && player.isAlive()
                && !player.isSpectator() && !player.isHandsBusy() && Gameplay.canAct(client)
                && player.containerMenu == player.inventoryMenu;
    }

    private void restore(Minecraft client) {
        if (client.player != null && client.level != null && SlotSelection.owns(this, client.player.getInventory())) {
            SlotSelection.complete(this, originalSlot);
            SlotSelection.syncCarriedItem(client);
        }
        swappedPlayer = null;
        originalSlot = -1;
        selectedSlot = -1;
        restorePending = false;
    }

    private void reset(Minecraft client) {
        reset(client, false);
    }

    private void reset(Minecraft client, boolean deferRestore) {
        // Swapping the held item back in the same tick as a sent packet trips post-tick item-change
        // checks. Let the packet settle across a tick boundary before restoring.
        if (deferRestore && originalSlot >= 0 && ownsSelection(client)) {
            placementBoundary = tickBoundary;
            restorePending = true;
        } else {
            restore(client);
        }
        clearChain();
        nextStartTick = ticks + ticks(cooldown.get());
    }

    private void clearChain() {
        target = null;
        lift = null;
        webTarget = null;
        phase = Phase.IDLE;
        nextAttackTick = 0;
        webAtTick = 0;
        webReadyTick = 0;
        webSwitchTick = -1;
        attackSwapFailed = false;
        SaturnClient.ROTATIONS.clear();
    }

    private boolean allowManualUse(Minecraft client) {
        return !restorePending && (phase == Phase.IDLE || client.player == null
                || !SlotSelection.owns(this, client.player.getInventory()));
    }

    private long shieldBreakTicks() {
        int base = ticks(doubleClickDelay.get()) + ticks(shieldBreakDelay.get());
        int jitter = ticks(80);
        int offset = jitter > 0 ? ThreadLocalRandom.current().nextInt(-jitter, jitter + 1) : 0;
        return Math.max(1L, base + offset);
    }

    private static int ticks(int milliseconds) {
        return Math.max(0, Math.round(milliseconds / 50f));
    }

    @Override
    protected boolean alwaysListening() {
        return true;
    }

    @EventHandler(priority = 160)
    private void onPreTick(PreTickEvent event) {
        ticks++;
        if (!friendSafe.get()) friendSafe.setValue(true);
        if (!pauseOtherTraps.get()) pauseOtherTraps.setValue(true);
        if (isEnabled() && phase != Phase.IDLE && event.client().player != null && !active(event.client())) {
            reset(event.client());
        }
    }

    @EventHandler(priority = 70)
    private void onTickBoundary(TickBoundaryEvent event) {
        tickBoundary++;
        if (restorePending && tickBoundary > placementBoundary) restore(Minecraft.getInstance());
    }

    @EventHandler(priority = 65)
    private void onAttack(AttackEvent event) {
        beforeAttack(event.client(), event.entityId());
    }

    @EventHandler(priority = 30)
    private void onManualUse(ManualUseEvent event) {
        if (!allowManualUse(event.client())) event.cancel();
    }
}
