package dev.saturnclient.systems.modules.combat;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.events.AttackEvent;
import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.PreTickEvent;
import dev.saturnclient.events.TickBoundaryEvent;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.settings.MillisecondsSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.utils.combat.AttackUtils;
import dev.saturnclient.utils.combat.CombatCone;
import dev.saturnclient.utils.combat.CombatLabState;
import dev.saturnclient.utils.combat.ShieldBlockUtils;
import dev.saturnclient.utils.combat.TargetFinder;
import dev.saturnclient.utils.combat.Targets;
import dev.saturnclient.utils.player.AttributeSwap;
import dev.saturnclient.utils.player.Gameplay;
import dev.saturnclient.utils.player.InventoryUtils;
import dev.saturnclient.utils.player.SlotSelection;
import dev.saturnclient.utils.rotation.RotationUtils;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.player.Player;

/**
 * Separate stun chain: two axe hits on a shielding target, then a tick-boundary
 * slot restore. Local beta logic for reducing mechanical mismatches; no bypass
 * is claimed and no web placement is performed.
 */
public final class StunSlamModule extends Module {
    private static final int ROTATION_PRIORITY = 8;

    private final IntSetting range = addSetting(new IntSetting("Range", 3, 1, 6));
    private final IntSetting fov = addSetting(new IntSetting("FOV", 360, 0, 360));
    private final BooleanSetting shieldCheck = addSetting(new BooleanSetting("Shield check", true));
    private final MillisecondsSetting hitDelay = addSetting(new MillisecondsSetting("Hit delay", 140, 0, 1000));
    private final IntSetting switchDelay = addSetting(new IntSetting("Switch delay", 1, 0, 10));
    private final MillisecondsSetting cooldown = addSetting(new MillisecondsSetting("Cooldown", 500, 0, 5000));

    private enum Phase {
        IDLE, FIRST, SECOND
    }

    private Phase phase = Phase.IDLE;
    private Player target;
    private LocalPlayer swappedPlayer;
    private int originalSlot = -1;
    private int selectedSlot = -1;
    private long ticks;
    private long tickBoundary;
    private long nextAttackTick;
    private long nextStartTick;
    private long restoreBoundary = -1;
    private boolean restorePending;
    private boolean attackSwapFailed;

    public StunSlamModule() {
        super("Stun Slam", "Two-hit stun chain with tick-boundary restore for reducing mechanical mismatches; no bypass claimed.", Category.COMBAT);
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
        if (phase == Phase.IDLE && !restorePending && ticks >= nextStartTick) {
            begin(client);
        }
    }

    @Override
    public void tickInput(Minecraft client) {
        if (!isEnabled() || !active(client) || SlotSelection.isOwned() && !ownsSelection(client)) {
            if (phase != Phase.IDLE) reset(client);
            return;
        }
        if (phase == Phase.IDLE || !ownsSelection(client) || !validTarget(client)) {
            if (phase != Phase.IDLE) reset(client);
            return;
        }
        if (phase == Phase.FIRST) {
            if (!swing(client)) return;
            phase = Phase.SECOND;
            nextAttackTick = ticks + Math.max(1L, ticks(hitDelay.get()) + switchDelay.get());
            return;
        }
        if (ticks >= nextAttackTick && swing(client)) {
            reset(client, true);
        }
    }

    private void begin(Minecraft client) {
        var player = client.player;
        var inventory = player.getInventory();
        if (InventoryUtils.findHotbar(inventory, stack -> stack.is(ItemTags.AXES)) < 0) {
            return;
        }
        var candidate = findTarget(client);
        if (candidate == null || !SlotSelection.begin(this, inventory)) {
            return;
        }
        target = candidate;
        swappedPlayer = player;
        originalSlot = inventory.getSelectedSlot();
        selectedSlot = -1;
        phase = Phase.FIRST;
        SaturnClient.TARGETS.report(target);
        CombatLabState.report("Stun Slam target", CombatLabState.Phase.SEARCH, target.getName().getString(),
                originalSlot, "owned");
        requestAim(client, aimPoint(client, target));
    }

