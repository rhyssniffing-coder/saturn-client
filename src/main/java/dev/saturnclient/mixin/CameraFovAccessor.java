package dev.saturnclient.mixin;

import net.minecraft.client.Camera;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(Camera.class)
public interface CameraFovAccessor {
    @Accessor("fov")
    float saturn$fov();

    @Accessor("fov")
    void saturn$fov(float value);
}
