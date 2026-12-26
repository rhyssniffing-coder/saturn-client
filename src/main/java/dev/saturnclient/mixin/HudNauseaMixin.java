package dev.saturnclient.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.saturnclient.SaturnClient;
import dev.saturnclient.systems.modules.player.AntiBlindModule;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.gui.Hud;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Hud.class)
public abstract class HudNauseaMixin {
    /** The green nausea overlay replaces the warp when the scale is low, so a scale of 1 hides it. */
    @WrapOperation(method = "extractCameraOverlays", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/OptionInstance;get()Ljava/lang/Object;"))
    private Object saturn$nauseaOverlay(OptionInstance<?> option, Operation<Object> original) {
        return option == Minecraft.getInstance().options.screenEffectScale()
                && SaturnClient.MODULES.get(AntiBlindModule.class).hidesNausea() ? (Object) 1.0 : original.call(option);
    }
}
