package dev.saturnclient.gui.screens;

import com.mojang.blaze3d.platform.InputConstants;
import dev.saturnclient.renderer.FrameClock;
import dev.saturnclient.renderer.HudStyle;
import dev.saturnclient.renderer.Renderer2D;
import dev.saturnclient.renderer.SaturnStyle;
import dev.saturnclient.settings.BindSetting;
import dev.saturnclient.settings.Setting;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.systems.modules.ModuleManager;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** The Keybinds page: a keyboard and a mouse with the bound keys lit, and a list to change every bind from one place. */
final class KeybindsPage {
    /** What the menu does for this page, since it is the one that listens for keys. */
    interface Host {
        /** The bind that waits for a key, or null. */
        BindSetting listening();

        void listen(BindSetting bind);

        /** The menu's own key can be changed but not removed. */
        boolean removable(BindSetting bind);

        void sound(boolean on);
    }

    private record Key(int code, String label, float x, float y, float w, float h) {
    }

    /** One bind of one module. Name is empty for the key that switches the module on. */
    private record Entry(Module module, BindSetting bind, String name) {
    }

    private record Target(String id, float x, float y, float w, float h, Runnable action) {
        boolean contains(float px, float py) {
            return px >= x && px < x + w && py >= y && py < y + h;
        }
    }

    private static final int NONE = -1;
    private static final float WIDTH = PageStyle.WIDTH;
    private static final float PAD = 20;
    /** Distance from one key to the next, and the space left between them. */
    private static final float PITCH = 37;
    private static final float KEY_GAP = 4;
    private static final float ROWS = 6.2f;
    private static final float BOARD_HEIGHT = ROWS * PITCH - KEY_GAP + PAD * 2;
    private static final float LIST_GAP = 12;
    private static final float ROW = 52;
    private static final float ROW_GAP = 7;
    private static final float KEYCAP = 86;
    private static final float ACTION = 78;
    private static final float MOUSE_X = 23.7f * PITCH;
    private static final float MOUSE_WIDTH = 3.4f * PITCH;
    private static final List<Key> KEYS = keys();

    private final ModuleManager manager;
    private final Host host;
    private final List<Target> targets = new ArrayList<>();
    private final Map<String, Float> motions = new HashMap<>();
    private final Map<Integer, String> labels = new HashMap<>();
    /** The key whose modules are listed, or NONE for all of them. */
    private int selected = NONE;
    /** After a rebind the page moves along to the new key. */
    private BindSetting followed;
    private float scroll, scrollTarget, contentHeight, listHeight;
    private float pageX, pageY, scale = 1, height, mouseX, mouseY, delta;
    private boolean still;
    /** Light that runs over the keys from the last one pressed, and time since the page or the list changed. */
    private float waveX, waveY, waveAge = 9, listAge;

    KeybindsPage(ModuleManager manager, Host host) {
        this.manager = manager;
        this.host = host;
    }

    void open() {
        selected = NONE;
        followed = null;
        scroll = scrollTarget = 0;
        targets.clear();
        labels.clear();
        waveX = 0;
        waveY = BOARD_HEIGHT;
        waveAge = -.12f;
        listAge = -.08f;
    }

    // ------------------------------------------------------------------ keyboard layout

