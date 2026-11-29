package dev.saturnclient.mixin;

import dev.saturnclient.systems.modules.client.StreamProofModule;
import net.minecraft.client.gui.Hud;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Hud.class)
public abstract class HudStreamProofMixin {
    @Inject(method = "isHidden", at = @At("HEAD"), cancellable = true)
    private void saturn$streamProof(CallbackInfoReturnable<Boolean> cir) {
        if (StreamProofModule.allVisuals()) cir.setReturnValue(true);
    }
}
