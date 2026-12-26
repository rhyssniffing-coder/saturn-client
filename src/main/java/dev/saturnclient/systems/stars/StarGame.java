package dev.saturnclient.systems.stars;

import dev.saturnclient.audio.SaturnSounds;
import dev.saturnclient.audio.UiSounds;
import dev.saturnclient.gui.screens.LeaderboardScreen;
import dev.saturnclient.renderer.FrameClock;
import dev.saturnclient.renderer.ObservatoryPalette;
import dev.saturnclient.renderer.Renderer2D;
import dev.saturnclient.renderer.StarArt;
import dev.saturnclient.renderer.TextRenderer;
import dev.saturnclient.systems.stars.StarMixer.Sound;

import net.minecraft.client.Minecraft;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Random;

/**
 * The shooting star game on the title screen. Every shooting star can be clicked for points. After five in a row the
 * rush starts: the buttons make room, the music comes in and stars keep coming until one click hits anything else.
 */
public final class StarGame {
    private static final int WHITE = 0xFFFFFFFF;
    private static final float RESULT_SECONDS = 3.6f;
    /** Clicks this soon after the end were still meant for a star. */
    private static final float RESULT_GUARD = .7f;
    private static final float QUIET_AFTER = 20;

    private static final class Star {
        float x, y, dx, dy, speed, length, size, life, max;
        boolean gold, fake;
        int seed;

        float headX() {
            return x + dx * speed * life;
        }

        float headY() {
            return y + dy * speed * life;
        }

        float alpha() {
            return FrameClock.smoothStep(Math.clamp(life / .12f, 0, 1)) * (1 - FrameClock.smoothStep(Math.clamp((life - max + .3f) / .3f, 0, 1)));
        }

        /** Distance from the head or the first stretch of the tail, where a click lands when it comes a moment late. */
        float distance(double mx, double my) {
            float hx = headX(), hy = headY(), back = Math.min(length * .3f, speed * .09f);
            float along = (float) Math.clamp((hx - mx) * dx + (hy - my) * dy, 0, back);
            return (float) Math.hypot(mx - (hx - dx * along), my - (hy - dy * along));
        }
    }

    private static final class Burst {
        float x, y, age;
        int color, points, seed;
        boolean gold;
    }

    private static final Random RANDOM = new Random();
    private static final StarStreak STREAK = new StarStreak();
    private static final List<Star> STARS = new ArrayList<>();
    private static final List<Burst> BURSTS = new ArrayList<>();
    private static final Deque<BotUnlock> UNLOCKS = new ArrayDeque<>();

    private static float clock;
    private static float nextStar = 3;
    private static float rush;
    private static float pop;
    private static float sinceCatch;
    private static float tierAge = 9;
    private static float unlockAge = 99;
    private static BotUnlock unlock;
    private static float resultAge = -1;
    private static int resultCount;
    private static int resultPoints;
    private static boolean resultRecord;
    private static int bestBefore;
    private static float rushAge;
    private static float musicAge;
    private static float missX, missY, missAge = 9;
    private static float width = 1, height = 1, ui = 1;
    private static boolean onScreen;
    private static volatile float musicShare = 1;
    /** Points and the leaderboard button beside them, both open the leaderboard; x, y, w, h. */
    private static final float[] PILL = new float[4], RANKS = new float[4];

    private StarGame() {
    }

    private static StarCatcherModule module() {
        return StarCatcherModule.shared();
    }

    /** True while the title screen's shooting stars belong to the game. */
    public static boolean on() {
        return module().isEnabled();
    }

    /** How visible the title screen's own buttons are; they step aside during a rush. */
    public static float menuOpacity() {
        return 1 - FrameClock.smoothStep(rush);
    }

    /** Volume share left for the menu's own music. */
    public static float menuMusicShare() {
        return musicShare;
    }

    private static boolean result() {
        return resultAge >= 0;
    }

