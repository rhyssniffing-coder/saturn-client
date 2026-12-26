package dev.saturnclient.gui.screens;

import dev.saturnclient.renderer.FrameClock;
import dev.saturnclient.renderer.ObservatoryPalette;
import dev.saturnclient.renderer.StarArt;
import dev.saturnclient.systems.gamble.Mines;
import dev.saturnclient.systems.gamble.Table;
import dev.saturnclient.systems.stars.BotUnlock;
import dev.saturnclient.systems.stars.StarAudio;
import dev.saturnclient.systems.stars.StarCatcherModule;
import dev.saturnclient.systems.stars.StarMixer.Sound;

import java.util.List;
import java.util.Locale;

import static dev.saturnclient.gui.screens.GambleKit.*;

/** The page of Mines: bet and number of mines on the left, the field on the right. */
final class GambleMines {
    private static final int[] PRESETS = {1, 3, 5, 10, 24};
    private static int mines = 3;

    private final GambleKit kit;
    private final float[] opened = new float[Mines.TILES];
    private float sinceEnd = 99, sinceOpen = 99;
    private float[] slider = new float[4];
    private boolean sliding;

    GambleMines(GambleKit kit) {
        this.kit = kit;
        java.util.Arrays.fill(opened, 99);
    }

    private static Mines game() {
        return Table.MINES;
    }

    static boolean running() {
        return game().state() == Mines.State.PLAYING;
    }

    // ------------------------------------------------------------------ play

    /** The main button and the space bar. */
    void act() {
        kit.commit();
        if (running()) {
            List<BotUnlock> unlocked = Table.cashOut();
            if (unlocked == null) refuse();
            else won(unlocked);
            return;
        }
        if (!Table.startMines(kit.bet(), mines)) {
            refuse();
            return;
        }
        java.util.Arrays.fill(opened, 99);
        sinceEnd = sinceOpen = 99;
        StarAudio.play(Sound.CHIP, 1, .7f);
    }

    private void open(int tile, float x, float y) {
        List<BotUnlock> unlocked = Table.openTile(tile);
        if (unlocked == null) return;
        opened[tile] = sinceOpen = 0;
        if (game().state() == Mines.State.LOST) {
            sinceEnd = 0;
            StarAudio.play(Sound.EXPLODE, 1, .85f);
            StarAudio.crash();
            kit.burst(x, y, 34, 1, true);
            return;
        }
        // Rarer tiles sound and feel bigger, as in a long star streak.
        float heat = (float) Math.min(1, Math.log(Mines.multiplier(game().mines(), game().found())) / 3);
        StarAudio.caught(game().found(), heat);
        kit.burst(x, y, 8 + Math.round(10 * heat), .45f + .35f * heat, false);
        if (game().state() == Mines.State.WON) won(unlocked);
        else if (game().found() >= 2 && StarCatcherModule.shared().music()) StarAudio.music(Math.min(4, 1 + game().found() / 3));
    }

    private void won(List<BotUnlock> unlocked) {
        sinceEnd = 0;
        StarAudio.fadeOut();
        boolean huge = game().payout() >= game().bet() * 5L;
        StarAudio.play(huge ? Sound.BIG_WIN : Sound.WIN, 1, huge ? .85f : .7f);
        kit.burst(gridX + gridSize / 2, gridY + gridSize / 2, huge ? 70 : 36, huge ? 2 : 1.3f, false);
        kit.unlocks.addAll(unlocked);
    }

    private void setMines(int value) {
        int next = Math.clamp(value, 1, Mines.MOST_MINES);
        if (next != mines) StarAudio.play(Sound.CHIP, .9 + next * .012, .35f);
        mines = next;
    }

    // ------------------------------------------------------------------ drawing

    private float gridX, gridY, gridSize = 1;

    void draw(float top) {
        float ui = kit.ui, room = kit.height - top - 14 * ui;
        sinceEnd += kit.delta;
        sinceOpen += kit.delta;
        for (int i = 0; i < opened.length; i++) opened[i] += kit.delta;
        float gap = 16 * ui, panel = 196 * ui;
        gridSize = Math.min(room, kit.width - panel - gap - 28 * ui);
        float left = (kit.width - panel - gap - gridSize) / 2;
        float y = top + (room - gridSize) / 2;
        gridX = left + panel + gap;
        gridY = y;
        float h = Math.min(room, Math.max(gridSize, 270 * ui));
        controls(left, top + (room - h) / 2, panel, h);
        grid();
    }

