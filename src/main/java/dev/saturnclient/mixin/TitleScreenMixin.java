package dev.saturnclient.mixin;

import dev.saturnclient.audio.MenuAudioManager;
import dev.saturnclient.renderer.CinematicMenuRenderer;
import dev.saturnclient.renderer.MenuBackdrop;
import dev.saturnclient.systems.modules.client.CinematicMenuModule;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.input.MouseButtonEvent;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Keeps the real TitleScreen and its vanilla widget list intact so mods such as
 * Essential can still attach proxies, post draw events, and receive input. The
 * custom scene is drawn after the panorama and before the widget extraction,
 * while vanilla widgets are visually suppressed and redrawn in the Saturn style.
 */
@Mixin(TitleScreen.class)
public abstract class TitleScreenMixin {
    private static final String EXTRACT =
            "extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIF)V";
    private static final String EXTRACT_PANORAMA =
            "Lnet/minecraft/client/gui/screens/TitleScreen;extractPanorama(Lnet/minecraft/client/gui/GuiGraphicsExtractor;F)V";
    private static final String SUPER_EXTRACT =
            "Lnet/minecraft/client/gui/screens/Screen;extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIF)V";
    private static final String DRAW_TEXT =
            "Lnet/minecraft/client/gui/GuiGraphicsExtractor;text(Lnet/minecraft/client/gui/Font;Ljava/lang/String;III)V";
    private static final String REALMS_NOTIFICATIONS =
            "Lcom/mojang/realmsclient/gui/screens/RealmsNotificationsScreen;extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIF)V";

    /**
     * Draws the cinematic scene over the panorama but before the widget list,
     * leaving the vanilla Screen.extractRenderState call reachable for Essential.
     */
    @Inject(method = EXTRACT,
            at = @At(value = "INVOKE", target = EXTRACT_PANORAMA, shift = At.Shift.AFTER))
    private void saturn$drawMenu(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick,
                                 CallbackInfo ci) {
        if (customMenu()) {
            CinematicMenuRenderer.render((TitleScreen) (Object) this, graphics, mouseX, mouseY);
            CinematicMenuRenderer.beginVanillaSuppression();
        } else {
            MenuBackdrop.render(graphics, true);
        }
    }

    /** Ends the suppression as soon as the vanilla widget list has been extracted. */
    @Inject(method = EXTRACT,
            at = @At(value = "INVOKE", target = SUPER_EXTRACT, shift = At.Shift.AFTER))
    private void saturn$endVanillaSuppression(GuiGraphicsExtractor graphics, int mouseX, int mouseY,
                                               float partialTick, CallbackInfo ci) {
        CinematicMenuRenderer.endVanillaSuppression();
    }

    /** The vanilla version line would sit on top of the custom artwork. */
    @Inject(method = EXTRACT,
            at = @At(value = "INVOKE", target = DRAW_TEXT), cancellable = true)
    private void saturn$hideVersionText(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick,
                                        CallbackInfo ci) {
        if (customMenu()) ci.cancel();
    }

    /** Realms notices would overwrite the lower scene and are not part of the custom menu. */
    @Inject(method = EXTRACT,
            at = @At(value = "INVOKE", target = REALMS_NOTIFICATIONS), cancellable = true, require = 0)
    private void saturn$hideRealmsNotices(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick,
                                          CallbackInfo ci) {
        if (customMenu()) ci.cancel();
    }

    /** The earphone volume slider sits over the scene and consumes its own clicks. */
    @Inject(method = "mouseClicked(Lnet/minecraft/client/input/MouseButtonEvent;Z)Z",
            at = @At("HEAD"), cancellable = true)
    private void saturn$customClick(MouseButtonEvent event, boolean doubleClick,
                                     CallbackInfoReturnable<Boolean> cir) {
        if (!customMenu()) return;
        if (CinematicMenuRenderer.clicked(event.x(), event.y(),
                Minecraft.getInstance().getWindow().getGuiScaledWidth(),
                Minecraft.getInstance().getWindow().getGuiScaledHeight())) {
            cir.setReturnValue(true);
        }
    }

    /** The vanilla Mojang logo would sit on top of the Saturn Client mark. */
    @ModifyArg(method = EXTRACT,
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/gui/components/LogoRenderer;extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IF)V"),
            index = 2)
    private float saturn$hideLogo(float fade) {
        return MenuBackdrop.active() ? 0 : fade;
    }

    @ModifyArg(method = EXTRACT,
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/gui/components/SplashRenderer;extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;ILnet/minecraft/client/gui/Font;F)V"),
            index = 3)
    private float saturn$hideSplash(float fade) {
        return MenuBackdrop.active() ? 0 : fade;
    }

    @Inject(method = "added", at = @At("TAIL"))
    private void saturn$startAudio(CallbackInfo ci) {
        CinematicMenuModule module;
        try {
            module = dev.saturnclient.SaturnClient.MODULES.get(CinematicMenuModule.class);
        } catch (RuntimeException missing) {
            return;
        }
        if (module.customMenu()) MenuAudioManager.start(module);
    }

    @Inject(method = "removed", at = @At("HEAD"))
    private void saturn$reset(CallbackInfo ci) {
        MenuAudioManager.stop();
        CinematicMenuRenderer.reset();
        MenuBackdrop.reset();
    }

    private static boolean customMenu() {
        try {
            return dev.saturnclient.SaturnClient.MODULES.get(CinematicMenuModule.class).customMenu();
        } catch (RuntimeException missing) {
            return false;
        }
    }
}
