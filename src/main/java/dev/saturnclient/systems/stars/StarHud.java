package dev.saturnclient.systems.stars;

import dev.saturnclient.renderer.FrameClock;
import dev.saturnclient.renderer.ObservatoryPalette;
import dev.saturnclient.renderer.Renderer2D;
import dev.saturnclient.renderer.StarArt;
import dev.saturnclient.renderer.TextRenderer;

/** Score displays of the shooting star game, used by the game itself and by the tutorial. */
public final class StarHud {
    private static final int WHITE = 0xFFFFFFFF;
    private static final int SOFT = 0xFFC9CCE6;
    /** One colour per multiplier step, from cool to very hot. */
    private static final int[] HEAT = {0xFF7FE9FF, 0xFF6FD3FF, 0xFF8E9BFF, 0xFFC77DFF, 0xFFFF6BCB, 0xFFFF7A59, 0xFFFFB03B, 0xFFFFE36E};

    private StarHud() {
    }

    public static int heat(int tier) {
        return HEAT[Math.clamp(tier, 0, HEAT.length - 1)];
    }

    /** Big streak counter with its multiplier. {@code pop} 0..1 is how recent the last catch is. */
    public static void streak(Renderer2D r, float cx, float top, float ui, StarStreak streak, float pop, float beat, float alpha) {
        if (alpha <= .01f) return;
        int color = heat(streak.tier());
        TextRenderer big = r.text.withFont(TextRenderer.Font.HITMARKER), bold = r.text.withFont(TextRenderer.Font.INTER_SEMIBOLD);
        String count = String.valueOf(streak.count()), factor = "x" + streak.multiplier();
        float size = 46 * ui, small = 9 * ui, factorSize = 19 * ui;
        float width = big.measure(count, size).width(), factorWidth = big.measure(factor, factorSize).width() + 14 * ui;
        try (var fade = r.pushOpacity(alpha)) {
            bold.centered("STREAK", cx, top, small, SOFT);
            float cy = top + small + 5 * ui + size / 2;
            r.sdf.shadow(cx - width / 2, cy - size * .3f, width, size * .6f, size * .3f, 16 * ui, ObservatoryPalette.alpha(color, .30f + .25f * pop + .12f * beat));
            StarArt.scaled(r, cx, cy, 1 + .28f * pop + .04f * beat, () -> big.centeredColoredInBox(count, cx - width / 2, cy - size / 2, width, size, size,
                    (x, y) -> ObservatoryPalette.mix(WHITE, color, Math.clamp((y - cy) / size + .55f, 0, 1))));
            float fx = cx + width / 2 + 14 * ui, fy = cy - 13 * ui;
            StarArt.scaled(r, fx + factorWidth / 2, fy + 13 * ui, 1 + .18f * pop, () -> {
                r.sdf.roundedRect(fx, fy, factorWidth, 26 * ui, 8 * ui, ObservatoryPalette.alpha(color, .95f));
                big.centeredInBox(factor, fx, fy, factorWidth, 26 * ui, factorSize, 0xFF12101F);
            });
            float barWidth = 150 * ui, barTop = cy + size / 2 + 6 * ui;
            StarArt.bar(r, cx - barWidth / 2, barTop, barWidth, 5 * ui, streak.tierProgress(), color, 1);
            bold.centered("+" + BotUnlock.format(streak.points()) + " points", cx, barTop + 11 * ui, 11 * ui, WHITE);
        }
    }

