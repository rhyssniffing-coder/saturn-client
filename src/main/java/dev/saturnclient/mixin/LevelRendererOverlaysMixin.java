package dev.saturnclient.mixin;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.renderer.CombatLagRenderer;
import dev.saturnclient.renderer.TargetEspRenderer;
import dev.saturnclient.renderer.TargetStrafeRingRenderer;
import dev.saturnclient.renderer.TrajectoryRenderer;
import dev.saturnclient.systems.modules.client.StreamProofModule;
import dev.saturnclient.systems.modules.movement.TargetStrafeModule;
import dev.saturnclient.systems.modules.render.HitEffectsModule;
import dev.saturnclient.systems.modules.render.PlaceModule;
import dev.saturnclient.systems.modules.render.TargetEspModule;
import dev.saturnclient.systems.modules.render.TotemPopChamsModule;
import dev.saturnclient.systems.modules.render.TrajectoryModule;
import dev.saturnclient.systems.modules.render.esp.EspModule;
import dev.saturnclient.systems.modules.render.esp.WorldEspModule;
import dev.saturnclient.systems.utility.WorkRenderer;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelRenderer.class)
public abstract class LevelRendererOverlaysMixin {
    @Inject(method = "submitEntities", at = @At("TAIL"))
    private void saturn$submitOverlays(PoseStack pose, LevelRenderState state, SubmitNodeCollector collector, CallbackInfo ci) {
        if (!StreamProofModule.hideHud()) {
            TrajectoryRenderer.submit(SaturnClient.MODULES.get(TrajectoryModule.class), pose, state, collector);
            TargetStrafeRingRenderer.submit(SaturnClient.MODULES.get(TargetStrafeModule.class), pose, state, collector);
            TargetEspRenderer.submit(SaturnClient.MODULES.get(TargetEspModule.class), pose, state, collector);
            SaturnClient.MODULES.get(HitEffectsModule.class).submit(pose, state, collector);
            SaturnClient.MODULES.get(TotemPopChamsModule.class).submit(pose, state, collector);
            CombatLagRenderer.submit(pose, state, collector);
            WorkRenderer.submit(pose, state, collector);
            SaturnClient.MODULES.get(PlaceModule.class).submit(pose, state, collector);
        }
        if (!StreamProofModule.hideEsp()) {
            SaturnClient.MODULES.get(EspModule.class).submitWorld(pose, state, collector);
            WorldEspModule.submit(pose, state, collector);
        }
    }
}
