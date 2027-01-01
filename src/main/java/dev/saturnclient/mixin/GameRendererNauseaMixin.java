package dev.saturnclient.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.systems.modules.player.AntiBlindModule;

import net.minecraft.client.renderer.GameRenderer;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(GameRenderer.class)
public abstract class GameRendererNauseaMixin {
    /** A scale of 0 stops the screen from warping. */
    @ModifyExpressionValue(method = "renderLevel", at = @At(value = "FIELD",
            target = "Lnet/minecraft/client/renderer/state/OptionsRenderState;screenEffectScale:F"))
    private float saturn$nausea(float scale) {
        return SaturnClient.MODULES.get(AntiBlindModule.class).hidesNausea() ? 0 : scale;
    }
}