    /** The title screen is gone, so the streak ends without a sound. The points are already booked. */
    public static void leave() {
        if (!onScreen) return;
        onScreen = false;
        StarAudio.fadeOut();
        StarAudio.close();
        StarBank.save();
        Leaderboard.update();
        STREAK.reset();
        STARS.clear();
        BURSTS.clear();
        UNLOCKS.clear();
        unlock = null;
        unlockAge = 99;
        resultAge = -1;
        rush = pop = 0;
        musicShare = 1;
        tierAge = missAge = 9;
        nextStar = 2 + RANDOM.nextFloat() * 2;
    }

    // ------------------------------------------------------------------ frame

    /** Moves the game on and draws the stars. Runs before the buttons, so stars pass behind them. */
    public static void drawStars(Renderer2D r, ObservatoryPalette palette, float screenWidth, float screenHeight, float scale,
                                 float delta, boolean still) {
        if (!on()) {
            leave();
            return;
        }
        if (!onScreen) {
            onScreen = true;
            StarAudio.open();
            Leaderboard.update();
        }
        width = screenWidth;
        height = screenHeight;
        ui = scale;
        update(Math.min(delta, .1f));
        if (rush > .01f) {
            r.fill(0, 0, width, height, ObservatoryPalette.alpha(0xFF05030F, .38f * rush), false);
            if (!still) drawSpeedLines(r);
        }
        // Stars still flying when the streak ends make room for the result.
        float leftover = result() ? Math.max(0, 1 - resultAge / .4f) : 1;
        for (Star star : STARS) {
            float x = star.headX(), y = star.headY(), alpha = star.alpha() * leftover;
            if (star.fake) {
                StarArt.fake(r, x, y, star.dx, star.dy, star.length, star.size, alpha, star.life, star.seed);
            } else {
                int color = star.gold ? StarArt.GOLD : STREAK.rushing() ? StarHud.heat(STREAK.tier())
                        : star.seed % 3 == 0 ? ObservatoryPalette.mix(palette.nebulaA, 0xFFFFD6A8, .35f) : palette.nebulaB;
                StarArt.meteor(r, x, y, star.dx, star.dy, star.length * Math.min(1, star.life / .3f), star.size, color, alpha, star.life,
                        star.seed, still ? 0 : 6);
                // Until the first few catches, a ring shows that the stars can be clicked.
                if (StarBank.caught() < StarStreak.RUSH && !STREAK.rushing()) {
                    float ring = (15 + 2 * (float) Math.sin(clock * 8)) * ui;
                    r.sdf.border(x - ring, y - ring, ring * 2, ring * 2, ring, 1.3f * ui, ObservatoryPalette.alpha(WHITE, .75f * alpha));
                    if (StarBank.caught() == 0) {
                        r.text.withFont(TextRenderer.Font.INTER_SEMIBOLD).centered("Click it!", x, y + ring + 5 * ui, 10 * ui, ObservatoryPalette.alpha(WHITE, alpha));
                    }
                }
            }
        }
        for (Burst burst : BURSTS) drawBurst(r, burst, still);
    }

