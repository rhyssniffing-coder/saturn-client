package dev.saturnclient.systems.modules.movement;

import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.InputEvent;
import dev.saturnclient.mixin.LocalPlayerInputAccess;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;

import net.minecraft.client.Minecraft;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Input;

public final class AutoElyModule extends Module {
    public AutoElyModule() {
        super("Auto Elytra", "Hold jump to take off with your elytra, and to open it again whenever you drop out of the glide.", Category.MOVEMENT);
    }

    public Input prepareInput(Minecraft client, Input input) {
        var player = client.player;
        if (!isEnabled() || !input.jump() || !((LocalPlayerInputAccess) player).saturn$lastSentInput().jump()) {
            return input;
        }
        boolean canTakeOff = !player.onGround() && !player.isFallFlying() && !player.isPassenger()
                && !player.getAbilities().flying && !player.getAbilities().mayfly
                && !player.onClimbable() && !player.isInLiquid() && !player.hasEffect(MobEffects.LEVITATION)
                && EquipmentSlot.VALUES.stream().anyMatch(slot -> LivingEntity.canGlideUsing(player.getItemBySlot(slot), slot));
        if (!canTakeOff) {
            return input;
        }
        return new Input(input.forward(), input.backward(), input.left(), input.right(),
                false, input.shift(), input.sprint());
    }

    @EventHandler(priority = 60)
    private void onInput(InputEvent event) {
        event.input(prepareInput(event.client(), event.input()));
    }
}
