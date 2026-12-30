package dev.saturnclient.systems.modules.combat;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.events.AttackEvent;
import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.IncomingPacketEvent;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.settings.MillisecondsSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.systems.modules.player.TeamsModule;
import dev.saturnclient.utils.combat.Targets;
import dev.saturnclient.utils.player.AttributeSwap;
import dev.saturnclient.utils.player.Gameplay;
import dev.saturnclient.utils.player.InventoryUtils;
import dev.saturnclient.utils.player.SlotSelection;
import dev.saturnclient.utils.rotation.RotationSettings;
import dev.saturnclient.utils.rotation.RotationUtils;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Documented state machine (no bypass claims):
 * <ol>
 *   <li>DETECT: your axe connects with a blocking player, the victim's shield is
 *       disabled (entity status 30), or the shield-break sound plays nearby.</li>
 *   <li>PLAN: the victim's feet block and a clickable support face are resolved
 *       fresh every tick, so a moving target is still tracked.</li>
 *   <li>AIM: a silent rotation is requested; the swap waits until the rotation is
 *       applied (or the aim budget expires).</li>
 *   <li>SWAP on one tick, PLACE on the next, RESTORE on the tick after — the three
 *       actions are deliberately never sent in the same tick.</li>
 * </ol>
 */
public final class StunCobModule extends Module {
    private static final byte STATUS_SHIELD_DISABLED = 30;
    private static final int RETRY_COOLDOWN_TICKS = 8;
    private static final int MAX_PLAN_ATTEMPTS = 6;
    private static final int MAX_STAGE_WAIT_TICKS = 4;

    private final IntSetting range = addSetting(new IntSetting("Range", 5, 2, 6));
    private final BooleanSetting onlyMyHits = addSetting(new BooleanSetting("Only my hits", true));
    private final MillisecondsSetting delay = addSetting(new MillisecondsSetting("Delay", 40, 0, 500));
    private final BooleanSetting rotate = addSetting(new BooleanSetting("Rotate", true));
    private final BooleanSetting swapBack = addSetting(new BooleanSetting("Swap back", true));
    private final BooleanSetting ignoreFriends = addSetting(new BooleanSetting("Ignore friends", true));
    private final IntSetting maxAimTicks = addSetting(new IntSetting("Max aim ticks", 2, 1, 20));
    private final RotationSettings rotations = new RotationSettings(this::addSetting);

    private Player lastHit;
    private long lastHitAt;
    private Player axeVictim;
    private long axeVictimAt;

    private Player pendingTarget;
    private long readyAt;
    private long ticks;
    private long retryTick;
    private int planAttempts;

    private BlockHitResult aimHit;
    private Vec3 aimPoint;
    private int aimTicks;

    /** 0 = idle, 1 = slot swapped (place next tick), 2 = placed (restore next tick). */
    private int stage;
    private long stageTick;
    private int stageWait;
    private int originalSlot = -1;

    public StunCobModule() {
        super("Stun Cobweb", "Places a cobweb at the feet of anyone whose shield just broke, trapping them while they cannot block.", Category.COMBAT);
    }

    @Override
    protected void onDisable() {
        abort(Minecraft.getInstance());
        axeVictim = null;
    }

    @Override
    public void tick(Minecraft client) {
        var player = client.player;
        if (player == null || client.level == null || client.gameMode == null) {
            abort(client);
            return;
        }
        if (SaturnClient.MODULES.get(dev.saturnclient.systems.modules.render.FreecamModule.class).isEnabled()) {
            abort(client);
            pendingTarget = null;
            return;
        }

        tickAxeVictim(client);

        if (stage == 2) {
            if (ticks < stageTick + 1) {
                return;
            }
            finish(client);
            return;
        }
        if (stage == 1) {
            if (ticks < stageTick + 1) {
                return;
            }
            place(client);
            return;
        }

        if (pendingTarget == null) {
            return;
        }
        if (!validTarget(client, pendingTarget)) {
            pendingTarget = null;
            aimHit = null;
            return;
        }
        if (System.currentTimeMillis() < readyAt || ticks < retryTick) {
            return;
        }

        // Re-plan against the victim's current position on every tick so a moving
        // target is still caught instead of the block they stood on when hit.
        if (!plan(client)) {
            if (++planAttempts > MAX_PLAN_ATTEMPTS) {
                pendingTarget = null;
                planAttempts = 0;
            }
            readyAt = System.currentTimeMillis() + 50;
            return;
        }
        planAttempts = 0;

        if (rotate.get() && Gameplay.canAct(client) && !player.isUsingItem() && !player.isHandsBusy()) {
            rotations.request(client, RotationUtils.lookAt(player.getEyePosition(), aimPoint), 6);
            aimTicks++;
            if (!rotationReady(client) && aimTicks < maxAimTicks.get()) {
                return;
            }
        }
        swap(client);
    }

