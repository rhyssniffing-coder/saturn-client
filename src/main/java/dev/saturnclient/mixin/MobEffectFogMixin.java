package dev.saturnclient.mixin;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.systems.modules.player.AntiBlindModule;
import net.minecraft.client.renderer.fog.environment.MobEffectFogEnvironment;
import net.minecraft.core.Holder;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.material.FogType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(MobEffectFogEnvironment.class)
public abstract class MobEffectFogMixin {
    @Shadow
    public abstract Holder<MobEffect> getMobEffect();

    @Inject(method = "isApplicable", at = @At("HEAD"), cancellable = true)
    private void saturn$antiBlind(FogType type, Entity entity, CallbackInfoReturnable<Boolean> cir) {
        var module = SaturnClient.MODULES.get(AntiBlindModule.class);
        var effect = getMobEffect();
        if (module.hidesBlindness() && effect == MobEffects.BLINDNESS
                || module.hidesDarkness() && effect == MobEffects.DARKNESS) {
            cir.setReturnValue(false);
        }
    }
}
