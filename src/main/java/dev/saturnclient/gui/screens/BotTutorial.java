package dev.saturnclient.gui.screens;

import dev.saturnclient.renderer.FrameClock;
import dev.saturnclient.renderer.ObservatoryPalette;
import dev.saturnclient.renderer.Renderer2D;
import dev.saturnclient.renderer.SceneShaders;
import dev.saturnclient.renderer.StarArt;
import dev.saturnclient.renderer.TextRenderer;
import dev.saturnclient.systems.stars.BotUnlock;
import dev.saturnclient.systems.stars.StarAudio;
import dev.saturnclient.systems.stars.StarBank;
import dev.saturnclient.systems.stars.StarCatcherModule;
import dev.saturnclient.systems.stars.StarHud;
import dev.saturnclient.systems.stars.StarMixer;
import dev.saturnclient.systems.stars.StarMixer.Sound;
import dev.saturnclient.systems.stars.StarStreak;

/**
 * The short film that plays inside the menu when the Bots category is opened for the first time. It shows the shooting
 * star game and the order in which the bots unlock. Everything is drawn live, so it is sharp at any window size.
 */
public final class BotTutorial {
    private static final int WHITE = 0xFFFFFFFF;
    private static final int SOFT = 0xFFC9CCE6;
    private static final int BLUE = 0xFF7FE9FF;

    // The film runs on the beat of the game's music: one beat is 0.4 seconds.
    private static final float BEAT = 60f / StarMixer.BPM;
    private static final float CATCH = 2.6f, RUSH = 6.6f, MISS = 14.6f, SHOP = 17.4f, FIRST_LOCK = 18.6f, LOCK_STEP = .8f, END = 25f;
    private static final float[] CATCHES = {3.8f, 4.6f, 5.4f, 6.0f, 6.6f,
            7.4f, 7.8f, 8.2f, 8.6f, 9.0f, 9.4f, 9.6f, 9.8f, 10.2f, 10.4f, 10.6f, 11.0f, 11.2f, 11.4f, 11.8f,
            12.0f, 12.2f, 12.4f, 12.6f, 12.8f, 13.0f, 13.2f, 13.4f, 13.6f, 13.8f};
    /** Where each star is caught, as shares of the screen. */
    private static final float[][] SPOTS = spots();

    private static boolean playing;
    private static float time;
    private static float waited;
    private static int caught;
    private static int opened;
    private static boolean missed;
    private static boolean shopping;
    private static final StarStreak STREAK = new StarStreak();
    private static final float[] SKIP = new float[4];
    private static final float[] PLAY = new float[4];
    private static final float[] CLOSE = new float[4];
    private static boolean fromWorld;

    private BotTutorial() {
    }

    private static float[][] spots() {
        float[][] spots = new float[CATCHES.length][];
        float x = .62f, y = .42f;
        for (int i = 0; i < spots.length; i++) {
            if (i < 5) {
                x = .54f + .30f * StarArt.hash(i * 7 + 3);
                y = .28f + .26f * StarArt.hash(i * 11 + 5);
            } else {
                // Quick catches lie close together, or no hand could follow them.
                float reach = CATCHES[i] - CATCHES[i - 1] < .3f ? .15f : .26f;
                double angle = StarArt.hash(i * 5 + 1) * Math.PI * 2;
                x += (float) Math.cos(angle) * reach;
                y += (float) Math.sin(angle) * reach * .8f;
                if (x < .22f || x > .78f) x -= 2 * (float) Math.cos(angle) * reach;
                if (y < .40f || y > .70f) y -= 2 * (float) Math.sin(angle) * reach * .8f;
                x = Math.clamp(x, .20f, .80f);
                y = Math.clamp(y, .38f, .72f);
            }
            spots[i] = new float[]{x, y};
        }
        return spots;
    }

    public static boolean playing() {
        return playing;
    }

    public static void start() {
        playing = true;
        time = waited = 0;
        caught = opened = 0;
        missed = shopping = false;
        STREAK.reset();
        fromWorld = net.minecraft.client.Minecraft.getInstance().level != null;
        StarAudio.open();
    }