    private static List<Key> keys() {
        List<Key> all = new ArrayList<>();
        add(all, 0, 0, "Esc", InputConstants.KEY_ESCAPE);
        for (int i = 0; i < 12; i++) add(all, 2 + i + i / 4 * .5f, 0, "F" + (i + 1), InputConstants.KEY_F1 + i);
        float y = 1.2f;
        run(all, 0, y, "` 1 2 3 4 5 6 7 8 9 0 - =", InputConstants.KEY_GRAVE, 30, 31, 32, 33, 34, 35, 36, 37, 38, 39,
                InputConstants.KEY_MINUS, InputConstants.KEY_EQUALS);
        all.add(new Key(InputConstants.KEY_BACKSPACE, "Back", 13, y, 2, 1));
        all.add(new Key(InputConstants.KEY_TAB, "Tab", 0, y + 1, 1.5f, 1));
        run(all, 1.5f, y + 1, "Q W E R T Y U I O P [ ]", InputConstants.KEY_Q, InputConstants.KEY_W, InputConstants.KEY_E,
                InputConstants.KEY_R, InputConstants.KEY_T, InputConstants.KEY_Y, InputConstants.KEY_U, InputConstants.KEY_I,
                InputConstants.KEY_O, InputConstants.KEY_P, InputConstants.KEY_LBRACKET, InputConstants.KEY_RBRACKET);
        all.add(new Key(InputConstants.KEY_BACKSLASH, "\\", 13.5f, y + 1, 1.5f, 1));
        all.add(new Key(InputConstants.KEY_CAPSLOCK, "Caps", 0, y + 2, 1.75f, 1));
        run(all, 1.75f, y + 2, "A S D F G H J K L ; '", InputConstants.KEY_A, InputConstants.KEY_S, InputConstants.KEY_D,
                InputConstants.KEY_F, InputConstants.KEY_G, InputConstants.KEY_H, InputConstants.KEY_J, InputConstants.KEY_K,
                InputConstants.KEY_L, InputConstants.KEY_SEMICOLON, InputConstants.KEY_APOSTROPHE);
        all.add(new Key(InputConstants.KEY_RETURN, "Enter", 12.75f, y + 2, 2.25f, 1));
        all.add(new Key(InputConstants.KEY_LSHIFT, "Shift", 0, y + 3, 2.25f, 1));
        run(all, 2.25f, y + 3, "Z X C V B N M , . /", InputConstants.KEY_Z, InputConstants.KEY_X, InputConstants.KEY_C,
                InputConstants.KEY_V, InputConstants.KEY_B, InputConstants.KEY_N, InputConstants.KEY_M, InputConstants.KEY_COMMA,
                InputConstants.KEY_PERIOD, InputConstants.KEY_SLASH);
        all.add(new Key(InputConstants.KEY_RSHIFT, "Shift", 12.25f, y + 3, 2.75f, 1));
        String[] names = {"Ctrl", "Win", "Alt", "Space", "Alt", "Win", "Menu", "Ctrl"};
        int[] codes = {InputConstants.KEY_LCONTROL, InputConstants.KEY_LGUI, InputConstants.KEY_LALT, InputConstants.KEY_SPACE,
                InputConstants.KEY_RALT, InputConstants.KEY_RGUI, 101, InputConstants.KEY_RCONTROL};
        float x = 0;
        for (int i = 0; i < codes.length; i++) {
            float w = i == 3 ? 6.25f : 1.25f;
            all.add(new Key(codes[i], names[i], x, y + 4, w, 1));
            x += w;
        }

        run(all, 15.5f, 0, "Prt Scr Pau", InputConstants.KEY_PRINTSCREEN, InputConstants.KEY_SCROLLLOCK, InputConstants.KEY_PAUSE);
        run(all, 15.5f, y, "Ins Hm PgU", InputConstants.KEY_INSERT, InputConstants.KEY_HOME, InputConstants.KEY_PAGEUP);
        run(all, 15.5f, y + 1, "Del End PgD", InputConstants.KEY_DELETE, InputConstants.KEY_END, InputConstants.KEY_PAGEDOWN);
        add(all, 16.5f, y + 3, "", InputConstants.KEY_UP);
        add(all, 15.5f, y + 4, "", InputConstants.KEY_LEFT);
        add(all, 16.5f, y + 4, "", InputConstants.KEY_DOWN);
        add(all, 17.5f, y + 4, "", InputConstants.KEY_RIGHT);

        run(all, 19, y, "Num / * -", InputConstants.KEY_NUMLOCK, 84, InputConstants.KEY_MULTIPLY, 86);
        run(all, 19, y + 1, "7 8 9", InputConstants.KEY_NUMPAD7, InputConstants.KEY_NUMPAD8, InputConstants.KEY_NUMPAD9);
        run(all, 19, y + 2, "4 5 6", InputConstants.KEY_NUMPAD4, InputConstants.KEY_NUMPAD5, InputConstants.KEY_NUMPAD6);
        run(all, 19, y + 3, "1 2 3", InputConstants.KEY_NUMPAD1, InputConstants.KEY_NUMPAD2, InputConstants.KEY_NUMPAD3);
        all.add(new Key(InputConstants.KEY_NUMPAD0, "0", 19, y + 4, 2, 1));
        add(all, 21, y + 4, ".", 99);
        all.add(new Key(InputConstants.KEY_ADD, "+", 22, y + 1, 1, 2));
        all.add(new Key(InputConstants.KEY_NUMPADENTER, "Ent", 22, y + 3, 1, 2));
        return List.copyOf(all);
    }

