package dev.saturnclient.gui.fc27;

import com.mojang.renderpearl.api.pipeline.RenderPipeline;

import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;

import dev.saturnclient.renderer.Renderer2D;

/** Drawing helpers that map FC27's primitives onto Saturn Client's renderer. */
final class FcInk {
    private Renderer2D renderer;

    void begin(Renderer2D renderer) {
        this.renderer = renderer;
    }

    static int alpha(int color, float opacity) {
        float clamped = Math.clamp(opacity, 0, 1);
        return (color & 0xffffff) | (Math.round((color >>> 24) * clamped) << 24);
    }

    void rect(float x, float y, float width, float height, int color) {
        if ((color >>> 24) != 0) {
            renderer.fill(x, y, width, height, color);
        }
    }

    void image(String name, float x, float y, float width, float height, int tw, int th, int color) {
        image(FcAssets.texture(name), x, y, width, height, 0, 0, tw, th, tw, th, color);
    }

    void image(Identifier texture, float x, float y, float width, float height,
               int u, int v, int rw, int rh, int tw, int th, int color) {
        image(RenderPipelines.GUI_TEXTURED, texture, x, y, width, height, u, v, rw, rh, tw, th, color);
    }

    void glyph(RenderPipeline pipeline, Identifier texture, float x, float y, float width, float height,
               int u, int v, int rw, int rh, int tw, int th, int color) {
        image(pipeline, texture, x, y, width, height, u, v, rw, rh, tw, th, color);
    }

    private void image(RenderPipeline pipeline, Identifier texture, float x, float y, float width, float height,
                       int u, int v, int rw, int rh, int tw, int th, int color) {
        if ((color >>> 24) == 0 || width <= 0 || height <= 0) {
            return;
        }
        float u0 = (float) u / tw;
        float v0 = (float) v / th;
        float u1 = (float) (u + rw) / tw;
        float v1 = (float) (v + rh) / th;
        renderer.textures.region(pipeline, texture, x, y, width, height, u0, v0, u1, v1, color);
    }

    void line(float x1, float y1, float x2, float y2, float thickness, int color) {
        renderer.sdf.roundLine(x1, y1, x2, y2, thickness, color);
    }

    void chevron(float x, float y, float size, int color, boolean right) {
        if (right) {
            line(x, y - size / 2, x + size / 2, y, 2, color);
            line(x + size / 2, y, x, y + size / 2, 2, color);
        } else {
            line(x - size / 2, y - size / 4, x, y + size / 4, 2, color);
            line(x, y + size / 4, x + size / 2, y - size / 4, 2, color);
        }
    }

    void outline(float x, float y, float width, float height, int color) {
        rect(x, y, width, 1, color);
        rect(x, y + height - 1, width, 1, color);
        rect(x, y, 1, height, color);
        rect(x + width - 1, y, 1, height, color);
    }

    void pill(float x, float y, float width, float height, int color) {
        rounded(x, y, width, height, height / 2, color);
    }

    void rounded(float x, float y, float width, float height, float radius, int color) {
        renderer.sdf.roundedRect(x, y, width, height, radius, color);
    }

    void star(float x, float y, float size, int color) {
        for (int i = 0; i < 5; i++) {
            double a = -Math.PI / 2 + i * Math.PI * 2 / 5;
            double b = a + Math.PI * 4 / 5;
            line(x + (float) Math.cos(a) * size, y + (float) Math.sin(a) * size,
                    x + (float) Math.cos(b) * size, y + (float) Math.sin(b) * size, size / 4, color);
        }
    }
}
