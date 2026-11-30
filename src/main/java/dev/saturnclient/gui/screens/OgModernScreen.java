package dev.saturnclient.gui.screens;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.gui.fc27.FcScreen;
import dev.saturnclient.renderer.FrameClock;
import dev.saturnclient.renderer.Renderer2D;
import dev.saturnclient.renderer.SaturnStyle;
import dev.saturnclient.renderer.TextRenderer;
import dev.saturnclient.settings.ActionSetting;
import dev.saturnclient.settings.BindSetting;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.ChoiceSetting;
import dev.saturnclient.settings.ColorSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.settings.Setting;
import dev.saturnclient.settings.SliderSetting;
import dev.saturnclient.systems.beta.BetaBuildInfo;
import dev.saturnclient.systems.hud.HudElement;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.systems.modules.ModuleManager;
import dev.saturnclient.systems.modules.client.ClickGuiModule;
import dev.saturnclient.systems.modules.render.DynamicIslandModule;

import com.mojang.blaze3d.platform.InputConstants;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Warm, fixed-layout OG menu: category rail, live module list, and an inline settings pane.
 * Every row, count, and control is read from the live module manager and its settings.
 */
public final class OgModernScreen extends Screen {
    private static final float VIEW_WIDTH = 1058;
    private static final float VIEW_HEIGHT = 686;

    private static final int BACKDROP_TOP = 0xFF1D1912;
    private static final int BACKDROP_MIDDLE = 0xFF301F0B;
    private static final int BACKDROP_BOTTOM = 0xFF4B3316;
    private static final int PANEL_TOP = 0xF55E411C;
    private static final int PANEL_BOTTOM = 0xF73A2814;
    private static final int RAIL_TOP = 0xF2422C12;
    private static final int RAIL_BOTTOM = 0xF2523616;
    private static final int DEEP = 0xE62A1C0C;
    private static final int CONTROL = 0xFF422C12;
    private static final int CONTROL_SOFT = 0xB3422C12;
    private static final int TRACK = 0xFF6A4F2A;
    private static final int CREAM = 0xFFF4E7D1;
    private static final int MUTED = 0xFFC2A47A;
    private static final int FAINT = 0xFFA98E68;
    private static final int HEART_FULL = 0xFFFC1313;
    private static final int HEART_EMPTY = 0xFF767575;

    private static final float PANEL_X = 48;
    private static final float PANEL_Y = 64;
    private static final float PANEL_W = 962;
    private static final float PANEL_H = 558;

    private static final float RAIL_X = 64;
    private static final float RAIL_Y = 138;
    private static final float RAIL_W = 132;
    private static final float RAIL_H = 458;
    private static final float RAIL_TOP_ROW = 172;
    private static final float RAIL_ROW_STRIDE = 44;
    private static final float RAIL_ROW_HEIGHT = 34;

    private static final float LIST_X = 196;
    private static final float LIST_Y = 138;
    private static final float LIST_W = 348;
    private static final float LIST_H = 458;
    private static final float LIST_ROW_TOP = 192;
    private static final float LIST_ROW_HEIGHT = 40;
    private static final float LIST_ROW_STRIDE = 46;
    private static final float LIST_VIEW_BOTTOM = 534;

    private static final float DETAIL_X = 556;
    private static final float DETAIL_Y = 138;
    private static final float DETAIL_W = 430;
    private static final float DETAIL_H = 458;
    private static final float DETAIL_PAD = 20;
    private static final float DETAIL_LEFT = DETAIL_X + DETAIL_PAD;
    private static final float DETAIL_RIGHT = DETAIL_X + DETAIL_W - DETAIL_PAD;
    private static final float DETAIL_CONTENT_W = DETAIL_RIGHT - DETAIL_LEFT;
    private static final float SETTINGS_TOP = 276;
    private static final float SETTINGS_BOTTOM = 538;

    private static final float SEARCH_X = 740;
    private static final float SEARCH_Y = 82;
    private static final float SEARCH_W = 190;
    private static final float SEARCH_H = 30;
    private static final float HUD_X = 944;
    private static final float HUD_Y = 82;
    private static final float HUD_W = 42;
    private static final float HUD_H = 30;

    private static final float FOOTER_Y = 596;
    private static final float FOOTER_H = 26;
    private static final float[] FOOTER_X = {64, 180, 274, 366, 458};
    private static final float[] FOOTER_W = {108, 86, 84, 84, 68};

    private static final float SETTING_ROW_H = 42;
    private static final float CHOICE_ROW_H = 24;
    private static final float COLOR_FIELD_H = 70;
    private static final float COLOR_FIELD_GAP = 6;
    private static final float HUE_H = 8;
    private static final float HUE_GAP = 8;
    private static final float COLOR_EXTRA_H = COLOR_FIELD_GAP + COLOR_FIELD_H + HUE_GAP + HUE_H + 12;
    private static final float SETTING_FONT = 9;
    private static final float TAG_FONT = 9;
    private static final float TINY_FONT = 8;
    private static final float ROW_FONT = 11;

    private static final Category[] CATEGORIES = {Category.COMBAT, Category.PLAYER, Category.RENDER,
            Category.MOVEMENT, Category.CLIENT, Category.CONFIG};
    private static final String[] RAIL_NAMES = {"Combat", "Player", "Render", "Movement", "Client", "Friends", "Config"};
    private static final int[] RAIL_CATEGORY = {0, 1, 2, 3, 4, 1, 5};

    private final ModuleManager manager;
    private final ClickGuiModule owner;
    private final TextRenderer measureText = new Renderer2D(null).text;
    private final FrameClock clock = new FrameClock();
    private ConfigPanel configPanel;

    private Screen returnTo;
    private Screen cleanViewBackground;
    private Module selected;
    private Setting<?> expanded;
    private Setting<?> dragging;
    private ColorSetting draggedColor;
    private SliderSetting draggedSlider;
    private IntSetting editingSlider;
    private BindSetting binding;
    private boolean draggingHue;

    private int railIndex;
    private boolean friendsOnly;
    private boolean searching;
    private boolean open;
    private boolean closing;

    private String query = "";
    private String sliderText = "";
    private int sliderCaret;
    private long sliderEditedAt;
    private int capturedBindKey = -1;

    private float scale = 1;
    private float originX;
    private float originY;
    private float deltaTime = 1f / 60;
    private float opacity;
    private float listScroll;
    private float listTarget;
    private float settingsScroll;
    private float settingsTarget;
    private float sliderInputLeft;
    private float sliderInputRight;
    private float sliderInputCenterY;
    private float dragRowY;

    public OgModernScreen(ModuleManager manager, ClickGuiModule owner) {
        super(Component.literal("Saturn Client"));
        this.manager = manager;
        this.owner = owner;
    }

    @Override
    protected void init() {
        super.init();
        updateView();
        open = true;
        closing = false;
        releaseDrags();
        stopEditingSlider(false);
        expanded = null;
        searching = false;
        capturedBindKey = -1;
        opacity = 0;
        listScroll = listTarget = 0;
        settingsScroll = settingsTarget = 0;
        if (configPanel == null) {
            configPanel = new ConfigPanel(minecraft);
        } else {
            configPanel.refresh();
            configPanel.resetClock();
        }
        configPanel.unfocus();
        configPanel.shape(DETAIL_Y, DETAIL_H, 9);
        Module first = firstVisible();
        if (first != null) selected = first;
        clock.reset();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return true;
    }

    private void updateView() {
        scale = Math.min(width / VIEW_WIDTH, height / VIEW_HEIGHT);
        originX = (width - VIEW_WIDTH * scale) / 2;
        originY = (height - VIEW_HEIGHT * scale) / 2;
    }

    private float localX(double x) {
        updateView();
        return (float) ((x - originX) / scale);
    }

    private float localY(double y) {
        updateView();
        return (float) ((y - originY) / scale);
    }

