package dev.saturnclient.gui.screens;

import static dev.saturnclient.gui.screens.ClickGuiDraw.fitLabel;
import static dev.saturnclient.gui.screens.ClickGuiDraw.label;
import static dev.saturnclient.gui.screens.ClickGuiDraw.mix;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.renderer.FrameClock;
import dev.saturnclient.renderer.Renderer2D;
import dev.saturnclient.renderer.SaturnStyle;
import dev.saturnclient.renderer.SpringAnimation;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class ConfigPanel {
    public enum Hit {
        NONE, NAME, CREATE, CONFIG, SAVE, DELETE
    }

    static final float ROW_HEIGHT = 28;
    private static final float CARD_INSET = 3;
    private static final float CARD_HEIGHT = ROW_HEIGHT - 4;
    private static final float BUTTON_INSET = 6;
    private static final float BUTTON_PAD = 8;
    private static final float BUTTON_GAP = 5;
    private static final float FONT = 13;
    private static final float ACTION_FONT = 10;
    private static final float STATUS_FONT = 11;
    private static final float STATUS_HEIGHT = 22;
    private static final String[] ACTIONS = {"Save", "Delete"};
    private final AnimatedInput text = new AnimatedInput();
    private final SpringAnimation scrollMotion = new SpringAnimation();
    private final Map<String, SpringAnimation> hovers = new HashMap<>();
    private final FrameClock clock = new FrameClock();
    private final EditBox name;
    private List<String> configs = List.of();
    private String loaded = "";
    private String status = "";
    private long statusUntil;
    private long lastRefresh;
    private boolean error;
    private boolean focused;
    private float targetScroll;
    private float scroll;
    private float delta;
    private float x;
    private float y;
    private float width;
    private float height;
    private float[] createBounds = new float[4];
    private float[] nameBounds = new float[4];
    private final Map<String, float[]> actionBounds = new HashMap<>();
    private final Map<String, Float> buttonWidths = new HashMap<>();
    private float shapeTop;
    private float shapeHeight;
    private float shapeRadius;

    public void shape(float top, float height, float radius) {
        shapeTop = top;
        shapeHeight = height;
        shapeRadius = radius;
    }

    private void card(Renderer2D renderer, float top, float height, int color, float radius) {
        if (width <= CARD_INSET * 2 || height <= 0) return;
        renderer.sdf.clippedRoundedRect(x + CARD_INSET, top, width - CARD_INSET * 2, height, radius, color,
                x, shapeTop, x + width, shapeTop + shapeHeight);
    }

    public ConfigPanel(Minecraft client) {
        name = new EditBox(client.font, Component.literal("New config"));
        name.setMaxLength(64);
        name.setResponder(text::changed);
        refresh();
    }

    public void refresh() {
        lastRefresh = System.nanoTime();
        try {
            configs = SaturnClient.CONFIGS.list();
            targetScroll = Math.clamp(targetScroll, 0, maxScroll());
            scroll = Math.clamp(scroll, 0, maxScroll());
        } catch (IOException failure) {
            message(failure.getMessage(), true);
        }
    }

    public int count() {
        return configs.size();
    }

    public String loaded() {
        return loaded;
    }

    public float contentHeight() {
        return ROW_HEIGHT * (1 + configs.size()) + (statusVisible() ? STATUS_HEIGHT : 0);
    }

    public void render(Renderer2D renderer, float x, float y, float width, float height,
                       float mouseX, float mouseY, int accent) {
        this.x = x;
        this.y = y;
        this.width = width;
        this.height = height;
        if (shapeHeight <= 0) shape(y, height, 6);
        delta = clock.nextDelta();
        if (System.nanoTime() - lastRefresh >= 2_000_000_000L) refresh();
        targetScroll = Math.clamp(targetScroll, 0, maxScroll());
        scroll = Math.clamp(scrollMotion.update(targetScroll, 20, delta), 0, maxScroll());
        drawCreateRow(renderer, mouseX, mouseY, accent);
        float listY = listTop();
        float listHeight = listHeight();
        actionBounds.clear();
        try (var clip = renderer.clips.push(x, listY, width, listHeight)) {
            boolean inList = contains(mouseX, mouseY, x, listY, width, listHeight);
            if (configs.isEmpty()) {
                drawEmpty(renderer, listY, listHeight, accent);
            }
            for (int i = 0; i < configs.size(); i++) {
                float rowY = listY + i * ROW_HEIGHT - scroll;
                if (rowY + ROW_HEIGHT < listY || rowY > listY + listHeight) continue;
                drawConfigRow(renderer, configs.get(i), rowY, inList ? mouseX : -10000,
                        inList ? mouseY : -10000, accent);
            }
        }
        if (statusVisible()) {
            drawStatus(renderer, accent);
        }
    }

    private int textColor() {
        return SaturnStyle.text();
    }

    private void drawCreateRow(Renderer2D renderer, float mouseX, float mouseY, int accent) {
        String value = name.getValue().strip();
        boolean canCreate = !value.isEmpty() && !configs.contains(value);
        buttonWidths.put("Create", renderer.text.measure("Create", ACTION_FONT).width()
                + BUTTON_PAD + BUTTON_INSET);
        float[] createBox = buttonBounds("Create", x + width - BUTTON_INSET, y);
        float hover = hover("create", canCreate && contains(mouseX, mouseY,
                createBox[0], createBox[1], createBox[2], createBox[3]));
        int base = SaturnStyle.panelInset();
        int fill = mix(base,
                canCreate ? mix(base, SaturnStyle.accentSoft(), 0.45f) : SaturnStyle.panelSoft(),
                canCreate ? hover : 0);
        card(renderer, y + 2, CARD_HEIGHT, fill, 6);

        float iconX = x + CARD_INSET + 8;
        renderer.sdf.clippedRoundedRect(iconX, y + 8, 12, 12, 4, SaturnStyle.accentSoft(),
                x, shapeTop, x + width, shapeTop + shapeHeight);
        renderer.fill(iconX + 4, y + 10, 4, 8, canCreate ? SaturnStyle.accent() : ClickGuiStyle.disabled());
        renderer.fill(iconX + 2, y + 12, 8, 4, canCreate ? SaturnStyle.accent() : ClickGuiStyle.disabled());

        createBounds = button(renderer, "Create", x + width - BUTTON_INSET, y,
                canCreate ? mix(SaturnStyle.panelSoft(), SaturnStyle.accentSoft(), 0.4f) : SaturnStyle.panelInset(),
                SaturnStyle.accentSoft(),
                canCreate ? mix(textColor(), SaturnStyle.accent(), 0.35f + 0.65f * hover) : ClickGuiStyle.disabled(), hover);
        nameBounds = new float[] {x, y, Math.max(0, createBounds[0] - x), ROW_HEIGHT};
        float textX = iconX + 18;
        text.draw(renderer, name, "New config", focused, textX, y + 4,
                Math.max(20, createBounds[0] - textX - ACTION_FONT), ROW_HEIGHT - 8, accent, delta);
    }

    private void drawConfigRow(Renderer2D renderer, String config, float rowY, float mouseX, float mouseY,
                               int accent) {
        boolean hovered = contains(mouseX, mouseY, x, rowY, width, ROW_HEIGHT);
        float hover = hover("row:" + config, hovered);
        boolean active = config.equals(loaded);
        int base = SaturnStyle.panelInset();
        int rowFill = mix(base,
                active ? mix(base, SaturnStyle.accentSoft(), 0.6f) : SaturnStyle.panelSoft(),
                hover);
        card(renderer, rowY + 2, CARD_HEIGHT, rowFill, 6);
        if (active) {
            renderer.sdf.clippedRoundedRect(x + CARD_INSET + 1, rowY + 5, 3, ROW_HEIGHT - 10, 1.5f, SaturnStyle.accent(),
                    x, shapeTop, x + width, shapeTop + shapeHeight);
        }

        float iconX = x + CARD_INSET + 10;
        renderer.sdf.clippedRoundedRect(iconX, rowY + 8, 12, 12, 4,
                active ? SaturnStyle.accentSoft() : SaturnStyle.track(),
                x, shapeTop, x + width, shapeTop + shapeHeight);
        renderer.fill(iconX + 3, rowY + 13, 6, 2, active ? SaturnStyle.accent() : SaturnStyle.muted());

        float right = x + width - CARD_INSET - BUTTON_INSET;
        for (int i = ACTIONS.length - 1; i >= 0; i--) {
            String action = ACTIONS[i];
            boolean danger = action.equals("Delete");
            buttonWidths.put(action, renderer.text.measure(action, ACTION_FONT).width()
                    + BUTTON_PAD + BUTTON_INSET);
            float[] projected = buttonBounds(action, right, rowY);
            float[] bounds = button(renderer, action, right, rowY,
                    mix(SaturnStyle.panelInset(), SaturnStyle.panelSoft(), 0.35f),
                    danger ? SaturnStyle.danger() : SaturnStyle.accentSoft(),
                    mix(mix(textColor(), danger ? SaturnStyle.danger() : SaturnStyle.accent(), 0.4f),
                            SaturnStyle.text(), 0.65f),
                    hover(action + ":" + config, contains(mouseX, mouseY,
                            projected[0], projected[1], projected[2], projected[3])));
            actionBounds.put(action + ":" + config, bounds);
            right = bounds[0] - BUTTON_GAP;
        }

        float nameLeft = iconX + 18;
        float nameWidth = Math.max(10, right - 4 - nameLeft);
        int color = active ? SaturnStyle.accent() : mix(SaturnStyle.muted(), SaturnStyle.text(), hover);
        label(renderer, fitLabel(renderer, config, FONT, nameWidth), nameLeft, rowY + ROW_HEIGHT / 2, FONT, color);
    }

    private float[] button(Renderer2D renderer, String text, float right, float top,
                           int base, int hot, int color, float amount) {
        float textWidth = renderer.text.measure(text, ACTION_FONT).width();
        buttonWidths.put(text, textWidth + BUTTON_PAD + BUTTON_INSET);
        float[] bounds = buttonBounds(text, right, top);
        int fill = mix(base, hot, amount);
        renderer.sdf.clippedRoundedRect(bounds[0], bounds[1], bounds[2], bounds[3], 5, fill,
                x, shapeTop, x + width, shapeTop + shapeHeight);
        label(renderer, text, bounds[0] + (bounds[2] - textWidth) / 2,
                bounds[1] + bounds[3] / 2, ACTION_FONT, color);
        return bounds;
    }

    private float[] buttonBounds(String text, float right, float top) {
        float buttonWidth = buttonWidths.getOrDefault(text,
                text.length() * (ACTION_FONT * 0.6f) + BUTTON_PAD + BUTTON_INSET);
        return new float[] {right - buttonWidth, top + 4, buttonWidth, ROW_HEIGHT - 8};
    }

    private void drawEmpty(Renderer2D renderer, float listY, float listHeight, int accent) {
        float boxHeight = Math.min(104, listHeight - 26);
        if (boxHeight < 48) return;
        float boxY = listY + 12;
        renderer.sdf.clippedRoundedRect(x + CARD_INSET + 8, boxY, width - (CARD_INSET + 8) * 2, boxHeight, 8,
                SaturnStyle.panelInset(), x, shapeTop, x + width, shapeTop + shapeHeight);
        renderer.sdf.clippedRoundedRect(x + width / 2 - 14, boxY + 16, 28, 28, 8, SaturnStyle.accentSoft(),
                x, shapeTop, x + width, shapeTop + shapeHeight);
        renderer.fill(x + width / 2 - 2, boxY + 22, 4, 16, SaturnStyle.accent());
        renderer.fill(x + width / 2 - 8, boxY + 28, 16, 4, SaturnStyle.accent());
        label(renderer, "No saved configs", x + width / 2 - renderer.text.measure("No saved configs", FONT).width() / 2,
                boxY + boxHeight - 34, FONT, SaturnStyle.text());
        String hint = "Type a name above and press Create.";
        label(renderer, hint, x + width / 2 - renderer.text.measure(hint, STATUS_FONT).width() / 2,
                boxY + boxHeight - 16, STATUS_FONT, SaturnStyle.muted());
    }

    private void drawStatus(Renderer2D renderer, int accent) {
        float toastWidth = Math.min(width - 8, renderer.text.measure(status, STATUS_FONT).width() + 22);
        float left = x + (width - toastWidth) / 2;
        float top = y + height - STATUS_HEIGHT + 2;
        int fill = mix(SaturnStyle.panelInset(), error ? SaturnStyle.danger() : SaturnStyle.accentSoft(), 0.25f);
        renderer.sdf.clippedRoundedRect(left, top, toastWidth, STATUS_HEIGHT - 4, 6, fill,
                x, shapeTop, x + width, shapeTop + shapeHeight);
        label(renderer, fitLabel(renderer, status, STATUS_FONT, toastWidth - 14),
                left + (toastWidth - Math.min(renderer.text.measure(status, STATUS_FONT).width(), toastWidth - 14)) / 2,
                top + (STATUS_HEIGHT - 4) / 2, STATUS_FONT, error ? SaturnStyle.danger() : SaturnStyle.text());
    }

    private float hover(String id, boolean hovered) {
        return Math.clamp(hovers.computeIfAbsent(id, ignored -> new SpringAnimation()).update(hovered ? 1 : 0, 24, delta), 0, 1);
    }

    public boolean focused() {
        return focused;
    }

    public void resetClock() {
        clock.reset();
    }

    public void unfocus() {
        focused = false;
        name.setFocused(false);
    }

    public Hit hitTest(float mouseX, float mouseY) {
        if (!contains(mouseX, mouseY, x, y, width, height)) {
            return Hit.NONE;
        }
        if (validBounds(nameBounds) && contains(mouseX, mouseY,
                nameBounds[0], nameBounds[1], nameBounds[2], nameBounds[3])) {
            return Hit.NAME;
        }
        if (validBounds(createBounds) && contains(mouseX, mouseY,
                createBounds[0], createBounds[1], createBounds[2], createBounds[3])) {
            return Hit.CREATE;
        }
        float listY = listTop();
        if (!contains(mouseX, mouseY, x, listY, width, listHeight())) {
            return Hit.NONE;
        }
        String config = configAt(mouseY);
        if (config == null) {
            return Hit.NONE;
        }
        float rowY = listY + configs.indexOf(config) * ROW_HEIGHT - scroll;
        float right = x + width - CARD_INSET - BUTTON_INSET;
        for (int i = ACTIONS.length - 1; i >= 0; i--) {
            String action = ACTIONS[i];
            float[] bounds = buttonBounds(action, right, rowY);
            if (contains(mouseX, mouseY, bounds[0], bounds[1], bounds[2], bounds[3])) {
                return action.equals("Save") ? Hit.SAVE : Hit.DELETE;
            }
            right = bounds[0] - BUTTON_GAP;
        }
        return Hit.CONFIG;
    }

    public boolean mouseClicked(float mouseX, float mouseY, int button) {
        if (button != InputConstants.MOUSE_BUTTON_LEFT) {
            return false;
        }
        Hit hit = hitTest(mouseX, mouseY);
        switch (hit) {
            case CREATE -> {
                String value = name.getValue().strip();
                if (!value.isEmpty() && !configs.contains(value)) {
                    run("save", value);
                }
                return true;
            }
            case NAME -> {
                focused = true;
                name.setFocused(true);
                name.moveCursorToEnd(false);
                text.edited();
                return true;
            }
            case SAVE, DELETE, CONFIG -> {
                String config = configAt(mouseY);
                if (config == null) {
                    return true;
                }
                String action = switch (hit) {
                    case SAVE -> "save";
                    case DELETE -> "delete";
                    default -> "load";
                };
                unfocus();
                run(action, config);
                return true;
            }
            default -> {
                unfocus();
                return false;
            }
        }
    }

    private String configAt(float mouseY) {
        int index = (int) ((mouseY - listTop() + scroll) / ROW_HEIGHT);
        return index < 0 || index >= configs.size() ? null : configs.get(index);
    }

    private static boolean validBounds(float[] bounds) {
        return bounds != null && bounds.length == 4 && bounds[2] > 0 && bounds[3] > 0;
    }

    public boolean mouseScrolled(float mouseX, float mouseY, double amount) {
        if (!contains(mouseX, mouseY, x, listTop(), width, listHeight())) return false;
        targetScroll = Math.clamp(targetScroll - (float) amount * ROW_HEIGHT, 0, maxScroll());
        return true;
    }

    public boolean keyPressed(KeyEvent event) {
        if (!focused) return false;
        if (event.key() == InputConstants.KEY_RETURN || event.key() == InputConstants.KEY_NUMPADENTER) {
            String value = name.getValue().strip();
            if (!value.isEmpty() && !configs.contains(value)) run("save", value);
            return true;
        }
        if (event.key() == InputConstants.KEY_ESCAPE) {
            unfocus();
            return true;
        }
        if (name.keyPressed(event)) {
            text.edited();
            return true;
        }
        return false;
    }

    public boolean charTyped(CharacterEvent event) {
        return focused && name.charTyped(event);
    }

    private void run(String action, String config) {
        if (config.isEmpty()) {
            message("Enter a config name", true);
            return;
        }
        try {
            switch (action) {
                case "save" -> SaturnClient.CONFIGS.save(config);
                case "load" -> SaturnClient.CONFIGS.load(config);
                case "delete" -> SaturnClient.CONFIGS.delete(config);
                default -> throw new IllegalArgumentException("Unknown config action");
            }
            if (action.equals("delete")) {
                if (loaded.equals(config)) loaded = "";
            } else {
                loaded = config;
            }
            if (action.equals("save")) name.setValue("");
            refresh();
            message((action.equals("save") ? "Saved " : action.equals("load") ? "Loaded " : "Deleted ") + config, false);
        } catch (IOException | IllegalArgumentException failure) {
            message(failure.getMessage(), true);
        }
    }

    private void message(String text, boolean error) {
        status = text == null ? "Could not access configs" : text;
        this.error = error;
        statusUntil = System.nanoTime() + (error ? 6_000_000_000L : 3_000_000_000L);
    }

    private boolean statusVisible() {
        return !status.isEmpty() && System.nanoTime() < statusUntil;
    }

    private float listTop() {
        return y + ROW_HEIGHT;
    }

    private float listHeight() {
        return Math.max(0, height - ROW_HEIGHT - (statusVisible() ? STATUS_HEIGHT : 0));
    }

    private float maxScroll() {
        return Math.max(0, configs.size() * ROW_HEIGHT - listHeight());
    }

    private static boolean contains(float mouseX, float mouseY, float x, float y, float width, float height) {
        return mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height;
    }
}
