package dev.saturnclient.mixin;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.systems.modules.render.ShulkerPreviewModule;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.List;

@Mixin(Screen.class)
public abstract class ScreenTooltipMixin {
    @Inject(method = "getTooltipFromItem", at = @At("RETURN"), cancellable = true)
    private static void saturn$shulkerPreview(Minecraft client, ItemStack stack,
                                              CallbackInfoReturnable<List<Component>> cir) {
        var module = SaturnClient.MODULES.get(ShulkerPreviewModule.class);
        if (!module.isEnabled()) return;
        var original = cir.getReturnValue();
        var extended = new ArrayList<Component>(original.size() + 12);
        extended.addAll(original);
        module.appendPreview(stack, extended);
        cir.setReturnValue(List.copyOf(extended));
    }
}
