package dev.saturnclient.gui.screens;

import static dev.saturnclient.gui.screens.ClickGuiDraw.fitLabel;
import static dev.saturnclient.gui.screens.ClickGuiDraw.mix;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.renderer.FrameClock;
import dev.saturnclient.renderer.HudStyle;
import dev.saturnclient.renderer.Renderer2D;
import dev.saturnclient.renderer.SaturnStyle;
import dev.saturnclient.renderer.SpringAnimation;
import dev.saturnclient.renderer.TextRenderer;
import dev.saturnclient.systems.config.OnlineConfigs;
import dev.saturnclient.systems.config.OnlineConfigs.Choice;
import dev.saturnclient.systems.config.OnlineConfigs.Entry;
import dev.saturnclient.systems.config.OnlineConfigs.Tag;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** The Configs page: cards of public configs, cards of the player's own ones, and the form that creates or edits one. */
public final class ConfigPanel {
    private enum Tab {
        PUBLIC("Public"), PERSONAL("Personal"), CREATE("Create");

        final String title;

        Tab(String title) {
            this.title = title;
        }
    }

    /** Where a config can be found. */
    private enum Place {
        PC("On this PC"), PRIVATE("Private"), PUBLIC("Public");

        final String title;

        Place(String title) {
            this.title = title;
        }
    }

    /** What a card shows. Online is null for a config that is only on this computer. */
    private record Item(String title, String about, String author, Set<Tag> tags, Place place, int loads, long time, boolean local, Entry online) {
    }

    /** Something that can be clicked, noted while it is drawn so that both always agree on where it is. */
    private record Target(String id, float x, float y, float width, float height, Runnable action) {
    }

    /** The page is laid out this wide, then scaled to the room it gets. */
    private static final float WIDTH = PageStyle.WIDTH;
    private static final float TABS = 34, TOOLS = 24, GAP = 14, CARD_HEIGHT = 166, PAD = 16;
    private static final int COLUMNS = 3, MIN_TEXT = 3, MAX_NAME = 20;
    private static final float CARD_WIDTH = (WIDTH - 8 - GAP * (COLUMNS - 1)) / COLUMNS;
    private static final long SEARCH_DELAY = 350_000_000L;
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final SpringAnimation scrollMotion = new SpringAnimation();
    private final Map<String, SpringAnimation> hovers = new HashMap<>();
    private final List<Target> targets = new ArrayList<>();
    private final FrameClock clock = new FrameClock();
    private final AnimatedInput nameText = new AnimatedInput(), aboutText = new AnimatedInput(), searchText = new AnimatedInput();
    private final EditBox name, about, search;
    /** The field that receives typing, or null. */
    private EditBox field;
    /** Configs on this computer with the time they were saved. */
    private Map<String, Long> configs = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    private String loaded = "";
    private String status = "";
    private long statusUntil;
    private long lastRefresh;
    private boolean error;

    private Tab tab = Tab.PERSONAL;
    private final Set<Tag> filter = EnumSet.noneOf(Tag.class);
    private boolean newest;
    /** When the changed search is sent to the server, or 0. */
    private long searchAt;

    /** The config being edited, or null while the form creates a new one. */
    private Item editing;
    private Place place = Place.PRIVATE;
    private final Set<Tag> tags = EnumSet.noneOf(Tag.class);
    private boolean replace;
    private long deleteUntil;

    private float targetScroll, scroll, contentHeight;
    private float delta;
    /** Place on screen and scale of the page; everything below them is in the page's own units, from its corner. */
    private float pageX, pageY, scale = 1;
    private float height;
    private float listY, listHeight;
    /** True while cards are drawn: what sticks out of the list can't be clicked. */
    private boolean drawingList;
    private long lastDraw = System.nanoTime() - 1_000_000_000L;
    private float mouseX, mouseY;

    public ConfigPanel(Minecraft client) {
        name = box(client, "Config name", MAX_NAME, nameText);
        about = box(client, "Description", OnlineConfigs.MAX_ABOUT, aboutText);
        search = box(client, "Search configs", 32, searchText);
        refresh();
    }

    private EditBox box(Minecraft client, String title, int length, AnimatedInput text) {
        var box = new EditBox(client.font, Component.literal(title));
        box.setMaxLength(length);
        box.setResponder(value -> {
            text.changed(value);
            if (text == searchText && tab == Tab.PUBLIC) searchAt = System.nanoTime() + SEARCH_DELAY;
        });
        return box;
    }

    /** The page is clipped by whoever draws it, so its shape needs nothing here. */
    public void shape(float top, float height, float radius) {
    }

