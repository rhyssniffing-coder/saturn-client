package dev.saturnclient.mixin;

import dev.saturnclient.renderer.MenuBackdrop;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.LevelLoadingScreen;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelLoadingScreen.class)
public abstract class LevelLoadingScreenMixin {
    @Inject(method = "extractBackground(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIF)V",
            at = @At("HEAD"), cancellable = true)
    private void saturn$backdrop(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick,
                                  CallbackInfo ci) {
        if (!MenuBackdrop.active()) {
            MenuBackdrop.reset();
            return;
        }
        MenuBackdrop.render(graphics, false);
        ci.cancel();
    }

    @Inject(method = "onClose", at = @At("HEAD"))
    private void saturn$reset(CallbackInfo ci) {
        MenuBackdrop.reset();
    }
}