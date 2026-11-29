package dev.saturnclient.mixin;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.events.OverlayRenderEvent;
import dev.saturnclient.gui.screens.HudEditorScreen;
import dev.saturnclient.renderer.BlurRenderer;
import dev.saturnclient.systems.hud.HudElement;
import dev.saturnclient.systems.hud.HudOrder;
import dev.saturnclient.systems.modules.client.StreamProofModule;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.state.gui.GuiRenderState;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Gui.class)
public abstract class GuiModuleListMixin {
    @Shadow
    @Final
    private Minecraft minecraft;
    @Shadow
    @Final
    private GuiRenderState guiRenderState;

    @Inject(method = "extractRenderState", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/Hud;extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/client/DeltaTracker;)V"))
    private void saturn$hudEditorGrid(CallbackInfo ci) {
        if (!(minecraft.gui.screen() instanceof HudEditorScreen)) return;
        var window = minecraft.getWindow();
        var graphics = new GuiGraphicsExtractor(minecraft, guiRenderState,
                (int) minecraft.mouseHandler.getScaledXPos(window), (int) minecraft.mouseHandler.getScaledYPos(window));
        HudEditorScreen.drawGrid(minecraft, graphics);
        graphics.nextStratum();
    }

    @Inject(method = "extractRenderState", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/Hud;extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/client/DeltaTracker;)V",
            shift = At.Shift.AFTER))
    private void saturn$moduleList(CallbackInfo ci) {
        if (minecraft.player == null || minecraft.level == null || StreamProofModule.hideHud()) return;
        var window = minecraft.getWindow();
        var graphics = new GuiGraphicsExtractor(minecraft, guiRenderState,
                (int) minecraft.mouseHandler.getScaledXPos(window), (int) minecraft.mouseHandler.getScaledYPos(window));
        graphics.nextStratum();
        BlurRenderer.endGroup(graphics);
        SaturnClient.EVENTS.post(new OverlayRenderEvent(minecraft, graphics));
        for (HudElement hud : HudOrder.ordered(SaturnClient.MODULES.modules())) {
            BlurRenderer.endGroup(graphics);
            hud.render(minecraft, graphics);
        }
        BlurRenderer.endGroup(graphics);
        graphics.nextStratum();
    }
}
