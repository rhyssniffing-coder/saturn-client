package dev.saturnclient.mixin;

import dev.saturnclient.utils.render.FogPass;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.pipeline.RenderTarget;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelRenderer.class)
public abstract class LevelRendererFogMixin {
    @Inject(method = "lambda$addMainPass$0", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/client/renderer/feature/FeatureRenderDispatcher$PreparedFrame;hasAnySeeThrough()Z"))
    private void saturn$fogBeforeOverlays(CallbackInfo ci, @Local RenderTarget target) {
        FogPass.apply(target);
        FogPass.drawDeferred(target);
        // Apply ambience here instead of splitting/closing the frame graph's render pass.
        // Closing a live pass caused "Can't use a closed render pass" in 26.3.
        if (FogPass.wantsAmbience()) {
            var ambience = FogPass.ambience();
            if (ambience != null) {
                FogPass.applyAmbience(ambience, target);
            }
        }
        if (FogPass.wantsAnimeSky()) {
            var sky = FogPass.animeSky();
            if (sky != null) {
                FogPass.applyAnimeSky(sky, target);
            }
        }
        if (FogPass.wantsWetFloor()) {
            var wet = FogPass.wetFloor();
            if (wet != null) {
                FogPass.applyWetFloor(wet, target);
            }
        }
    }
}