    private void tickAxeVictim(Minecraft client) {
        if (axeVictim == null) {
            return;
        }
        long since = System.currentTimeMillis() - axeVictimAt;
        if (!axeVictim.isBlocking() && since > 30) {
            trigger(client, axeVictim);
            axeVictim = null;
        } else if (since > 400) {
            axeVictim = null;
        }
    }

    private boolean validTarget(Minecraft client, Player target) {
        var player = client.player;
        return player != null && target != null && target != player
                && target.isAlive() && !target.isRemoved() && target.level() == client.level
                && player.distanceToSqr(target) <= (range.get() + 2.0) * (range.get() + 2.0);
    }

    private boolean rotationReady(Minecraft client) {
        var server = SaturnClient.ROTATIONS.serverRotation();
        if (server == null) {
            return aimTicks >= 1;
        }
        var want = RotationUtils.lookAt(client.player.getEyePosition(), aimPoint);
        return Math.abs(RotationUtils.yawDifference(server.yaw(), want.yaw())) <= 0.5f
                && Math.abs(server.pitch() - want.pitch()) <= 0.5f;
    }

    /** Resolves the feet block + support face for the victim's current position. */
    private boolean plan(Minecraft client) {
        var player = client.player;
        var target = pendingTarget;
        if (player == null || target == null) {
            return false;
        }
        var inventory = player.getInventory();
        if (InventoryUtils.findHotbar(inventory, stack -> stack.is(Items.COBWEB)) < 0) {
            return false;
        }
        if (SlotSelection.isOwned() && !SlotSelection.owns(this, inventory)) {
            return false;
        }
        BlockPos feet = BlockPos.containing(target.getX(), target.getY() + 0.1, target.getZ());
        BlockState state = client.level.getBlockState(feet);
        if (state.is(Blocks.COBWEB) || !state.canBeReplaced()) {
            return false;
        }
        BlockHitResult hit = support(client, feet);
        if (hit == null) {
            return false;
        }
        if (player.getEyePosition().distanceToSqr(hit.getLocation())
                > range.get() * (double) range.get()) {
            return false;
        }
        aimHit = hit;
        aimPoint = hit.getLocation();
        return true;
    }

    /** Tick N: only the hotbar switch goes out. */
    private void swap(Minecraft client) {
        var player = client.player;
        if (player == null) {
            return;
        }
        var inventory = player.getInventory();
        int web = InventoryUtils.findHotbar(inventory, stack -> stack.is(Items.COBWEB));
        if (web < 0 || !SlotSelection.begin(this, inventory)) {
            pendingTarget = null;
            return;
        }
        originalSlot = inventory.getSelectedSlot();
        if (originalSlot != web && !AttributeSwap.swap(client, web)) {
            abort(client);
            return;
        }
        stage = 1;
        stageTick = ticks;
        stageWait = 0;
    }

    /** Tick N+1: only the block interaction goes out. */
    private void place(Minecraft client) {
        var player = client.player;
        var target = pendingTarget;
        if (player == null || client.gameMode == null || target == null || !validTarget(client, target)) {
            abort(client);
            return;
        }
        if (player.isUsingItem() || player.isHandsBusy()) {
            if (++stageWait > MAX_STAGE_WAIT_TICKS) {
                abort(client);
            }
            return;
        }
        if (!plan(client)) {
            abort(client);
            return;
        }
        var result = client.gameMode.useItemOn(player, InteractionHand.MAIN_HAND, aimHit);
        if (result instanceof InteractionResult.Success success
                && success.swingSource() == InteractionResult.SwingSource.PREDICTED) {
            player.swing(InteractionHand.MAIN_HAND, player.getMainHandItem().getInteractAnimation(), false);
        }
        stage = 2;
        stageTick = ticks;
        stageWait = 0;
        pendingTarget = null;
        aimHit = null;
        aimPoint = null;
        aimTicks = 0;
        retryTick = ticks + RETRY_COOLDOWN_TICKS;
    }