    private static void add(List<Key> all, float x, float y, String label, int code) {
        all.add(new Key(code, label, x, y, 1, 1));
    }

    private static void run(List<Key> all, float x, float y, String labels, int... codes) {
        String[] names = labels.split(" ");
        for (int i = 0; i < codes.length; i++) add(all, x + i, y, names[i], codes[i]);
    }

    private static int mouse(int button) {
        return -button - 1;
    }

    /** The sign keys say what they type on the player's own keyboard, which differs from country to country. */
    private String label(Key key) {
        if (key.x() >= 15 || key.label().length() != 1 || Character.isDigit(key.label().charAt(0))) return key.label();
        return labels.computeIfAbsent(key.code(), code -> {
            String name = InputConstants.Type.KEYBOARD.getOrCreate(code).getDisplayName().getString();
            return name.codePointCount(0, name.length()) == 1 ? name.toUpperCase(Locale.ROOT) : key.label();
        });
    }

    // ------------------------------------------------------------------ contents

    private List<Entry> entries() {
        List<Entry> all = new ArrayList<>();
        for (Module module : manager.modules()) {
            for (Setting<?> setting : module.settings()) {
                if (!(setting instanceof BindSetting bind)) continue;
                // A cleared bind stays while it waits for its new key.
                if (bind.get() == NONE && bind != host.listening()) continue;
                all.add(new Entry(module, bind, bind == module.bind() ? "" : bind.label()));
            }
        }
        all.sort(Comparator.comparing(entry -> entry.module().name(), String.CASE_INSENSITIVE_ORDER));
        return all;
    }

    void render(Renderer2D r, float x, float y, float width, float h, float mx, float my, float seconds, boolean reduceMotion) {
        pageX = x;
        pageY = y;
        scale = Math.max(.01f, width / WIDTH);
        height = h / scale;
        mouseX = (mx - x) / scale;
        mouseY = (my - y) / scale;
        delta = seconds;
        still = reduceMotion;
        waveAge += Math.min(seconds, .05f);
        listAge += Math.min(seconds, .05f);
        targets.clear();
        if (followed != null && host.listening() != followed) {
            if (selected != NONE) selected = followed.get();
            followed = null;
        }
        var pose = r.graphics().pose();
        pose.pushMatrix();
        try {
            pose.translate(x, y);
            pose.scale(scale, scale);
            List<Entry> entries = entries();
            Map<Integer, Integer> counts = new HashMap<>();
            for (Entry entry : entries) counts.merge(entry.bind().get(), 1, Integer::sum);
            drawBoard(r, counts);
            if (selected != NONE) entries.removeIf(entry -> entry.bind().get() != selected && entry.bind() != host.listening());
            drawList(r, entries);
        } finally {
            pose.popMatrix();
        }
    }

    private void drawBoard(Renderer2D r, Map<Integer, Integer> counts) {
        PageStyle.card(r, 0, 0, WIDTH, BOARD_HEIGHT, 0);
        for (Key key : KEYS) {
            float x = PAD + key.x() * PITCH, y = PAD + key.y() * PITCH;
            float w = key.w() * PITCH - KEY_GAP, h = key.h() * PITCH - KEY_GAP;
            int count = counts.getOrDefault(key.code(), 0);
            float hover = target("key" + key.code(), x, y, w, h, () -> pick(key.code()));
            boolean chosen = selected == key.code();
            hover = Math.max(hover, wave(x + w / 2, y + h / 2));
            // A pressed key goes down and comes back up.
            if (chosen && !still && waveAge < .22f) y += 2.5f * (float) Math.sin(Math.clamp(waveAge / .22f, 0, 1) * Math.PI);
            int ink = cap(r, x, y, w, h, 6, count > 0, chosen, hover);
            String label = label(key);
            if (label.isEmpty()) arrow(r, key.code(), x + w / 2, y + h / 2, ink);
            else PageStyle.semibold(r).centeredInBox(label, x, y, w, h, label.length() > 1 ? 10 : 12, ink);
            if (count > 1) badge(r, count, x + w - 3, y + 3);
        }
        drawMouse(r, counts);
    }