    /** Score, banners and results, above everything else. {@code left..right} is the free space for the points; {@code below} puts the row of stars under them. */
    public static void drawHud(Renderer2D r, ObservatoryPalette palette, float left, float right, float dockY, float dockHeight, boolean below,
                               int mouseX, int mouseY, boolean still) {
        if (!onScreen) return;
        float beat = still || !STREAK.rushing() || !module().music() ? 0 : (float) Math.exp(-(musicAge * StarMixer.BPM / 60 % 1) * 4);
        int heat = StarHud.heat(STREAK.tier());
        float shown = FrameClock.smoothStep(rush), playing = result() ? 0 : shown;

        float pillW = Math.min(250 * ui, right - left);
        PILL[2] = RANKS[2] = 0;
        if (pillW > 120 * ui) {
            StarHud.nextBot(r, left, dockY, pillW, dockHeight, ui, StarBank.points(), palette.accent, 1 - shown);
            if (STREAK.count() > 0 && !STREAK.rushing()) {
                TextRenderer bold = r.text.withFont(TextRenderer.Font.INTER_SEMIBOLD);
                int missing = StarStreak.RUSH - STREAK.count();
                boolean wide = pillW > 200 * ui;
                float row = below ? dockY + dockHeight + (wide ? 26 : 46) * ui : dockY;
                r.sdf.shadow(left + 6 * ui, row - (wide ? 17 : 32) * ui, (wide ? 220 : 90) * ui, (wide ? 8 : 24) * ui, 4 * ui, 10 * ui, 0xA6000000);
                for (int i = 0; i < StarStreak.RUSH; i++) {
                    StarArt.star(r, left + (9 + i * 15) * ui, row - 13 * ui, (i < STREAK.count() ? 7 : 4.5f) * ui, 0,
                            i < STREAK.count() ? StarArt.GOLD : 0x66FFFFFF);
                }
                bold.draw(wide ? missing + " more in a row for a star rush" : missing + " more for a star rush", left + (wide ? 86 : 3) * ui,
                        row - (wide ? 18 : 35) * ui, 9 * ui, WHITE);
            } else if (!STREAK.rushing() && rush < .5f) {
                box(PILL, left, dockY, pillW, dockHeight);
                box(RANKS, left, below ? dockY + dockHeight + 7 * ui : dockY - 25 * ui, 92 * ui, 18 * ui);
                boolean hot = over(PILL, mouseX, mouseY) || over(RANKS, mouseX, mouseY);
                try (var fade = r.pushOpacity(1 - shown)) {
                    if (hot) r.sdf.border(left, dockY, pillW, dockHeight, 10 * ui, 1.4f * ui, ObservatoryPalette.alpha(StarArt.GOLD, .9f));
                    r.sdf.roundedRect(RANKS[0], RANKS[1], RANKS[2], RANKS[3], RANKS[3] / 2, hot ? 0xF02A2440 : 0xA60B0A1C);
                    r.sdf.border(RANKS[0], RANKS[1], RANKS[2], RANKS[3], RANKS[3] / 2, .8f * ui, hot ? 0xE6FFC94D : 0x38FFFFFF);
                    StarArt.podium(r, left + 13 * ui, RANKS[1] + RANKS[3] / 2, 10 * ui, StarArt.GOLD, 1);
                    TextRenderer bold = r.text.withFont(TextRenderer.Font.INTER_SEMIBOLD);
                    bold.draw("Leaderboard", left + 23 * ui, bold.topInBox(RANKS[1], RANKS[3], 9.5f * ui), 9.5f * ui, hot ? WHITE : 0xFFD9DBEA);
                }
            }
        }

        if (playing > .01f) {
            StarArt.edgeGlow(r, width, height, 90 * ui, heat, playing * (.16f + .05f * STREAK.tier() + .16f * beat + .2f * pop));
            StarHud.streak(r, width / 2, 14 * ui, ui, STREAK, still ? 0 : pop, beat, playing);
            float w = Math.min(280 * ui, width - 24 * ui);
            StarHud.nextBot(r, (width - w) / 2, height - 44 * ui, w, 32 * ui, ui, StarBank.points(), heat, playing);
            drawHint(r, playing);
            drawAim(r, mouseX, mouseY, heat, playing);
        }
        if (tierAge < .9f && playing > .01f && !still) {
            float t = tierAge / .9f, size = 150 * ui;
            TextRenderer big = r.text.withFont(TextRenderer.Font.HITMARKER);
            StarArt.scaled(r, width / 2, height / 2, .7f + .5f * (1 - (1 - t) * (1 - t)), () -> big.centeredInBox("x" + STREAK.multiplier(), 0,
                    height / 2 - size / 2, width, size, size, ObservatoryPalette.alpha(heat, .5f * (1 - t) * (1 - t))));
        }
        if (missAge < 1.4f && !result()) {
            r.text.withFont(TextRenderer.Font.INTER_SEMIBOLD).centered("Streak lost", missX, missY - (14 + 14 * missAge) * ui, 11 * ui,
                    ObservatoryPalette.alpha(0xFFFF8A94, 1 - missAge / 1.4f));
        }
        if (result()) drawResult(r, still);
        if (unlock != null) {
            // Small and low during the rush, so it covers no stars worth clicking.
            boolean low = STREAK.rushing();
            StarHud.unlocked(r, width / 2, low ? height - 72 * ui : height * (result() ? .80f : .66f), ui * (low ? .72f : result() ? 1 : .8f), unlock, unlockAge, still);
        }
    }

