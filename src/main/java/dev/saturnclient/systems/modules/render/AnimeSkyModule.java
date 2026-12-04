package dev.saturnclient.systems.modules.render;

import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.settings.ModeSetting;
import dev.saturnclient.settings.PercentSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.utils.render.PostEffectUtils;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.renderer.PostChain;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.util.ARGB;
import net.minecraft.world.level.material.FogType;
import org.joml.Matrix4f;

import java.util.Locale;

/**
 * Replaces the vanilla sky with a soft, anime-inspired gradient while leaving
 * world geometry, entities, and the HUD untouched.
 */
public final class AnimeSkyModule extends Module {
    private static final float FADE_SPEED = 6;

    private final ModeSetting theme = addSetting(new ModeSetting("Theme", "JJK",
            "JJK", "ATOT", "One Piece", "One peice", "Bleach", "Demon Slayer",
            "MHA", "Naruto", "Solo Leveling", "Frieren"));
    private final IntSetting horizon = addSetting(new IntSetting("Horizon", 55, 0, 100));
    private final PercentSetting opacity = addSetting(new PercentSetting("Opacity", 85));
    private final PercentSetting clouds = addSetting(new PercentSetting("Clouds", 70));
    private final PercentSetting stars = addSetting(new PercentSetting("Stars", 55));
    private final BooleanSetting nightOnly = addSetting(new BooleanSetting("Night Only", false));

    private final Matrix4f inverse = new Matrix4f();
    private final float[] inverseData = new float[16];
    private final long epoch = System.nanoTime();
    private float strength;
    private long lastFrame;

    public AnimeSkyModule() {
        super("Anime Sky", "Applies an anime-themed sky gradient, with presets such as JJK, ATOT, One Piece and Bleach.",
                Category.RENDER);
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

        if (strength <= 0 || camera.isPanoramicMode || camera.pos == null
                || camera.fogType == FogType.WATER || camera.fogType == FogType.LAVA
                || camera.fogType == FogType.POWDER_SNOW) return false;
        if (nightOnly.get() && brightness(camera) > 0.5f) return false;

        Palette palette = palette(theme.get());
        inverse.set(projection).mul(camera.viewRotationMatrix).invert().get(inverseData);
        float time = (float) (((now - epoch) * 1.0e-9) % 3600);
        float zeroToOne = RenderSystem.getDevice().getDeviceInfo().isZZeroToOne() ? 1 : 0;

        PostEffectUtils.writeUniform(chain, "SaturnAnimeSkyInverse", inverseData);
        PostEffectUtils.writeUniform(chain, "SaturnAnimeSkyConfig",
                horizon.get() / 100f, strength * opacity.get() / 100f, zeroToOne, 0,
                time, palette.id(), clouds.get() / 100f, stars.get() / 100f);
        PostEffectUtils.writeUniform(chain, "SaturnAnimeSkyTint",
                ARGB.redFloat(palette.top()), ARGB.greenFloat(palette.top()), ARGB.blueFloat(palette.top()), 1,
                ARGB.redFloat(palette.bottom()), ARGB.greenFloat(palette.bottom()), ARGB.blueFloat(palette.bottom()), 1,
                ARGB.redFloat(palette.accent()), ARGB.greenFloat(palette.accent()), ARGB.blueFloat(palette.accent()), 1,
                (float) camera.pos.x, (float) camera.pos.y, (float) camera.pos.z, 0);
        return true;
    }

    private static Palette palette(String name) {
        return switch (name.toLowerCase(Locale.ROOT)) {
            case "atot" -> new Palette(1, 0xFF82B9DE, 0xFFE6F0F4, 0xFF78B58E);
            case "one piece", "one peice" -> new Palette(2, 0xFF3F9BE0, 0xFFF6DCA7, 0xFFFFA044);
            case "bleach" -> new Palette(3, 0xFF3B225F, 0xFFD8C7F2, 0xFFE84A5F);
            case "demon slayer" -> new Palette(4, 0xFF17545F, 0xFFF1B9A6, 0xFFF2695A);
            case "mha" -> new Palette(5, 0xFF0F5A4B, 0xFFF2D35E, 0xFFE94560);
            case "naruto" -> new Palette(6, 0xFFE87936, 0xFF54347E, 0xFFFFD166);
            case "solo leveling" -> new Palette(7, 0xFF080D22, 0xFF4EA8DE, 0xFF915BFF);
            case "frieren" -> new Palette(8, 0xFF2C6B68, 0xFFD8F1E4, 0xFFF5D98B);
            default -> new Palette(0, 0xFF0B0A2A, 0xFF6B2FD9, 0xFFF2536D);
        };
    }

    private static float brightness(CameraRenderState camera) {
        var fog = camera.fogData;
        if (fog == null || fog.color == null) return 1;
        var color = fog.color;
        return Math.clamp(0.2126f * color.x + 0.7152f * color.y + 0.0722f * color.z, 0, 1);
    }

    private record Palette(float id, int top, int bottom, int accent) {
        Palette(int id, int top, int bottom, int accent) {
            this((float) id, top, bottom, accent);
        }
    }

    @Override
    protected void onEnable() {
        lastFrame = 0;
    }
}
