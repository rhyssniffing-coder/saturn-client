package dev.saturnclient.gui.screens;

import dev.saturnclient.audio.SaturnSounds;
import dev.saturnclient.audio.UiSounds;
import dev.saturnclient.renderer.FrameClock;
import dev.saturnclient.renderer.ObservatoryPalette;
import dev.saturnclient.renderer.Renderer2D;
import dev.saturnclient.renderer.StarArt;
import dev.saturnclient.renderer.TextRenderer;
import dev.saturnclient.systems.gamble.Table;
import dev.saturnclient.systems.stars.BotUnlock;
import dev.saturnclient.systems.stars.StarAudio;
import dev.saturnclient.systems.stars.StarMixer.Sound;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** What the pages of the Gamble menu share: one frame's drawing tools, buttons, the bet and flying stars. */
final class GambleKit {
    static final int WHITE = 0xFFFFFFFF, SOFT = 0xFFB9BDD6, INK = 0xFF17131F, DARK = 0xFF1B1931, GOOD = 0xFF7CF0A8, BAD = 0xFFFF6B7A;

    private record Hot(float x, float y, float w, float h, Runnable action) {
        boolean inside(double mx, double my) {
            return mx >= x && mx <= x + w && my >= y && my <= y + h;
        }
    }

    private static final class Spark {
        float x, y, age, size;
        int count, seed;
        boolean lost;
    }

    /** Kept while Minecraft runs, so the next visit starts with the same bet. */
    private static int bet = 50;

    private final List<Hot> hots = new ArrayList<>();
    private final List<Hot> shown = new ArrayList<>();
    private final Map<String, Float> glow = new HashMap<>();
    private final List<Spark> sparks = new ArrayList<>();
    final Deque<BotUnlock> unlocks = new ArrayDeque<>();

    Renderer2D r;
    TextRenderer text, bold, big;
    float width, height, ui, mx, my, delta, time;
    boolean still;
    int accent;
    /** Points that are already in the bank but not yet revealed on the table. */
    int held;
    /** What is being typed into the bet field, or null. */
    private String typing;
    private float[] field = new float[4];

    void begin(Renderer2D r, float width, float height, float ui, float mx, float my, float delta, boolean still, int accent) {
        this.r = r;
        this.width = width;
        this.height = height;
        this.ui = ui;
        this.mx = mx;
        this.my = my;
        this.delta = delta;
        this.still = still;
        this.accent = accent;
        time += delta;
        text = r.text;
        bold = r.text.withFont(TextRenderer.Font.INTER_SEMIBOLD);
        big = r.text.withFont(TextRenderer.Font.HITMARKER);
        hots.clear();
        field = new float[4];
    }

    private float lastX = -1, lastY = -1;
    private String reached = "";

    void end() {
        shown.clear();
        shown.addAll(hots);
        // A quiet tick when the mouse, not the page, moves onto something that can be clicked.
        String now = "";
        for (Hot hot : shown) if (hot.inside(mx, my)) now = hot.x + "," + hot.y;
        if ((mx != lastX || my != lastY) && !now.isEmpty() && !now.equals(reached)) UiSounds.play(SaturnSounds.HOVER);
        lastX = mx;
        lastY = my;
        reached = now;
        UiFx.draw(r, height);
    }

    /** Runs the button under the cursor. Goes by the last drawn frame, which is what the player saw. */
    boolean click(double x, double y) {
        boolean onField = field[2] > 0 && x >= field[0] && x <= field[0] + field[2] && y >= field[1] && y <= field[1] + field[3];
        if (!onField) commit();
        for (int i = shown.size() - 1; i >= 0; i--) {
            if (!shown.get(i).inside(x, y)) continue;
            UiFx.tap(x, y);
            shown.get(i).action.run();
            return true;
        }
        return false;
    }

    boolean over(float x, float y, float w, float h) {
        return mx >= x && mx <= x + w && my >= y && my <= y + h;
    }

    void hot(float x, float y, float w, float h, Runnable action) {
        hots.add(new Hot(x, y, w, h, action));
    }

    /** 0..1, follows {@code on} smoothly. */
    float glow(String id, boolean on) {
        float now = glow.getOrDefault(id, 0f), next = still ? on ? 1 : 0 : FrameClock.approach(now, on ? 1 : 0, 16, delta);
        glow.put(id, next);
        return next;
    }

    void button(String id, float x, float y, float w, float h, String label, float size, int fill, int ink, boolean enabled, Runnable action) {
        boolean on = enabled && over(x, y, w, h);
        float hover = glow(id, on), radius = Math.min(h / 2, 9 * ui);
        // Buttons rise a little to meet the mouse.
        float lift = hover * 1.4f * ui;
        if (enabled) hot(x, y, w, h, action);
        y -= lift;
        try (var fade = r.pushOpacity(enabled ? 1 : .38f)) {
            if (hover > .01f) r.sdf.shadow(x, y, w, h, radius, 9 * ui, ObservatoryPalette.alpha(fill, .75f * hover));
            int light = ObservatoryPalette.mix(fill, WHITE, .12f + .16f * hover);
            r.sdf.gradientRoundedRect(x, y, w, h, radius, light, fill, fill, light);
            r.sdf.border(x, y, w, h, radius, .9f * ui, ObservatoryPalette.mix(0x4DFFFFFF, 0xD9FFFFFF, hover));
            bold.centeredInBox(label, x, y, w, h, size, ink);
        }
    }

    void panel(float x, float y, float w, float h) {
        r.sdf.shadow(x, y + 3 * ui, w, h, 12 * ui, 12 * ui, 0x66000000);
        r.sdf.roundedRect(x, y, w, h, 12 * ui, 0xD9100E22);
        r.sdf.border(x, y, w, h, 12 * ui, .9f * ui, 0x38FFFFFF);
    }

