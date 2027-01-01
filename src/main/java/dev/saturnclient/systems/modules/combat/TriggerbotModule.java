package dev.saturnclient.systems.modules.combat;

import net.minecraft.world.entity.LivingEntity;
import dev.saturnclient.utils.combat.TargetChoice;
import dev.saturnclient.SaturnClient;
import dev.saturnclient.settings.ModeSetting;
import dev.saturnclient.settings.PercentSetting;
import dev.saturnclient.settings.RaycastSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.systems.modules.player.MultiActionsModule;
import dev.saturnclient.utils.combat.AttackUtils;
import dev.saturnclient.utils.combat.CriticalHitTiming;
import dev.saturnclient.utils.combat.EnemyRaycast;
import dev.saturnclient.utils.player.Gameplay;
import dev.saturnclient.utils.player.SlotSelection;
import dev.saturnclient.utils.rotation.Rotation;
import dev.saturnclient.utils.rotation.RotationRaycast;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;

import java.util.concurrent.ThreadLocalRandom;

public final class TriggerbotModule extends Module {
    private final TargetChoice targets = new TargetChoice(this::addSetting, false);
    private final ModeSetting critMode = addSetting(new ModeSetting("Crit mode", "Off", "Off", "Smart", "Strict"));
    private final PercentSetting swordCooldown = addSetting(new PercentSetting("Sword cooldown", 90));
    private final PercentSetting itemCooldown = addSetting(new PercentSetting("Item cooldown", 100));
    private final RaycastSetting raycast = addSetting(new RaycastSetting());
    private final dev.saturnclient.settings.BooleanSetting weaponOnly = addSetting(new dev.saturnclient.settings.BooleanSetting("Weapon Only", true));
    private final dev.saturnclient.settings.BooleanSetting spinOnHit = addSetting(new dev.saturnclient.settings.BooleanSetting("360 on hit", false));
    private final PercentSetting spinChance = addSetting(new PercentSetting("360 chance", 100));
    private final dev.saturnclient.settings.IntSetting spinDuration = addSetting(new dev.saturnclient.settings.IntSetting("360 duration", 6, 3, 20));
    private final dev.saturnclient.settings.BooleanSetting spinSilent = addSetting(new dev.saturnclient.settings.BooleanSetting("360 silent", true));

    public TriggerbotModule() {
        super("Trigger Bot", "Attacks whoever you look at as soon as your weapon is ready.", Category.COMBAT);
        spinChance.visibleWhen(spinOnHit::get);
        spinSilent.visibleWhen(spinOnHit::get);
        spinDuration.visibleWhen(spinOnHit::get);
    }

    private float spinYaw;
    private int spinTicksLeft;
    private float spinStep;
    private boolean spinHinted;

    @Override
    public void tick(Minecraft client) {
        tickSpin(client);
    }

    @Override
    public void tickInput(Minecraft client) {
        if (!Gameplay.canAct(client) || client.gameMode == null || client.player.isHandsBusy() || SlotSelection.isOwned()) {
            return;
        }
        var rotation = RotationRaycast.interactionRotation(client, 1);
        attack(client, raycast.target() ? nearestTrace(client, rotation) : client.hitResult);
    }

    /** Rolls the chance once per hit. */
    private void spinAfterHit(Minecraft client) {
        if (spinOnHit.get() && ThreadLocalRandom.current().nextInt(100) < spinChance.get()) startSpin(client);
    }

    /**
     * 360-on-hit: after a triggerbot hit, spins the character's server-side yaw a full
     * circle over a few ticks. Silent rotations keep your POV unchanged — only the packets spin.
     */
    private void startSpin(Minecraft client) {
        spinYaw = spinSilent.get() && SaturnClient.ROTATIONS.serverRotation() != null
                ? SaturnClient.ROTATIONS.serverRotation().yaw() : client.player.getYRot();
        // The next hit needs your real aim, so the turn ends before the weapon is ready again.
        int ready = client.player == null ? 0 : (int) (client.player.getCurrentItemAttackStrengthDelay() * swordCooldown.get() / 100f) - 1;
        spinTicksLeft = Math.min(spinDuration.get(), Math.max(3, ready));
        spinStep = 360f / spinTicksLeft;
        if (spinSilent.get() && !spinHinted && client.player != null
                && !SaturnClient.MODULES.get(dev.saturnclient.systems.modules.render.RotationsModule.class).isEnabled()) {
            spinHinted = true;
            client.player.sendSystemMessage(Component.literal(
                    "\u00a77[Saturn]\u00a7f Turn on the Rotations module to see your silent 360 in third person (F5)."));
        }
    }