    /** Ends the film; it will not come back by itself. */
    public static void stop() {
        if (!playing) return;
        playing = false;
        StarBank.markTutorialSeen();
        StarAudio.fadeOut();
        StarAudio.close();
    }

    public static void click(float mx, float my) {
        if (time < END) {
            if (inside(SKIP, mx, my)) time = END;
            if (time >= END) {
                StarAudio.fadeOut();
                finishStory();
            }
            return;
        }
        if (inside(PLAY, mx, my) && !fromWorld) {
            stop();
            StarCatcherModule.openTitleScreen();
        } else if (inside(CLOSE, mx, my)) {
            stop();
        }
    }

    private static void finishStory() {
        caught = CATCHES.length;
        opened = BotUnlock.values().length;
        missed = shopping = true;
    }

    private static boolean inside(float[] box, float mx, float my) {
        return mx >= box[0] && mx <= box[0] + box[2] && my >= box[1] && my <= box[1] + box[3];
    }

    // ------------------------------------------------------------------ film

    public static void draw(Renderer2D r, float width, float height, int accent, float mx, float my, float delta, boolean still) {
        StarAudio.volume(StarCatcherModule.shared().volume());
        // The sounds are read in the background; the first beat waits for them, but never long.
        waited += delta;
        if (StarAudio.ready() || waited > 2) time += Math.min(delta, .1f);
        events();
        float ui = Math.max(.6f, Math.min(Math.min(width / 700f, height / 400f), 2.2f));
        float in = FrameClock.smoothStep(Math.clamp(waited / .45f, 0, 1));
        try (var fade = r.pushOpacity(in)) {
            sky(r, width, height, accent, still);
            if (time < CATCH + .3f) title(r, width, height, ui, accent, still);
            if (time > CATCH - .2f && time < MISS + 2.8f) game(r, width, height, ui, still);
            if (time > SHOP - .3f) shop(r, width, height, ui, still);
            captions(r, width, height, ui);
            controls(r, width, height, ui, accent, mx, my);
        }
    }

    /** Sounds and counters, each exactly once when the film passes them. */
    private static void events() {
        while (caught < CATCHES.length && time >= CATCHES[caught]) {
            int tier = STREAK.tier();
            STREAK.hit(false);
            caught++;
            StarAudio.caught(STREAK.count(), STREAK.heat());
            if (caught == StarStreak.RUSH) StarAudio.play(Sound.DROP, 1, .9f);
            else if (STREAK.tier() > tier) StarAudio.play(Sound.TIER, 1 + .06 * STREAK.tier(), .7f);
            if (STREAK.rushing()) StarAudio.music(STREAK.intensity());
        }
        if (!missed && time >= MISS) {
            missed = true;
            StarAudio.lose(.95f);
        }
        if (!shopping && time >= SHOP + .4f) {
            shopping = true;
            StarAudio.music(2);
        }
        while (opened < BotUnlock.values().length && time >= FIRST_LOCK + opened * LOCK_STEP) {
            boolean last = ++opened == BotUnlock.values().length;
            StarAudio.play(Sound.LOCKED, 1.25, .9f);
            StarAudio.play(last ? Sound.UNLOCK : Sound.TIER, last ? 1 : 1 + .09 * opened, last ? .95f : .7f);
            StarAudio.play(Sound.PUNCH, 1, .5f);
            StarAudio.music(2 + opened / 3);
            if (last) StarAudio.fadeOut();
        }
    }

    private static float appear(float at, float length) {
        return FrameClock.smoothStep(Math.clamp((time - at) / length, 0, 1));
    }

    /** 1 between two moments, with soft ends. */
    private static float between(float from, float to) {
        return appear(from, .3f) * (1 - appear(to - .3f, .3f));
    }

