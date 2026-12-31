package dev.saturnclient.gui.screens;

import static dev.saturnclient.gui.screens.ClickGuiDraw.fitLabel;
import static dev.saturnclient.gui.screens.ClickGuiDraw.mix;

import dev.saturnclient.audio.MenuSounds;
import dev.saturnclient.audio.SaturnSounds;
import dev.saturnclient.audio.UiSounds;
import dev.saturnclient.renderer.HudStyle;
import dev.saturnclient.renderer.Renderer2D;
import dev.saturnclient.renderer.SaturnStyle;
import dev.saturnclient.renderer.TextRenderer;
import dev.saturnclient.renderer.Theme.Backdrop;
import dev.saturnclient.settings.ColorSetting;
import dev.saturnclient.systems.themes.OnlineThemes;
import dev.saturnclient.systems.themes.ThemePictures;
import dev.saturnclient.systems.themes.UserTheme;
import dev.saturnclient.systems.themes.UserThemes;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import org.lwjgl.sdl.SDLDialog;
import org.lwjgl.sdl.SDL_DialogFileCallback;
import org.lwjgl.system.MemoryUtil;
import org.slf4j.LoggerFactory;

import java.awt.Color;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;

/**
 * The Themes page: the player's own themes, the maker that changes one, and the ones other players share. The theme
 * being made is always the one in use, so the menu around the page is its preview.
 */
final class ThemePage {
    private enum Tab {
        MINE("My themes"), MAKER("Maker"), ONLINE("Online");

        final String title;

        Tab(String title) {
            this.title = title;
        }
    }

    private enum Part {
        MAIN("Main"), SECOND("Second"), THIRD("Third"), BASE("Panels"), TEXT("Text");

        final String title;

        Part(String title) {
            this.title = title;
        }

        int of(UserTheme theme) {
            return switch (this) {
                case MAIN -> theme.primary;
                case SECOND -> theme.secondary;
                case THIRD -> theme.tertiary;
                case BASE -> theme.base;
                case TEXT -> theme.text;
            };
        }

        void set(UserTheme theme, int color) {
            switch (this) {
                case MAIN -> theme.primary = color;
                case SECOND -> theme.secondary = color;
                case THIRD -> theme.tertiary = color;
                case BASE -> theme.base = color;
                case TEXT -> theme.text = color;
            }
        }
    }

    private record Target(String id, float x, float y, float w, float h, Runnable action) {
        boolean contains(float px, float py) {
            return px >= x && px < x + w && py >= y && py < y + h;
        }
    }

    private static final float WIDTH = PageStyle.WIDTH, TABS = 34, GAP = 14, CARD = 176, PAD = 16;
    private static final int COLUMNS = 3;
    private static final float CARD_WIDTH = (WIDTH - 8 - GAP * (COLUMNS - 1)) / COLUMNS;
    private static final String[] SCENES = {"Moving light", "Neon city", "Dream", "Hexagons", "Cursed", "Manga", "Black hole", "Last train",
            "High tide", "Lanterns", "Rooftop", "Storm", "Star lake", "Forest", "Volcano", "Sky isles", "Aurora"};
    private static final long SEARCH_DELAY = 350_000_000L;

    private final List<Target> targets = new ArrayList<>();
    private final Map<String, Float> motions = new HashMap<>();
    private final AnimatedInput nameText = new AnimatedInput(), hexText = new AnimatedInput(), searchText = new AnimatedInput();
    private final EditBox name, hex, search;
    private EditBox field;
    /** Set while a field gets its text from the page and not from the player. */
    private boolean filling;

    private Tab tab = Tab.MINE;
    private UserTheme theme;
    private Part part = Part.MAIN;
    /** Hue and saturation are kept apart, since gray and black forget them. */
    private float hue, saturation, brightness;
    private boolean newest;
    private long searchAt;
    private long deleteUntil;
    private String reportAsked = "";
    private long reportUntil;
    private boolean opening;

    private String status = "";
    private boolean error;
    private long statusUntil;

    /** Gets the mouse position while the button stays down, or null. */
    private Runnable drag;
    private float turned = 1;
    private int turnFrom = 1;
    private float listAge;
    private float scroll, scrollTarget, contentHeight, listY, listHeight;
    private boolean drawingList;
    private float pageX, pageY, scale = 1, height, mouseX, mouseY, delta;
    private boolean still;

    ThemePage(Minecraft client) {
        name = box(client, "Theme name", UserTheme.MAX_TITLE, nameText, this::rename);
        hex = box(client, "Color code", 7, hexText, this::typedColor);
        search = box(client, "Search themes", 32, searchText, ignored -> searchAt = System.nanoTime() + SEARCH_DELAY);
    }

    private EditBox box(Minecraft client, String title, int length, AnimatedInput text, Consumer<String> typed) {
        var box = new EditBox(client.font, Component.literal(title));
        box.setMaxLength(length);
        box.setResponder(value -> {
            text.changed(value);
            if (!filling) typed.accept(value);
        });
        return box;
    }

    private void fill(EditBox box, String value) {
        filling = true;
        try {
            box.setValue(value);
        } finally {
            filling = false;
        }
    }

    void open() {
        blur();
        scroll = scrollTarget = 0;
        turned = 1;
        listAge = -.08f;
        if (tab == Tab.MAKER) edit(UserThemes.inUse() ? UserThemes.active() : null);
        else if (tab == Tab.ONLINE) browse(0);
    }

    /** The page or the menu closes. */
    void leave() {
        blur();
        drag = null;
        UserThemes.settle(true);
    }

    // ------------------------------------------------------------------ drawing

    void render(Renderer2D r, float x, float y, float width, float h, float mx, float my, float seconds, boolean reduceMotion) {
        pageX = x;
        pageY = y;
        scale = Math.max(.01f, width / WIDTH);
        height = h / scale;
        mouseX = (mx - x) / scale;
        mouseY = (my - y) / scale;
        delta = seconds;
        still = reduceMotion;
        float step = Math.min(seconds, .05f);
        listAge += step;
        turned = still ? 1 : Math.min(1, turned + step / .3f);
        if (drag != null) drag.run();
        if (searchAt != 0 && System.nanoTime() >= searchAt) browse(0);
        if (tab == Tab.MAKER && (theme == null || !UserThemes.inUse(theme))) {
            // Another theme was picked below the planet meanwhile.
            if (UserThemes.inUse()) edit(UserThemes.active());
            else show(Tab.MINE);
        }
        UserThemes.settle(false);
        targets.clear();
        drawingList = false;
        var pose = r.graphics().pose();
        pose.pushMatrix();
        try {
            pose.translate(x, y);
            pose.scale(scale, scale);
            draw(r);
        } finally {
            pose.popMatrix();
        }
    }

