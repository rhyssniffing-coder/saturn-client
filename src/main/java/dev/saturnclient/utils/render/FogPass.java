package dev.saturnclient.utils.render;

import net.minecraft.client.renderer.RenderPassLayouts;
import dev.saturnclient.systems.modules.render.PostProcessingModule;
import dev.saturnclient.SaturnClient;
import dev.saturnclient.systems.modules.render.AmbienceModule;
import dev.saturnclient.systems.modules.render.AnimeSkyModule;
import dev.saturnclient.systems.modules.render.WetFloorModule;
import dev.saturnclient.systems.modules.render.FogModule;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.resource.CrossFrameResourcePool;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.PostChain;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.resources.Identifier;
import org.joml.Matrix4f;
import dev.saturnclient.mixin.PreparedFrameInvoker;
import net.minecraft.client.renderer.feature.FeatureFrameContext;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.feature.phase.FeatureRenderPhase;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;

import java.util.Set;

public final class FogPass {
    private static final Identifier CHAIN = SaturnClient.id("accent_fog");
    private static final Identifier AMBIENCE = SaturnClient.id("ambience");
    private static final Identifier ANIME_SKY = SaturnClient.id("anime_sky");
    private static final Identifier WET_FLOOR = SaturnClient.id("wet_floor");
    private static CameraRenderState camera;
    private static final Matrix4f projection = new Matrix4f();
    private static CrossFrameResourcePool pool;

    private FogPass() {
    }

    public static void prepare(CameraRenderState frameCamera, Matrix4f frameProjection, CrossFrameResourcePool resourcePool) {
        camera = frameCamera;
        projection.set(frameProjection);
        pool = resourcePool;
    }

    public static void finish() {
        camera = null;
        pool = null;
        deferredFrame = null;
        deferredPhases.clear();
        deferredContext = null;
    }

    private static FeatureRenderDispatcher.PreparedFrame deferredFrame;
    private static final List<FeatureRenderPhase<?>> deferredPhases = new ArrayList<>();
    private static FeatureFrameContext deferredContext;

    public static boolean deferCustomGeometry(FeatureRenderDispatcher.PreparedFrame frame, FeatureRenderPhase<?> phase,
                                              FeatureFrameContext context) {
        if (camera == null || pool == null || !PostProcessingModule.active()
                || !wantsAmbience() && !wantsAnimeSky() && !wantsWetFloor() && !SaturnClient.MODULES.get(FogModule.class).rendering()) return false;
        if (deferredFrame != frame) {
            deferredPhases.clear();
        }
        deferredFrame = frame;
        deferredPhases.add(phase);
        deferredContext = context;
        return true;
    }

    public static void drawDeferred(RenderTarget target) {
        if (deferredFrame == null) return;
        var frame = deferredFrame;
        var phases = List.copyOf(deferredPhases);
        var context = deferredContext;
        deferredFrame = null;
        deferredPhases.clear();
        deferredContext = null;
        var pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                () -> "Saturn Client custom geometry after fog", RenderPassLayouts.COLOR_DEPTH, target.getColorTextureView(), Optional.empty(),
                target.getDepthTextureView(), OptionalDouble.empty());
        try {
            RenderSystem.bindDefaultUniforms(pass);
            for (var phase : phases) {
                ((PreparedFrameInvoker) (Object) frame).saturn$executePhase(phase, context, pass);
            }
        } finally {
            pass.close();
        }
    }

    public static void apply(RenderTarget target) {
        if (camera == null || pool == null || !PostProcessingModule.active()) return;
        var fog = Minecraft.getInstance().getShaderManager().getPostChain(CHAIN, Set.of(PostChain.MAIN_TARGET_ID));
        if (fog != null && SaturnClient.MODULES.get(FogModule.class).configure(fog, camera, projection)) process(fog, target);
    }

    public static boolean wantsAmbience() {
        return camera != null && pool != null && PostProcessingModule.active()
                && SaturnClient.MODULES.get(AmbienceModule.class).rendering();
    }

    public static PostChain ambience() {
        if (camera == null || pool == null) return null;
        var chain = Minecraft.getInstance().getShaderManager().getPostChain(AMBIENCE, Set.of(PostChain.MAIN_TARGET_ID));
        return chain != null && SaturnClient.MODULES.get(AmbienceModule.class).configure(chain, camera, projection, false) ? chain : null;
    }

    public static boolean wantsAnimeSky() {
        return camera != null && pool != null && PostProcessingModule.active()
                && SaturnClient.MODULES.get(AnimeSkyModule.class).rendering();
    }

    public static PostChain animeSky() {
        if (camera == null || pool == null) return null;
        var chain = Minecraft.getInstance().getShaderManager().getPostChain(ANIME_SKY, Set.of(PostChain.MAIN_TARGET_ID));
        return chain != null && SaturnClient.MODULES.get(AnimeSkyModule.class).configure(chain, camera, projection) ? chain : null;
    }

    public static void applyAmbience(PostChain chain, RenderTarget target) {
        process(chain, target);
    }

    public static void applyAnimeSky(PostChain chain, RenderTarget target) {
        process(chain, target);
    }

    private static void process(PostChain chain, RenderTarget target) {
        var previousProjection = RenderSystem.getProjectionMatrixBuffer();
        var previousType = RenderSystem.getProjectionType();
        try {
            chain.process(target, pool);
        } finally {
            RenderSystem.setProjectionMatrix(previousProjection, previousType);
        }
    }

    public static boolean wantsWetFloor() {
        return camera != null && pool != null && PostProcessingModule.active()
                && SaturnClient.MODULES.get(WetFloorModule.class).rendering();
    }

    public static PostChain wetFloor() {
        if (camera == null || pool == null) return null;
        var chain = Minecraft.getInstance().getShaderManager().getPostChain(WET_FLOOR, Set.of(PostChain.MAIN_TARGET_ID));
        return chain != null && SaturnClient.MODULES.get(WetFloorModule.class).configure(chain, camera, projection) ? chain : null;
    }

    public static void applyWetFloor(PostChain chain, RenderTarget target) {
        process(chain, target);
    }
}