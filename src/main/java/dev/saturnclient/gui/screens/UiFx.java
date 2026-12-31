package dev.saturnclient.gui.screens;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.renderer.FrameClock;
import dev.saturnclient.renderer.ObservatoryPalette;
import dev.saturnclient.renderer.Renderer2D;
import dev.saturnclient.systems.modules.client.ClickGuiModule;

import java.util.ArrayList;
import java.util.List;

/**
 * The small effects all Saturn screens share: the ring of a click, the sparks of a switch and the light that runs
 * round a panel when it opens. Positions are screen coordinates. Nothing shows while menu animations are reduced.
 */
public final class UiFx {
    private enum Kind {TAP, ON, OFF, WAVE}

    private static final class Effect {
        Kind kind;
        float x, y, size, age, life;
        int color, seed;
    }

    private static final int WHITE = 0xFFFFFFFF;
    private static final int MOST = 24;
    private static final List<Effect> EFFECTS = new ArrayList<>();
    private static final FrameClock CLOCK = new FrameClock();
    private static int seeds;

    private UiFx() {
    }

    /** A thin ring where the mouse went down. */
    public static void tap(double x, double y) {
        add(Kind.TAP, (float) x, (float) y, 1, .42f, accent());
    }

    /** Sparks for something that was switched on. */
    public static void on(double x, double y) {
        add(Kind.ON, (float) x, (float) y, 1, .62f, accent());
    }

    /** A ring that closes: something was switched off. */
    public static void off(double x, double y) {
        add(Kind.OFF, (float) x, (float) y, 1, .34f, 0xFFB4B6C6);
    }

    /** A wide ring with sparks, for the big moments. */
    public static void wave(double x, double y, float size, int color) {
        add(Kind.WAVE, (float) x, (float) y, size, .95f, color | 0xFF000000);
    }

    /** Takes the big rings away when the page they belong to is left. */
    static void calm() {
        EFFECTS.removeIf(effect -> effect.kind == Kind.WAVE);
    }

    private static boolean still() {
        return SaturnClient.MODULES.get(ClickGuiModule.class).reduceMotion();
    }

    private static int accent() {
        return SaturnClient.MODULES.get(ClickGuiModule.class).accentColor() | 0xFF000000;
    }

    private static void add(Kind kind, float x, float y, float size, float life, int color) {
        if (still()) return;
        if (EFFECTS.isEmpty()) CLOCK.reset();
        if (EFFECTS.size() >= MOST) EFFECTS.removeFirst();
        Effect effect = new Effect();
        effect.kind = kind;
        effect.x = x;
        effect.y = y;
        effect.size = size;
        effect.life = life;
        effect.color = color;
        effect.seed = seeds++ * 17;
        EFFECTS.add(effect);
    }

    /** Draws what is still running on top of everything. {@code height} is the height of the screen. */
    public static void draw(Renderer2D r, float height) {
        if (EFFECTS.isEmpty()) return;
        float delta = Math.min(CLOCK.nextDelta(), .05f), unit = Math.clamp(height / 540, .5f, 2.2f);
        r.graphics().nextStratum();
        for (Effect effect : EFFECTS) {
            float t = Math.min(1, effect.age / effect.life);
            switch (effect.kind) {
                case TAP -> tap(r, effect, t, unit);
                case ON -> on(r, effect, t, unit);
                case OFF -> off(r, effect, t, unit);
                case WAVE -> wave(r, effect, t);
            }
            effect.age += delta;
        }
        EFFECTS.removeIf(effect -> effect.age >= effect.life);
    }

    private static void tap(Renderer2D r, Effect e, float t, float unit) {
        int light = ObservatoryPalette.mix(e.color, WHITE, .5f);
        float dot = 6 * unit * (1 - t);
        if (dot > .4f) r.sdf.shadow(e.x - dot / 2, e.y - dot / 2, dot, dot, dot / 2, 7 * unit, ObservatoryPalette.alpha(light, .55f * (1 - t)));
        ring(r, e.x, e.y, (3 + 13 * out(t)) * unit, 1.6f * unit * (1 - t) + .3f, ObservatoryPalette.alpha(light, .9f * (1 - t) * (1 - t)));
    }

    private static void on(Renderer2D r, Effect e, float t, float unit) {
        int light = ObservatoryPalette.mix(e.color, WHITE, .45f);
        ring(r, e.x, e.y, (6 + 20 * out(t)) * unit, 1.3f * unit * (1 - t) + .3f, ObservatoryPalette.alpha(light, .8f * (1 - t) * (1 - t)));
        sparks(r, e, t, 12, 9 * unit, 26 * unit, 1.1f * unit, light);
    }

    private static void off(Renderer2D r, Effect e, float t, float unit) {
        float in = (1 - t) * (1 - t);
        ring(r, e.x, e.y, (2 + 14 * in) * unit, 1.3f * unit, ObservatoryPalette.alpha(e.color, .7f * (float) Math.sin(Math.PI * Math.min(1, t + .12f))));
    }