    private void draw(Renderer2D r) {
        float left = 4;
        for (Tab each : Tab.values()) {
            button(r, "theme-tab-" + each, each.title, left, 0, 132, TABS, tab == each ? 1 : 0, () -> {
                if (each == Tab.MAKER) make();
                else show(each);
            });
            left += 142;
        }
        float in = UiFx.out(turned);
        var pose = r.graphics().pose();
        pose.pushMatrix();
        pose.translate(turnFrom * (1 - in) * 48, 0);
        try (var fade = r.pushOpacity(in)) {
            switch (tab) {
                case MINE -> drawMine(r, TABS + GAP);
                case MAKER -> drawMaker(r, TABS + GAP);
                case ONLINE -> drawOnline(r, left + 10, TABS + GAP);
            }
        } finally {
            pose.popMatrix();
        }
        if (!status.isEmpty() && System.nanoTime() < statusUntil) drawStatus(r);
    }

    private void drawMine(Renderer2D r, float top) {
        List<UserTheme> themes = List.copyOf(UserThemes.all());
        button(r, "theme-new", "New theme", WIDTH - 4 - 132, 0, 132, TABS, 0, this::create);
        if (themes.isEmpty()) {
            float y = top + (height - top) * .30f;
            bold(r).centered("Make your own theme", WIDTH / 2, y, 18, SaturnStyle.text());
            r.text.centered("Pick the colors, the background and the sounds. The whole menu changes while you do.", WIDTH / 2, y + 27, 12, SaturnStyle.muted());
            button(r, "theme-first", "Start with the theme I use now", WIDTH / 2 - 130, y + 56, 260, 36, 1, this::create);
            button(r, "theme-look", "See what others made", WIDTH / 2 - 130, y + 100, 260, 36, 0, () -> show(Tab.ONLINE));
            return;
        }
        beginList(top, themes.size(), 0);
        try (var clip = r.clips.push(0, listY, WIDTH, listHeight)) {
            for (int i = 0; i < themes.size(); i++) {
                UserTheme each = themes.get(i);
                float x = cardX(i), y = cardY(i);
                if (y + CARD < listY || y > listY + listHeight) continue;
                try (var fade = r.pushOpacity(arrive(i))) {
                    boolean used = UserThemes.inUse(each);
                    String id = "theme-own-" + each.id;
                    card(r, id, each, each.hasPicture() ? ThemePictures.small(each) : null, x, y, used);
                    String by = !each.author.isEmpty() ? "by " + each.author : each.online.isEmpty() ? "Only on this PC" : "Shared online";
                    title(r, each.title, by, x, y, CARD_WIDTH);
                    float half = (CARD_WIDTH - PAD * 2 - 8) / 2, by1 = y + CARD - 42;
                    button(r, id + "-use", used ? "In use" : "Use", x + PAD, by1, half, 30, used ? 0 : 1, () -> use(each));
                    button(r, id + "-edit", "Edit", x + PAD + half + 8, by1, half, 30, 0, () -> {
                        UserThemes.use(each);
                        edit(each);
                        turnTo(Tab.MAKER);
                    });
                }
            }
        }
        drawingList = false;
    }

    private void drawOnline(Renderer2D r, float left, float top) {
        input(r, search, searchText, "Search by name or player", "theme-search", left, 0, 260, TABS);
        if (!OnlineThemes.online()) {
            empty(r, top, "Online themes aren't open yet", "Your own themes are saved on this PC.");
            return;
        }
        button(r, "theme-newest", "Newest", WIDTH - 4 - 92, 0, 92, TABS, newest ? 1 : 0, () -> sort(true));
        button(r, "theme-popular", "Most used", WIDTH - 4 - 92 - 8 - 92, 0, 92, TABS, newest ? 0 : 1, () -> sort(false));
        var page = OnlineThemes.page();
        List<OnlineThemes.Entry> entries = page == null ? List.of() : page.entries();
        beginList(top, entries.size(), 40);
        if (entries.isEmpty()) {
            if (OnlineThemes.listing()) empty(r, top, "Loading...", "");
            else if (page == null) empty(r, top, OnlineThemes.problem().isEmpty() ? "No answer" : OnlineThemes.problem(), "Press Enter in the search to try again.");
            else if (search.getValue().isBlank()) empty(r, top, "No shared themes yet", "Make one and be the first.");
            else empty(r, top, "No themes found", "Try another name.");
        }
        try (var clip = r.clips.push(0, listY, WIDTH, listHeight)) {
            for (int i = 0; i < entries.size(); i++) {
                OnlineThemes.Entry each = entries.get(i);
                float x = cardX(i), y = cardY(i);
                if (y + CARD < listY || y > listY + listHeight) continue;
                try (var fade = r.pushOpacity(arrive(i))) {
                    String id = "theme-online-" + each.id();
                    card(r, id, each.look(), each.look().hasPicture() ? OnlineThemes.small(each) : null, x, y, false);
                    title(r, each.title(), "by " + each.author() + "  \u00b7  " + String.format(Locale.ROOT, "%,d", each.loads()) + (each.loads() == 1 ? " player" : " players"), x, y, CARD_WIDTH);
                    float w = CARD_WIDTH - PAD * 2;
                    if (each.author().equalsIgnoreCase(Minecraft.getInstance().getUser().getName())) {
                        button(r, id + "-mine", "This one is yours", x + PAD, y + CARD - 42, w, 30, 3, () -> { });
                        continue;
                    }
                    button(r, id + "-add", "Add and use", x + PAD, y + CARD - 42, w - 86, 30, OnlineThemes.working() ? 3 : 1, () -> {
                        say("Adding " + each.title() + "...", false);
                        OnlineThemes.add(each, this::say);
                    });
                    boolean done = OnlineThemes.reported(each), sure = reportAsked.equals(each.id()) && System.nanoTime() < reportUntil;
                    button(r, id + "-report", done ? "Reported" : sure ? "Sure?" : "Report", x + PAD + w - 78, y + CARD - 42, 78, 30, done ? 3 : sure ? 2 : 0, () -> {
                        if (sure) {
                            OnlineThemes.report(each, this::say);
                        } else {
                            reportAsked = each.id();
                            reportUntil = System.nanoTime() + 4_000_000_000L;
                        }
                    });
                }
            }
        }
        drawingList = false;
        if (page == null) return;
        float y = height - 34, middle = WIDTH / 2;
        bold(r).centeredInBox(page.number() + 1 + " / " + page.count(), middle - 50, y, 100, 30, 12, SaturnStyle.text());
        arrow(r, "theme-page-back", middle - 80, y, false, page.number() > 0, () -> browse(page.number() - 1));
        arrow(r, "theme-page-next", middle + 50, y, true, page.number() + 1 < page.count(), () -> browse(page.number() + 1));
    }

