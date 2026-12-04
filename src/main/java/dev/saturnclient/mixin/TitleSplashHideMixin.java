package dev.saturnclient.mixin;

import dev.saturnclient.renderer.MenuBackdrop;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.SplashRenderer;
import net.minecraft.client.gui.screens.TitleScreen;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The yellow splash text has no place in the custom title menu. */
@Mixin(SplashRenderer.class)
public abstract class TitleSplashHideMixin {
    @Inject(method = "extractRenderState", at = @At("HEAD"), cancellable = true, require = 0)
    private void saturn$hide(GuiGraphicsExtractor graphics, int width, Font font, float fade, CallbackInfo ci) {
        try {
            if (Minecraft.getInstance().gui.screen() instanceof TitleScreen && MenuBackdrop.active()) ci.cancel();
        } catch (RuntimeException ignored) {
            // Never break the vanilla title screen.
        }
    }
}
