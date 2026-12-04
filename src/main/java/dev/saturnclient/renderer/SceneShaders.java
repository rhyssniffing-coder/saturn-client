package dev.saturnclient.renderer;

import com.mojang.renderpearl.api.pipeline.RenderPipeline;

import net.minecraft.client.gui.render.TextureSetup;

import org.joml.Matrix3x2fStack;

/**
 * Public entry points for the procedural 3D shaders (ringed planet, plain sphere)
 * so screens outside the renderer package can draw them. Colours are ARGB; only
 * their RGB is used.
 */
public final class SceneShaders {
    private SceneShaders() {
    }

    /**
     * A ringed planet with its moon, centred on {@code cx, cy}. {@code tilt} is the
     * ring tilt in degrees.
     */
    public static void planet(Renderer2D r, float cx, float cy, float radius, float tiltDegrees,
                              int light, int dark, int accent, float time) {
        body(r, cx, cy, radius, tiltDegrees, 3.15f, 1.35f, accent | 0xFF000000, light, dark, time, false);
    }

    /** A lone shaded sphere (no rings, no moon), e.g. a small moon. */
    public static void sphere(Renderer2D r, float cx, float cy, float radius, float spinDegrees,
                              int light, int dark, int accent, float time) {
        body(r, cx, cy, radius, spinDegrees, 1.35f, 1.35f, accent | 0xFF000000, light, dark, time, true);
    }

    private static void body(Renderer2D r, float cx, float cy, float radius, float tiltDegrees, float ex, float ey,
                             int colorA, int light, int dark, float time, boolean sphereOnly) {
        if (radius <= 0.01f) return;
        Matrix3x2fStack pose = r.graphics().pose();
        pose.pushMatrix();
        try {
            pose.translate(cx, cy);
            pose.rotate((float) Math.toRadians(tiltDegrees));
            quad(r, Pipelines.PLANET, -radius * ex, -radius * ey, radius * ex * 2, radius * ey * 2,
                    -ex, -ey, ex, ey, colorA, light, dark, time, sphereOnly);
        } finally {
            pose.popMatrix();
        }
    }

    /** Same vertex packing as packed_scene.vsh. */
    static void quad(Renderer2D r, RenderPipeline pipeline, float x, float y, float w, float h,
                     float lx0, float ly0, float lx1, float ly1, int colorA, int colorB, int colorC, float time,
                     boolean flag) {
        int bHi = hi12(colorB), bLo = lo12(colorB);
        int cHi = hi12(colorC), cLo = lo12(colorC);
        double wrapped = ((double) time) % 30000.0;
        float seconds = (float) Math.floor(wrapped);
        float fraction = (float) (wrapped - seconds) + (flag ? 2 : 0);
        r.submit(pipeline, TextureSetup.noTexture(), x, y, w, h, (vertices, pose) -> {
            vertices.addVertexWith2DPose(pose, x, y).setColor(colorA).setUv(seconds, fraction).setUv3(lx0, ly0)
                    .setUv1(bHi, bLo).setUv2(cHi, cLo);
            vertices.addVertexWith2DPose(pose, x, y + h).setColor(colorA).setUv(seconds, fraction).setUv3(lx0, ly1)
                    .setUv1(bHi, bLo).setUv2(cHi, cLo);
            vertices.addVertexWith2DPose(pose, x + w, y + h).setColor(colorA).setUv(seconds, fraction).setUv3(lx1, ly1)
                    .setUv1(bHi, bLo).setUv2(cHi, cLo);
            vertices.addVertexWith2DPose(pose, x + w, y).setColor(colorA).setUv(seconds, fraction).setUv3(lx1, ly0)
                    .setUv1(bHi, bLo).setUv2(cHi, cLo);
        });
    }

    private static int hi12(int color) {
        return ((color >> 16) & 0xFF) << 4 | ((color >> 8) & 0xFF) >> 4;
    }

    private static int lo12(int color) {
        return (((color >> 8) & 0xFF) & 15) << 8 | (color & 0xFF);
    }
}