    /** A card with a small view of the menu in the colors of the theme. */
    private void card(Renderer2D r, String id, UserTheme look, ThemePictures.Picture picture, float x, float y, boolean used) {
        float hover = motion(id, over(x, y, CARD_WIDTH, CARD) && over(0, listY, WIDTH, listHeight));
        PageStyle.card(r, x, y, CARD_WIDTH, CARD, hover);
        if (used) r.sdf.border(x, y, CARD_WIDTH, CARD, PageStyle.CARD_RADIUS, 1.4f, SaturnStyle.accent());
        float vx = x + 8, vy = y + 8, vw = CARD_WIDTH - 16, vh = 76;
        scene(r, look, picture, vx, vy, vw, vh);
        // A planet with its ring, a panel and a switch, like the menu itself.
        float px = vx + vw * .27f, py = vy + vh / 2, radius = 17 + hover;
        for (int i = 0; i < 24; i++) {
            float a = i / 24f * (float) Math.PI * 2, b = (i + 1) / 24f * (float) Math.PI * 2;
            if (Math.sin((a + b) / 2) < 0) ring(r, px, py, radius * 1.85f, a, b, SaturnStyle.alpha(look.secondary, .7f));
        }
        r.sdf.gradientRoundedRect(px - radius, py - radius, radius * 2, radius * 2, radius, SaturnStyle.mix(look.primary, 0xFFFFFFFF, .35f), look.primary,
                SaturnStyle.mix(look.base, look.primary, .35f), look.primary);
        for (int i = 0; i < 24; i++) {
            float a = i / 24f * (float) Math.PI * 2, b = (i + 1) / 24f * (float) Math.PI * 2;
            if (Math.sin((a + b) / 2) >= 0) ring(r, px, py, radius * 1.85f, a, b, look.secondary);
        }
        float bx = vx + vw * .54f, bw = vw * .41f;
        r.sdf.roundedRect(bx, vy + 10, bw, vh - 20, 6, SaturnStyle.alpha(look.base, .82f));
        r.sdf.border(bx, vy + 10, bw, vh - 20, 6, 1, SaturnStyle.alpha(look.text, .22f));
        int[] colors = {look.primary, look.secondary, look.tertiary};
        for (int i = 0; i < 3; i++) {
            float ry = vy + 21 + i * 15;
            r.sdf.roundedRect(bx + 10, ry, bw * (.46f - .07f * i), 4, 2, SaturnStyle.alpha(look.text, .85f));
            r.sdf.roundedRect(bx + bw - 28, ry - 2, 18, 8, 4, colors[i]);
            r.sdf.circle(bx + bw - 14, ry + 2, 2.8f, 0xFFFFFFFF);
        }
    }

    private static void ring(Renderer2D r, float x, float y, float radius, float a, float b, int color) {
        float tilt = -.32f, c = (float) Math.cos(tilt), s = (float) Math.sin(tilt);
        float ax = (float) Math.cos(a) * radius, ay = (float) Math.sin(a) * radius * .3f, bx = (float) Math.cos(b) * radius, by = (float) Math.sin(b) * radius * .3f;
        r.sdf.roundLine(x + ax * c - ay * s, y + ax * s + ay * c, x + bx * c - by * s, y + bx * s + by * c, 2.2f, color);
    }

    /** The background of a theme in a small box: its picture, or a sky in its colors. */
    private static void scene(Renderer2D r, UserTheme look, ThemePictures.Picture picture, float x, float y, float w, float h) {
        if (picture != null) {
            float across = Math.min(1, w / h * picture.height() / picture.width()), down = Math.min(1, h / w * picture.width() / picture.height());
            r.textures.roundedPicture(picture.texture(), x, y, w, h, 7, (1 - across) / 2, (1 - down) / 2, (1 + across) / 2, (1 + down) / 2, -1);
        } else {
            boolean plain = look.scene == Backdrop.NONE;
            int top = SaturnStyle.mix(look.base, look.secondary, plain ? .10f : .16f), bottom = SaturnStyle.mix(look.base, look.primary, plain ? .22f : .48f);
            r.sdf.gradientRoundedRect(x, y, w, h, 7, top, bottom, SaturnStyle.mix(look.base, look.tertiary, plain ? .22f : .48f), top);
            if (!plain) for (int i = 0; i < 22; i++) {
                float sx = x + 6 + (i * 71 % 97) / 97f * (w - 12), sy = y + 5 + (i * 37 % 61) / 61f * (h - 10);
                r.sdf.circle(sx, sy, .6f + i % 3 * .3f, SaturnStyle.alpha(0xFFFFFFFF, .35f + i % 4 * .15f));
            }
        }
        if (look.dim > 0) r.sdf.roundedRect(x, y, w, h, 7, SaturnStyle.alpha(look.base, look.dim));
        r.sdf.border(x, y, w, h, 7, 1, 0x26FFFFFF);
    }

