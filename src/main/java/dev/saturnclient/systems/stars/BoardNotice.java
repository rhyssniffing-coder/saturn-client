package dev.saturnclient.systems.stars;

import dev.saturnclient.audio.SaturnSounds;
import dev.saturnclient.audio.UiSounds;
import dev.saturnclient.renderer.FrameClock;
import dev.saturnclient.renderer.ObservatoryPalette;
import dev.saturnclient.renderer.Renderer2D;
import dev.saturnclient.renderer.StarArt;
import dev.saturnclient.renderer.TextRenderer;

/**
 * Tells players once, on the title screen, that the leaderboard shows their name and points. The first score is sent
 * after they had time to read it. There is nothing to choose here: everyone with points is on the board.
 */
public final class BoardNotice {
    private static final float SECONDS = 15;
    private static final float[] OK = new float[4];
    private static float shown;

    private BoardNotice() {
    }

    /** Draws the notice with its top right corner at {@code right}, {@code top} while it has not been seen. */
    public static void draw(Renderer2D r, float right, float top, float ui, float delta, float opacity, double mx, double my) {
        OK[2] = 0;
        if (StarBank.noticeSeen() || !Leaderboard.online() || !StarBank.played() || opacity < .5f) return;
        shown += Math.min(delta, .1f);
        if (shown > SECONDS) {
            done();
            return;
        }
        TextRenderer bold = r.text.withFont(TextRenderer.Font.INTER_SEMIBOLD);
        float in = FrameClock.smoothStep(Math.clamp(shown / .35f, 0, 1)), w = 236 * ui, h = 58 * ui, x = right - w, y = top + (1 - in) * 8 * ui;
        try (var fade = r.pushOpacity(in * opacity)) {
            r.sdf.shadow(x, y + 2 * ui, w, h, 10 * ui, 10 * ui, 0x80000000);
            r.sdf.roundedRect(x, y, w, h, 10 * ui, 0xF20F0C1E);
            r.sdf.border(x, y, w, h, 10 * ui, ui, ObservatoryPalette.alpha(StarArt.GOLD, .8f));
            StarArt.podium(r, x + 17 * ui, y + 15 * ui, 11 * ui, StarArt.GOLD, 1);
            bold.draw("You're on the leaderboard", x + 30 * ui, y + 9.5f * ui, 10.5f * ui, 0xFFFFFFFF);
            r.text.draw("Everyone can see your Minecraft", x + 11 * ui, y + 27 * ui, 9 * ui, 0xFFC9CCE0);
            r.text.draw("name, points and best streak.", x + 11 * ui, y + 39 * ui, 9 * ui, 0xFFC9CCE0);
            OK[2] = 40 * ui;
            OK[3] = 20 * ui;
            OK[0] = x + w - OK[2] - 9 * ui;
            OK[1] = y + h - OK[3] - 9 * ui;
            boolean hot = over(mx, my);
            r.sdf.roundedRect(OK[0], OK[1], OK[2], OK[3], 7 * ui, hot ? 0xFFFFDF8F : StarArt.GOLD);
            bold.centeredInBox("OK", OK[0], OK[1], OK[2], OK[3], 10 * ui, 0xFF17131F);
        }
    }

    public static boolean clicked(double mx, double my) {
        if (!over(mx, my)) return false;
        UiSounds.play(SaturnSounds.CLICK);
        done();
        return true;
    }

    private static void done() {
        OK[2] = 0;
        StarBank.markNoticeSeen();
        Leaderboard.update();
    }

    private static boolean over(double mx, double my) {
        return OK[2] > 0 && mx >= OK[0] && mx <= OK[0] + OK[2] && my >= OK[1] && my <= OK[1] + OK[3];
    }
}
