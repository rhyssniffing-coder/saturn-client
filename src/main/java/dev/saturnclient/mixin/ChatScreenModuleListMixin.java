package dev.saturnclient.mixin;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.gui.screens.HudChatOverlay;
import dev.saturnclient.systems.modules.client.ClickGuiModule;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ChatScreen.class)
public abstract class ChatScreenModuleListMixin extends Screen {
    @Unique
    private HudChatOverlay saturn$hudOverlay;

    protected ChatScreenModuleListMixin(Component title) {
        super(title);
    }

    @Unique
    private HudChatOverlay saturn$overlay() {
        if (saturn$hudOverlay == null) {
            saturn$hudOverlay = new HudChatOverlay(SaturnClient.MODULES, SaturnClient.MODULES.get(ClickGuiModule.class)::accentColor);
        }
        return saturn$hudOverlay;
    }

    @Inject(method = "init", at = @At("TAIL"))
    private void saturn$initHudOverlay(CallbackInfo ci) {
        saturn$overlay().init(width, height);
    }

    @Inject(method = "resize", at = @At("TAIL"))
    private void saturn$resizeHudOverlay(int width, int height, CallbackInfo ci) {
        saturn$overlay().resize(width, height);
    }

    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void saturn$renderHudOverlay(GuiGraphicsExtractor graphics, CallbackInfo ci) {
        saturn$overlay().extractRenderState(graphics);
    }

    @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
    private void saturn$interactWithHud(MouseButtonEvent event, boolean doubleClick, CallbackInfoReturnable<Boolean> ci) {
        if (saturn$overlay().mouseClicked(event, doubleClick)) ci.setReturnValue(true);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double deltaX, double deltaY) {
        return saturn$overlay().mouseDragged(event, deltaX, deltaY) || super.mouseDragged(event, deltaX, deltaY);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        return saturn$overlay().mouseReleased(event) || super.mouseReleased(event);
    }

    @Inject(method = "removed", at = @At("HEAD"))
    private void saturn$stopHudEditing(CallbackInfo ci) {
        if (saturn$hudOverlay != null) saturn$hudOverlay.removed();
    }

    @Inject(method = "mouseScrolled", at = @At("HEAD"), cancellable = true)
    private void saturn$resizeHud(double mouseX, double mouseY, double horizontal, double vertical,
                                CallbackInfoReturnable<Boolean> ci) {
        if (saturn$overlay().mouseScrolled(mouseX, mouseY, horizontal, vertical)) ci.setReturnValue(true);
    }

}