    private static void sky(Renderer2D r, float width, float height, int accent, boolean still) {
        r.gradient(0, 0, width, height, 0xFF050414, 0xFF0D0A26, 0xFF150E38, 0xFF08061C, false);
        float t = still ? 0 : time, size = Math.min(width, height);
        r.sdf.shadow(width * .72f, height * .30f, size * .12f, size * .12f, size * .06f, size * .26f, ObservatoryPalette.alpha(accent, .20f));
        r.sdf.shadow(width * .12f, height * .80f, size * .10f, size * .10f, size * .05f, size * .24f, 0x268B45F0);
        for (int i = 0; i < 90; i++) {
            float x = (StarArt.hash(i * 3 + 1) * 1.06f - t * .003f * (1 + i % 3)) % 1.06f;
            if (x < 0) x += 1.06f;
            float glow = .35f + .45f * StarArt.hash(i + 700) + .2f * (float) Math.sin(t * (1 + i % 4) + i);
            r.sdf.circle(x * width, StarArt.hash(i * 7 + 2) * height, size * (.0010f + .0016f * StarArt.hash(i + 300)), ObservatoryPalette.alpha(WHITE, glow));
        }
        float home = 1 - appear(CATCH - .5f, .9f), shop = appear(SHOP - .3f, .8f);
        float radius = size * (.085f + .075f * home) * (1 - .3f * shop);
        SceneShaders.openPlanet(r, width * (.5f + .36f * (1 - home)), height * (.30f - .12f * (1 - home)), radius, -14, 0xFFF4F0FF, 0xFF3A3358,
                ObservatoryPalette.mix(accent, WHITE, .3f), t);
    }

    private static void title(Renderer2D r, float width, float height, float ui, int accent, boolean still) {
        float shown = appear(.25f, .4f) * (1 - appear(CATCH - .3f, .4f)), rise = still ? 0 : (1 - appear(.25f, .6f)) * 16 * ui;
        TextRenderer big = r.text.withFont(TextRenderer.Font.HITMARKER);
        try (var fade = r.pushOpacity(shown)) {
            big.centered("STAR CATCHER", width / 2, height * .54f + rise, 46 * ui, WHITE);
            r.text.withFont(TextRenderer.Font.INTER_SEMIBOLD).centered("Your bots are locked. Shooting stars open them.", width / 2, height * .54f + 58 * ui + rise, 13 * ui, SOFT);
            BotUnlock[] all = BotUnlock.values();
            for (int i = 0; i < all.length; i++) {
                float drop = appear(.6f + i * .09f, .3f);
                StarArt.padlock(r, width / 2 + (i - (all.length - 1) / 2f) * 34 * ui, height * .54f + (98 - 14 * (1 - drop)) * ui, 24 * ui, 0, StarArt.GOLD, drop);
            }
        }
    }

    /** Position of the hand: it glides from one catch to the next. */
    private static float[] hand(float width, float height) {
        float[] from = {.50f, .62f}, to = SPOTS[0];
        float start = CATCH, end = CATCHES[0];
        for (int i = 0; i < CATCHES.length && time >= CATCHES[i]; i++) {
            from = SPOTS[i];
            start = CATCHES[i];
            to = i + 1 < CATCHES.length ? SPOTS[i + 1] : new float[]{.44f, .56f};
            end = i + 1 < CATCHES.length ? CATCHES[i + 1] : MISS;
        }
        float t = FrameClock.smoothStep(Math.clamp((time - start) / Math.max(.05f, (end - start) * .82f), 0, 1));
        return new float[]{(from[0] + (to[0] - from[0]) * t) * width, (from[1] + (to[1] - from[1]) * t) * height};
    }

