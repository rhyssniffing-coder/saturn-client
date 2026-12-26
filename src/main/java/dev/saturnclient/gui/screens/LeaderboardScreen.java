package dev.saturnclient.gui.screens;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.audio.SaturnSounds;
import dev.saturnclient.audio.UiSounds;
import dev.saturnclient.renderer.FrameClock;
import dev.saturnclient.renderer.ObservatoryPalette;
import dev.saturnclient.renderer.Renderer2D;
import dev.saturnclient.renderer.SceneShaders;
import dev.saturnclient.renderer.StarArt;
import dev.saturnclient.renderer.TextRenderer;
import dev.saturnclient.systems.modules.client.ClickGuiModule;
import dev.saturnclient.systems.stars.BotUnlock;
import dev.saturnclient.systems.stars.Leaderboard;
import dev.saturnclient.systems.stars.StarBank;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.List;

/** Ranking of everyone who joined, by points of the shooting star game. */
public final class LeaderboardScreen extends Screen {
    private static final int WHITE = 0xFFFFFFFF;
    private static final int SOFT = 0xFFB9BDD6;
    private static final int[] MEDALS = {0xFFFFC94D, 0xFFD5DBEA, 0xFFE39A62};
    private static final float ROW = 27;

    private final Screen parent;
    private final boolean fromMenu;
    private final FrameClock clock = new FrameClock();
    private final float[] main = new float[4], close = new float[4], again = new float[4];
    private float age;
    private float scroll, target;
    private float listHeight = 1;

    private LeaderboardScreen(Screen parent, boolean fromMenu) {
        super(Component.literal("Leaderboard"));
        this.parent = parent;
        this.fromMenu = fromMenu;
    }

    /** Opens over whatever is on screen; Saturn's menu comes back afterwards when it was open. */
    public static void open() {
        var gui = Minecraft.getInstance().gui;
        Screen current = gui.screen();
        if (current instanceof LeaderboardScreen) return;
        gui.setScreen(current instanceof OgModernScreen menu ? new LeaderboardScreen(menu.returnTo(), true) : new LeaderboardScreen(current, false));
        Leaderboard.refresh();
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(parent);
        if (fromMenu) SaturnClient.MODULES.get(ClickGuiModule.class).setEnabled(true);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        // The whole picture is drawn below.
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        float delta = Math.min(clock.nextDelta(), .1f);
        boolean still = SaturnClient.MODULES.get(ClickGuiModule.class).reduceMotion();
        age += delta;
        int accent = SaturnClient.MODULES.get(ClickGuiModule.class).accentColor() | 0xFF000000;
        float ui = Math.max(.6f, Math.min(Math.min(width / 640f, height / 360f), 2.2f));
        try (var r = new Renderer2D(graphics)) {
            sky(r, accent, still ? 0 : age);
            try (var fade = r.pushOpacity(FrameClock.smoothStep(Math.clamp(age / .25f, 0, 1)))) {
                panel(r, ui, accent, mouseX, mouseY, delta, still);
            }
        }
    }

    private void sky(Renderer2D r, int accent, float time) {
        r.gradient(0, 0, width, height, 0xFF050414, 0xFF0D0A26, 0xFF150E38, 0xFF08061C, false);
        float size = Math.min(width, height);
        r.sdf.shadow(width * .86f, height * .24f, size * .12f, size * .12f, size * .06f, size * .26f, ObservatoryPalette.alpha(accent, .20f));
        for (int i = 0; i < 80; i++) {
            float x = (StarArt.hash(i * 3 + 1) + time * .002f * (1 + i % 3)) % 1;
            float glow = .35f + .45f * StarArt.hash(i + 700) + .2f * (float) Math.sin(time * (1 + i % 4) + i);
            r.sdf.circle(x * width, StarArt.hash(i * 7 + 2) * height, size * (.0010f + .0016f * StarArt.hash(i + 300)), ObservatoryPalette.alpha(WHITE, glow));
        }
        SceneShaders.openPlanet(r, width * .90f, height * .22f, size * .10f, -14, 0xFFF4F0FF, 0xFF3A3358, ObservatoryPalette.mix(accent, WHITE, .3f), time);
    }

