package dev.saturnclient.renderer;

import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.RenderPipelines;

/** Drawings shared by the shooting star game, the padlocks in the bot list and the tutorial. */
public final class StarArt {
    public static final int GOLD = 0xFFFFC94D;
    public static final int FAKE = 0xFFFF3B4E;
    private static final int WHITE = 0xFFFFFFFF;

    private StarArt() {
    }

    /** Draws scaled around a point. Text keeps one size this way, so growing text is not laid out every frame. */
    public static void scaled(Renderer2D r, float cx, float cy, float scale, Runnable drawing) {
        if (scale <= .001f) return;
        var pose = r.graphics().pose();
        pose.pushMatrix();
        try {
            pose.translate(cx, cy);
            pose.scale(scale, scale);
            pose.translate(-cx, -cy);
            drawing.run();
        } finally {
            pose.popMatrix();
        }
    }

    /**
     * A shooting star with its head at {@code x, y}, flying towards {@code dx, dy}.
     *
     * @param size head radius
     */
    public static void meteor(Renderer2D r, float x, float y, float dx, float dy, float length, float size, int color,
                              float alpha, float life, int seed, int sparks) {
        if (alpha <= .01f) return;
        float tailX = x - dx * length, tailY = y - dy * length, nx = -dy, ny = dx;
        int soft = color & 0xFFFFFF;
        streak(r, tailX, tailY, x, y, nx * size * 1.5f, ny * size * 1.5f, soft, ObservatoryPalette.alpha(color, .34f * alpha));
        streak(r, x - dx * length * .72f, y - dy * length * .72f, x, y, nx * size * .55f, ny * size * .55f, soft,
                ObservatoryPalette.alpha(ObservatoryPalette.mix(color, WHITE, .7f), .95f * alpha));
        for (int i = 0; i < sparks; i++) {
            float along = hash(seed * 13 + i) * .85f, side = (hash(seed * 17 + i) - .5f) * size * 4.5f * (.4f + life);
            float glint = alpha * (1 - along) * (.5f + .5f * (float) Math.sin(life * 30 + i * 2.1f));
            r.sdf.circle(x - dx * length * along + nx * side, y - dy * length * along + ny * side + life * 3, size * .16f,
                    ObservatoryPalette.alpha(ObservatoryPalette.mix(color, WHITE, .6f), glint));
        }
        r.sdf.shadow(x - size * .6f, y - size * .6f, size * 1.2f, size * 1.2f, size * .6f, size * 1.7f, ObservatoryPalette.alpha(color, .85f * alpha));
        star(r, x, y, size * 1.75f, life * 2.2f, ObservatoryPalette.alpha(color, alpha));
        star(r, x, y, size * 1.15f, life * 2.2f, ObservatoryPalette.alpha(WHITE, alpha));
    }

    /** The fake star: a dark jagged rock with a red tail and a cross, so shape tells it apart as well as colour. */
    public static void fake(Renderer2D r, float x, float y, float dx, float dy, float length, float size, float alpha, float life, int seed) {
        if (alpha <= .01f) return;
        float nx = -dy, ny = dx;
        float flicker = .8f + .2f * (float) Math.sin(life * 41);
        streak(r, x - dx * length, y - dy * length, x, y, nx * size * 1.5f, ny * size * 1.5f, FAKE & 0xFFFFFF,
                ObservatoryPalette.alpha(FAKE, .55f * alpha * flicker));
        r.sdf.shadow(x - size * .7f, y - size * .7f, size * 1.4f, size * 1.4f, size * .7f, size * 1.6f, ObservatoryPalette.alpha(FAKE, .8f * alpha));
        for (int i = 0; i < 6; i++) {
            double angle = i * Math.PI / 3 + life * 3;
            float reach = size * (1.05f + .45f * hash(seed * 7 + i));
            r.sdf.roundLine(x, y, x + (float) Math.cos(angle) * reach, y + (float) Math.sin(angle) * reach, size * .75f,
                    ObservatoryPalette.alpha(0xFF3A0A14, alpha));
        }
        r.sdf.circle(x, y, size * .95f, ObservatoryPalette.alpha(0xFF26060E, alpha));
        float k = size * .48f;
        int cross = ObservatoryPalette.alpha(0xFFFF6B78, alpha);
        r.sdf.roundLine(x - k, y - k, x + k, y + k, size * .28f, cross);
        r.sdf.roundLine(x + k, y - k, x - k, y + k, size * .28f, cross);
    }

