package dev.saturnclient.mixin;

import dev.saturnclient.renderer.MenuBackdrop;
import dev.saturnclient.systems.modules.client.CinematicMenuModule;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Keeps the animated bus-stop backdrop behind the server list without touching its widgets. */
@Mixin(Screen.class)
public abstract class ServerListBackgroundMixin {
    @Inject(method = "extractBackground(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIF)V", at = @At("HEAD"))
    private void saturn$serverBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY,
                                         float partialTick, CallbackInfo ci) {
        if (!(((Screen) (Object) this) instanceof JoinMultiplayerScreen)) return;
        try {
            CinematicMenuModule module = dev.saturnclient.SaturnClient.MODULES.get(CinematicMenuModule.class);
            if (!module.serverListBackground() || !module.cinematicSelected()) return;
            MenuBackdrop.render(graphics, false);
            ci.cancel();
        } catch (RuntimeException ignored) {
            // Module manager may not be ready on very early screens.
        }
    }
}