    private void title(Renderer2D r, String title, String by, float x, float y, float w) {
        TextRenderer bold = bold(r);
        bold.draw(fitLabel(bold, title, 14, w - PAD * 2), x + PAD, y + 93, 14, SaturnStyle.text());
        r.text.draw(fitLabel(r, by, 10.5f, w - PAD * 2), x + PAD, y + 113, 10.5f, SaturnStyle.muted());
    }

    // ------------------------------------------------------------------ the maker

    private void drawMaker(Renderer2D r, float top) {
        if (theme == null) return;
        float gap = 14, colW = 392, x = 4, inner = colW - 36;

        // ---- Name and colors.
        float bottom = height - 4;
        PageStyle.card(r, x, top, colW, bottom - top, 0);
        float px = x + 18, y = top + 14;
        heading(r, "Name", theme.author.isEmpty() ? "" : "made by " + theme.author, px, y, inner);
        input(r, name, nameText, "Name your theme", "theme-name", px, y + 18, inner, 32);
        y += 62;
        heading(r, "Colors", "", px, y, inner);
        float cell = (inner - 8 * 4) / 5;
        for (Part each : Part.values()) {
            float cx = px + each.ordinal() * (cell + 8), hover = target("theme-part-" + each, cx, y + 18, cell, 48, () -> pick(each));
            float lit = motion("theme-part-lit-" + each, part == each);
            int color = each.of(theme);
            r.sdf.roundedRect(cx, y + 18, cell, 48, 8, PageStyle.glow(0x10, 0x26, Math.max(hover, lit)));
            r.sdf.border(cx, y + 18, cell, 48, 8, 1 + .5f * lit, mix(PageStyle.glow(0x22, 0x55, hover), SaturnStyle.accent(), lit));
            float dot = 9 + hover;
            r.sdf.circle(cx + cell / 2, y + 34, dot + 1.2f, 0x55FFFFFF);
            r.sdf.circle(cx + cell / 2, y + 34, dot, color);
            r.text.centered(each.title, cx + cell / 2, y + 48, 10, lit > .5f ? 0xFFFFFFFF : SaturnStyle.muted());
        }
        y += 78;
        float fieldH = Math.max(60, bottom - y - 130), fieldY = y;
        r.colorField(px, fieldY, inner, fieldH, 8, ColorSetting.rgb(hue, 1, 1));
        target("theme-field", px, fieldY, inner, fieldH, () -> drag(() -> {
            saturation = Math.clamp((mouseX - px) / inner, 0, 1);
            brightness = Math.clamp(1 - (mouseY - fieldY) / fieldH, 0, 1);
            mixed();
        }));
        float cx = Math.clamp(px + saturation * inner, px + 6, px + inner - 6), cy = Math.clamp(fieldY + (1 - brightness) * fieldH, fieldY + 6, fieldY + fieldH - 6);
        r.sdf.circle(cx, cy, 8, 0x66000000);
        r.sdf.circle(cx, cy, 6.6f, 0xFFFFFFFF);
        r.sdf.circle(cx, cy, 5, part.of(theme));
        y = fieldY + fieldH + 10;
        r.hueBar(px, y, inner, 12);
        target("theme-hue", px, y - 4, inner, 20, () -> drag(() -> {
            hue = Math.clamp((mouseX - px) / inner, 0, .9999f);
            // A gray has no hue to see, so moving the bar gives it some color.
            if (saturation < .04f) saturation = .5f;
            if (brightness < .08f && part != Part.BASE) brightness = 1;
            mixed();
        }));
        float hx = Math.clamp(px + hue * inner, px + 4, px + inner - 4);
        r.sdf.roundedRect(hx - 4, y - 3, 8, 18, 4, 0x66000000);
        r.sdf.roundedRect(hx - 3, y - 2, 6, 16, 3, 0xFFFFFFFF);
        y += 26;
        input(r, hex, hexText, "#8b3dff", "theme-hex", px, y, 104, 30);
        button(r, "theme-surprise", "Surprise me", px + 112, y, inner - 112, 30, 0, this::surprise);
        y += 40;
        r.text.draw("Main colors buttons and lights, Second the ring and details.", px, y, 10.5f, SaturnStyle.muted());
        r.text.draw("Your HUD and the Saturn cape follow the theme too.", px, y + 15, 10.5f, SaturnStyle.muted());

        // ---- Background.
        float rx = x + colW + gap, rw = WIDTH - 4 - rx, ri = rw - 36;
        // The picture box takes what is left, so that both columns end on the same line.
        float boxH = Math.clamp(bottom - top - 146 - 104 - gap * 2 - 162, 80, 190), backH = 162 + boxH;
        float qx = rx + 18;
        PageStyle.card(r, rx, top, rw, backH, 0);
        y = top + 14;
        heading(r, "Background", "Scenes are drawn in your colors", qx, y, ri);
        float tile = (ri - 6 * 5) / 6, sy = y + 18;
        for (int i = 0; i < SCENES.length; i++) {
            Backdrop each = Backdrop.values()[i];
            chip(r, "theme-scene-" + each, SCENES[i], theme.scene == each, qx + i % 6 * (tile + 6), sy + i / 6 * 30, tile, 24, () -> scene(each));
        }
        chip(r, "theme-scene-own", opening ? "Loading..." : "My picture", theme.hasPicture(), qx + 5 * (tile + 6), sy + 60, tile, 24, this::myPicture);
        y = sy + 100;
        // Where a picture goes, and what is there now.
        float boxW = Math.min(ri * .46f, boxH * 16 / 9);
        float boxHover = target("theme-picture", qx, y, boxW, boxH, this::choose);
        ThemePictures.Picture small = theme.picture > 0 ? ThemePictures.small(theme) : null;
        if (small != null) {
            float across = Math.min(1, boxW / boxH * small.height() / small.width()), down = Math.min(1, boxH / boxW * small.width() / small.height());
            r.textures.roundedPicture(small.texture(), qx, y, boxW, boxH, 8, (1 - across) / 2, (1 - down) / 2, (1 + across) / 2, (1 + down) / 2, theme.hasPicture() ? -1 : 0xFF777777);
            if (boxHover > .01f) {
                r.sdf.roundedRect(qx, y, boxW, boxH, 8, SaturnStyle.alpha(0xFF000000, .55f * boxHover));
                try (var fade = r.pushOpacity(boxHover)) {
                    bold(r).centeredInBox("Change picture", qx, y, boxW, boxH, 11, 0xFFFFFFFF);
                }
            }
        } else {
            r.sdf.roundedRect(qx, y, boxW, boxH, 8, PageStyle.glow(0x0C, 0x22, boxHover));
            bold(r).centered("Choose a picture", qx + boxW / 2, y + boxH / 2 - 15, 11.5f, SaturnStyle.text());
            r.text.centered("or drop one on this window", qx + boxW / 2, y + boxH / 2 + 4, 10, SaturnStyle.muted());
        }
        r.sdf.border(qx, y, boxW, boxH, 8, 1, PageStyle.glow(0x33, 0x88, boxHover));
        float ox = qx + boxW + 18, ow = ri - boxW - 18;
        boolean behind = theme.scene != Backdrop.NONE;
        slider(r, "theme-dim", "Darken", Math.round(theme.dim * 100) + "%", theme.dim / UserTheme.MAX_DIM, ox, y, ow, behind, v -> theme.dim = Math.round(v * UserTheme.MAX_DIM * 100) / 100f);
        if (theme.hasPicture()) {
            float hover = target("theme-drift", ox, y + 42, ow, 22, () -> {
                theme.drift = !theme.drift;
                UserThemes.changed();
            });
            tick(r, ox, y + 45, theme.drift, hover);
            r.text.draw("Let the picture move slowly", ox + 24, r.text.topInBox(y + 42, 22, 11.5f), 11.5f, SaturnStyle.text());
            button(r, "theme-colors", "Take colors from the picture", ox, y + 68, ow, 28, 0, this::fromPicture);
        } else {
            String note = theme.scene == Backdrop.NONE ? "Shows the game behind the menu, with light in your colors." : "The scene moves and fills the whole screen.";
            r.text.draw(fitLabel(r, note, 11, ow), ox, y + 50, 11, SaturnStyle.muted());
        }

        // ---- Sounds.
        float soundY = top + backH + gap, soundH = 146;
        PageStyle.card(r, rx, soundY, rw, soundH, 0);
        y = soundY + 14;
        heading(r, "Menu sounds", "Click a set to hear it", qx, y, ri);
        MenuSounds[] sets = MenuSounds.values();
        float setW = (ri - 6 * (sets.length - 1)) / sets.length;
        for (MenuSounds each : sets) {
            chip(r, "theme-sounds-" + each, each.title, theme.sounds == each, qx + each.ordinal() * (setW + 6), y + 18, setW, 26, () -> sounds(each));
        }
        float half = (ri - 24) / 2;
        boolean loud = theme.sounds != MenuSounds.SILENT;
        float range = UserTheme.MAX_PITCH - UserTheme.MIN_PITCH;
        slider(r, "theme-pitch", "Pitch", Math.round(theme.pitch * 100) + "%", (theme.pitch - UserTheme.MIN_PITCH) / range, qx, y + 60, half, loud,
                v -> theme.pitch = Math.round((UserTheme.MIN_PITCH + v * range) * 100) / 100f);
        slider(r, "theme-volume", "Volume", Math.round(theme.volume * 100) + "%", theme.volume, qx + half + 24, y + 60, half, loud, v -> theme.volume = Math.round(v * 100) / 100f);
        r.text.draw("Volume works on top of Minecraft's own sound settings.", qx, y + 106, 10.5f, SaturnStyle.muted());

        // ---- Sharing and the rest.
        y = soundY + soundH + gap;
        float restH = Math.max(76, bottom - y);
        PageStyle.card(r, rx, y, rw, restH, 0);
        float buttons = y + restH - 42;
        boolean own = theme.author.isEmpty(), shared = !theme.online.isEmpty(), busy = OnlineThemes.working();
        String note = !own ? "This one was made by " + theme.author + ". Only they can share it."
                : shared ? "Online for every Saturn player, with your Minecraft name. Update it to send your changes."
                : "Share it with every Saturn player. Shows your Minecraft name and the picture, if it has one.";
        r.text.draw(fitLabel(r, note, 11, ri), qx, y + 14, 11, SaturnStyle.muted());
        float bw = (ri - 8 * 3) / 4;
        boolean canShare = own && !busy && OnlineThemes.online() && ready();
        button(r, "theme-share", busy ? "Sending..." : shared ? "Update online" : "Share online", qx, buttons, bw, 30, canShare ? 1 : 3, this::share);
        if (shared && own) {
            button(r, "theme-unshare", "Stop sharing", qx + bw + 8, buttons, bw, 30, busy ? 3 : 0, () -> OnlineThemes.stopSharing(theme, this::say));
        } else {
            button(r, "theme-copy", "Duplicate", qx + bw + 8, buttons, bw, 30, 0, () -> {
                UserTheme copy = UserThemes.duplicate(theme);
                if (copy == null) {
                    say("You have " + UserThemes.MAX + " themes. Delete one first.", true);
                    return;
                }
                UserThemes.use(copy);
                edit(copy);
                say("This is the copy now", false);
            });
        }
        boolean sure = System.nanoTime() < deleteUntil;
        button(r, "theme-delete", sure ? "Really delete?" : "Delete", qx + (bw + 8) * 2, buttons, bw, 30, 2, () -> {
            if (sure) delete();
            else deleteUntil = System.nanoTime() + 6_000_000_000L;
        });
        button(r, "theme-done", "Done", qx + (bw + 8) * 3, buttons, bw, 30, 0, () -> show(Tab.MINE));
    }