    private void tickSpin(Minecraft client) {
        if (spinTicksLeft <= 0) {
            return;
        }
        var player = client.player;
        if (player == null || client.level == null || client.getConnection() == null) {
            spinTicksLeft = 0;
            return;
        }
        spinYaw += spinStep;
        spinTicksLeft--;
        if (spinSilent.get()) {
            SaturnClient.ROTATIONS.requestSilent(new Rotation(spinYaw, player.getXRot()),
                    spinStep * 2, 4, dev.saturnclient.utils.rotation.MoveFix.OFF);
            // Vanilla only emits rotation packets when your real view moves, so a silent
            // spin would otherwise never reach the server while standing still. Send the
            // rotation packet directly - the same packet vanilla streams while spinning.
            client.getConnection().send(new ServerboundMovePlayerPacket.Rot(spinYaw, player.getXRot(),
                    player.onGround(), player.horizontalCollision));
            return;
        }
        // Visible spin: rotate the real view; vanilla streams the packets itself.
        SaturnClient.ROTATIONS.request(new Rotation(spinYaw, player.getXRot()), spinStep * 2, 4);
    }

    @Override
    protected void onDisable() {
        spinTicksLeft = 0;
        CriticalHitTiming.resetSprint();
    }

    private void attack(Minecraft client, HitResult targetHit) {
        var player = client.player;
        if (!(targetHit instanceof EntityHitResult hit) || !(hit.getEntity() instanceof LivingEntity target)
                || !targets.allows(client, target, true) || !AttackUtils.isInRange(player, hit)) {
            return;
        }
        if (weaponOnly.get() && !isWeapon(client)) return;
        var multiActions = SaturnClient.MODULES.get(MultiActionsModule.class);
        if (player.isUsingItem() && !multiActions.isEnabled()) return;
        if (target instanceof Player enemy) SaturnClient.TARGETS.report(enemy);

        int cooldown = player.getMainHandItem().is(ItemTags.SWORDS) ? swordCooldown.get() : itemCooldown.get();
        if (player.getAttackStrengthScale(0) < cooldown / 100f) return;

        if (!critMode.get().equals("Off")) {
            boolean strict = critMode.get().equals("Strict");
            if (!CriticalHitTiming.canAttack(client, strict, true)) return;
            if (CriticalHitTiming.wouldCritical(player, true)) CriticalHitTiming.stopSprint();
            if (!CriticalHitTiming.canAttack(client, strict, false)) return;
        }

        var stack = player.getMainHandItem();
        if (!stack.isItemEnabled(client.level.enabledFeatures()) || player.cannotAttackWithItem(stack, 0)) return;
        if (player.isUsingItem() && multiActions.attackWhileUsing(client, () -> AttackUtils.attack(client, target))) {
            spinAfterHit(client);
            return;
        }
        if (player.isUsingItem() && !multiActions.holdsWhileAttacking(player)) return;
        if (AttackUtils.attack(client, target)) spinAfterHit(client);
    }

    private static boolean isWeapon(Minecraft client) {
        return dev.saturnclient.utils.combat.MeleeWeapons.isWeapon(client.player.getMainHandItem());
    }

    private EntityHitResult nearestTrace(Minecraft client, Rotation rotation) {
        var eyes = client.player.getEyePosition();
        EntityHitResult best = null;
        double bestDistance = Double.MAX_VALUE;
        for (var candidate : client.level.getEntities(client.player, client.player.getBoundingBox().inflate(8), LivingEntity.class::isInstance)) {
            if (!targets.allows(client, candidate, true)) continue;
            var hit = EnemyRaycast.trace(client, candidate, rotation);
            if (hit == null) continue;
            double distance = hit.getLocation().distanceToSqr(eyes);
            if (distance < bestDistance) {
                best = hit;
                bestDistance = distance;
            }
        }
        return best;
    }
}