    private static boolean inside(float x, float y, float left, float top, float width, float height) {
        return x >= left && x < left + width && y >= top && y < top + height;
    }

    private static void drawLabel(TextRenderer text, String value, float x, float centerY, float size, int color) {
        text.draw(value, x, centerY - text.lineHeight(size) / 2f, size, color);
    }

    private static String fit(TextRenderer text, String value, float size, float width) {
        if (text.measure(value, size).width() <= width) return value;
        String suffix = "...";
        if (text.measure(suffix, size).width() > width) return "";
        int end = value.length();
        while (end > 0 && text.measure(value.substring(0, end) + suffix, size).width() > width) {
            end = value.offsetByCodePoints(end, -1);
        }
        return value.substring(0, end) + suffix;
    }

    private static boolean hasText(Module module, String needle) {
        return module.name().toLowerCase(Locale.ROOT).contains(needle)
                || module.description().toLowerCase(Locale.ROOT).contains(needle);
    }

    private List<Module> visibleModules() {
        String needle = query.strip().toLowerCase(Locale.ROOT);
        List<Module> result = new ArrayList<>();
        for (Module module : manager.modules()) {
            if (module instanceof HudElement && !(module instanceof DynamicIslandModule)) continue;
            if (friendsOnly) {
                if (module.category() != Category.PLAYER
                        || !module.name().toLowerCase(Locale.ROOT).contains("friend")) continue;
            } else if (module.category() != categoryAtRail(railIndex)) {
                continue;
            }
            if (!needle.isEmpty() && !hasText(module, needle)) continue;
            result.add(module);
        }
        return result;
    }

    private Module firstVisible() {
        List<Module> modules = visibleModules();
        return modules.isEmpty() ? null : modules.getFirst();
    }

    private Module selectedModule() {
        List<Module> modules = visibleModules();
        if (selected == null || !modules.contains(selected)) {
            selected = modules.isEmpty() ? null : modules.getFirst();
            settingsScroll = settingsTarget = 0;
            expanded = null;
            stopEditingSlider(false);
            releaseDrags();
        }
        return selected;
    }

    private int countFor(Category category) {
        int count = 0;
        for (Module module : manager.modules()) {
            if (module.category() == category && !(module instanceof HudElement)) count++;
            if (module.category() == category && module instanceof DynamicIslandModule) count++;
        }
        return count;
    }

    private int friendCount() {
        int count = 0;
        for (Module module : manager.modules()) {
            if (module.category() == Category.PLAYER
                    && module.name().toLowerCase(Locale.ROOT).contains("friend")) count++;
        }
        return count;
    }

    private static Category categoryAtRail(int index) {
        return CATEGORIES[RAIL_CATEGORY[index]];
    }

    private String viewTitle() {
        if (friendsOnly) return "FRIENDS";
        return categoryAtRail(railIndex).name();
    }

    private float maxListScroll() {
        return Math.max(0, visibleModules().size() * LIST_ROW_STRIDE
                - (LIST_VIEW_BOTTOM - LIST_ROW_TOP));
    }

    private float settingsHeight(Module module) {
        if (module == null) return 0;
        float height = 0;
        for (Setting<?> setting : module.settings()) {
            if (!setting.isVisible()) continue;
            height += SETTING_ROW_H;
            if (setting != expanded) continue;
            if (setting instanceof ChoiceSetting choice) {
                height += Math.min(choice.choices().size(), 8) * CHOICE_ROW_H + 4;
            } else if (setting instanceof ColorSetting) {
                height += COLOR_EXTRA_H;
            }
        }
        return height;
    }