    private float wave(float x, float y) {
        if (still || waveAge < 0 || waveAge > .8f) return 0;
        float front = waveAge * 1500, off = ((float) Math.hypot(x - waveX, y - waveY) - front) / 70;
        return (float) Math.exp(-off * off) * (1 - waveAge / .8f) * 1.0f;
    }

    /** Background of a key. Returns the colour for what is written on it. */
    private int cap(Renderer2D r, float x, float y, float w, float h, float radius, boolean bound, boolean chosen, float hover) {
        int accent = SaturnStyle.accent();
        if (chosen) {
            r.sdf.shadow(x, y, w, h, radius, 7, SaturnStyle.alpha(accent, .7f));
            r.sdf.roundedRect(x, y, w, h, radius, accent);
            r.sdf.border(x, y, w, h, radius, 1.4f, 0xFFFFFFFF);
            return HudStyle.on(accent);
        }
        r.sdf.roundedRect(x, y + 1.5f, w, h, radius, 0x60000000);
        r.sdf.roundedRect(x, y, w, h, radius, keyFill(bound, hover));
        r.sdf.border(x, y, w, h, radius, 1, bound ? HudStyle.accent() : PageStyle.glow(0x24, 0x70, hover));
        return bound ? 0xFFFFFFFF : SaturnStyle.mix(0xFF9A9CAB, 0xFFFFFFFF, hover);
    }

    private static int keyFill(boolean bound, float hover) {
        int fill = SaturnStyle.mix(HudStyle.base(), 0xFFFFFFFF, .05f + .07f * hover);
        return bound ? SaturnStyle.mix(fill, SaturnStyle.accent(), .42f + .15f * hover) : fill;
    }

    private static void badge(Renderer2D r, int count, float x, float y) {
        int color = HudStyle.accent();
        r.sdf.circle(x, y, 6.5f, color);
        PageStyle.semibold(r).centeredInBox(Integer.toString(count), x - 6.5f, y - 6.5f, 13, 13, 8.5f, HudStyle.on(color));
    }

    private static void arrow(Renderer2D r, int code, float x, float y, int color) {
        float dx = code == InputConstants.KEY_LEFT ? -1 : code == InputConstants.KEY_RIGHT ? 1 : 0;
        float dy = code == InputConstants.KEY_UP ? -1 : code == InputConstants.KEY_DOWN ? 1 : 0;
        float tipX = x + dx * 4.5f, tipY = y + dy * 4.5f;
        r.sdf.roundLine(x - dx * 4.5f, y - dy * 4.5f, tipX, tipY, 1.5f, color);
        r.sdf.roundLine(tipX, tipY, tipX - dx * 3.5f - dy * 3.5f, tipY - dy * 3.5f - dx * 3.5f, 1.5f, color);
        r.sdf.roundLine(tipX, tipY, tipX - dx * 3.5f + dy * 3.5f, tipY - dy * 3.5f + dx * 3.5f, 1.5f, color);
    }