    private void controls(float x, float y, float w, float h) {
        float ui = kit.ui, pad = 12 * ui, in = x + pad, iw = w - pad * 2;
        boolean playing = running();
        Mines game = game();
        kit.panel(x, y, w, h);
        kit.bold.draw("YOUR BET", in, y + 11 * ui, 8.5f * ui, SOFT);
        kit.betField(in, y + 24 * ui, iw, 27 * ui, !playing);
        kit.betButtons(in, y + 56 * ui, iw, 19 * ui, 5 * ui, !playing);

        int count = playing ? game.mines() : mines;
        float my = y + 87 * ui;
        kit.bold.draw("MINES", in, my, 8.5f * ui, SOFT);
        String number = count + " of 25";
        kit.bold.draw(number, in + iw - kit.bold.measure(number, 9 * ui).width(), my, 9 * ui, WHITE);
        slider(in, my + 15 * ui, iw, count, !playing);
        float bw = (iw - 4 * 4 * ui) / 5;
        for (int i = 0; i < PRESETS.length; i++) {
            int preset = PRESETS[i];
            kit.button("mines" + preset, in + i * (bw + 4 * ui), my + 33 * ui, bw, 17 * ui, String.valueOf(preset), 9.5f * ui,
                    count == preset ? ObservatoryPalette.shade(kit.accent, .8f) : DARK, WHITE, !playing, () -> setMines(preset));
        }

        float button = 36 * ui, by = y + h - pad - button, ly = my + 62 * ui;
        int bet = playing ? game.bet() : kit.bet(), found = playing ? game.found() : 0;
        double now = Mines.multiplier(count, found), next = Mines.multiplier(count, Math.min(found + 1, Mines.TILES - count));
        line(in, ly, iw, playing && found > 0 ? "Worth now" : "First tile pays", playing && found > 0 ? "x" + factor(now) : "x" + factor(next), StarArt.GOLD);
        if (playing && found > 0) line(in, ly + 14 * ui, iw, "Next tile", "x" + factor(next), WHITE);
        else line(in, ly + 14 * ui, iw, "Most you can win", BotUnlock.format(bet == 0 ? 0 : Mines.worth(bet, count, Mines.TILES - count)), WHITE);
        double chance = playing ? game.chance() : (Mines.TILES - count) / (double) Mines.TILES;
        line(in, ly + 28 * ui, iw, "Next tile is safe", Math.round(chance * 100) + "%", chance >= .75 ? GOOD : chance >= .45 ? 0xFFFFD27A : BAD);

        if (playing) {
            boolean can = game.found() > 0;
            float pulse = can && !kit.still ? .5f + .5f * (float) Math.sin(kit.time * 5) : 0;
            if (can) kit.r.sdf.shadow(in, by, iw, button, 9 * ui, (6 + 8 * pulse) * ui, ObservatoryPalette.alpha(0xFF45D483, .55f));
            kit.button("act", in, by, iw, button, can ? "Cash out " + BotUnlock.format(game.worth()) : "Pick a tile", 12.5f * ui, can ? 0xFF45D483 : DARK, can ? INK : WHITE, can, this::act);
        } else {
            boolean can = kit.bet() > 0;
            kit.button("act", in, by, iw, button, can ? "Start" : "Not enough points", 12.5f * ui, StarArt.GOLD, INK, can, this::act);
        }
    }

    private void line(float x, float y, float w, String name, String value, int color) {
        float size = 9 * kit.ui;
        kit.text.draw(name, x, y, size, SOFT);
        kit.bold.draw(value, x + w - kit.bold.measure(value, size).width(), y, size, color);
    }

    static String factor(double value) {
        return value < 100 ? String.format(Locale.ROOT, "%.2f", value) : BotUnlock.format((int) Math.min(Integer.MAX_VALUE, value));
    }