    /** Reads the configs on this computer again; called when the menu opens and every few seconds. */
    public void refresh() {
        lastRefresh = System.nanoTime();
        try {
            Map<String, Long> found = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
            for (String config : SaturnClient.CONFIGS.list()) found.put(config, SaturnClient.CONFIGS.savedAt(config));
            configs = found;
        } catch (IOException failure) {
            message(failure.getMessage(), true);
        }
    }

    // ------------------------------------------------------------------ drawing

    public void render(Renderer2D r, float x, float y, float width, float height, float mouseX, float mouseY, int accent) {
        pageX = x;
        pageY = y;
        scale = Math.max(.01f, width / WIDTH);
        this.height = height / scale;
        this.mouseX = (mouseX - x) / scale;
        this.mouseY = (mouseY - y) / scale;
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

    /** Progress of the open tab sliding in, and the side it comes from. */
    private float turned = 1;
    private int turnFrom = 1;

    private void draw(Renderer2D r) {
        delta = clock.nextDelta();
        boolean still = dev.saturnclient.SaturnClient.MODULES.get(dev.saturnclient.systems.modules.client.ClickGuiModule.class).reduceMotion();
        turned = still ? 1 : Math.min(1, turned + Math.min(delta, .05f) / .3f);
        long now = System.nanoTime();
        if (now - lastDraw >= 1_000_000_000L) opened();
        lastDraw = now;
        if (now - lastRefresh >= 2_000_000_000L) refresh();
        if (searchAt != 0 && System.nanoTime() >= searchAt) browse(0);
        targets.clear();
        drawingList = false;
        float left = 4;
        for (Tab each : Tab.values()) {
            String title = each == Tab.CREATE && editing != null ? "Edit" : each.title;
            button(r, "config-tab-" + each, title, left, 0, 132, TABS, tab == each ? 1 : 0, () -> show(each));
            left += 132 + 10;
        }
        float in = UiFx.out(turned);
        var pose = r.graphics().pose();
        pose.pushMatrix();
        pose.translate(turnFrom * (1 - in) * 48, 0);
        try (var fade = r.pushOpacity(in)) {
        if (tab == Tab.CREATE) {
            drawForm(r, TABS + GAP);
        } else {
            boolean open = tab == Tab.PUBLIC;
            input(r, search, searchText, open ? "Search public configs" : "Search your configs", "config-search", left + 10, 0, 280, TABS, true);
            drawTools(r, TABS + 10);
            float top = TABS + 10 + TOOLS + 10;
            if (open) drawPublic(r, top);
            else drawPersonal(r, top);
        }
        } finally {
            pose.popMatrix();
        }
        if (statusVisible()) drawStatus(r);
    }

    private void drawTools(Renderer2D r, float top) {
        float left = 4;
        for (Tag tag : Tag.values()) {
            left = chip(r, "config-filter-" + tag, tag.title, tag.color, filter.contains(tag), left, top, TOOLS, () -> {
                toggle(filter, tag);
                targetScroll = 0;
                if (tab == Tab.PUBLIC) browse(0);
            }) + 6;
        }
        if (tab != Tab.PUBLIC || !OnlineConfigs.online()) return;
        float right = WIDTH - 4;
        right -= chipWidth(r, "Newest");
        chip(r, "config-newest", "Newest", SaturnStyle.accent(), newest, right, top, TOOLS, () -> sort(true));
        right -= 6 + chipWidth(r, "Most loaded");
        chip(r, "config-popular", "Most loaded", SaturnStyle.accent(), !newest, right, top, TOOLS, () -> sort(false));
    }

    private void drawPublic(Renderer2D r, float top) {
        var page = OnlineConfigs.page();
        if (!OnlineConfigs.online()) {
            empty(r, top, "Online configs aren't open yet", "Your configs are saved on this PC. You can share them when it opens.");
            return;
        }
        float pager = 40;
        List<Item> items = page == null ? List.of() : page.entries().stream().map(entry -> new Item(entry.title(), entry.about(), entry.author(),
                entry.tags(), Place.PUBLIC, entry.loads(), entry.updated(), false, entry)).toList();
        beginList(top, items.size(), pager);
        if (items.isEmpty()) {
            if (OnlineConfigs.listing()) empty(r, top, "Loading...", "");
            else if (page == null) empty(r, top, OnlineConfigs.problem().isEmpty() ? "No answer" : OnlineConfigs.problem(), "Press Enter in the search to try again.");
            else if (filter.isEmpty() && search.getValue().isBlank()) empty(r, top, "No public configs yet", "Create one and be the first.");
            else empty(r, top, "No configs found", "Try fewer tags or another name.");
        }
        cards(r, items, false);
        if (page == null) return;
        float y = height - 34, middle = WIDTH / 2;
        String count = page.number() + 1 + " / " + page.count();
        bold(r).centeredInBox(count, middle - 50, y, 100, 30, 12, SaturnStyle.text());
        arrow(r, "config-page-back", middle - 80, y, false, page.number() > 0, () -> browse(page.number() - 1));
        arrow(r, "config-page-next", middle + 50, y, true, page.number() + 1 < page.count(), () -> browse(page.number() + 1));
    }

    private void drawPersonal(Renderer2D r, float top) {
        List<Item> all = personal();
        String words = search.getValue().strip().toLowerCase(Locale.ROOT);
        List<Item> items = all.stream().filter(item -> item.tags().containsAll(filter)
                && (item.title().toLowerCase(Locale.ROOT).contains(words) || item.about().toLowerCase(Locale.ROOT).contains(words))).toList();
        beginList(top, items.size(), statusVisible() ? 28 : 0);
        if (all.isEmpty()) {
            empty(r, top, "You have no configs yet", "Save how everything is set now, and switch back to it with one click.");
            button(r, "config-first", "Create your first config", WIDTH / 2 - 100, top + (height - top) * .36f + 52, 200, 34, 1, () -> show(Tab.CREATE));
        }
        else if (items.isEmpty()) empty(r, top, "No configs found", "Try fewer tags or another name.");
        cards(r, items, true);
    }

    /** The configs on this computer together with the player's online ones; the same title is one config. */
    private List<Item> personal() {
        Map<String, Entry> online = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        List<Entry> mine = OnlineConfigs.mine();
        if (mine != null) for (Entry entry : mine) online.put(entry.title(), entry);
        String me = Minecraft.getInstance().getUser().getName();
        List<Item> items = new ArrayList<>();
        configs.forEach((title, time) -> {
            Entry entry = online.remove(title);
            Choice choice = OnlineConfigs.choice(title);
            if (entry != null) {
                items.add(new Item(title, entry.about(), me, entry.tags(), entry.shared() ? Place.PUBLIC : Place.PRIVATE, entry.loads(), Math.max(time, entry.updated()), true, entry));
            } else {
                boolean known = mine == null && choice != null && choice.online();
                items.add(new Item(title, choice == null ? "" : choice.about(), me, choice == null ? Set.of() : choice.tags(),
                        !known ? Place.PC : choice.shared() ? Place.PUBLIC : Place.PRIVATE, 0, time, true, null));
            }
        });
        for (Entry entry : online.values()) {
            items.add(new Item(entry.title(), entry.about(), me, entry.tags(), entry.shared() ? Place.PUBLIC : Place.PRIVATE, entry.loads(), entry.updated(), false, entry));
        }
        items.sort((a, b) -> Long.compare(b.time(), a.time()));
        return items;
    }

    private void cards(Renderer2D r, List<Item> items, boolean own) {
        try (var clip = r.clips.push(0, listY, WIDTH, listHeight)) {
            for (int i = 0; i < items.size(); i++) {
                float left = 4 + i % COLUMNS * (CARD_WIDTH + GAP), top = listY + 1 + i / COLUMNS * (CARD_HEIGHT + GAP) - scroll;
                if (top + CARD_HEIGHT >= listY && top <= listY + listHeight) card(r, items.get(i), left, top, CARD_WIDTH, own, true);
            }
        }
        drawingList = false;
    }

    private void card(Renderer2D r, Item item, float left, float top, float w, boolean own, boolean live) {
        String id = (own ? "own-" : "all-") + item.title() + (item.online() == null ? "" : item.online().id());
        float hover = hover("config-card-" + id, live && over(left, top, w, CARD_HEIGHT) && over(0, listY, WIDTH, listHeight));
        boolean active = live && own && item.title().equals(loaded);
        plate(r, left, top, w, CARD_HEIGHT, hover, active);
        float inner = w - PAD * 2, x = left + PAD;
        String badge = item.place() == Place.PC ? "This PC" : String.format(Locale.ROOT, "%,d", item.loads());
        float badgeWidth = r.text.measure(badge, 11).width() + (item.place() == Place.PC ? 16 : 30), badgeX = left + w - PAD - badgeWidth;
        r.sdf.roundedRect(badgeX, top + 13, badgeWidth, 20, 6, 0x1FFFFFFF);
        if (item.place() != Place.PC) {
            // A small arrow into a tray: how often it was loaded.
            float ax = badgeX + 12, ay = top + 23;
            r.sdf.roundLine(ax, ay - 5, ax, ay + 1, 1.4f, SaturnStyle.text());
            r.sdf.roundLine(ax - 3, ay - 1.5f, ax, ay + 1.5f, 1.4f, SaturnStyle.text());
            r.sdf.roundLine(ax + 3, ay - 1.5f, ax, ay + 1.5f, 1.4f, SaturnStyle.text());
            r.sdf.roundLine(ax - 4, ay + 4.5f, ax + 4, ay + 4.5f, 1.4f, SaturnStyle.text());
        }
        r.text.draw(badge, badgeX + badgeWidth - 8 - r.text.measure(badge, 11).width(), r.text.topInBox(top + 13, 20, 11), 11, SaturnStyle.text());
        TextRenderer bold = bold(r);
        bold.draw(fitLabel(bold, item.title(), 14, badgeX - x - 8), x, bold.topInBox(top + 13, 20, 14), 14, SaturnStyle.text());
        String text = item.about().isEmpty() ? "No description" : item.about();
        lines(r, text, x, top + 41, inner, item.about().isEmpty() ? SaturnStyle.alpha(SaturnStyle.muted(), .6f) : SaturnStyle.muted());
        String time = item.time() == 0 ? "Just now" : DATE.format(Instant.ofEpochMilli(item.time()).atZone(ZoneId.systemDefault()));
        float timeWidth = r.text.measure(time, 10.5f).width();
        r.text.draw(time, left + w - PAD - timeWidth, top + 75, 10.5f, SaturnStyle.muted());
        r.text.draw(fitLabel(r, "by " + item.author(), 10.5f, inner - timeWidth - 8), x, top + 75, 10.5f, SaturnStyle.muted());
        float tagX = x;
        if (own && item.place() != Place.PC) tagX = pill(r, item.place().title, tagX, top + 92, 0xFFFFFFFF);
        for (Tag tag : Tag.values()) if (item.tags().contains(tag)) tagX = pill(r, tag.title, tagX, top + 92, tag.color);
        if (tagX == x) pill(r, "No tags", tagX, top + 92, SaturnStyle.muted());
        float y = top + CARD_HEIGHT - 30 - 12, half = (inner - 8) / 2;
        button(r, "config-load-" + id, active ? "Loaded" : "Load", x, y, own ? half : inner, 30, live ? 1 : 3, () -> load(item));
        if (own) button(r, "config-edit-" + id, "Edit", x + half + 8, y, half, 30, live ? 0 : 3, () -> edit(item));
    }

    private void drawForm(Renderer2D r, float top) {
        boolean online = OnlineConfigs.online(), isNew = editing == null;
        float w = 600, x = 4 + 22, inner = w - 44;
        plate(r, 4, top, w, isNew ? 372 : 414, 0, false);
        TextRenderer bold = bold(r);
        bold.draw(isNew ? "Create a new config" : "Edit " + editing.title(), x, top + 18, 16, SaturnStyle.text());
        r.text.draw(isNew ? "Saves a copy of your current settings." : "Change how it is shown, who can use it, or what is in it.", x, top + 41, 11, SaturnStyle.muted());
        r.fill(x, top + 62, inner, 1, 0x1FFFFFFF);

        float y = top + 74;
        heading(r, "Name", isNew ? name.getValue().length() + "/" + MAX_NAME : "", x, y, inner);
        if (isNew) {
            input(r, name, nameText, "My crystal config", "config-name", x, y + 18, inner, 34, false);
        } else {
            r.sdf.roundedRect(x, y + 18, inner, 34, 8, 0x0DFFFFFF);
            r.text.draw(editing.title(), x + 12, r.text.topInBox(y + 18, 34, 13), 13, SaturnStyle.muted());
        }
        y += 64;
        heading(r, "Description", about.getValue().length() + "/" + OnlineConfigs.MAX_ABOUT, x, y, inner);
        input(r, about, aboutText, "What makes this config worth loading?", "config-about", x, y + 18, inner, 34, false);
        y += 64;
        heading(r, "Who can use it?", "", x, y, inner);
        Place[] places = isNew ? new Place[] {Place.PRIVATE, Place.PUBLIC} : Place.values();
        float part = (inner - 8 * (places.length - 1)) / places.length, left = x;
        for (Place each : places) {
            button(r, "config-place-" + each, each.title, left, y + 18, part, 32, place == each ? 1 : 0, () -> place = each);
            left += part + 8;
        }
        y += 62;
        heading(r, "Tags", "", x, y, inner);
        left = x;
        for (Tag tag : Tag.values()) left = chip(r, "config-tag-" + tag, tag.title, tag.color, tags.contains(tag), left, y + 18, 26, () -> toggle(tags, tag)) + 8;
        y += 58;
        if (!isNew) {
            float hover = target("config-replace", x, y, inner, 26, () -> replace = !replace);
            tick(r, x, y + 5, replace, hover);
            r.text.draw("Replace what is in it with my current settings", x + 26, r.text.topInBox(y, 26, 12), 12, SaturnStyle.text());
            y += 42;
        }
        boolean ready = ready();
        if (isNew) {
            button(r, "config-create", "Create config", x, y, inner, 36, ready ? 1 : 3, this::submit);
        } else {
            boolean sure = System.nanoTime() < deleteUntil;
            button(r, "config-submit", "Save changes", x, y, inner - 250, 36, ready ? 1 : 3, this::submit);
            button(r, "config-cancel", "Cancel", x + inner - 242, y, 90, 36, 0, this::stopEditing);
            button(r, "config-delete", sure ? "Really delete?" : "Delete", x + inner - 144, y, 144, 36, 2, () -> {
                if (sure) delete(editing);
                else deleteUntil = System.nanoTime() + 4_000_000_000L;
            });
        }

        // ---- Preview and rules on the right.
        float px = 4 + w + 26, pw = WIDTH - 4 - px;
        bold.draw("Preview", px, top + 2, 14, SaturnStyle.text());
        r.text.draw("How it looks on the Configs page", px, top + 22, 11, SaturnStyle.muted());
        String title = isNew ? name.getValue().strip() : editing.title();
        card(r, new Item(title.isEmpty() ? "Config name" : title, about.getValue().isBlank() ? "Your description will appear here." : about.getValue().strip(),
                Minecraft.getInstance().getUser().getName(), tags, place, isNew ? 0 : editing.loads(), 0, true, null), px, top + 44, pw, true, false);
        float ruleY = top + 44 + CARD_HEIGHT + 18;
        if (isNew) {
            ruleY = rule(r, "Name has 3 to 20 letters or numbers", nameFits(), px, ruleY);
            ruleY = rule(r, "You don't have this name yet", !title.isEmpty() && !taken(title), px, ruleY);
        }
        ruleY = rule(r, place == Place.PUBLIC ? "Description has 3 to 50 characters" : "Description is up to you", aboutFits(), px, ruleY) + 6;
        String[] notes = place == Place.PC ? new String[] {"Stays on this PC. Nothing is sent."}
                : !online ? new String[] {"Online configs aren't open yet, so this", "stays on your PC for now."}
                : place == Place.PUBLIC ? new String[] {"Every Saturn player can find and load it. Shows your", "Minecraft name. Sends combat, movement and player",
                        "settings, never keybinds, look, friends or waypoints."}
                : new String[] {"Stored online, only for your account, with keybinds", "and HUD places. Friends and waypoints are never sent."};
        for (String note : notes) {
            r.text.draw(fitLabel(r, note, 11, pw), px, ruleY, 11, SaturnStyle.muted());
            ruleY += 16;
        }
    }

    private void heading(Renderer2D r, String text, String count, float x, float y, float w) {
        TextRenderer bold = bold(r);
        bold.draw(text, x, y, 12, SaturnStyle.text());
        r.text.draw(count, x + w - r.text.measure(count, 10.5f).width(), y + 1, 10.5f, SaturnStyle.muted());
    }

    private float rule(Renderer2D r, String text, boolean met, float x, float y) {
        tick(r, x, y, met, 0);
        r.text.draw(text, x + 24, r.text.topInBox(y, 16, 11.5f), 11.5f, met ? SaturnStyle.text() : SaturnStyle.muted());
        return y + 24;
    }

    private void tick(Renderer2D r, float x, float y, boolean on, float hover) {
        r.sdf.roundedRect(x, y, 16, 16, 5, on ? SaturnStyle.accent() : mix(0x12FFFFFF, 0x30FFFFFF, hover));
        r.sdf.border(x, y, 16, 16, 5, 1, on ? SaturnStyle.accent() : 0x33FFFFFF);
        if (!on) return;
        int ink = HudStyle.on(SaturnStyle.accent());
        r.sdf.roundLine(x + 4.5f, y + 8.2f, x + 7, y + 10.8f, 1.7f, ink);
        r.sdf.roundLine(x + 7, y + 10.8f, x + 11.6f, y + 5.4f, 1.7f, ink);
    }

    private void input(Renderer2D r, EditBox box, AnimatedInput text, String hint, String id, float left, float top, float w, float h, boolean searching) {
        float hover = target(id, left, top, w, h, () -> focus(box));
        boolean typing = field == box;
        r.sdf.roundedRect(left, top, w, h, 8, mix(0x12FFFFFF, 0x1EFFFFFF, hover));
        r.sdf.border(left, top, w, h, 8, 1, typing ? SaturnStyle.accent() : 0x2BFFFFFF);
        float start = left + 12, end = left + w - 10;
        if (searching) {
            r.sdf.border(left + 12, top + h / 2 - 6, 10, 10, 5, 1.4f, SaturnStyle.muted());
            r.sdf.roundLine(left + 20.5f, top + h / 2 + 2.5f, left + 24, top + h / 2 + 6, 1.5f, SaturnStyle.muted());
            start += 20;
            float key = r.text.measure("Enter", 10).width() + 12;
            r.sdf.border(end - key, top + h / 2 - 9, key, 18, 5, 1, 0x33FFFFFF);
            r.text.centeredInBox("Enter", end - key, top + h / 2 - 9, key, 18, 10, SaturnStyle.muted());
            end -= key + 8;
        }
        text.draw(r, box, hint, typing, start, top + 4, Math.max(20, end - start), h - 8, SaturnStyle.accent(), delta);
    }

    private static void plate(Renderer2D r, float x, float y, float w, float h, float hover, boolean active) {
        PageStyle.card(r, x, y, w, h, hover);
        if (active) r.sdf.border(x, y, w, h, PageStyle.CARD_RADIUS, 1.4f, SaturnStyle.accent());
    }

    /** Kind: 0 normal, 1 the main choice, 2 removes something, 3 switched off. The first two look the same on every page. */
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

    private void arrow(Renderer2D r, String id, float x, float y, boolean next, boolean can, Runnable action) {
        button(r, id, "", x, y, 30, 30, can ? 0 : 3, action);
        float middle = x + 15, tip = next ? 2.5f : -2.5f;
        int color = can ? SaturnStyle.text() : SaturnStyle.alpha(SaturnStyle.muted(), .4f);
        r.sdf.roundLine(middle - tip, y + 10, middle + tip, y + 15, 1.7f, color);
        r.sdf.roundLine(middle + tip, y + 15, middle - tip, y + 20, 1.7f, color);
    }

    private static float chipWidth(Renderer2D r, String text) {
        return r.text.measure(text, 11).width() + 24;
    }

    /** Gives the right edge. */
    private float chip(Renderer2D r, String id, String text, int color, boolean active, float x, float y, float h, Runnable action) {
        float w = chipWidth(r, text), hover = target(id, x, y, w, h, action);
        r.sdf.roundedRect(x, y, w, h, h / 2, SaturnStyle.alpha(mix(SaturnStyle.panelInset(), color, active ? .42f : .06f + .12f * hover), 0xF0));
        r.sdf.border(x, y, w, h, h / 2, 1, SaturnStyle.alpha(color, active ? 1 : .35f + .3f * hover));
        r.text.centeredInBox(text, x, y, w, h, 11, active ? 0xFFFFFFFF : mix(SaturnStyle.text(), 0xFFFFFFFF, hover));
        return x + w;
    }

    /** Gives where the next one starts. */
    private static float pill(Renderer2D r, String text, float x, float y, int color) {
        float w = r.text.measure(text, 10).width() + 14;
        r.sdf.roundedRect(x, y, w, 18, 6, SaturnStyle.alpha(color, .16f));
        r.text.centeredInBox(text, x, y, w, 18, 10, mix(color | 0xFF000000, 0xFFFFFFFF, .4f));
        return x + w + 6;
    }

    /** At most two lines, broken between words where possible. */
    private static void lines(Renderer2D r, String text, float x, float y, float w, int color) {
        String first = text, second = "";
        if (r.text.measure(text, 11).width() > w) {
            int fit = text.length();
            while (fit > 1 && r.text.measure(text.substring(0, fit), 11).width() > w) fit--;
            int space = text.lastIndexOf(' ', fit);
            int cut = space > 0 ? space : fit;
            first = text.substring(0, cut);
            second = text.substring(cut).strip();
        }
        r.text.draw(first, x, y, 11, color);
        if (!second.isEmpty()) r.text.draw(fitLabel(r, second, 11, w), x, y + 14, 11, color);
    }

    private void empty(Renderer2D r, float top, String title, String hint) {
        float y = top + (height - top) * .36f;
        bold(r).centered(title, WIDTH / 2, y, 16, SaturnStyle.text());
        r.text.centered(hint, WIDTH / 2, y + 24, 12, SaturnStyle.muted());
    }

    private void drawStatus(Renderer2D r) {
        String text = fitLabel(r, status, 12, WIDTH - 300);
        float w = r.text.measure(text, 12).width() + 28, x = tab == Tab.PUBLIC ? 4 : (WIDTH - w) / 2, y = height - 32;
        if (tab == Tab.PUBLIC) {
            text = fitLabel(r, status, 12, WIDTH / 2 - 130);
            w = r.text.measure(text, 12).width() + 28;
        }
        r.sdf.roundedRect(x, y, w, 26, 8, mix(SaturnStyle.panelInset(), error ? SaturnStyle.danger() : SaturnStyle.accent(), .3f) | 0xFF000000);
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
        int rows = (cards + COLUMNS - 1) / COLUMNS;
        contentHeight = rows * (CARD_HEIGHT + GAP) - GAP + 2;
        targetScroll = Math.clamp(targetScroll, 0, maxScroll());
        scroll = Math.clamp(scrollMotion.update(targetScroll, 20, delta), 0, maxScroll());
    }

    private float maxScroll() {
        return Math.max(0, contentHeight - listHeight);
    }

    private float target(String id, float x, float y, float w, float h, Runnable action) {
        targets.add(new Target(id, x, y, w, h, action));
        return hover(id, over(x, y, w, h));
    }

    /** Like target, but while cards are drawn only the part inside the scrolling list can be clicked. */
    private float listTarget(String id, float x, float y, float w, float h, Runnable action) {
        if (!drawingList) return target(id, x, y, w, h, action);
        float from = Math.max(y, listY), to = Math.min(y + h, listY + listHeight);
        return to <= from ? hover(id, false) : target(id, x, from, w, to - from, action);
    }

    private float hover(String id, boolean hovered) {
        return Math.clamp(hovers.computeIfAbsent(id, ignored -> new SpringAnimation()).update(hovered ? 1 : 0, 24, delta), 0, 1);
    }

    private boolean over(float x, float y, float w, float h) {
        return mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
    }

    private Target at(float screenX, float screenY) {
        float px = (screenX - pageX) / scale, py = (screenY - pageY) / scale;
        for (int i = targets.size() - 1; i >= 0; i--) {
            Target target = targets.get(i);
            if (px >= target.x && px < target.x + target.width && py >= target.y && py < target.y + target.height) return target;
        }
        return null;
    }

    /** Names the control under the cursor for hover and click sounds, or null. */
    String targetAt(float mouseX, float mouseY) {
        Target target = at(mouseX, mouseY);
        return target == null ? null : target.id;
    }

    // ------------------------------------------------------------------ actions

    private void show(Tab next) {
        blur();
        if (tab == Tab.CREATE && next != Tab.CREATE) stopEditing();
        if (tab != next) {
            turnFrom = next.ordinal() > tab.ordinal() ? 1 : -1;
            turned = 0;
            targetScroll = 0;
            scrollMotion.reset(0);
            search.setValue("");
            searchAt = 0;
        }
        tab = next;
        if (next == Tab.PUBLIC) browse(0);
        else if (next == Tab.PERSONAL) OnlineConfigs.refreshMine();
        else if (editing == null) focus(name);
    }

    private void browse(int page) {
        searchAt = 0;
        targetScroll = 0;
        OnlineConfigs.browse(filter, search.getValue(), newest, page);
    }

    private void sort(boolean newest) {
        this.newest = newest;
        browse(0);
    }

    private static void toggle(Set<Tag> tags, Tag tag) {
        if (!tags.remove(tag)) tags.add(tag);
    }

    private void load(Item item) {
        if (!item.local()) {
            boolean own = tab == Tab.PERSONAL;
            OnlineConfigs.load(item.online(), own, (text, failed) -> {
                if (!failed) loaded = own ? item.title() : "";
                message(text, failed);
            });
        } else if (run("load", item.title())) {
            loaded = item.title();
        }
    }

    private void edit(Item item) {
        editing = item;
        about.setValue(item.about());
        place = item.place();
        tags.clear();
        tags.addAll(item.tags());
        replace = false;
        deleteUntil = 0;
        blur();
        tab = Tab.CREATE;
    }

    private void stopEditing() {
        if (editing == null) return;
        clearForm();
        tab = Tab.PERSONAL;
    }

    private void clearForm() {
        editing = null;
        name.setValue("");
        about.setValue("");
        tags.clear();
        place = Place.PRIVATE;
    }

    private boolean nameFits() {
        String value = name.getValue().strip();
        return value.length() >= MIN_TEXT && value.matches("[A-Za-z0-9][A-Za-z0-9 _.-]*") && !value.endsWith(".");
    }

    private boolean taken(String title) {
        return personal().stream().anyMatch(item -> item.title().equalsIgnoreCase(title));
    }

    private boolean aboutFits() {
        String value = about.getValue().strip();
        return value.matches("[ -~]*") && (place != Place.PUBLIC || value.length() >= MIN_TEXT);
    }

    private boolean ready() {
        return aboutFits() && (editing != null || nameFits() && !taken(name.getValue().strip()));
    }

    private void submit() {
        if (!ready()) return;
        Item item = editing;
        String title = item == null ? name.getValue().strip() : item.title(), text = about.getValue().strip();
        Place where = place;
        Set<Tag> chosen = Set.copyOf(tags);
        boolean fresh = item == null || replace;
        // An online config from another computer is copied here first, so that there is something to send again.
        if (!fresh && !item.local()) {
            OnlineConfigs.keep(item.online(), () -> finish(title, text, where, chosen, item.online().id()), this::message);
        } else {
            if (fresh && !run("save", title)) return;
            if (fresh) loaded = title;
            Choice old = OnlineConfigs.choice(title);
            finish(title, text, where, chosen, item == null ? "" : item.online() != null ? item.online().id() : old == null ? "" : old.id());
        }
        clearForm();
        blur();
        targetScroll = 0;
        tab = Tab.PERSONAL;
    }

    private void finish(String title, String text, Place where, Set<Tag> chosen, String id) {
        OnlineConfigs.remember(title, new Choice(where == Place.PUBLIC, chosen, text, id));
        refresh();
        if (!OnlineConfigs.online()) return;
        if (where != Place.PC) {
            message("Putting " + title + " online...", false);
            OnlineConfigs.publish(title, text, where == Place.PUBLIC, chosen, (answer, failed) ->
                    message(failed ? "Saved on this PC only. " + answer : answer, failed));
        } else if (!id.isEmpty()) {
            OnlineConfigs.remove(id, title, this::message);
        } else {
            message("Saved " + title, false);
        }
    }

    private void delete(Item item) {
        Choice choice = OnlineConfigs.choice(item.title());
        String id = item.online() != null ? item.online().id() : choice == null ? "" : choice.id();
        if (item.local() && !run("delete", item.title())) return;
        if (item.title().equals(loaded)) loaded = "";
        OnlineConfigs.remember(item.title(), null);
        stopEditing();
        if (!id.isEmpty()) {
            OnlineConfigs.remove(id, item.title(), (text, failed) -> message(failed
                    ? "Couldn't delete the online copy of " + item.title() + ". Try again later." : "Deleted " + item.title(), failed));
        }
    }

    private boolean run(String action, String config) {
        try {
            switch (action) {
                case "save" -> SaturnClient.CONFIGS.save(config);
                case "load" -> SaturnClient.CONFIGS.load(config);
                case "delete" -> SaturnClient.CONFIGS.delete(config);
                default -> throw new IllegalArgumentException("Unknown config action");
            }
            refresh();
            message((action.equals("save") ? "Saved " : action.equals("load") ? "Loaded " : "Deleted ") + config, false);
            return true;
        } catch (IOException | IllegalArgumentException failure) {
            message(failure.getMessage(), true);
            return false;
        }
    }

    private void message(String text, boolean error) {
        status = text == null ? "Could not access configs" : text;
        this.error = error;
        statusUntil = System.nanoTime() + (error ? 6_000_000_000L : 4_000_000_000L);
    }

    private boolean statusVisible() {
        return !status.isEmpty() && System.nanoTime() < statusUntil;
    }

    // ------------------------------------------------------------------ input

    /** True while keys belong to this page: a field is being filled in, or a config is being edited. */
    public boolean focused() {
        return field != null || editing != null;
    }

    public void resetClock() {
        clock.reset();
    }

    /** The page came into view, so what is online may have changed. */
    private void opened() {
        if (tab == Tab.PUBLIC) browse(0);
        else OnlineConfigs.refreshMine();
    }

    private void focus(EditBox box) {
        blur();
        field = box;
        box.setFocused(true);
        box.moveCursorToEnd(false);
        text(box).edited();
    }

    private AnimatedInput text(EditBox box) {
        return box == name ? nameText : box == about ? aboutText : searchText;
    }

    private void blur() {
        field = null;
        name.setFocused(false);
        about.setFocused(false);
        search.setFocused(false);
    }

    /** One step back: leaves the field, or else stops editing without saving anything. */
    public void unfocus() {
        if (field != null) blur();
        else stopEditing();
    }

    public boolean mouseClicked(float mouseX, float mouseY, int button) {
        if (button != InputConstants.MOUSE_BUTTON_LEFT) return false;
        Target target = at(mouseX, mouseY);
        blur();
        if (target == null) return false;
        target.action.run();
        return true;
    }

    public boolean mouseScrolled(float mouseX, float mouseY, double amount) {
        float px = (mouseX - pageX) / scale, py = (mouseY - pageY) / scale;
        if (tab == Tab.CREATE || px < 0 || px >= WIDTH || py < listY || py >= listY + listHeight) return false;
        targetScroll = Math.clamp(targetScroll - (float) amount * 60, 0, maxScroll());
        return true;
    }

    public boolean keyPressed(KeyEvent event) {
        if (event.key() == InputConstants.KEY_ESCAPE) {
            boolean had = focused();
            unfocus();
            return had;
        }
        if (field == null) return editing != null;
        if (event.key() == InputConstants.KEY_RETURN || event.key() == InputConstants.KEY_NUMPADENTER) {
            if (field == search) {
                if (tab == Tab.PUBLIC) browse(0);
                blur();
            } else if (field == name) {
                focus(about);
            } else {
                blur();
            }
            return true;
        }
        if (event.key() == InputConstants.KEY_TAB && field != search) {
            focus(field == name || editing != null ? about : name);
            return true;
        }
        if (!field.keyPressed(event)) return false;
        text(field).edited();
        return true;
    }

    public boolean charTyped(CharacterEvent event) {
        return field != null && field.charTyped(event);
    }
}