    /** Padlock, name and progress of the bot that comes next. */
    public static void nextBot(Renderer2D r, float x, float y, float w, float h, float ui, int points, int accent, float alpha) {
        if (alpha <= .01f) return;
        BotUnlock next = BotUnlock.next();
        TextRenderer bold = r.text.withFont(TextRenderer.Font.INTER_SEMIBOLD);
        try (var fade = r.pushOpacity(alpha)) {
            r.sdf.shadow(x, y + 3 * ui, w, h, 10 * ui, 9 * ui, 0x59000000);
            r.blur.liquidGlass(r, x, y, w, h, 10 * ui, 0xFF0B0A1C, 0, .62f, 0);
            r.sdf.border(x, y, w, h, 10 * ui, .8f * ui, 0x38FFFFFF);
            float cy = y + h / 2, textX = x + 30 * ui, right = x + w - 11 * ui;
            StarArt.star(r, x + 16 * ui, cy, 9 * ui, 0, StarArt.GOLD);
            float size = 11 * ui, small = 8.5f * ui;
            String total = BotUnlock.format(points);
            bold.draw(total, textX, r.text.topInBox(y + 2 * ui, h * .56f, size), size, WHITE);
            float after = textX + bold.measure(total, size).width() + 4 * ui;
            String unit = points == 1 ? "point" : "points";
            float unitWidth = r.text.measure(unit, small).width(), lock = 18 * ui;
            String label = next == null ? "All bots unlocked" : next.title + " at " + BotUnlock.format(next.points);
            boolean roomy = right - r.text.measure(label, small).width() - lock > after + unitWidth;
            // A narrow window keeps what matters: how many points there are and which bot they lead to.
            if (!roomy) label = next == null ? "All unlocked" : next.title;
            float labelX = right - r.text.measure(label, small).width();
            if (roomy) r.text.draw(unit, after, r.text.topInBox(y + 2.4f * ui, h * .56f, small), small, SOFT);
            if (labelX - (next == null ? 0 : lock) > after - 3 * ui) {
                r.text.draw(label, labelX, r.text.topInBox(y + 2.4f * ui, h * .56f, small), small, SOFT);
                if (next != null) StarArt.padlock(r, labelX - 9 * ui, y + 1.4f * ui + h * .28f, 11 * ui, 0, 0xFFB9BED8, 1);
            }
            StarArt.bar(r, textX, y + h * .66f, right - textX, 4.5f * ui, next == null ? 1 : next.progress(points), accent, 1);
        }
    }

    /** "SWORD BOT UNLOCKED" with the padlock springing open; {@code age} in seconds. */
    public static void unlocked(Renderer2D r, float cx, float cy, float ui, BotUnlock unlock, float age, boolean still) {
        unlocked(r, cx, cy, ui, unlock.title.toUpperCase(java.util.Locale.ROOT) + " UNLOCKED",
                unlock == BotUnlock.SWORD ? "Auto Bot and Bot Thoughts too. Find them under Bots." : "Find it under Bots in the menu.", age, still);
    }

    public static void unlocked(Renderer2D r, float cx, float cy, float ui, String title, String extra, float age, boolean still) {
        float length = 3.4f;
        if (age < 0 || age > length) return;
        float in = FrameClock.smoothStep(Math.clamp(age / .22f, 0, 1)), out = 1 - FrameClock.smoothStep(Math.clamp((age - length + .4f) / .4f, 0, 1));
        float open = still ? 1 : Math.clamp((age - .13f) / .38f, 0, 1);
        TextRenderer big = r.text.withFont(TextRenderer.Font.HITMARKER);
        float size = 24 * ui, small = 10 * ui, w = Math.max(big.measure(title, size).width(), r.text.measure(extra, small).width()) + 92 * ui, h = 58 * ui;
        float x = cx - w / 2, y = cy - h / 2;
        try (var fade = r.pushOpacity(in * out)) {
            StarArt.scaled(r, cx, cy, still ? 1 : .8f + .2f * in + .05f * (float) Math.exp(-Math.max(0, age - .3f) * 7), () -> {
                r.sdf.shadow(x, y, w, h, 14 * ui, 22 * ui, ObservatoryPalette.alpha(StarArt.GOLD, .55f));
                r.sdf.roundedRect(x, y, w, h, 14 * ui, 0xF20F0C1E);
                r.sdf.gradientBorder(x, y, w, h, 14 * ui, 1.6f * ui, 0xFFFFE9B0, 0x80FFC94D, 0xFFFFC94D, 0x80FFE9B0);
                StarArt.padlock(r, x + 34 * ui, cy + 2 * ui, 36 * ui, open, StarArt.GOLD, 1);
                big.draw(title, x + 66 * ui, big.topInBox(y + 8 * ui, size, size), size, 0xFFFFE9B0);
                r.text.draw(extra, x + 67 * ui, y + 38 * ui, small, SOFT);
            });
        }
        if (still || age < .4f || age > 1.4f) return;
        float t = age - .4f;
        for (int i = 0; i < 22; i++) {
            double angle = i * Math.PI * 2 / 22 + StarArt.hash(i) * .4;
            float reach = (30 + 90 * StarArt.hash(i * 3 + 1)) * ui * (1 - (1 - t) * (1 - t));
            StarArt.star(r, x + 34 * ui + (float) Math.cos(angle) * reach, cy + (float) Math.sin(angle) * reach + 30 * ui * t * t,
                    4.5f * ui * (1 - t), t * 4 + i, ObservatoryPalette.alpha(i % 3 == 0 ? WHITE : StarArt.GOLD, 1 - t));
        }
    }
}