    private void slider(float x, float y, float w, int count, boolean enabled) {
        float ui = kit.ui, h = 12 * ui, cy = y + h / 2, knob = 6 * ui, room = w - knob * 2;
        slider = enabled ? new float[]{x, y - 3 * ui, w, h + 6 * ui} : new float[4];
        float at = x + knob + room * (count - 1) / (Mines.MOST_MINES - 1f), hover = kit.glow("slider", enabled && (sliding || kit.over(x, y, w, h)));
        try (var fade = kit.r.pushOpacity(enabled ? 1 : .45f)) {
            kit.r.sdf.roundedRect(x, cy - 2 * ui, w, 4 * ui, 2 * ui, 0x99000000);
            kit.r.sdf.roundedRect(x, cy - 2 * ui, at - x, 4 * ui, 2 * ui, 0xFFFF5A6C);
            kit.r.sdf.circle(at, cy, knob * (1 + .15f * hover), WHITE);
            kit.r.sdf.circle(at, cy, knob * .5f, 0xFFFF5A6C);
        }
    }

    boolean press(double mx, double my) {
        if (slider[2] <= 0 || mx < slider[0] || mx > slider[0] + slider[2] || my < slider[1] || my > slider[1] + slider[3]) return false;
        kit.commit();
        sliding = true;
        drag(mx);
        return true;
    }

    boolean drag(double mx) {
        if (!sliding || slider[2] <= 0) return false;
        float knob = 6 * kit.ui;
        setMines(1 + Math.round((float) (mx - slider[0] - knob) / (slider[2] - knob * 2) * (Mines.MOST_MINES - 1)));
        return true;
    }

    void release() {
        sliding = false;
    }

    private void grid() {
        float ui = kit.ui, gap = 6 * ui, size = (gridSize - gap * (Mines.SIDE - 1)) / Mines.SIDE;
        Mines game = game();
        boolean playing = running(), over = game.state() == Mines.State.LOST || game.state() == Mines.State.WON;
        float shake = game.state() == Mines.State.LOST && !kit.still ? (float) (Math.sin(sinceEnd * 70) * Math.exp(-sinceEnd * 7) * 6) * ui : 0;
        for (int i = 0; i < Mines.TILES; i++) {
            float x = gridX + shake + i % Mines.SIDE * (size + gap), y = gridY + i / Mines.SIDE * (size + gap);
            boolean open = game.state() != Mines.State.READY && game.opened(i);
            float reveal = 0;
            if (over && !open) {
                int from = game.hit() >= 0 ? game.hit() : 12;
                float away = (float) Math.hypot(i % 5 - from % 5, i / 5 - from / 5);
                reveal = kit.still ? 1 : Math.clamp((sinceEnd - .25f - away * .07f) / .22f, 0, 1);
            }
            if (open || reveal > 0) face(i, x, y, size, open, reveal);
            if (!open && reveal < 1) cover(i, x, y, size, playing, 1 - reveal);
        }
        if (over && sinceEnd < 99) result();
    }

    private void cover(int i, float x, float y, float size, boolean playing, float alpha) {
        float ui = kit.ui, hover = kit.glow("tile" + i, playing && kit.over(x, y, size, size));
        float wave = kit.still ? 0 : .5f + .5f * (float) Math.sin(kit.time * 1.6f - (i % 5 + i / 5) * .55f), lift = 2 * ui * hover;
        try (var fade = kit.r.pushOpacity(alpha * (playing ? 1 : .72f))) {
            if (hover > .01f) kit.r.sdf.shadow(x, y - lift, size, size, 9 * ui, 10 * ui, ObservatoryPalette.alpha(kit.accent, .8f * hover));
            kit.r.sdf.roundedRect(x, y + 2.5f * ui, size, size, 9 * ui, 0xFF120E28);
            int top = ObservatoryPalette.mix(ObservatoryPalette.mix(0xFF41386F, kit.accent, .10f + .08f * wave), WHITE, .16f * hover), low = ObservatoryPalette.mix(0xFF2A2350, kit.accent, .06f + .2f * hover);
            kit.r.sdf.gradientRoundedRect(x, y - lift, size, size, 9 * ui, top, low, low, top);
            kit.r.sdf.border(x, y - lift, size, size, 9 * ui, .9f * ui, ObservatoryPalette.mix(0x38FFFFFF, 0xCCFFFFFF, hover));
            StarArt.star(kit.r, x + size / 2, y - lift + size / 2, size * .13f, 0, ObservatoryPalette.alpha(WHITE, .10f + .22f * hover));
        }
        if (playing) kit.hot(x, y, size, size, () -> open(i, x + size / 2, y + size / 2));
    }