    /** Four-pointed glint. */
    public static void star(Renderer2D r, float x, float y, float radius, float turn, int color) {
        float inner = radius * .27f;
        float[] px = new float[8], py = new float[8];
        for (int i = 0; i < 8; i++) {
            double angle = turn + i * Math.PI / 4;
            float reach = i % 2 == 0 ? radius : inner;
            px[i] = x + (float) Math.sin(angle) * reach;
            py[i] = y - (float) Math.cos(angle) * reach;
        }
        r.submit(RenderPipelines.GUI, TextureSetup.noTexture(), x - radius, y - radius, radius * 2, radius * 2, (vertices, pose) -> {
            for (int i = 0; i < 8; i += 2) {
                int before = (i + 7) % 8, after = i + 1;
                vertices.addVertexWith2DPose(pose, x, y).setColor(color);
                vertices.addVertexWith2DPose(pose, px[after], py[after]).setColor(color);
                vertices.addVertexWith2DPose(pose, px[i], py[i]).setColor(color);
                vertices.addVertexWith2DPose(pose, px[before], py[before]).setColor(color);
            }
        });
    }

    /**
     * A padlock centred on {@code cx, cy}; {@code open} 0..1 lifts and turns the shackle.
     *
     * @param size height of the closed lock
     */
    public static void padlock(Renderer2D r, float cx, float cy, float size, float open, int metal, float alpha) {
        if (alpha <= .01f) return;
        float w = size * .74f, h = size * .54f, top = cy - size * .04f, arch = w * .30f, line = size * .125f;
        int light = ObservatoryPalette.alpha(ObservatoryPalette.mix(metal, WHITE, .45f), alpha);
        int dark = ObservatoryPalette.alpha(ObservatoryPalette.shade(metal, .62f), alpha);
        float lift = size * .16f * Math.min(1, open * 2), swing = Math.clamp(open * 2 - 1, 0, 1);
        // The shackle turns round its right leg, seen as its width shrinking and flipping over.
        float right = cx + arch, leftLeg = right - arch * 2 * (float) Math.cos(swing * Math.PI * .72f);
        float base = top - size * .16f - lift, mid = (right + leftLeg) / 2, half = (right - leftLeg) / 2;
        int steel = ObservatoryPalette.alpha(ObservatoryPalette.mix(metal, 0xFFE8ECF8, .72f), alpha);
        float lastX = right, lastY = base;
        for (int i = 1; i <= 12; i++) {
            double angle = i * Math.PI / 12;
            float x = mid + half * (float) Math.cos(angle), y = base - arch * 1.05f * (float) Math.sin(angle);
            r.sdf.roundLine(lastX, lastY, x, y, line, steel);
            lastX = x;
            lastY = y;
        }
        r.sdf.roundLine(right, base, right, top + size * .06f, line, steel);
        r.sdf.roundLine(leftLeg, base, leftLeg, top + size * .06f - lift - (open > 0 ? size * .03f : 0), line, steel);
        r.sdf.gradientRoundedRect(cx - w / 2, top, w, h, size * .13f, light, dark, dark, light);
        r.sdf.border(cx - w / 2, top, w, h, size * .13f, Math.max(.4f, size * .035f), ObservatoryPalette.alpha(WHITE, .45f * alpha));
        int hole = ObservatoryPalette.alpha(0xFF17131F, .9f * alpha);
        r.sdf.circle(cx, top + h * .40f, size * .085f, hole);
        r.sdf.roundLine(cx, top + h * .42f, cx, top + h * .70f, size * .075f, hole);
    }