    private void slider(Renderer2D r, String id, String title, String value, float at, float x, float y, float w, boolean on, Consumer<Float> set) {
        try (var fade = r.pushOpacity(on ? 1 : .4f)) {
            r.text.draw(title, x, y, 11.5f, SaturnStyle.text());
            r.text.draw(value, x + w - r.text.measure(value, 11).width(), y, 11, SaturnStyle.muted());
            float hover = 0, line = y + 25;
            if (on) hover = target(id, x - 4, line - 10, w + 8, 20, () -> drag(() -> {
                float now = Math.clamp((mouseX - x) / w, 0, 1);
                set.accept(now);
                UiSounds.slide(id, now);
                UserThemes.changed();
            }));
            float knob = x + Math.clamp(at, 0, 1) * w;
            r.sdf.roundedRect(x, line - 2, w, 4, 2, 0x26FFFFFF);
            r.sdf.roundedRect(x, line - 2, Math.max(4, knob - x), 4, 2, SaturnStyle.accent());
            r.sdf.circle(knob, line, 6 + hover, 0xFFFFFFFF);
            r.sdf.circle(knob, line, 3 + .5f * hover, SaturnStyle.accent());
        }
    }

    // ------------------------------------------------------------------ small parts

    private void heading(Renderer2D r, String text, String note, float x, float y, float w) {
        bold(r).draw(text, x, y, 12, SaturnStyle.text());
        r.text.draw(note, x + w - r.text.measure(note, 10.5f).width(), y + 1, 10.5f, SaturnStyle.muted());
    }