    private void drawMouse(Renderer2D r, Map<Integer, Integer> counts) {
        float x = PAD + MOUSE_X, y = PAD, w = MOUSE_WIDTH, h = BOARD_HEIGHT - PAD * 2;
        float radius = w / 2, middle = x + w / 2, split = y + h * .42f;
        // The side buttons stick out from under the left edge.
        side(r, counts, InputConstants.MOUSE_BUTTON_5, x - 10, split + 12);
        side(r, counts, InputConstants.MOUSE_BUTTON_4, x - 10, split + 48);
        r.sdf.roundedRect(x, y + 2, w, h, radius, 0x60000000);
        r.sdf.roundedRect(x, y, w, h, radius, SaturnStyle.mix(HudStyle.base(), 0xFFFFFFFF, .05f));
        half(r, counts, InputConstants.MOUSE_BUTTON_LEFT, "LMB", x, middle - 1, split);
        half(r, counts, InputConstants.MOUSE_BUTTON_RIGHT, "RMB", middle + 1, x + w, split);
        r.fill(middle - .75f, y + 1, 1.5f, split - y, 0x38FFFFFF, false);
        r.fill(x + 1, split, w - 2, 1.5f, 0x38FFFFFF, false);
        r.sdf.border(x, y, w, h, radius, 1.2f, 0x55FFFFFF);

        int wheel = mouse(InputConstants.MOUSE_BUTTON_MIDDLE);
        float wheelY = y + 30, wheelH = split - y - 44;
        float hover = target("key" + wheel, middle - 10, wheelY, 20, wheelH, () -> pick(wheel));
        int count = counts.getOrDefault(wheel, 0);
        int ink = cap(r, middle - 10, wheelY, 20, wheelH, 10, count > 0, selected == wheel, hover);
        for (int i = -1; i <= 1; i++) r.sdf.roundedRect(middle - 4, wheelY + wheelH / 2 + i * 7 - .75f, 8, 1.5f, .75f, ink);
        if (count > 1) badge(r, count, middle + 9, wheelY + 3);
        PageStyle.heavy(r).centeredInBox("SATURN", x, split, w, y + h - split, 11, 0x66FFFFFF);
    }

    private void half(Renderer2D r, Map<Integer, Integer> counts, int button, String label, float left, float right, float split) {
        int code = mouse(button);
        float x = PAD + MOUSE_X, h = BOARD_HEIGHT - PAD * 2;
        int count = counts.getOrDefault(code, 0);
        float hover = target("key" + code, left, PAD, right - left, split - PAD, () -> pick(code));
        boolean chosen = selected == code;
        int fill = chosen ? SaturnStyle.accent() : keyFill(count > 0, hover);
        r.sdf.clippedRoundedRect(x, PAD, MOUSE_WIDTH, h, MOUSE_WIDTH / 2, fill, left - (left == x ? 1 : 0), PAD - 1,
                right + (right == x + MOUSE_WIDTH ? 1 : 0), split);
        int ink = chosen ? HudStyle.on(SaturnStyle.accent()) : count > 0 ? 0xFFFFFFFF : SaturnStyle.mix(0xFF9A9CAB, 0xFFFFFFFF, hover);
        float shift = left == x ? 5 : -5;
        PageStyle.semibold(r).centeredInBox(label, left + shift - (left == x ? 4 : -4), split - 30, right - left, 22, 10, ink);
        if (count > 1) badge(r, count, (left + right) / 2 + shift, split - 42);
    }

    private void side(Renderer2D r, Map<Integer, Integer> counts, int button, float x, float y) {
        int code = mouse(button);
        int count = counts.getOrDefault(code, 0);
        float hover = target("key" + code, x, y, 10, 30, () -> pick(code));
        cap(r, x, y, 18, 30, 5, count > 0, selected == code, hover);
    }