    private Player findTarget(Minecraft client) {
        var player = client.player;
        double reach = Math.min(range.get(), player.entityInteractionRange());
        double maxDistance = reach * reach;
        var eyes = player.getEyePosition();
        return TargetFinder.nearest(client, false, candidate -> {
            if (!Targets.attackable(client, candidate) || !TargetFinder.eligible(client, candidate, false)
                    || TargetFinder.hitboxDistanceSqr(eyes, candidate) > maxDistance) {
                return false;
            }
            var point = aimPoint(client, candidate);
            if (!CombatCone.contains(eyes, player.getYRot(), point, fov.get())) {
                return false;
            }
            return !shieldCheck.get() || ShieldBlockUtils.wouldBlockAttack(client, candidate);
        }, candidate -> TargetFinder.hitboxDistanceSqr(eyes, candidate));
    }

    private void beforeAttack(Minecraft client, int entityId) {
        if (target == null || entityId != target.getId() || phase != Phase.FIRST && phase != Phase.SECOND) {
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
            return;
        }
        CombatLabState.report("Axe swap on attack", CombatLabState.Phase.SWAP,
                target.getName().getString(), axe, "owned");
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
        CombatLabState.report("Stun hit", CombatLabState.Phase.ATTACK,
                target.getName().getString(), selectedSlot, "owned");
        return true;
    }

    private boolean validTarget(Minecraft client) {
        return target != null && Targets.attackable(client, target)
                && TargetFinder.eligible(client, target, false) && inRange(client, target);
    }

    private boolean inRange(Minecraft client, Player player) {
        var eyes = client.player.getEyePosition();
        double reach = Math.min(range.get(), client.player.entityInteractionRange());
        return TargetFinder.hitboxDistanceSqr(eyes, player) <= reach * reach;
    }

    private void requestAim(Minecraft client, net.minecraft.world.phys.Vec3 aim) {
        var rotation = RotationUtils.lookAt(client.player.getEyePosition(), aim);
        SaturnClient.ROTATIONS.requestSilent(rotation, 180, ROTATION_PRIORITY);
    }

    private net.minecraft.world.phys.Vec3 aimPoint(Minecraft client, Player player) {
        return AttackUtils.aimPoint(player, client.player.getEyePosition(), false, 0);
    }

    private boolean ownsSelection(Minecraft client) {
        return swappedPlayer != null && client.player == swappedPlayer && client.level == swappedPlayer.level()
                && SlotSelection.owns(this, swappedPlayer.getInventory());
    }

    private void restore(Minecraft client) {
        if (client.player != null && client.level != null && SlotSelection.owns(this, client.player.getInventory())) {
            SlotSelection.complete(this, originalSlot);
            SlotSelection.syncCarriedItem(client);
            CombatLabState.report("Slot restored", CombatLabState.Phase.RESTORE, "-", originalSlot, "free");
        }
        swappedPlayer = null;
        originalSlot = -1;
        selectedSlot = -1;
        restorePending = false;
        restoreBoundary = -1;
    }

    private void reset(Minecraft client) {
        reset(client, false);
    }

    private void reset(Minecraft client, boolean deferRestore) {
        if (deferRestore && originalSlot >= 0 && ownsSelection(client)) {
            restoreBoundary = tickBoundary;
            restorePending = true;
        } else {
            restore(client);
        }
        clearChain();
        nextStartTick = ticks + ticks(cooldown.get());
    }

    private void clearChain() {
        target = null;
        phase = Phase.IDLE;
        nextAttackTick = 0;
        attackSwapFailed = false;
        SaturnClient.ROTATIONS.clear();
    }

    private static boolean active(Minecraft client) {
        var player = client.player;
        return player != null && client.level != null && client.gameMode != null && player.isAlive()
                && !player.isSpectator() && !player.isHandsBusy() && Gameplay.canAct(client)
                && player.containerMenu == player.inventoryMenu;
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
        CombatLabState.tick(ticks);
        if (isEnabled() && phase != Phase.IDLE && event.client().player != null && !active(event.client())) {
            reset(event.client());
        }
    }

    @EventHandler(priority = 70)
    private void onTickBoundary(TickBoundaryEvent event) {
        tickBoundary++;
        CombatLabState.boundary(tickBoundary);
        if (restorePending && tickBoundary > restoreBoundary) {
            restore(Minecraft.getInstance());
        }
    }

    @EventHandler(priority = 65)
    private void onAttack(AttackEvent event) {
        beforeAttack(event.client(), event.entityId());
    }
}