    private void input(Renderer2D r, EditBox box, AnimatedInput text, String hint, String id, float x, float y, float w, float h) {
        float hover = target(id, x, y, w, h, () -> focus(box));
        boolean typing = field == box;
        r.sdf.roundedRect(x, y, w, h, 8, mix(0x12FFFFFF, 0x1EFFFFFF, hover));
        r.sdf.border(x, y, w, h, 8, 1, typing ? SaturnStyle.accent() : 0x2BFFFFFF);
        text.draw(r, box, hint, typing, x + 12, y + 3, w - 22, h - 6, SaturnStyle.accent(), delta);
    }

    /** Kind: 0 normal, 1 the main choice, 2 removes something, 3 switched off. */
    private void button(Renderer2D r, String id, String text, float x, float y, float w, float h, int kind, Runnable action) {
        float hover = kind == 3 ? 0 : listTarget(id, x, y, w, h, action);
        if (kind < 2) {
            PageStyle.button(r, text, x, y, w, h, hover, kind == 1);
            return;
        }
        r.sdf.roundedRect(x, y, w, h, PageStyle.BUTTON_RADIUS, kind == 2 ? mix(0x14FFFFFF, SaturnStyle.danger(), .15f + .85f * hover) : 0x0CFFFFFF);
        r.sdf.border(x, y, w, h, PageStyle.BUTTON_RADIUS, 1, kind == 2 ? SaturnStyle.alpha(SaturnStyle.danger(), .6f) : 0x16FFFFFF);
        bold(r).centeredInBox(text, x, y, w, h, 11, kind == 2 ? 0xFFFFFFFF : SaturnStyle.alpha(SaturnStyle.muted(), .55f));
    }

    private void chip(Renderer2D r, String id, String text, boolean chosen, float x, float y, float w, float h, Runnable action) {
        float hover = target(id, x, y, w, h, action), lit = motion(id + "-lit", chosen);
        int accent = SaturnStyle.accent();
        r.sdf.roundedRect(x, y, w, h, 7, mix(PageStyle.glow(0x10, 0x2A, hover), accent, lit));
        r.sdf.border(x, y, w, h, 7, 1, mix(PageStyle.glow(0x1E, 0x55, hover), accent, lit));
        int rest = SaturnStyle.mix(0xFFC4C6D4, 0xFFFFFFFF, hover);
        r.text.centeredInBox(fitLabel(r, text, 10.5f, w - 6), x, y, w, h, 10.5f, SaturnStyle.mix(rest, HudStyle.on(accent), lit));
    }

    private void tick(Renderer2D r, float x, float y, boolean on, float hover) {
        r.sdf.roundedRect(x, y, 16, 16, 5, on ? SaturnStyle.accent() : mix(0x12FFFFFF, 0x30FFFFFF, hover));
        r.sdf.border(x, y, 16, 16, 5, 1, on ? SaturnStyle.accent() : 0x33FFFFFF);
        if (!on) return;
        int ink = HudStyle.on(SaturnStyle.accent());
        r.sdf.roundLine(x + 4.5f, y + 8.2f, x + 7, y + 10.8f, 1.7f, ink);
        r.sdf.roundLine(x + 7, y + 10.8f, x + 11.6f, y + 5.4f, 1.7f, ink);
    }

    private void arrow(Renderer2D r, String id, float x, float y, boolean next, boolean can, Runnable action) {
        button(r, id, "", x, y, 30, 30, can ? 0 : 3, action);
        float middle = x + 15, tip = next ? 2.5f : -2.5f;
        int color = can ? SaturnStyle.text() : SaturnStyle.alpha(SaturnStyle.muted(), .4f);
        r.sdf.roundLine(middle - tip, y + 10, middle + tip, y + 15, 1.7f, color);
        r.sdf.roundLine(middle + tip, y + 15, middle - tip, y + 20, 1.7f, color);
    }

    private void empty(Renderer2D r, float top, String title, String hint) {
        float y = top + (height - top) * .36f;
        bold(r).centered(title, WIDTH / 2, y, 16, SaturnStyle.text());
        r.text.centered(hint, WIDTH / 2, y + 24, 12, SaturnStyle.muted());
    }

    private void drawStatus(Renderer2D r) {
        String text = fitLabel(r, status, 12, WIDTH / 2 - 130);
        float w = r.text.measure(text, 12).width() + 28, x = tab == Tab.ONLINE ? 4 : tab == Tab.MAKER ? WIDTH - 4 - w : (WIDTH - w) / 2, y = tab == Tab.MAKER ? 4 : height - 32;
        r.sdf.roundedRect(x, y, w, 26, 8, SaturnStyle.mix(SaturnStyle.panelInset(), error ? SaturnStyle.danger() : SaturnStyle.accent(), .3f));
        r.sdf.border(x, y, w, 26, 8, 1, error ? SaturnStyle.danger() : SaturnStyle.accent());
        r.text.centeredInBox(text, x, y, w, 26, 12, 0xFFFFFFFF);
    }

    private static TextRenderer bold(Renderer2D r) {
        return PageStyle.semibold(r);
    }

    // ------------------------------------------------------------------ layout and pointer

