package dev.saturnclient.systems.modules.render;

import dev.saturnclient.renderer.ThemeColors;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.PercentSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.utils.render.PostEffectUtils;
import net.minecraft.client.renderer.PostChain;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.util.ARGB;
import net.minecraft.world.level.material.FogType;
import org.joml.Matrix4f;

public final class WetFloorModule extends Module {
    private static final float FADE_SPEED = 5;
    private final PercentSetting reflection = addSetting(new PercentSetting("Reflection", 70));
    private final PercentSetting wetness = addSetting(new PercentSetting("Wetness", 60));
    private final PercentSetting ripple = addSetting(new PercentSetting("Ripple", 35));
    private final BooleanSetting tint = addSetting(new BooleanSetting("Tint", true));
    private final Matrix4f inverse = new Matrix4f();
    private final float[] inverseData = new float[16];
    private final long epoch = System.nanoTime();
    private float strength;
    private long lastFrame;

    public WetFloorModule() {
        super("WetFloor", "Makes ground surfaces look wet with subtle reflections.", Category.RENDER);
    }

    public boolean rendering() {
        return isEnabled() || strength > 0;
    }

    public boolean configure(PostChain chain, CameraRenderState camera, Matrix4f projection) {
        long now = System.nanoTime();
        float delta = lastFrame == 0 ? 0 : Math.min(0.1f, (now - lastFrame) * 1.0e-9f);
        lastFrame = now;
        float target = isEnabled() ? 1 : 0;
        strength += (target - strength) * (1 - (float) Math.exp(-FADE_SPEED * delta));
        if (Math.abs(target - strength) < 0.001f) strength = target;
        if (strength <= 0 || camera.isPanoramicMode || camera.fogType == FogType.WATER
                || camera.fogType == FogType.LAVA || camera.fogType == FogType.POWDER_SNOW || camera.pos == null) return false;
        inverse.set(projection).mul(camera.viewRotationMatrix).invert().get(inverseData);
        float time = (float) (((now - epoch) * 1.0e-9) % 3600);
        int accent = tint.get() ? ThemeColors.primary() : 0xFFFFFFFF;
        PostEffectUtils.writeUniform(chain, "SaturnWetFloorInverse", inverseData);
        PostEffectUtils.writeUniform(chain, "SaturnWetFloorConfig",
                strength * reflection.get() / 100f, strength * wetness.get() / 100f, ripple.get() / 100f, time,
                (float) camera.pos.x, (float) camera.pos.y, (float) camera.pos.z, 0);
        PostEffectUtils.writeUniform(chain, "SaturnWetFloorTint",
                ARGB.redFloat(accent), ARGB.greenFloat(accent), ARGB.blueFloat(accent), 1);
        return true;
    }

    @Override
    protected void onEnable() {
        lastFrame = 0;
    }
}