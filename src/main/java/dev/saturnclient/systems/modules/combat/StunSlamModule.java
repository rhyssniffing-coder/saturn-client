package dev.saturnclient.systems.modules.combat;

import dev.saturnclient.utils.combat.MeleeWeapons;
import dev.saturnclient.SaturnClient;
import dev.saturnclient.events.AttackEvent;
import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.PreTickEvent;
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
import dev.saturnclient.utils.rotation.Rotation;
import dev.saturnclient.utils.rotation.RotationUtils;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MaceItem;

/**
 * Stun slam: an axe hit disables the shield, and the mace smash follows a tick
 * later while the victim cannot block. The axe hit deals no damage through the
 * shield, so it neither uses up the fall nor starts the hurt cooldown.
 */
public final class StunSlamModule extends Module {
    private static final int ROTATION_PRIORITY = 8;

    private final IntSetting range = addSetting(new IntSetting("Range", 3, 1, 6));
    private final IntSetting fov = addSetting(new IntSetting("FOV", 360, 0, 360));
    private final BooleanSetting shieldCheck = addSetting(new BooleanSetting("Shield check", true));
    private final BooleanSetting needMace = addSetting(new BooleanSetting("Only with mace", true));
    private final IntSetting slamDelay = addSetting(new IntSetting("Slam delay", 1, 1, 10));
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
    private long nextAttackTick;
    private long nextStartTick;
    private long restoreDueTick = -1;
    private boolean restorePending;
    private boolean attackSwapFailed;

    public StunSlamModule() {
        super("Stun Slam", "While you fall onto someone holding up a shield: breaks the shield with your axe, then slams them with your mace.", Category.COMBAT);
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
        } else if (phase != Phase.IDLE && validTarget(client)) {
            requestAim(client, aimPoint(client, target));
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
            nextAttackTick = ticks + slamDelay.get();
            // The slam only counts in the air, so it can't wait for a tick that starts on the ground.
            if (!landsWithin(client.player, slamDelay.get())) return;
            nextAttackTick = ticks;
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
        if (needMace.get() && !canSlam(player)) return;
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
        CombatLabState.report("StunSlam", "Target", CombatLabState.Phase.SEARCH, target.getName().getString(),
                originalSlot, "owned");
        requestAim(client, aimPoint(client, target));
    }

    /** Falling far enough for the mace's smash bonus. */
    private static boolean canSlam(LocalPlayer player) {
        return !player.onGround() && !player.isFallFlying() && player.getDeltaMovement().y < 0
                && player.fallDistance > MaceItem.SMASH_ATTACK_FALL_THRESHOLD
                && InventoryUtils.findHotbar(player.getInventory(), Items.MACE) >= 0;
    }

    private static boolean landsWithin(LocalPlayer player, int ticks) {
        double speed = player.getDeltaMovement().y;
        double drop = 0;
        for (int tick = 0; tick < ticks; tick++) {
            drop += speed;
            speed = (speed - player.getGravity()) * 0.98;
        }
        return !player.level().noCollision(player, player.getBoundingBox().expandTowards(0, drop, 0));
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
            if (!CombatCone.contains(new Rotation(player.getYRot(), player.getXRot()), eyes, point, fov.get())) {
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
        boolean slam = phase == Phase.SECOND && canSlam(client.player);
        int weapon = slam ? MeleeWeapons.bestMace(client.player, target)
                : MeleeWeapons.bestAxe(inventory);
        if (weapon < 0 || !AttributeSwap.swap(client, weapon)) {
            attackSwapFailed = true;
            return;
        }
        selectedSlot = weapon;
        if (inventory.getSelectedSlot() != weapon || !SlotSelection.owns(this, inventory)) {
            attackSwapFailed = true;
            return;
        }
        CombatLabState.report("StunSlam", slam ? "Mace swap" : "Axe swap", CombatLabState.Phase.SWAP,
                target.getName().getString(), weapon, "owned");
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
        CombatLabState.report("StunSlam", "Hit", CombatLabState.Phase.ATTACK,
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
            CombatLabState.report("StunSlam", "Slot restored", CombatLabState.Phase.RESTORE,
                    "-", originalSlot, "free");
        }
        swappedPlayer = null;
        originalSlot = -1;
        selectedSlot = -1;
        restorePending = false;
        restoreDueTick = -1;
    }

    private void reset(Minecraft client) {
        reset(client, false);
    }

    private void reset(Minecraft client, boolean deferRestore) {
        if (deferRestore && originalSlot >= 0 && ownsSelection(client)) {
            restoreDueTick = ticks + 1;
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
        if (restorePending && ticks >= restoreDueTick) {
            restore(event.client());
        }
        if (isEnabled() && phase != Phase.IDLE && event.client().player != null && !active(event.client())) {
            reset(event.client());
        }
    }

    @EventHandler(priority = 65)
    private void onAttack(AttackEvent event) {
        beforeAttack(event.client(), event.entityId());
    }
}
