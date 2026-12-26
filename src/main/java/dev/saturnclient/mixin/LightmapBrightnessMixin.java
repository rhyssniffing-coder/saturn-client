package dev.saturnclient.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.saturnclient.SaturnClient;
import dev.saturnclient.systems.modules.player.AntiBlindModule;
import dev.saturnclient.systems.modules.player.FullBrightModule;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.renderer.LightmapRenderStateExtractor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LightmapRenderStateExtractor.class)
public abstract class LightmapBrightnessMixin {
    @WrapOperation(method = "extract", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/OptionInstance;get()Ljava/lang/Object;"))
    private Object saturn$brightness(OptionInstance<?> option, Operation<Object> original) {
        Object value = original.call(option);
        var options = Minecraft.getInstance().options;
        if (option == options.gamma()) {
            return SaturnClient.MODULES.get(FullBrightModule.class).gamma((Double) value);
        }
        if (option == options.darknessEffectScale()
                && SaturnClient.MODULES.get(AntiBlindModule.class).hidesDarkness()) {
            return 0.0;
        }
        return value;
    }
}
