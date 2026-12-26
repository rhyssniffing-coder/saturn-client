package dev.saturnclient.mixin;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.events.ManualUseEvent;
import dev.saturnclient.events.MissedSwingEvent;
import dev.saturnclient.events.TargetRefreshEvent;
import dev.saturnclient.systems.modules.combat.AutoTotemModule;

import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.EntityHitResult;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Minecraft.class)
public abstract class MinecraftCombatInputMixin {
    @Inject(method = "startAttack", at = @At("HEAD"), cancellable = true)
    private void saturn$missedSwing(CallbackInfoReturnable<Boolean> cir) {
        var client = (Minecraft) (Object) this;
        if (client.hitResult instanceof EntityHitResult) return;
        if (SaturnClient.EVENTS.post(new MissedSwingEvent(client)).cancelled()) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "startUseItem", at = @At("HEAD"), cancellable = true)
    private void saturn$manualInteraction(CallbackInfo ci) {
        var client = (Minecraft) (Object) this;
        if (SaturnClient.EVENTS.post(new ManualUseEvent(client)).cancelled()) {
            ci.cancel();
        }
    }

    @Inject(method = "handleKeybinds", at = @At("HEAD"), cancellable = true)
    private void saturn$silentInventory(CallbackInfo ci) {
        if (SaturnClient.MODULES.get(AutoTotemModule.class).silentBusy()) ci.cancel();
    }

    @Inject(method = "handleKeybinds", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/player/LocalPlayer;isUsingItem()Z", ordinal = 0))
    private void saturn$combatInteractions(CallbackInfo ci) {
        var client = (Minecraft) (Object) this;
        SaturnClient.EVENTS.post(new TargetRefreshEvent(client));
        SaturnClient.MODULES.tickInput(client);
    }
}
