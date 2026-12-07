package dev.saturnclient.gui.screens;

import dev.saturnclient.SaturnClient;

import dev.saturnclient.audio.SaturnSounds;
import dev.saturnclient.audio.UiSounds;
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
import dev.saturnclient.settings.StringSetting;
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
import net.minecraft.resources.Identifier;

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

    private static final int BACKDROP_TOP = 0xFF181818;
    private static final int BACKDROP_MIDDLE = 0xFF1E1E1E;
    private static final int BACKDROP_BOTTOM = 0xFF313131;
    private static final int PANEL_TOP = 0xF53E3E3E;
    private static final int PANEL_BOTTOM = 0xF7272727;
    private static final int RAIL_TOP = 0xF22B2B2B;
    private static final int RAIL_BOTTOM = 0xF2353535;
    private static final int DEEP = 0xE61B1B1B;
    private static final int CONTROL = 0xFF2B2B2B;
    private static final int CONTROL_SOFT = 0xB32B2B2B;
    private static final int TRACK = 0xFF4C4C4C;
    private static final int CREAM = 0xFFE4E4E4;
    private static final int MUTED = 0xFFA0A0A0;
    private static final int FAINT = 0xFF8A8A8A;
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
    private static final float RAIL_ROW_STRIDE = 37;
    private static final float RAIL_ROW_HEIGHT = 30;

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
    private static final float[] FOOTER_X = {64, 180, 274, 358};
    private static final float[] FOOTER_W = {108, 86, 84, 68};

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

    private static final Category[] CATEGORIES = {Category.COMBAT, Category.PLAYER, Category.RENDER, Category.MOVEMENT, Category.CLIENT,
            Category.HUD, Category.CONFIG};
    private static final String[] RAIL_NAMES = {"Combat", "Player", "Render", "Movement", "Client", "HUD", "Friends", "Config"};
    private static final int[] RAIL_CATEGORY = {0, 1, 2, 3, 4, 5, -1, 6};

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
    private StringSetting editingText;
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
    private boolean orbitHome = true;
    private int orbitSelected = 0;
    private int orbitCategory = -1;
    private Module orbitDetail;
    private float orbitScroll;
    private float orbitTarget;
    private final float[] orbitHover = new float[ORBIT_NAMES.length];
    private final float[] orbitRowHover = new float[256];
    private final float[] orbitRowPop = new float[256];
    private float orbitTime;
    private float orbitSpin;
    private float orbitSpinSpeed = 1;
    private float orbitSpinBase;
    private float orbitPlanetHover;
    /** Seconds since the open category / settings view appeared; drives entrance animations. */
    private float orbitOpenTime;
    private float orbitDetailTime;
    private Module orbitShownDetail;
    private final java.util.IdentityHashMap<Object, float[]> uiAnims = new java.util.IdentityHashMap<>();
    private final java.util.IdentityHashMap<Object, float[]> settingRowAnims = new java.util.IdentityHashMap<>();
    private final float[] orbitRailHover = new float[ORBIT_NAMES.length];
    private final float[] orbitRippleX = new float[256];
    private final float[] orbitRippleY = new float[256];
    private float orbitRailPill = -1;
    private float orbitDetailBlend;
    private float orbitSearchHover;
    private static final float ORBIT_CELL_H = 92, ORBIT_CELL_GAP = 12;
    private float orbitPop;
    private float orbitRingFade = 1;
    private float orbitSphereFade;
    private float orbitSphereGrow;
    private int orbitFadingCategory = -1;
    private boolean orbitClosing;
    private static final String[] ORBIT_NAMES = {"COMBAT", "PLAYER", "FRIENDS", "RENDER", "CONFIGS", "MOVEMENT", "CLIENT"};
    private static final int[] ORBIT_RAIL = {0, 1, 6, 2, 7, 3, 4};
    private static final Identifier ORBIT_FRIENDS_ICON = dev.saturnclient.SaturnClient.id("icons/clickgui/friend.png");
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
        orbitHome = true;
        orbitCategory = -1;
        orbitDetail = null;
        orbitScroll = orbitTarget = 0;
        java.util.Arrays.fill(orbitRowHover, 0);
        java.util.Arrays.fill(orbitRowPop, 0);
        orbitRingFade = 1;
        orbitSphereFade = 0;
        orbitSphereGrow = 0;
        orbitFadingCategory = -1;
        orbitClosing = false;
        closing = false;
        releaseDrags();
        stopEditingSlider(false);
        stopEditingText(false);
        UiSounds.play(SaturnSounds.PANEL_OPEN);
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
        // An active search looks across every category; the rail filter only
        // applies while browsing, otherwise results silently come up empty.
        Category railCategory = needle.isEmpty() ? categoryAtRail(railIndex) : null;
        for (Module module : manager.modules()) {
            if (friendsOnly) {
                if (module.category() != Category.PLAYER
                        || !module.name().toLowerCase(Locale.ROOT).contains("friend")) continue;
            } else if (railCategory != null && module.category() != railCategory) {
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
            stopEditingText(false);
            releaseDrags();
        }
        return selected;
    }

    private int countFor(Category category) {
        int count = 0;
        for (Module module : manager.modules()) {
            if (module.category() == category) count++;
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

    private Category categoryAtRail(int index) {
        int catIndex = RAIL_CATEGORY[index];
        return catIndex >= 0 ? CATEGORIES[catIndex] : null;
    }

    private String viewTitle() {
        if (friendsOnly) return "FRIENDS";
        Category cat = categoryAtRail(railIndex);
        return cat != null ? cat.name() : "Config";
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
        if (behind != null && behind != this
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
            if (orbitHome) {
                // Ring menu: keep the blurred world visible and bright instead of dimming it.
                if (dev.saturnclient.systems.modules.render.PostProcessingModule.active()) {
                    // Cheaper blur: the menu is re-rendered every frame, so keep the
                    // downsample high and the pass count low to stay responsive.
                    renderer.blur.backdropSaturated(renderer, 0, 0, width, height, 5, 3, 0xFFFFFFFF);
                    graphics.nextStratum();
                }
                drawOrbit(renderer, graphics, mouseX, mouseY);
                return;
            }
            if (dev.saturnclient.systems.modules.render.PostProcessingModule.active()) {
                renderer.blur.backdrop(renderer, 0, 0, width, height, 6, 2, 0xFFFFFFFF);
                graphics.nextStratum();
            }
            renderer.fill(0, 0, width, height, 0x22000000, false);
            graphics.pose().pushMatrix();
            try {
                graphics.pose().translate(originX, originY);
                graphics.pose().scale(scale, scale);
                float mx = localX(mouseX);
                float my = localY(mouseY);
                drawPanel(renderer, mx, my);
            } finally {
                graphics.pose().popMatrix();
            }
        }
    }

    private float orbitScale() { return Math.min(width / 1662f, height / 928f); }
    private float orbitSize() { return 114 * orbitScale(); }
    private float orbitRx() { return (orbitCategory >= 0 ? 470 : 410) * orbitScale(); }
    private float orbitRy() { return (orbitCategory >= 0 ? 340 : 168) * orbitScale(); }
    private float orbitCy() { return height / 2f + 8 * orbitScale(); }
    private float orbitSphereRadius() {
        float base = Math.min(width * .355f, height * .435f);
        return base * (.74f + .26f * orbitSphereGrow);
    }
    private float orbitCardW() {
        float s = orbitScale();
        return Math.min(width - 90 * s, 1130 * s) * (.93f + .07f * orbitSphereGrow);
    }
    private float orbitCardH() {
        float s = orbitScale();
        return Math.min(height * .68f, 632 * s) * (.93f + .07f * orbitSphereGrow);
    }
    private float orbitRailW() { return 198 * orbitScale(); }
    private float orbitContentX() { return orbitCardX() + orbitRailW() + 22 * orbitScale(); }
    private float orbitContentW() { return orbitCardX() + orbitCardW() - 24 * orbitScale() - orbitContentX(); }
    private float orbitBodyY() { return orbitCardY() + 78 * orbitScale(); }
    private float orbitBodyH() { return orbitCardH() - 78 * orbitScale() - 42 * orbitScale(); }
    private int orbitCols() { return orbitContentW() > 600 * orbitScale() ? 2 : 1; }

    /** Screen rect of module cell {@code i} in the grid: x, y, w, h. */
    private float[] orbitCellRect(int i) {
        float s = orbitScale();
        int cols = orbitCols();
        float gap = ORBIT_CELL_GAP * s;
        float cw = (orbitContentW() - (cols - 1) * gap) / cols;
        int col = i % cols, row = i / cols;
        return new float[]{orbitContentX() + col * (cw + gap),
                orbitBodyY() + 6 * s + row * (ORBIT_CELL_H * s + gap) - orbitScroll, cw, ORBIT_CELL_H * s};
    }

    private float[] orbitGearRect(float[] cell) {
        float s = orbitScale();
        return new float[]{cell[0] + cell[2] - 40 * s, cell[1] + cell[3] - 32 * s, 26 * s, 22 * s};
    }

    private int orbitCellAt(float mx, float my) {
        if (!inside(mx, my, orbitContentX(), orbitBodyY(), orbitContentW(), orbitBodyH())) return -1;
        int count = orbitModules().size();
        for (int i = 0; i < count; i++) {
            float[] c = orbitCellRect(i);
            if (c[1] > my) break;
            if (inside(mx, my, c[0], c[1], c[2], c[3])) return i;
        }
        return -1;
    }

    private float[] orbitRailRect(int i) {
        float s = orbitScale();
        return new float[]{orbitCardX() + 12 * s, orbitCardY() + 82 * s + i * 46 * s, orbitRailW() - 14 * s, 40 * s};
    }

    private int orbitRailAt(float mx, float my) {
        for (int i = 0; i < ORBIT_NAMES.length; i++) {
            float[] r = orbitRailRect(i);
            if (inside(mx, my, r[0], r[1], r[2], r[3])) return i;
        }
        return -1;
    }

    private float[] orbitSearchRect() {
        float s = orbitScale();
        float w = Math.min(230 * s, orbitContentW() * .36f);
        return new float[]{orbitContentX() + orbitContentW() - w, orbitCardY() + 22 * s, w, 32 * s};
    }
    private float orbitCardX() { return width / 2f - orbitCardW() / 2; }
    private float orbitCardY() { return orbitCy() - orbitCardH() / 2; }
    /** How far the carousel plane is tipped toward the viewer (0 = edge-on, 1 = top-down). */
    private static final float ORBIT_TILT = 0.41f;
    private static final int[][] ORBIT_MOON_COLORS = {
            {0xFFDCD6FF, 0xFF2E2A5C}, {0xFFCFF3FF, 0xFF123A4A}, {0xFFFFE1CC, 0xFF4A2A30}};

    /**
     * Carousel slots projected in 3D: x, y, perspective scale, depth (-1 back .. 1 front).
     * Rendering and hit tests share these positions.
     */
    private float[][] orbitPoints() {
        int count = ORBIT_NAMES.length;
        float[][] points = new float[count][];
        for (int i = 0; i < count; i++) points[i] = orbitProject(orbitSpin + i * Math.PI * 2 / count);
        return points;
    }

    private float[] orbitProject(double angle) {
        float radius = orbitRx();
        float x3 = radius * (float) Math.sin(angle);
        float z3 = radius * (float) Math.cos(angle);
        float focal = radius * 3.4f;
        float f = focal / (focal - z3 * 0.85f);
        return new float[]{width / 2f + x3 * f, orbitCy() + z3 * ORBIT_TILT * f, f, (float) Math.cos(angle)};
    }

    /** Tile size on screen for a projected slot. */
    private float orbitTileSize(float[] point, int index) {
        return orbitSize() * point[2] * (1 + orbitHover[index] * .06f);
    }

    private float orbitTileLift(float[] point, int index) {
        float bob = owner.reduceMotion() ? 0 : (float) Math.sin(orbitTime * 1.3f + index * 0.9f) * 2.2f;
        return (orbitHover[index] * 11 + bob) * orbitScale() * point[2];
    }

    /** Front-most tile under the cursor, or -1. */
    private int orbitTileAt(float mx, float my) {
        float[][] points = orbitPoints();
        int best = -1;
        float bestDepth = -9;
        for (int i = 0; i < points.length; i++) {
            float t = orbitTileSize(points[i], i);
            float w = t * (0.84f + 0.16f * Math.abs(points[i][3]));
            float y = points[i][1] - orbitTileLift(points[i], i);
            if (inside(mx, my, points[i][0] - w / 2, y - t / 2, w, t) && points[i][3] > bestDepth) {
                best = i;
                bestDepth = points[i][3];
            }
        }
        return best;
    }

    /** Smoothly animated value keyed by any object (module, setting, ...). */
    private float uiAnim(Object key, float target, float speed) {
        float[] value = uiAnims.computeIfAbsent(key, k -> new float[]{target});
        value[0] = owner.reduceMotion() ? target : FrameClock.approach(value[0], target, speed, deltaTime);
        if (Math.abs(value[0] - target) < .002f) value[0] = target;
        return value[0];
    }

    private static float easeOutCubic(float t) {
        float u = 1 - Math.clamp(t, 0, 1);
        return 1 - u * u * u;
    }

    /** Small keycap + caption used for footer hints; returns the drawn width. */
    private float keyHint(Renderer2D r, String key, String caption, float x, float cy, float s) {
        TextRenderer label = semibold(r);
        float keySize = 7.5f * s, capSize = 8.5f * s;
        float keyW = label.measure(key, keySize).width() + 10 * s, keyH = 15 * s;
        r.sdf.gradientRoundedRect(x, cy - keyH / 2, keyW, keyH, 4.5f * s, 0x33FFFFFF, 0x1AFFFFFF, 0x1AFFFFFF, 0x33FFFFFF);
        r.sdf.roundedRect(x, cy + keyH / 2 - 1.2f * s, keyW, 1.2f * s, .6f * s, 0x33000000);
        r.sdf.border(x, cy - keyH / 2, keyW, keyH, 4.5f * s, .7f * s, 0x40FFFFFF);
        drawLabel(label, key, x + 5 * s, cy, keySize, 0xFFFFFFFF);
        float capX = x + keyW + 6 * s;
        drawLabel(r.text, caption, capX, cy, capSize, 0xFFAEB0C4);
        return keyW + 6 * s + r.text.measure(caption, capSize).width();
    }

    private static TextRenderer semibold(Renderer2D r) {
        return r.text.withFont(TextRenderer.Font.INTER_SEMIBOLD);
    }

    private void orbitLogo(Renderer2D r, float x, float y, float size) {
        r.sdf.circle(x, y, size * .28f, 0xFFF0F0F0);
        for (int i = 0; i < 64; i++) {
            double a = i * Math.PI / 32, b = (i+1) * Math.PI / 32;
            float ax = size * .54f * (float)Math.cos(a), ay = size * .15f * (float)Math.sin(a);
            float bx = size * .54f * (float)Math.cos(b), by = size * .15f * (float)Math.sin(b);
            r.sdf.roundLine(x + ax*.91f + ay*.42f, y - ax*.42f + ay*.91f,
                x + bx*.91f + by*.42f, y - bx*.42f + by*.91f, Math.max(.65f,size*.035f), 0xFFFFFFFF);
        }
    }
    private void orbitText(Renderer2D r, String text, float x, float y, float size, int color) {
        drawLabel(r.text, text, x-r.text.measure(text,size).width()/2, y, size, color);
    }
    private void drawOrbit(Renderer2D r, GuiGraphicsExtractor graphics, float mx, float my) {
        float cx=width/2f, cy=orbitCy(), size=orbitSize();
        if (!owner.reduceMotion()) orbitTime += Math.min(deltaTime,.05f);
        boolean sphereOpen = orbitCategory >= 0;
        boolean sphereVisible = orbitViewCategory() >= 0;
        float sphereTarget = sphereOpen ? 1 : 0;
        orbitSphereFade = owner.reduceMotion() ? sphereTarget
                : FrameClock.approach(orbitSphereFade, sphereTarget, sphereOpen ? 18 : 14, deltaTime);
        if (sphereOpen) {
            orbitSphereGrow = owner.reduceMotion() ? 1
                    : FrameClock.approach(orbitSphereGrow, 1, 16, deltaTime);
        }
        float ringTarget = sphereOpen || (orbitClosing && orbitSphereFade > 0.02f) ? 0 : 1;
        orbitRingFade = owner.reduceMotion() ? ringTarget
                : FrameClock.approach(orbitRingFade, ringTarget, 16, deltaTime);
        if (orbitRingFade < 0.01f) orbitRingFade = 0;
        if (orbitRingFade > 0.99f) orbitRingFade = 1;

        if (orbitRingFade > 0) {
            try (var ringFade = r.pushOpacity(orbitRingFade)) {
                drawOrbit3d(r, mx, my, cx, cy, size);
            }
        }
        drawOrbitHeader(r, mx, my, size);
        if (sphereVisible) {
            try (var sphereFade = r.pushOpacity(orbitSphereFade)) {
                drawOrbitSphere(r, mx, my);
                drawOrbitCard(r, graphics, mx, my);
            }
        }
        if (orbitClosing && orbitSphereFade <= 0.005f) {
            orbitSphereFade = 0;
            orbitSphereGrow = 0;
            orbitFadingCategory = -1;
            orbitClosing = false;
        }
        if (orbitCategory >= 0 || orbitSphereFade > .5f) {
            // The open category has its own search field.
        } else if (searching) {
            float pillW = Math.min(width * .5f, Math.max(240 * orbitScale(),
                    r.text.measure(query, 12 * orbitScale()).width() + 130 * orbitScale()));
            float pillX = cx - pillW / 2, pillY = height * .915f;
            r.blur.liquidGlass(r, pillX, pillY, pillW, 30 * orbitScale(), 15 * orbitScale(), 0xFF101018, 0, .45f, .5f);
            r.sdf.gradientBorder(pillX, pillY, pillW, 30 * orbitScale(), 15 * orbitScale(), 1 * orbitScale(),
                    0x99FFFFFF, 0x26FFFFFF, 0x26FFFFFF, 0x66FFFFFF);
            drawLabel(r.text, "SEARCH", pillX + 16 * orbitScale(), pillY + 15 * orbitScale(),
                    9 * orbitScale(), 0xFFBFBFBF);
            String caret = System.nanoTime() / 500_000_000L % 2 == 0 ? "|" : "";
            drawLabel(r.text, query + caret, pillX + 70 * orbitScale(), pillY + 15 * orbitScale(),
                    12 * orbitScale(), 0xFFFFFFFF);
        } else {
            drawOrbitSearchHint(r, mx, my, size);
        }
    }

    private void drawOrbit3d(Renderer2D r, float mx, float my, float cx, float cy, float size) {
        float s = orbitScale();
        int accent = owner.accentColor() | 0xFF000000;
        boolean anyHover = orbitTileAt(mx, my) >= 0;
        // The selected category glides to the front along the shortest way round,
        // with a gentle idle sway that settles while the cursor is over a tile.
        double step = Math.PI * 2 / ORBIT_NAMES.length;
        float target = (float) (-orbitSelected * step);
        float diff = (float) Math.IEEEremainder(target - orbitSpinBase, Math.PI * 2);
        if (owner.reduceMotion()) {
            orbitSpinBase = target;
            orbitSpin = orbitSpinBase;
        } else {
            float dt = Math.min(deltaTime, .05f);
            orbitSpinBase += diff * (1 - (float) Math.exp(-6.5f * dt));
            if (Math.abs(diff) < 1e-4f) orbitSpinBase = target;
            orbitSpinSpeed = FrameClock.approach(orbitSpinSpeed, anyHover ? 0 : 1, 2.5f, deltaTime);
            orbitSpin = orbitSpinBase + (float) Math.sin(orbitTime * .35f) * .07f * orbitSpinSpeed;
        }

        // Distant moons drifting behind the carousel, smallest (farthest) first.
        for (int layer = 0; layer < 3; layer++) {
            for (int i = layer; i < 9; i += 3) {
                float x = (float) ((width * (.071 + i * .137) + orbitTime * (2 + i % 3) * 3) % (width + 60)) - 30;
                float y = height * (.10f + (i * 37 % 79) / 100f) + (float) Math.sin(orbitTime * .45 + i) * size * .13f;
                float radius = size * (.05f + layer * .045f);
                int[] colors = ORBIT_MOON_COLORS[i % 3];
                try (var depthFade = r.pushOpacity(0.55f + layer * 0.2f)) {
                    dev.saturnclient.renderer.SceneShaders.sphere(r, x, y, radius, i * 40, colors[0], colors[1],
                            accent, orbitTime + i * 13);
                }
            }
        }

        float[][] points = orbitPoints();
        Integer[] order = new Integer[points.length];
        for (int i = 0; i < order.length; i++) order[i] = i;
        java.util.Arrays.sort(order, (a, b) -> Float.compare(points[a][3], points[b][3]));
        for (int i = 0; i < points.length; i++) {
            boolean hot = orbitTileAt(mx, my) == i;
            orbitHover[i] = owner.reduceMotion() ? (hot ? 1 : 0) : FrameClock.approach(orbitHover[i], hot ? 1 : 0, 14, deltaTime);
        }

        drawOrbitRing(r, false, s, accent);
        for (int i : order) if (points[i][3] < 0) drawOrbitTile(r, i, points[i], s, accent);

        // Centre: a real shaded planet with rings and a moon.
        float planetR = size * .46f;
        boolean planetHot = Math.hypot(mx - cx, my - cy) < planetR * 1.2f;
        orbitPlanetHover = FrameClock.approach(orbitPlanetHover, planetHot ? 1 : 0, 10, deltaTime);
        float pr = planetR * (1 + orbitPlanetHover * .05f);
        r.sdf.shadow(cx - pr * 1.6f, cy + pr * 1.55f, pr * 3.2f, pr * .35f, pr * .17f, 10 * s, 0x55000000);
        r.sdf.shadow(cx - pr, cy - pr, pr * 2, pr * 2, pr, (14 + 10 * orbitPlanetHover) * s,
                dev.saturnclient.renderer.ObservatoryPalette.alpha(accent, .25f + .2f * orbitPlanetHover));
        dev.saturnclient.renderer.SceneShaders.planet(r, cx, cy, pr, -14, 0xFFF4F0FF, 0xFF3A3378,
                dev.saturnclient.renderer.ObservatoryPalette.mix(accent, 0xFFFFFFFF, .3f), orbitTime);
        TextRenderer title = semibold(r);
        float titleSize = size * .16f;
        float titleW = title.measure("Saturn", titleSize).width();
        title.draw("Saturn", cx - titleW / 2, cy + pr * 1.5f + 1.2f * s, titleSize, 0x66000000);
        title.draw("Saturn", cx - titleW / 2, cy + pr * 1.5f, titleSize, 0xFFFFFFFF);

        drawOrbitRing(r, true, s, accent);
        for (int i : order) if (points[i][3] >= 0) drawOrbitTile(r, i, points[i], s, accent);
    }

    /** One half of the 3D orbit ring (thicker and brighter toward the viewer) with travelling comets. */
    private void drawOrbitRing(Renderer2D r, boolean front, float s, int accent) {
        int segments = 180;
        for (int i = 0; i < segments; i++) {
            double a = i * Math.PI * 2 / segments, b = (i + 1) * Math.PI * 2 / segments;
            float mid = (float) Math.cos((a + b) / 2);
            if ((mid >= 0) != front) continue;
            float[] p = orbitProject(a), q = orbitProject(b);
            float near = (mid + 1) / 2;
            r.sdf.roundLine(p[0], p[1], q[0], q[1], (4 + 6 * near) * s, dev.saturnclient.renderer.ObservatoryPalette.alpha(accent, .05f + .07f * near));
            r.sdf.roundLine(p[0], p[1], q[0], q[1], (1 + 1.3f * near) * s, dev.saturnclient.renderer.ObservatoryPalette.alpha(0xFFFFFFFF, .30f + .62f * near));
        }
        if (owner.reduceMotion()) return;
        for (int k = 0; k < 3; k++) {
            double head = orbitTime * (.55 + k * .12) + k * 2.1;
            for (int j = 0; j < 14; j++) {
                double a = head - j * .022, b = head - (j + 1) * .022;
                float depth = (float) Math.cos(a);
                if ((depth >= 0) != front) continue;
                float[] p = orbitProject(a), q = orbitProject(b);
                float fade = 1 - j / 14f;
                r.sdf.roundLine(p[0], p[1], q[0], q[1], (1.2f + 1.6f * fade) * s * p[2],
                        dev.saturnclient.renderer.ObservatoryPalette.alpha(
                                dev.saturnclient.renderer.ObservatoryPalette.mix(accent, 0xFFFFFFFF, .5f), .85f * fade * fade));
                if (j == 0) {
                    r.sdf.shadow(p[0] - 2 * s, p[1] - 2 * s, 4 * s, 4 * s, 2 * s, 4 * s * p[2],
                            dev.saturnclient.renderer.ObservatoryPalette.alpha(accent, .8f));
                    r.sdf.circle(p[0], p[1], 1.8f * s * p[2], 0xFFFFFFFF);
                }
            }
        }
    }

    /** A category tile: a thick liquid-glass slab floating on the orbit, facing the viewer. */
    private void drawOrbitTile(Renderer2D r, int i, float[] point, float s, int accent) {
        float f = point[2], depth = point[3], near = (depth + 1) / 2;
        float hover = orbitHover[i];
        boolean active = i == (orbitCategory >= 0 ? orbitCategory : orbitSelected);
        float t = orbitTileSize(point, i);
        float w = t * (0.84f + 0.16f * Math.abs(depth)), h = t;
        float x = point[0], y = point[1] - orbitTileLift(point, i);
        float radius = t * .26f;
        try (var depthFade = r.pushOpacity(.6f + .4f * near)) {
            // Contact shadow on the orbit plane; it spreads as the tile lifts.
            r.sdf.shadow(x - w * .40f, point[1] + h * .50f, w * .80f, h * .09f, h * .045f, (5 + 6 * hover) * s * f,
                    dev.saturnclient.renderer.ObservatoryPalette.alpha(0xFF000000, .55f - .2f * hover));
            if (active || hover > .01f) {
                r.sdf.shadow(x - w / 2, y - h / 2, w, h, radius, 16 * s * f,
                        dev.saturnclient.renderer.ObservatoryPalette.alpha(accent, (active ? .40f : 0) + .35f * hover));
            }
            // Slab thickness: the darker underside peeks out below the face.
            float thick = 6.5f * s * f;
            r.sdf.roundedRect(x - w / 2, y - h / 2 + thick, w, h, radius, 0x8C0C0C18);
            r.sdf.gradientRoundedRect(x - w / 2, y - h / 2 + thick * .5f, w, h, radius,
                    0x33FFFFFF, 0x14FFFFFF, 0x14FFFFFF, 0x33FFFFFF);
            int tint = active ? accent : 0xFFFFFFFF;
            r.blur.liquidGlass(r, x - w / 2, y - h / 2, w, h, radius, tint, hover, active ? .22f : .10f, .6f);
            int top = dev.saturnclient.renderer.ObservatoryPalette.mix(0x99FFFFFF, 0xFFFFFFFF, hover);
            r.sdf.gradientBorder(x - w / 2, y - h / 2, w, h, radius, (1 + (active ? .6f : 0)) * s * f,
                    active ? 0xFFFFFFFF : top, 0x30FFFFFF, 0x30FFFFFF, active ? 0xDDFFFFFF : 0x66FFFFFF);

            Identifier icon = i == 2 ? ORBIT_FRIENDS_ICON : CATEGORIES[RAIL_CATEGORY[ORBIT_RAIL[i]]].icon();
            float iconSize = t * .27f;
            r.textures.icon(icon, x - iconSize / 2, y - t * .25f, iconSize, 0xFFFFFFFF);
            TextRenderer label = semibold(r);
            float labelSize = t * .10f;
            float labelW = label.measure(ORBIT_NAMES[i], labelSize).width();
            label.draw(ORBIT_NAMES[i], x - labelW / 2, y + t * .2f - label.lineHeight(labelSize) / 2 + .8f * s, labelSize, 0x55000000);
            label.draw(ORBIT_NAMES[i], x - labelW / 2, y + t * .2f - label.lineHeight(labelSize) / 2, labelSize, 0xFFFFFFFF);
        }
    }

    private void drawOrbitHeader(Renderer2D r, float mx, float my, float size) {
        float s = orbitScale();
        int accent = owner.accentColor() | 0xFF000000;
        dev.saturnclient.renderer.SceneShaders.planet(r, width * .135f, height * .135f, size * .13f, -14,
                0xFFEDE8FF, 0xFF2B2660, dev.saturnclient.renderer.ObservatoryPalette.mix(accent, 0xFFFFFFFF, .3f), orbitTime);
        TextRenderer brand = semibold(r);
        drawLabel(brand, "Saturn", width * .16f, height * .125f, size * .19f, 0xFFFFFFFF);
        drawLabel(r.text, "CLIENT", width * .16f, height * .15f, size * .09f, 0xFFCCCCCC);

        // Navigation pill: HUD / SETTINGS / MENU (same click zones as before).
        float pillX = width * .685f, pillW = width * .20f, pillH = 30 * s, pillY = height * .135f - pillH / 2;
        r.blur.liquidGlass(r, pillX, pillY, pillW, pillH, pillH / 2, 0xFFFFFFFF, 0, .08f, .5f);
        r.sdf.gradientBorder(pillX, pillY, pillW, pillH, pillH / 2, 1 * s, 0x99FFFFFF, 0x26FFFFFF, 0x26FFFFFF, 0x66FFFFFF);
        String[] items = {"HUD", "SETTINGS", "MENU"};
        float[] edges = {pillX, width * .75f, width * .82f, pillX + pillW};
        for (int k = 0; k < 3; k++) {
            boolean hot = my >= pillY && my <= pillY + pillH && mx >= edges[k] && mx < edges[k + 1];
            if (hot) {
                r.sdf.roundedRect(edges[k] + 3 * s, pillY + 3 * s, edges[k + 1] - edges[k] - 6 * s, pillH - 6 * s,
                        (pillH - 6 * s) / 2, 0x33FFFFFF);
            }
            float labelSize = size * .095f;
            float labelW = brand.measure(items[k], labelSize).width();
            drawLabel(brand, items[k], (edges[k] + edges[k + 1]) / 2 - labelW / 2, pillY + pillH / 2, labelSize,
                    hot ? 0xFFFFFFFF : 0xE6FFFFFF);
        }
    }

    private void drawOrbitSearchHint(Renderer2D r, float mx, float my, float size) {
        float s = orbitScale();
        TextRenderer label = semibold(r);
        float keySize = size * .085f, textSize = size * .095f;
        String key = "CTRL + F", text = "SEARCH";
        float keyW = label.measure(key, keySize).width() + 14 * s;
        float textW = label.measure(text, textSize).width();
        float pillH = 30 * s, pillW = keyW + textW + 34 * s;
        float pillX = width / 2f - pillW / 2, pillY = height * .945f - pillH / 2;
        boolean hot = inside(mx, my, pillX, pillY, pillW, pillH);
        r.blur.liquidGlass(r, pillX, pillY, pillW, pillH, pillH / 2, 0xFFFFFFFF, hot ? 1 : 0, .08f, .5f);
        r.sdf.gradientBorder(pillX, pillY, pillW, pillH, pillH / 2, 1 * s, 0x99FFFFFF, 0x26FFFFFF, 0x26FFFFFF, 0x66FFFFFF);
        float keyH = pillH - 10 * s;
        r.sdf.roundedRect(pillX + 5 * s, pillY + 5 * s, keyW, keyH, 7 * s, 0x33FFFFFF);
        r.sdf.border(pillX + 5 * s, pillY + 5 * s, keyW, keyH, 7 * s, .8f * s, 0x55FFFFFF);
        drawLabel(label, key, pillX + 12 * s, pillY + pillH / 2, keySize, 0xFFFFFFFF);
        drawLabel(label, text, pillX + keyW + 17 * s, pillY + pillH / 2, textSize, 0xFFFFFFFF);
    }

    private List<Module> orbitModules() {
        return visibleModules();
    }

    private boolean orbitFriendsView() {
        return orbitViewCategory() >= 0 && friendsOnly;
    }

    private int orbitViewCategory() {
        return orbitCategory >= 0 ? orbitCategory : orbitFadingCategory;
    }

    private List<String> orbitFriends() {
        List<String> friends = SaturnClient.FRIENDS.list();
        String needle = query.strip().toLowerCase(Locale.ROOT);
        if (needle.isEmpty()) return friends;
        List<String> filtered = new ArrayList<>();
        for (String name : friends) {
            if (name.toLowerCase(Locale.ROOT).contains(needle)) filtered.add(name);
        }
        return filtered;
    }

    private int orbitRowCount() {
        return orbitFriendsView() ? orbitFriends().size() : orbitModules().size();
    }

    private float maxOrbitScroll() {
        float s = orbitScale();
        float content = orbitFriendsView() ? orbitRowCount() * 60 * s
                : (float) Math.ceil(orbitRowCount() / (double) orbitCols()) * (ORBIT_CELL_H + ORBIT_CELL_GAP) * s + 10 * s;
        return Math.max(0, content - orbitBodyH());
    }

    private boolean orbitConfigView() {
        Category cat = categoryAtRail(railIndex);
        return orbitViewCategory() >= 0 && cat == Category.CONFIG && !friendsOnly;
    }

    private float[] orbitBackRect() {
        float s = orbitScale();
        return new float[]{orbitCardX() + 16 * s, orbitCardY() + 22 * s, 32 * s, 32 * s};
    }

    private float orbitPanelX() {
        return orbitContentX() + orbitContentW() - DETAIL_W * orbitDetailScale();
    }

    private float orbitPanelY() {
        return orbitBodyY() + Math.max(0, (orbitBodyH() - DETAIL_H * orbitDetailScale()) / 2);
    }

    /** Scale of the settings panel inside the open category. */
    private float orbitDetailScale() {
        return Math.min(orbitScale() * 1.25f, Math.min(orbitBodyH() / DETAIL_H, orbitContentW() * .6f / DETAIL_W));
    }

    private float[] orbitHeroRect() {
        float s = orbitScale();
        float w = orbitPanelX() - orbitContentX() - 22 * s;
        return new float[]{orbitContentX(), orbitBodyY() + 4 * s, w, orbitBodyH() - 8 * s};
    }

    private float[] orbitHeroToggleRect() {
        float s = orbitScale();
        float[] h = orbitHeroRect();
        return new float[]{h[0] + 22 * s, h[1] + h[3] - 62 * s, h[2] - 44 * s, 40 * s};
    }

    private void drawOrbitSphere(Renderer2D r, float mx, float my) {
        float cx = width / 2f, cy = orbitCy(), s = orbitScale();
        float w = orbitCardW(), h = orbitCardH();
        int accent = owner.accentColor() | 0xFF000000;
        boolean motion = !owner.reduceMotion();
        float pulse = motion ? (float) Math.sin(orbitTime * 1.4f) * .5f + .5f : .5f;
        // Breathing accent aura behind the card.
        r.sdf.shadow(cx - w / 2 - 10 * s, cy - h / 2 - 10 * s, w + 20 * s, h + 20 * s, 36 * s, (60 + 20 * pulse) * s,
                dev.saturnclient.renderer.ObservatoryPalette.alpha(accent, .22f + .10f * pulse));
        r.sdf.shadow(cx - w * .3f, cy + h / 2 - 10 * s, w * .6f, 30 * s, 15 * s, 40 * s, 0x88000000);
        // Two tilted orbits wrapping the card, each carrying a glowing satellite with a tail.
        for (int k = 0; k < 2; k++) {
            double tilt = Math.toRadians(k == 0 ? -7 : 9);
            float rx = w * (k == 0 ? .60f : .57f), ry = h * (k == 0 ? .30f : .38f);
            float cos = (float) Math.cos(tilt), sin = (float) Math.sin(tilt);
            int segments = 140;
            float px = 0, py = 0;
            for (int i = 0; i <= segments; i++) {
                double a = i * Math.PI * 2 / segments;
                float ex = rx * (float) Math.cos(a), ey = ry * (float) Math.sin(a);
                float x = cx + ex * cos - ey * sin, y = cy + ex * sin + ey * cos;
                if (i > 0) {
                    float near = (float) (Math.sin(a) * .5 + .5);
                    r.sdf.roundLine(px, py, x, y, (.8f + 1f * near) * s, dev.saturnclient.renderer.ObservatoryPalette.alpha(0xFFFFFFFF, .10f + .28f * near));
                }
                px = x; py = y;
            }
            double head = (motion ? orbitTime * (k == 0 ? .32 : -.26) : 0) + k * 2.6;
            for (int j = 0; j < 22; j++) {
                double a = head - j * .022 * (k == 0 ? 1 : -1);
                float ex = rx * (float) Math.cos(a), ey = ry * (float) Math.sin(a);
                float x = cx + ex * cos - ey * sin, y = cy + ex * sin + ey * cos;
                float fade = 1 - j / 22f;
                if (j == 0) {
                    r.sdf.shadow(x - 4 * s, y - 4 * s, 8 * s, 8 * s, 4 * s, 9 * s, dev.saturnclient.renderer.ObservatoryPalette.alpha(accent, .95f));
                    r.sdf.circle(x, y, 2.8f * s, 0xFFFFFFFF);
                } else {
                    r.sdf.circle(x, y, 1.9f * s * fade, dev.saturnclient.renderer.ObservatoryPalette.alpha(dev.saturnclient.renderer.ObservatoryPalette.mix(accent, 0xFFFFFFFF, .5f), .75f * fade));
                }
            }
        }
    }

    private void drawOrbitCard(Renderer2D r, GuiGraphicsExtractor graphics, float mx, float my) {
        float s = orbitScale();
        float x = orbitCardX(), y = orbitCardY(), w = orbitCardW(), h = orbitCardH();
        int accent = owner.accentColor() | 0xFF000000;
        boolean motion = !owner.reduceMotion();
        float dt = Math.min(deltaTime, .05f);
        orbitPop = FrameClock.approach(orbitPop, 0, 8, deltaTime);
        orbitOpenTime += dt;
        if (orbitDetail != null && orbitDetail != orbitShownDetail) {
            orbitShownDetail = orbitDetail;
            orbitDetailTime = 0;
        }
        orbitDetailTime += dt;
        float detailTarget = orbitDetail != null ? 1 : 0;
        orbitDetailBlend = motion ? FrameClock.approach(orbitDetailBlend, detailTarget, 9, deltaTime) : detailTarget;
        if (Math.abs(orbitDetailBlend - detailTarget) < .003f) orbitDetailBlend = detailTarget;

        // ---- Card body: dark liquid glass, accent wash, drifting stardust.
        r.sdf.shadow(x, y + 14 * s, w, h, 30 * s, 34 * s, 0x77000000);
        r.blur.liquidGlass(r, x, y, w, h, 30 * s, 0xFF090814, 0, .66f, .4f);
        r.sdf.gradientRoundedRect(x, y, w, h, 30 * s, dev.saturnclient.renderer.ObservatoryPalette.alpha(accent, .22f), 0x18000000,
                0x2A000000, dev.saturnclient.renderer.ObservatoryPalette.alpha(accent, .08f));
        try (var clip = r.clips.push(x, y, w, h)) {
            for (int i = 0; i < 34; i++) {
                float seedX = (i * 0.618034f) % 1f, seedY = (i * 0.414214f + .2f) % 1f;
                float speed = .012f + (i % 5) * .004f;
                float py = y + h * (1 - ((seedY + orbitTime * speed) % 1f));
                float px = x + w * seedX + (float) Math.sin(orbitTime * .6f + i) * 6 * s;
                float tw = (float) Math.sin(orbitTime * (1.5f + i % 3) + i * 1.7f) * .5f + .5f;
                r.sdf.circle(px, py, (.7f + (i % 3) * .45f) * s, dev.saturnclient.renderer.ObservatoryPalette.alpha(dev.saturnclient.renderer.ObservatoryPalette.mix(accent, 0xFFFFFFFF, .6f), .10f + .35f * tw));
            }
            // Rail panel tint.
            r.sdf.gradientRoundedRect(x, y, orbitRailW() + 8 * s, h, 30 * s, 0x1AFFFFFF, 0x0CFFFFFF, 0x00FFFFFF, 0x08FFFFFF);
        }
        float divX = x + orbitRailW() + 8 * s, divH = (h - 48 * s) / 2;
        r.sdf.gradientRoundedRect(divX, y + 24 * s, 1 * s, divH, .5f * s, 0x00FFFFFF, 0x30FFFFFF, 0x30FFFFFF, 0x00FFFFFF);
        r.sdf.gradientRoundedRect(divX, y + 24 * s + divH, 1 * s, divH, .5f * s, 0x30FFFFFF, 0x00FFFFFF, 0x00FFFFFF, 0x30FFFFFF);
        // Rim light that slowly travels around the card.
        float phase = motion ? orbitTime * .6f : 0;
        int[] rim = new int[4];
        for (int k = 0; k < 4; k++) {
            float v = (float) Math.sin(phase + k * Math.PI / 2) * .5f + .5f;
            rim[k] = dev.saturnclient.renderer.ObservatoryPalette.alpha(dev.saturnclient.renderer.ObservatoryPalette.mix(accent, 0xFFFFFFFF, v), .35f + .55f * v);
        }
        r.sdf.gradientBorder(x, y, w, h, 30 * s, 1.2f * s, rim[0], rim[1], rim[2], rim[3]);

        drawOrbitRail(r, mx, my);

        // ---- Header: title, subtitle, search field.
        int view = orbitViewCategory();
        TextRenderer bold = semibold(r);
        float cx0 = orbitContentX(), cw = orbitContentW();
        float[] search = orbitSearchRect();
        boolean inDetail = orbitDetail != null;
        String title = inDetail ? orbitDetail.name() : (view >= 0 ? ORBIT_NAMES[view].charAt(0)
                + ORBIT_NAMES[view].substring(1).toLowerCase(Locale.ROOT) : "");
        float since = inDetail ? orbitDetailTime : orbitOpenTime;
        float titleIn = motion ? easeOutCubic(since / .5f) : 1;
        float titleSize = 24 * s;
        String shown = fit(bold, title, titleSize, search[0] - cx0 - 40 * s);
        float titleY = y + 34 * s;
        try (var titleFade = r.pushOpacity(titleIn)) {
            float tx = cx0 + (1 - titleIn) * 18 * s;
            drawLabel(bold, shown, tx, titleY + 1.5f * s, titleSize, 0x66000000);
            drawLabel(bold, shown, tx, titleY, titleSize, 0xFFFFFFFF);
            String sub;
            if (inDetail) sub = orbitDetail.isEnabled() ? "Enabled  \u00b7  tune it below" : "Disabled  \u00b7  tune it below";
            else if (orbitConfigView()) sub = "Save, load and share your setups";
            else if (orbitFriendsView()) sub = orbitFriends().size() + " saved friends";
            else {
                List<Module> modules = orbitModules();
                int on = 0;
                for (Module module : modules) if (module.isEnabled()) on++;
                sub = modules.size() + " modules  \u00b7  " + on + " enabled";
            }
            drawLabel(r.text, fit(r.text, sub, 9.5f * s, search[0] - cx0 - 30 * s), tx, titleY + 22 * s,
                    9.5f * s, 0xFFB5B8CC);
            float dotX = tx + bold.measure(shown, titleSize).width() + 12 * s;
            float grow = motion ? easeOutCubic((since - .15f) / .5f) : 1;
            if (grow > .01f) {
                r.sdf.shadow(dotX - 3 * s, titleY - 3 * s, 6 * s, 6 * s, 3 * s, 7 * s, dev.saturnclient.renderer.ObservatoryPalette.alpha(accent, .8f * grow));
                r.sdf.circle(dotX, titleY, 3.2f * s * grow, dev.saturnclient.renderer.ObservatoryPalette.mix(accent, 0xFFFFFFFF, .4f));
            }
        }

        boolean searchHot = inside(mx, my, search[0], search[1], search[2], search[3]);
        float searchTarget = searchHot || searching ? 1 : 0;
        orbitSearchHover = motion ? FrameClock.approach(orbitSearchHover, searchTarget, 14, deltaTime) : searchTarget;
        if (!inDetail && !orbitConfigView()) {
            float sx = search[0], sy = search[1], sw = search[2], sh = search[3];
            if (orbitSearchHover > .01f) r.sdf.shadow(sx, sy, sw, sh, sh / 2, 12 * s, dev.saturnclient.renderer.ObservatoryPalette.alpha(accent, .35f * orbitSearchHover));
            r.sdf.gradientRoundedRect(sx, sy, sw, sh, sh / 2,
                    dev.saturnclient.renderer.ObservatoryPalette.mix(0x1AFFFFFF, dev.saturnclient.renderer.ObservatoryPalette.alpha(accent, .30f), orbitSearchHover), 0x10FFFFFF, 0x10FFFFFF,
                    dev.saturnclient.renderer.ObservatoryPalette.mix(0x22FFFFFF, 0x33FFFFFF, orbitSearchHover));
            r.sdf.border(sx, sy, sw, sh, sh / 2, .9f * s, dev.saturnclient.renderer.ObservatoryPalette.mix(0x40FFFFFF, 0xCCFFFFFF, orbitSearchHover));
            float gx = sx + 17 * s, gy = sy + sh / 2 - 1 * s;
            r.sdf.border(gx - 5 * s, gy - 5 * s, 10 * s, 10 * s, 5 * s, 1.4f * s, 0xDDFFFFFF);
            r.sdf.roundLine(gx + 3.6f * s, gy + 3.6f * s, gx + 7 * s, gy + 7 * s, 1.5f * s, 0xDDFFFFFF);
            String text = searching ? query + (System.nanoTime() / 500_000_000L % 2 == 0 ? "|" : "")
                    : (query.isEmpty() ? "Search modules" : query);
            String key = "CTRL F";
            float kw = bold.measure(key, 7 * s).width() + 10 * s;
            drawLabel(r.text, fit(r.text, text, 9.5f * s, sw - kw - 52 * s), sx + 32 * s, sy + sh / 2, 9.5f * s,
                    searching || !query.isEmpty() ? 0xFFFFFFFF : 0xFFA9ACC2);
            r.sdf.roundedRect(sx + sw - kw - 8 * s, sy + sh / 2 - 8 * s, kw, 16 * s, 5 * s, 0x22FFFFFF);
            drawLabel(bold, key, sx + sw - kw - 3 * s, sy + sh / 2, 7 * s, 0xFFD0D2E2);
        }

        // ---- Body: grid / friends / configs, crossfading into the settings panel.
        float listAlpha = 1 - orbitDetailBlend;
        if (listAlpha > .005f) {
            try (var fade = r.pushOpacity(listAlpha)) {
                if (orbitConfigView()) {
                    float bodyY = orbitBodyY(), bodyH = orbitBodyH();
                    configPanel.shape(bodyY, bodyH, 9 * s);
                    try (var clip = r.clips.push(cx0, bodyY, cw, bodyH)) {
                        configPanel.render(r, cx0, bodyY, cw, bodyH, mx, my, 0xFFFFFFFF);
                    }
                } else if (orbitFriendsView()) {
                    drawOrbitFriends(r, mx, my);
                } else {
                    drawOrbitList(r, inDetail ? -9999 : mx, my, -orbitDetailBlend * 40 * s);
                }
            }
        }
        if (orbitDetailBlend > .005f && selectedModule() != null) {
            drawOrbitDetail(r, graphics, mx, my, orbitDetailBlend);
        }

        // ---- Footer hints.
        float hintY = y + h - 21 * s, hx = cx0;
        if (orbitFriendsView()) {
            hx += keyHint(r, "ESC", "Back", hx, hintY, s) + 16 * s;
            keyHint(r, "MMB", "Add a player in game", hx, hintY, s);
        } else if (inDetail) {
            hx += keyHint(r, "ESC", "Back to modules", hx, hintY, s) + 16 * s;
            keyHint(r, "SCROLL", "More settings", hx, hintY, s);
        } else {
            hx += keyHint(r, "LMB", "Toggle", hx, hintY, s) + 16 * s;
            hx += keyHint(r, "RMB", "Settings", hx, hintY, s) + 16 * s;
            hx += keyHint(r, "CTRL F", "Search", hx, hintY, s) + 16 * s;
            keyHint(r, "ESC", "Back", hx, hintY, s);
        }
    }

    /** Left rail: back button, every category with live counts, and a sliding accent pill. */
    private void drawOrbitRail(Renderer2D r, float mx, float my) {
        float s = orbitScale();
        float x = orbitCardX(), y = orbitCardY();
        int accent = owner.accentColor() | 0xFF000000;
        boolean motion = !owner.reduceMotion();
        TextRenderer bold = semibold(r);

        float[] back = orbitBackRect();
        boolean backHot = inside(mx, my, back[0], back[1], back[2], back[3]);
        float backHover = uiAnim("orbit-back", backHot ? 1 : 0, 16);
        if (backHover > .01f) r.sdf.shadow(back[0], back[1], back[2], back[3], 10 * s, 10 * s, dev.saturnclient.renderer.ObservatoryPalette.alpha(accent, .45f * backHover));
        r.sdf.gradientRoundedRect(back[0], back[1], back[2], back[3], 10 * s,
                dev.saturnclient.renderer.ObservatoryPalette.alpha(dev.saturnclient.renderer.ObservatoryPalette.mix(0xFFFFFFFF, accent, backHover), .16f + .34f * backHover),
                0x14FFFFFF, 0x14FFFFFF, dev.saturnclient.renderer.ObservatoryPalette.alpha(0xFFFFFFFF, .22f + .2f * backHover));
        r.sdf.border(back[0], back[1], back[2], back[3], 10 * s, .8f * s, dev.saturnclient.renderer.ObservatoryPalette.alpha(0xFFFFFFFF, .3f + .5f * backHover));
        float nudge = -2.5f * s * backHover, bcx = back[0] + back[2] / 2, bcy = back[1] + back[3] / 2;
        r.sdf.roundLine(bcx + 3 * s + nudge, bcy - 5 * s, bcx - 2.5f * s + nudge, bcy, 1.7f * s, 0xFFFFFFFF);
        r.sdf.roundLine(bcx - 2.5f * s + nudge, bcy, bcx + 3 * s + nudge, bcy + 5 * s, 1.7f * s, 0xFFFFFFFF);
        drawLabel(bold, "Saturn", back[0] + back[2] + 10 * s, bcy - 6 * s, 13 * s, 0xFFFFFFFF);
        drawLabel(r.text, orbitDetail != null ? "BACK TO LIST" : "BACK TO ORBIT", back[0] + back[2] + 10 * s,
                bcy + 8 * s, 7.5f * s, 0xFF9EA1B8);
        drawLabel(bold, "CATEGORIES", x + 22 * s, y + 72 * s, 7.5f * s, 0xFF8E91A8);

        int active = orbitViewCategory();
        if (active >= 0) {
            float[] pr = orbitRailRect(active);
            float target = pr[1];
            orbitRailPill = orbitRailPill < 0 || !motion ? target : FrameClock.approach(orbitRailPill, target, 13, deltaTime);
            float stretch = Math.min(14 * s, Math.abs(target - orbitRailPill) * .35f);
            float py = orbitRailPill - stretch / 2, ph = pr[3] + stretch;
            r.sdf.shadow(pr[0], py, pr[2], ph, 12 * s, 14 * s, dev.saturnclient.renderer.ObservatoryPalette.alpha(accent, .45f));
            r.sdf.gradientRoundedRect(pr[0], py, pr[2], ph, 12 * s,
                    dev.saturnclient.renderer.ObservatoryPalette.mix(accent, 0xFFFFFFFF, .18f), dev.saturnclient.renderer.ObservatoryPalette.shade(accent, .82f),
                    dev.saturnclient.renderer.ObservatoryPalette.alpha(dev.saturnclient.renderer.ObservatoryPalette.shade(accent, .7f), .85f), dev.saturnclient.renderer.ObservatoryPalette.alpha(dev.saturnclient.renderer.ObservatoryPalette.mix(accent, 0xFFFFFFFF, .3f), .9f));
            r.sdf.gradientBorder(pr[0], py, pr[2], ph, 12 * s, 1 * s, 0xDDFFFFFF, 0x55FFFFFF, 0x22FFFFFF, 0x88FFFFFF);
        }
        for (int i = 0; i < ORBIT_NAMES.length; i++) {
            float[] rr = orbitRailRect(i);
            boolean hot = inside(mx, my, rr[0], rr[1], rr[2], rr[3]);
            orbitRailHover[i] = motion ? FrameClock.approach(orbitRailHover[i], hot ? 1 : 0, 15, deltaTime) : (hot ? 1 : 0);
            float hv = orbitRailHover[i];
            boolean isActive = i == active;
            float enter = motion ? easeOutCubic((orbitOpenTime * 1.2f + .15f - i * .05f) / .4f) : 1;
            try (var fade = r.pushOpacity(Math.max(enter, isActive ? 1 : 0))) {
                float shift = (1 - enter) * -16 * s + hv * 3 * s;
                if (!isActive && hv > .01f) {
                    r.sdf.roundedRect(rr[0], rr[1], rr[2], rr[3], 12 * s, dev.saturnclient.renderer.ObservatoryPalette.alpha(0xFFFFFFFF, .08f * hv));
                }
                Identifier icon = i == 2 ? ORBIT_FRIENDS_ICON : CATEGORIES[RAIL_CATEGORY[ORBIT_RAIL[i]]].icon();
                float iconSize = 16 * s;
                r.textures.icon(icon, rr[0] + 14 * s + shift, rr[1] + rr[3] / 2 - iconSize / 2, iconSize,
                        isActive ? 0xFFFFFFFF : dev.saturnclient.renderer.ObservatoryPalette.mix(0xFFA6A9BE, 0xFFFFFFFF, hv));
                String name = ORBIT_NAMES[i].charAt(0) + ORBIT_NAMES[i].substring(1).toLowerCase(Locale.ROOT);
                drawLabel(bold, name, rr[0] + 40 * s + shift, rr[1] + rr[3] / 2, 10.5f * s,
                        isActive ? 0xFFFFFFFF : dev.saturnclient.renderer.ObservatoryPalette.mix(0xFFC3C6D8, 0xFFFFFFFF, hv));
                int[] counts = orbitCategoryCounts(i);
                if (counts[1] > 0) {
                    String badge = counts[0] > 0 ? counts[0] + "/" + counts[1] : String.valueOf(counts[1]);
                    float bw = bold.measure(badge, 7.5f * s).width() + 12 * s, bh = 16 * s;
                    float bx = rr[0] + rr[2] - bw - 8 * s, by = rr[1] + rr[3] / 2 - bh / 2;
                    boolean lit = counts[0] > 0;
                    r.sdf.roundedRect(bx, by, bw, bh, bh / 2, isActive ? 0x33FFFFFF
                            : lit ? dev.saturnclient.renderer.ObservatoryPalette.alpha(accent, .28f) : 0x14FFFFFF);
                    if (lit && !isActive) r.sdf.border(bx, by, bw, bh, bh / 2, .7f * s, dev.saturnclient.renderer.ObservatoryPalette.alpha(accent, .7f));
                    drawLabel(bold, badge, bx + 6 * s, rr[1] + rr[3] / 2, 7.5f * s,
                            isActive || lit ? 0xFFFFFFFF : 0xFF9EA1B8);
                }
            }
        }
        // Footer of the rail: total active modules with a heartbeat dot.
        int total = 0;
        for (Module module : manager.modules()) if (module.isEnabled()) total++;
        float fy = y + orbitCardH() - 30 * s;
        float beat = motion ? (float) Math.sin(orbitTime * 3) * .5f + .5f : 1;
        r.sdf.shadow(x + 19 * s, fy - 3 * s, 6 * s, 6 * s, 3 * s, 6 * s, dev.saturnclient.renderer.ObservatoryPalette.alpha(total > 0 ? accent : 0xFF808080, .4f + .5f * beat));
        r.sdf.circle(x + 22 * s, fy, 3 * s, total > 0 ? dev.saturnclient.renderer.ObservatoryPalette.mix(accent, 0xFFFFFFFF, .4f) : 0xFF8A8A8A);
        drawLabel(bold, total + " active", x + 32 * s, fy - 5 * s, 9.5f * s, 0xFFFFFFFF);
        drawLabel(r.text, "of " + manager.modules().size() + " modules", x + 32 * s, fy + 7 * s, 7.5f * s, 0xFF9EA1B8);
    }

    /** Enabled and total counts for an orbit category (friends: saved friends). */
    private int[] orbitCategoryCounts(int i) {
        int rail = ORBIT_RAIL[i];
        if (RAIL_CATEGORY[rail] < 0) return new int[]{0, SaturnClient.FRIENDS.list().size()};
        Category category = CATEGORIES[RAIL_CATEGORY[rail]];
        int on = 0, all = 0;
        for (Module module : manager.modules()) {
            if (module.category() != category) continue;
            all++;
            if (module.isEnabled()) on++;
        }
        return new int[]{on, all};
    }

    private void drawOrbitList(Renderer2D r, float mx, float my, float offsetX) {
        float s = orbitScale();
        float bodyX = orbitContentX(), bodyY = orbitBodyY();
        float bodyW = orbitContentW(), bodyH = orbitBodyH();
        int accent = owner.accentColor() | 0xFF000000;
        boolean motion = !owner.reduceMotion();
        List<Module> modules = orbitModules();
        int cols = orbitCols();

        orbitTarget = Math.clamp(orbitTarget, 0, maxOrbitScroll());
        orbitScroll = motion ? FrameClock.approach(orbitScroll, orbitTarget, 18, deltaTime) : orbitTarget;
        if (Math.abs(orbitScroll - orbitTarget) < 0.05f) orbitScroll = orbitTarget;
        float stride = (ORBIT_CELL_H + ORBIT_CELL_GAP) * s;
        int firstRow = (int) (orbitScroll / stride);
        int hotCell = orbitDetail == null ? orbitCellAt(mx, my) : -1;

        try (var clip = r.clips.push(bodyX - 14 * s, bodyY, bodyW + 28 * s, bodyH)) {
            if (modules.isEmpty()) {
                float cx = bodyX + bodyW / 2, cy = bodyY + bodyH * .40f;
                float bob = motion ? (float) Math.sin(orbitTime * 2) * 4 * s : 0;
                r.sdf.shadow(cx - 30 * s, cy - 30 * s + bob, 60 * s, 60 * s, 30 * s, 20 * s, dev.saturnclient.renderer.ObservatoryPalette.alpha(accent, .4f));
                r.sdf.gradientRoundedRect(cx - 28 * s, cy - 28 * s + bob, 56 * s, 56 * s, 28 * s,
                        dev.saturnclient.renderer.ObservatoryPalette.mix(accent, 0xFFFFFFFF, .3f), accent, dev.saturnclient.renderer.ObservatoryPalette.shade(accent, .7f), dev.saturnclient.renderer.ObservatoryPalette.mix(accent, 0xFFFFFFFF, .5f));
                r.sdf.border(cx - 8 * s, cy - 10 * s + bob, 14 * s, 14 * s, 7 * s, 2 * s, 0xFFFFFFFF);
                r.sdf.roundLine(cx + 4 * s, cy + 2 * s + bob, cx + 10 * s, cy + 8 * s + bob, 2.2f * s, 0xFFFFFFFF);
                orbitText(r, query.isBlank() ? "Nothing here yet" : "No modules match \"" + query + "\"",
                        cx, cy + 50 * s, 13 * s, 0xFFFFFFFF);
                orbitText(r, "Try another word or clear the search", cx, cy + 70 * s, 9 * s, 0xFF9EA1B8);
            }
            for (int i = 0; i < modules.size(); i++) {
                float[] c = orbitCellRect(i);
                if (c[1] + c[3] < bodyY - 4 * s) continue;
                if (c[1] > bodyY + bodyH) break;
                drawOrbitCell(r, modules.get(i), i, c, mx, my, i == hotCell, offsetX,
                        Math.max(0, i / cols - firstRow) * cols + i % cols, accent);
            }
        }
        float content = (float) Math.ceil(modules.size() / (double) cols) * stride + 10 * s;
        if (content > bodyH) {
            float thumb = Math.max(30 * s, bodyH * bodyH / content);
            float pos = bodyY + (bodyH - thumb) * Math.clamp(orbitScroll / (content - bodyH), 0, 1);
            float sx = bodyX + bodyW + 9 * s;
            r.sdf.roundedRect(sx, bodyY, 3 * s, bodyH, 1.5f * s, 0x12FFFFFF);
            r.sdf.shadow(sx, pos, 3 * s, thumb, 1.5f * s, 6 * s, dev.saturnclient.renderer.ObservatoryPalette.alpha(accent, .6f));
            r.sdf.gradientRoundedRect(sx, pos, 3 * s, thumb, 1.5f * s,
                    dev.saturnclient.renderer.ObservatoryPalette.mix(accent, 0xFFFFFFFF, .45f), accent, accent, dev.saturnclient.renderer.ObservatoryPalette.mix(accent, 0xFFFFFFFF, .45f));
        }
    }

    /** One module card: tilts toward the cursor, glows when on, ripples when toggled. */
    private void drawOrbitCell(Renderer2D r, Module module, int i, float[] c, float mx, float my, boolean hot,
                               float offsetX, int stagger, int accent) {
        float s = orbitScale();
        boolean motion = !owner.reduceMotion();
        if (i < orbitRowHover.length) {
            orbitRowHover[i] = motion ? FrameClock.approach(orbitRowHover[i], hot ? 1 : 0, 13, deltaTime) : (hot ? 1 : 0);
        }
        float hover = i < orbitRowHover.length ? orbitRowHover[i] : 0;
        float pop = 0;
        if (i < orbitRowPop.length) {
            orbitRowPop[i] = FrameClock.approach(orbitRowPop[i], 0, 3.2f, deltaTime);
            pop = orbitRowPop[i];
        }
        boolean enabled = module.isEnabled();
        float on = uiAnim(module, enabled ? 1 : 0, 10);

        // Staggered pop-in (slight overshoot), then edge fade inside the scroll viewport.
        float enter = motion ? Math.clamp((orbitOpenTime - .08f - stagger * .035f) / .5f, 0, 1) : 1;
        float easeIn = easeOutCubic(enter);
        float bodyY = orbitBodyY(), bodyH = orbitBodyH();
        float edge = Math.min(Math.clamp((c[1] + c[3] - bodyY) / (26 * s), 0, 1),
                Math.clamp((bodyY + bodyH - c[1]) / (26 * s), 0, 1));
        float alpha = easeIn * (.2f + .8f * edge);
        if (alpha <= .01f) return;

        float lift = hover * 3 * s + (motion ? (float) Math.sin(pop * Math.PI) * 3 * s : 0);
        float back = enter - 1;
        float scaleIn = .9f + .1f * (1 + 2.2f * back * back * back + 1.2f * back * back);
        float cw = c[2] * scaleIn, ch = c[3] * scaleIn;
        float x = c[0] + (c[2] - cw) / 2 + offsetX, y = c[1] + (c[3] - ch) / 2 - lift + (1 - easeIn) * 18 * s;
        // Cursor-relative tilt for a little 3D parallax.
        float tiltX = hot ? Math.clamp((mx - (x + cw / 2)) / (cw / 2), -1, 1) * hover : 0;
        float tiltY = hot ? Math.clamp((my - (y + ch / 2)) / (ch / 2), -1, 1) * hover : 0;
        float radius = 16 * s;

        try (var fade = r.pushOpacity(alpha)) {
            r.sdf.shadow(x - tiltX * 4 * s, y + 8 * s - tiltY * 3 * s + lift * .6f, cw, ch, radius, (14 + 10 * hover) * s,
                    dev.saturnclient.renderer.ObservatoryPalette.alpha(0xFF000000, .38f + .15f * hover));
            if (on > .01f || hover > .01f) {
                r.sdf.shadow(x, y, cw, ch, radius, (16 + 8 * hover) * s, dev.saturnclient.renderer.ObservatoryPalette.alpha(accent, .28f * on + .18f * hover));
            }
            int base = dev.saturnclient.renderer.ObservatoryPalette.mix(0x14FFFFFF, 0x26FFFFFF, hover);
            r.sdf.gradientRoundedRect(x, y, cw, ch, radius, base, 0x08FFFFFF, 0x06FFFFFF, dev.saturnclient.renderer.ObservatoryPalette.mix(0x0EFFFFFF, 0x1CFFFFFF, hover));
            if (on > .01f) {
                r.sdf.gradientRoundedRect(x, y, cw, ch, radius,
                        dev.saturnclient.renderer.ObservatoryPalette.alpha(dev.saturnclient.renderer.ObservatoryPalette.mix(accent, 0xFFFFFFFF, .1f), .50f * on), dev.saturnclient.renderer.ObservatoryPalette.alpha(accent, .28f * on),
                        dev.saturnclient.renderer.ObservatoryPalette.alpha(dev.saturnclient.renderer.ObservatoryPalette.shade(accent, .6f), .14f * on), dev.saturnclient.renderer.ObservatoryPalette.alpha(accent, .30f * on));
            }
            try (var cellClip = r.clips.push(x + 1 * s, y + 1 * s, cw - 2 * s, ch - 2 * s)) {
                // Spotlight that follows the cursor across the glass.
                if (hover > .01f && hot) {
                    float spot = 70 * s;
                    r.sdf.shadow(mx - spot / 2, my - spot / 2, spot, spot, spot / 2, 34 * s,
                            dev.saturnclient.renderer.ObservatoryPalette.alpha(0xFFFFFFFF, .16f * hover));
                }
                // Living shimmer across enabled cards.
                if (on > .5f && motion) {
                    float cycle = (orbitTime * .45f + i * .17f) % 2.2f;
                    if (cycle < 1) {
                        float band = cw * .28f, bx = x - band + (cw + band) * cycle;
                        int peak = dev.saturnclient.renderer.ObservatoryPalette.alpha(0xFFFFFFFF, .13f * on);
                        r.sdf.gradientRoundedRect(bx, y, band / 2, ch, 0, 0x00FFFFFF, 0x00FFFFFF, peak, peak);
                        r.sdf.gradientRoundedRect(bx + band / 2, y, band / 2, ch, 0, peak, peak, 0x00FFFFFF, 0x00FFFFFF);
                    }
                }
                // Toggle ripple from the click point.
                if (pop > .01f) {
                    float grow = (1 - pop) * Math.max(cw, ch) * 1.2f;
                    float rx = i < orbitRippleX.length && orbitRippleX[i] != 0 ? orbitRippleX[i] : x + cw - 30 * s;
                    float ry = i < orbitRippleY.length && orbitRippleY[i] != 0 ? orbitRippleY[i] : y + 26 * s;
                    r.sdf.circle(rx, ry, grow, dev.saturnclient.renderer.ObservatoryPalette.alpha(dev.saturnclient.renderer.ObservatoryPalette.mix(accent, 0xFFFFFFFF, enabled ? .35f : .8f), .22f * pop));
                }
            }
            // Top glass highlight and a rim that flows around enabled cards.
            r.sdf.gradientRoundedRect(x + 8 * s, y + 1 * s, cw - 16 * s, 1.2f * s, .6f * s,
                    0x00FFFFFF, 0x00FFFFFF, dev.saturnclient.renderer.ObservatoryPalette.alpha(0xFFFFFFFF, .35f + .3f * hover), dev.saturnclient.renderer.ObservatoryPalette.alpha(0xFFFFFFFF, .35f + .3f * hover));
            float phase = motion ? orbitTime * 1.3f + i : 0;
            int[] rim = new int[4];
            for (int k = 0; k < 4; k++) {
                float v = (float) Math.sin(phase + k * Math.PI / 2) * .5f + .5f;
                int idle = k == 0 ? dev.saturnclient.renderer.ObservatoryPalette.mix(0x40FFFFFF, 0xAAFFFFFF, hover) : k == 3 ? dev.saturnclient.renderer.ObservatoryPalette.mix(0x26FFFFFF, 0x66FFFFFF, hover) : 0x12FFFFFF;
                rim[k] = dev.saturnclient.renderer.ObservatoryPalette.mix(idle, dev.saturnclient.renderer.ObservatoryPalette.alpha(dev.saturnclient.renderer.ObservatoryPalette.mix(accent, 0xFFFFFFFF, v), .45f + .5f * v), on);
            }
            r.sdf.gradientBorder(x, y, cw, ch, radius, (1 + .4f * on) * s, rim[0], rim[1], rim[2], rim[3]);

            float px = tiltX * 2.5f * s, py = tiltY * 2 * s;
            // Monogram tile with a halo when the module is on.
            float tile = 40 * s, tx = x + 16 * s + px, ty = y + 16 * s + py;
            if (on > .01f) {
                float beat = motion ? (float) Math.sin(orbitTime * 2.4f + i) * .5f + .5f : .5f;
                r.sdf.shadow(tx, ty, tile, tile, 12 * s, (8 + 6 * beat) * s, dev.saturnclient.renderer.ObservatoryPalette.alpha(accent, (.45f + .25f * beat) * on));
            }
            r.sdf.gradientRoundedRect(tx, ty, tile, tile, 12 * s,
                    dev.saturnclient.renderer.ObservatoryPalette.mix(0x2AFFFFFF, dev.saturnclient.renderer.ObservatoryPalette.mix(accent, 0xFFFFFFFF, .3f), on),
                    dev.saturnclient.renderer.ObservatoryPalette.mix(0x12FFFFFF, accent, on),
                    dev.saturnclient.renderer.ObservatoryPalette.mix(0x0CFFFFFF, dev.saturnclient.renderer.ObservatoryPalette.shade(accent, .7f), on),
                    dev.saturnclient.renderer.ObservatoryPalette.mix(0x20FFFFFF, dev.saturnclient.renderer.ObservatoryPalette.mix(accent, 0xFFFFFFFF, .45f), on));
            r.sdf.gradientBorder(tx, ty, tile, tile, 12 * s, .9f * s,
                    dev.saturnclient.renderer.ObservatoryPalette.mix(0x55FFFFFF, 0xEEFFFFFF, on), 0x18FFFFFF, 0x18FFFFFF, dev.saturnclient.renderer.ObservatoryPalette.mix(0x30FFFFFF, 0x99FFFFFF, on));
            TextRenderer bold = semibold(r);
            String mono = module.name().isEmpty() ? "?" : module.name().substring(0, 1).toUpperCase(Locale.ROOT);
            float monoSize = 17 * s;
            float monoX = tx + tile / 2 - bold.measure(mono, monoSize).width() / 2;
            drawLabel(bold, mono, monoX + .5f * s, ty + tile / 2 + 1.2f * s, monoSize, 0x44000000);
            drawLabel(bold, mono, monoX, ty + tile / 2, monoSize, 0xFFFFFFFF);

            // Name and two lines of description.
            float textX = tx + tile + 14 * s;
            float textW = x + cw - 62 * s - textX;
            drawLabel(bold, fit(bold, module.name(), 13 * s, textW), textX, y + 28 * s + py, 13 * s, 0xFFFFFFFF);
            float descSize = 8.5f * s;
            float descTop = y + 40 * s + py;
            float lines = r.text.lineHeight(descSize) * 2 + 1 * s;
            try (var descClip = r.clips.push(textX, descTop, x + cw - 16 * s - textX, lines)) {
                r.text.drawWrapped(module.description(), textX, descTop, descSize, x + cw - 20 * s - textX,
                        dev.saturnclient.renderer.ObservatoryPalette.mix(0xFFA9ACC0, 0xFFE4E6F2, Math.max(on, hover)));
            }

            int settingCount = Math.max(0, module.settings().size() - 2);
            if (settingCount > 0) {
                float sy = y + ch - 20 * s + py;
                for (int d = 0; d < 3; d++) {
                    r.sdf.roundedRect(textX + d * 4 * s, sy - (2 + d) * s, 2.4f * s, (4 + 2 * d) * s, 1.2f * s,
                            dev.saturnclient.renderer.ObservatoryPalette.mix(0x66FFFFFF, dev.saturnclient.renderer.ObservatoryPalette.mix(accent, 0xFFFFFFFF, .4f), on));
                }
                drawLabel(r.text, settingCount + (settingCount == 1 ? " setting" : " settings"), textX + 16 * s, sy,
                        7.5f * s, dev.saturnclient.renderer.ObservatoryPalette.mix(0xFF8E91A8, 0xFFD8DAEA, Math.max(on, hover)));
            }
            // Switch, bind chip and settings button.
            drawOrbitSwitch(r, x + cw - 16 * s + px, y + 28 * s + py, on, s);
            float[] gear = orbitGearRect(new float[]{x, y, cw, ch});
            boolean gearHot = inside(mx, my, gear[0], gear[1], gear[2], gear[3]);
            String bind = module.bind().displayValue();
            if (!bind.equalsIgnoreCase("None")) {
                float chipSize = 7.5f * s;
                float chipW = bold.measure(bind, chipSize).width() + 14 * s, chipH = 18 * s;
                float chipX = gear[0] - 6 * s - chipW, chipY = gear[1] + gear[3] / 2 - chipH / 2;
                r.sdf.roundedRect(chipX, chipY + 1.2f * s, chipW, chipH, 6 * s, 0x33000000);
                r.sdf.gradientRoundedRect(chipX, chipY, chipW, chipH, 6 * s, 0x2EFFFFFF, 0x14FFFFFF, 0x14FFFFFF, 0x2EFFFFFF);
                r.sdf.border(chipX, chipY, chipW, chipH, 6 * s, .7f * s, 0x50FFFFFF);
                drawLabel(bold, bind, chipX + 7 * s, chipY + chipH / 2, chipSize, 0xFFF0F1F8);
            }
            if (hover > .02f) {
                try (var gearFade = r.pushOpacity(hover)) {
                    if (gearHot) r.sdf.shadow(gear[0], gear[1], gear[2], gear[3], 7 * s, 8 * s, dev.saturnclient.renderer.ObservatoryPalette.alpha(accent, .6f));
                    r.sdf.roundedRect(gear[0], gear[1], gear[2], gear[3], 7 * s,
                            gearHot ? dev.saturnclient.renderer.ObservatoryPalette.alpha(accent, .6f) : 0x22FFFFFF);
                    r.sdf.border(gear[0], gear[1], gear[2], gear[3], 7 * s, .7f * s, gearHot ? 0xCCFFFFFF : 0x40FFFFFF);
                    float gcx = gear[0] + gear[2] / 2, gcy = gear[1] + gear[3] / 2;
                    for (int d = -1; d <= 1; d++) r.sdf.circle(gcx + d * 5 * s, gcy, 1.5f * s, 0xFFFFFFFF);
                }
            }
        }
    }

    private void drawOrbitFriends(Renderer2D r, float mx, float my) {
        float s = orbitScale();
        float bodyX = orbitContentX(), bodyY = orbitBodyY();
        float bodyW = orbitContentW(), bodyH = orbitBodyH();
        float rowH = 54 * s, stride = 60 * s;
        List<String> friends = orbitFriends();
        java.util.Set<String> online = new java.util.HashSet<>();
        if (minecraft.level != null) {
            for (var player : minecraft.level.players()) {
                online.add(player.getGameProfile().name().toLowerCase(Locale.ROOT));
            }
        }

        orbitTarget = Math.clamp(orbitTarget, 0, Math.max(0, friends.size() * stride - bodyH));
        orbitScroll = owner.reduceMotion() ? orbitTarget
                : FrameClock.approach(orbitScroll, orbitTarget, 20, deltaTime);
        if (Math.abs(orbitScroll - orbitTarget) < 0.05f) orbitScroll = orbitTarget;

        try (var clip = r.clips.push(bodyX, bodyY, bodyW, bodyH)) {
            if (friends.isEmpty()) {
                boolean noneSaved = SaturnClient.FRIENDS.list().isEmpty();
                drawLabel(r.text, noneSaved ? "No friends added yet" : "No matching friends",
                        bodyX + 10 * s, bodyY + 26 * s, 12 * s, 0xFFB0B0B0);
                drawLabel(r.text, noneSaved
                                ? "Use the Friends module or middle-click a player."
                                : "Try a different search.",
                        bodyX + 10 * s, bodyY + 46 * s, 8.5f * s, 0xFF8A8A8A);
            }
            for (int i = 0; i < friends.size(); i++) {
                String name = friends.get(i);
                boolean isOnline = online.contains(name.toLowerCase(Locale.ROOT));
                float rowY = bodyY + i * stride - orbitScroll;
                if (rowY + rowH < bodyY || rowY > bodyY + bodyH) continue;
                boolean hot = inside(mx, my, bodyX, rowY, bodyW, rowH);
                if (i < orbitRowHover.length) {
                    orbitRowHover[i] = owner.reduceMotion() ? (hot ? 1 : 0)
                            : FrameClock.approach(orbitRowHover[i], hot ? 1 : 0, 17, deltaTime);
                }
                float grow = (i < orbitRowHover.length ? orbitRowHover[i] : 0) * 3 * s;
                float rx = bodyX - grow, ry = rowY - grow * 0.4f;
                float rw = bodyW + grow * 2, rh = rowH + grow * 0.8f;
                r.sdf.roundedRect(rx, ry, rw, rh, 12 * s,
                        isOnline ? 0x24FFFFFF : 0x12FFFFFF);
                r.sdf.border(rx, ry, rw, rh, 12 * s, 1 * s,
                        isOnline ? 0x55FFFFFF : 0x28FFFFFF);

                float avatarX = bodyX + 22 * s, avatarY = rowY + rowH / 2;
                r.sdf.circle(avatarX, avatarY, 13 * s,
                        isOnline ? 0x444ADE80 : 0x22FFFFFF);
                String initial = name.isEmpty() ? "?"
                        : name.substring(0, 1).toUpperCase(Locale.ROOT);
                orbitText(r, initial, avatarX, avatarY, 11 * s, 0xFFFFFFFF);

                drawLabel(r.text, fit(r.text, name, 12 * s, bodyW - 190 * s),
                        bodyX + 44 * s, rowY + rowH * 0.40f, 12 * s, 0xFFFFFFFF);
                drawLabel(r.text, isOnline ? "IN YOUR WORLD" : "SAVED FRIEND",
                        bodyX + 44 * s, rowY + rowH * 0.68f, 8.5f * s,
                        isOnline ? 0xFF8FE3A8 : 0xFF9A9A9A);

                String state = isOnline ? "ONLINE" : "OFFLINE";
                float stateW = r.text.measure(state, 9 * s).width();
                drawLabel(r.text, state, bodyX + bodyW - 16 * s - stateW,
                        rowY + rowH / 2, 9 * s, isOnline ? 0xFF7FE09D : 0xFF8A8A8A);
            }
        }
        if (friends.size() * stride > bodyH) {
            float thumb = Math.max(20 * s, bodyH * bodyH / (friends.size() * stride));
            float pos = bodyY + (bodyH - thumb) * Math.clamp(orbitScroll / (friends.size() * stride - bodyH), 0, 1);
            r.fill(bodyX + bodyW + 3 * s, bodyY, 2 * s, bodyH, 0x24FFFFFF, false);
            r.fill(bodyX + bodyW + 3 * s, pos, 2 * s, thumb, 0x99FFFFFF, false);
        }
    }

    private void drawOrbitSwitch(Renderer2D r, float right, float cy, boolean enabled, float s) {
        drawOrbitSwitch(r, right, cy, enabled ? 1 : 0, s);
    }

    /** Pill switch; {@code on} animates 0..1 so the knob slides and the track fills with accent. */
    private void drawOrbitSwitch(Renderer2D r, float right, float cy, float on, float s) {
        float w = 32 * s, h = 16 * s, left = right - w;
        int accent = owner.accentColor() | 0xFF000000;
        if (on > .01f) {
            r.sdf.shadow(left, cy - h / 2, w, h, h / 2, 7 * s, dev.saturnclient.renderer.ObservatoryPalette.alpha(accent, .55f * on));
        }
        r.sdf.roundedRect(left, cy - h / 2, w, h, h / 2, 0x4D000000);
        r.sdf.gradientRoundedRect(left, cy - h / 2, w, h, h / 2,
                dev.saturnclient.renderer.ObservatoryPalette.alpha(dev.saturnclient.renderer.ObservatoryPalette.mix(accent, 0xFFFFFFFF, .3f), on), dev.saturnclient.renderer.ObservatoryPalette.alpha(accent, on),
                dev.saturnclient.renderer.ObservatoryPalette.alpha(dev.saturnclient.renderer.ObservatoryPalette.shade(accent, .8f), on), dev.saturnclient.renderer.ObservatoryPalette.alpha(dev.saturnclient.renderer.ObservatoryPalette.mix(accent, 0xFFFFFFFF, .45f), on));
        r.sdf.border(left, cy - h / 2, w, h, h / 2, .8f * s, dev.saturnclient.renderer.ObservatoryPalette.mix(0x33FFFFFF, 0x80FFFFFF, on));
        float squash = (float) Math.sin(on * Math.PI) * 3 * s;
        float knobR = h / 2 - 2 * s;
        float knob = left + h / 2 + (w - h) * on;
        r.sdf.shadow(knob - knobR, cy - knobR + 1.2f * s, knobR * 2, knobR * 2, knobR, 3 * s, 0x55000000);
        r.sdf.roundedRect(knob - knobR - squash / 2, cy - knobR, knobR * 2 + squash, knobR * 2, knobR,
                dev.saturnclient.renderer.ObservatoryPalette.mix(0xFFD6D8E4, 0xFFFFFFFF, on));
    }

    private void drawOrbitDetail(Renderer2D r, GuiGraphicsExtractor graphics, float mx, float my, float blend) {
        drawOrbitHero(r, mx, my, blend);
        float s = orbitDetailScale();
        float px = orbitPanelX(), py = orbitPanelY();
        float dmx = (mx - px) / s + DETAIL_X;
        float dmy = (my - py) / s + DETAIL_Y;
        float in = easeOutCubic(blend);
        graphics.pose().pushMatrix();
        try {
            graphics.pose().translate(px + (1 - in) * 60 * s, py);
            graphics.pose().scale(s, s);
            graphics.pose().translate(-DETAIL_X, -DETAIL_Y);
            try (var detailFade = r.pushOpacity(in)) {
                drawDetail(r, dmx, dmy);
            }
        } finally {
            graphics.pose().popMatrix();
        }
    }

    /** Left-hand module card in the settings view: big glowing monogram, info and a large toggle. */
    private void drawOrbitHero(Renderer2D r, float mx, float my, float blend) {
        Module module = selectedModule();
        if (module == null) return;
        float s = orbitScale();
        float[] hr = orbitHeroRect();
        if (hr[2] < 120 * s) return;
        int accent = owner.accentColor() | 0xFF000000;
        boolean motion = !owner.reduceMotion();
        float in = easeOutCubic(blend);
        float x = hr[0] - (1 - in) * 50 * s, y = hr[1], w = hr[2], h = hr[3];
        float on = uiAnim(module, module.isEnabled() ? 1 : 0, 10);
        TextRenderer bold = semibold(r);
        try (var fade = r.pushOpacity(in)) {
            r.sdf.shadow(x, y + 8 * s, w, h, 20 * s, 20 * s, 0x55000000);
            r.sdf.gradientRoundedRect(x, y, w, h, 20 * s, dev.saturnclient.renderer.ObservatoryPalette.alpha(accent, .20f + .18f * on), 0x10FFFFFF,
                    0x08FFFFFF, dev.saturnclient.renderer.ObservatoryPalette.alpha(accent, .08f + .1f * on));
            r.sdf.gradientBorder(x, y, w, h, 20 * s, 1 * s, 0x99FFFFFF, dev.saturnclient.renderer.ObservatoryPalette.alpha(accent, .4f), 0x14FFFFFF, 0x44FFFFFF);

            // Name, category and description.
            float cx = x + w / 2, ty = y + 40 * s;
            float nameSize = 18 * s;
            String name = fit(bold, module.name(), nameSize, w - 30 * s);
            drawLabel(bold, name, cx - bold.measure(name, nameSize).width() / 2, ty, nameSize, 0xFFFFFFFF);
            String cat = module.category().name();
            float catW = bold.measure(cat, 7.5f * s).width() + 16 * s;
            r.sdf.roundedRect(cx - catW / 2, ty + 14 * s, catW, 16 * s, 8 * s, dev.saturnclient.renderer.ObservatoryPalette.alpha(accent, .3f));
            r.sdf.border(cx - catW / 2, ty + 14 * s, catW, 16 * s, 8 * s, .7f * s, dev.saturnclient.renderer.ObservatoryPalette.alpha(accent, .8f));
            drawLabel(bold, cat, cx - catW / 2 + 8 * s, ty + 22 * s, 7.5f * s, 0xFFFFFFFF);
            float descTop = ty + 42 * s;
            float descBottom = y + h - 140 * s;
            if (descBottom > descTop + 10 * s) {
                try (var clip = r.clips.push(x + 20 * s, descTop, w - 40 * s, descBottom - descTop)) {
                    r.text.drawWrapped(module.description(), x + 22 * s, descTop, 9 * s, w - 44 * s, 0xFFC9CBDC);
                }
            }

            // Stats row.
            int settingCount = Math.max(0, module.settings().size() - 2);
            String[][] stats = {{"SETTINGS", String.valueOf(settingCount)}, {"KEYBIND", module.bind().displayValue()}};
            float sy = y + h - 122 * s, sw = (w - 44 * s - 10 * s) / 2;
            for (int k = 0; k < 2; k++) {
                float sx = x + 22 * s + k * (sw + 10 * s);
                r.sdf.roundedRect(sx, sy, sw, 44 * s, 10 * s, 0x16FFFFFF);
                r.sdf.border(sx, sy, sw, 44 * s, 10 * s, .7f * s, 0x2AFFFFFF);
                drawLabel(r.text, stats[k][0], sx + 12 * s, sy + 14 * s, 7 * s, 0xFF9EA1B8);
                drawLabel(bold, fit(bold, stats[k][1], 12 * s, sw - 24 * s), sx + 12 * s, sy + 30 * s, 12 * s, 0xFFFFFFFF);
            }

            // Big toggle.
            float[] t = orbitHeroToggleRect();
            t[0] -= (1 - in) * 50 * s;
            boolean hot = inside(mx, my, t[0], t[1], t[2], t[3]);
            float hv = uiAnim("hero-toggle", hot ? 1 : 0, 14);
            r.sdf.shadow(t[0], t[1], t[2], t[3], t[3] / 2, (12 + 8 * hv) * s, dev.saturnclient.renderer.ObservatoryPalette.alpha(accent, .25f + .35f * on + .15f * hv));
            r.sdf.roundedRect(t[0], t[1], t[2], t[3], t[3] / 2, 0x30000000);
            r.sdf.gradientRoundedRect(t[0], t[1], t[2], t[3], t[3] / 2,
                    dev.saturnclient.renderer.ObservatoryPalette.alpha(dev.saturnclient.renderer.ObservatoryPalette.mix(accent, 0xFFFFFFFF, .25f), .25f + .75f * on), dev.saturnclient.renderer.ObservatoryPalette.alpha(accent, .2f + .8f * on),
                    dev.saturnclient.renderer.ObservatoryPalette.alpha(dev.saturnclient.renderer.ObservatoryPalette.shade(accent, .75f), .2f + .8f * on), dev.saturnclient.renderer.ObservatoryPalette.alpha(dev.saturnclient.renderer.ObservatoryPalette.mix(accent, 0xFFFFFFFF, .4f), .25f + .75f * on));
            r.sdf.gradientBorder(t[0], t[1], t[2], t[3], t[3] / 2, 1 * s, dev.saturnclient.renderer.ObservatoryPalette.mix(0x66FFFFFF, 0xEEFFFFFF, Math.max(on, hv)),
                    0x22FFFFFF, 0x22FFFFFF, 0x77FFFFFF);
            if (orbitPop > .01f) {
                float grow = (1 - orbitPop) * 30 * s;
                r.sdf.border(t[0] - grow, t[1] - grow, t[2] + grow * 2, t[3] + grow * 2, t[3] / 2 + grow, 1.5f * s,
                        dev.saturnclient.renderer.ObservatoryPalette.alpha(accent, .8f * orbitPop));
            }
            String label = module.isEnabled() ? "ENABLED" : "ENABLE MODULE";
            float lw = bold.measure(label, 10.5f * s).width();
            drawLabel(bold, label, t[0] + t[2] / 2 - lw / 2, t[1] + t[3] / 2, 10.5f * s, 0xFFFFFFFF);
        }
    }

    private void rotateOrbit(int direction) {
        orbitSelected = Math.floorMod(orbitSelected + direction, ORBIT_NAMES.length);
    }

    private void enterOrbitCategory(int index) {
        if (index < 0 || index >= ORBIT_RAIL.length) return;
        orbitSelected=index;
        orbitCategory=index;
        orbitFadingCategory=-1;
        orbitClosing=false;
        orbitDetail=null;
        orbitScroll=orbitTarget=0;
        java.util.Arrays.fill(orbitRowHover, 0);
        java.util.Arrays.fill(orbitRowPop, 0);
        orbitPop=1;
        orbitOpenTime=0;
        selectRail(ORBIT_RAIL[index]);
    }

    private void leaveOrbitCategory() {
        if (orbitCategory < 0) return;
        orbitFadingCategory = orbitCategory;
        orbitCategory = -1;
        orbitClosing = true;
        orbitDetail = null;
        orbitScroll = orbitTarget = 0;
        query = "";
        searching = false;
        selected = null;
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
        renderer.sdf.border(805, 372, 28, 28, 14, 2, SaturnStyle.alpha(0xFFFFFFFF, 0x66));
        renderer.sdf.border(960, 372, 28, 28, 14, 2, SaturnStyle.alpha(0xFFFFFFFF, 0x66));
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
                SaturnStyle.alpha(0xFFFFFFFF, 0x47));
        renderer.gradient(PANEL_X, PANEL_Y, PANEL_W, 3,
                SaturnStyle.alpha(0xFFFFFFFF, 0x1F), SaturnStyle.alpha(0xFFFFFFFF, 0x1F),
                SaturnStyle.alpha(0xFFFFFFFF, 0x1F), SaturnStyle.alpha(0xFFFFFFFF, 0xF2));

        TextRenderer heading = renderer.text.withFont(TextRenderer.Font.INTER_MEDIUM);
        SaturnStyle.orbit(renderer, 86, 98, 13);
        drawLabel(heading, "SATURN CLIENT", 110, 98, 16, CREAM);
        drawLabel(renderer.text, "OG // WARM REFERENCE", 110, 118, TAG_FONT, 0xFFFFFFFF);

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
                SaturnStyle.alpha(0xFFFFFFFF, hot || searching ? 0x80 : 0x33));
        float iconX = SEARCH_X + 14;
        float iconY = SEARCH_Y + SEARCH_H / 2;
        renderer.sdf.circle(iconX - 1, iconY - 1, 3.5f, 0xFFFFFFFF);
        renderer.sdf.roundLine(iconX + 1.5f, iconY + 1.5f, iconX + 5, iconY + 5, 1.3f,
                SaturnStyle.alpha(0xFFFFFFFF, 0xB3));

        String text = searching || !query.isEmpty() ? query : "search modules";
        int color = searching || !query.isEmpty() ? CREAM : FAINT;
        float textX = SEARCH_X + 28;
        drawLabel(renderer.text, fit(renderer.text, text, 10, SEARCH_W - 36), textX,
                SEARCH_Y + SEARCH_H / 2, 10, color);
        if (searching && System.nanoTime() / 500_000_000L % 2 == 0) {
            float caret = textX + renderer.text.measure(text, 10).width();
            renderer.fill(caret, SEARCH_Y + 8, 1, SEARCH_H - 16, 0xFFFFFFFF, false);
        }
    }

    private void drawHudButton(Renderer2D renderer, float mx, float my) {
        boolean hot = inside(mx, my, HUD_X, HUD_Y, HUD_W, HUD_H);
        renderer.sdf.roundedRect(HUD_X, HUD_Y, HUD_W, HUD_H, 7,
                SaturnStyle.alpha(0xFFFFFFFF, hot ? 0x3D : 0x1F));
        renderer.sdf.border(HUD_X, HUD_Y, HUD_W, HUD_H, 7, 1,
                SaturnStyle.alpha(0xFFFFFFFF, 0x4D));
        drawLabel(renderer.text, "HUD", HUD_X + HUD_W / 2
                - renderer.text.measure("HUD", TAG_FONT).width() / 2, HUD_Y + HUD_H / 2, TAG_FONT,
                0xFFFFFFFF);
    }

    private void drawRail(Renderer2D renderer, float mx, float my) {
        renderer.gradient(RAIL_X, RAIL_Y, RAIL_W, RAIL_H, RAIL_TOP, RAIL_TOP, RAIL_BOTTOM, RAIL_BOTTOM);
        renderer.sdf.border(RAIL_X, RAIL_Y, RAIL_W, RAIL_H, 9, 1,
                SaturnStyle.alpha(0xFFFFFFFF, 0x24));
        drawLabel(renderer.text, "CATEGORY", RAIL_X + 16, 160, TAG_FONT, 0xFFFFFFFF);

        for (int i = 0; i < RAIL_NAMES.length; i++) {
            float y = RAIL_TOP_ROW + i * RAIL_ROW_STRIDE;
            boolean active = i == railIndex;
            boolean hot = inside(mx, my, RAIL_X + 12, y, RAIL_W - 24, RAIL_ROW_HEIGHT);
            if (active) {
                renderer.sdf.roundedRect(RAIL_X + 12, y, RAIL_W - 24, RAIL_ROW_HEIGHT, 7,
                        SaturnStyle.alpha(0xFFFFFFFF, 0x29));
                renderer.fill(RAIL_X + 12, y, 2, RAIL_ROW_HEIGHT, 0xFFFFFFFF, false);
            } else if (hot) {
                renderer.sdf.roundedRect(RAIL_X + 12, y, RAIL_W - 24, RAIL_ROW_HEIGHT, 7,
                        SaturnStyle.alpha(CREAM, 0x0D));
            }
            drawLabel(renderer.text, RAIL_NAMES[i], RAIL_X + 28, y + RAIL_ROW_HEIGHT / 2,
                    ROW_FONT, active ? CREAM : MUTED);
            String count = String.format(Locale.ROOT, "%02d",
                    i == 6 ? friendCount() : countFor(CATEGORIES[RAIL_CATEGORY[i]]));
            drawLabel(renderer.text, count, RAIL_X + RAIL_W - 24
                    - renderer.text.measure(count, TINY_FONT).width(), y + RAIL_ROW_HEIGHT / 2,
                    TINY_FONT, MUTED);
        }

        drawLabel(renderer.text, owner.themeKeyLabel() + "  THEME", RAIL_X + 16, 550,
                TINY_FONT, FAINT);
        drawLabel(renderer.text, "BIND  G", RAIL_X + 16, 568, TAG_FONT, 0xFFFFFFFF);
    }

    private void drawModuleArea(Renderer2D renderer, float mx, float my) {
        drawLabel(renderer.text, fit(renderer.text, viewTitle() + " MODULES", TAG_FONT, LIST_W - 20),
                LIST_X + 16, 160, TAG_FONT, 0xFFFFFFFF);
        drawLabel(renderer.text, "live modules / click to toggle", LIST_X + 16, 178,
                TINY_FONT, FAINT);

        Category cat = categoryAtRail(railIndex);
        if (cat == Category.CONFIG && !friendsOnly) {
            renderer.sdf.roundedRect(LIST_X + 6, LIST_ROW_TOP, LIST_W - 12,
                    LIST_VIEW_BOTTOM - LIST_ROW_TOP, 8, SaturnStyle.alpha(CREAM, 0x08));
            float configX = LIST_X + 14;
            float configY = LIST_ROW_TOP + 6;
            float configW = LIST_W - 28;
            float configH = LIST_VIEW_BOTTOM - LIST_ROW_TOP - 12;
            configPanel.shape(configY, configH, 8);
            try (var clip = renderer.clips.push(LIST_X + 6, LIST_ROW_TOP,
                    LIST_W - 12, LIST_VIEW_BOTTOM - LIST_ROW_TOP)) {
                configPanel.render(renderer, configX, configY, configW, configH, mx, my, 0xFFFFFFFF);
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
                            SaturnStyle.alpha(0xFFFFFFFF, 0x1F));
                    renderer.sdf.border(LIST_X + 6, y, LIST_W - 12, LIST_ROW_HEIGHT, 7, 1,
                            SaturnStyle.alpha(0xFFFFFFFF, 0x52));
                    renderer.fill(LIST_X + 6, y + 5, 2, LIST_ROW_HEIGHT - 10, 0xFFFFFFFF, false);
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
        int accent = owner.accentColor() | 0xFF000000;
        if (orbitHome) {
            renderer.sdf.gradientRoundedRect(DETAIL_X, DETAIL_Y, DETAIL_W, DETAIL_H, 14,
                    0x14FFFFFF, 0x0AFFFFFF, 0x0AFFFFFF, 0x14FFFFFF);
            renderer.sdf.gradientBorder(DETAIL_X, DETAIL_Y, DETAIL_W, DETAIL_H, 14, 1,
                    0x40FFFFFF, 0x10FFFFFF, 0x10FFFFFF, 0x26FFFFFF);
        } else {
            renderer.sdf.roundedRect(DETAIL_X, DETAIL_Y, DETAIL_W, DETAIL_H, 9, DEEP);
            renderer.sdf.border(DETAIL_X, DETAIL_Y, DETAIL_W, DETAIL_H, 9, 1,
                    SaturnStyle.alpha(0xFFFFFFFF, 0x24));
        }
        drawLabel(renderer.text, "SELECTED MODULE", DETAIL_LEFT, 160, TAG_FONT,
                dev.saturnclient.renderer.ObservatoryPalette.mix(accent, 0xFFFFFFFF, .45f));

        Module module = selectedModule();
        if (module == null) {
            drawLabel(renderer.text, "NO SELECTION", DETAIL_LEFT, 188, 20, CREAM);
            return;
        }

        TextRenderer heading = renderer.text.withFont(TextRenderer.Font.INTER_SEMIBOLD);
        drawLabel(heading, fit(heading, module.name().toUpperCase(Locale.ROOT), 20, DETAIL_CONTENT_W),
                DETAIL_LEFT, 188, 20, CREAM);
        try (var clip = renderer.clips.push(DETAIL_LEFT, 202, DETAIL_CONTENT_W, 34)) {
            renderer.text.drawWrapped(module.description(), DETAIL_LEFT, 202, SETTING_FONT,
                    DETAIL_CONTENT_W, MUTED);
        }

        drawLabel(renderer.text, "ENABLED", DETAIL_LEFT, 240, TAG_FONT, MUTED);
        drawSwitch(renderer, DETAIL_RIGHT, 240, module.isEnabled(), module);
        renderer.fill(DETAIL_LEFT, 260, DETAIL_CONTENT_W, 1,
                SaturnStyle.alpha(0xFFFFFFFF, 0x24), false);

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
        if (!orbitHome) drawLabel(renderer.text, status, DETAIL_LEFT, 558, TAG_FONT, 0xFFFFFFFF);
    }

    /** Glassy control well; {@code lit} tints it with the accent (open dropdown, listening bind, action). */
    private void controlBox(Renderer2D renderer, float x, float y, float w, float h, boolean lit) {
        if (!orbitHome) {
            renderer.sdf.roundedRect(x, y, w, h, 6, CONTROL_SOFT);
            return;
        }
        int accent = owner.accentColor() | 0xFF000000;
        renderer.sdf.gradientRoundedRect(x, y, w, h, 7,
                lit ? dev.saturnclient.renderer.ObservatoryPalette.alpha(accent, .45f) : 0x24FFFFFF, lit ? dev.saturnclient.renderer.ObservatoryPalette.alpha(accent, .30f) : 0x12FFFFFF,
                lit ? dev.saturnclient.renderer.ObservatoryPalette.alpha(accent, .22f) : 0x0CFFFFFF, lit ? dev.saturnclient.renderer.ObservatoryPalette.alpha(accent, .38f) : 0x1CFFFFFF);
        renderer.sdf.gradientBorder(x, y, w, h, 7, .9f,
                lit ? 0xCCFFFFFF : 0x55FFFFFF, lit ? dev.saturnclient.renderer.ObservatoryPalette.alpha(accent, .7f) : 0x18FFFFFF,
                0x18FFFFFF, lit ? 0x66FFFFFF : 0x30FFFFFF);
    }

    private void drawSwitch(Renderer2D renderer, float right, float centerY, boolean enabled, Object key) {
        float on = uiAnim(key, enabled ? 1 : 0, 12);
        float width = 28, height = 14, left = right - width;
        int accent = owner.accentColor() | 0xFF000000;
        if (on > .01f) renderer.sdf.shadow(left, centerY - height / 2, width, height, height / 2, 6,
                dev.saturnclient.renderer.ObservatoryPalette.alpha(accent, .5f * on));
        renderer.sdf.roundedRect(left, centerY - height / 2, width, height, height / 2, TRACK);
        renderer.sdf.gradientRoundedRect(left, centerY - height / 2, width, height, height / 2,
                dev.saturnclient.renderer.ObservatoryPalette.alpha(dev.saturnclient.renderer.ObservatoryPalette.mix(accent, 0xFFFFFFFF, .3f), on), dev.saturnclient.renderer.ObservatoryPalette.alpha(accent, on),
                dev.saturnclient.renderer.ObservatoryPalette.alpha(dev.saturnclient.renderer.ObservatoryPalette.shade(accent, .8f), on), dev.saturnclient.renderer.ObservatoryPalette.alpha(dev.saturnclient.renderer.ObservatoryPalette.mix(accent, 0xFFFFFFFF, .45f), on));
        float squash = (float) Math.sin(on * Math.PI) * 2.5f;
        float knobR = height / 2 - 1.5f;
        float knob = left + height / 2 + (width - height) * on;
        renderer.sdf.roundedRect(knob - knobR - squash / 2, centerY - knobR, knobR * 2 + squash, knobR * 2, knobR,
                dev.saturnclient.renderer.ObservatoryPalette.mix(MUTED, 0xFFFFFFFF, on));
    }

    private void drawSwitch(Renderer2D renderer, float right, float centerY, boolean enabled) {
        float width = 28;
        float height = 13;
        float left = right - width;
        renderer.sdf.roundedRect(left, centerY - height / 2, width, height, height / 2,
                enabled ? 0xFFFFFFFF : TRACK);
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
        float[] rowState = settingRowAnims.computeIfAbsent(setting, k -> new float[1]);
        rowState[0] = owner.reduceMotion() ? (hot ? 1 : 0) : FrameClock.approach(rowState[0], hot ? 1 : 0, 16, deltaTime);
        float rowHot = rowState[0];
        if (rowHot > .01f || setting == expanded) {
            int accent = owner.accentColor() | 0xFF000000;
            float k = Math.max(rowHot, setting == expanded ? .6f : 0);
            renderer.sdf.gradientRoundedRect(DETAIL_LEFT - 6, y + 2, DETAIL_CONTENT_W + 12,
                    SETTING_ROW_H - 4, 7, dev.saturnclient.renderer.ObservatoryPalette.alpha(accent, .16f * k), dev.saturnclient.renderer.ObservatoryPalette.alpha(accent, .10f * k),
                    dev.saturnclient.renderer.ObservatoryPalette.alpha(0xFFFFFFFF, .02f * k), dev.saturnclient.renderer.ObservatoryPalette.alpha(0xFFFFFFFF, .05f * k));
            renderer.sdf.roundedRect(DETAIL_LEFT - 6, y + 10, 2, SETTING_ROW_H - 20, 1,
                    dev.saturnclient.renderer.ObservatoryPalette.alpha(dev.saturnclient.renderer.ObservatoryPalette.mix(accent, 0xFFFFFFFF, .35f), k));
        }
        renderer.fill(DETAIL_LEFT, y + SETTING_ROW_H - 1, DETAIL_CONTENT_W, 1,
                SaturnStyle.alpha(0xFFFFFFFF, 0x14), false);

        String name = setting.name();
        if (setting instanceof BooleanSetting) {
            drawLabel(renderer.text, fit(renderer.text, name, SETTING_FONT,
                    DETAIL_CONTENT_W - 44), DETAIL_LEFT, centerY, SETTING_FONT, MUTED);
            drawSwitch(renderer, DETAIL_RIGHT, centerY, ((BooleanSetting) setting).get(), setting);
        } else if (setting instanceof ChoiceSetting choice) {
            drawLabel(renderer.text, fit(renderer.text, name, SETTING_FONT,
                    DETAIL_CONTENT_W - 160), DETAIL_LEFT, centerY, SETTING_FONT, MUTED);
            float boxLeft = DETAIL_RIGHT - 150;
            controlBox(renderer, boxLeft, y + 8, 150, 26, setting == expanded);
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
            controlBox(renderer, DETAIL_RIGHT - 140, y + 8, 140, 26, setting == binding);
            String value = setting == binding ? "Press input..." : bind.displayValue();
            drawLabel(renderer.text, fit(renderer.text, value, SETTING_FONT, 124),
                    DETAIL_RIGHT - 130, centerY, SETTING_FONT,
                    setting == binding ? 0xFFFFFFFF : CREAM);
        } else if (setting instanceof StringSetting text) {
            drawLabel(renderer.text, fit(renderer.text, name, SETTING_FONT,
                    DETAIL_CONTENT_W - 150), DETAIL_LEFT, centerY, SETTING_FONT, MUTED);
            boolean editing = setting == editingText;
            controlBox(renderer, DETAIL_RIGHT - 140, y + 8, 140, 26, editing);
            if (editing) {
                sliderInputLeft = DETAIL_RIGHT - 140;
                sliderInputRight = DETAIL_RIGHT;
                sliderInputCenterY = centerY;
                String value = fit(renderer.text, sliderText, SETTING_FONT, 124);
                drawLabel(renderer.text, value, DETAIL_RIGHT - 130, centerY, SETTING_FONT, 0xFFFFFFFF);
                if (!value.isEmpty() || sliderCaret == 0) {
                    String before = sliderText.substring(0, Math.clamp(sliderCaret, 0, sliderText.length()));
                    float caret = DETAIL_RIGHT - 130 + renderer.text.measure(
                            fit(renderer.text, before, SETTING_FONT, 124), SETTING_FONT).width();
                    float idle = (System.nanoTime() - sliderEditedAt) * 1e-9f;
                    if (idle < 0.5f || idle % 1f < 0.5f) {
                        renderer.fill(Math.min(caret, DETAIL_RIGHT - 12), centerY - 8, 1, 16, 0xFFFFFFFF, false);
                    }
                }
            } else {
                String value = text.get().isBlank() ? "Not set" : text.get();
                drawLabel(renderer.text, fit(renderer.text, value, SETTING_FONT, 124),
                        DETAIL_RIGHT - 130, centerY, SETTING_FONT, text.get().isBlank() ? FAINT : CREAM);
            }
        } else if (setting instanceof ActionSetting) {
            drawLabel(renderer.text, fit(renderer.text, name, SETTING_FONT,
                    DETAIL_CONTENT_W - 60), DETAIL_LEFT, centerY, SETTING_FONT, CREAM);
            controlBox(renderer, DETAIL_RIGHT - 54, y + 8, 54, 26, true);
            drawLabel(renderer.text, "RUN", DETAIL_RIGHT - 38, centerY, SETTING_FONT, 0xFFFFFFFF);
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
        drawLabel(renderer.text, value, bounds[0], centerY, SETTING_FONT, 0xFFFFFFFF);
        if (!suffix.isEmpty()) {
            drawLabel(renderer.text, suffix, bounds[1], centerY, SETTING_FONT, FAINT);
        }
        if (editing) {
            String before = sliderText.substring(0, Math.clamp(sliderCaret, 0, sliderText.length()));
            float caret = bounds[0] + renderer.text.measure(before, SETTING_FONT).width();
            float idle = (System.nanoTime() - sliderEditedAt) * 1e-9f;
            if (idle < 0.5f || idle % 1f < 0.5f) {
                renderer.fill(caret, centerY - 8, 1, 16, 0xFFFFFFFF, false);
            }
        }

        float trackY = y + 32;
        float trackW = DETAIL_CONTENT_W;
        SliderSetting slider = setting instanceof SliderSetting valueSlider ? valueSlider : null;
        float fraction = slider == null ? 0 : Math.clamp(slider.fraction(), 0, 1);
        int accent = owner.accentColor() | 0xFF000000;
        float shownFraction = uiAnim(setting, fraction, 22);
        renderer.sdf.roundedRect(DETAIL_LEFT, trackY - 2, trackW, 4, 2, TRACK);
        if (shownFraction > 0) {
            float fill = trackW * shownFraction;
            renderer.sdf.shadow(DETAIL_LEFT, trackY - 2, fill, 4, 2, 5, dev.saturnclient.renderer.ObservatoryPalette.alpha(accent, .45f));
            renderer.sdf.gradientRoundedRect(DETAIL_LEFT, trackY - 2, fill, 4, 2,
                    dev.saturnclient.renderer.ObservatoryPalette.shade(accent, .85f), dev.saturnclient.renderer.ObservatoryPalette.shade(accent, .85f),
                    dev.saturnclient.renderer.ObservatoryPalette.mix(accent, 0xFFFFFFFF, .35f), dev.saturnclient.renderer.ObservatoryPalette.mix(accent, 0xFFFFFFFF, .35f));
        }
        float knobX = DETAIL_LEFT + trackW * shownFraction;
        renderer.sdf.shadow(knobX - 6, trackY - 6, 12, 12, 6, 6, dev.saturnclient.renderer.ObservatoryPalette.alpha(accent, .6f));
        renderer.sdf.circle(knobX, trackY, 5.5f, 0xFFFFFFFF);
        renderer.sdf.circle(knobX, trackY, 2.2f, accent);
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
                    active ? SaturnStyle.alpha(0xFFFFFFFF, 0x2E) : CONTROL);
            if (active) {
                renderer.fill(DETAIL_LEFT, y + 3, 2, CHOICE_ROW_H - 8, 0xFFFFFFFF, false);
            }
            drawLabel(renderer.text, fit(renderer.text, choice.choices().get(i), SETTING_FONT,
                    DETAIL_CONTENT_W - 24), DETAIL_LEFT + 12, y + (CHOICE_ROW_H - 2) / 2,
                    SETTING_FONT, active ? 0xFFFFFFFF : CREAM);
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
        renderer.fill(x, position, 2, thumb, SaturnStyle.alpha(0xFFFFFFFF, 0x99), false);
    }

    private void drawFooter(Renderer2D renderer, float mx, float my) {
        renderer.fill(PANEL_X, FOOTER_Y, PANEL_W, FOOTER_H, DEEP, false);
        renderer.fill(PANEL_X, FOOTER_Y, PANEL_W, 1, SaturnStyle.alpha(0xFFFFFFFF, 0x2B), false);
        String[] labels = {"ESC CLOSE", owner.themeKeyLabel() + " THEME", "FRIENDS", "H HUD"};
        for (int i = 0; i < FOOTER_X.length; i++) {
            float x = FOOTER_X[i];
            boolean hot = inside(mx, my, x - 5, FOOTER_Y, FOOTER_W[i], FOOTER_H);
            if (hot) {
                renderer.fill(x - 5, FOOTER_Y + 3, FOOTER_W[i], FOOTER_H - 6,
                        SaturnStyle.alpha(0xFFFFFFFF, 0x18), false);
            }
            drawLabel(renderer.text, labels[i], x, FOOTER_Y + FOOTER_H / 2, TINY_FONT,
                    hot ? 0xFFFFFFFF : FAINT);
        }
        float buildX = PANEL_X + 500;
        float buildW = PANEL_W - 516;
        boolean buildHot = inside(mx, my, buildX, FOOTER_Y, buildW, FOOTER_H);
        if (buildHot) {
            renderer.fill(buildX, FOOTER_Y + 3, buildW, FOOTER_H - 6,
                    SaturnStyle.alpha(0xFFFFFFFF, 0x18), false);
        }
        String tag = fit(renderer.text, BetaBuildInfo.badge() + "  " + BetaBuildInfo.footerLine(),
                TAG_FONT, buildW - 12);
        drawLabel(renderer.text, tag, PANEL_X + PANEL_W - 16
                - renderer.text.measure(tag, TAG_FONT).width(), FOOTER_Y + FOOTER_H / 2,
                TAG_FONT, buildHot ? CREAM : 0xFFFFFFFF);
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
        UiSounds.play(SaturnSounds.TAB);
        stopEditingSlider(false);
        stopEditingText(false);
        releaseDrags();
        expanded = null;
        binding = null;
        configPanel.unfocus();
        railIndex = index;
        friendsOnly = index == 6;
        searching = false;
        query = "";
        listScroll = listTarget = 0;
        settingsScroll = settingsTarget = 0;
        selected = firstVisible();
    }

    private void selectModule(Module module) {
        if (selected == module) return;
        stopEditingSlider(false);
        stopEditingText(false);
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
        if (orbitHome) {
            if (orbitClosing) return true;
            float mx=(float)event.x(),my=(float)event.y(),size=orbitSize();
            boolean left = button == InputConstants.MOUSE_BUTTON_LEFT;
            boolean right = button == InputConstants.MOUSE_BUTTON_RIGHT;
            if (orbitCategory >= 0) {
                float[] back = orbitBackRect();
                if (left && inside(mx, my, back[0], back[1], back[2], back[3])) {
                    if (orbitDetail != null) orbitDetail = null;
                    else leaveOrbitCategory();
                    return true;
                }
                int rail = orbitRailAt(mx, my);
                if (left && rail >= 0) {
                    if (rail != orbitCategory) enterOrbitCategory(rail);
                    else orbitDetail = null;
                    return true;
                }
                if (orbitDetail != null) {
                    if (left) {
                        float[] toggle = orbitHeroToggleRect();
                        if (inside(mx, my, toggle[0], toggle[1], toggle[2], toggle[3])) {
                            orbitDetail.toggle();
                            UiSounds.play(orbitDetail.isEnabled() ? SaturnSounds.TOGGLE_ON : SaturnSounds.TOGGLE_OFF);
                            orbitPop = 1;
                            return true;
                        }
                        float s = orbitDetailScale();
                        float dmx = (mx - orbitPanelX()) / s + DETAIL_X;
                        float dmy = (my - orbitPanelY()) / s + DETAIL_Y;
                        if (inside(dmx, dmy, DETAIL_RIGHT - 40, 228, 40, 24)) {
                            orbitDetail.toggle();
                            UiSounds.play(orbitDetail.isEnabled() ? SaturnSounds.TOGGLE_ON : SaturnSounds.TOGGLE_OFF);
                            return true;
                        }
                        if (inside(dmx, dmy, DETAIL_LEFT - 6, SETTINGS_TOP - 8,
                                DETAIL_CONTENT_W + 12, SETTINGS_BOTTOM - SETTINGS_TOP + 16)
                                && clickSetting(orbitDetail, dmx, dmy)) {
                            return true;
                        }
                    }
                } else if (orbitConfigView()) {
                    configPanel.mouseClicked(mx, my, button);
                    return true;
                } else if (orbitFriendsView()) {
                    if (inside(mx, my, orbitContentX(), orbitBodyY(), orbitContentW(), orbitBodyH())) return true;
                } else if (left || right) {
                    int cell = orbitCellAt(mx, my);
                    List<Module> modules = orbitModules();
                    if (cell >= 0 && cell < modules.size()) {
                        Module module = modules.get(cell);
                        float[] gear = orbitGearRect(orbitCellRect(cell));
                        if (right || inside(mx, my, gear[0], gear[1], gear[2], gear[3])) {
                            selectModule(module);
                            orbitDetail = module;
                            settingsScroll = settingsTarget = 0;
                        } else {
                            module.toggle();
                            UiSounds.play(module.isEnabled() ? SaturnSounds.TOGGLE_ON : SaturnSounds.TOGGLE_OFF);
                            if (cell < orbitRowPop.length) {
                                orbitRowPop[cell] = 1;
                                orbitRippleX[cell] = mx;
                                orbitRippleY[cell] = my;
                            }
                        }
                        return true;
                    }
                    float[] search = orbitSearchRect();
                    if (left && inside(mx, my, search[0], search[1], search[2], search[3])) {
                        searching = true;
                        return true;
                    }
                }
                if (orbitRingFade > 0.2f) {
                    int tile = orbitTileAt(mx, my);
                    if (left && tile >= 0) {
                        enterOrbitCategory(tile); return true;
                    }
                }
                if (left && my>height*.89f) searching=true;
                else if (left && my<height*.19f && mx>width*.68f) {
                    if(mx<width*.75f) owner.openHudEditor();
                    else if(mx<width*.82f) enterOrbitCategory(4);
                    else enterOrbitCategory(orbitSelected);
                }
                return true;
            }
            if (!left) return true;
            int tile = orbitTileAt(mx, my);
            if (tile >= 0) {
                enterOrbitCategory(tile); return true;
            }
            if(my>height*.89f) { enterOrbitCategory(orbitSelected); searching=true; }
            else if(my<height*.19f && mx>width*.68f) {
                if(mx<width*.75f) owner.openHudEditor();
                else if(mx<width*.82f) enterOrbitCategory(4);
                else enterOrbitCategory(orbitSelected);
            }
            return true;
        }

        if (editingSlider != null) {
            if (inside(x, y, sliderInputLeft - 4, sliderInputCenterY - 10,
                    sliderInputRight - sliderInputLeft + 8, 20)) {
                sliderCaret = caretAt(sliderText, x - sliderInputLeft);
                sliderEditedAt = System.nanoTime();
                return true;
            }
            stopEditingSlider(true);
        }
        if (editingText != null) {
            if (inside(x, y, sliderInputLeft - 4, sliderInputCenterY - 10,
                    sliderInputRight - sliderInputLeft + 8, 20)) {
                sliderCaret = caretAt(sliderText, x - sliderInputLeft);
                sliderEditedAt = System.nanoTime();
                return true;
            }
            stopEditingText(true);
        }
        if (binding != null) {
            // 0-based mouse event -> 1-based bind encoding (1 = LMB).
            binding.bindMouse(button + 1);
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
                case 1 -> owner.cycleTheme();
                case 2 -> selectRail(6);
                case 3 -> owner.openHudEditor();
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
            if (left) {
                module.toggle();
                UiSounds.play(module.isEnabled() ? SaturnSounds.TOGGLE_ON : SaturnSounds.TOGGLE_OFF);
            }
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
        if (setting instanceof StringSetting text) {
            startEditingText(text, x);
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
        if (setting instanceof BooleanSetting booleanSetting) {
            UiSounds.play(booleanSetting.get() ? SaturnSounds.TOGGLE_ON : SaturnSounds.TOGGLE_OFF);
        }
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
        UiSounds.play(SaturnSounds.SLIDER);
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

    private void startEditingText(StringSetting setting, float clickX) {
        UiSounds.play(SaturnSounds.SLIDER);
        editingText = setting;
        sliderText = setting.get();
        float[] bounds = {DETAIL_RIGHT - 140, DETAIL_RIGHT - 16, DETAIL_RIGHT};
        sliderInputLeft = bounds[0];
        sliderInputRight = bounds[2];
        sliderInputCenterY = 0;
        sliderCaret = caretAt(sliderText, clickX - sliderInputLeft);
        sliderEditedAt = System.nanoTime();
    }

    private void stopEditingText(boolean apply) {
        if (editingText == null) return;
        if (apply) {
            editingText.setValue(sliderText.strip());
        }
        editingText = null;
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
        if (orbitHome && orbitDetail != null) {
            float s = orbitDetailScale();
            drag((float) ((event.x() - orbitPanelX()) / s + DETAIL_X),
                    (float) ((event.y() - orbitPanelY()) / s + DETAIL_Y));
        } else {
            drag(localX(event.x()), localY(event.y()));
        }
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
        if (orbitHome) {
            if (orbitClosing) return true;
            if (orbitCategory >= 0) {
                float s = orbitScale();
                if (orbitDetail != null) {
                    settingsTarget = Math.clamp(settingsTarget - (float) vertical * SETTING_ROW_H,
                            0, maxSettingsScroll());
                } else if (orbitConfigView()) {
                    configPanel.mouseScrolled((float) mouseX, (float) mouseY, vertical);
                } else {
                    orbitTarget = Math.clamp(orbitTarget - (float) vertical * 60 * s * 2,
                            0, maxOrbitScroll());
                }
            } else if (vertical != 0) {
                rotateOrbit(vertical < 0 ? 1 : -1);
            }
            return true;
        }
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
        if (editingText != null) {
            if (codepoint >= 32 && codepoint < 127 && sliderText.length() < 64) {
                sliderText = sliderText.substring(0, sliderCaret) + (char) codepoint
                        + sliderText.substring(sliderCaret);
                sliderCaret++;
                sliderEditedAt = System.nanoTime();
            }
            return true;
        }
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
                orbitTarget = orbitScroll = 0;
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
        if (searching) {
            if (key == InputConstants.KEY_ESCAPE || key == InputConstants.KEY_RETURN
                    || key == InputConstants.KEY_NUMPADENTER) {
                searching = false;
                query = "";
                orbitTarget = orbitScroll = 0;
                selected = firstVisible();
            } else if (key == InputConstants.KEY_BACKSPACE && !query.isEmpty()) {
                query = query.substring(0, query.length() - 1);
                orbitTarget = orbitScroll = 0;
                listScroll = listTarget = 0;
                selected = firstVisible();
            }
            return true;
        }
        if (key == capturedBindKey) return true;
        if (editingText != null) {
            if (key == InputConstants.KEY_ESCAPE) {
                stopEditingText(false);
            } else if (key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER) {
                stopEditingText(true);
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
        if (editingSlider != null) {
            if (key == InputConstants.KEY_ESCAPE) {
                stopEditingSlider(false);
        stopEditingText(false);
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
        if (orbitHome) {
            if (orbitClosing) return true;
            if(key==InputConstants.KEY_ESCAPE) {
                if (orbitDetail != null) orbitDetail = null;
                else if (orbitCategory >= 0) leaveOrbitCategory();
                else closeMenu();
            }
            else if(key==InputConstants.KEY_F) {
                if (orbitCategory < 0) enterOrbitCategory(orbitSelected);
                searching = true;
            }
            else if(key==InputConstants.KEY_H) owner.openHudEditor();
            else if (orbitCategory < 0 && (key==InputConstants.KEY_RIGHT || key==InputConstants.KEY_D)) rotateOrbit(1);
            else if (orbitCategory < 0 && (key==InputConstants.KEY_LEFT || key==InputConstants.KEY_A)) rotateOrbit(-1);
            else if (orbitCategory < 0 && (key==InputConstants.KEY_RETURN || key==InputConstants.KEY_SPACE))
                enterOrbitCategory(orbitSelected);
            return true;
        }
        switch (key) {
            case InputConstants.KEY_ESCAPE -> { orbitHome=true; query=""; searching=false; }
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
        stopEditingText(false);
        configPanel.unfocus();
        if (owner != null) owner.setEnabled(false);
        UiSounds.play(SaturnSounds.PANEL_CLOSE);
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
        stopEditingText(false);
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
                || editingText != null || configPanel.focused();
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
        stopEditingText(false);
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
        stopEditingText(false);
        configPanel.unfocus();
        Screen behind = returnTo;
        returnTo = null;
        minecraft.gui.setScreen(new HudEditorScreen(manager, owner::accentColor, behind, true));
    }
}
