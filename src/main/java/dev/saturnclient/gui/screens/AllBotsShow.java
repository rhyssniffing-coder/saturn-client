package dev.saturnclient.gui.screens;

import dev.saturnclient.renderer.FrameClock;
import dev.saturnclient.renderer.ObservatoryPalette;
import dev.saturnclient.renderer.Renderer2D;
import dev.saturnclient.renderer.StarArt;
import dev.saturnclient.renderer.TextRenderer;
import dev.saturnclient.systems.stars.StarAudio;
import dev.saturnclient.systems.stars.StarCatcherModule;
import dev.saturnclient.systems.stars.StarHud;
import dev.saturnclient.systems.stars.StarMixer.Sound;

/**
 * Plays over the menu when a code has opened every bot: seven padlocks fly in, charge up and all spring open at once.
 * The times match the sound {@code unlock_all}, which is one clip.
 */
public final class AllBotsShow {
    private static final int WHITE = 0xFFFFFFFF;
    private static final String[] NAMES = {"Sword", "Crystal", "Mace", "Spear Mace", "Cart", "Diamond SMP", "SMP"};
    private static final int LOCKS = NAMES.length;
    private static final float FIRST = .25f, STEP = .16f, CHARGE = 1.3f, BOOM = 2.5f, SECOND = BOOM + 1.2f, END = 7.4f, FADE = .5f;

    private static boolean playing;
    private static boolean sounded;
    private static float time;
    private static float waited;

    private AllBotsShow() {
    }

    public static boolean playing() {
        return playing;
    }

    public static void start() {
        playing = true;
        sounded = false;
        time = waited = 0;
        StarAudio.open();
    }

    public static void stop() {
        if (!playing) return;
        playing = false;
        if (time < END - FADE) StarAudio.hush();
        StarAudio.close();
    }

    /** A click or key ends it early. */
    public static void skip() {
        if (waited < .5f || time >= END - FADE) return;
        time = END - FADE;
        StarAudio.hush();
    }

    public static void draw(Renderer2D r, float width, float height, float delta, boolean still) {
        // The sound is read in the background; the first lock waits for it, but never long.
        waited += delta;
        if (!sounded && (StarAudio.ready() || waited > 1.5f)) {
            sounded = true;
            StarAudio.volume(StarCatcherModule.shared().volume());
            StarAudio.play(still ? Sound.UNLOCK : Sound.UNLOCK_ALL, 1, .8f);
            if (still) time = BOOM + 1.5f;
        } else if (sounded) {
            time += Math.min(delta, .1f);
        }
        if (time >= END) {
            stop();
            return;
        }
        float ui = Math.max(.5f, Math.min(Math.min(width / 700f, height / 400f), 2.4f));
        float cx = width / 2, cy = height * .46f, after = time - BOOM;
        float in = FrameClock.smoothStep(Math.clamp(waited / .25f, 0, 1)), out = 1 - FrameClock.smoothStep(Math.clamp((time - END + FADE) / FADE, 0, 1));
        try (var fade = r.pushOpacity(in * out)) {
            r.fill(0, 0, width, height, 0xE6070414, false);
            float charge = Math.clamp((time - CHARGE) / (BOOM - CHARGE), 0, 1);
            if (after < 0) {
                charging(r, width, height, cx, cy, ui, charge);
            } else {
                opened(r, width, height, cx, cy, ui, after, still);
            }
            locks(r, width, height, cx, cy, ui, charge, after, still);
            if (after >= 0 && !still) {
                float flash = (float) Math.exp(-after * 7) * .75f;
                if (flash > .01f) r.fill(0, 0, width, height, ObservatoryPalette.alpha(0xFFFFF3D0, flash), false);
            }
        }
    }

    private static void charging(Renderer2D r, float width, float height, float cx, float cy, float ui, float charge) {
        StarArt.edgeGlow(r, width, height, 90 * ui, StarHud.heat((int) (charge * 7.9f)), .35f * charge * charge);
        if (charge <= 0) return;
        float reach = Math.max(width, height) * .6f;
        // Light is pulled in from all sides, faster and faster.
        for (int i = 0; i < 26; i++) {
            float life = (charge * charge * 4.5f + StarArt.hash(i * 5 + 2)) % 1;
            double angle = StarArt.hash(i * 3 + 1) * Math.PI * 2;
            float dx = (float) Math.cos(angle), dy = (float) Math.sin(angle), distance = reach * (1 - life) + 14 * ui;
            StarArt.meteor(r, cx + dx * distance, cy + dy * distance, -dx, -dy, (20 + 70 * charge) * ui, 1.7f * ui, StarHud.heat(i % 8),
                    charge * Math.min(1, life * 3), life, i, 0);
        }
        float core = (5 + 20 * charge * charge) * ui * (1 + .12f * (float) Math.sin(time * 60) * charge);
        r.sdf.shadow(cx - core, cy - core, core * 2, core * 2, core, 34 * ui * charge, ObservatoryPalette.alpha(StarArt.GOLD, .9f * charge));
        r.sdf.circle(cx, cy, core, ObservatoryPalette.alpha(0xFFFFF3D0, charge));
    }