    private void drawList(Renderer2D r, List<Entry> entries) {
        float top = BOARD_HEIGHT + LIST_GAP;
        listHeight = Math.max(0, height - top);
        contentHeight = entries.size() * (ROW + ROW_GAP) - ROW_GAP;
        scrollTarget = Math.clamp(scrollTarget, 0, Math.max(0, contentHeight - listHeight));
        scroll = still ? scrollTarget : FrameClock.approach(scroll, scrollTarget, 22, delta);
        if (entries.isEmpty()) {
            PageStyle.card(r, 0, top, WIDTH, Math.min(72, listHeight), 0);
            String title = selected == NONE ? "No keybinds yet" : "Nothing is bound to " + name(selected);
            String text = selected == NONE ? "Middle-click a module in its category to give it a key." : "Click the key again to see every keybind.";
            PageStyle.semibold(r).centeredInBox(title, 0, top + 14, WIDTH, 22, PageStyle.TITLE, 0xFFFFFFFF);
            r.text.centeredInBox(text, 0, top + 36, WIDTH, 20, PageStyle.TEXT, 0xFFA8AABA);
            return;
        }
        boolean bar = contentHeight > listHeight + 1;
        float width = WIDTH - (bar ? 14 : 0);
        try (var clip = r.clips.push(0, top, WIDTH, listHeight)) {
            for (int i = 0; i < entries.size(); i++) {
                float y = top + i * (ROW + ROW_GAP) - scroll;
                if (y + ROW <= top || y >= top + listHeight) continue;
                float enter = still ? 1 : UiFx.out((listAge - (i - scroll / (ROW + ROW_GAP)) * .03f) / .32f);
                if (enter <= .01f) continue;
                try (var fade = r.pushOpacity(enter)) {
                    drawRow(r, entries.get(i), y + (1 - enter) * 16, width, top);
                }
            }
        }
        if (!bar) return;
        float thumb = Math.max(28, listHeight * listHeight / contentHeight);
        float place = top + (listHeight - thumb) * Math.clamp(scroll / (contentHeight - listHeight), 0, 1);
        r.sdf.roundedRect(WIDTH - 5, top, 5, listHeight, 2.5f, 0x18FFFFFF);
        r.sdf.roundedRect(WIDTH - 5, place, 5, thumb, 2.5f, HudStyle.accent());
    }

    private void drawRow(Renderer2D r, Entry entry, float y, float width, float listTop) {
        Module module = entry.module();
        BindSetting bind = entry.bind();
        String id = module.name() + "/" + entry.name();
        boolean listening = host.listening() == bind;
        boolean over = mouseY >= listTop && mouseY < listTop + listHeight && mouseX >= 0 && mouseX < width && mouseY >= y && mouseY < y + ROW;
        PageStyle.card(r, 0, y, width, ROW, motion("row" + id, over));
        if (listening) r.sdf.border(0, y, width, ROW, PageStyle.CARD_RADIUS, 1.4f, HudStyle.accent());

        float capY = y + (ROW - 32) / 2;
        float hover = rowTarget("cap" + id, 12, capY, KEYCAP, 32, listTop, () -> pick(bind.get()));
        int ink = cap(r, 12, capY, KEYCAP, 32, 7, true, false, hover);
        String key = listening ? "..." : bind.displayValue();
        var font = PageStyle.semibold(r);
        float keySize = 12 * Math.min(1, (KEYCAP - 12) / Math.max(1, font.measure(key, 12).width()));
        font.centeredInBox(key, 12, capY, KEYCAP, 32, keySize, ink);

        float textX = 12 + KEYCAP + 18;
        font.draw(module.name(), textX, font.topInBox(y + 8, 18, PageStyle.TITLE), PageStyle.TITLE, 0xFFFFFFFF);
        if (module.isEnabled()) {
            r.sdf.circle(textX + font.measure(module.name(), PageStyle.TITLE).width() + 11, y + 17, 3.2f, HudStyle.accent());
        }
        String about = module.category().title() + (entry.name().isEmpty() ? "" : "  \u00b7  " + entry.name());
        r.text.draw(about, textX, r.text.topInBox(y + 26, 16, PageStyle.TEXT), PageStyle.TEXT, 0xFFA8AABA);

        // Toggle or Hold, Rebind, Clear: one strip with the main action in the middle.
        float stripY = y + (ROW - 34) / 2, stripX = width - 12 - ACTION * 3 - 4;
        r.sdf.roundedRect(stripX, stripY, ACTION * 3 + 4, 34, 9, 0x40000000);
        r.sdf.border(stripX, stripY, ACTION * 3 + 4, 34, 9, 1, 0x22FFFFFF);
        if (bind == module.bind()) {
            action(r, "mode" + id, module.bindMode().displayValue(), stripX + 2, stripY + 2, listTop, false, () -> module.bindMode().cycle());
        } else {
            // A key that does something of its own has no such choice.
            r.text.centeredInBox("Own action", stripX + 2, stripY + 2, ACTION, 30, 10, 0xFF7E8090);
        }
        action(r, "rebind" + id, listening ? "Press a key" : "Rebind", stripX + 2 + ACTION, stripY + 2, listTop, true, () -> {
            followed = bind;
            host.listen(bind);
        });
        if (host.removable(bind)) {
            action(r, "clear" + id, "Clear", stripX + 2 + ACTION * 2, stripY + 2, listTop, false, () -> {
                bind.bind(NONE);
                host.sound(false);
            });
        } else {
            r.text.centeredInBox("Clear", stripX + 2 + ACTION * 2, stripY + 2, ACTION, 30, 11, 0xFF5E6070);
        }
    }