    private static void game(Renderer2D r, float width, float height, float ui, boolean still) {
        float shown = between(CATCH - .1f, MISS + 2.8f), rush = appear(RUSH, .35f), over = appear(MISS, .12f);
        int heat = StarHud.heat(STREAK.tier());
        float beat = still || time < RUSH || missed ? 0 : (float) Math.exp(-((time - RUSH) / BEAT % 1) * 4);
        try (var fade = r.pushOpacity(shown)) {
            menuGhost(r, width, height, ui, 1 - rush);
            if (over == 0) StarArt.edgeGlow(r, width, height, 80 * ui, heat, rush * (.2f + .04f * STREAK.tier() + .18f * beat));
            for (int i = 0; i < CATCHES.length; i++) {
                float age = time - CATCHES[i], early = i < 5 ? 1.0f : .7f;
                double angle = Math.toRadians(14 + 26 * StarArt.hash(i * 19 + 4));
                float dx = (float) Math.cos(angle) * (StarArt.hash(i * 23 + 2) < .6f ? -1 : 1), dy = (float) Math.sin(angle);
                float x = SPOTS[i][0] * width, y = SPOTS[i][1] * height, speed = (i < 5 ? 270 : 430) * ui;
                int color = i < 5 ? BLUE : StarHud.heat(StarStreak.tier(i));
                if (age < 0 && age > -early) {
                    StarArt.meteor(r, x + dx * speed * age, y + dy * speed * age, dx, dy, 120 * ui, 5.4f * ui, color,
                            Math.min(1, (age + early) * 6), age + early, i, still ? 0 : 6);
                } else if (age >= 0 && age < .8f) {
                    burst(r, x, y, ui, age, i, color, still);
                }
            }
            if (time < RUSH) {
                for (int i = 0; i < StarStreak.RUSH; i++) {
                    float pop = i < caught ? 1 + .7f * Math.max(0, 1 - (time - CATCHES[i]) * 5) : 1;
                    StarArt.star(r, width / 2 + (i - 2) * 24 * ui, 34 * ui, (i < caught ? 10 : 6) * ui * pop, 0, i < caught ? StarArt.GOLD : 0x66FFFFFF);
                }
            } else {
                float pop = Math.max(0, 1 - (time - CATCHES[Math.max(0, caught - 1)]) * 5);
                StarHud.streak(r, width / 2, 14 * ui, ui, STREAK, still ? 0 : pop, beat, rush * (1 - over));
            }
            float[] hand = hand(width, height);
            if (over > 0) lost(r, width, height, ui, hand, still);
            float press = 0;
            for (float at : CATCHES) press = Math.max(press, 1 - Math.abs(time - at) * 9);
            press = Math.max(press, 1 - Math.abs(time - MISS) * 9);
            cursor(r, hand[0], hand[1], 15 * ui * (1 - .18f * Math.max(0, press)), 1);
        }
    }

    /** The title screen's buttons as quiet outlines, so it is clear where the game is played. */
    private static void menuGhost(Renderer2D r, float width, float height, float ui, float alpha) {
        if (alpha <= .01f) return;
        TextRenderer big = r.text.withFont(TextRenderer.Font.HITMARKER);
        String[] names = {"SINGLEPLAYER", "MULTIPLAYER", "LAST PLAYED", "REALMS"};
        float x = width * .06f, y = height * .34f;
        big.draw("SATURN CLIENT", x, y - 46 * ui, 24 * ui, ObservatoryPalette.alpha(WHITE, .85f * alpha));
        for (int i = 0; i < names.length; i++) {
            if (i == 0) r.gradient(x, y - 3 * ui, 170 * ui, 22 * ui, ObservatoryPalette.alpha(BLUE, .35f * alpha), ObservatoryPalette.alpha(BLUE, .35f * alpha), BLUE & 0xFFFFFF, BLUE & 0xFFFFFF, false);
            big.draw(names[i], x + 10 * ui, y + i * 28 * ui, 13 * ui, ObservatoryPalette.alpha(i == 0 ? WHITE : SOFT, .8f * alpha));
        }
    }

    private static void burst(Renderer2D r, float x, float y, float ui, float age, int index, int color, boolean still) {
        float t = age / .8f, out = 1 - (1 - t) * (1 - t), fade = 1 - t;
        float ring = (8 + 46 * out) * ui;
        r.sdf.border(x - ring, y - ring, ring * 2, ring * 2, ring, 3 * ui * fade + .3f, ObservatoryPalette.alpha(color, .8f * fade));
        for (int i = 0; i < (still ? 0 : 12); i++) {
            double angle = i * Math.PI / 6 + StarArt.hash(index + i) * .6;
            float reach = (14 + 58 * StarArt.hash(index * 3 + i)) * ui * out;
            StarArt.star(r, x + (float) Math.cos(angle) * reach, y + (float) Math.sin(angle) * reach + 30 * ui * t * t, 5 * ui * fade, t * 4 + i,
                    ObservatoryPalette.alpha(i % 3 == 0 ? WHITE : color, fade));
        }
        StarStreak worth = new StarStreak();
        int points = 0;
        for (int i = 0; i <= index; i++) points = worth.hit(false);
        r.text.withFont(TextRenderer.Font.HITMARKER).centered("+" + points, x, y - (20 + 24 * out) * ui, 15 * ui,
                ObservatoryPalette.alpha(ObservatoryPalette.mix(color, WHITE, .4f), Math.min(1, fade * 2.5f)));
    }

