package dev.saturnclient.mixin;

import dev.saturnclient.renderer.CinematicMenuRenderer;

import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Hides only the vanilla title widgets while the Saturn menu is drawing them in
 * its own style. Third-party widgets (notably Essential's menu proxies) are left
 * alone so their render state, hover, and click handling keep working.
 */
@Mixin(AbstractWidget.class)
public abstract class TitleVanillaWidgetMixin {
    @Inject(method = "extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIF)V",
            at = @At("HEAD"), cancellable = true)
    private void saturn$hideVanillaTitleWidget(GuiGraphicsExtractor graphics, int mouseX, int mouseY,
                                               float partialTick, CallbackInfo ci) {
        if (CinematicMenuRenderer.suppressVanillaWidget((AbstractWidget) (Object) this)) ci.cancel();
    }
}
