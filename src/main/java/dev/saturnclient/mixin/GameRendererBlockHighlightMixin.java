package dev.saturnclient.mixin;

import dev.saturnclient.systems.modules.render.PostProcessingModule;
import dev.saturnclient.SaturnClient;
import dev.saturnclient.systems.modules.render.BlockHighlightModule;
import dev.saturnclient.systems.modules.render.JumpCircleModule;
import dev.saturnclient.systems.modules.render.TrailsModule;
import dev.saturnclient.systems.modules.render.WaypointsModule;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.resource.CrossFrameResourcePool;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public abstract class GameRendererBlockHighlightMixin {
    @Shadow @Final private RenderTarget mainRenderTarget;
    @Shadow @Final private CrossFrameResourcePool resourcePool;
    @Shadow @Final private FeatureRenderDispatcher featureRenderDispatcher;

    @Inject(method = "renderLevel", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/client/renderer/LevelRenderer;render(Lcom/mojang/blaze3d/resource/GraphicsResourceAllocator;ZLnet/minecraft/client/renderer/state/level/CameraRenderState;Lcom/mojang/renderpearl/api/buffers/GpuBufferSlice;Lorg/joml/Vector4f;ZZ)V",
            shift = At.Shift.AFTER))
    private void saturn$blockHighlight(CallbackInfo ci, @Local CameraRenderState camera) {
        SaturnClient.MODULES.get(WaypointsModule.class).render(camera, featureRenderDispatcher, mainRenderTarget, resourcePool);
        SaturnClient.MODULES.get(JumpCircleModule.class).render(camera, featureRenderDispatcher, mainRenderTarget, resourcePool);
        SaturnClient.MODULES.get(TrailsModule.class).render(camera, featureRenderDispatcher, mainRenderTarget, resourcePool);
        if (!PostProcessingModule.active()) return;
        SaturnClient.MODULES.get(BlockHighlightModule.class).render(camera, featureRenderDispatcher, mainRenderTarget, resourcePool);
    }

    @Inject(method = "close", at = @At("HEAD"))
    private void saturn$closeBlockHighlight(CallbackInfo ci) {
        SaturnClient.MODULES.get(BlockHighlightModule.class).close();
    }
}
