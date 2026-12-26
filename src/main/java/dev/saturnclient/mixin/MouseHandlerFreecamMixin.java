package dev.saturnclient.mixin;

import dev.saturnclient.systems.modules.render.ZoomModule;
import dev.saturnclient.SaturnClient;
import dev.saturnclient.systems.modules.combat.AutoTotemModule;
import dev.saturnclient.systems.modules.render.FreecamModule;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.input.MouseButtonInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MouseHandler.class)
public abstract class MouseHandlerFreecamMixin {
    @Inject(method = "onScroll", at = @At("HEAD"), cancellable = true)
    private void saturn$freecamScroll(long window, double horizontal, double vertical, CallbackInfo ci) {
        var client = Minecraft.getInstance();
        if (SaturnClient.MODULES.get(AutoTotemModule.class).silentBusy()) {
            ci.cancel();
            return;
        }
        if (client.gui.screen() == null && window == client.getWindow().handle()
                && (SaturnClient.MODULES.get(ZoomModule.class).scroll(vertical)
                || SaturnClient.MODULES.get(FreecamModule.class).scroll(vertical))) {
            ci.cancel();
        }
    }

    @Inject(method = "onMove", at = @At("HEAD"), cancellable = true)
    private void saturn$autoTotemLock(long window, double x, double y, double deltaX, double deltaY, CallbackInfo ci) {
        if (SaturnClient.MODULES.get(AutoTotemModule.class).locksMouse()) ci.cancel();
    }

    @Inject(method = "onButton", at = @At("HEAD"), cancellable = true)
    private void saturn$silentInventoryButton(long window, MouseButtonInfo info, int action, CallbackInfo ci) {
        if (action != 0 && SaturnClient.MODULES.get(AutoTotemModule.class).silentBusy()) ci.cancel();
    }
}