    private static void lost(Renderer2D r, float width, float height, float ui, float[] hand, boolean still) {
        float age = time - MISS, flash = Math.max(0, 1 - age / .45f);
        if (!still) r.fill(0, 0, width, height, ObservatoryPalette.alpha(StarArt.FAKE, .3f * flash * flash), false);
        StarArt.edgeGlow(r, width, height, 100 * ui, StarArt.FAKE, .4f * Math.max(.35f, flash));
        float k = 9 * ui;
        r.sdf.roundLine(hand[0] - k, hand[1] - k, hand[0] + k, hand[1] + k, 3.4f * ui, StarArt.FAKE);
        r.sdf.roundLine(hand[0] + k, hand[1] - k, hand[0] - k, hand[1] + k, 3.4f * ui, StarArt.FAKE);
        TextRenderer big = r.text.withFont(TextRenderer.Font.HITMARKER);
        float shake = still ? 0 : (float) Math.sin(age * 70) * 7 * ui * flash, in = appear(MISS + .1f, .25f);
        big.centered("STREAK OVER", width / 2 + shake, height * .24f, 40 * ui, ObservatoryPalette.alpha(0xFFFF8A94, in));
        big.centered("+" + BotUnlock.format(STREAK.points()) + " POINTS", width / 2, height * .24f + 48 * ui, 22 * ui, ObservatoryPalette.alpha(StarArt.GOLD, in));
    }

    private static void cursor(Renderer2D r, float x, float y, float size, float alpha) {
        // Arrow as three thick lines and a filled core.
        int edge = ObservatoryPalette.alpha(0xFF0B0A1C, alpha), fill = ObservatoryPalette.alpha(WHITE, alpha);
        float[][] line = {{0, 0, 0, 1.15f}, {0, 0, .82f, .82f}, {0, 1.15f, .30f, .84f}, {.30f, .84f, .82f, .82f}, {.12f, .30f, .20f, .80f}, {.2f, .4f, .52f, .72f}, {.30f, .80f, .50f, 1.28f}};
        for (int pass = 0; pass < 2; pass++) {
            for (float[] l : line) {
                r.sdf.roundLine(x + l[0] * size, y + l[1] * size, x + l[2] * size, y + l[3] * size, size * (pass == 0 ? .34f : .17f), pass == 0 ? edge : fill);
            }
        }
    }