    private void face(int i, float x, float y, float size, boolean open, float reveal) {
        float ui = kit.ui, cx = x + size / 2, cy = y + size / 2;
        boolean mine = game().hit() == i || game().mineAt(i);
        float pop = open && !kit.still ? (float) Math.exp(-opened[i] * 9) : 0, alpha = open ? 1 : (mine ? .8f : .45f) * reveal;
        try (var fade = kit.r.pushOpacity(alpha)) {
            int tint = mine ? 0xFFFF3B4E : StarArt.GOLD;
            if (open) kit.r.sdf.shadow(x, y, size, size, 9 * ui, (5 + 12 * pop) * ui, ObservatoryPalette.alpha(tint, .35f + .5f * pop));
            kit.r.sdf.roundedRect(x, y, size, size, 9 * ui, ObservatoryPalette.mix(0xFF14102A, tint, open ? mine ? .38f : .16f : .08f));
            kit.r.sdf.border(x, y, size, size, 9 * ui, ui, ObservatoryPalette.alpha(tint, open ? .8f : .35f));
            float turn = kit.still ? 0 : (float) Math.sin(kit.time * 1.4f + i) * .12f;
            if (mine) {
                StarArt.fake(kit.r, cx, cy, 0, 1, 0, size * .22f * (1 + .7f * pop), 1, kit.still ? 0 : kit.time * .5f, i);
            } else {
                float radius = size * .33f * (1 + .55f * pop);
                kit.r.sdf.shadow(cx - radius * .3f, cy - radius * .3f, radius * .6f, radius * .6f, radius * .3f, radius * .7f, ObservatoryPalette.alpha(StarArt.GOLD, .6f));
                StarArt.star(kit.r, cx, cy, radius, turn + pop * 2, StarArt.GOLD);
                StarArt.star(kit.r, cx, cy, radius * .6f, turn + pop * 2, 0xFFFFF6DC);
            }
        }
    }

    private void result() {
        float ui = kit.ui, cx = gridX + gridSize / 2, cy = gridY + gridSize / 2;
        float in = kit.still ? 1 : FrameClock.smoothStep(Math.clamp((sinceEnd - .15f) / .25f, 0, 1));
        if (in <= 0) return;
        boolean won = game().state() == Mines.State.WON;
        String head = won ? "+" + BotUnlock.format(game().payout() - game().bet()) : "BOOM!";
        String small = won ? "x" + factor(Math.min(Mines.multiplier(game().mines(), game().found()), Table.MOST_WIN / (double) game().bet())) + ", paid out " + BotUnlock.format(game().payout())
                : "You lost " + BotUnlock.format(game().bet()) + (game().bet() == 1 ? " point" : " points");
        int color = won ? StarArt.GOLD : BAD;
        float size = 30 * ui, w = Math.max(kit.big.measure(head, size).width(), kit.text.measure(small, 10 * ui).width()) + 44 * ui, h = 66 * ui;
        float settle = kit.still ? 0 : (float) Math.exp(-Math.max(0, sinceEnd - .3f) * 8) * .08f;
        try (var fade = kit.r.pushOpacity(in)) {
            StarArt.scaled(kit.r, cx, cy, .7f + .3f * in + settle, () -> {
                kit.r.sdf.shadow(cx - w / 2, cy - h / 2, w, h, 14 * ui, 20 * ui, ObservatoryPalette.alpha(color, .5f));
                kit.r.sdf.roundedRect(cx - w / 2, cy - h / 2, w, h, 14 * ui, 0xF20F0C1E);
                kit.r.sdf.border(cx - w / 2, cy - h / 2, w, h, 14 * ui, 1.5f * ui, color);
                kit.big.centered(head, cx, cy - 23 * ui, size, won ? 0xFFFFE9B0 : 0xFFFF9AA3);
                kit.text.centered(small, cx, cy + 14 * ui, 10 * ui, SOFT);
            });
        }
    }
}
