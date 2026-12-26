package dev.saturnclient.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.saturnclient.SaturnClient;
import dev.saturnclient.systems.modules.render.ZoomModule;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.OptionInstance;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(MouseHandler.class)
public abstract class MouseHandlerZoomMixin {
    @WrapOperation(method = "turnPlayer", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/OptionInstance;get()Ljava/lang/Object;"))
    private Object saturn$zoomSensitivity(OptionInstance<?> option, Operation<Object> original) {
        Object value = original.call(option);
        return option == Minecraft.getInstance().options.sensitivity()
                ? (Object) ((Double) value * SaturnClient.MODULES.get(ZoomModule.class).sensitivityScale()) : value;
    }
}
