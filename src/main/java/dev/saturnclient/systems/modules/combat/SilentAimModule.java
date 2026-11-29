package dev.saturnclient.systems.modules.combat;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.events.AttackEvent;
import dev.saturnclient.events.EventHandler;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.settings.MillisecondsSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.systems.modules.player.MultiActionsModule;
import dev.saturnclient.utils.combat.AttackUtils;
import dev.saturnclient.utils.combat.EnemyRaycast;
import dev.saturnclient.utils.combat.TargetFinder;
import dev.saturnclient.utils.combat.Targets;
import dev.saturnclient.utils.player.Gameplay;
import dev.saturnclient.utils.player.SlotSelection;
import dev.saturnclient.utils.rotation.Rotation;
import dev.saturnclient.utils.rotation.RotationUtils;
import dev.saturnclient.utils.time.GameTime;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;

public final class SilentAimModule extends Module {
    private static final float MIN_ATTACK_STRENGTH = 0.9f;
    private static final float ROTATION_SPEED = 180;
    private static final float AIM_INSET = 0.125f;

    private final IntSetting range = addSetting(new IntSetting("Range", 3, 1, 6));
    private final IntSetting fov = addSetting(new IntSetting("FOV", 360, 10, 360));
    private final BooleanSetting onlyOnMiss = addSetting(new BooleanSetting("Only on miss", true));
    private final IntSetting rotationPriority = addSetting(new IntSetting("Rotation priority", 2, -10, 10));
    private final MillisecondsSetting attackDelay = addSetting(new MillisecondsSetting("Attack delay", 0, 0, 1000));
    private final BooleanSetting ignoreAutoTrap = addSetting(new BooleanSetting("Ignore when AutoTrap trapping", true));

    private boolean redirecting;
    private long lastRedirect;

    public SilentAimModule() {
        super("Silent Aim", "Redirects missed swings to the best visible player in range and angle.", Category.COMBAT);
    }

    @Override
    protected void onDisable() {
        redirecting = false;
        lastRedirect = 0;
        SaturnClient.ROTATIONS.clear();
    }

    @EventHandler(priority = 40)
    private void onAttack(AttackEvent event) {
        if (redirecting || !isEnabled()) return;
        var client = event.client();
        if (!Gameplay.canAct(client) || client.gameMode == null || client.level == null) return;
        if (ignoreAutoTrap.get() && SaturnClient.MODULES.get(AutoTrapModule.class).trapping(client)) return;
        var player = client.player;
        if (player.isHandsBusy() || SlotSelection.isOwned()) return;

        var hit = client.level.getEntity(event.entityId());
        // Only on miss means the outgoing attack has no attackable player entity id.
        if (onlyOnMiss.get() && hit instanceof Player && Targets.attackable(client, hit)) return;

        var target = target(client);
        if (target != null) redirect(client, target);
    }

    private Player target(Minecraft client) {
        var player = client.player;
        var eyes = player.getEyePosition();
        double maxDistance = range.get() * range.get();
        return TargetFinder.nearest(client, false, candidate -> {
            if (candidate == player || TargetFinder.hitboxDistanceSqr(eyes, candidate) > maxDistance) return false;
            var point = AttackUtils.aimPoint(candidate, eyes, false, AIM_INSET);
            return eyes.distanceToSqr(point) >= 1.0e-8 && Math.abs(RotationUtils.yawDifference(
                    player.getYRot(), RotationUtils.lookAt(eyes, point).yaw())) <= fov.get() / 2f;
        }, candidate -> TargetFinder.hitboxDistanceSqr(eyes, candidate));
    }

    private void redirect(Minecraft client, Player target) {
        var player = client.player;
        if (!Targets.attackable(client, target)) return;
        if (attackDelay.get() > 0 && GameTime.nanos() - lastRedirect < attackDelay.get() * 1_000_000L) return;
        if (player.getAttackStrengthScale(0) < MIN_ATTACK_STRENGTH) return;

        var stack = player.getMainHandItem();
        if (!stack.isItemEnabled(client.level.enabledFeatures()) || player.cannotAttackWithItem(stack, 0)) return;
        var multiActions = SaturnClient.MODULES.get(MultiActionsModule.class);
        if (player.isUsingItem() && !multiActions.isEnabled()) return;

        var eyes = player.getEyePosition();
        var rotation = RotationUtils.lookAt(eyes, AttackUtils.aimPoint(target, eyes, false, AIM_INSET));
        if (EnemyRaycast.trace(client, target, rotation) == null) return;
        SaturnClient.ROTATIONS.requestSilent(rotation, ROTATION_SPEED, rotationPriority.get(), true);
        var server = SaturnClient.ROTATIONS.serverRotation();
        SaturnClient.ROTATIONS.forcePacketRotation(server == null ? rotation : rotation.nearestTo(server));
        SaturnClient.TARGETS.report(target);

        redirecting = true;
        try {
            boolean attacked = player.isUsingItem()
                    && multiActions.attackWhileUsing(client, () -> AttackUtils.attack(client, target));
            if (!attacked) {
                if (player.isUsingItem() && !multiActions.holdsWhileAttacking(player)) return;
                attacked = AttackUtils.attack(client, target);
            }
            if (attacked) lastRedirect = GameTime.nanos();
        } finally {
            // The vanilla attack packet is already on the wire; this sends a corrected attack with the chosen id.
            redirecting = false;
        }
    }
}