    /** Seven cards with padlocks that open in order while the points climb. */
    private static void shop(Renderer2D r, float width, float height, float ui, boolean still) {
        BotUnlock[] all = BotUnlock.values();
        float shown = appear(SHOP, .4f);
        TextRenderer big = r.text.withFont(TextRenderer.Font.HITMARKER), bold = r.text.withFont(TextRenderer.Font.INTER_SEMIBOLD);
        try (var fade = r.pushOpacity(shown)) {
            float story = (time - FIRST_LOCK) / LOCK_STEP + 1;
            int points = story <= 0 ? 0 : story >= all.length ? all[all.length - 1].points
                    : (int) ((story < 1 ? 0 : all[(int) story - 1].points) + ((all[(int) story].points - (story < 1 ? 0 : all[(int) story - 1].points)) * (story % 1)));
            boolean end = time >= END - .4f;
            float cardW = 128 * ui, cardH = 92 * ui, gap = 10 * ui, top = height * .5f - cardH - gap / 2;
            big.centered(end ? "YOUR POINTS: " + BotUnlock.format(StarBank.points()) : BotUnlock.format(points) + " POINTS", width / 2, top - 44 * ui, 28 * ui,
                    end ? WHITE : StarArt.GOLD);
            for (int i = 0; i < all.length; i++) {
                int row = i < 4 ? 0 : 1, columns = row == 0 ? 4 : 3, column = row == 0 ? i : i - 4;
                float enter = appear(SHOP + .1f + i * .06f, .35f);
                float x = width / 2 + (column - columns / 2f) * (cardW + gap) + gap / 2, y = top + row * (cardH + gap) + (still ? 0 : (1 - enter) * 20 * ui);
                float age = time - FIRST_LOCK - i * LOCK_STEP;
                // At the end the cards show what this player has really unlocked.
                boolean free = end ? all[i].unlocked() : age >= 0;
                float open = end ? free ? 1 : 0 : still ? age >= 0 ? 1 : 0 : Math.clamp(age / .32f, 0, 1);
                float pop = still || end || age < 0 ? 0 : Math.max(0, 1 - age * 3);
                float cx = x + cardW / 2, cy = y + cardH / 2;
                BotUnlock bot = all[i];
                int index = i;
                try (var cardFade = r.pushOpacity(enter)) {
                    StarArt.scaled(r, cx, cy, 1 + .08f * pop, () -> {
                        int metal = free ? StarArt.GOLD : 0xFF9AA0BD;
                        r.sdf.shadow(x, y + 3 * ui, cardW, cardH, 11 * ui, (9 + 14 * pop) * ui, free ? ObservatoryPalette.alpha(StarArt.GOLD, .25f + .6f * pop) : 0x66000000);
                        r.sdf.gradientRoundedRect(x, y, cardW, cardH, 11 * ui, free ? 0xFF3A2F2A : 0xFF1C1A33, free ? 0xFF1D1722 : 0xFF100E22, 0xFF0F0C1E, free ? 0xFF2A2126 : 0xFF17152B);
                        r.sdf.border(x, y, cardW, cardH, 11 * ui, 1.2f * ui, ObservatoryPalette.alpha(metal, free ? .95f : .45f));
                        StarArt.padlock(r, cx, y + 30 * ui, 34 * ui, open, metal, 1);
                        bold.centered(bot.title, cx, y + 53 * ui, 11.5f * ui, free ? WHITE : 0xFFD0D3E6);
                        r.text.centered(BotUnlock.format(bot.points) + " points", cx, y + 69 * ui, 9 * ui, free ? 0xFFFFE0A0 : 0xFF9DA2C0);
                        bold.draw(String.valueOf(index + 1), x + 9 * ui, y + 7 * ui, 9 * ui, 0x99FFFFFF);
                    });
                    if (pop > 0) {
                        for (int k = 0; k < 14; k++) {
                            double angle = k * Math.PI / 7;
                            float reach = (20 + 60 * (1 - pop * pop)) * ui;
                            StarArt.star(r, cx + (float) Math.cos(angle) * reach, y + 30 * ui + (float) Math.sin(angle) * reach, 5 * ui * pop, k, ObservatoryPalette.alpha(StarArt.GOLD, pop));
                        }
                    }
                }
            }
        }
    }

    private static void captions(Renderer2D r, float width, float height, float ui) {
        caption(r, width, height, ui, CATCH + .1f, RUSH, "1", "On the title screen, click the shooting stars");
        caption(r, width, height, ui, RUSH + .1f, 10.6f, "2", "Five in a row starts a star rush: no more waiting");
        caption(r, width, height, ui, 10.6f, MISS, "3", "Longer streaks multiply your points, up to x10");
        caption(r, width, height, ui, MISS + .1f, SHOP, "4", "One wrong click ends the streak. You keep the points");
        caption(r, width, height, ui, SHOP + .1f, END, "5", "Points unlock the bots, always in this order");
    }

    private static void caption(Renderer2D r, float width, float height, float ui, float from, float to, String number, String text) {
        float shown = between(from, to);
        if (shown <= .01f) return;
        TextRenderer bold = r.text.withFont(TextRenderer.Font.INTER_SEMIBOLD);
        float size = 14 * ui, h = 30 * ui, w = bold.measure(text, size).width() + 54 * ui, x = (width - w) / 2, y = height - 62 * ui;
        try (var fade = r.pushOpacity(shown)) {
            r.sdf.roundedRect(x, y, w, h, h / 2, 0xD90B0A1C);
            r.sdf.border(x, y, w, h, h / 2, .8f * ui, 0x40FFFFFF);
            r.sdf.circle(x + h / 2, y + h / 2, 10 * ui, StarArt.GOLD);
            bold.centeredInBox(number, x + h / 2 - 10 * ui, y, 20 * ui, h, 12 * ui, 0xFF17131F);
            bold.draw(text, x + 35 * ui, bold.topInBox(y, h, size), size, WHITE);
        }
    }