    private void action(Renderer2D r, String id, String text, float x, float y, float listTop, boolean main, Runnable action) {
        float hover = rowTarget(id, x, y, ACTION, 30, listTop, action);
        if (main) {
            PageStyle.button(r, text, x, y, ACTION, 30, hover, true);
            return;
        }
        if (hover > .01f) r.sdf.roundedRect(x, y, ACTION, 30, 7, SaturnStyle.alpha(0xFFFFFFFF, .12f * hover));
        PageStyle.semibold(r).centeredInBox(text, x, y, ACTION, 30, 11, SaturnStyle.mix(0xFFB4B6C6, 0xFFFFFFFF, hover));
    }

    // ------------------------------------------------------------------ input

    /** Notes something that can be clicked and gives how far it is lit by the mouse. Later ones lie on top. */
    private float target(String id, float x, float y, float w, float h, Runnable action) {
        Target target = new Target(id, x, y, w, h, action);
        targets.add(target);
        return motion(id, target.contains(mouseX, mouseY));
    }

    /** Like target, but only the part inside the list counts. */
    private float rowTarget(String id, float x, float y, float w, float h, float listTop, Runnable action) {
        float top = Math.max(y, listTop), bottom = Math.min(y + h, listTop + listHeight);
        return bottom <= top ? 0 : target(id, x, top, w, bottom - top, action);
    }

    private float motion(String id, boolean on) {
        float goal = on ? 1 : 0, now = motions.getOrDefault(id, 0f);
        float next = still ? goal : FrameClock.approach(now, goal, 20, delta);
        if (Math.abs(next - goal) < .01f) next = goal;
        if (next == 0) motions.remove(id);
        else motions.put(id, next);
        return next;
    }

    private Target at(float mx, float my) {
        float x = (mx - pageX) / scale, y = (my - pageY) / scale;
        for (int i = targets.size() - 1; i >= 0; i--) if (targets.get(i).contains(x, y)) return targets.get(i);
        return null;
    }

    /** Name of the control under the mouse, for the hover sound, or null. */
    String targetAt(float mx, float my) {
        Target target = at(mx, my);
        return target == null ? null : target.id();
    }

    /** The key or mouse button drawn under the mouse, or -1. */
    int keyAt(float mx, float my) {
        String id = targetAt(mx, my);
        return id != null && id.startsWith("key") ? Integer.parseInt(id.substring(3)) : NONE;
    }

    void click(float mx, float my) {
        Target target = at(mx, my);
        if (target != null) target.action().run();
    }

    void scroll(double amount) {
        scrollTarget = Math.clamp(scrollTarget - (float) amount * (ROW + ROW_GAP) * 1.5f, 0, Math.max(0, contentHeight - listHeight));
    }

    /** Goes back to the full list. False when it was already there. */
    boolean showAll() {
        if (selected == NONE) return false;
        selected = NONE;
        scroll = scrollTarget = 0;
        return true;
    }

    private void pick(int code) {
        selected = selected == code ? NONE : code;
        scroll = scrollTarget = 0;
        listAge = 0;
        for (Key key : KEYS) {
            if (key.code() != code) continue;
            waveX = PAD + (key.x() + key.w() / 2) * PITCH;
            waveY = PAD + (key.y() + key.h() / 2) * PITCH;
            waveAge = 0;
        }
    }

    String subtitle() {
        return selected == NONE ? "Select a key or mouse button to view its bindings." : "Showing " + name(selected) + ". Click it again to see every keybind.";
    }

    private static String name(int code) {
        var bind = new BindSetting();
        bind.bind(code);
        return bind.displayValue();
    }
}