    private void panel(Renderer2D r, float ui, int accent, float mx, float my, float delta, boolean still) {
        TextRenderer big = r.text.withFont(TextRenderer.Font.HITMARKER), bold = r.text.withFont(TextRenderer.Font.INTER_SEMIBOLD);
        float w = Math.min(width - 24 * ui, 400 * ui), x = (width - w) / 2, top = 14 * ui;
        Leaderboard.Board board = Leaderboard.board();
        big.centered("LEADERBOARD", width / 2f, top, 27 * ui, WHITE);
        String about = board == null || board.total() == 0 ? "Most points in Star Catcher"
                : "Most points in Star Catcher  \u00b7  " + BotUnlock.format(board.total()) + (board.total() == 1 ? " player" : " players");
        r.text.centered(about, width / 2f, top + 32 * ui, 10 * ui, SOFT);

        float y = top + 50 * ui, footer = 81 * ui, h = height - y - footer - 8 * ui;
        r.sdf.shadow(x, y + 3 * ui, w, h, 12 * ui, 12 * ui, 0x66000000);
        r.sdf.roundedRect(x, y, w, h, 12 * ui, 0xB3100E22);
        r.sdf.border(x, y, w, h, 12 * ui, .9f * ui, 0x38FFFFFF);
        rows(r, ui, accent, x, y, w, h, delta, still, board);
        yours(r, ui, accent, x, y + h + 7 * ui, w, board);

        float by = height - 41 * ui, bh = 25 * ui, bw = 150 * ui;
        boolean online = Leaderboard.online(), joined = StarBank.shared();
        if (online) {
            String text = Leaderboard.busy() ? "One moment..." : joined ? "Leave the leaderboard" : "Join the leaderboard";
            button(r, main, width / 2f - bw - 4 * ui, by, bw, bh, ui, text, joined || Leaderboard.busy() ? 0xFF1B1931 : StarArt.GOLD,
                    joined || Leaderboard.busy() ? WHITE : 0xFF17131F, mx, my);
            button(r, close, width / 2f + 4 * ui, by, bw, bh, ui, "Back", 0xFF1B1931, WHITE, mx, my);
        } else {
            java.util.Arrays.fill(main, 0);
            button(r, close, width / 2f - bw / 2, by, bw, bh, ui, "Back", 0xFF1B1931, WHITE, mx, my);
        }
        String note = !Leaderboard.problem().isEmpty() ? Leaderboard.problem()
                : online && !joined ? "Joining shows your Minecraft name, points and best streak to everyone." : "";
        r.text.centered(note, width / 2f, height - 12.5f * ui, 8.5f * ui, Leaderboard.problem().isEmpty() ? SOFT : 0xFFFF8A94);
    }

    private void rows(Renderer2D r, float ui, int accent, float x, float y, float w, float h, float delta, boolean still, Leaderboard.Board board) {
        TextRenderer bold = r.text.withFont(TextRenderer.Font.INTER_SEMIBOLD);
        List<Leaderboard.Row> top = board == null ? List.of() : board.top();
        java.util.Arrays.fill(again, 0);
        if (top.isEmpty()) {
            String line, small;
            if (!Leaderboard.online()) {
                line = "The online leaderboard isn't open yet";
                small = "Your points already count. You can join when it opens.";
            } else if (Leaderboard.busy()) {
                line = "Loading...";
                small = "";
            } else if (board == null) {
                line = "The leaderboard didn't answer";
                small = "Click here to try again.";
                again[0] = x;
                again[1] = y;
                again[2] = w;
                again[3] = h;
            } else {
                line = "Nobody is on the board yet";
                small = "Join and take first place.";
            }
            StarArt.podium(r, x + w / 2, y + h / 2 - 22 * ui, 34 * ui, StarArt.GOLD, .8f);
            bold.centered(line, x + w / 2, y + h / 2 + 4 * ui, 13 * ui, WHITE);
            r.text.centered(small, x + w / 2, y + h / 2 + 22 * ui, 9.5f * ui, SOFT);
            return;
        }
        float pad = 6 * ui, row = ROW * ui, content = top.size() * row;
        listHeight = Math.max(0, content - (h - pad * 2));
        target = Math.clamp(target, 0, listHeight);
        scroll = still ? target : FrameClock.approach(scroll, target, 18, delta);
        try (var clip = r.clips.push(x, y + pad, w, h - pad * 2)) {
            for (int i = 0; i < top.size(); i++) {
                float ry = y + pad + i * row - scroll;
                if (ry + row < y || ry > y + h) continue;
                float in = still ? 1 : FrameClock.smoothStep(Math.clamp((age - .1f - Math.min(i, 12) * .035f) / .3f, 0, 1));
                try (var fade = r.pushOpacity(in)) {
                    row(r, ui, accent, x + pad + (1 - in) * 18 * ui, ry, w - pad * 2, row - 3 * ui, top.get(i));
                }
            }
        }
        if (listHeight > 0) {
            float track = h - pad * 2, thumb = Math.max(20 * ui, track * track / content);
            r.sdf.roundedRect(x + w - 4 * ui, y + pad + (track - thumb) * scroll / listHeight, 2 * ui, thumb, ui, 0xB3FFFFFF);
        }
    }