    private static void opened(Renderer2D r, float width, float height, float cx, float cy, float ui, float after, boolean still) {
        float reach = (float) Math.hypot(width, height) / 2;
        float grow = still ? 1 : 1 - (float) Math.exp(-after * 5);
        StarArt.rays(r, cx, cy, reach * grow, still ? 0 : time * .22f, 14, StarArt.GOLD, .26f);
        StarArt.rays(r, cx, cy, reach * .8f * grow, still ? .2f : -time * .15f, 9, 0xFFC77DFF, .20f);
        if (!still) {
            wave(r, cx, cy, reach, ui, after, StarArt.GOLD);
            wave(r, cx, cy, reach, ui, after - .12f, 0xFFC77DFF);
            wave(r, cx, cy, reach, ui, time - SECOND, 0xFF7FE9FF);
            for (int i = 0; i < 34; i++) {
                float speed = .55f + .75f * StarArt.hash(i * 7 + 4), life = after * speed / 1.5f;
                if (life >= 1) continue;
                double angle = (i + StarArt.hash(i)) * Math.PI * 2 / 34;
                float dx = (float) Math.cos(angle), dy = (float) Math.sin(angle), distance = reach * 1.15f * (1 - (1 - life) * (1 - life));
                StarArt.meteor(r, cx + dx * distance, cy + dy * distance, dx, dy, 90 * ui * (1 - life) + 10 * ui, 3.4f * ui, StarHud.heat(i % 8),
                        Math.min(1, (1 - life) * 2), after, i, 3);
            }
            // Stardust drifts down for as long as the title stays.
            for (int i = 0; i < 46; i++) {
                float x = StarArt.hash(i * 9 + 1) * width + (float) Math.sin(after * 1.3f + i) * 12 * ui;
                float y = (StarArt.hash(i * 9 + 2) * height + after * (26 + 44 * StarArt.hash(i * 9 + 3)) * ui) % (height + 20 * ui) - 10 * ui;
                float twinkle = .5f + .5f * (float) Math.sin(after * 6 + i * 1.7f);
                StarArt.star(r, x, y, (2.2f + 3 * StarArt.hash(i * 9 + 5)) * ui, after + i, ObservatoryPalette.alpha(i % 3 == 0 ? WHITE : StarHud.heat(i % 8),
                        twinkle * Math.min(1, after * 1.5f)));
            }
        }
        TextRenderer big = r.text.withFont(TextRenderer.Font.HITMARKER);
        float hit = still ? 0 : (float) Math.exp(-after * 9), second = still ? 0 : time < SECOND ? 0 : (float) Math.exp(-(time - SECOND) * 7);
        float shake = still ? 0 : (float) Math.sin(after * 75) * 9 * ui * (float) Math.exp(-after * 6);
        float top = 30 * ui, main = 62 * ui, topWidth = big.measure("ALL BOTS", top).width(), mainWidth = big.measure("UNLOCKED", main).width();
        float line = cy - 74 * ui, titleY = line + top + 6 * ui;
        r.sdf.shadow(cx - mainWidth / 2, titleY + main * .2f, mainWidth, main * .6f, main * .3f, 30 * ui, ObservatoryPalette.alpha(0xFF070414, .8f));
        r.sdf.shadow(cx - mainWidth / 2, titleY + main * .2f, mainWidth, main * .6f, main * .3f, 34 * ui, ObservatoryPalette.alpha(StarArt.GOLD, .25f + .3f * second));
        StarArt.scaled(r, cx, titleY, 1 + 1.6f * hit + .08f * second, () -> {
            big.draw("ALL BOTS", cx - topWidth / 2 - shake, line, top, WHITE);
            float shine = still ? -9 : (after - .9f) * 1.6f % 2.2f;
            big.centeredColoredInBox("UNLOCKED", cx - mainWidth / 2 + shake, titleY, mainWidth, main, main, (x, y) -> {
                int gold = ObservatoryPalette.mix(0xFFFFF3D0, 0xFFFFB52E, Math.clamp((y - titleY) / main, 0, 1));
                float across = Math.abs((x - cx) / mainWidth + .5f + (y - titleY) / main * .08f - shine);
                return after < .9f ? gold : ObservatoryPalette.mix(gold, WHITE, Math.clamp(1 - across * 7, 0, 1));
            });
        });
        float hint = Math.clamp((after - 1.6f) * 2, 0, 1);
        r.text.withFont(TextRenderer.Font.INTER_SEMIBOLD).centered("Pick one in the Bots list and switch it on.", cx, cy + 116 * ui, 11 * ui, ObservatoryPalette.alpha(0xFFC9CCE6, hint));
    }

