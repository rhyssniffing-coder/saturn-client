package dev.saturnclient.gui.screens;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.audio.SaturnSounds;
import dev.saturnclient.audio.UiSounds;
import dev.saturnclient.renderer.CardArt;
import dev.saturnclient.renderer.FrameClock;
import dev.saturnclient.renderer.ObservatoryPalette;
import dev.saturnclient.renderer.Renderer2D;
import dev.saturnclient.renderer.SceneShaders;
import dev.saturnclient.renderer.StarArt;
import dev.saturnclient.systems.gamble.Table;
import dev.saturnclient.systems.modules.client.ClickGuiModule;
import dev.saturnclient.systems.stars.BotUnlock;
import dev.saturnclient.systems.stars.Leaderboard;
import dev.saturnclient.systems.stars.StarAudio;
import dev.saturnclient.systems.stars.StarBank;
import dev.saturnclient.systems.stars.StarCatcherModule;
import dev.saturnclient.systems.stars.StarHud;
import dev.saturnclient.systems.stars.StarMixer.Sound;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import static dev.saturnclient.gui.screens.GambleKit.*;

/** "Gamble" on the title screen: Mines and Blackjack for the points of the shooting star game. */
public final class GambleScreen extends Screen {
    private enum Page { LOBBY, MINES, BLACKJACK }

    private final Screen parent;
    private final FrameClock clock = new FrameClock();
    private final GambleKit kit = new GambleKit();
    private final GambleMines mines = new GambleMines(kit);
    private final GambleBlackjack blackjack = new GambleBlackjack(kit);
    private Page page = Page.LOBBY;
    private float age, pageAge;
    private double points = -1;
    private BotUnlock unlock;
    private float unlockAge;

    private GambleScreen(Screen parent) {
        super(Component.literal("Gamble"));
        this.parent = parent;
    }