    /** Tick N+2: restore the hotbar slot and clear the plan. */
    private void finish(Minecraft client) {
        var player = client.player;
        if (player != null && originalSlot >= 0 && swapBack.get()
                && player.getInventory().getSelectedSlot() != originalSlot) {
            AttributeSwap.swap(client, originalSlot);
        }
        SlotSelection.complete(this, -1);
        originalSlot = -1;
        stage = 0;
        stageWait = 0;
        aimHit = null;
        aimPoint = null;
        aimTicks = 0;
    }

    private void abort(Minecraft client) {
        finish(client);
        pendingTarget = null;
        planAttempts = 0;
        retryTick = ticks + RETRY_COOLDOWN_TICKS;
    }

    /** A solid face to click so the web lands in {@code feet}: the block below, else a side. */
    private BlockHitResult support(Minecraft client, BlockPos feet) {
        BlockPos below = feet.below();
        if (client.level.getBlockState(below).isFaceSturdy(client.level, below, Direction.UP)) {
            return new BlockHitResult(Vec3.atCenterOf(below).add(0, 0.5, 0), Direction.UP, below, false);
        }
        for (Direction dir : Direction.Plane.HORIZONTAL) {
            BlockPos side = feet.relative(dir);
            Direction face = dir.getOpposite();
            if (client.level.getBlockState(side).isFaceSturdy(client.level, side, face)) {
                var center = Vec3.atCenterOf(side).add(face.getStepX() * 0.5, face.getStepY() * 0.5, face.getStepZ() * 0.5);
                return new BlockHitResult(center, face, side, false);
            }
        }
        return null;
    }

    private void trigger(Minecraft client, Player target) {
        if (!isEnabled() || client.player == null || client.level == null
                || target == null || target == client.player
                || pendingTarget != null || stage != 0 || ticks < retryTick) {
            return;
        }
        if (!validTarget(client, target)) {
            return;
        }
        if (ignoreFriends.get() && SaturnClient.FRIENDS.isFriend(target)) {
            return;
        }
        if (Targets.bot(target) || SaturnClient.MODULES.get(TeamsModule.class).blocks(target)) {
            return;
        }
        if (onlyMyHits.get() && (target != lastHit || System.currentTimeMillis() - lastHitAt > 1500)) {
            return;
        }
        pendingTarget = target;
        planAttempts = 0;
        aimTicks = 0;
        readyAt = System.currentTimeMillis() + delay.get();
    }

    // ------------------------------------------------------------------ triggers

    @EventHandler(priority = 60)
    private void onAttack(AttackEvent event) {
        var client = Minecraft.getInstance();
        var entity = client.level == null ? null : client.level.getEntity(event.entityId());
        if (!(entity instanceof Player victim)) {
            return;
        }
        lastHit = victim;
        lastHitAt = System.currentTimeMillis();
        var player = client.player;
        if (player != null && victim.isBlocking()
                && player.getMainHandItem().is(net.minecraft.tags.ItemTags.AXES)) {
            axeVictim = victim;
            axeVictimAt = lastHitAt;
        }
    }

    @EventHandler(priority = 60)
    private void onIncomingPacket(IncomingPacketEvent event) {
        if (!isEnabled()) {
            return;
        }
        var client = Minecraft.getInstance();
        if (client.player == null || client.level == null) {
            return;
        }
        if (event.packet() instanceof ClientboundSoundPacket sound
                && sound.getSound() == SoundEvents.SHIELD_BREAK) {
            Player best = null;
            double bestDistance = 3.0 * 3.0;
            for (Player candidate : client.level.players()) {
                if (candidate == client.player) continue;
                double d = candidate.distanceToSqr(sound.getX(), sound.getY(), sound.getZ());
                if (d < bestDistance) {
                    bestDistance = d;
                    best = candidate;
                }
            }
            trigger(client, best);
        } else if (event.packet() instanceof ClientboundEntityEventPacket entityEvent
                && entityEvent.getEventId() == STATUS_SHIELD_DISABLED
                && client.level.getEntity(((dev.saturnclient.mixin.EntityEventPacketAccessor) entityEvent).saturn$entityId())
                        instanceof Player victim) {
            trigger(client, victim);
        }
    }

    @Override
    protected boolean alwaysListening() {
        return true;
    }

    @EventHandler(priority = 178)
    private void onPreTick(dev.saturnclient.events.PreTickEvent event) {
        if (event.client().player != null) {
            ticks++;
        }
    }
}