    private static void wave(Renderer2D r, Effect e, float t) {
        int light = ObservatoryPalette.mix(e.color, WHITE, .4f);
        for (int i = 0; i < 2; i++) {
            float k = (t - i * .14f) / .86f;
            if (k <= 0) continue;
            ring(r, e.x, e.y, e.size * (.15f + .85f * out(k)), e.size * .028f * (1 - k) + .3f, ObservatoryPalette.alpha(i == 0 ? light : e.color, .8f * (1 - k) * (1 - k)));
        }
        sparks(r, e, t, 26, e.size * .25f, e.size * 1.05f, e.size * .010f, light);
    }

    private static void ring(Renderer2D r, float x, float y, float radius, float line, int color) {
        r.sdf.border(x - radius, y - radius, radius * 2, radius * 2, radius, line, color);
    }

    private static void sparks(Renderer2D r, Effect e, float t, int count, float from, float to, float line, int light) {
        for (int i = 0; i < count; i++) {
            float a = hash(e.seed + i), b = hash(e.seed + i * 7 + 3), k = Math.min(1, t / (.55f + .45f * b));
            if (k >= 1) continue;
            double angle = (i + a * 1.8f) * Math.PI * 2 / count;
            float dx = (float) Math.cos(angle), dy = (float) Math.sin(angle);
            float head = from + (to - from) * (.35f + .65f * b) * out(k), tail = head - (to - from) * (.10f + .16f * a) * (1 - k);
            // They sink a little on their way out.
            float sink = (to - from) * .10f * k * k;
            r.sdf.roundLine(e.x + dx * tail, e.y + dy * tail + sink, e.x + dx * head, e.y + dy * head + sink,
                    Math.max(.5f, line * (1 - .5f * k)), ObservatoryPalette.alpha(i % 3 == 0 ? WHITE : light, .95f * (1 - k)));
        }
    }

    /** Two lights that start in the upper left corner, run round a panel and meet in the lower right one; {@code t} 0..1. */
    public static void trace(Renderer2D r, float x, float y, float w, float h, float radius, float t, float line, int color) {
        if (t <= 0 || t >= 1) return;
        int light = ObservatoryPalette.mix(color | 0xFF000000, WHITE, .6f);
        float half = w + h - radius * .43f, head = half * 1.25f * FrameClock.smoothStep(t), length = half * .25f, fade = Math.min(1, (1 - t) * 3);
        // Short steps, so that the light follows the round corners.
        int steps = Math.clamp((int) (length / (radius * .3f)), 18, 90);
        for (int side = 0; side < 2; side++) {
            float[] last = null;
            for (int i = 0; i <= steps; i++) {
                float at = head - length * i / steps;
                if (at < 0 || at > half) {
                    last = null;
                    continue;
                }
                float[] p = edge(x, y, w, h, radius, at, side == 1);
                float k = 1 - i / (float) steps;
                if (last != null) {
                    // A little short at both ends: overlapping see-through ends would show as beads.
                    float thick = line * (.6f + 1.4f * k), dx = p[0] - last[0], dy = p[1] - last[1];
                    float cut = Math.min(.45f, thick * .36f / Math.max(.01f, (float) Math.hypot(dx, dy)));
                    r.sdf.roundLine(last[0] + dx * cut, last[1] + dy * cut, p[0] - dx * cut, p[1] - dy * cut, thick,
                            ObservatoryPalette.alpha(light, .95f * k * k * fade));
                }
                last = p;
            }
            if (head <= half) {
                float[] p = edge(x, y, w, h, radius, head, side == 1);
                r.sdf.shadow(p[0] - line, p[1] - line, line * 2, line * 2, line, line * 9, ObservatoryPalette.alpha(light, .7f * fade));
            }
        }
    }

    /** Point on the edge, {@code at} along the way over the top and down the right, or down the left and along the bottom. */
    private static float[] edge(float x, float y, float w, float h, float radius, float at, boolean mirrored) {
        float first = (mirrored ? h : w) - radius, bend = radius * (float) Math.PI / 2, along, across;
        if (at <= first) {
            along = at;
            across = at < radius ? radius - (float) Math.sqrt(Math.max(0, radius * radius - (radius - at) * (radius - at))) : 0;
        } else if (at <= first + bend) {
            double turn = (at - first) / radius;
            along = first + radius * (float) Math.sin(turn);
            across = radius - radius * (float) Math.cos(turn);
        } else {
            along = first + radius;
            across = at - first - bend + radius;
        }
        return mirrored ? new float[]{x + across, y + along} : new float[]{x + along, y + across};
    }

    static float out(float t) {
        float u = 1 - Math.clamp(t, 0, 1);
        return 1 - u * u * u;
    }

    private static float hash(int value) {
        int n = value * 374761393 + 668265263;
        n = (n ^ n >>> 13) * 1274126177;
        return ((n ^ n >>> 16) & 0xFFFFFF) / (float) 0x1000000;
    }
}
