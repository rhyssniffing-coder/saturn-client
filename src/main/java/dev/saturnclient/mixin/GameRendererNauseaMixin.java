package dev.saturnclient.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.saturnclient.SaturnClient;
import dev.saturnclient.systems.modules.player.AntiBlindModule;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(GameRenderer.class)
public abstract class GameRendererNauseaMixin {
    /** A scale of 0 stops the screen from warping. */
    @WrapOperation(method = "extractOptions", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/OptionInstance;get()Ljava/lang/Object;"))
    private Object saturn$nausea(OptionInstance<?> option, Operation<Object> original) {
        return option == Minecraft.getInstance().options.screenEffectScale()
                && SaturnClient.MODULES.get(AntiBlindModule.class).hidesNausea() ? (Object) 0.0 : original.call(option);
    }
}
