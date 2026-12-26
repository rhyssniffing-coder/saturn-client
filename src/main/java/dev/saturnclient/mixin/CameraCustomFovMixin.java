package dev.saturnclient.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.saturnclient.SaturnClient;
import dev.saturnclient.systems.modules.player.CustomFovModule;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Camera.class)
public abstract class CameraCustomFovMixin {
    @WrapOperation(method = "calculateFov", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/OptionInstance;get()Ljava/lang/Object;"))
    private Object saturn$customFov(OptionInstance<?> option, Operation<Object> original) {
        Object value = original.call(option);
        return option == Minecraft.getInstance().options.fov()
                ? (Object) SaturnClient.MODULES.get(CustomFovModule.class).fov((Integer) value) : value;
    }
}