    private static void wave(Renderer2D r, float cx, float cy, float reach, float ui, float age, int color) {
        if (age <= 0 || age > 1.1f) return;
        float t = age / 1.1f, radius = reach * 1.1f * (1 - (1 - t) * (1 - t));
        r.sdf.border(cx - radius, cy - radius, radius * 2, radius * 2, radius, (1 - t) * 9 * ui + .4f, ObservatoryPalette.alpha(color, .9f * (1 - t)));
    }

    /** The padlocks land on a ring, are pulled together, and after the hit line up open above the names of their bots. */
    private static void locks(Renderer2D r, float width, float height, float cx, float cy, float ui, float charge, float after, boolean still) {
        float ring = 118 * ui * (1 - .42f * charge * charge), spin = time * .5f + charge * charge * charge * 7;
        TextRenderer bold = r.text.withFont(TextRenderer.Font.INTER_SEMIBOLD);
        for (int i = 0; i < LOCKS; i++) {
            float landed = time - FIRST - i * STEP;
            float arrive = Math.clamp(1 + landed / .2f, 0, 1);
            if (arrive <= 0) continue;
            int color = StarHud.heat(i + 1);
            double angle = i * Math.PI * 2 / LOCKS - Math.PI / 2 + (after < 0 ? spin : (BOOM * .5f + 7));
            float distance = ring + (1 - arrive) * (1 - arrive) * width * .5f;
            float jitter = after < 0 ? charge * charge * 3.5f * ui : 0;
            float x = cx + (float) Math.cos(angle) * distance + (StarArt.hash((int) (time * 60) * 7 + i) - .5f) * jitter;
            float y = cy + (float) Math.sin(angle) * distance + (StarArt.hash((int) (time * 60) * 7 + i + 50) - .5f) * jitter;
            float size = 34 * ui, open = 0;
            if (after >= 0) {
                float move = still ? 1 : FrameClock.smoothStep(Math.clamp((after - .1f - i * .05f) / .55f, 0, 1));
                float rowX = cx + (i - (LOCKS - 1) / 2f) * 88 * ui, rowY = cy + 62 * ui;
                float throwOut = still ? 0 : (float) Math.sin(Math.PI * move) * 60 * ui;
                x += (float) Math.cos(angle) * throwOut;
                y += (float) Math.sin(angle) * throwOut;
                x += (rowX - x) * move;
                y += (rowY - y) * move;
                open = still ? 1 : Math.clamp(after / .16f, 0, 1);
                float settle = still ? 0 : (float) Math.exp(-Math.max(0, after - .65f - i * .05f) * 8) * (move >= 1 ? 1 : 0);
                size *= 1 + .3f * settle + .06f * (float) Math.sin(after * 3 + i) * (still ? 0 : 1);
                bold.centered(NAMES[i], x, y + 24 * ui, 11 * ui, ObservatoryPalette.alpha(WHITE, move >= 1 ? 1 : 0));
            } else {
                float hit = landed > 0 ? (float) Math.exp(-landed * 11) : 0;
                size *= 1 + .45f * hit + .15f * charge;
                if (landed > 0 && landed < .4f) {
                    float t = landed / .4f, radius = (14 + 34 * t) * ui;
                    r.sdf.border(x - radius, y - radius, radius * 2, radius * 2, radius, 2.5f * ui * (1 - t) + .3f, ObservatoryPalette.alpha(color, 1 - t));
                }
                // Each lock feeds the light in the middle.
                if (charge > 0) r.sdf.roundLine(x, y, cx, cy, (1 + 2.2f * charge) * ui, ObservatoryPalette.alpha(color, .55f * charge));
            }
            float glow = 13 * ui;
            r.sdf.shadow(x - glow, y - glow, glow * 2, glow * 2, glow, (16 + 14 * charge) * ui, ObservatoryPalette.alpha(color, .55f * arrive));
            StarArt.padlock(r, x, y, size, open, after >= 0 ? StarArt.GOLD : ObservatoryPalette.mix(0xFFB9BED8, StarArt.GOLD, charge), arrive);
        }
    }
}
