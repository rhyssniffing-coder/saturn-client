package dev.saturnclient.mixin;

import dev.saturnclient.renderer.MenuBackdrop;
import dev.saturnclient.systems.modules.client.CinematicMenuModule;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Keeps the Observatory/nebula backdrop behind menu screens. */
@Mixin(Screen.class)
public abstract class ServerListBackgroundMixin {
    @Inject(method = "extractBackground(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIF)V", at = @At("HEAD"), cancellable = true)
    private void saturn$menuBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY,
                                       float partialTick, CallbackInfo ci) {
        Screen screen = (Screen) (Object) this;
        if (!shouldApply(screen)) return;
        try {
            CinematicMenuModule module = dev.saturnclient.SaturnClient.MODULES.get(CinematicMenuModule.class);
            if (!module.customMenu()) return;
            if (screen instanceof JoinMultiplayerScreen && !module.serverListBackground()) return;
            MenuBackdrop.render(graphics, false);
            ci.cancel();
        } catch (RuntimeException ignored) {
        }
    }

    private static boolean shouldApply(Screen screen) {
        if (screen instanceof JoinMultiplayerScreen) return true;
        if (screen instanceof SelectWorldScreen) return true;
        String name = screen.getClass().getName();
        return name.contains("ModMenu") || name.contains("modmenu") || name.endsWith("ModsScreen");
    }
}