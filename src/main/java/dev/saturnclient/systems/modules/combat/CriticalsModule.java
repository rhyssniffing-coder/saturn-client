package dev.saturnclient.systems.modules.combat;

import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.InputEvent;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.settings.ModeSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.utils.combat.Targets;
import dev.saturnclient.utils.player.Gameplay;
import dev.saturnclient.utils.rotation.RotationUtils;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.WebBlock;
import net.minecraft.world.phys.Vec3;

/**
 * Vanilla-legal critical timing only. No position or sprint packets are
 * written by this module; it reduces mechanical mismatches in local timing
 * tests and claims no bypass.
 */
public final class CriticalsModule extends Module {
    private final ModeSetting mode = addSetting(new ModeSetting("Mode", "Legit", "Legit"));
    private final IntSetting radius = addSetting(new IntSetting("Radius", 3, 1, 6));

    public CriticalsModule() {
        super("Criticals", "Uses vanilla-legal jump timing for critical hits; reducing mechanical mismatches only, no bypass claimed.", Category.COMBAT);
    }

    public Input prepareInput(Minecraft client, Input input) {
        var player = client.player;
        if (!isEnabled() || !mode.get().equals("Legit") || !canCritical(client) || !hasNearbyPlayer(client)) {
            return input;
        }
        float delay = player.getCurrentItemAttackStrengthDelay();
        float remaining = Math.max(0, delay * (0.9f - player.getAttackStrengthScale(0)) - 0.5f);
        boolean jump = player.onGround() && !input.shift() && remaining < lastCriticalTick(player)
                && client.level.noCollision(player, player.getBoundingBox().move(0, 0.1, 0));
        return new Input(input.forward(), input.backward(), input.left(), input.right(),
                input.jump() || jump, input.shift(), input.sprint());
    }

    private boolean hasNearbyPlayer(Minecraft client) {
        for (var target : client.level.players()) {
            if (isNearbyPlayer(client.player, target)) {
                return true;
            }
        }
        return false;
    }

    private boolean isNearbyPlayer(LocalPlayer player, Player target) {
        return Targets.attackable(Minecraft.getInstance(), target) && target.isPickable()
                && player.hasLineOfSight(target) && player.getEyePosition().distanceToSqr(
                RotationUtils.nearestPoint(player.getEyePosition(), target.getBoundingBox())) <= radius.get() * radius.get();
    }

    private static int lastCriticalTick(LocalPlayer player) {
        var level = player.level();
        float jumpFactor = level.getBlockState(player.blockPosition()).getBlock().getJumpFactor();
        if (jumpFactor == 1) {
            jumpFactor = level.getBlockState(player.getBlockPosBelowThatAffectsMyMovement()).getBlock().getJumpFactor();
        }
        double motionY = player.getAttributeValue(Attributes.JUMP_STRENGTH) * jumpFactor + player.getJumpBoostPower();
        double gravity = Math.max(player.getGravity(), 1.0e-6);
        var box = player.getBoundingBox();
        var motion = new Vec3(player.getDeltaMovement().x, motionY, player.getDeltaMovement().z);
        int lastFallingTick = 0;
        for (int tick = 1; tick <= 40; tick++) {
            var colliders = level.getEntityCollisions(player, box.expandTowards(motion));
            var movement = Entity.collideBoundingBox(player, motion, box, level, colliders);
            if (motion.y < 0) {
                if (movement.y != motion.y) {
                    return lastFallingTick;
                }
                lastFallingTick = tick;
            }
            box = box.move(movement);
            motion = new Vec3(
                    (movement.x == motion.x ? movement.x : 0) * LivingEntity.BASE_HORIZONTAL_AIR_DRAG,
                    ((movement.y == motion.y ? movement.y : 0) - gravity) * LivingEntity.BASE_VERTICAL_AIR_DRAG,
                    (movement.z == movement.z ? movement.z : 0) * LivingEntity.BASE_HORIZONTAL_AIR_DRAG);
        }
        return lastFallingTick;
    }

    private static boolean canCritical(Minecraft client) {
        var player = client.player;
        return Gameplay.canAct(client) && client.gameMode != null
                && !player.isUsingItem() && !player.isHandsBusy()
                && !player.isInLiquid() && !player.isPassenger() && !player.onClimbable()
                && !player.isNoGravity() && !player.isFallFlying() && !player.getAbilities().flying
                && !player.hasEffect(MobEffects.BLINDNESS) && !player.hasEffect(MobEffects.LEVITATION)
                && !player.hasEffect(MobEffects.SLOW_FALLING)
                && client.level.getBlockStates(player.getBoundingBox())
                .noneMatch(state -> state.getBlock() instanceof WebBlock);
    }

    @Override
    protected boolean alwaysListening() {
        return true;
    }

    @EventHandler(priority = 50)
    private void onInput(InputEvent event) {
        event.input(prepareInput(event.client(), event.input()));
    }
}