    private float maxSettingsScroll() {
        return Math.max(0, settingsHeight(selectedModule()) - (SETTINGS_BOTTOM - SETTINGS_TOP));
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        Screen behind = cleanViewBackground;
        if (behind != null && behind != this && !(behind instanceof FcScreen)
                && !(behind instanceof HudEditorScreen) && !(behind instanceof OgModernScreen)) {
            behind.extractBackground(graphics, -1, -1, partialTick);
            graphics.nextStratum();
            behind.extractRenderState(graphics, -1, -1, partialTick);
        } else if (minecraft.level == null) {
            extractPanorama(graphics, partialTick);
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        deltaTime = clock.nextDelta();
        updateView();
        opacity = FrameClock.approach(opacity, closing ? 0 : 1, closing ? 32 : 24, deltaTime);
        if (closing && opacity < 0.015f) {
            finishClose();
            return;
        }

        listTarget = Math.clamp(listTarget, 0, maxListScroll());
        listScroll = FrameClock.approach(listScroll, listTarget, 22, deltaTime);
        if (Math.abs(listScroll - listTarget) < 0.05f) listScroll = listTarget;

        settingsTarget = Math.clamp(settingsTarget, 0, maxSettingsScroll());
        settingsScroll = FrameClock.approach(settingsScroll, settingsTarget, 22, deltaTime);
        if (Math.abs(settingsScroll - settingsTarget) < 0.05f) settingsScroll = settingsTarget;

        graphics.nextStratum();
        try (Renderer2D renderer = new Renderer2D(graphics, TextRenderer.Font.INTER)) {
            renderer.opacity(opacity);
            renderer.gradient(0, 0, width, height, BACKDROP_TOP, BACKDROP_MIDDLE,
                    BACKDROP_BOTTOM, BACKDROP_TOP);
            graphics.pose().pushMatrix();
            try {
                graphics.pose().translate(originX, originY);
                graphics.pose().scale(scale, scale);
                float mx = localX(mouseX);
                float my = localY(mouseY);
                drawBackdrop(renderer);
                drawPanel(renderer, mx, my);
            } finally {
                graphics.pose().popMatrix();
            }
        }
    }

    private void drawBackdrop(Renderer2D renderer) {
        int faint = SaturnStyle.alpha(0xFF8A6A3B, 0x40);
        renderer.fill(40, 110, 220, 8, faint, false);
        renderer.fill(62, 118, 6, 300, faint, false);
        renderer.fill(232, 118, 6, 300, faint, false);
        renderer.fill(90, 360, 120, 7, SaturnStyle.alpha(0xFFC7A76D, 0x40), false);
        renderer.sdf.roundedRect(760, 260, 250, 120, 18, SaturnStyle.alpha(0xFF422C12, 0x40));
        renderer.sdf.circle(805, 386, 14, BACKDROP_TOP);
        renderer.sdf.circle(960, 386, 14, BACKDROP_TOP);
        renderer.sdf.border(805, 372, 28, 28, 14, 2, SaturnStyle.alpha(SaturnStyle.GOLD, 0x66));
        renderer.sdf.border(960, 372, 28, 28, 14, 2, SaturnStyle.alpha(SaturnStyle.GOLD, 0x66));
        drawHearts(renderer, 704, 46, 3);
    }

    private void drawHearts(Renderer2D renderer, float x, float y, float size) {
        int filled = 10;
        var player = minecraft.player;
        if (player != null && player.getMaxHealth() > 0) {
            filled = Math.clamp((int) Math.ceil(player.getHealth() / player.getMaxHealth() * 10), 0, 10);
        }
        for (int i = 0; i < 10; i++) {
            drawHeart(renderer, x + i * 9 * size, y, size, i < filled ? HEART_FULL : HEART_EMPTY);
        }
    }

    private static void drawHeart(Renderer2D renderer, float x, float y, float size, int color) {
        renderer.fill(x + size, y, 2 * size, size, color, false);
        renderer.fill(x + 4 * size, y, 2 * size, size, color, false);
        renderer.fill(x, y + size, 7 * size, 2 * size, color, false);
        renderer.fill(x + size, y + 3 * size, 5 * size, size, color, false);
        renderer.fill(x + 2 * size, y + 4 * size, 3 * size, size, color, false);
        renderer.fill(x + 3 * size, y + 5 * size, size, size, color, false);
    }

    private void drawPanel(Renderer2D renderer, float mx, float my) {
        renderer.gradient(PANEL_X, PANEL_Y, PANEL_W, PANEL_H, PANEL_TOP, PANEL_BOTTOM,
                PANEL_BOTTOM, PANEL_TOP);
        renderer.sdf.border(PANEL_X, PANEL_Y, PANEL_W, PANEL_H, 14, 1.2f,
                SaturnStyle.alpha(SaturnStyle.GOLD, 0x47));
        renderer.gradient(PANEL_X, PANEL_Y, PANEL_W, 3,
                SaturnStyle.alpha(SaturnStyle.GOLD, 0x1F), SaturnStyle.alpha(SaturnStyle.GOLD, 0x1F),
                SaturnStyle.alpha(SaturnStyle.GOLD, 0x1F), SaturnStyle.alpha(SaturnStyle.GOLD, 0xF2));

        TextRenderer heading = renderer.text.withFont(TextRenderer.Font.INTER_MEDIUM);
        SaturnStyle.orbit(renderer, 86, 98, 13);
        drawLabel(heading, "SATURN CLIENT", 110, 98, 16, CREAM);
        drawLabel(renderer.text, "OG // WARM REFERENCE", 110, 118, TAG_FONT, SaturnStyle.GOLD);

        drawSearch(renderer, mx, my);
        drawHudButton(renderer, mx, my);
        drawRail(renderer, mx, my);
        drawModuleArea(renderer, mx, my);
        drawDetail(renderer, mx, my);
        drawFooter(renderer, mx, my);
    }

    private void drawSearch(Renderer2D renderer, float mx, float my) {
        boolean hot = inside(mx, my, SEARCH_X, SEARCH_Y, SEARCH_W, SEARCH_H);
        renderer.sdf.roundedRect(SEARCH_X, SEARCH_Y, SEARCH_W, SEARCH_H, 7, DEEP);
        renderer.sdf.border(SEARCH_X, SEARCH_Y, SEARCH_W, SEARCH_H, 7, 1,
                SaturnStyle.alpha(SaturnStyle.GOLD, hot || searching ? 0x80 : 0x33));
        float iconX = SEARCH_X + 14;
        float iconY = SEARCH_Y + SEARCH_H / 2;
        renderer.sdf.circle(iconX - 1, iconY - 1, 3.5f, SaturnStyle.GOLD);
        renderer.sdf.roundLine(iconX + 1.5f, iconY + 1.5f, iconX + 5, iconY + 5, 1.3f,
                SaturnStyle.alpha(SaturnStyle.GOLD, 0xB3));

        String text = searching || !query.isEmpty() ? query : "search modules";
        int color = searching || !query.isEmpty() ? CREAM : FAINT;
        float textX = SEARCH_X + 28;
        drawLabel(renderer.text, fit(renderer.text, text, 10, SEARCH_W - 36), textX,
                SEARCH_Y + SEARCH_H / 2, 10, color);
        if (searching && System.nanoTime() / 500_000_000L % 2 == 0) {
            float caret = textX + renderer.text.measure(text, 10).width();
            renderer.fill(caret, SEARCH_Y + 8, 1, SEARCH_H - 16, SaturnStyle.GOLD, false);
        }
    }

    private void drawHudButton(Renderer2D renderer, float mx, float my) {
        boolean hot = inside(mx, my, HUD_X, HUD_Y, HUD_W, HUD_H);
        renderer.sdf.roundedRect(HUD_X, HUD_Y, HUD_W, HUD_H, 7,
                SaturnStyle.alpha(SaturnStyle.GOLD, hot ? 0x3D : 0x1F));
        renderer.sdf.border(HUD_X, HUD_Y, HUD_W, HUD_H, 7, 1,
                SaturnStyle.alpha(SaturnStyle.GOLD, 0x4D));
        drawLabel(renderer.text, "HUD", HUD_X + HUD_W / 2
                - renderer.text.measure("HUD", TAG_FONT).width() / 2, HUD_Y + HUD_H / 2, TAG_FONT,
                SaturnStyle.GOLD);
    }

    private void drawRail(Renderer2D renderer, float mx, float my) {
        renderer.gradient(RAIL_X, RAIL_Y, RAIL_W, RAIL_H, RAIL_TOP, RAIL_TOP, RAIL_BOTTOM, RAIL_BOTTOM);
        renderer.sdf.border(RAIL_X, RAIL_Y, RAIL_W, RAIL_H, 9, 1,
                SaturnStyle.alpha(SaturnStyle.GOLD, 0x24));
        drawLabel(renderer.text, "CATEGORY", RAIL_X + 16, 160, TAG_FONT, SaturnStyle.GOLD);

        for (int i = 0; i < RAIL_NAMES.length; i++) {
            float y = RAIL_TOP_ROW + i * RAIL_ROW_STRIDE;
            boolean active = i == railIndex;
            boolean hot = inside(mx, my, RAIL_X + 12, y, RAIL_W - 24, RAIL_ROW_HEIGHT);
            if (active) {
                renderer.sdf.roundedRect(RAIL_X + 12, y, RAIL_W - 24, RAIL_ROW_HEIGHT, 7,
                        SaturnStyle.alpha(SaturnStyle.GOLD, 0x29));
                renderer.fill(RAIL_X + 12, y, 2, RAIL_ROW_HEIGHT, SaturnStyle.GOLD, false);
            } else if (hot) {
                renderer.sdf.roundedRect(RAIL_X + 12, y, RAIL_W - 24, RAIL_ROW_HEIGHT, 7,
                        SaturnStyle.alpha(CREAM, 0x0D));
            }
            drawLabel(renderer.text, RAIL_NAMES[i], RAIL_X + 28, y + RAIL_ROW_HEIGHT / 2,
                    ROW_FONT, active ? CREAM : MUTED);
            String count = String.format(Locale.ROOT, "%02d",
                    i == 5 ? friendCount() : countFor(CATEGORIES[RAIL_CATEGORY[i]]));
            drawLabel(renderer.text, count, RAIL_X + RAIL_W - 24
                    - renderer.text.measure(count, TINY_FONT).width(), y + RAIL_ROW_HEIGHT / 2,
                    TINY_FONT, MUTED);
        }

        drawLabel(renderer.text, owner.menuStyleKeyLabel() + "  STYLE", RAIL_X + 16, 548,
                TINY_FONT, FAINT);
        drawLabel(renderer.text, owner.themeKeyLabel() + "  THEME", RAIL_X + 16, 564,
                TINY_FONT, FAINT);
        drawLabel(renderer.text, "BIND  G", RAIL_X + 16, 580, TAG_FONT, SaturnStyle.GOLD);
    }

    private void drawModuleArea(Renderer2D renderer, float mx, float my) {
        drawLabel(renderer.text, fit(renderer.text, viewTitle() + " MODULES", TAG_FONT, LIST_W - 20),
                LIST_X + 16, 160, TAG_FONT, SaturnStyle.GOLD);
        drawLabel(renderer.text, "live modules / click to toggle", LIST_X + 16, 178,
                TINY_FONT, FAINT);

        if (categoryAtRail(railIndex) == Category.CONFIG && !friendsOnly) {
            renderer.sdf.roundedRect(LIST_X + 6, LIST_ROW_TOP, LIST_W - 12,
                    LIST_VIEW_BOTTOM - LIST_ROW_TOP, 8, SaturnStyle.alpha(CREAM, 0x08));
            float configX = LIST_X + 14;
            float configY = LIST_ROW_TOP + 6;
            float configW = LIST_W - 28;
            float configH = LIST_VIEW_BOTTOM - LIST_ROW_TOP - 12;
            configPanel.shape(configY, configH, 8);
            try (var clip = renderer.clips.push(LIST_X + 6, LIST_ROW_TOP,
                    LIST_W - 12, LIST_VIEW_BOTTOM - LIST_ROW_TOP)) {
                configPanel.render(renderer, configX, configY, configW, configH, mx, my, SaturnStyle.GOLD);
            }
        } else {
            drawModuleList(renderer, mx, my);
        }

        drawLabel(renderer.text, "CLICK TO TOGGLE  /  SCROLL TO BROWSE", LIST_X + 16, 558,
                TINY_FONT, FAINT);
    }

    private void drawModuleList(Renderer2D renderer, float mx, float my) {
        List<Module> modules = visibleModules();
        int hovered = moduleRowAt(mx, my, modules);
        try (var clip = renderer.clips.push(LIST_X + 6, LIST_ROW_TOP,
                LIST_W - 12, LIST_VIEW_BOTTOM - LIST_ROW_TOP)) {
            if (modules.isEmpty()) {
                drawLabel(renderer.text, "No matching modules", LIST_X + 18, LIST_ROW_TOP + 24,
                        ROW_FONT, MUTED);
            }
            for (int i = 0; i < modules.size(); i++) {
                Module module = modules.get(i);
                float y = LIST_ROW_TOP + i * LIST_ROW_STRIDE - listScroll;
                if (y + LIST_ROW_HEIGHT <= LIST_ROW_TOP || y >= LIST_VIEW_BOTTOM) continue;
                boolean active = module == selected;
                boolean hot = i == hovered;
                if (active) {
                    renderer.sdf.roundedRect(LIST_X + 6, y, LIST_W - 12, LIST_ROW_HEIGHT, 7,
                            SaturnStyle.alpha(SaturnStyle.GOLD, 0x1F));
                    renderer.sdf.border(LIST_X + 6, y, LIST_W - 12, LIST_ROW_HEIGHT, 7, 1,
                            SaturnStyle.alpha(SaturnStyle.GOLD, 0x52));
                    renderer.fill(LIST_X + 6, y + 5, 2, LIST_ROW_HEIGHT - 10, SaturnStyle.GOLD, false);
                } else if (hot) {
                    renderer.sdf.roundedRect(LIST_X + 6, y, LIST_W - 12, LIST_ROW_HEIGHT, 7,
                            SaturnStyle.alpha(CREAM, 0x0A));
                }
                drawLabel(renderer.text, fit(renderer.text, module.name(), ROW_FONT,
                        LIST_W - 76), LIST_X + 20, y + 14, ROW_FONT,
                        active || module.isEnabled() ? CREAM : MUTED);
                drawLabel(renderer.text, fit(renderer.text, module.description(), TINY_FONT,
                        LIST_W - 76), LIST_X + 20, y + 29, TINY_FONT, FAINT);
                drawSwitch(renderer, LIST_X + LIST_W - 18, y + LIST_ROW_HEIGHT / 2,
                        module.isEnabled());
            }
        }
        drawScrollbar(renderer, LIST_X + LIST_W - 2, LIST_ROW_TOP,
                LIST_VIEW_BOTTOM - LIST_ROW_TOP, modules.size() * LIST_ROW_STRIDE, listScroll);
    }

    private void drawDetail(Renderer2D renderer, float mx, float my) {
        renderer.sdf.roundedRect(DETAIL_X, DETAIL_Y, DETAIL_W, DETAIL_H, 9, DEEP);
        renderer.sdf.border(DETAIL_X, DETAIL_Y, DETAIL_W, DETAIL_H, 9, 1,
                SaturnStyle.alpha(SaturnStyle.GOLD, 0x24));
        drawLabel(renderer.text, "SELECTED MODULE", DETAIL_LEFT, 160, TAG_FONT, SaturnStyle.GOLD);

        Module module = selectedModule();
        if (module == null) {
            drawLabel(renderer.text, "NO SELECTION", DETAIL_LEFT, 188, 20, CREAM);
            return;
        }

        TextRenderer heading = renderer.text.withFont(TextRenderer.Font.INTER_MEDIUM);
        drawLabel(heading, fit(heading, module.name().toUpperCase(Locale.ROOT), 20, DETAIL_CONTENT_W),
                DETAIL_LEFT, 188, 20, CREAM);
        try (var clip = renderer.clips.push(DETAIL_LEFT, 202, DETAIL_CONTENT_W, 34)) {
            renderer.text.drawWrapped(module.description(), DETAIL_LEFT, 202, SETTING_FONT,
                    DETAIL_CONTENT_W, MUTED);
        }

        drawLabel(renderer.text, "ENABLED", DETAIL_LEFT, 240, TAG_FONT, MUTED);
        drawSwitch(renderer, DETAIL_RIGHT, 240, module.isEnabled());
        renderer.fill(DETAIL_LEFT, 260, DETAIL_CONTENT_W, 1,
                SaturnStyle.alpha(SaturnStyle.GOLD, 0x24), false);

        try (var clip = renderer.clips.push(DETAIL_LEFT, SETTINGS_TOP,
                DETAIL_CONTENT_W, SETTINGS_BOTTOM - SETTINGS_TOP)) {
            for (Placement placement : placements(module)) {
                drawSetting(renderer, module, placement, mx, my);
            }
            if (module.settings().stream().noneMatch(Setting::isVisible)) {
                drawLabel(renderer.text, "No additional settings", DETAIL_LEFT,
                        SETTINGS_TOP + 18, SETTING_FONT, FAINT);
            }
        }
        drawScrollbar(renderer, DETAIL_RIGHT + 8, SETTINGS_TOP,
                SETTINGS_BOTTOM - SETTINGS_TOP, settingsHeight(module), settingsScroll);

        String status = friendsOnly
                ? "FRIENDS: " + SaturnClient.FRIENDS.list().size() + " SAVED"
                : "MODULES: " + visibleModules().size() + " / " + manager.modules().size();
        drawLabel(renderer.text, status, DETAIL_LEFT, 558, TAG_FONT, SaturnStyle.GOLD);
    }

    private void drawSwitch(Renderer2D renderer, float right, float centerY, boolean enabled) {
        float width = 28;
        float height = 13;
        float left = right - width;
        renderer.sdf.roundedRect(left, centerY - height / 2, width, height, height / 2,
                enabled ? SaturnStyle.GOLD : TRACK);
        float knob = left + height / 2 + (width - height) * (enabled ? 1 : 0);
        renderer.sdf.circle(knob, centerY, height / 2 - 1,
                enabled ? 0xFF2A1C0C : MUTED);
    }

    private record Placement(Setting<?> setting, float y, float height) {
    }

    private List<Placement> placements(Module module) {
        List<Placement> result = new ArrayList<>();
        if (module == null) return result;
        float y = SETTINGS_TOP;
        for (Setting<?> setting : module.settings()) {
            if (!setting.isVisible()) continue;
            float height = SETTING_ROW_H;
            if (setting == expanded) {
                if (setting instanceof ChoiceSetting choice) {
                    height += Math.min(choice.choices().size(), 8) * CHOICE_ROW_H + 4;
                } else if (setting instanceof ColorSetting) {
                    height += COLOR_EXTRA_H;
                }
            }
            result.add(new Placement(setting, y - settingsScroll, height));
            y += height;
        }
        return result;
    }

    private void drawSetting(Renderer2D renderer, Module module, Placement placement,
                             float mx, float my) {
        Setting<?> setting = placement.setting();
        float y = placement.y;
        float centerY = y + SETTING_ROW_H / 2;
        boolean hot = inside(mx, my, DETAIL_LEFT - 4, y, DETAIL_CONTENT_W + 8, SETTING_ROW_H);
        if (hot || setting == expanded) {
            renderer.sdf.roundedRect(DETAIL_LEFT - 4, y + 2, DETAIL_CONTENT_W + 8,
                    SETTING_ROW_H - 4, 5, SaturnStyle.alpha(CREAM, hot ? 0x0A : 0x06));
        }
        renderer.fill(DETAIL_LEFT, y + SETTING_ROW_H - 1, DETAIL_CONTENT_W, 1,
                SaturnStyle.alpha(SaturnStyle.GOLD, 0x14), false);

        String name = setting.name();
        if (setting instanceof BooleanSetting) {
            drawLabel(renderer.text, fit(renderer.text, name, SETTING_FONT,
                    DETAIL_CONTENT_W - 44), DETAIL_LEFT, centerY, SETTING_FONT, MUTED);
            drawSwitch(renderer, DETAIL_RIGHT, centerY, ((BooleanSetting) setting).get());
        } else if (setting instanceof ChoiceSetting choice) {
            drawLabel(renderer.text, fit(renderer.text, name, SETTING_FONT,
                    DETAIL_CONTENT_W - 160), DETAIL_LEFT, centerY, SETTING_FONT, MUTED);
            float boxLeft = DETAIL_RIGHT - 150;
            renderer.sdf.roundedRect(boxLeft, y + 8, 150, 26, 6, CONTROL_SOFT);
            drawLabel(renderer.text, fit(renderer.text, choice.selectedChoice(), SETTING_FONT, 128),
                    boxLeft + 10, centerY, SETTING_FONT, CREAM);
            drawChevron(renderer, DETAIL_RIGHT - 16, centerY, setting == expanded ? -1 : 1);
            if (setting == expanded) {
                drawChoices(renderer, choice, y + SETTING_ROW_H);
            }
        } else if (setting instanceof ColorSetting color) {
            drawLabel(renderer.text, fit(renderer.text, name, SETTING_FONT,
                    DETAIL_CONTENT_W - 120), DETAIL_LEFT, centerY, SETTING_FONT, MUTED);
            String hex = color.displayValue();
            drawLabel(renderer.text, hex, DETAIL_RIGHT - 76, centerY, SETTING_FONT, CREAM);
            renderer.sdf.roundedRect(DETAIL_RIGHT - 16, centerY - 9, 16, 18, 4,
                    SaturnStyle.alpha(color.get(), 0xFF));
            if (setting == expanded) {
                drawColorEditor(renderer, color, y + SETTING_ROW_H);
            }
        } else if (setting instanceof IntSetting number || setting instanceof SliderSetting) {
            drawNumberSetting(renderer, setting, y, centerY);
        } else if (setting instanceof BindSetting bind) {
            drawLabel(renderer.text, fit(renderer.text, name, SETTING_FONT,
                    DETAIL_CONTENT_W - 150), DETAIL_LEFT, centerY, SETTING_FONT, MUTED);
            renderer.sdf.roundedRect(DETAIL_RIGHT - 140, y + 8, 140, 26, 6, CONTROL_SOFT);
            String value = setting == binding ? "Press input..." : bind.displayValue();
            drawLabel(renderer.text, fit(renderer.text, value, SETTING_FONT, 124),
                    DETAIL_RIGHT - 130, centerY, SETTING_FONT,
                    setting == binding ? SaturnStyle.GOLD : CREAM);
        } else if (setting instanceof ActionSetting) {
            drawLabel(renderer.text, fit(renderer.text, name, SETTING_FONT,
                    DETAIL_CONTENT_W - 60), DETAIL_LEFT, centerY, SETTING_FONT, CREAM);
            renderer.sdf.roundedRect(DETAIL_RIGHT - 54, y + 8, 54, 26, 6, CONTROL_SOFT);
            drawLabel(renderer.text, "RUN", DETAIL_RIGHT - 38, centerY, SETTING_FONT, SaturnStyle.GOLD);
        } else {
            drawLabel(renderer.text, fit(renderer.text, name, SETTING_FONT,
                    DETAIL_CONTENT_W * 0.55f), DETAIL_LEFT, centerY, SETTING_FONT, MUTED);
            drawLabel(renderer.text, fit(renderer.text, setting.displayValue(), SETTING_FONT,
                    DETAIL_CONTENT_W * 0.4f), DETAIL_RIGHT
                    - renderer.text.measure(fit(renderer.text, setting.displayValue(), SETTING_FONT,
                    DETAIL_CONTENT_W * 0.4f), SETTING_FONT).width(), centerY, SETTING_FONT, CREAM);
        }
    }

    private void drawNumberSetting(Renderer2D renderer, Setting<?> setting, float y, float centerY) {
        boolean editing = setting == editingSlider;
        String value = numberValue(setting);
        String suffix = numberSuffix(setting);
        float[] bounds = numberBounds(setting);
        float valueWidth = bounds[1] - bounds[0];
        if (editing) {
            sliderInputLeft = bounds[0];
            sliderInputRight = bounds[2];
            sliderInputCenterY = centerY;
        }

        drawLabel(renderer.text, fit(renderer.text, setting.name(), SETTING_FONT,
                DETAIL_CONTENT_W - valueWidth - 12), DETAIL_LEFT, centerY, SETTING_FONT, MUTED);
        drawLabel(renderer.text, value, bounds[0], centerY, SETTING_FONT, SaturnStyle.GOLD);
        if (!suffix.isEmpty()) {
            drawLabel(renderer.text, suffix, bounds[1], centerY, SETTING_FONT, FAINT);
        }
        if (editing) {
            String before = sliderText.substring(0, Math.clamp(sliderCaret, 0, sliderText.length()));
            float caret = bounds[0] + renderer.text.measure(before, SETTING_FONT).width();
            float idle = (System.nanoTime() - sliderEditedAt) * 1e-9f;
            if (idle < 0.5f || idle % 1f < 0.5f) {
                renderer.fill(caret, centerY - 8, 1, 16, SaturnStyle.GOLD, false);
            }
        }

        float trackY = y + 32;
        float trackW = DETAIL_CONTENT_W;
        SliderSetting slider = setting instanceof SliderSetting valueSlider ? valueSlider : null;
        float fraction = slider == null ? 0 : Math.clamp(slider.fraction(), 0, 1);
        renderer.sdf.roundedRect(DETAIL_LEFT, trackY - 2, trackW, 4, 2, TRACK);
        if (fraction > 0) {
            renderer.sdf.roundedRect(DETAIL_LEFT, trackY - 2, trackW * fraction, 4, 2, SaturnStyle.GOLD);
        }
        renderer.sdf.circle(DETAIL_LEFT + trackW * fraction, trackY, 5, CREAM);
    }

    private String displayNumber(Setting<?> setting) {
        if (!(setting instanceof IntSetting number)) return setting.displayValue();
        if (number.get() < number.min() || number.get() > number.max()) return number.displayValue();
        return number.displayValue(number.fraction());
    }

    private static String numberSuffix(Setting<?> setting) {
        return setting instanceof IntSetting number ? number.typedSuffix() : "";
    }

    private String numberValue(Setting<?> setting) {
        if (setting == editingSlider) return sliderText;
        String value = displayNumber(setting);
        String suffix = numberSuffix(setting);
        return !suffix.isEmpty() && value.endsWith(suffix)
                ? value.substring(0, value.length() - suffix.length()) : value;
    }

    /** Returns the value left edge, suffix left edge, and hit-test right edge. */
    private float[] numberBounds(Setting<?> setting) {
        String suffix = numberSuffix(setting);
        float suffixLeft = DETAIL_RIGHT - measureText.measure(suffix, SETTING_FONT).width();
        float left = suffixLeft - measureText.measure(numberValue(setting), SETTING_FONT).width();
        return new float[] {left, suffixLeft, DETAIL_RIGHT};
    }

    private void drawChevron(Renderer2D renderer, float centerX, float centerY, int direction) {
        float tip = direction > 0 ? 4 : -4;
        renderer.sdf.roundLine(centerX - 3, centerY - 2, centerX + tip, centerY + 1, 1.4f, CREAM);
        renderer.sdf.roundLine(centerX + tip, centerY + 1, centerX + 3, centerY - 2, 1.4f, CREAM);
    }

    private void drawChoices(Renderer2D renderer, ChoiceSetting choice, float top) {
        int selected = Math.max(0, choice.choices().indexOf(choice.selectedChoice()));
        int shown = Math.min(choice.choices().size(), 8);
        for (int i = 0; i < shown; i++) {
            float y = top + 2 + i * CHOICE_ROW_H;
            if (y + CHOICE_ROW_H < SETTINGS_TOP || y > SETTINGS_BOTTOM) continue;
            boolean active = i == selected;
            renderer.sdf.roundedRect(DETAIL_LEFT, y, DETAIL_CONTENT_W, CHOICE_ROW_H - 2, 4,
                    active ? SaturnStyle.alpha(SaturnStyle.GOLD, 0x2E) : CONTROL);
            if (active) {
                renderer.fill(DETAIL_LEFT, y + 3, 2, CHOICE_ROW_H - 8, SaturnStyle.GOLD, false);
            }
            drawLabel(renderer.text, fit(renderer.text, choice.choices().get(i), SETTING_FONT,
                    DETAIL_CONTENT_W - 24), DETAIL_LEFT + 12, y + (CHOICE_ROW_H - 2) / 2,
                    SETTING_FONT, active ? SaturnStyle.GOLD : CREAM);
        }
    }

    private void drawColorEditor(Renderer2D renderer, ColorSetting color, float top) {
        float fieldY = top + COLOR_FIELD_GAP;
        float hueY = fieldY + COLOR_FIELD_H + HUE_GAP;
        renderer.colorField(DETAIL_LEFT, fieldY, DETAIL_CONTENT_W, COLOR_FIELD_H, 6,
                ColorSetting.rgb(color.hue(), 1, 1));
        renderer.hueBar(DETAIL_LEFT, hueY, DETAIL_CONTENT_W, HUE_H);
        float cursorX = Math.clamp(DETAIL_LEFT + color.saturation() * DETAIL_CONTENT_W,
                DETAIL_LEFT + 5, DETAIL_RIGHT - 5);
        float cursorY = Math.clamp(fieldY + (1 - color.brightness()) * COLOR_FIELD_H,
                fieldY + 5, fieldY + COLOR_FIELD_H - 5);
        renderer.sdf.circle(cursorX, cursorY, 6, SaturnStyle.alpha(CREAM, 0x66));
        renderer.sdf.circle(cursorX, cursorY, 4, CREAM);
        float hueX = Math.clamp(DETAIL_LEFT + color.hue() * DETAIL_CONTENT_W,
                DETAIL_LEFT + 5, DETAIL_RIGHT - 5);
        renderer.sdf.circle(hueX, hueY + HUE_H / 2, 6, SaturnStyle.alpha(CREAM, 0x66));
        renderer.sdf.circle(hueX, hueY + HUE_H / 2, 4, CREAM);
    }

    private void drawScrollbar(Renderer2D renderer, float x, float top, float height,
                               float content, float scroll) {
        if (content <= height) return;
        float thumb = Math.max(20, height * height / content);
        float position = top + (height - thumb) * Math.clamp(scroll / (content - height), 0, 1);
        renderer.fill(x, top, 2, height, SaturnStyle.alpha(CREAM, 0x14), false);
        renderer.fill(x, position, 2, thumb, SaturnStyle.alpha(SaturnStyle.GOLD, 0x99), false);
    }

    private void drawFooter(Renderer2D renderer, float mx, float my) {
        renderer.fill(PANEL_X, FOOTER_Y, PANEL_W, FOOTER_H, DEEP, false);
        renderer.fill(PANEL_X, FOOTER_Y, PANEL_W, 1, SaturnStyle.alpha(SaturnStyle.GOLD, 0x2B), false);
        String[] labels = {"ESC CLOSE", owner.menuStyleKeyLabel() + " STYLE",
                owner.themeKeyLabel() + " THEME", "FRIENDS", "H HUD"};
        for (int i = 0; i < FOOTER_X.length; i++) {
            float x = FOOTER_X[i];
            boolean hot = inside(mx, my, x - 5, FOOTER_Y, FOOTER_W[i], FOOTER_H);
            if (hot) {
                renderer.fill(x - 5, FOOTER_Y + 3, FOOTER_W[i], FOOTER_H - 6,
                        SaturnStyle.alpha(SaturnStyle.GOLD, 0x18), false);
            }
            drawLabel(renderer.text, labels[i], x, FOOTER_Y + FOOTER_H / 2, TINY_FONT,
                    hot ? SaturnStyle.GOLD : FAINT);
        }
        float buildX = PANEL_X + 500;
        float buildW = PANEL_W - 516;
        boolean buildHot = inside(mx, my, buildX, FOOTER_Y, buildW, FOOTER_H);
        if (buildHot) {
            renderer.fill(buildX, FOOTER_Y + 3, buildW, FOOTER_H - 6,
                    SaturnStyle.alpha(SaturnStyle.GOLD, 0x18), false);
        }
        String tag = fit(renderer.text, BetaBuildInfo.badge() + "  " + BetaBuildInfo.footerLine(),
                TAG_FONT, buildW - 12);
        drawLabel(renderer.text, tag, PANEL_X + PANEL_W - 16
                - renderer.text.measure(tag, TAG_FONT).width(), FOOTER_Y + FOOTER_H / 2,
                TAG_FONT, buildHot ? CREAM : SaturnStyle.GOLD);
    }

    private void copyBuildLine() {
        try {
            minecraft.keyboardHandler.setClipboard(
                    BetaBuildInfo.footerLine() + "\nSHA-256: " + BetaBuildInfo.sha256());
        } catch (RuntimeException ignored) {
            // Clipboard access can be blocked by the host; the footer still shows the build line.
        }
    }

    private int moduleRowAt(float x, float y, List<Module> modules) {
        if (!inside(x, y, LIST_X, LIST_ROW_TOP, LIST_W, LIST_VIEW_BOTTOM - LIST_ROW_TOP)) return -1;
        int row = (int) ((y - LIST_ROW_TOP + listScroll) / LIST_ROW_STRIDE);
        float rowY = LIST_ROW_TOP + row * LIST_ROW_STRIDE - listScroll;
        return row >= 0 && row < modules.size() && rowY >= LIST_ROW_TOP - 0.01f
                && rowY + LIST_ROW_HEIGHT <= LIST_VIEW_BOTTOM + 0.01f ? row : -1;
    }

    private int railAt(float x, float y) {
        if (!inside(x, y, RAIL_X, RAIL_Y, RAIL_W, RAIL_H)) return -1;
        int row = (int) ((y - RAIL_TOP_ROW) / RAIL_ROW_STRIDE);
        if (row < 0 || row >= RAIL_NAMES.length) return -1;
        float rowY = RAIL_TOP_ROW + row * RAIL_ROW_STRIDE;
        return inside(x, y, RAIL_X + 12, rowY, RAIL_W - 24, RAIL_ROW_HEIGHT) ? row : -1;
    }

    private int footerAt(float x, float y) {
        if (!inside(x, y, PANEL_X, FOOTER_Y, PANEL_W, FOOTER_H)) return -1;
        for (int i = 0; i < FOOTER_X.length; i++) {
            if (inside(x, y, FOOTER_X[i] - 5, FOOTER_Y, FOOTER_W[i], FOOTER_H)) return i;
        }
        return -1;
    }

    private void selectRail(int index) {
        stopEditingSlider(false);
        releaseDrags();
        expanded = null;
        binding = null;
        configPanel.unfocus();
        railIndex = index;
        friendsOnly = index == 5;
        searching = false;
        query = "";
        listScroll = listTarget = 0;
        settingsScroll = settingsTarget = 0;
        selected = firstVisible();
    }

    private void selectModule(Module module) {
        if (selected == module) return;
        stopEditingSlider(false);
        releaseDrags();
        expanded = null;
        binding = null;
        settingsScroll = settingsTarget = 0;
        selected = module;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (closing) return true;
        float x = localX(event.x());
        float y = localY(event.y());
        int button = event.button();

        if (editingSlider != null) {
            if (inside(x, y, sliderInputLeft - 4, sliderInputCenterY - 10,
                    sliderInputRight - sliderInputLeft + 8, 20)) {
                sliderCaret = caretAt(sliderText, x - sliderInputLeft);
                sliderEditedAt = System.nanoTime();
                return true;
            }
            stopEditingSlider(true);
        }
        if (binding != null) {
            binding.bindMouse(button);
            binding = null;
            capturedBindKey = -1;
            return true;
        }
        if (button != InputConstants.MOUSE_BUTTON_LEFT && button != InputConstants.MOUSE_BUTTON_RIGHT) {
            return super.mouseClicked(event, doubleClick);
        }
        boolean left = button == InputConstants.MOUSE_BUTTON_LEFT;
        if (left) configPanel.unfocus();

        if (left && inside(x, y, SEARCH_X, SEARCH_Y, SEARCH_W, SEARCH_H)) {
            searching = true;
            return true;
        }
        if (left && inside(x, y, HUD_X, HUD_Y, HUD_W, HUD_H)) {
            owner.openHudEditor();
            return true;
        }
        if (left && inside(x, y, PANEL_X + 500, FOOTER_Y, PANEL_W - 516, FOOTER_H)) {
            copyBuildLine();
            return true;
        }
        int footer = footerAt(x, y);
        if (left && footer >= 0) {
            switch (footer) {
                case 0 -> closeMenu();
                case 1 -> owner.cycleMenuStyle();
                case 2 -> owner.cycleTheme();
                case 3 -> selectRail(5);
                case 4 -> owner.openHudEditor();
                default -> {
                }
            }
            return true;
        }
        int rail = railAt(x, y);
        if (rail >= 0) {
            selectRail(rail);
            return true;
        }

        boolean config = categoryAtRail(railIndex) == Category.CONFIG && !friendsOnly;
        if (config && inside(x, y, LIST_X + 6, LIST_ROW_TOP,
                LIST_W - 12, LIST_VIEW_BOTTOM - LIST_ROW_TOP)) {
            configPanel.mouseClicked(x, y, button);
            return true;
        }

        List<Module> modules = visibleModules();
        int row = moduleRowAt(x, y, modules);
        if (row >= 0) {
            Module module = modules.get(row);
            selectModule(module);
            if (left) module.toggle();
            return true;
        }

        Module module = selectedModule();
        if (module != null && left && clickSetting(module, x, y)) {
            return true;
        }
        return false;
    }

    private boolean clickSetting(Module module, float x, float y) {
        if (!inside(x, y, DETAIL_LEFT - 4, SETTINGS_TOP,
                DETAIL_CONTENT_W + 8, SETTINGS_BOTTOM - SETTINGS_TOP)) return false;
        for (Placement placement : placements(module)) {
            Setting<?> setting = placement.setting();
            float rowY = placement.y;
            if (rowY >= SETTINGS_TOP - 0.01f && rowY + SETTING_ROW_H <= SETTINGS_BOTTOM + 0.01f
                    && inside(x, y, DETAIL_LEFT - 4, rowY, DETAIL_CONTENT_W + 8, SETTING_ROW_H)) {
                clickSettingRow(setting, rowY, x, y);
                return true;
            }
            if (setting == expanded) {
                if (setting instanceof ChoiceSetting choice
                        && inside(x, y, DETAIL_LEFT, rowY + SETTING_ROW_H,
                        DETAIL_CONTENT_W, Math.min(choice.choices().size(), 8) * CHOICE_ROW_H + 4)) {
                    int index = (int) ((y - rowY - SETTING_ROW_H - 2) / CHOICE_ROW_H);
                    if (index >= 0 && index < Math.min(choice.choices().size(), 8)) {
                        choice.selectChoice(choice.choices().get(index));
                        expanded = null;
                    }
                    return true;
                }
                if (setting instanceof ColorSetting && inColorControl(x, y, rowY)) {
                    draggedColor = (ColorSetting) setting;
                    dragging = setting;
                    dragRowY = rowY;
                    draggingHue = inHueBar(y, rowY);
                    drag(x, y);
                    return true;
                }
            }
        }
        expanded = null;
        return false;
    }

    private void clickSettingRow(Setting<?> setting, float rowY, float x, float y) {
        if (setting instanceof ChoiceSetting) {
            expanded = expanded == setting ? null : setting;
            return;
        }
        if (setting instanceof ColorSetting) {
            expanded = expanded == setting ? null : setting;
            return;
        }
        if (setting instanceof BindSetting bind) {
            binding = bind;
            capturedBindKey = -1;
            configPanel.unfocus();
            return;
        }
        if (setting instanceof IntSetting number && y < rowY + SETTING_ROW_H
                && x >= numberBounds(number)[0] - 4) {
            startEditingSlider(number, x, rowY);
            return;
        }
        if (setting instanceof SliderSetting slider) {
            draggedSlider = slider;
            dragging = setting;
            dragRowY = rowY;
            drag(x, rowY + SETTING_ROW_H / 2);
            return;
        }
        setting.cycle();
    }

    private static boolean inColorField(float x, float y, float rowY) {
        return inside(x, y, DETAIL_LEFT, rowY + SETTING_ROW_H + COLOR_FIELD_GAP,
                DETAIL_CONTENT_W, COLOR_FIELD_H);
    }

    private static boolean inHueBar(float y, float rowY) {
        float hueY = rowY + SETTING_ROW_H + COLOR_FIELD_GAP + COLOR_FIELD_H + HUE_GAP;
        return y >= hueY && y < hueY + HUE_H;
    }

    private static boolean inColorControl(float x, float y, float rowY) {
        return inColorField(x, y, rowY) || inside(x, y, DETAIL_LEFT,
                rowY + SETTING_ROW_H + COLOR_FIELD_GAP + COLOR_FIELD_H + HUE_GAP,
                DETAIL_CONTENT_W, HUE_H);
    }

    private void startEditingSlider(IntSetting slider, float clickX, float rowY) {
        editingSlider = slider;
        sliderText = slider.typedValue();
        float[] bounds = numberBounds(slider);
        sliderInputLeft = bounds[0];
        sliderInputRight = bounds[2];
        sliderInputCenterY = rowY + SETTING_ROW_H / 2;
        sliderCaret = caretAt(sliderText, clickX - sliderInputLeft);
        sliderEditedAt = System.nanoTime();
    }

    private void stopEditingSlider(boolean apply) {
        if (editingSlider == null) return;
        if (apply && !sliderText.isBlank()) {
            try {
                editingSlider.setTyped(Double.parseDouble(sliderText.trim()));
            } catch (NumberFormatException ignored) {
            }
        }
        editingSlider = null;
        sliderText = "";
        sliderCaret = 0;
    }

    private int caretAt(String text, float x) {
        int best = 0;
        float nearest = Float.MAX_VALUE;
        for (int i = 0; i <= text.length(); i++) {
            float distance = Math.abs(measureText.measure(text.substring(0, i), SETTING_FONT).width() - x);
            if (distance < nearest) {
                nearest = distance;
                best = i;
            }
        }
        return best;
    }

    private void drag(float x, float y) {
        if (draggedColor != null) {
            float horizontal = Math.clamp((x - DETAIL_LEFT) / DETAIL_CONTENT_W, 0, 1);
            if (draggingHue) {
                draggedColor.select(horizontal, draggedColor.saturation(), draggedColor.brightness());
            } else {
                float vertical = Math.clamp((y - dragRowY - SETTING_ROW_H - COLOR_FIELD_GAP)
                        / COLOR_FIELD_H, 0, 1);
                draggedColor.select(draggedColor.hue(), horizontal, 1 - vertical);
            }
        } else if (draggedSlider != null) {
            float fraction = Math.clamp((x - DETAIL_LEFT) / DETAIL_CONTENT_W, 0, 1);
            draggedSlider.setFraction(fraction);
        }
    }

    private void releaseDrags() {
        dragging = null;
        draggedColor = null;
        draggedSlider = null;
        draggingHue = false;
        dragRowY = 0;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double deltaX, double deltaY) {
        if (closing) return true;
        if (dragging == null) return super.mouseDragged(event, deltaX, deltaY);
        drag(localX(event.x()), localY(event.y()));
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        boolean handled = dragging != null;
        releaseDrags();
        return handled || super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        if (closing) return true;
        float x = localX(mouseX);
        float y = localY(mouseY);
        if (categoryAtRail(railIndex) == Category.CONFIG && !friendsOnly
                && configPanel.mouseScrolled(x, y, vertical)) {
            return true;
        }
        if (inside(x, y, LIST_X, LIST_ROW_TOP, LIST_W, LIST_VIEW_BOTTOM - LIST_ROW_TOP)) {
            listTarget = Math.clamp(listTarget - (float) vertical * LIST_ROW_STRIDE * 2,
                    0, maxListScroll());
            return true;
        }
        Module module = selectedModule();
        if (module != null && inside(x, y, DETAIL_LEFT, SETTINGS_TOP,
                DETAIL_CONTENT_W, SETTINGS_BOTTOM - SETTINGS_TOP)) {
            settingsTarget = Math.clamp(settingsTarget - (float) vertical * SETTING_ROW_H,
                    0, maxSettingsScroll());
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, horizontal, vertical);
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        if (closing || binding != null || capturedBindKey != -1) return true;
        int codepoint = event.codepoint();
        if (editingSlider != null) {
            if (Character.isDigit(codepoint) || codepoint == '.' || codepoint == '-'
                    || codepoint == '+') {
                sliderText = sliderText.substring(0, sliderCaret) + (char) codepoint
                        + sliderText.substring(sliderCaret);
                sliderCaret++;
                sliderEditedAt = System.nanoTime();
            }
            return true;
        }
        if (configPanel.focused()) return configPanel.charTyped(event);
        if (searching) {
            if (query.length() < 42 && codepoint >= 32 && codepoint < 127) {
                query += (char) codepoint;
                listScroll = listTarget = 0;
                settingsScroll = settingsTarget = 0;
                selected = firstVisible();
            }
            return true;
        }
        return super.charTyped(event);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (closing) return true;
        int key = event.key();
        if (key == capturedBindKey) return true;
        if (editingSlider != null) {
            if (key == InputConstants.KEY_ESCAPE) {
                stopEditingSlider(false);
            } else if (key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER) {
                stopEditingSlider(true);
            } else if (key == InputConstants.KEY_BACKSPACE && sliderCaret > 0) {
                sliderText = sliderText.substring(0, sliderCaret - 1) + sliderText.substring(sliderCaret);
                sliderCaret--;
                sliderEditedAt = System.nanoTime();
            } else if (key == InputConstants.KEY_DELETE && sliderCaret < sliderText.length()) {
                sliderText = sliderText.substring(0, sliderCaret) + sliderText.substring(sliderCaret + 1);
                sliderEditedAt = System.nanoTime();
            } else if (key == InputConstants.KEY_LEFT && sliderCaret > 0) {
                sliderCaret--;
            } else if (key == InputConstants.KEY_RIGHT && sliderCaret < sliderText.length()) {
                sliderCaret++;
            } else if (key == InputConstants.KEY_HOME) {
                sliderCaret = 0;
            } else if (key == InputConstants.KEY_END) {
                sliderCaret = sliderText.length();
            }
            return true;
        }
        if (binding != null) {
            capturedBindKey = key;
            boolean escape = key == InputConstants.KEY_ESCAPE;
            if (!escape || binding != owner.bind()) {
                binding.bind(escape || key == InputConstants.KEY_BACKSPACE ? -1 : key);
            }
            binding = null;
            return true;
        }
        if (configPanel.focused()) {
            if (key == InputConstants.KEY_ESCAPE) {
                configPanel.unfocus();
                return true;
            }
            return configPanel.keyPressed(event) || super.keyPressed(event);
        }
        if (searching) {
            if (key == InputConstants.KEY_ESCAPE || key == InputConstants.KEY_RETURN
                    || key == InputConstants.KEY_NUMPADENTER) {
                searching = false;
            } else if (key == InputConstants.KEY_BACKSPACE && !query.isEmpty()) {
                query = query.substring(0, query.length() - 1);
                listScroll = listTarget = 0;
                settingsScroll = settingsTarget = 0;
                selected = firstVisible();
            }
            return true;
        }
        switch (key) {
            case InputConstants.KEY_ESCAPE -> closeMenu();
            case InputConstants.KEY_H -> owner.openHudEditor();
            case InputConstants.KEY_F -> searching = true;
            case InputConstants.KEY_UP -> stepSelection(-1);
            case InputConstants.KEY_DOWN -> stepSelection(1);
            case InputConstants.KEY_RETURN, InputConstants.KEY_NUMPADENTER -> {
                if (selected != null) selected.toggle();
            }
            default -> {
                return super.keyPressed(event);
            }
        }
        return true;
    }

    private void stepSelection(int direction) {
        List<Module> modules = visibleModules();
        if (modules.isEmpty()) return;
        int index = modules.indexOf(selected);
        int next = Math.clamp(index + direction, 0, modules.size() - 1);
        selectModule(modules.get(next));
        float row = next * LIST_ROW_STRIDE;
        float view = LIST_VIEW_BOTTOM - LIST_ROW_TOP;
        if (row < listTarget) listTarget = row;
        else if (row + LIST_ROW_HEIGHT > listTarget + view) {
            listTarget = row + LIST_ROW_HEIGHT - view;
        }
    }

    @Override
    public boolean keyReleased(KeyEvent event) {
        if (event.key() == capturedBindKey) {
            capturedBindKey = -1;
            return true;
        }
        return super.keyReleased(event);
    }

    @Override
    public void tick() {
        super.tick();
        if (closing && opacity < 0.015f) finishClose();
    }

    @Override
    public void onClose() {
        if (!open || closing) return;
        closing = true;
        releaseDrags();
        binding = null;
        expanded = null;
        searching = false;
        stopEditingSlider(false);
        configPanel.unfocus();
        if (owner != null) owner.setEnabled(false);
    }

    private void closeMenu() {
        onClose();
        if (minecraft.gui.screen() == this) finishClose();
    }

    private void finishClose() {
        if (minecraft.gui.screen() == this) {
            minecraft.gui.setScreen(returnTo);
        }
        returnTo = null;
    }

    @Override
    public void removed() {
        releaseDrags();
        binding = null;
        capturedBindKey = -1;
        stopEditingSlider(false);
        configPanel.unfocus();
        if (owner != null && open) owner.setEnabled(false);
        open = false;
        closing = false;
        opacity = 0;
        super.removed();
    }

    public boolean isOpen() {
        return open;
    }

    public boolean isBinding() {
        return binding != null;
    }

    public boolean isTyping() {
        return searching || binding != null || capturedBindKey != -1 || editingSlider != null
                || configPanel.focused();
    }

    public boolean reopen() {
        if (!open) return false;
        closing = false;
        return true;
    }

    public void returnTo(Screen screen) {
        returnTo = screen;
    }

    public Screen returnTo() {
        return returnTo;
    }

    public void cleanViewBackground(Screen screen) {
        cleanViewBackground = screen;
    }

    /** Closes without restoring a previous screen; used when swapping menu styles. */
    public void closeNow() {
        if (!open || closing) return;
        open = false;
        closing = false;
        returnTo = null;
        cleanViewBackground = null;
        releaseDrags();
        binding = null;
        searching = false;
        stopEditingSlider(false);
        configPanel.unfocus();
    }

    public void carryWindow() {
        opacity = 0;
    }

    public void tickClosedAnimations() {
        if (open) return;
        deltaTime = clock.nextDelta();
    }

    public void openHudEditor() {
        stopEditingSlider(false);
        configPanel.unfocus();
        Screen behind = returnTo;
        returnTo = null;
        minecraft.gui.setScreen(new HudEditorScreen(manager, owner::accentColor, behind, true));
    }
}