    private static void update(float delta) {
        clock += delta;
        pop = Math.max(0, pop - delta * 5);
        sinceCatch += delta;
        tierAge += delta;
        missAge += delta;
        musicAge += delta;
        if (STREAK.rushing()) rushAge += delta;
        boolean busy = STREAK.rushing() || result();
        rush = FrameClock.approach(rush, busy ? 1 : 0, busy ? 9 : 5, delta);
        if (Math.abs(rush - (busy ? 1 : 0)) < .004f) rush = busy ? 1 : 0;
        musicShare = STREAK.rushing() && module().music() ? 1 - rush : Math.min(1, musicShare + delta * .4f);
        StarAudio.volume(module().volume());
        if (result() && (resultAge += delta) > RESULT_SECONDS) resultAge = -1;
        unlockAge += delta;
        if (unlockAge > 3.4f) {
            unlock = UNLOCKS.poll();
            if (unlock != null) {
                unlockAge = 0;
                StarAudio.play(Sound.UNLOCK, 1, .95f);
            }
        }
        if (STREAK.rushing() && sinceCatch > QUIET_AFTER && sinceCatch - delta <= QUIET_AFTER) StarAudio.fadeOut();

        for (Burst burst : BURSTS) burst.age += delta;
        BURSTS.removeIf(burst -> burst.age > 1);
        for (Star star : STARS) star.life += delta * (result() ? .25f : 1);
        if (resultAge > .4f) STARS.clear();
        STARS.removeIf(star -> star.life >= star.max);
        spawn(delta);
    }

    private static void spawn(float delta) {
        nextStar -= delta;
        if (result()) return;
        if (!STREAK.rushing()) {
            if (nextStar > 0) return;
            nextStar = STREAK.count() == 0 ? 4 + RANDOM.nextFloat() * 4 : 1.8f + RANDOM.nextFloat() * 1.8f;
            STARS.add(calmStar());
            return;
        }
        int real = 0, fake = 0;
        for (Star star : STARS) {
            if (star.fake) fake++;
            else real++;
        }
        // Nothing left to click means the next one comes at once.
        if (real == 0) nextStar = Math.min(nextStar, .05f);
        if (nextStar > 0 || real >= STREAK.starsAtOnce()) return;
        nextStar = STREAK.gap() * (.8f + RANDOM.nextFloat() * .4f);
        boolean fakes = STREAK.count() >= StarStreak.FAKES && real > 0 && fake < (STREAK.count() < 40 ? 1 : 2);
        STARS.add(rushStar(fakes && RANDOM.nextFloat() < .24f));
    }

    private static Star star(float speed) {
        Star star = new Star();
        float su = Math.max(.5f, Math.min(width / 960, height / 540));
        star.speed = speed * su;
        star.seed = RANDOM.nextInt(1000);
        star.length = (130 + RANDOM.nextFloat() * 60) * su;
        star.size = 5.2f * ui;
        return star;
    }

