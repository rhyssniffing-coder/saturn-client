package dev.saturnclient.mixin;

import net.minecraft.client.Minecraft;
import dev.saturnclient.utils.player.InputTaps;
import dev.saturnclient.SaturnClient;
import dev.saturnclient.systems.modules.combat.AutoTotemModule;

import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.input.KeyEvent;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(KeyboardHandler.class)
public abstract class KeyboardHandlerSilentInventoryMixin {
    @Inject(method = "keyPress", at = @At("HEAD"), cancellable = true)
    private void saturn$silentInventory(long window, int action, KeyEvent event, CallbackInfo ci) {
        if (action != 0 && SaturnClient.MODULES.get(AutoTotemModule.class).silentBusy()) {
            ci.cancel();
            return;
        }
        if (action == 1 && Minecraft.getInstance().gui.screen() == null) InputTaps.pressed(event.key());
    }
}