    /** Three steps of a winners' podium, {@code size} wide. */
    public static void podium(Renderer2D r, float cx, float cy, float size, int color, float alpha) {
        float w = size * .29f, base = cy + size * .4f;
        float[] heights = {.52f, .80f, .36f};
        for (int i = 0; i < 3; i++) {
            float h = heights[i] * size;
            r.sdf.roundedRect(cx + (i - 1) * size * .335f - w / 2, base - h, w, h, size * .06f, ObservatoryPalette.alpha(i == 1 ? color : ObservatoryPalette.mix(color, WHITE, .35f), i == 1 ? alpha : alpha * .75f));
        }
    }

    /** Wedges of light round a point, brightest in the middle. */
    public static void rays(Renderer2D r, float cx, float cy, float radius, float turn, int count, int color, float alpha) {
        if (alpha <= .005f || radius <= 1) return;
        int on = ObservatoryPalette.alpha(color, alpha), off = color & 0xFFFFFF;
        double half = Math.PI / count * .5;
        r.submit(RenderPipelines.GUI, TextureSetup.noTexture(), cx - radius, cy - radius, radius * 2, radius * 2, (vertices, pose) -> {
            for (int i = 0; i < count; i++) {
                double angle = turn + i * Math.PI * 2 / count;
                vertices.addVertexWith2DPose(pose, cx, cy).setColor(on);
                for (int k = 1; k >= -1; k--) {
                    vertices.addVertexWith2DPose(pose, cx + (float) Math.sin(angle + half * k) * radius, cy - (float) Math.cos(angle + half * k) * radius).setColor(off);
                }
            }
        });
    }

    /** Pill progress bar. */
    public static void bar(Renderer2D r, float x, float y, float w, float h, float share, int color, float alpha) {
        r.sdf.roundedRect(x, y, w, h, h / 2, ObservatoryPalette.alpha(0xFF000000, .5f * alpha));
        r.sdf.border(x, y, w, h, h / 2, Math.max(.3f, h * .12f), ObservatoryPalette.alpha(WHITE, .22f * alpha));
        float filled = w * Math.clamp(share, 0, 1);
        if (filled < h * .5f) return;
        filled = Math.max(h, filled);
        int light = ObservatoryPalette.alpha(ObservatoryPalette.mix(color, WHITE, .4f), alpha), full = ObservatoryPalette.alpha(color, alpha);
        r.sdf.gradientRoundedRect(x, y, filled, h, h / 2, full, full, light, light);
    }

    /** Coloured light coming in from the edges of the screen. */
    public static void edgeGlow(Renderer2D r, float width, float height, float depth, int color, float alpha) {
        if (alpha <= .005f) return;
        int on = ObservatoryPalette.alpha(color, alpha), off = color & 0xFFFFFF;
        r.gradient(0, 0, width, depth, on, off, off, on, false);
        r.gradient(0, height - depth, width, depth, off, on, on, off, false);
        r.gradient(0, 0, depth, height, on, on, off, off, false);
        r.gradient(width - depth, 0, depth, height, off, off, on, on, false);
    }

    /** Wedge from a point to a wide end, fading in along its length. The pipeline hides quads wound the other way. */
    private static void streak(Renderer2D r, float x0, float y0, float x1, float y1, float nx, float ny, int from, int to) {
        float reach = Math.abs(nx) + Math.abs(ny);
        float left = Math.min(x0, x1) - reach, top = Math.min(y0, y1) - reach;
        r.submit(RenderPipelines.GUI, TextureSetup.noTexture(), left, top, Math.abs(x1 - x0) + reach * 2, Math.abs(y1 - y0) + reach * 2,
                (vertices, pose) -> {
                    vertices.addVertexWith2DPose(pose, x0, y0).setColor(from);
                    vertices.addVertexWith2DPose(pose, x0, y0).setColor(from);
                    vertices.addVertexWith2DPose(pose, x1 + nx, y1 + ny).setColor(to);
                    vertices.addVertexWith2DPose(pose, x1 - nx, y1 - ny).setColor(to);
                });
    }

    public static float hash(int value) {
        int h = value * 374761393;
        h = (h ^ h >>> 13) * 1274126177;
        return ((h ^ h >>> 16) & 0xFFFFFF) / (float) 0x1000000;
    }
}