    /** Between streaks a star crosses the part of the sky beside the buttons. */
    private static Star calmStar() {
        Star star = star(STREAK.speed() * (.9f + RANDOM.nextFloat() * .2f));
        boolean leftward = RANDOM.nextFloat() < .65f;
        double angle = Math.toRadians(14 + RANDOM.nextFloat() * 20);
        star.dx = (float) Math.cos(angle) * (leftward ? -1 : 1);
        star.dy = (float) Math.sin(angle);
        star.x = width * (leftward ? .84f + RANDOM.nextFloat() * .16f : .46f + RANDOM.nextFloat() * .14f);
        star.y = height * (.04f + RANDOM.nextFloat() * .30f);
        star.max = 2.2f;
        star.gold = STREAK.count() >= 2 && RANDOM.nextFloat() < .06f;
        return star;
    }

    /** During the rush a star crosses the whole screen through a random point near the middle. */
    private static Star rushStar(boolean fake) {
        Star star = star(STREAK.speed() * (.85f + RANDOM.nextFloat() * .3f));
        boolean leftward = RANDOM.nextBoolean();
        double angle = Math.toRadians(6 + RANDOM.nextFloat() * 42);
        star.dx = (float) Math.cos(angle) * (leftward ? -1 : 1);
        star.dy = (float) Math.sin(angle);
        float throughX = width * (.22f + RANDOM.nextFloat() * .56f), throughY = height * (.30f + RANDOM.nextFloat() * .40f);
        float edge = 12 * ui, before = Math.min(leftward ? (width + edge - throughX) / -star.dx : (throughX + edge) / star.dx, (throughY + edge) / star.dy);
        float after = Math.min(leftward ? (throughX + star.length) / -star.dx : (width + star.length - throughX) / star.dx, (height + star.length - throughY) / star.dy);
        star.x = throughX - star.dx * before;
        star.y = throughY - star.dy * before;
        star.max = (before + after) / star.speed;
        star.fake = fake;
        star.gold = !fake && RANDOM.nextFloat() < .08f;
        if (star.gold) star.speed *= 1.12f;
        return star;
    }

    // ------------------------------------------------------------------ clicks

    /**
     * Handles a left click on the title screen.
     *
     * @param button true when one of the menu's buttons is under the cursor
     * @return true when the click belongs to the game and must not reach the menu
     */
    public static boolean clicked(double mx, double my, boolean button) {
        if (!onScreen) return false;
        if (result()) {
            if (resultAge > RESULT_GUARD) resultAge = -1;
            return true;
        }
        boolean rushing = STREAK.rushing();
        Star hit = null;
        // Over a button only a click right on the star counts, everything else is meant for the button.
        float nearest = STREAK.reach() * ui * (button && !rushing ? .6f : 1);
        for (Star star : STARS) {
            float distance = star.fake || star.alpha() < .15f ? Float.MAX_VALUE : star.distance(mx, my);
            if (distance <= nearest) {
                nearest = distance;
                hit = star;
            }
        }
        if (hit != null) {
            hit(hit);
            return true;
        }
        if (STREAK.count() == 0) {
            if (button || !over(PILL, mx, my) && !over(RANKS, mx, my)) return false;
            UiSounds.play(SaturnSounds.CLICK);
            LeaderboardScreen.open();
            return true;
        }
        miss((float) mx, (float) my);
        return rushing;
    }

    private static void box(float[] box, float x, float y, float w, float h) {
        box[0] = x;
        box[1] = y;
        box[2] = w;
        box[3] = h;
    }

    private static boolean over(float[] box, double mx, double my) {
        return box[2] > 0 && mx >= box[0] && mx <= box[0] + box[2] && my >= box[1] && my <= box[1] + box[3];
    }