    private void beginList(float top, int cards, float below) {
        drawingList = true;
        listY = top;
        listHeight = Math.max(0, height - top - below);
        contentHeight = (cards + COLUMNS - 1) / COLUMNS * (CARD + GAP) - GAP + 2;
        scrollTarget = Math.clamp(scrollTarget, 0, maxScroll());
        scroll = still ? scrollTarget : scroll + (scrollTarget - scroll) * (1 - (float) Math.exp(-18 * Math.min(delta, .1f)));
        scroll = Math.clamp(scroll, 0, maxScroll());
    }

    private float maxScroll() {
        return Math.max(0, contentHeight - listHeight);
    }

    private static float cardX(int i) {
        return 4 + i % COLUMNS * (CARD_WIDTH + GAP);
    }

    private float cardY(int i) {
        float late = 1 - arrive(i);
        return listY + 1 + i / COLUMNS * (CARD + GAP) - scroll + 14 * late * late;
    }

    /** Cards come in one after the other when the page opens. */
    private float arrive(int i) {
        return still ? 1 : UiFx.out((listAge - Math.min(i, 11) * .035f) / .28f);
    }

    private float target(String id, float x, float y, float w, float h, Runnable action) {
        var target = new Target(id, x, y, w, h, action);
        targets.add(target);
        return motion(id, target.contains(mouseX, mouseY));
    }

    /** Like target, but while cards are drawn only the part inside the scrolling list can be clicked. */
    private float listTarget(String id, float x, float y, float w, float h, Runnable action) {
        if (!drawingList) return target(id, x, y, w, h, action);
        float from = Math.max(y, listY), to = Math.min(y + h, listY + listHeight);
        return to <= from ? motion(id, false) : target(id, x, from, w, to - from, action);
    }

    private float motion(String id, boolean on) {
        float now = motions.getOrDefault(id, 0f);
        now = still ? on ? 1 : 0 : now + ((on ? 1 : 0) - now) * (1 - (float) Math.exp(-18 * Math.min(delta, .1f)));
        motions.put(id, now);
        return now;
    }

    private boolean over(float x, float y, float w, float h) {
        return mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
    }

    private Target at(float screenX, float screenY) {
        float px = (screenX - pageX) / scale, py = (screenY - pageY) / scale;
        for (int i = targets.size() - 1; i >= 0; i--) if (targets.get(i).contains(px, py)) return targets.get(i);
        return null;
    }

    /** Names the control under the cursor for hover and click sounds, or null. */
    String targetAt(float screenX, float screenY) {
        Target target = at(screenX, screenY);
        return target == null ? null : target.id;
    }

    void click(float screenX, float screenY) {
        Target target = at(screenX, screenY);
        blur();
        if (target != null) target.action.run();
    }

    private void drag(Runnable follow) {
        drag = follow;
        follow.run();
    }

    boolean dragging() {
        return drag != null;
    }

    void release() {
        drag = null;
    }

    void scroll(double amount) {
        if (tab != Tab.MAKER) scrollTarget = Math.clamp(scrollTarget - (float) amount * 60, 0, maxScroll());
    }

    // ------------------------------------------------------------------ what the controls do

    private void show(Tab next) {
        if (tab == next) {
            if (next == Tab.ONLINE) browse(0);
            return;
        }
        turnTo(next);
        if (next == Tab.ONLINE) browse(0);
    }

    private void turnTo(Tab next) {
        blur();
        drag = null;
        turnFrom = next.ordinal() > tab.ordinal() ? 1 : -1;
        turned = 0;
        listAge = -.05f;
        scroll = scrollTarget = 0;
        deleteUntil = 0;
        tab = next;
    }

    /** The Maker tab: goes on with the own theme in use, or starts a new one. */
    private void make() {
        if (tab == Tab.MAKER) return;
        if (!UserThemes.inUse()) {
            create();
            return;
        }
        edit(UserThemes.active());
        turnTo(Tab.MAKER);
    }

    void create() {
        UserTheme fresh = UserThemes.create();
        if (fresh == null) {
            say("You have " + UserThemes.MAX + " themes. Delete one first.", true);
            return;
        }
        edit(fresh);
        if (tab != Tab.MAKER) turnTo(Tab.MAKER);
        focus(name);
    }

    private void edit(UserTheme next) {
        theme = next;
        deleteUntil = 0;
        if (next == null) return;
        fill(name, next.title);
        pick(Part.MAIN);
    }

    private void use(UserTheme each) {
        if (UserThemes.inUse(each)) return;
        UserThemes.use(each);
        UiFx.wave(pageX + mouseX * scale, pageY + mouseY * scale, 260 * scale, each.primary);
    }

    private void delete() {
        String title = theme.title;
        boolean shared = !theme.online.isEmpty() && theme.author.isEmpty();
        UserTheme gone = theme;
        if (shared) OnlineThemes.stopSharing(gone, (text, failed) -> say(failed ? "The online copy of " + title + " is still there. " + text : "Deleted " + title, failed));
        UserThemes.delete(gone);
        theme = null;
        show(Tab.MINE);
        if (!shared) say("Deleted " + title, false);
    }

    private boolean ready() {
        return theme.title.length() >= UserTheme.MIN_TITLE;
    }

    private void share() {
        say((theme.online.isEmpty() ? "Putting " : "Updating ") + theme.title + "...", false);
        OnlineThemes.share(theme, this::say);
    }

    private void rename(String typed) {
        if (theme == null) return;
        String clean = UserTheme.clean(typed);
        if (clean.isEmpty() || clean.equals(theme.title)) return;
        theme.title = clean;
        UserThemes.changed();
    }

    private void pick(Part next) {
        part = next;
        read(next.of(theme));
    }

    /** Puts the picker on a color. */
    private void read(int color) {
        float[] hsb = Color.RGBtoHSB(color >> 16 & 255, color >> 8 & 255, color & 255, null);
        if (hsb[1] > .01f && hsb[2] > .01f) hue = hsb[0];
        if (hsb[2] > .01f) saturation = hsb[1];
        brightness = hsb[2];
        fill(hex, UserTheme.hex(color));
    }

    /** The picker moved. */
    private void mixed() {
        int color = 0xFF000000 | Color.HSBtoRGB(hue, saturation, brightness);
        if (color == part.of(theme)) return;
        part.set(theme, color);
        fill(hex, UserTheme.hex(color));
        UiSounds.slide(part, (hue + saturation + brightness) % 1);
        UserThemes.changed();
    }

