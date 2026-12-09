package dev.saturnclient.mixin;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.systems.modules.render.ZoomModule;
import net.minecraft.client.Camera;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Camera.class)
public abstract class CameraZoomMixin {
    @Inject(method = "setupPerspective", at = @At("RETURN"))
    private void saturn$zoom(CallbackInfo ci) {
        float zoom = SaturnClient.MODULES.get(ZoomModule.class).fovScale();
        if (zoom != 1f) {
            ((CameraFovAccessor) this).saturn$fov(((CameraFovAccessor) this).saturn$fov() * zoom);
        }
    }
}