    private static void hit(Star star) {
        STARS.remove(star);
        int tier = STREAK.tier();
        boolean rushing = STREAK.rushing();
        if (STREAK.count() == 0) bestBefore = StarBank.best();
        int worth = STREAK.hit(star.gold);
        BotUnlock opened = StarBank.add(worth, STREAK.count());
        if (opened != null) UNLOCKS.add(opened);
        Burst burst = new Burst();
        burst.x = star.headX();
        burst.y = star.headY();
        burst.points = worth;
        burst.gold = star.gold;
        burst.seed = star.seed;
        burst.color = star.gold ? StarArt.GOLD : StarHud.heat(STREAK.tier());
        BURSTS.add(burst);
        pop = 1;
        StarAudio.caught(STREAK.count(), STREAK.heat());
        if (star.gold) StarAudio.play(Sound.GOLD, 1, .75f);
        if (STREAK.rushing()) {
            if (!rushing) {
                rushAge = 0;
                nextStar = .25f;
                StarAudio.play(Sound.DROP, 1, .9f);
                Minecraft.getInstance().getMusicManager().stopPlaying();
            } else if (STREAK.tier() > tier) {
                StarAudio.play(Sound.TIER, 1 + .06 * STREAK.tier(), .7f);
            }
            if (!rushing || sinceCatch > QUIET_AFTER) musicAge = 0;
            if (module().music()) StarAudio.music(STREAK.intensity());
            if (STREAK.tier() > tier) tierAge = 0;
        } else if (nextStar > 2) {
            nextStar = 1.2f + RANDOM.nextFloat() * 1.2f;
        }
        sinceCatch = 0;
    }

    private static void miss(float x, float y) {
        missX = x;
        missY = y;
        missAge = 0;
        if (STREAK.rushing()) {
            resultAge = 0;
            resultCount = STREAK.count();
            resultPoints = STREAK.points();
            resultRecord = resultCount > bestBefore;
            StarAudio.lose(.95f);
        } else {
            StarAudio.play(Sound.LOCKED, .7, .6f);
        }
        STREAK.reset();
        nextStar = 2.5f + RANDOM.nextFloat() * 2;
        StarBank.save();
        Leaderboard.update();
    }

    // ------------------------------------------------------------------ drawing

    private static void drawBurst(Renderer2D r, Burst burst, boolean still) {
        float t = burst.age, out = 1 - (1 - Math.min(1, t * 1.6f)) * (1 - Math.min(1, t * 1.6f));
        float fade = Math.max(0, 1 - t * 1.6f);
        if (fade > 0) {
            float ring = (8 + (burst.gold ? 70 : 42) * out) * ui;
            r.sdf.border(burst.x - ring, burst.y - ring, ring * 2, ring * 2, ring, 3 * ui * fade + .3f, ObservatoryPalette.alpha(burst.color, .8f * fade));
            if (t < .12f) r.sdf.shadow(burst.x - 4 * ui, burst.y - 4 * ui, 8 * ui, 8 * ui, 4 * ui, 20 * ui, ObservatoryPalette.alpha(WHITE, 1 - t / .12f));
            int sparks = still ? 0 : burst.gold ? 20 : 12;
            for (int i = 0; i < sparks; i++) {
                double angle = i * Math.PI * 2 / sparks + StarArt.hash(burst.seed + i) * .6;
                float reach = (14 + 58 * StarArt.hash(burst.seed * 3 + i)) * ui * out * (burst.gold ? 1.5f : 1);
                StarArt.star(r, burst.x + (float) Math.cos(angle) * reach, burst.y + (float) Math.sin(angle) * reach + 40 * ui * t * t,
                        5 * ui * fade, t * 5 + i, ObservatoryPalette.alpha(i % 3 == 0 ? WHITE : burst.color, fade));
            }
        }
        float size = (burst.gold ? 20 : 14) * ui;
        TextRenderer big = r.text.withFont(TextRenderer.Font.HITMARKER);
        big.centered("+" + burst.points, burst.x, burst.y - size - (6 + 26 * out) * ui, size,
                ObservatoryPalette.alpha(ObservatoryPalette.mix(burst.color, WHITE, .35f), Math.min(1, (1 - t) * 2.5f)));
    }

