package dev.saturnclient.systems.modules.render;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.saturnclient.renderer.ThemeColors;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.PercentSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.utils.render.PostEffectUtils;
import net.minecraft.client.Minecraft;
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
    private final BooleanSetting onlyRaining = addSetting(new BooleanSetting("Only when raining", true));
    private final Matrix4f inverse = new Matrix4f();
    private final float[] inverseData = new float[16];
    private final long epoch = System.nanoTime();
    private float strength;
    private float rainFade;
    private long lastFrame;

    public WetFloorModule() {
        super("Wet Floor", "Makes ground surfaces look wet with subtle reflections.", Category.RENDER);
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
        float rainTarget = onlyRaining.get() ? Minecraft.getInstance().level != null
                ? Minecraft.getInstance().level.getRainLevel(1.0f) : 0 : 1;
        rainFade += (rainTarget - rainFade) * (1 - (float) Math.exp(-2 * delta));
        if (Math.abs(rainTarget - rainFade) < 0.005f) rainFade = rainTarget;
        if (strength <= 0 || rainFade <= 0.01f || camera.isPanoramicMode || camera.fogType == FogType.WATER
                || camera.fogType == FogType.LAVA || camera.fogType == FogType.POWDER_SNOW || camera.pos == null) return false;
        inverse.set(projection).mul(camera.viewRotationMatrix).invert().get(inverseData);
        float time = (float) (((now - epoch) * 1.0e-9) % 3600);
        int accent = tint.get() ? ThemeColors.primary() : 0xFFFFFFFF;
        PostEffectUtils.writeUniform(chain, "SaturnWetFloorInverse", inverseData);
        PostEffectUtils.writeUniform(chain, "SaturnWetFloorConfig",
                strength * rainFade * reflection.get() / 100f, strength * rainFade * wetness.get() / 100f,
                ripple.get() / 100f * (0.4f + 0.6f * rainFade), time,
                (float) camera.pos.x, (float) camera.pos.y, (float) camera.pos.z, rainFade);
        PostEffectUtils.writeUniform(chain, "SaturnWetFloorTint",
                ARGB.redFloat(accent), ARGB.greenFloat(accent), ARGB.blueFloat(accent),
                RenderSystem.getDevice().getDeviceInfo().isZZeroToOne() ? 1 : 0);
        return true;
    }

    @Override
    protected void onEnable() {
        lastFrame = 0;
    }
}