    private static void row(Renderer2D r, float ui, int accent, float x, float y, float w, float h, Leaderboard.Row row) {
        TextRenderer bold = r.text.withFont(TextRenderer.Font.INTER_SEMIBOLD), big = r.text.withFont(TextRenderer.Font.HITMARKER);
        int medal = row.rank() <= 3 ? MEDALS[row.rank() - 1] : 0;
        int plate = row.you() ? ObservatoryPalette.alpha(accent, .38f) : medal != 0 ? ObservatoryPalette.alpha(medal, .13f) : 0x14FFFFFF;
        r.sdf.roundedRect(x, y, w, h, 7 * ui, plate);
        if (row.you() || medal != 0) r.sdf.border(x, y, w, h, 7 * ui, .9f * ui, row.you() ? ObservatoryPalette.mix(accent, WHITE, .5f) : ObservatoryPalette.alpha(medal, .55f));
        String rank = BotUnlock.format(row.rank());
        if (medal != 0) {
            r.sdf.circle(x + 17 * ui, y + h / 2, 8.5f * ui, medal);
            bold.centeredInBox(rank, x + 7 * ui, y, 20 * ui, h, 11 * ui, 0xFF17131F);
        } else {
            bold.centeredInBox(rank, x + 2 * ui, y, 30 * ui, h, Math.min(11, 30f / rank.length()) * ui, SOFT);
        }
        String points = BotUnlock.format(row.points());
        float size = 13 * ui, pointsWidth = big.measure(points, size).width(), right = x + w - 10 * ui;
        big.draw(points, right - pointsWidth, big.topInBox(y, h, size), size, medal != 0 ? medal : WHITE);
        bold.draw(row.name(), x + 36 * ui, bold.topInBox(y, h, 12 * ui), 12 * ui, WHITE);
        float nameEnd = x + 36 * ui + bold.measure(row.name(), 12 * ui).width();
        if (row.you()) {
            r.text.draw("you", nameEnd + 6 * ui, r.text.topInBox(y, h, 9 * ui), 9 * ui, 0xFFE7E9F5);
            nameEnd += 24 * ui;
        }
        String streak = "best streak " + BotUnlock.format(row.best());
        float streakX = right - 88 * ui - r.text.measure(streak, 9 * ui).width();
        if (streakX > nameEnd + 8 * ui) r.text.draw(streak, streakX, r.text.topInBox(y, h, 9 * ui), 9 * ui, SOFT);
    }

    /** The player's own score, always in view. */
    private void yours(Renderer2D r, float ui, int accent, float x, float y, float w, Leaderboard.Board board) {
        Leaderboard.Row you = board == null || !StarBank.shared() ? null : board.you();
        float h = 24 * ui, pad = 6 * ui;
        if (you != null) {
            row(r, ui, accent, x + pad, y, w - pad * 2, h, you);
            return;
        }
        TextRenderer bold = r.text.withFont(TextRenderer.Font.INTER_SEMIBOLD);
        r.sdf.roundedRect(x + pad, y, w - pad * 2, h, 7 * ui, 0x26FFFFFF);
        StarArt.star(r, x + pad + 17 * ui, y + h / 2, 7 * ui, 0, StarArt.GOLD);
        bold.draw("Your points: " + BotUnlock.format(StarBank.points()), x + pad + 36 * ui, bold.topInBox(y, h, 11.5f * ui), 11.5f * ui, WHITE);
        String streak = "best streak " + BotUnlock.format(StarBank.best());
        r.text.draw(streak, x + w - pad - 10 * ui - r.text.measure(streak, 9 * ui).width(), r.text.topInBox(y, h, 9 * ui), 9 * ui, SOFT);
    }

    private static void button(Renderer2D r, float[] box, float x, float y, float w, float h, float ui, String text, int fill, int ink, float mx, float my) {
        box[0] = x;
        box[1] = y;
        box[2] = w;
        box[3] = h;
        boolean hot = inside(box, mx, my);
        if (hot) r.sdf.shadow(x, y, w, h, h / 2, 9 * ui, ObservatoryPalette.alpha(fill, .8f));
        r.sdf.roundedRect(x, y, w, h, h / 2, hot ? ObservatoryPalette.mix(fill, WHITE, .22f) : fill);
        r.sdf.border(x, y, w, h, h / 2, .9f * ui, hot ? 0xCCFFFFFF : 0x59FFFFFF);
        r.text.withFont(TextRenderer.Font.INTER_SEMIBOLD).centeredInBox(text, x, y, w, h, 11 * ui, ink);
    }

    private static boolean inside(float[] box, double mx, double my) {
        return box[2] > 0 && mx >= box[0] && mx <= box[0] + box[2] && my >= box[1] && my <= box[1] + box[3];
    }

    // ------------------------------------------------------------------ input

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() != InputConstants.MOUSE_BUTTON_LEFT) return super.mouseClicked(event, doubleClick);
        if (inside(close, event.x(), event.y())) {
            UiSounds.play(SaturnSounds.CLICK);
            onClose();
        } else if (inside(main, event.x(), event.y())) {
            if (Leaderboard.busy()) return true;
            UiSounds.play(SaturnSounds.CLICK);
            if (StarBank.shared()) Leaderboard.leave();
            else Leaderboard.join();
        } else if (inside(again, event.x(), event.y())) {
            UiSounds.play(SaturnSounds.CLICK);
            Leaderboard.refresh();
        }
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        target -= (float) vertical * ROW * 2 * Math.max(.6f, Math.min(width / 640f, height / 360f));
        return true;
    }
}