    private static void controls(Renderer2D r, float width, float height, float ui, int accent, float mx, float my) {
        if (time < END) {
            r.fill(0, height - 3 * ui, width, 3 * ui, 0x33FFFFFF, false);
            r.fill(0, height - 3 * ui, width * time / END, 3 * ui, StarArt.GOLD, false);
            button(r, SKIP, width - 78 * ui, 14 * ui, 64 * ui, 24 * ui, ui, "Skip", 0xFF0B0A1C, WHITE, mx, my, 1);
            return;
        }
        float shown = appear(END, .4f), y = height - 72 * ui;
        if (fromWorld) {
            r.text.centered("Star Catcher runs on the title screen. Leave this world to play.", width / 2, y - 18 * ui, 10.5f * ui, ObservatoryPalette.alpha(SOFT, shown));
            button(r, CLOSE, width / 2 - 80 * ui, y, 160 * ui, 34 * ui, ui, "Got it", StarArt.GOLD, 0xFF17131F, mx, my, shown);
            return;
        }
        button(r, PLAY, width / 2 - 166 * ui, y, 160 * ui, 34 * ui, ui, "Play now", StarArt.GOLD, 0xFF17131F, mx, my, shown);
        button(r, CLOSE, width / 2 + 6 * ui, y, 160 * ui, 34 * ui, ui, "Back to the bots", 0xFF1B1931, WHITE, mx, my, shown);
    }

    private static void button(Renderer2D r, float[] box, float x, float y, float w, float h, float ui, String text, int fill, int ink,
                               float mx, float my, float alpha) {
        box[0] = x;
        box[1] = y;
        box[2] = w;
        box[3] = h;
        boolean hot = inside(box, mx, my);
        try (var fade = r.pushOpacity(alpha)) {
            if (hot) r.sdf.shadow(x, y, w, h, h / 2, 10 * ui, ObservatoryPalette.alpha(fill, .8f));
            r.sdf.roundedRect(x, y, w, h, h / 2, hot ? ObservatoryPalette.mix(fill, WHITE, .22f) : fill);
            r.sdf.border(x, y, w, h, h / 2, .9f * ui, hot ? 0xCCFFFFFF : 0x59FFFFFF);
            r.text.withFont(TextRenderer.Font.INTER_SEMIBOLD).centeredInBox(text, x, y, w, h, Math.min(12.5f * ui, h * .46f), ink);
        }
    }

    // ------------------------------------------------------------------ bot list

    /** Padlock and progress on the row of a locked bot; the row's plate and name are already drawn. */
    static void drawLock(Renderer2D r, BotUnlock unlock, float x, float y, float w, float h, float s, float hover, float shake, int accent) {
        int points = StarBank.points();
        String text = BotUnlock.format(points) + " / " + BotUnlock.format(unlock.points) + " points";
        float size = 9.5f * s, textWidth = r.text.measure(text, size).width(), barX = x + 14 * s, rowY = y + 37 * s;
        r.text.draw(text, barX, r.text.topInBox(rowY - 7 * s, 14 * s, size), size, ObservatoryPalette.mix(0xFFB4B6C4, 0xFFECEDF4, hover));
        float left = barX + textWidth + 10 * s, right = x + w - 62 * s;
        if (right - left > 30 * s) StarArt.bar(r, left, rowY - 2.5f * s, right - left, 5 * s, points / (float) unlock.points, accent, 1);
        float cx = x + w - 30 * s + shake;
        r.sdf.circle(cx, y + h / 2, 17 * s, ObservatoryPalette.mix(0x59000000, 0x8C000000, hover));
        StarArt.padlock(r, cx, y + h / 2, 23 * s, 0, unlock == BotUnlock.next() ? StarArt.GOLD : 0xFF9AA0BD, 1);
    }
}