    /** Thin lines racing past, faster and denser with the streak. */
    private static void drawSpeedLines(Renderer2D r) {
        int count = Math.min(26, 6 + STREAK.count() / 2);
        for (int i = 0; i < count; i++) {
            float speed = .5f + StarArt.hash(i * 5 + 2) * .9f + STREAK.tier() * .12f, run = clock * speed + StarArt.hash(i);
            float t = run % 1;
            int lane = i * 31 + (int) run;
            float y = height * StarArt.hash(lane), x = width * (1.15f - 1.4f * t), length = width * (.06f + .10f * StarArt.hash(lane + 9));
            r.sdf.roundLine(x, y - length * .32f, x + length, y - length * .64f, .5f * ui,
                    ObservatoryPalette.alpha(StarHud.heat(STREAK.tier()), .22f * rush * (float) Math.sin(Math.PI * t)));
        }
    }

    private static void drawHint(Renderer2D r, float alpha) {
        String text;
        float age;
        if (unlock != null) return;
        if (STREAK.count() >= StarStreak.FAKES && STREAK.count() < StarStreak.FAKES + 5) {
            text = "Red ones are fakes. Leave them alone!";
            age = .5f;
        } else if (rushAge < 3.4f) {
            text = "STAR RUSH! One wrong click ends it";
            age = rushAge;
        } else {
            return;
        }
        float shown = alpha * Math.min(1, age * 5) * Math.clamp((3.4f - age) * 2.5f, 0, 1);
        r.text.withFont(TextRenderer.Font.INTER_SEMIBOLD).centered(text, width / 2, height - 64 * ui, 12 * ui, ObservatoryPalette.alpha(WHITE, shown));
    }

    /** Ring around the cursor as large as the area that catches a star. */
    private static void drawAim(Renderer2D r, int mouseX, int mouseY, int color, float alpha) {
        float reach = STREAK.reach() * ui * (1 + .25f * pop);
        r.sdf.border(mouseX - reach, mouseY - reach, reach * 2, reach * 2, reach, 1.2f * ui, ObservatoryPalette.alpha(color, .7f * alpha));
    }

    private static void drawResult(Renderer2D r, boolean still) {
        float in = FrameClock.smoothStep(Math.clamp((resultAge - .12f) / .3f, 0, 1));
        float out = 1 - FrameClock.smoothStep(Math.clamp((resultAge - RESULT_SECONDS + .4f) / .4f, 0, 1));
        float flash = Math.max(0, 1 - resultAge / .45f);
        if (!still && flash > 0) r.fill(0, 0, width, height, ObservatoryPalette.alpha(StarArt.FAKE, .30f * flash * flash), false);
        StarArt.edgeGlow(r, width, height, 110 * ui, StarArt.FAKE, .4f * out * Math.max(.35f, flash));
        float k = 9 * ui, crossAlpha = Math.clamp(1.6f - resultAge, 0, 1);
        r.sdf.roundLine(missX - k, missY - k, missX + k, missY + k, 3.4f * ui, ObservatoryPalette.alpha(StarArt.FAKE, crossAlpha));
        r.sdf.roundLine(missX + k, missY - k, missX - k, missY + k, 3.4f * ui, ObservatoryPalette.alpha(StarArt.FAKE, crossAlpha));

        TextRenderer big = r.text.withFont(TextRenderer.Font.HITMARKER), bold = r.text.withFont(TextRenderer.Font.INTER_SEMIBOLD);
        float cx = width / 2, cy = height * .44f, size = 40 * ui;
        float shake = still ? 0 : (float) Math.sin(resultAge * 70) * 7 * ui * flash;
        try (var fade = r.pushOpacity(in * out)) {
            big.centered("STREAK OVER", cx + shake, cy - 56 * ui, size, 0xFFFF8A94);
            String stars = resultCount + " stars in a row";
            bold.centered(stars, cx, cy - 2 * ui, 15 * ui, WHITE);
            big.centered("+" + BotUnlock.format(resultPoints) + " POINTS", cx, cy + 22 * ui, 24 * ui, StarArt.GOLD);
            r.text.centered(resultRecord ? "New best streak!" : "Best streak: " + StarBank.best(), cx, cy + 56 * ui, 11 * ui, 0xFFC9CCE6);
        }
    }
}