    private void typedColor(String typed) {
        String digits = typed.startsWith("#") ? typed.substring(1) : typed;
        if (theme == null || !digits.matches("[0-9a-fA-F]{6}")) return;
        int color = 0xFF000000 | Integer.parseInt(digits, 16);
        part.set(theme, color);
        float[] hsb = Color.RGBtoHSB(color >> 16 & 255, color >> 8 & 255, color & 255, null);
        hue = hsb[0];
        saturation = hsb[1];
        brightness = hsb[2];
        UserThemes.changed();
    }

    /** Three colors that go together, on a dark base with a hint of the first. */
    private void surprise() {
        var random = ThreadLocalRandom.current();
        float first = random.nextFloat();
        float[] steps = switch (random.nextInt(4)) {
            case 0 -> new float[] {.08f, .16f};
            case 1 -> new float[] {.42f, .55f};
            case 2 -> new float[] {.33f, .66f};
            default -> new float[] {-.1f, .5f};
        };
        theme.primary = 0xFF000000 | Color.HSBtoRGB(first, .45f + random.nextFloat() * .4f, 1);
        theme.secondary = 0xFF000000 | Color.HSBtoRGB(first + steps[0], .35f + random.nextFloat() * .45f, 1);
        theme.tertiary = 0xFF000000 | Color.HSBtoRGB(first + steps[1], .4f + random.nextFloat() * .4f, .95f);
        theme.base = 0xFF000000 | Color.HSBtoRGB(first, .5f, .06f);
        theme.text = 0xFF000000 | Color.HSBtoRGB(first, .03f, 1);
        read(part.of(theme));
        UserThemes.changed();
        UiFx.wave(pageX + mouseX * scale, pageY + mouseY * scale, 260 * scale, theme.primary);
    }

    private void scene(Backdrop next) {
        theme.scene = next;
        UserThemes.changed();
    }

    private void myPicture() {
        if (theme.picture > 0) scene(Backdrop.PICTURE);
        else choose();
    }

    /** Opens the computer's own file window. */
    private void choose() {
        UserTheme wanted = theme;
        try {
            SDL_DialogFileCallback[] kept = new SDL_DialogFileCallback[1];
            kept[0] = SDL_DialogFileCallback.create((userdata, files, filter) -> {
                String path = null;
                if (files != 0) {
                    long first = MemoryUtil.memGetAddress(files);
                    if (first != 0) path = MemoryUtil.memUTF8(first);
                }
                boolean broken = files == 0;
                String chosen = path;
                Minecraft.getInstance().execute(() -> {
                    kept[0].free();
                    if (broken) say("Drop a picture on this window instead", true);
                    else if (chosen != null) put(wanted, Path.of(chosen));
                });
            });
            SDLDialog.SDL_ShowOpenFileDialog(kept[0], 0, Minecraft.getInstance().getWindow().handle(), null, (CharSequence) null, false);
        } catch (RuntimeException | LinkageError failed) {
            LoggerFactory.getLogger(ThemePage.class).warn("Could not open the file window", failed);
            say("Drop a picture on this window instead", true);
        }
    }

    void drop(List<Path> files) {
        for (Path file : files) {
            if (!Files.isRegularFile(file)) continue;
            if (tab != Tab.MAKER) make();
            if (theme != null && tab == Tab.MAKER) put(theme, file);
            return;
        }
    }

    private void put(UserTheme wanted, Path file) {
        opening = true;
        ThemePictures.choose(wanted, file, (problem, failed) -> {
            opening = false;
            if (failed) {
                say(problem, true);
                return;
            }
            if (!UserThemes.all().contains(wanted)) return;
            wanted.scene = Backdrop.PICTURE;
            UserThemes.changed();
            UiSounds.play(SaturnSounds.TOGGLE_ON);
        });
    }

    private void fromPicture() {
        UserTheme wanted = theme;
        ThemePictures.colors(wanted, (colors, failed) -> {
            if (failed) {
                say("The colors couldn't be read", true);
                return;
            }
            for (Part each : Part.values()) each.set(wanted, colors[each.ordinal()]);
            if (theme == wanted) read(part.of(wanted));
            UserThemes.changed();
            UiFx.wave(pageX + mouseX * scale, pageY + mouseY * scale, 260 * scale, wanted.primary);
        });
    }

    private void sounds(MenuSounds set) {
        theme.sounds = set;
        UserThemes.changed();
        UiSounds.play(SaturnSounds.BOT_ON);
    }

    private void sort(boolean newest) {
        this.newest = newest;
        browse(0);
    }

    private void browse(int page) {
        searchAt = 0;
        scrollTarget = 0;
        listAge = -.05f;
        OnlineThemes.browse(search.getValue(), newest, page);
    }

    private void say(String text, boolean error) {
        status = text;
        this.error = error;
        statusUntil = System.nanoTime() + (error ? 6_000_000_000L : 4_000_000_000L);
    }

    // ------------------------------------------------------------------ typing

    boolean typing() {
        return field != null;
    }

    private void focus(EditBox box) {
        blur();
        field = box;
        box.setFocused(true);
        box.moveCursorToEnd(false);
        if (box == name) box.setHighlightPos(0);
        text(box).edited();
    }

    private AnimatedInput text(EditBox box) {
        return box == name ? nameText : box == hex ? hexText : searchText;
    }

    private void blur() {
        if (field == null) return;
        field.setFocused(false);
        // What was typed may not be a whole color or a name that works; the field shows what counts.
        if (theme != null && field == hex) fill(hex, UserTheme.hex(part.of(theme)));
        if (theme != null && field == name) fill(name, theme.title);
        field = null;
    }

    boolean type(CharacterEvent event) {
        return field != null && field.charTyped(event);
    }

    void key(KeyEvent event) {
        int key = event.key();
        if (key == InputConstants.KEY_ESCAPE || key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER) {
            if (field == search && key != InputConstants.KEY_ESCAPE) browse(0);
            blur();
        } else if (field.keyPressed(event)) {
            text(field).edited();
        }
    }

    /** One step back; false when the page itself should close. */
    boolean back() {
        if (tab != Tab.MAKER) return false;
        show(Tab.MINE);
        return true;
    }
}
