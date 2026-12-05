package dev.saturnclient.mixin;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.events.PiercingAttackEvent;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MultiPlayerGameMode.class)
public abstract class MultiPlayerGameModePiercingMixin {
    @Inject(method = "piercingAttack", at = @At("HEAD"))
    private void saturn$piercingAttack(CallbackInfo ci) {
        SaturnClient.EVENTS.post(new PiercingAttackEvent(Minecraft.getInstance()));
    }
}
