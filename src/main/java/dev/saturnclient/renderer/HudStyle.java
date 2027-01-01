package dev.saturnclient.renderer;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.RenderPipelines;
import org.joml.Matrix3x2fc;

import java.util.Locale;

/** The shared look of every HUD element: slanted solid slabs, like a scoreboard, with heavy type on them. */
public final class HudStyle {
    /** How far a slab leans, as a share of its height. */
    public static final float LEAN = 0.26f;
    /** Corner radius for the editor's outline; slabs have sharp corners. */
    public static final float RADIUS = 1;
    private static final int DROP = 0x58000000;

    private HudStyle() {
    }

    /** Slab colour: nearly black with a hint of the theme. */
    public static int base() {
        return SaturnStyle.mix(0xFF0A0A0F, SaturnStyle.secondary(), 0.10f);
    }

    /** The dark slab behind text, slightly see-through. */
    public static int dark() {
        return SaturnStyle.alpha(base(), 0xE0);
    }

    /** The theme colour, lifted where needed so that it stays readable on a dark slab. */
    public static int accent() {
        return readable(SaturnStyle.accent());
    }

    public static int secondary() {
        return readable(SaturnStyle.secondary());
    }

    /** For the smallest captions: lighter still, because thin letters need more contrast than big ones. */
    public static int caption() {
        return lifted(SaturnStyle.accent(), 0.74f);
    }

    public static int readable(int color) {
        return lifted(color, 0.55f);
    }

    private static int lifted(int color, float wanted) {
        float light = luminance(color);
        return light >= wanted ? color | 0xFF000000 : SaturnStyle.mix(color, 0xFFFFFFFF, (wanted - light) / (1 - light));
    }

    /** Black or white, whichever reads better on the given colour. */
    public static int on(int color) {
        return luminance(color) > 0.5f ? 0xFF0B0B10 : 0xFFFFFFFF;
    }

    private static float luminance(int color) {
        return ((color >> 16 & 255) * 0.299f + (color >> 8 & 255) * 0.587f + (color & 255) * 0.114f) / 255;
    }

    public static float lean(float height) {
        return height * LEAN;
    }

    /** The heavy display type, or the normal one when it lacks a character of the text. */
    public static TextRenderer heavy(Renderer2D renderer, String text) {
        boolean known = text.codePoints().allMatch(code -> TextRenderer.canDisplay(TextRenderer.Font.HITMARKER, code));
        return renderer.text.withFont(known ? TextRenderer.Font.HITMARKER : TextRenderer.Font.INTER_SEMIBOLD);
    }

    /** Capitals for the heavy type. Its own space is so narrow that words run together, so each one is doubled. */
    public static String caps(String text) {
        return text.toUpperCase(Locale.ROOT).replace(" ", "  ");
    }

    /** A block that leans to the right. Its box is x to x + width, corners included. */
    public static void slab(Renderer2D renderer, float x, float y, float width, float height, int color) {
        slab(renderer, x, y, width, height, color, color);
    }

    public static void slab(Renderer2D renderer, float x, float y, float width, float height, int left, int right) {
        float lean = Math.min(lean(height), width);
        shape(renderer, x + lean, x + width, x, x + width - lean, y, height, left, right);
    }

    /** A slab with a hard shadow, for blocks that stand on their own over the world. */
    public static void solid(Renderer2D renderer, float x, float y, float width, float height, int color) {
        slab(renderer, x + 1.5f, y + 1.5f, width, height, DROP);
        slab(renderer, x, y, width, height, color);
    }

    /** Four-cornered block with level top and bottom. The sloping sides are feathered, so they stay smooth. */
    public static void shape(Renderer2D renderer, float topLeft, float topRight, float bottomLeft, float bottomRight,
                             float y, float height, int left, int right) {
        float edge = renderer.pixelSize() * 0.6f;
        float from = Math.min(topLeft, bottomLeft) - edge;
        float to = Math.max(topRight, bottomRight) + edge;
        renderer.submit(RenderPipelines.GUI, TextureSetup.noTexture(), from, y, to - from, height, (vertices, pose) -> {
            float bottom = y + height;
            band(vertices, pose, topLeft - edge, topLeft + edge, bottomLeft - edge, bottomLeft + edge, y, bottom, left & 0xFFFFFF, left);
            band(vertices, pose, topLeft + edge, topRight - edge, bottomLeft + edge, bottomRight - edge, y, bottom, left, right);
            band(vertices, pose, topRight - edge, topRight + edge, bottomRight - edge, bottomRight + edge, y, bottom, right, right & 0xFFFFFF);
        });
    }

    private static void band(VertexConsumer vertices, Matrix3x2fc pose, float topLeft, float topRight, float bottomLeft,
                             float bottomRight, float top, float bottom, int left, int right) {
        if (topRight < topLeft || bottomRight < bottomLeft) return;
        vertices.addVertexWith2DPose(pose, topLeft, top).setColor(left);
        vertices.addVertexWith2DPose(pose, bottomLeft, bottom).setColor(left);
        vertices.addVertexWith2DPose(pose, bottomRight, bottom).setColor(right);
        vertices.addVertexWith2DPose(pose, topRight, top).setColor(right);
    }

    /** A row of leaning blocks that light up from the left. Amount runs from 0 to 1. */
    public static void segments(Renderer2D renderer, float x, float y, float width, float height, int count, float gap,
                                float amount, int color) {
        float lean = lean(height);
        float each = (width - lean - gap * (count - 1)) / count;
        for (int i = 0; i < count; i++) {
            float part = Math.clamp(amount * count - i, 0, 1);
            if (part <= 0.02f) return;
            slab(renderer, x + i * (each + gap), y, each * part + lean, height, color);
        }
    }

    /** One short message on a slab, shown where an element has nothing to list yet. */
    public static void empty(Renderer2D renderer, String text, float x, float y, float height) {
        solid(renderer, x, y, emptyWidth(renderer, text, height), height, dark());
        slab(renderer, x, y, lean(height) + 5, height, accent());
        var font = heavy(renderer, text);
        font.draw(text, x + lean(height) + 11, font.topInBox(y, height, 11), 11, SaturnStyle.text());
    }

    public static float emptyWidth(Renderer2D renderer, String text, float height) {
        return heavy(renderer, text).measure(text, 11).width() + lean(height) * 2 + 18;
    }
}
