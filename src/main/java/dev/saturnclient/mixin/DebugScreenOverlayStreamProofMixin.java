package dev.saturnclient.mixin;

import dev.saturnclient.systems.modules.client.StreamProofModule;

import net.minecraft.client.gui.Hud;
import net.minecraft.client.gui.components.DebugScreenOverlay;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(DebugScreenOverlay.class)
public abstract class DebugScreenOverlayStreamProofMixin {
    @Redirect(method = "extractRenderState",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/Hud;isHidden()Z"))
    private boolean saturn$keepF3Visible(Hud hud) {
        // "All client visuals" hides the vanilla HUD, but F3 is a debug overlay, not a HUD visual.
        // Let DebugScreenOverlay draw its own entries while Hud.isHidden() stays true everywhere else.
        return !StreamProofModule.allVisuals() && hud.isHidden();
    }
}