    public static void open() {
        var gui = Minecraft.getInstance().gui;
        if (!(gui.screen() instanceof GambleScreen)) gui.setScreen(new GambleScreen(gui.screen()));
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent);
    }

    @Override
    public void removed() {
        StarAudio.fadeOut();
        StarAudio.close();
        Leaderboard.update();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private int pageFrom = 1;

    private void show(Page next) {
        kit.commit();
        if (page == Page.MINES) StarAudio.fadeOut();
        pageFrom = next == Page.LOBBY ? -1 : 1;
        page = next;
        pageAge = 0;
        UiSounds.play(SaturnSounds.TAB);
    }

    /** One step back: from a game to the choice of games, from there to the title screen. A running round waits. */
    private void back() {
        if (page == Page.LOBBY) {
            UiSounds.play(SaturnSounds.PANEL_CLOSE);
            onClose();
        }
        else show(Page.LOBBY);
    }

    // ------------------------------------------------------------------ drawing

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        // The whole picture is drawn below.
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        float delta = Math.min(clock.nextDelta(), .1f);
        var menu = SaturnClient.MODULES.get(ClickGuiModule.class);
        boolean still = menu.reduceMotion();
        StarAudio.open();
        StarAudio.volume(StarCatcherModule.shared().volume());
        age += delta;
        pageAge += delta;
        float ui = Math.max(.5f, Math.min(Math.min(width / 640f, height / 360f), 2.4f));
        try (var r = new Renderer2D(graphics)) {
            kit.begin(r, width, height, ui, mouseX, mouseY, delta, still, menu.accentColor() | 0xFF000000);
            sky(r, still ? 0 : age);
            try (var fade = r.pushOpacity(FrameClock.smoothStep(Math.clamp(age / .25f, 0, 1)))) {
                header();
                float turned = still ? 1 : UiFx.out(pageAge / .38f);
                graphics.pose().pushMatrix();
                graphics.pose().translate(pageFrom * (1 - turned) * 46 * ui, 0);
                try (var in = r.pushOpacity(turned)) {
                    switch (page) {
                        case LOBBY -> lobby();
                        case MINES -> mines.draw(48 * ui);
                        case BLACKJACK -> blackjack.draw(46 * ui);
                    }
                } finally {
                    graphics.pose().popMatrix();
                }
                kit.drawBursts();
                banner(delta);
            }
            kit.end();
        }
    }

    private void sky(Renderer2D r, float time) {
        r.gradient(0, 0, width, height, 0xFF0A0618, 0xFF190C2E, 0xFF24103A, 0xFF0B0820, false);
        float size = Math.min(width, height);
        r.sdf.shadow(width * .08f, height * .78f, size * .2f, size * .2f, size * .1f, size * .34f, 0x33FFB52E);
        r.sdf.shadow(width * .84f, height * .10f, size * .2f, size * .2f, size * .1f, size * .34f, ObservatoryPalette.alpha(kit.accent, .22f));
        for (int i = 0; i < 80; i++) {
            float x = (StarArt.hash(i * 3 + 11) + time * .002f * (1 + i % 3)) % 1;
            float glow = .30f + .4f * StarArt.hash(i + 700) + .2f * (float) Math.sin(time * (1 + i % 4) + i);
            r.sdf.circle(x * width, StarArt.hash(i * 7 + 12) * height, size * (.0010f + .0016f * StarArt.hash(i + 300)), ObservatoryPalette.alpha(WHITE, glow));
        }
        if (page == Page.LOBBY) SceneShaders.openPlanet(r, width * .06f, height * .86f, size * .15f, 16, 0xFFFFE9B0, 0xFF5A3A1C, StarArt.GOLD, time);
    }

    private void header() {
        float ui = kit.ui, top = 11 * ui, h = 24 * ui;
        kit.button("back", 14 * ui, top, 62 * ui, h, "Back", 10.5f * ui, DARK, WHITE, true, this::back);
        String title = page == Page.LOBBY ? "GAMBLE" : page == Page.MINES ? "MINES" : "BLACKJACK";
        kit.big.centeredInBox(title, 0, top, width, h, 25 * ui, WHITE);

        // The counter runs to the new number, and waits while a won round is still being shown.
        int real = StarBank.points() - kit.held;
        if (points < 0 || kit.still || Math.abs(real - points) < 1) points = real;
        else points += (real - points) * (1 - Math.exp(-kit.delta * 9));
        String value = BotUnlock.format((int) Math.round(points));
        float size = 14 * ui, w = kit.big.measure(value, size).width() + 40 * ui, x = width - 14 * ui - w;
        float moving = kit.glow("points", Math.abs(real - points) >= 1);
        int color = ObservatoryPalette.mix(StarArt.GOLD, real >= points ? GOOD : BAD, moving);
        if (moving > .01f) kit.r.sdf.shadow(x, top, w, h, h / 2, 9 * ui, ObservatoryPalette.alpha(color, .5f * moving));
        kit.r.sdf.roundedRect(x, top, w, h, h / 2, 0xD90F0C1E);
        kit.r.sdf.border(x, top, w, h, h / 2, ui, ObservatoryPalette.alpha(color, .75f));
        StarArt.star(kit.r, x + 16 * ui, top + h / 2, 8 * ui, 0, StarArt.GOLD);
        kit.big.draw(value, x + 29 * ui, kit.big.topInBox(top, h, size), size, WHITE);
    }

    private void lobby() {
        float ui = kit.ui, gap = 20 * ui, w = Math.min(232 * ui, (width - gap - 40 * ui) / 2), h = 206 * ui;
        float y = 54 * ui + (height - 54 * ui - 62 * ui - h) / 2, x = (width - w * 2 - gap) / 2;
        kit.text.centered("Bet the points you caught. Win more, or lose them.", width / 2f, 41 * ui, 10 * ui, SOFT);
        game(0, x, y, w, h, "MINES", "Find the stars, avoid the mines. Stop while you're ahead.", GambleMines.running(), Page.MINES);
        game(1, x + w + gap, y, w, h, "BLACKJACK", "Get closer to 21 than the dealer without going over.", GambleBlackjack.running(), Page.BLACKJACK);

        float below = y + h + 14 * ui;
        if (Table.mostBet() == 0 && !GambleMines.running() && !GambleBlackjack.running()) {
            kit.bold.centered("You need at least " + Table.LEAST_BET + " points to bet. Catch a shooting star on the title screen.", width / 2f, below, 10.5f * ui, 0xFFFFD27A);
        } else {
            String best = StarBank.biggestWin() > 0 ? "Your biggest win: " + BotUnlock.format(StarBank.biggestWin()) : "You haven't won a round yet";
            kit.bold.centered(best, width / 2f, below, 10.5f * ui, 0xFFFFE9B0);
        }
        kit.text.centered("Bots you have unlocked stay unlocked. Points are only for fun and can't be bought or cashed out.", width / 2f,
                below + 17 * ui, 8.5f * ui, 0x99FFFFFF);
    }

    private void game(int i, float x, float y, float w, float h, String name, String about, boolean running, Page to) {
        float ui = kit.ui, hover = kit.glow("game" + i, kit.over(x, y, w, h)), top = y - 4 * ui * hover;
        float rise = kit.still ? 0 : (1 - FrameClock.smoothStep(Math.clamp((pageAge - i * .07f) / .35f, 0, 1))) * 16 * ui;
        top += rise;
        int light = i == 0 ? 0xFF7A5CF0 : 0xFF1FA586;
        kit.r.sdf.shadow(x, top + 3 * ui, w, h, 16 * ui, (12 + 10 * hover) * ui, ObservatoryPalette.mix(0x73000000, ObservatoryPalette.alpha(light, .65f), hover));
        kit.r.sdf.gradientRoundedRect(x, top, w, h, 16 * ui, ObservatoryPalette.shade(light, .62f), 0xFF120E28, 0xFF120E28, ObservatoryPalette.shade(light, .40f));
        kit.r.sdf.border(x, top, w, h, 16 * ui, 1.2f * ui, ObservatoryPalette.mix(0x40FFFFFF, StarArt.GOLD, hover));
        float cx = x + w / 2, cy = top + 60 * ui, time = kit.still ? 0 : kit.time;
        if (i == 0) minesPicture(cx, cy, hover, time);
        else cardsPicture(cx, cy, hover, time);
        kit.big.centered(name, cx, top + 116 * ui, 22 * ui, WHITE);
        lines(about, cx, top + 143 * ui, w - 30 * ui, 9.5f * ui);
        float bw = 116 * ui, bh = 24 * ui, by = top + h - bh - 11 * ui;
        kit.r.sdf.roundedRect(cx - bw / 2, by, bw, bh, 9 * ui, ObservatoryPalette.mix(StarArt.GOLD, WHITE, .3f * hover));
        kit.bold.centeredInBox(running ? "Continue" : "Play", cx - bw / 2, by, bw, bh, 11.5f * ui, INK);
        kit.hot(x, y, w, h, () -> show(to));
    }

    /** Two centred lines, split near the middle. */
    private void lines(String words, float cx, float y, float room, float size) {
        if (kit.text.measure(words, size).width() <= room) {
            kit.text.centered(words, cx, y, size, SOFT);
            return;
        }
        int cut = words.length() / 2;
        for (int d = 0; d < words.length() / 2; d++) {
            if (words.charAt(cut + d) == ' ' || words.charAt(cut - d) == ' ') {
                cut = words.charAt(cut + d) == ' ' ? cut + d : cut - d;
                break;
            }
        }
        kit.text.centered(words.substring(0, cut), cx, y, size, SOFT);
        kit.text.centered(words.substring(cut + 1), cx, y + size * 1.35f, size, SOFT);
    }

    private void minesPicture(float cx, float cy, float hover, float time) {
        float ui = kit.ui, size = 29 * ui, gap = 5 * ui;
        for (int i = 0; i < 9; i++) {
            float x = cx + (i % 3 - 1.5f) * (size + gap) + gap / 2, y = cy + (i / 3 - 1.5f) * (size + gap) + gap / 2 + 1 * ui;
            boolean star = i == 1 || i == 3 || i == 8, mine = i == 5;
            int tint = mine ? 0xFFFF3B4E : StarArt.GOLD;
            if (star || mine) {
                kit.r.sdf.shadow(x, y, size, size, 6 * ui, (3 + 5 * hover) * ui, ObservatoryPalette.alpha(tint, .5f));
                kit.r.sdf.roundedRect(x, y, size, size, 6 * ui, ObservatoryPalette.mix(0xFF14102A, tint, .22f));
                kit.r.sdf.border(x, y, size, size, 6 * ui, ui, tint);
                if (mine) StarArt.fake(kit.r, x + size / 2, y + size / 2, 0, 1, 0, size * .22f, 1, time * .5f, 3);
                else StarArt.star(kit.r, x + size / 2, y + size / 2, size * (.34f + .05f * (float) Math.sin(time * 2 + i)), time * .3f * hover, StarArt.GOLD);
            } else {
                kit.r.sdf.roundedRect(x, y + 2 * ui, size, size, 6 * ui, 0xFF120E28);
                kit.r.sdf.gradientRoundedRect(x, y, size, size, 6 * ui, 0xFF5A4C96, 0xFF332A60, 0xFF332A60, 0xFF5A4C96);
                kit.r.sdf.border(x, y, size, size, 6 * ui, .8f * ui, 0x4DFFFFFF);
            }
        }
    }

    private void cardsPicture(float cx, float cy, float hover, float time) {
        float ui = kit.ui, spread = 1 + .35f * hover, sway = (float) Math.sin(time * 1.3f) * 1.5f, w = 56 * ui;
        CardArt.card(kit.r, cx - 36 * ui * spread, cy + 5 * ui, w, 0, -16 * spread + sway, "", 0);
        CardArt.card(kit.r, cx - 4 * ui, cy, w, 1, -2 + sway, "A", 0);
        CardArt.card(kit.r, cx + 30 * ui * spread, cy + 4 * ui, w, 1, 13 * spread + sway, "K", 1);
        CardArt.chip(kit.r, cx + 74 * ui, cy + 38 * ui, 12 * ui, 0xFFD9264A, time * .2f);
        CardArt.chip(kit.r, cx - 80 * ui, cy + 38 * ui, 10 * ui, 0xFF5A3FC0, .4f - time * .2f);
    }

    /** A win can lift the points over the price of a bot. */
    private void banner(float delta) {
        if (unlock != null) unlockAge += delta;
        if (unlock != null && unlockAge > 3.4f) unlock = null;
        if (unlock == null && !kit.unlocks.isEmpty()) {
            unlock = kit.unlocks.poll();
            // The first one waits until the win itself has been seen.
            unlockAge = -.9f;
        }
        if (unlock == null) return;
        if (unlockAge >= 0 && unlockAge - delta < 0) StarAudio.play(Sound.UNLOCK, 1, .9f);
        StarHud.unlocked(kit.r, width / 2f, height * .82f, kit.ui * .85f, unlock, unlockAge, kit.still);
    }

    // ------------------------------------------------------------------ input

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() != InputConstants.MOUSE_BUTTON_LEFT) return super.mouseClicked(event, doubleClick);
        if (page == Page.MINES && mines.press(event.x(), event.y())) return true;
        kit.click(event.x(), event.y());
        return true;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
        return page == Page.MINES && mines.drag(event.x()) || super.mouseDragged(event, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        mines.release();
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        return kit.scroll(mouseX, mouseY, vertical);
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        return kit.typed(event.codepoint()) || super.charTyped(event);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        int key = event.key();
        if (kit.typing()) {
            if (key == InputConstants.KEY_BACKSPACE) kit.backspace();
            else if (key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER || key == InputConstants.KEY_ESCAPE) kit.commit();
            return true;
        }
        if (key == InputConstants.KEY_ESCAPE) {
            back();
            return true;
        }
        boolean go = key == InputConstants.KEY_SPACE || key == InputConstants.KEY_RETURN;
        if (page == Page.MINES && go) {
            mines.act();
            return true;
        }
        if (page == Page.BLACKJACK) {
            if (go) blackjack.deal();
            else if (key == InputConstants.KEY_H) blackjack.play(Table.Move.HIT);
            else if (key == InputConstants.KEY_S) blackjack.play(Table.Move.STAND);
            else if (key == InputConstants.KEY_D) blackjack.play(Table.Move.DOUBLE);
            else if (key == InputConstants.KEY_P) blackjack.play(Table.Move.SPLIT);
            else return super.keyPressed(event);
            return true;
        }
        return super.keyPressed(event);
    }
}