    // ------------------------------------------------------------------ bet

    /** The bet that would be placed now, 0 when the player cannot afford any. */
    int bet() {
        int most = Table.mostBet();
        return most == 0 ? 0 : Math.clamp(bet, Table.LEAST_BET, most);
    }

    private void setBet(long value, boolean loud) {
        int most = Table.mostBet(), next = (int) Math.clamp(value, Table.LEAST_BET, Math.max(Table.LEAST_BET, most));
        if (loud) StarAudio.play(Sound.CHIP, next > bet() ? 1.08 : next < bet() ? .92 : 1, .5f);
        bet = next;
        typing = null;
    }

    /** The number field, {@code h} high. */
    void betField(float x, float y, float w, float h, boolean enabled) {
        if (enabled) {
            field = new float[]{x, y, w, h};
            hot(x, y, w, h, () -> {
                if (typing == null) typing = "";
            });
        } else {
            commit();
        }
        float focus = glow("bet", typing != null || enabled && over(x, y, w, h));
        try (var fade = r.pushOpacity(enabled ? 1 : .55f)) {
            r.sdf.roundedRect(x, y, w, h, 8 * ui, 0x8C000000);
            r.sdf.border(x, y, w, h, 8 * ui, ui, ObservatoryPalette.mix(0x40FFFFFF, StarArt.GOLD, focus));
            StarArt.star(r, x + 14 * ui, y + h / 2, 7 * ui, 0, StarArt.GOLD);
            boolean caret = typing != null && (int) (time * 2) % 2 == 0;
            String value = typing == null ? BotUnlock.format(bet()) : typing + (caret ? "|" : "");
            float size = 14 * ui;
            big.draw(value, x + 27 * ui, big.topInBox(y, h, size), size, WHITE);
            if (typing != null && typing.isEmpty()) text.draw("Type a bet", x + 34 * ui, text.topInBox(y, h, 9 * ui), 9 * ui, 0x99FFFFFF);
        }
    }

    /** Half, double and highest bet in one row. */
    void betButtons(float x, float y, float w, float h, float gap, boolean enabled) {
        float bw = (w - gap * 2) / 3;
        boolean can = enabled && Table.mostBet() > 0;
        button("half", x, y, bw, h, "Half", 9.5f * ui, DARK, WHITE, can, () -> setBet(bet() / 2, true));
        button("twice", x + bw + gap, y, bw, h, "Double", 9.5f * ui, DARK, WHITE, can, () -> setBet(bet() * 2L, true));
        button("most", x + (bw + gap) * 2, y, bw, h, "Max", 9.5f * ui, DARK, WHITE, can, () -> setBet(Table.mostBet(), true));
    }

    boolean scroll(double x, double y, double amount) {
        if (field[2] <= 0 || x < field[0] || x > field[0] + field[2] || y < field[1] || y > field[1] + field[3] || bet() == 0) return false;
        int step = bet() < 100 ? 10 : bet() < 1000 ? 50 : bet() < 10_000 ? 500 : 5000;
        setBet(bet() + (long) Math.signum(amount) * step, true);
        return true;
    }

    boolean typed(int character) {
        if (typing == null) return false;
        if (character >= '0' && character <= '9' && typing.length() < 7 && !(typing.isEmpty() && character == '0')) typing += (char) character;
        return true;
    }

    boolean typing() {
        return typing != null;
    }

    void backspace() {
        if (typing != null && !typing.isEmpty()) typing = typing.substring(0, typing.length() - 1);
    }

    void commit() {
        if (typing == null) return;
        if (typing.isEmpty()) typing = null;
        else setBet(Long.parseLong(typing), true);
    }

    static void refuse() {
        UiSounds.play(SaturnSounds.REJECT);
    }

    // ------------------------------------------------------------------ effects

    void burst(float x, float y, int count, float size, boolean lost) {
        if (still) return;
        Spark spark = new Spark();
        spark.x = x;
        spark.y = y;
        spark.count = count;
        spark.size = size;
        spark.lost = lost;
        spark.seed = (int) (time * 1000);
        sparks.add(spark);
    }

    void drawBursts() {
        for (Spark spark : sparks) {
            spark.age += delta;
            float t = spark.age / (spark.lost ? .9f : 1.3f);
            if (t >= 1) continue;
            float out = 1 - (1 - t) * (1 - t);
            for (int i = 0; i < spark.count; i++) {
                double angle = i * Math.PI * 2 / spark.count + StarArt.hash(spark.seed + i) * .8;
                float reach = (25 + 105 * StarArt.hash(spark.seed + i * 3)) * spark.size * out * ui;
                float x = spark.x + (float) Math.cos(angle) * reach, y = spark.y + (float) Math.sin(angle) * reach + 55 * spark.size * ui * t * t;
                if (spark.lost) {
                    r.sdf.circle(x, y, 2.6f * ui * (1 - t), ObservatoryPalette.alpha(i % 3 == 0 ? 0xFFFFB03B : 0xFFFF4458, 1 - t));
                } else {
                    StarArt.star(r, x, y, (3.5f + 4 * StarArt.hash(spark.seed + i * 5)) * ui * (1 - t), t * 5 + i,
                            ObservatoryPalette.alpha(i % 4 == 0 ? WHITE : i % 4 == 1 ? 0xFF7FE9FF : StarArt.GOLD, 1 - t));
                }
            }
        }
        sparks.removeIf(spark -> spark.age > 1.3f);
    }
}
