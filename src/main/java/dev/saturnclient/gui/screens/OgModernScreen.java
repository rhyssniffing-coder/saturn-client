package dev.saturnclient.gui.screens;

import dev.saturnclient.SaturnClient;

import dev.saturnclient.audio.SaturnSounds;
import dev.saturnclient.audio.UiSounds;
import dev.saturnclient.renderer.FrameClock;
import dev.saturnclient.renderer.HudStyle;
import dev.saturnclient.renderer.ObservatoryPalette;
import dev.saturnclient.renderer.Renderer2D;
import dev.saturnclient.renderer.SaturnStyle;
import dev.saturnclient.renderer.SceneShaders;
import dev.saturnclient.renderer.SpringAnimation;
import dev.saturnclient.renderer.TextRenderer;
import dev.saturnclient.renderer.Theme;
import dev.saturnclient.systems.themes.UserTheme;
import dev.saturnclient.systems.themes.UserThemes;
import dev.saturnclient.settings.ActionSetting;
import dev.saturnclient.settings.BindSetting;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.ChoiceSetting;
import dev.saturnclient.settings.ColorSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.settings.ModeSetting;
import dev.saturnclient.renderer.StarArt;
import dev.saturnclient.settings.Setting;
import dev.saturnclient.settings.SettingLabels;
import dev.saturnclient.settings.SliderSetting;
import dev.saturnclient.settings.StringSetting;
import dev.saturnclient.systems.beta.BetaBuildInfo;
import dev.saturnclient.systems.stars.BotUnlock;
import dev.saturnclient.systems.stars.StarAudio;
import dev.saturnclient.systems.stars.StarBank;
import dev.saturnclient.systems.stars.StarCatcherModule;
import dev.saturnclient.systems.stars.StarHud;
import dev.saturnclient.systems.bots.BotQueue;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Favorites;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.systems.modules.ModuleManager;
import dev.saturnclient.systems.modules.client.ClickGuiModule;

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
    /** Longest text a setting takes; a macro with several commands needs some room. */
    private static final int TEXT_MAX = 240;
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
    /** Rows visible at once in an expanded choice dropdown; longer lists scroll. */
    private static final int CHOICE_ROWS = 8;
    private static final float COLOR_FIELD_H = 70;
    private static final float COLOR_FIELD_GAP = 6;
    private static final float HUE_H = 8;
    private static final float HUE_GAP = 8;
    private static final float COLOR_EXTRA_H = COLOR_FIELD_GAP + COLOR_FIELD_H + HUE_GAP + HUE_H + 12;
    private static final float SETTING_FONT = 9;
    private static final float TAG_FONT = 9;
    private static final float TINY_FONT = 8;
    private static final float ROW_FONT = 11;

    /** The fixed categories first, then any category added to the enum later. */
    private static final Category[] CATEGORIES = categories();

    private static Category[] categories() {
        List<Category> all = new ArrayList<>(List.of(Category.COMBAT, Category.PLAYER, Category.RENDER, Category.MOVEMENT,
                Category.CLIENT, Category.HUD, Category.CONFIG));
        for (Category category : Category.values()) if (!all.contains(category)) all.add(category);
        return all.toArray(Category[]::new);
    }

    private static final String[] RAIL_NAMES = {"Combat", "Player", "Render", "Movement", "Client", "HUD", "Friends", "Config"};
    private static final int[] RAIL_CATEGORY = withExtras(new int[]{0, 1, 2, 3, 4, 5, -1, 6}, 7);
    private static final float ORBIT_DETAIL_W = 540;
    private static final float ORBIT_PAGE_W = PageStyle.WIDTH + 32;

    private final ModuleManager manager;
    private final ClickGuiModule owner;
    private final TextRenderer measureText = new Renderer2D(null).text;
    private final FrameClock clock = new FrameClock();
    private ConfigPanel configPanel;
    private final KeybindsPage keybindsPage;
    private final BotsPage botsPage;
    private ThemePage themePage;
    private final StatsPage statsPage = new StatsPage();
    /** 0 while the open card is a module list, 1 while it is a wide page. */
    private float orbitWide;

    private Screen returnTo;
    private Screen cleanViewBackground;
    private Module selected;
    private Setting<?> expanded;
    /** Pixel scroll of the expanded choice dropdown (only one dropdown is open at a time). */
    private float choiceScroll;
    private float choiceScrollTarget;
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
    /** Field for unlock codes in the Bots category. */
    private boolean codeFocused;
    private String codeText = "";
    private String codeNote = "";
    private boolean codeNoteGood;
    private float codeNoteAge = 99;
    private String codeBannerTitle = "", codeBannerText = "";
    private float codeBannerAge = 99;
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
    private float orbitKick;
    /** One round of the categories takes 40 seconds. */
    private static final float ORBIT_TURN = (float) (Math.PI * 2 / 40);
    /** Seconds since the open category / settings view appeared; drives entrance animations. */
    private float orbitOpenTime;
    private Module orbitShownDetail;
    private final java.util.HashMap<Object, float[]> uiAnims = new java.util.HashMap<>();
    /** Springs start and stop softly, where a plain approach jumps off at full speed. */
    private final SpringAnimation openSpring = new SpringAnimation(), wideSpring = new SpringAnimation(), detailSpring = new SpringAnimation();
    private final java.util.IdentityHashMap<Object, SpringAnimation> switches = new java.util.IdentityHashMap<>();
    private final java.util.IdentityHashMap<Setting<?>, float[]> rowPlaces = new java.util.IdentityHashMap<>();
    private final float[] orbitPop = new float[ORBIT_NAMES.length];
    /** Progress of a page sliding in after another one, and the side it comes from. */
    private float pageTurn = 1;
    private int pageFrom = 1;
    private float traceTime = 9, detailTime = 9, expandGrow = 1;
    private Setting<?> grown;
    private float lightX, lightY;
    /** The theme before the current one fades out on top of it. */
    private Theme lastTheme, oldTheme;
    private float themeFade = 1;
    private final java.util.IdentityHashMap<Object, float[]> settingRowAnims = new java.util.IdentityHashMap<>();
    private final float[] orbitRippleX = new float[256];
    private final float[] orbitRippleY = new float[256];
    private float orbitDetailBlend;
    private static final float ORBIT_CELL_H = 52, ORBIT_CELL_GAP = 6;
    /** Module card highlighted by the arrow keys, or -1 while the mouse is in charge. */
    private int orbitCursor = -1;
    private float orbitLastMx;
    private float orbitLastMy;
    /** The F that opened the search also arrives as typed text; it must not land in the field. */
    private boolean swallowSearchKey;
    private boolean textInputOn;
    private record ClampedText(String source, float width, float size, String text) {
    }
    private final java.util.IdentityHashMap<Object, ClampedText> clampedTexts = new java.util.IdentityHashMap<>();
    private float orbitRingFade = 1;
    private float orbitSphereFade;
    private float orbitSphereGrow;
    /** Seconds since the menu opened; drives the planet's arrival. */
    private float orbitIntro;
    /** Where and when the last theme switch started its ripple. */
    private float rippleX, rippleY, rippleTime = 9;
    private static final float INTRO_LAND = .55f;
    private int orbitFadingCategory = -1;
    private boolean orbitClosing;
    /** Rail entry behind each label on the planet's ring. */
    private static final int[] ORBIT_RAIL = withExtras(new int[]{0, 1, 6, 2, 7, 3, 4}, 8);
    private static final String[] ORBIT_NAMES = orbitNames();

    /** Appends one index for every category beyond the seven fixed ones. */
    private static int[] withExtras(int[] base, int next) {
        int[] all = java.util.Arrays.copyOf(base, base.length + CATEGORIES.length - 7);
        for (int i = base.length; i < all.length; i++) all[i] = next++;
        return all;
    }

    private static String[] orbitNames() {
        String[] names = new String[ORBIT_RAIL.length];
        for (int i = 0; i < names.length; i++) {
            int category = RAIL_CATEGORY[ORBIT_RAIL[i]];
            names[i] = category < 0 ? "Friends" : CATEGORIES[category] == Category.CONFIG ? "Configs" : CATEGORIES[category].title();
        }
        return names;
    }
    private Object hoverTarget;
    private float hoverX;
    private float hoverY;
    private long hoverSoundAt;
    private boolean sounded;
    private CombatGroup combatGroup;
    private boolean activeOnly;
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
        keybindsPage = new KeybindsPage(manager, new KeybindsPage.Host() {
            @Override
            public BindSetting listening() {
                return binding;
            }

            @Override
            public void listen(BindSetting bind) {
                binding = bind;
                capturedBindKey = -1;
            }

            @Override
            public boolean removable(BindSetting bind) {
                return bind != owner.bind();
            }

            @Override
            public void sound(boolean on) {
                OgModernScreen.this.sound(on ? SaturnSounds.TOGGLE_ON : SaturnSounds.TOGGLE_OFF);
            }
        });
        botsPage = new BotsPage(manager, new BotsPage.Host() {
            @Override
            public BindSetting listening() {
                return binding;
            }

            @Override
            public void listen(BindSetting bind) {
                binding = bind;
                capturedBindKey = -1;
            }

            @Override
            public void toggle(Module module) {
                toggleModule(module);
            }

            @Override
            public float shake(Module module) {
                return lockShake(module);
            }

            @Override
            public void click() {
                OgModernScreen.this.sound(SaturnSounds.CLICK);
            }

            @Override
            public void toggled(boolean on) {
                OgModernScreen.this.sound(on ? SaturnSounds.TOGGLE_ON : SaturnSounds.TOGGLE_OFF);
            }

            @Override
            public void swipe() {
                OgModernScreen.this.sound(SaturnSounds.SWIPE);
            }
        });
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
        orbitCursor = -1;
        query = "";
        java.util.Arrays.fill(orbitRowHover, 0);
        java.util.Arrays.fill(orbitRowPop, 0);
        orbitRingFade = 1;
        orbitSphereFade = 0;
        orbitSphereGrow = 0;
        orbitIntro = 0;
        rippleTime = 9;
        pageTurn = 1;
        lastTheme = null;
        themeFade = 1;
        java.util.Arrays.fill(orbitPop, 0);
        orbitFadingCategory = -1;
        orbitClosing = false;
        closing = false;
        releaseDrags();
        stopEditingSlider(false);
        stopEditingText(false);
        sound(SaturnSounds.PANEL_OPEN);
        expanded = null;
        searching = false;
        capturedBindKey = -1;
        textInputOn = false;
        opacity = 0;
        listScroll = listTarget = 0;
        settingsScroll = settingsTarget = 0;
        if (configPanel == null) {
            configPanel = new ConfigPanel(minecraft);
            themePage = new ThemePage(minecraft);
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
        // Descriptions match from the start of a word: "aim" finds "aimed" but not "claimed".
        return module.name().toLowerCase(Locale.ROOT).contains(needle)
                || compact(module.name()).contains(compact(needle))
                || (" " + module.description().toLowerCase(Locale.ROOT)).contains(" " + needle)
                || matchingSetting(module, needle) != null;
    }

    /** The setting a search points to, for words that are in neither the name nor the description. */
    private static Setting<?> matchingSetting(Module module, String needle) {
        if (needle.length() < 3) return null;
        for (Setting<?> setting : module.settings()) {
            if (setting.isVisible() && canReset(setting) && !setting.name().equals("Bind mode")
                    && (" " + setting.label().toLowerCase(Locale.ROOT)).contains(" " + needle)) return setting;
        }
        return null;
    }

    /** Lets "killaura" find Kill Aura. */
    private static String compact(String text) {
        return text.toLowerCase(Locale.ROOT).replace(" ", "");
    }

    private List<Module> foundModules = List.of();
    private String foundFor;
    private long foundAt;

    /** A search reads every name, description and setting, and several parts of one frame ask for it, so its result is kept for a moment. */
    private List<Module> visibleModules() {
        if (query.isBlank()) {
            foundFor = null;
            return findModules();
        }
        String wanted = query + '\n' + friendsOnly + activeOnly;
        long now = System.nanoTime();
        if (!wanted.equals(foundFor) || now - foundAt > 150_000_000L) {
            foundModules = findModules();
            foundFor = wanted;
            foundAt = now;
        }
        return new ArrayList<>(foundModules);
    }

    private List<Module> findModules() {
        String needle = query.strip().toLowerCase(Locale.ROOT);
        List<Module> result = new ArrayList<>();
        // An active search looks across every category; the rail filter only
        // applies while browsing, otherwise results silently come up empty.
        Category railCategory = needle.isEmpty() && !activeOnly ? categoryAtRail(railIndex) : null;
        CombatGroup group = railCategory == Category.COMBAT ? combatGroup : null;
        for (Module module : manager.modules()) {
            if (friendsOnly) {
                if (module.category() != Category.PLAYER
                        || !module.name().toLowerCase(Locale.ROOT).contains("friend")) continue;
            } else if (railCategory != null && module.category() != railCategory) {
                continue;
            }
            if (activeOnly && !friendsOnly && !module.isEnabled()) continue;
            if (group != null && !group.contains(module)) continue;
            if (!needle.isEmpty() && !hasText(module, needle)) continue;
            result.add(module);
        }
        // Name matches first, then modules that only mention the word in their description.
        if (!needle.isEmpty()) result.sort(java.util.Comparator.comparingInt(module -> searchRank(module, needle)));
        // Modules with a star lead every list, in their usual order.
        else if (Favorites.any()) result.sort(java.util.Comparator.comparingInt(module -> Favorites.has(module) ? 0 : 1));
        return result;
    }

    private static int searchRank(Module module, String needle) {
        String name = module.name().toLowerCase(Locale.ROOT);
        String joined = compact(name), wanted = compact(needle);
        return name.startsWith(needle) || joined.startsWith(wanted) ? 0 : name.contains(needle) || joined.contains(wanted) ? 1
                : (" " + module.description().toLowerCase(Locale.ROOT)).contains(" " + needle) ? 2 : 3;
    }

    private boolean searchActive() {
        return !query.isBlank();
    }

    private void clearSearch() {
        searching = false;
        query = "";
        orbitTarget = orbitScroll = 0;
        orbitCursor = -1;
        listScroll = listTarget = 0;
    }

    /**
     * Minecraft 26.3 only sends typed characters to a screen that asked for text input. Vanilla fields do that
     * themselves; the search box and value fields here are custom, so they have to ask.
     */
    private void syncTextInput() {
        boolean wanted = !closing && (searching || codeFocused || botsPage.typing() || themePage != null && themePage.typing() || editingSlider != null || editingText != null);
        if (wanted == textInputOn) return;
        textInputOn = wanted;
        minecraft.onTextInputFocusChange(this, wanted);
    }

    /** Commits typed values and stops listening for a key, so no hidden field keeps the keyboard. */
    private void endInput() {
        botsPage.finishTyping(true);
        botsPage.release();
        themePage.leave();
        blurCode();
        stopEditingSlider(true);
        stopEditingText(true);
        binding = null;
        expanded = null;
        releaseDrags();
        configPanel.unfocus();
    }

    private void openOrbitDetail(Module module) {
        endInput();
        searching = false;
        selectModule(module);
        orbitDetail = module;
        detailTime = orbitDetailBlend > .5f ? .08f : 0;
        rowPlaces.clear();
        settingsScroll = settingsTarget = 0;
        sound(SaturnSounds.TAB);
    }

    private void closeOrbitDetail() {
        endInput();
        orbitDetail = null;
        sound(SaturnSounds.CLICK);
    }

    private Module firstVisible() {
        List<Module> modules = visibleModules();
        return modules.isEmpty() ? null : modules.getFirst();
    }

    private Module selectedModule() {
        // The open settings view always wins, whatever the search field or category says.
        if (orbitHome && orbitDetail != null) return selected = orbitDetail;
        // Keep showing the same module while its panel slides away.
        if (orbitHome && orbitDetailBlend > .005f && orbitShownDetail != null) return orbitShownDetail;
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
                height += choiceVisibleRows(choice) * CHOICE_ROW_H + 4;
            } else if (setting instanceof ColorSetting) {
                height += COLOR_EXTRA_H;
            }
        }
        return height;
    }

    private float settingsTop() { return orbitHome ? DETAIL_Y + DETAIL_HEAD : SETTINGS_TOP; }
    private float settingsBottom() { return orbitHome ? DETAIL_Y + detailH() - DETAIL_FOOT : SETTINGS_BOTTOM; }

    private float maxSettingsScroll() {
        return Math.max(0, settingsHeight(selectedModule()) - (settingsBottom() - settingsTop()));
    }

    /** Rows shown at once in an expanded choice dropdown. */
    private static int choiceVisibleRows(ChoiceSetting choice) {
        return Math.min(choice.choices().size(), CHOICE_ROWS);
    }

    private static float maxChoiceScroll(ChoiceSetting choice) {
        return Math.max(0, (choice.choices().size() - choiceVisibleRows(choice)) * CHOICE_ROW_H);
    }

    /** Screen-space rect of the expanded choice dropdown for the given module, or null. */
    private float[] choiceDropdownRect(Module module) {
        if (module == null || !(expanded instanceof ChoiceSetting choice)) return null;
        for (Placement placement : placements(module)) {
            if (placement.setting() == expanded) {
                return new float[]{DETAIL_LEFT, placement.y() + SETTING_ROW_H,
                        DETAIL_CONTENT_W, choiceVisibleRows(choice) * CHOICE_ROW_H + 4};
            }
        }
        return null;
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics) {
        // A theme with its own scene covers everything, so whatever lies behind it needs no drawing.
        if (!closing && opacity > .998f && owner.theme().backdrop != dev.saturnclient.renderer.Theme.Backdrop.NONE) return;
        Screen behind = cleanViewBackground;
        if (behind != null && behind != this
                && !(behind instanceof HudEditorScreen) && !(behind instanceof OgModernScreen)) {
            graphics.extractWithoutMouse(() -> {
                behind.extractBackground(graphics);
                graphics.nextStratum();
                behind.extractRenderState(graphics);
            });
        } else if (minecraft.level == null) {
            extractPanorama(graphics);
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics) {
        int mouseX = graphics.mouseX(), mouseY = graphics.mouseY();
        deltaTime = clock.nextDelta();
        updateView();
        syncTextInput();
        opacity = FrameClock.approach(opacity, closing ? 0 : 1, closing ? 26 : 24, deltaTime);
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
            boolean themedBackdrop = owner.theme().backdrop != dev.saturnclient.renderer.Theme.Backdrop.NONE;
            if (themedBackdrop) {
                dev.saturnclient.renderer.ThemeBackdrop.draw(renderer, owner.theme(), width, height, orbitTime, owner.reduceMotion());
                graphics.nextStratum();
            }
            Theme theme = owner.theme();
            if (lastTheme != theme) {
                oldTheme = lastTheme;
                lastTheme = theme;
                themeFade = oldTheme == null || owner.reduceMotion() ? 1 : 0;
            }
            if (themeFade < 1) {
                themeFade = Math.min(1, themeFade + Math.min(deltaTime, .05f) / .55f);
                if (oldTheme.backdrop != dev.saturnclient.renderer.Theme.Backdrop.NONE) {
                    try (var fade = renderer.pushOpacity((1 - FrameClock.smoothStep(themeFade)) * .997f)) {
                        dev.saturnclient.renderer.ThemeBackdrop.draw(renderer, oldTheme, width, height, orbitTime, false);
                    }
                    graphics.nextStratum();
                }
            }
            if (orbitHome) {
                // Ring menu: keep the blurred world visible and bright instead of dimming it.
                if (!themedBackdrop && dev.saturnclient.systems.modules.render.PostProcessingModule.active()) {
                    // Cheaper blur: the menu is re-rendered every frame, so keep the
                    // downsample high and the pass count low to stay responsive.
                    renderer.blur.backdropSaturated(renderer, 0, 0, width, height, 5, 3, 0xFFFFFFFF);
                    graphics.nextStratum();
                    // A light veil, so that white text also reads in front of a bright sky.
                    renderer.sdf.gradientRoundedRect(0, 0, width, height, 0, 0x3D07070E, 0x5207070E, 0x5207070E, 0x3D07070E);
                } else if (!themedBackdrop) {
                    // Without the blur everything behind stays sharp; the menu would be unreadable on top of it.
                    renderer.sdf.gradientRoundedRect(0, 0, width, height, 0, 0xC907070E, 0xE007070E, 0xE007070E, 0xC907070E);
                }
                if (!themedBackdrop && !owner.reduceMotion()) {
                    dev.saturnclient.renderer.ThemeBackdrop.drift(renderer, owner.theme(), width, height, orbitTime);
                    graphics.nextStratum();
                }
                codeNoteAge += deltaTime;
                codeBannerAge += deltaTime;
                drawOrbit(renderer, graphics, mouseX, mouseY);
                UiFx.draw(renderer, height);
                if (codeBannerAge < 3.4f) {
                    graphics.nextStratum();
                    StarHud.unlocked(renderer, width / 2f, height * .5f, Math.max(.6f, Math.min(width / 700f, height / 400f)),
                            codeBannerTitle, codeBannerText, codeBannerAge, owner.reduceMotion());
                }
                if (AllBotsShow.playing()) {
                    graphics.nextStratum();
                    AllBotsShow.draw(renderer, width, height, deltaTime, owner.reduceMotion());
                }
                if (BotTutorial.playing()) {
                    graphics.nextStratum();
                    BotTutorial.draw(renderer, width, height, owner.accentColor() | 0xFF000000, mouseX, mouseY, deltaTime, owner.reduceMotion());
                }
                return;
            }
            if (!themedBackdrop && dev.saturnclient.systems.modules.render.PostProcessingModule.active()) {
                renderer.blur.backdrop(renderer, 0, 0, width, height, 6, 2, 0xFFFFFFFF);
                graphics.nextStratum();
            }
            if (!themedBackdrop) renderer.fill(0, 0, width, height, 0x22000000, false);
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

    private float orbitScale() {
        float fit = Math.min(width / 1662f, height / 928f) * Math.clamp(owner.guiScale(), .6f, 1.4f);
        // In a small window everything grows a little, or the text would be too small to read.
        fit *= Math.clamp(1 + (1000 - minecraft.getWindow().getHeight()) / 1800f, 1, 1.22f);
        // The planet always keeps some room beside the two panels.
        return Math.min(fit, width / 1360f);
    }
    private float orbitSize() { return 114 * orbitScale(); }

    /** Radius of the planet; its ring reaches 2.31 radii. */
    private float orbitR() {
        float s = orbitScale();
        float home = Math.min(170 * s, Math.min(width / 5.2f, height * .22f));
        float open = Math.min(170 * s, orbitCardRest() / 5.1f), exit = orbitExit();
        return (home + (open - home) * orbitSphereFade) * orbitArrival() * (1 - .5f * exit * exit);
    }
    /** The planet flies in from far away and settles with a small overshoot. */
    private float orbitArrival() {
        if (owner.reduceMotion() || orbitIntro >= INTRO_LAND * 1.6f) return 1;
        float t = Math.min(1, orbitIntro / (INTRO_LAND * 1.6f)) - 1;
        return .30f + .70f * (1 + 2.4f * t * t * t + 1.4f * t * t);
    }
    private float orbitCx() { return width / 2f + (orbitCardRest() / 2 - width / 2f) * orbitSphereFade; }
    private float orbitCy() {
        // Where the menu is enlarged, the planet moves up to leave room for the themes below it.
        return height / 2f + 8 * orbitScale() - Math.max(0, 860 * orbitScale() - height) * .5f;
    }
    private boolean orbitSidePanel() { return orbitViewCategory() >= 0; }

    private float orbitCardW() {
        float s = orbitScale();
        return Math.min((420 + (ORBIT_PAGE_W - 420) * orbitWide) * s, width - 56 * s);
    }
    private float orbitCardH() { return Math.min(height * .84f - 14 * orbitScale(), 800 * orbitScale()); }
    /** The list sits at the right edge and moves over when the settings panel opens beside it. */
    private float orbitCardRest() {
        float s = orbitScale();
        return width - 28 * s - orbitCardW() - orbitDetailBlend * (ORBIT_DETAIL_W + 16) * s;
    }
    /** It comes in from the right when a category opens, and leaves the same way. */
    private float orbitCardX() {
        return orbitCardRest() + ((1 - orbitSphereFade) * 110 + orbitExit() * 80) * orbitScale();
    }
    private float orbitCardY() { return height * .16f; }
    private float orbitContentX() { return orbitCardX() + 16 * orbitScale(); }
    private float orbitContentW() { return orbitCardW() - 32 * orbitScale(); }
    private float orbitBodyY() {
        float s = orbitScale();
        return orbitCardY() + (orbitPageView() ? 78 : orbitGroupsShown() ? 172 : orbitCodesShown() ? 152 : 114) * s;
    }
    private float orbitBodyH() { return orbitCardY() + orbitCardH() - 38 * orbitScale() - orbitBodyY(); }

    /** Screen rect of module row {@code i}: x, y, w, h. */
    private float[] orbitCellRect(int i) {
        float s = orbitScale();
        return new float[]{orbitContentX(), orbitBodyY() + 4 * s + i * (ORBIT_CELL_H + ORBIT_CELL_GAP) * s - orbitScroll,
                orbitContentW(), ORBIT_CELL_H * s};
    }

    private float[] orbitGearRect(float[] cell) {
        float s = orbitScale();
        return new float[]{cell[0] + cell[2] - 80 * s, cell[1] + cell[3] / 2 - 11 * s, 24 * s, 22 * s};
    }

    private float[] orbitStarRect(float[] cell) {
        float s = orbitScale();
        return new float[]{cell[0] + cell[2] - 107 * s, cell[1] + cell[3] / 2 - 11 * s, 24 * s, 22 * s};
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

    private float[] orbitSearchRect() {
        float s = orbitScale();
        return new float[]{orbitContentX(), orbitCardY() + 72 * s, orbitContentW(), 32 * s};
    }

    /** The code field is there as long as a bot is locked, and while it still says what a code did. */
    private boolean orbitCodesShown() {
        return categoryAtRail(railIndex) == Category.BOTS && !searchActive() && !activeOnly
                && (BotUnlock.next() != null || codeNoteAge < 5);
    }

    private float[] orbitCodeRect() {
        float s = orbitScale();
        // On the Bots page it sits in the header, between the title and the buttons.
        if (orbitBotsView()) return new float[]{orbitContentX() + 330 * s, orbitCardY() + 19 * s, 360 * s, 32 * s};
        return new float[]{orbitContentX(), orbitCardY() + 112 * s, orbitContentW(), 32 * s};
    }

    private float orbitCodeButtonW() {
        return 74 * orbitScale();
    }

    private void drawOrbitCode(Renderer2D r, float mx, float my, float s, int accent) {
        float[] b = orbitCodeRect();
        float bw = orbitCodeButtonW(), bx = b[0] + b[2] - bw - 4 * s, cy = b[1] + b[3] / 2;
        boolean over = inside(mx, my, b[0], b[1], b[2], b[3]), overButton = over && mx >= bx;
        float focus = uiAnim("orbit-code", codeFocused ? 1 : over ? .5f : 0, 14);
        if (focus > .01f) r.sdf.shadow(b[0], b[1], b[2], b[3], 9 * s, 9 * s, ObservatoryPalette.alpha(StarArt.GOLD, .35f * focus));
        r.sdf.roundedRect(b[0], b[1], b[2], b[3], 9 * s, 0x66000000);
        r.sdf.border(b[0], b[1], b[2], b[3], 9 * s, 1.2f * s, ObservatoryPalette.mix(0x80FFC94D, 0xFFFFC94D, focus));
        StarArt.padlock(r, b[0] + 17 * s, cy, 16 * s, 0, StarArt.GOLD, 1);
        boolean note = codeNoteAge < 5 && codeText.isEmpty();
        String text;
        int color;
        if (note) {
            text = codeNote;
            color = codeNoteGood ? 0xFF9BF0B8 : 0xFFFF9AA3;
        } else if (codeText.isEmpty()) {
            text = codeFocused ? (System.nanoTime() / 500_000_000L % 2 == 0 ? "|" : "") : "Have a code? Enter it here";
            color = codeFocused ? 0xFFFFFFFF : 0xFFB4B6C4;
        } else {
            text = codeText + (codeFocused && System.nanoTime() / 500_000_000L % 2 == 0 ? "|" : "");
            color = 0xFFFFFFFF;
        }
        float room = bx - b[0] - 40 * s, size = 11.5f * s;
        if (!note && !codeText.isEmpty()) {
            // A code is longer than the field, so it shows its end, where typing goes on.
            int from = 0;
            if (r.text.measure(text, size).width() > room) {
                from = Math.max(0, text.length() - (int) (room / Math.max(1, r.text.measure(text, size).width()) * text.length()));
                while (from < text.length() && r.text.measure("..." + text.substring(from), size).width() > room) from++;
            }
            if (from > 0) text = "..." + text.substring(from);
        }
        drawLabel(r.text, note ? fit(r.text, text, size, room) : text, b[0] + 31 * s, cy, size, color);
        int fill = overButton ? ObservatoryPalette.mix(StarArt.GOLD, 0xFFFFFFFF, .3f) : StarArt.GOLD;
        r.sdf.roundedRect(bx, b[1] + 4 * s, bw, b[3] - 8 * s, 6 * s, fill);
        TextRenderer bold = semibold(r);
        String label = codeText.isEmpty() ? "Paste" : "Unlock";
        drawLabel(bold, label, bx + (bw - bold.measure(label, 11 * s).width()) / 2, cy, 11 * s, 0xFF17131F);
    }

    private boolean clickOrbitCode(float mx, float my) {
        float[] b = orbitCodeRect();
        if (!orbitCodesShown() || !inside(mx, my, b[0], b[1], b[2], b[3])) {
            blurCode();
            return false;
        }
        searching = false;
        focusCode();
        if (mx >= b[0] + b[2] - orbitCodeButtonW() - 4 * orbitScale()) {
            if (codeText.isEmpty()) pasteCode();
            else enterCode();
        }
        return true;
    }

    private void focusCode() {
        if (codeFocused) return;
        codeFocused = true;
        codeNoteAge = 99;
        // Loads the sound of an opening padlock while the code is being typed.
        StarAudio.open();
    }

    private void blurCode() {
        if (!codeFocused) return;
        codeFocused = false;
        StarAudio.close();
    }

    private void pasteCode() {
        String pasted;
        try {
            pasted = minecraft.keyboardHandler.getClipboard();
        } catch (RuntimeException blocked) {
            pasted = "";
        }
        addCode(pasted == null ? "" : pasted);
        if (codeText.isEmpty()) codeSays("Copy a code first", false);
    }

    private void addCode(String text) {
        StringBuilder clean = new StringBuilder(codeText);
        for (int i = 0; i < text.length() && clean.length() < 160; i++) {
            char c = text.charAt(i);
            if (c > 32 && c < 127) clean.append(c);
        }
        codeText = clean.toString();
        codeNoteAge = 99;
    }

    private void codeSays(String note, boolean good) {
        codeNote = note;
        codeNoteGood = good;
        codeNoteAge = 0;
        if (!good) sound(SaturnSounds.REJECT);
    }

    private void enterCode() {
        if (codeText.isEmpty()) return;
        List<BotUnlock> opened = new java.util.ArrayList<>();
        var result = StarBank.redeem(codeText, minecraft.getUser().getName(), opened);
        codeText = "";
        switch (result) {
            case WRONG -> codeSays("That code isn't valid", false);
            case OTHER_PLAYER -> codeSays("That code is for another player", false);
            case EXPIRED -> codeSays("That code has expired", false);
            case NOTHING_NEW -> codeSays("You already have those bots", false);
            case UNLOCKED -> {
                boolean all = BotUnlock.next() == null;
                java.util.Arrays.fill(orbitRowPop, 1);
                String names = opened.stream().map(unlock -> unlock.title).collect(java.util.stream.Collectors.joining(", "));
                codeSays(all ? "All bots unlocked. Have fun!" : "Unlocked: " + names, true);
                if (all) {
                    codeFocused = false;
                    AllBotsShow.start();
                    return;
                }
                codeBannerTitle = opened.size() == 1 ? opened.getFirst().title.toUpperCase(java.util.Locale.ROOT) + " UNLOCKED"
                        : opened.size() + " BOT TYPES UNLOCKED";
                codeBannerText = opened.size() == 1 ? "Your code worked." : names;
                codeBannerAge = 0;
                StarAudio.volume(StarCatcherModule.shared().volume());
                StarAudio.play(dev.saturnclient.systems.stars.StarMixer.Sound.UNLOCK, 1, .95f);
                blurCode();
            }
        }
    }

    /** Header buttons: 0 back, 1 previous category, 2 next category. */
    private float[] orbitHeaderButton(int i) {
        float s = orbitScale();
        float x = i == 0 ? orbitContentX() : orbitContentX() + orbitContentW() - (i == 1 ? 58 : 27) * s;
        return new float[]{x, orbitCardY() + 20 * s, 27 * s, 30 * s};
    }

    /** "N active" chip: shows only the modules that are switched on. */
    private float[] orbitActiveChip() {
        float s = orbitScale();
        return new float[]{orbitContentX() + orbitContentW() - 152 * s, orbitCardY() + 23 * s, 86 * s, 24 * s};
    }

    private boolean orbitGroupsShown() {
        return orbitViewCategory() >= 0 && !friendsOnly && !activeOnly && !searchActive()
                && categoryAtRail(railIndex) == Category.COMBAT;
    }

    /** Weapon picture button {@code i}; 0 is the "everything" grid, then one per CombatGroup. */
    private float[] orbitGroupRect(int i) {
        float s = orbitScale();
        int count = CombatGroup.values().length + 1;
        float gap = 8 * s, w = (orbitContentW() - gap * (count - 1)) / count;
        return new float[]{orbitContentX() + i * (w + gap), orbitCardY() + 114 * s, w, 48 * s};
    }

    private int orbitGroupAt(float mx, float my) {
        if (!orbitGroupsShown()) return -1;
        for (int i = 0; i <= CombatGroup.values().length; i++) {
            float[] g = orbitGroupRect(i);
            if (inside(mx, my, g[0], g[1], g[2], g[3])) return i;
        }
        return -1;
    }

    /** Ring geometry shared with planet.fsh: how far the ring opens toward the viewer, and its roll. */
    private static final float RING_OPEN = 0.46f;
    private static final float RING_ROLL = -14;
    private static final float RING_LABEL_RADIUS = 2.14f;
    private static final int[][] ORBIT_MOON_COLORS = {
            {0xFFDCD6FF, 0xFF2E2A5C}, {0xFFCFF3FF, 0xFF123A4A}, {0xFFFFE1CC, 0xFF4A2A30}};

    /** Point of the label orbit at {@code angle}; 0 faces the viewer. */
    private float[] orbitProject(double angle) {
        return orbitProject(angle, orbitR() * RING_LABEL_RADIUS);
    }

    private float[] orbitProject(double angle, float radius) {
        float x = radius * (float) Math.sin(angle), y = radius * RING_OPEN * (float) Math.cos(angle);
        double roll = Math.toRadians(RING_ROLL);
        float c = (float) Math.cos(roll), n = (float) Math.sin(roll);
        return new float[]{orbitCx() + x * c - y * n, orbitCy() + x * n + y * c};
    }

    private double orbitAngle(int index) { return evenAngle(orbitSpin + index * Math.PI * 2 / ORBIT_NAMES.length); }

    /** Share of the flattened ring's length that lies before each of these equal steps of angle. */
    private static final float[] RING_LENGTH = ringLength();

    private static float[] ringLength() {
        float[] length = new float[361];
        for (int i = 1; i < length.length; i++) {
            double from = Math.toRadians(i - 1), to = Math.toRadians(i);
            length[i] = length[i - 1] + (float) Math.hypot(Math.sin(to) - Math.sin(from), RING_OPEN * (Math.cos(to) - Math.cos(from)));
        }
        for (int i = 0; i < length.length; i++) length[i] /= length[360];
        return length;
    }

    /** Spreads the categories evenly along the ring; equal angles would crowd them at its two ends. */
    private static double evenAngle(double angle) {
        double turns = Math.floor(angle / (Math.PI * 2));
        float share = (float) (angle / (Math.PI * 2) - turns);
        int low = 0, high = 360;
        while (high - low > 1) {
            int middle = (low + high) / 2;
            if (RING_LENGTH[middle] <= share) low = middle;
            else high = middle;
        }
        float span = RING_LENGTH[high] - RING_LENGTH[low];
        return turns * Math.PI * 2 + Math.toRadians(low + (span <= 0 ? 0 : (share - RING_LENGTH[low]) / span));
    }

    /** How near a category is to the viewer: 0 behind the planet, 1 in front. */
    private float orbitNear(int index) { return ((float) Math.cos(orbitAngle(index)) + 1) / 2; }

    private float orbitMoonRadius(int index) {
        float lift = Math.max(orbitHover[index], index == orbitChosen() ? .7f : 0);
        return orbitR() * (.150f + .050f * orbitNear(index)) * (1 + .12f * lift - .20f * (float) Math.sin(orbitPop[index] * Math.PI * 1.5) * orbitPop[index]);
    }

    private float orbitLabelSize(int index) { return orbitR() * (.092f + .022f * orbitNear(index)); }

    private int orbitChosen() { return orbitCategory >= 0 ? orbitCategory : orbitSelected; }

    /** Name plate under a category's moon: x, y, width, height. */
    private float[] orbitPlate(int index) {
        float size = orbitLabelSize(index), radius = orbitMoonRadius(index);
        float[] p = orbitProject(orbitAngle(index));
        float w = measureText.withFont(TextRenderer.Font.INTER_SEMIBOLD).measure(ORBIT_NAMES[index], size).width() + size * 1.5f;
        return new float[]{p[0] - w / 2, p[1] + radius + size * .34f, w, size * 1.75f};
    }

    /** Category moon or its name plate under the cursor, or -1. The nearest one to the viewer wins. */
    private int orbitTileAt(float mx, float my) {
        int best = -1;
        float front = -1;
        for (int i = 0; i < ORBIT_NAMES.length; i++) {
            float[] p = orbitProject(orbitAngle(i)), plate = orbitPlate(i);
            boolean over = Math.hypot(mx - p[0], my - p[1]) <= orbitMoonRadius(i) * 1.12f
                    || inside(mx, my, plate[0], plate[1] - orbitLabelSize(i) * .4f, plate[2], plate[3] + orbitLabelSize(i) * .4f);
            if (over && orbitNear(i) > front) {
                front = orbitNear(i);
                best = i;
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

    private float spring(SpringAnimation spring, float now, float target, float speed) {
        if (owner.reduceMotion()) return target;
        // Somebody else may have set the value in the meantime.
        if (spring.value() != now) spring.reset(now);
        return spring.update(target, speed, 1, deltaTime);
    }

    /** 0..1 for a switch; it runs slightly past its end and settles. */
    private float switchAnim(Object key, boolean on) {
        SpringAnimation spring = switches.computeIfAbsent(key, k -> new SpringAnimation(on ? 1 : 0));
        if (owner.reduceMotion()) spring.reset(on ? 1 : 0);
        return spring.update(on ? 1 : 0, 24, .72f, deltaTime);
    }

    /** 0..1 while the menu closes. */
    private float orbitExit() { return closing && !owner.reduceMotion() ? 1 - opacity : 0; }

    private static float easeOutCubic(float t) {
        float u = 1 - Math.clamp(t, 0, 1);
        return 1 - u * u * u;
    }

    /** Small keycap + caption used for footer hints; returns the drawn width. */
    private float keyHint(Renderer2D r, String key, String caption, float x, float cy, float s) {
        TextRenderer label = semibold(r);
        float keySize = 8.5f * s, capSize = 9.5f * s;
        float keyW = label.measure(key, keySize).width() + 10 * s, keyH = 16 * s;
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

    private void orbitText(Renderer2D r, String text, float x, float y, float size, int color) {
        drawLabel(r.text, text, x-r.text.measure(text,size).width()/2, y, size, color);
    }
    private void drawOrbit(Renderer2D r, GuiGraphicsExtractor graphics, float mx, float my) {
        if (mx != orbitLastMx || my != orbitLastMy) {
            orbitCursor = -1;
            hoverSound(mx, my);
        }
        orbitLastMx = mx;
        orbitLastMy = my;
        float cx=orbitCx(), cy=orbitCy(), size=orbitSize();
        if (!owner.reduceMotion()) orbitTime += Math.min(deltaTime,.05f);
        orbitIntro += Math.min(deltaTime, .05f);
        rippleTime += Math.min(deltaTime, .05f);
        boolean sphereOpen = orbitCategory >= 0;
        boolean sphereVisible = orbitViewCategory() >= 0;
        float sphereTarget = sphereOpen ? 1 : 0;
        orbitSphereFade = spring(openSpring, orbitSphereFade, sphereTarget, sphereOpen ? 17 : 21);
        if (sphereOpen) {
            orbitSphereGrow = owner.reduceMotion() ? 1
                    : FrameClock.approach(orbitSphereGrow, 1, 16, deltaTime);
        }
        // The central ringed planet stays visible in every view: the category card sits
        // beside the carousel instead of covering it, so there is always one Saturn ring.
        float wideTarget = orbitPageView() ? 1 : 0;
        orbitWide = orbitSphereFade < .05f ? wideTarget : spring(wideSpring, orbitWide, wideTarget, 18);
        if (Math.abs(orbitWide - wideTarget) < .002f) orbitWide = wideTarget;
        float ringTarget = 1;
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
        drawOrbitThemes(r, mx, my);
        if (sphereVisible) {
            try (var sphereFade = r.pushOpacity(orbitSphereFade)) {
                drawOrbitCard(r, graphics, mx, my);
            }
        }
        if (orbitClosing && orbitSphereFade <= 0.02f) {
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

    private final int[] orbitRunning = new int[ORBIT_NAMES.length];

    /** Counts the modules that are on, per category with a module list. */
    private void countRunning() {
        java.util.Arrays.fill(orbitRunning, 0);
        for (Module module : manager.modules()) {
            if (!module.isEnabled()) continue;
            Category category = module.category();
            if (category == Category.CLIENT || category == Category.BOTS && module instanceof dev.saturnclient.systems.bots.BotStatusModule) continue;
            for (int i = 0; i < orbitRunning.length; i++) {
                if (categoryAtRail(ORBIT_RAIL[i]) == category) orbitRunning[i]++;
            }
        }
    }

    private void drawOrbit3d(Renderer2D r, float mx, float my, float cx, float cy, float size) {
        countRunning();
        int accent = owner.accentColor() | 0xFF000000;
        int hot = overPanels(mx, my) ? -1 : orbitTileAt(mx, my);
        // The categories always circle the planet counter-clockwise. They slow down under the cursor, so they are
        // easy to click, and get a push when one is opened.
        if (owner.reduceMotion()) {
            orbitSpin = orbitSpinBase = (float) (-orbitSelected * Math.PI * 2 / ORBIT_NAMES.length);
        } else {
            orbitSpinSpeed = FrameClock.approach(orbitSpinSpeed, hot >= 0 ? .15f : 1, 5, deltaTime);
            orbitKick = FrameClock.approach(orbitKick, 0, 3, deltaTime);
            orbitSpinBase += (ORBIT_TURN * orbitSpinSpeed + orbitKick) * Math.min(deltaTime, .1f);
            orbitSpin = orbitSpinBase
                    - 2.6f * (1 - easeOutCubic(Math.min(1, orbitIntro / 1.1f))) + 1.1f * orbitExit() * orbitExit();
        }

        for (int i = 0; i < 9; i++) {
            float x = (float) ((width * (.071 + i * .137) + orbitTime * (2 + i % 3) * 3) % (width + 60)) - 30;
            float y = height * (.10f + (i * 37 % 79) / 100f) + (float) Math.sin(orbitTime * .45 + i) * size * .13f;
            int layer = i % 3;
            int[] colors = ORBIT_MOON_COLORS[layer];
            try (var depthFade = r.pushOpacity(0.45f + layer * 0.15f)) {
                SceneShaders.sphere(r, x, y, size * (.04f + layer * .03f), i * 40, colors[0], colors[1], accent, orbitTime + i * 13);
            }
        }

        float radius = orbitR();
        drawShockwave(r, cx, cy, radius, accent);
        drawRingDust(r, radius, accent, false);
        drawComet(r, cx, cy, radius, accent, false);
        r.sdf.shadow(cx - radius, cy - radius, radius * 2, radius * 2, radius, radius * .22f, ObservatoryPalette.alpha(accent, .22f));
        SceneShaders.openPlanet(r, cx, cy, radius, RING_ROLL, 0xFFF4F0FF, 0xFF3A3358,
                ObservatoryPalette.mix(accent, 0xFFFFFFFF, .3f), orbitTime);
        for (int i = 0; i < ORBIT_NAMES.length; i++) {
            orbitHover[i] = owner.reduceMotion() ? (hot == i ? 1 : 0)
                    : FrameClock.approach(orbitHover[i], hot == i ? 1 : 0, 14, deltaTime);
            orbitPop[i] = owner.reduceMotion() ? 0 : Math.max(0, orbitPop[i] - Math.min(deltaTime, .05f) / .38f);
        }
        drawRingDust(r, radius, accent, true);
        // Back to front, so that nearer moons cover the ones behind them.
        for (int i : orbitOrder()) drawOrbitLabel(r, i, accent);
        drawComet(r, cx, cy, radius, accent, true);
        drawRipple(r, accent);
    }

    /** Rings and sparks thrown out when the planet arrives. */
    private void drawShockwave(Renderer2D r, float cx, float cy, float radius, int accent) {
        float age = orbitIntro - INTRO_LAND;
        if (owner.reduceMotion() || age <= 0 || age > 1.3f) return;
        int light = ObservatoryPalette.mix(accent, 0xFFFFFFFF, .45f);
        for (int i = 0; i < 2; i++) {
            float t = (age - i * .14f) / 1.05f;
            if (t <= 0 || t >= 1) continue;
            float reach = radius * (1 + 2.8f * easeOutCubic(t)), fade = (1 - t) * (1 - t);
            r.sdf.border(cx - reach, cy - reach, reach * 2, reach * 2, reach, radius * .035f * (1 - t) + .5f,
                    ObservatoryPalette.alpha(light, (i == 0 ? .75f : .40f) * fade));
        }
        for (int i = 0; i < 28; i++) {
            float seed = (i * 73 % 101) / 101f, t = Math.min(1, age / (.7f + .6f * seed));
            if (t >= 1) continue;
            double angle = i * Math.PI * 2 / 28 + seed * .5;
            float far = radius * (1.05f + (1.2f + 1.6f * seed) * easeOutCubic(t)), near = far - radius * .30f * (1 - t);
            float dx = (float) Math.cos(angle), dy = (float) Math.sin(angle);
            r.sdf.roundLine(cx + dx * near, cy + dy * near, cx + dx * far, cy + dy * far, Math.max(.6f, radius * .012f),
                    ObservatoryPalette.alpha(i % 3 == 0 ? 0xFFFFFFFF : light, .8f * (1 - t)));
        }
    }

    /** Glittering grains that travel along the ring, the near half in front of the planet. */
    private void drawRingDust(Renderer2D r, float radius, int accent, boolean front) {
        if (owner.reduceMotion()) return;
        float shown = Math.clamp((orbitIntro - .5f) / .8f, 0, 1);
        if (shown <= 0) return;
        int light = ObservatoryPalette.mix(accent, 0xFFFFFFFF, .7f);
        for (int i = 0; i < 44; i++) {
            float a = StarArt.hash(i * 5 + 3), b = StarArt.hash(i * 11 + 8), out = 1.42f + .86f * a;
            // Closer grains go round faster, as they do in a real ring.
            double angle = b * Math.PI * 2 + orbitTime * .34 / Math.pow(out / 1.4, 1.5) + orbitSpin * .6;
            if (Math.cos(angle) >= 0 != front) continue;
            float[] p = orbitProject(angle, radius * out);
            float twinkle = .5f + .5f * (float) Math.sin(orbitTime * (1.6 + 2.2 * a) + i * 1.9);
            float dot = radius * (.006f + .010f * b) * (.7f + .5f * twinkle);
            if (twinkle > .8f && i % 4 == 0) r.sdf.shadow(p[0] - dot, p[1] - dot, dot * 2, dot * 2, dot, dot * 5, ObservatoryPalette.alpha(light, .8f * shown));
            r.sdf.circle(p[0], p[1], dot, ObservatoryPalette.alpha(i % 3 == 0 ? 0xFFFFFFFF : light, (.25f + .75f * twinkle) * shown));
        }
    }

    /** A comet on a steep path round the planet; its far half is drawn before the planet, its near half after. */
    private void drawComet(Renderer2D r, float cx, float cy, float radius, int accent, boolean front) {
        if (owner.reduceMotion()) return;
        float shown = Math.clamp((orbitIntro - .8f) / .6f, 0, 1);
        if (shown <= 0) return;
        int light = ObservatoryPalette.mix(accent, 0xFFFFFFFF, .55f);
        double head = orbitTime * .75, roll = Math.toRadians(-52);
        float c = (float) Math.cos(roll), n = (float) Math.sin(roll), reach = radius * 1.42f;
        float px = 0, py = 0;
        int steps = 34;
        for (int i = steps; i >= 0; i--) {
            double angle = head - i * .036;
            float ex = reach * (float) Math.cos(angle), ey = reach * .30f * (float) Math.sin(angle);
            float x = cx + ex * c - ey * n, y = cy + ex * n + ey * c;
            float k = 1 - i / (float) steps;
            if (i < steps && Math.sin(angle) >= 0 == front) {
                // Each piece stops a little short: overlapping see-through ends would show as beads.
                float thick = Math.max(.5f, radius * .032f * k), dx = x - px, dy = y - py;
                float cut = Math.min(.45f, thick * .40f / Math.max(.01f, (float) Math.hypot(dx, dy)));
                r.sdf.roundLine(px + dx * cut, py + dy * cut, x - dx * cut, y - dy * cut, thick, ObservatoryPalette.alpha(light, .85f * k * k * shown));
            }
            px = x;
            py = y;
        }
        if (Math.sin(head) >= 0 == front) {
            float dot = radius * .030f;
            r.sdf.shadow(px - dot, py - dot, dot * 2, dot * 2, dot, radius * .11f, ObservatoryPalette.alpha(light, .9f * shown));
            r.sdf.circle(px, py, dot, ObservatoryPalette.alpha(0xFFFFFFFF, shown));
        }
    }

    /** Rings of the new theme's colours running out from the dot that was clicked. */
    private void drawRipple(Renderer2D r, int accent) {
        if (owner.reduceMotion() || rippleTime > 1.1f) return;
        float full = (float) Math.hypot(width, height);
        for (int i = 0; i < 3; i++) {
            float t = (rippleTime - i * .09f) / .9f;
            if (t <= 0 || t >= 1) continue;
            float reach = full * easeOutCubic(t), fade = (1 - t) * (1 - t);
            r.sdf.border(rippleX - reach, rippleY - reach, reach * 2, reach * 2, reach, (26 - i * 8) * orbitScale() * (1 - t) + 1,
                    ObservatoryPalette.alpha(i == 1 ? owner.theme().secondary : i == 2 ? 0xFFFFFFFF : accent, .55f * fade));
        }
    }

    /** True when the cursor is over the list or the settings panel. */
    private boolean overPanels(float mx, float my) {
        return orbitSidePanel() && mx >= orbitCardX() && my >= orbitCardY() && my < orbitCardY() + orbitCardH();
    }

    private Integer[] orbitOrder() {
        Integer[] order = new Integer[ORBIT_NAMES.length];
        for (int i = 0; i < order.length; i++) order[i] = i;
        java.util.Arrays.sort(order, java.util.Comparator.comparingDouble(this::orbitNear));
        return order;
    }

    private static net.minecraft.resources.Identifier orbitIcon(int index) {
        int category = RAIL_CATEGORY[ORBIT_RAIL[index]];
        return category < 0 ? SaturnClient.id("icons/clickgui/friend.png") : CATEGORIES[category].icon();
    }

    /** A category as a moon on the ring: a lit disc with its icon and an upright name plate under it. */
    private void drawOrbitLabel(Renderer2D r, int i, int accent) {
        boolean active = i == orbitChosen();
        float hover = orbitHover[i], near = orbitNear(i), radius = orbitMoonRadius(i), size = orbitLabelSize(i);
        float lit = active ? 1 : hover;
        float[] p = orbitProject(orbitAngle(i));
        float x = p[0] - radius, y = p[1] - radius, d = radius * 2, line = Math.max(.7f, radius * .045f);

        r.sdf.shadow(x, y + radius * .16f, d, d, radius, radius * .42f, 0x8C000000);
        if (lit > .01f) r.sdf.shadow(x, y, d, d, radius, radius * .62f, ObservatoryPalette.alpha(accent, (active ? .85f : .60f) * lit));
        // Lit from the upper left, like the planet.
        int light = ObservatoryPalette.mix(ObservatoryPalette.mix(0xFF2C2D3C, 0xFF3C3E52, near), ObservatoryPalette.mix(accent, 0xFFFFFFFF, .22f), active ? 1 : hover * .75f);
        int dark = ObservatoryPalette.mix(0xFF0D0D15, ObservatoryPalette.shade(accent, .52f), active ? 1 : hover * .75f);
        r.sdf.gradientRoundedRect(x, y, d, d, radius, light, ObservatoryPalette.mix(light, dark, .6f), dark, ObservatoryPalette.mix(light, dark, .45f));
        int edge = ObservatoryPalette.mix(ObservatoryPalette.mix(accent, 0xFFFFFFFF, .35f), 0xFFFFFFFF, lit);
        r.sdf.gradientBorder(x, y, d, d, radius, line, ObservatoryPalette.alpha(edge, .95f), ObservatoryPalette.alpha(edge, .40f),
                ObservatoryPalette.alpha(edge, .22f), ObservatoryPalette.alpha(edge, .55f));
        if (lit > .01f) {
            // A thin ring of its own marks the open or hovered category.
            float halo = radius * (1.10f + .10f * lit);
            r.sdf.border(p[0] - halo, p[1] - halo, halo * 2, halo * 2, halo, line, ObservatoryPalette.alpha(edge, .85f * lit));
        }
        float icon = radius * 1.02f;
        if (categoryAtRail(ORBIT_RAIL[i]) == Category.BOTS && BotUnlock.next() != null) {
            StarArt.padlock(r, p[0] + radius * .78f, p[1] - radius * .70f, radius * .74f, 0, StarArt.GOLD, 1);
        }
        r.textures.icon(orbitIcon(i), p[0] - icon / 2, p[1] - icon / 2, icon, ObservatoryPalette.mix(0xFFD9DBE8, 0xFFFFFFFF, Math.max(near, lit)));

        int running = orbitRunning[i];
        if (running > 0) {
            // How many modules of this category are switched on.
            TextRenderer small = semibold(r);
            String count = Integer.toString(running);
            float text = radius * .42f, h = radius * .62f, w = Math.max(h, small.measure(count, text).width() + h * .55f);
            float bx = p[0] + radius * .74f - w / 2, by = p[1] - radius * .78f - h / 2;
            r.sdf.roundedRect(bx - line, by - line, w + line * 2, h + line * 2, h / 2 + line, 0xFF0B0B12);
            r.sdf.roundedRect(bx, by, w, h, h / 2, ObservatoryPalette.mix(accent, 0xFFFFFFFF, .12f));
            drawLabel(small, count, bx + (w - small.measure(count, text).width()) / 2, by + h / 2, text, HudStyle.on(accent));
        }

        float[] plate = orbitPlate(i);
        r.sdf.roundedRect(plate[0], plate[1], plate[2], plate[3], plate[3] / 2, ObservatoryPalette.mix(0xC70B0B12, ObservatoryPalette.alpha(ObservatoryPalette.shade(accent, .50f), .92f), lit));
        TextRenderer font = semibold(r);
        String name = ORBIT_NAMES[i];
        drawLabel(font, name, plate[0] + (plate[2] - font.measure(name, size).width()) / 2, plate[1] + plate[3] / 2, size, 0xFFFFFFFF);
    }

    private ModeSetting themeSetting() {
        for (Setting<?> setting : owner.settings()) {
            if (setting instanceof ModeSetting mode && mode.name().equals("Theme")) return mode;
        }
        return null;
    }

    private static final int THEME_COLUMNS = 16;

    private float[] orbitThemeDot(int i) {
        float s = orbitScale(), gap = 21 * s;
        int presets = Theme.presets();
        if (i < presets) return new float[]{orbitCx() + (i % THEME_COLUMNS - (THEME_COLUMNS - 1) / 2f) * gap, themesTop() + i / THEME_COLUMNS * gap};
        // The last row has the own themes and a plus that makes a new one.
        return new float[]{orbitCx() + (i - presets - ownDots() / 2f) * gap, themesTop() + (presets + THEME_COLUMNS - 1) / THEME_COLUMNS * gap};
    }

    private float themesTop() {
        return height * .832f;
    }

    private static int ownDots() {
        return Math.min(THEME_COLUMNS - 1, UserThemes.all().size());
    }

    /** All presets, the own themes and the plus. */
    private static int themeDots() {
        return Theme.presets() + ownDots() + 1;
    }

    private int orbitThemeAt(float mx, float my) {
        float reach = 10 * orbitScale();
        for (int i = 0; i < themeDots(); i++) {
            float[] p = orbitThemeDot(i);
            if (Math.hypot(mx - p[0], my - p[1]) < reach) return i;
        }
        return -1;
    }

    /** One colour dot per theme; click to switch. */
    private void drawOrbitThemes(Renderer2D r, float mx, float my) {
        float s = orbitScale();
        Theme[] themes = Theme.values();
        int presets = Theme.presets(), dots = themeDots();
        int hot = overPanels(mx, my) ? -1 : orbitThemeAt(mx, my);
        // Keeps the dots and their caption readable on top of a picture or a bright world.
        float[] first = orbitThemeDot(0), last = orbitThemeDot(dots - 1);
        float plateW = (THEME_COLUMNS - 1) * 21 * s + 40 * s, plateY = first[1] - 34 * s;
        r.sdf.roundedRect(orbitCx() - plateW / 2, plateY, plateW, last[1] + 18 * s - plateY, 14 * s, 0x7A08080E);
        r.sdf.border(orbitCx() - plateW / 2, plateY, plateW, last[1] + 18 * s - plateY, 14 * s, s, 0x40FFFFFF);
        String caption = hot < 0 ? "Theme" : hot < presets ? themes[hot].title : hot < dots - 1 ? UserThemes.all().get(hot - presets).title : "Make your own theme";
        orbitText(r, caption, orbitCx(), themesTop() - 20 * s, 11 * s, hot >= 0 ? 0xFFFFFFFF : 0xFFC4C6D4);
        float dock = uiAnim("theme-dock", hot >= 0 ? 1 : 0, 14);
        for (int i = 0; i < dots; i++) {
            float[] p = orbitThemeDot(i);
            UserTheme own = i >= presets && i < dots - 1 ? UserThemes.all().get(i - presets) : null;
            boolean plus = i == dots - 1, active = !plus && (own != null ? UserThemes.inUse(own) : themes[i] == owner.theme());
            // The dots near the mouse swell, the nearest one most.
            float far = Math.min(1, (float) Math.hypot(mx - p[0], my - p[1]) / (52 * s));
            float radius = (6 + 3 * dock * (1 - far) * (1 - far) * (1 + far)) * s;
            if (active) r.sdf.circle(p[0], p[1], radius + 3 * s, 0xFFFFFFFF);
            if (active) r.sdf.circle(p[0], p[1], radius + 1.6f * s, 0xFF15151C);
            if (plus) {
                int ink = hot == i ? 0xFFFFFFFF : 0xFFC4C6D4;
                r.sdf.border(p[0] - radius, p[1] - radius, radius * 2, radius * 2, radius, 1.1f * s, ink);
                r.sdf.roundLine(p[0] - radius * .45f, p[1], p[0] + radius * .45f, p[1], 1.3f * s, ink);
                r.sdf.roundLine(p[0], p[1] - radius * .45f, p[0], p[1] + radius * .45f, 1.3f * s, ink);
                continue;
            }
            int from = own != null ? own.primary : themes[i].primary, to = own != null ? own.secondary : themes[i].secondary;
            r.sdf.gradientRoundedRect(p[0] - radius, p[1] - radius, radius * 2, radius * 2, radius, from, from, to, to);
        }
    }

    private int navAt;

    /** Index of the header button (HUD, SETTINGS, MENU) under the cursor, or -1. */
    private int orbitNavAt(float mx, float my) {
        float[] pill = orbitNavRect();
        if (!inside(mx, my, pill[0], pill[1], pill[2], pill[3])) return -1;
        return Math.clamp((int) ((mx - pill[0]) / pill[2] * 3), 0, 2);
    }

    /** Lines up with the right edge of the panels below it. */
    private float[] orbitNavRect() {
        float s = orbitScale(), w = Math.min(width * .24f, 372 * s), h = 32 * s;
        return new float[]{width - 28 * s - w, orbitCardY() - 14 * s - h, w, h};
    }

    /** The header button that belongs to what is open now, or -1. */
    private int orbitNavOpen() {
        return orbitCategory < 0 ? -1 : categoryAtRail(railIndex) == Category.CLIENT ? 1 : 2;
    }

    private void clickOrbitNav(int item) {
        endInput();
        if (item == 0) owner.openHudEditor();
        else if (item == 1) enterOrbitCategory(4);
        else enterOrbitCategory(orbitSelected);
    }

    private void drawOrbitHeader(Renderer2D r, float mx, float my, float size) {
        float s = orbitScale();
        int accent = owner.accentColor() | 0xFF000000;
        dev.saturnclient.renderer.SceneShaders.planet(r, width * .135f, height * .135f, size * .13f, -14,
                0xFFEDE8FF, 0xFF2B2660, dev.saturnclient.renderer.ObservatoryPalette.mix(accent, 0xFFFFFFFF, .3f), orbitTime);
        TextRenderer brand = semibold(r);
        drawLabel(brand, "Saturn", width * .16f, height * .125f, size * .19f, 0xFFFFFFFF);
        drawLabel(r.text, "CLIENT", width * .16f, height * .15f, size * .1f, 0xFFE4E4EC);

        // Navigation pill: HUD / SETTINGS / MENU (same click zones as before).
        float[] pill = orbitNavRect();
        float pillX = pill[0], pillY = pill[1], pillW = pill[2], pillH = pill[3];
        orbitCapsule(r, pillX, pillY, pillW, pillH, 0);
        String[] items = {"HUD", "SETTINGS", "MENU"};
        float[] edges = {pillX, pillX + pillW / 3, pillX + pillW * 2 / 3, pillX + pillW};
        int over = orbitNavAt(mx, my), lit = over >= 0 ? over : orbitNavOpen();
        float navOn = uiAnim("nav-on", lit < 0 ? 0 : over >= 0 ? 1 : .6f, 14);
        if (lit >= 0) navAt = lit;
        // One light that glides between the three buttons.
        if (navOn < .05f) uiAnims.remove("nav-x");
        float navX = uiAnim("nav-x", navAt, 20);
        if (navOn > .01f) {
            int k = Math.clamp((int) navX, 0, 1);
            float from = edges[k] + (edges[k + 1] - edges[k]) * (navX - k), to = edges[k + 1] + (edges[k + 2] - edges[k + 1]) * (navX - k);
            r.sdf.roundedRect(from + 3 * s, pillY + 3 * s, to - from - 6 * s, pillH - 6 * s,
                    (pillH - 6 * s) / 2, ObservatoryPalette.alpha(ObservatoryPalette.shade(accent, .62f), navOn));
        }
        for (int k = 0; k < 3; k++) {
            boolean hot = over == k;
            float labelSize = size * .11f;
            float labelW = brand.measure(items[k], labelSize).width();
            drawLabel(brand, items[k], (edges[k] + edges[k + 1]) / 2 - labelW / 2, pillY + pillH / 2, labelSize,
                    hot ? 0xFFFFFFFF : 0xE6FFFFFF);
        }
    }

    /** Dark capsule with a hairline edge, in the style of the category moons. */
    private void orbitCapsule(Renderer2D r, float x, float y, float w, float h, float lit) {
        int accent = owner.accentColor() | 0xFF000000;
        if (lit > 0) r.sdf.shadow(x, y, w, h, h / 2, 8 * orbitScale(), ObservatoryPalette.alpha(accent, .6f * lit));
        r.sdf.roundedRect(x, y, w, h, h / 2, ObservatoryPalette.mix(0xC70B0B12, ObservatoryPalette.alpha(ObservatoryPalette.shade(accent, .50f), .92f), lit));
        r.sdf.border(x, y, w, h, h / 2, .8f * orbitScale(), ObservatoryPalette.alpha(ObservatoryPalette.mix(accent, 0xFFFFFFFF, .35f + .4f * lit), .70f));
    }

    private void drawOrbitSearchHint(Renderer2D r, float mx, float my, float size) {
        float s = orbitScale();
        TextRenderer label = semibold(r);
        float keySize = size * .095f, textSize = size * .11f;
        String key = "CTRL + F", text = "SEARCH";
        float keyW = label.measure(key, keySize).width() + 14 * s;
        float textW = label.measure(text, textSize).width();
        float pillH = 30 * s, pillW = keyW + textW + 34 * s;
        float pillX = width / 2f - pillW / 2, pillY = height * .945f - pillH / 2;
        boolean hot = inside(mx, my, pillX, pillY, pillW, pillH);
        orbitCapsule(r, pillX, pillY, pillW, pillH, uiAnim("search-hint", hot ? 1 : 0, 16));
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
                : orbitRowCount() * (ORBIT_CELL_H + ORBIT_CELL_GAP) * s + 8 * s;
        return Math.max(0, content - orbitBodyH());
    }

    private boolean orbitConfigView() {
        Category cat = categoryAtRail(railIndex);
        return orbitViewCategory() >= 0 && cat == Category.CONFIG && !friendsOnly;
    }

    private boolean orbitKeybindsView() {
        return orbitViewCategory() >= 0 && categoryAtRail(railIndex) == Category.KEYBINDS && !friendsOnly && !activeOnly && !searchActive();
    }

    /** Pages that fill a wide card instead of listing modules. */
    private boolean orbitPageView() {
        return orbitConfigView() || orbitKeybindsView() || orbitBotsView() || orbitStatsView() || orbitThemesView();
    }

    private boolean orbitThemesView() {
        return orbitViewCategory() >= 0 && categoryAtRail(railIndex) == Category.THEMES && !friendsOnly && !activeOnly && !searchActive();
    }

    private boolean orbitStatsView() {
        return orbitViewCategory() >= 0 && categoryAtRail(railIndex) == Category.STATS && !friendsOnly && !activeOnly && !searchActive();
    }

    private boolean orbitBotsView() {
        return orbitViewCategory() >= 0 && categoryAtRail(railIndex) == Category.BOTS && !friendsOnly && !activeOnly && !searchActive();
    }

    private float orbitPanelX() { return width - (28 + ORBIT_DETAIL_W) * orbitScale(); }

    private float orbitPanelY() { return orbitCardY(); }

    /** Scale of the settings panel's own coordinates on screen. */
    private float orbitDetailScale() { return ORBIT_DETAIL_W * orbitScale() / DETAIL_W; }

    /** Smoked glass with a bright bevelled edge, shared by the list and the settings panel. */
    private void orbitGlass(Renderer2D r, float x, float y, float w, float h, float radius, float line) {
        r.sdf.shadow(x, y + 8 * line, w, h, radius, 18 * line, 0x66000000);
        // The glass does not follow the opacity by itself: it would stand there in full until the panel is gone.
        r.blur.liquidGlass(r, x, y, w, h, radius, ObservatoryPalette.alpha(0xFF0B0B12, r.opacity()), 0, .86f, .5f);
        int accent = owner.accentColor() | 0xFF000000;
        r.sdf.gradientRoundedRect(x, y, w, h, radius, ObservatoryPalette.alpha(ObservatoryPalette.mix(accent, 0xFFFFFFFF, .35f), .15f), 0x04FFFFFF,
                0x06FFFFFF, ObservatoryPalette.alpha(accent, .06f));
        r.sdf.gradientBorder(x, y, w, h, radius, 1.5f * line, 0xA6FFFFFF, 0x59FFFFFF, 0x33FFFFFF, 0x4DFFFFFF);
    }

    /** Raised row or button on the glass; {@code lit} 0..1 fills it with the accent. */
    private void orbitBevel(Renderer2D r, float x, float y, float w, float h, float radius, float line, float hover, float lit) {
        int accent = owner.accentColor() | 0xFF000000;
        r.sdf.gradientRoundedRect(x, y, w, h, radius, ObservatoryPalette.mix(0x26FFFFFF, 0x42FFFFFF, hover),
                0x2E000000, 0x40000000, ObservatoryPalette.mix(0x14FFFFFF, 0x2BFFFFFF, hover));
        if (lit > .01f) {
            r.sdf.gradientRoundedRect(x, y, w, h, radius, ObservatoryPalette.alpha(accent, .50f * lit),
                    ObservatoryPalette.alpha(accent, .34f * lit), ObservatoryPalette.alpha(accent, .16f * lit), ObservatoryPalette.alpha(accent, .24f * lit));
        }
        r.sdf.gradientBorder(x, y, w, h, radius, 1.1f * line, ObservatoryPalette.mix(0x4DFFFFFF, 0xCCFFFFFF, Math.max(hover, lit * .6f)),
                ObservatoryPalette.mix(0x38FFFFFF, 0xB3FFFFFF, hover), ObservatoryPalette.mix(0x1FFFFFFF, 0x52FFFFFF, hover),
                ObservatoryPalette.mix(0x26FFFFFF, 0x59FFFFFF, hover));
    }

    private void drawOrbitCard(Renderer2D r, GuiGraphicsExtractor graphics, float mx, float my) {
        float s = orbitScale();
        boolean motion = !owner.reduceMotion();
        orbitOpenTime += Math.min(deltaTime, .05f);
        if (orbitDetail != null) orbitShownDetail = orbitDetail;
        float detailTarget = orbitDetail != null ? 1 : 0;
        orbitDetailBlend = spring(detailSpring, orbitDetailBlend, detailTarget, 18);
        float step = Math.min(deltaTime, .05f);
        pageTurn = motion ? Math.min(1, pageTurn + step / .32f) : 1;
        traceTime += step;
        detailTime += step;
        if (Math.abs(orbitDetailBlend - detailTarget) < .003f) orbitDetailBlend = detailTarget;
        float x = orbitCardX(), y = orbitCardY(), w = orbitCardW(), h = orbitCardH();
        int accent = owner.accentColor() | 0xFF000000;
        orbitGlass(r, x, y, w, h, 18 * s, s);
        if (motion) {
            // A soft light lies on the glass and follows the mouse.
            lightX = FrameClock.approach(lightX, mx, 14, deltaTime);
            lightY = FrameClock.approach(lightY, my, 14, deltaTime);
            float lit = uiAnim("card-light", overPanels(mx, my) ? 1 : 0, 8);
            if (lit > .01f) {
                try (var clip = r.clips.push(x + 2 * s, y + 2 * s, w - 4 * s, h - 4 * s)) {
                    r.sdf.shadow(lightX - 20 * s, lightY - 20 * s, 40 * s, 40 * s, 20 * s, 120 * s, ObservatoryPalette.alpha(accent, .20f * lit));
                }
            }
            UiFx.trace(r, x, y, w, h, 18 * s, traceTime / .85f, 1.5f * s, accent);
        }
        float turned = easeOutCubic(pageTurn), shift = pageFrom * (1 - turned) * 54 * s;

        // ---- Header: back, title, active filter, previous and next category.
        TextRenderer bold = semibold(r);
        for (int i = 0; i < 3; i++) {
            float[] b = orbitHeaderButton(i);
            float hover = uiAnim("orbit-header-" + i, inside(mx, my, b[0], b[1], b[2], b[3]) ? 1 : 0, 16);
            orbitBevel(r, b[0], b[1], b[2], b[3], 8 * s, s, hover, 0);
            float bx = b[0] + b[2] / 2, by = b[1] + b[3] / 2, tip = (i == 2 ? 2.5f : -2.5f) * s;
            r.sdf.roundLine(bx - tip, by - 5 * s, bx + tip, by, 1.7f * s, 0xFFFFFFFF);
            r.sdf.roundLine(bx + tip, by, bx - tip, by + 5 * s, 1.7f * s, 0xFFFFFFFF);
        }
        float[] chip = orbitActiveChip();
        int total = 0;
        for (Module module : manager.modules()) if (module.isEnabled()) total++;
        float chipHover = uiAnim("orbit-active", inside(mx, my, chip[0], chip[1], chip[2], chip[3]) ? 1 : 0, 16);
        orbitBevel(r, chip[0], chip[1], chip[2], chip[3], chip[3] / 2, s, chipHover, activeOnly ? 1 : 0);
        r.sdf.circle(chip[0] + 13 * s, chip[1] + chip[3] / 2, 3 * s, total > 0 ? ObservatoryPalette.mix(accent, 0xFFFFFFFF, .25f) : 0xFF8A8A8A);
        drawLabel(bold, total + " active", chip[0] + 22 * s, chip[1] + chip[3] / 2, 10 * s, 0xFFFFFFFF);

        int view = orbitViewCategory();
        boolean results = searchActive() && !orbitPageView() && !orbitFriendsView();
        String title = results ? "Search results" : activeOnly ? "Active modules" : view >= 0 ? ORBIT_NAMES[view] : "";
        int hotGroup = orbitGroupAt(mx, my);
        String sub;
        if (orbitConfigView()) sub = "Save, load and share your setups";
        else if (orbitKeybindsView()) sub = keybindsPage.subtitle();
        else if (orbitBotsView()) sub = botsPage.subtitle();
        else if (orbitThemesView()) sub = "Make the menu, the HUD and the sounds your own";
        else if (orbitStatsView()) sub = statsPage.subtitle();
        else if (orbitFriendsView()) {
            int count = orbitFriends().size();
            sub = count + (count == 1 ? " saved friend" : " saved friends");
        } else if (hotGroup >= 0) {
            sub = hotGroup == 0 ? "Show every combat module" : "Show " + CombatGroup.values()[hotGroup - 1].title + " modules";
        } else {
            int count = orbitModules().size();
            sub = count + (count == 1 ? " module" : " modules");
            if (orbitGroupsShown() && combatGroup != null) sub = combatGroup.title + "  \u00b7  " + sub;
        }
        float tx = orbitContentX() + 38 * s, tw = chip[0] - tx - 8 * s;
        tx += shift * .6f;
        try (var page = r.pushOpacity(turned)) {
        // The same heavy capitals on the lists and the wide pages.
        TextRenderer heavy = PageStyle.heavy(r);
        String heading = HudStyle.caps(title);
        float headSize = (orbitPageView() ? 24 : 20) * s;
        while (headSize > 11 * s && heavy.measure(heading, headSize).width() > tw) headSize -= s;
        heavy.draw(heading, tx, heavy.topInBox(y + 16 * s, 24 * s, headSize), headSize, 0xFFFFFFFF);
        drawLabel(r.text, fit(r.text, sub, 11 * s, tw), tx, y + 51 * s, 11 * s, 0xFFC0C2D0);
        }

        if (!orbitPageView()) drawOrbitSearch(r, mx, my, s, accent);
        if (orbitGroupsShown()) drawOrbitGroups(r, hotGroup, s);
        if (orbitCodesShown()) drawOrbitCode(r, mx, my, s, accent);

        if (orbitConfigView()) {
            float bodyY = orbitBodyY(), bodyH = orbitBodyH();
            configPanel.shape(bodyY, bodyH, 9 * s);
            try (var clip = r.clips.push(orbitContentX(), bodyY, orbitContentW(), bodyH); var page = r.pushOpacity(turned)) {
                configPanel.render(r, orbitContentX() + shift, bodyY, orbitContentW(), bodyH, mx, my, 0xFFFFFFFF);
            }
        } else if (orbitKeybindsView()) {
            float bodyY = orbitBodyY(), bodyH = orbitBodyH();
            try (var page = r.pushOpacity(turned)) {
                keybindsPage.render(r, orbitContentX() + shift, bodyY, orbitContentW(), bodyH, mx, my, deltaTime, owner.reduceMotion());
            }
        } else if (orbitBotsView()) {
            float bodyY = orbitBodyY(), bodyH = orbitBodyH();
            try (var page = r.pushOpacity(turned)) {
                botsPage.render(r, orbitContentX() + shift, bodyY, orbitContentW(), bodyH, mx, my, deltaTime, owner.reduceMotion());
            }
        } else if (orbitStatsView()) {
            float bodyY = orbitBodyY(), bodyH = orbitBodyH();
            try (var page = r.pushOpacity(turned)) {
                statsPage.render(r, orbitContentX() + shift, bodyY, orbitContentW(), bodyH, mx, my, deltaTime, owner.reduceMotion());
            }
        } else if (orbitThemesView()) {
            float bodyY = orbitBodyY(), bodyH = orbitBodyH();
            try (var page = r.pushOpacity(turned)) {
                themePage.render(r, orbitContentX() + shift, bodyY, orbitContentW(), bodyH, mx, my, deltaTime, owner.reduceMotion());
            }
        } else if (orbitFriendsView()) {
            try (var page = r.pushOpacity(turned)) {
                drawOrbitFriends(r, mx, my);
            }
        } else {
            drawOrbitList(r, mx, my);
        }
        if (orbitDetailBlend > .005f && selectedModule() != null) drawOrbitDetail(r, graphics, mx, my, orbitDetailBlend);

        // ---- Footer hints.
        float hintY = y + h - 19 * s, hx = orbitContentX(), gap = 11 * s;
        if (orbitThemesView()) {
            keyHint(r, "ESC", "Back", hx, hintY, s);
        } else if (binding != null) {
            hx += keyHint(r, "ANY KEY", "Set bind", hx, hintY, s) + gap;
            keyHint(r, "ESC", "Clear bind", hx, hintY, s);
        } else if (orbitConfigView()) {
            keyHint(r, "ESC", "Back", hx, hintY, s);
        } else if (orbitKeybindsView()) {
            hx += keyHint(r, "LMB", "Show a key", hx, hintY, s) + gap;
            hx += keyHint(r, "SCROLL", "Browse", hx, hintY, s) + gap;
            keyHint(r, "ESC", "Back", hx, hintY, s);
        } else if (orbitBotsView()) {
            hx += keyHint(r, "ARROWS", "Next bot", hx, hintY, s) + gap;
            hx += keyHint(r, "ENTER", "Switch on or off", hx, hintY, s) + gap;
            hx += keyHint(r, "TAB", "Settings", hx, hintY, s) + gap;
            keyHint(r, "ESC", "Back", hx, hintY, s);
        } else if (orbitStatsView()) {
            hx += keyHint(r, "LMB", "Pick a gamemode", hx, hintY, s) + gap;
            hx += keyHint(r, "SCROLL", "Browse", hx, hintY, s) + gap;
            keyHint(r, "ESC", "Back", hx, hintY, s);
        } else if (orbitFriendsView()) {
            hx += keyHint(r, "ESC", "Back", hx, hintY, s) + gap;
            keyHint(r, "MMB", "Add a player in game", hx, hintY, s);
        } else if (orbitCursor >= 0) {
            hx += keyHint(r, "ARROWS", "Move", hx, hintY, s) + gap;
            hx += keyHint(r, "ENTER", "Toggle", hx, hintY, s) + gap;
            keyHint(r, "TAB", "Settings", hx, hintY, s);
        } else {
            hx += keyHint(r, "LMB", "Toggle", hx, hintY, s) + gap;
            hx += keyHint(r, "RMB", "Settings", hx, hintY, s) + gap;
            hx += keyHint(r, "MMB", "Bind", hx, hintY, s) + gap;
            keyHint(r, "ESC", orbitDetail == null && searchActive() ? "Clear" : "Back", hx, hintY, s);
        }
    }

    private void drawOrbitSearch(Renderer2D r, float mx, float my, float s, int accent) {
        float[] b = orbitSearchRect();
        float focus = uiAnim("orbit-search", searching ? 1 : inside(mx, my, b[0], b[1], b[2], b[3]) ? .5f : 0, 14);
        if (focus > .01f) r.sdf.shadow(b[0], b[1], b[2], b[3], 9 * s, 9 * s, ObservatoryPalette.alpha(accent, .4f * focus));
        r.sdf.roundedRect(b[0], b[1], b[2], b[3], 9 * s, 0x66000000);
        r.sdf.gradientBorder(b[0], b[1], b[2], b[3], 9 * s, 1.2f * s, 0x66FFFFFF, ObservatoryPalette.mix(0xCCFFFFFF, 0xFFFFFFFF, focus),
                0xCCFFFFFF, 0x66FFFFFF);
        float cy = b[1] + b[3] / 2, gx = b[0] + 16 * s;
        r.sdf.border(gx - 5 * s, cy - 6 * s, 10 * s, 10 * s, 5 * s, 1.4f * s, 0xDDFFFFFF);
        r.sdf.roundLine(gx + 3.6f * s, cy + 2.6f * s, gx + 7 * s, cy + 6 * s, 1.5f * s, 0xDDFFFFFF);
        String text = searching ? query + (System.nanoTime() / 500_000_000L % 2 == 0 ? "|" : "")
                : query.isEmpty() ? (orbitFriendsView() ? "Search or add a friend" : "Search all modules...") : query;
        TextRenderer bold = semibold(r);
        String key = query.isEmpty() ? "CTRL F" : "CLEAR";
        float kw = bold.measure(key, 8 * s).width() + 10 * s;
        drawLabel(r.text, fit(r.text, text, 11.5f * s, b[2] - kw - 52 * s), b[0] + 31 * s, cy, 11.5f * s,
                searching || !query.isEmpty() ? 0xFFFFFFFF : 0xFFB4B6C4);
        r.sdf.roundedRect(b[0] + b[2] - kw - 8 * s, cy - 8 * s, kw, 16 * s, 5 * s, 0x2EFFFFFF);
        drawLabel(bold, key, b[0] + b[2] - kw - 3 * s, cy, 8 * s, 0xFFE0E2EC);
    }

    private void drawOrbitGroupPlates(Renderer2D r, int hot, float s) {
        for (int i = 0; i <= CombatGroup.values().length; i++) {
            float[] g = orbitGroupRect(i);
            orbitBevel(r, g[0], g[1], g[2], g[3], 10 * s, s, uiAnim("orbit-group-plate-" + i, hot == i ? 1 : 0, 16), 0);
        }
    }

    /** Picture buttons for the weapon groups; the first one is a plain grid that shows everything. */
    private void drawOrbitGroups(Renderer2D r, int hot, float s) {
        drawOrbitGroupPlates(r, hot, s);
        // The chosen group is marked by one light that slides over to the next.
        float place = uiAnim("orbit-group-place", combatGroup == null ? 0 : combatGroup.ordinal() + 1, 18);
        float[] first = orbitGroupRect(0), second = orbitGroupRect(1);
        float gx = first[0] + (second[0] - first[0]) * place;
        int accent = owner.accentColor() | 0xFF000000;
        r.sdf.shadow(gx, first[1], first[2], first[3], 10 * s, 8 * s, ObservatoryPalette.alpha(accent, .35f));
        orbitBevel(r, gx, first[1], first[2], first[3], 10 * s, s, 0, 1);
        for (int i = 0; i <= CombatGroup.values().length; i++) {
            CombatGroup group = i == 0 ? null : CombatGroup.values()[i - 1];
            float[] g = orbitGroupRect(i);
            float hover = uiAnim("orbit-group-" + i, hot == i ? 1 : 0, 16);
            float cx = g[0] + g[2] / 2, cy = g[1] + g[3] / 2 - hover * 1.5f * s;
            if (group == null) {
                for (int k = 0; k < 4; k++) {
                    r.sdf.roundedRect(cx + (k % 2 == 0 ? -10 : 2) * s, cy + (k < 2 ? -10 : 2) * s, 8 * s, 8 * s, 2 * s, 0xFFFFFFFF);
                }
            } else {
                float size = (32 + 3 * hover) * s;
                r.textures.pixelArt(group.picture, cx - size / 2, cy - size / 2, size, 0xFFFFFFFF);
            }
        }
    }

    private void drawOrbitList(Renderer2D r, float mx, float my) {
        float s = orbitScale();
        float bodyX = orbitContentX(), bodyY = orbitBodyY(), bodyW = orbitContentW(), bodyH = orbitBodyH();
        int accent = owner.accentColor() | 0xFF000000;
        List<Module> modules = orbitModules();
        orbitTarget = Math.clamp(orbitTarget, 0, maxOrbitScroll());
        orbitScroll = owner.reduceMotion() ? orbitTarget : FrameClock.approach(orbitScroll, orbitTarget, 18, deltaTime);
        if (Math.abs(orbitScroll - orbitTarget) < 0.05f) orbitScroll = orbitTarget;
        float stride = (ORBIT_CELL_H + ORBIT_CELL_GAP) * s;
        int first = (int) (orbitScroll / stride);
        if (orbitCursor >= modules.size()) orbitCursor = modules.size() - 1;
        int hot = orbitCursor >= 0 ? orbitCursor : orbitCellAt(mx, my);
        tipText = null;

        try (var clip = r.clips.push(bodyX - 6 * s, bodyY, bodyW + 12 * s, bodyH)) {
            if (modules.isEmpty()) {
                float cx = bodyX + bodyW / 2, cy = bodyY + bodyH * .4f;
                orbitText(r, fit(r.text, searchActive() ? "No modules match \"" + query + "\""
                        : activeOnly ? "Nothing is switched on" : "Nothing here yet", 14 * s, bodyW), cx, cy, 14 * s, 0xFFFFFFFF);
                if (searchActive()) orbitText(r, "Try another word or clear the search", cx, cy + 22 * s, 10.5f * s, 0xFFB4B6C4);
            }
            for (int i = 0; i < modules.size(); i++) {
                float[] c = orbitCellRect(i);
                // Rows glide to their new place when a star or a search puts them in another order.
                float[] place = orbitPlaces.computeIfAbsent(modules.get(i), key -> new float[]{-1});
                if (place[0] < 0 || owner.reduceMotion() || Math.abs(place[0] - i) < .004f) place[0] = i;
                else place[0] = FrameClock.approach(place[0], i, 15, deltaTime);
                c[1] += Math.clamp(place[0] - i, -4, 4) * stride;
                if (c[1] + c[3] < bodyY) continue;
                if (c[1] > bodyY + bodyH) break;
                drawOrbitCell(r, modules.get(i), i, c, mx, my, i == hot, Math.max(0, i - first), accent);
            }
        }
        float content = modules.size() * stride + 8 * s;
        if (content > bodyH) {
            float thumb = Math.max(30 * s, bodyH * bodyH / content);
            float pos = bodyY + (bodyH - thumb) * Math.clamp(orbitScroll / (content - bodyH), 0, 1);
            r.sdf.roundedRect(bodyX + bodyW + 7 * s, bodyY, 3 * s, bodyH, 1.5f * s, 0x1FFFFFFF);
            r.sdf.roundedRect(bodyX + bodyW + 7 * s, pos, 3 * s, thumb, 1.5f * s, 0xD9FFFFFF);
        }
        drawOrbitTip(r);
    }

    private final java.util.IdentityHashMap<Module, float[]> orbitPlaces = new java.util.IdentityHashMap<>();
    private String tipText;
    private Module tipModule;
    private float tipAge, tipX, tipY, tipW;

    /** The whole description of a row that had to cut it off, shown once the mouse rests there. */
    private void drawOrbitTip(Renderer2D r) {
        float s = orbitScale();
        if (tipText == null || orbitDetail != null) {
            tipModule = null;
            tipAge = 0;
            return;
        }
        float show = owner.reduceMotion() ? tipAge > .35f ? 1 : 0 : easeOutCubic((tipAge - .35f) / .16f);
        if (show <= .01f) return;
        float pad = 11 * s, size = 10.5f * s, w = tipW, h = r.text.measureWrapped(tipText, size, w - pad * 2).height() + pad * 1.6f;
        float y = tipY + (ORBIT_CELL_H + 4) * s;
        boolean above = y + h > orbitCardY() + orbitCardH() - 8 * s;
        if (above) y = tipY - h - 4 * s;
        y += (above ? 1 : -1) * (1 - show) * 5 * s;
        r.graphics().nextStratum();
        try (var fade = r.pushOpacity(show)) {
            r.sdf.shadow(tipX, y + 4 * s, w, h, 10 * s, 14 * s, 0x99000000);
            r.sdf.roundedRect(tipX, y, w, h, 10 * s, 0xFA14141D);
            r.sdf.border(tipX, y, w, h, 10 * s, 1.1f * s, ObservatoryPalette.alpha(ObservatoryPalette.mix(owner.accentColor() | 0xFF000000, 0xFFFFFFFF, .25f), .8f));
            r.text.drawWrapped(tipText, tipX + pad, y + pad * .8f, size, w - pad * 2, 0xFFEDEEF5);
        }
    }

    /** The name of a module, with the part that was searched for in the colour of the theme. */
    private void drawModuleName(Renderer2D r, TextRenderer font, String name, float x, float cy, float size) {
        String needle = query.strip().toLowerCase(Locale.ROOT);
        int at = needle.isEmpty() ? -1 : name.toLowerCase(Locale.ROOT).indexOf(needle);
        if (at < 0) {
            drawLabel(font, name, x, cy, size, 0xFFFFFFFF);
            return;
        }
        float from = x + font.measure(name.substring(0, at), size).width(), w = font.measure(name.substring(at, at + needle.length()), size).width();
        r.sdf.roundedRect(from - 1.5f * orbitScale(), cy - size * .62f, w + 3 * orbitScale(), size * 1.24f, 3 * orbitScale(),
                ObservatoryPalette.alpha(owner.accentColor() | 0xFF000000, .75f));
        drawLabel(font, name, x, cy, size, 0xFFFFFFFF);
    }

    private static void starIcon(Renderer2D r, float cx, float cy, float size, int color) {
        r.textures.icon(SaturnClient.id("icons/clickgui/star.png"), cx - size / 2, cy - size / 2, size, color);
    }

    private void toggleFavorite(Module module) {
        boolean on = Favorites.toggle(module);
        sound(SaturnSounds.TAB, on ? 1.2f : .85f);
    }

    /** Sideways offset of a padlock that was just clicked. */
    private float lockShake(Module module) {
        float shake = uiAnim(module.bindMode(), 0, 5);
        return owner.reduceMotion() ? 0 : (float) Math.sin(shake * 26) * shake * 5 * orbitScale();
    }

    /** Switches a module, or rattles its padlock while it is still locked. */
    private void toggleModule(Module module) {
        if (module.locked()) {
            uiAnims.put(module.bindMode(), new float[]{1});
            sound(SaturnSounds.REJECT);
            return;
        }
        BotQueue.toggle(module);
        boolean bot = module.category() == Category.BOTS && !(module instanceof dev.saturnclient.systems.bots.BotStatusModule);
        if (bot) sound(BotQueue.on(module) ? SaturnSounds.BOT_ON : SaturnSounds.BOT_OFF);
        else sound(module.isEnabled() ? SaturnSounds.TOGGLE_ON : SaturnSounds.TOGGLE_OFF);
    }

    private static void switchFx(Module module, float x, float y) {
        if (module.locked()) return;
        if (BotQueue.on(module)) UiFx.on(x, y);
        else UiFx.off(x, y);
    }

    /** One module row: name, one line of description, bind, settings button and switch. */
    private void drawOrbitCell(Renderer2D r, Module module, int i, float[] c, float mx, float my, boolean hot, int stagger, int accent) {
        float s = orbitScale();
        boolean motion = !owner.reduceMotion();
        float hover = hot ? 1 : 0, pop = 0;
        if (i < orbitRowHover.length) {
            hover = orbitRowHover[i] = motion ? FrameClock.approach(orbitRowHover[i], hover, 16, deltaTime) : hover;
            pop = orbitRowPop[i] = motion ? FrameClock.approach(orbitRowPop[i], 0, 3.2f, deltaTime) : 0;
        }
        float slide = switchAnim(module, BotQueue.on(module)), on = Math.clamp(slide, 0, 1);
        float enter = motion ? easeOutCubic((orbitOpenTime - .05f - stagger * .022f) / .35f) : 1;
        if (enter <= .01f) return;
        float x = c[0] + (1 - enter) * 34 * s * pageFrom, y = c[1], w = c[2], h = c[3], cy = y + h / 2;
        try (var fade = r.pushOpacity(enter)) {
            orbitBevel(r, x, y, w, h, 11 * s, s, hover, .45f * on);
            if (hover > .02f && motion) {
                // Light under the mouse, held inside the row.
                try (var clip = r.clips.push(x + 2 * s, y + 2 * s, w - 4 * s, h - 4 * s)) {
                    r.sdf.shadow(lightX - 6 * s, cy - 6 * s, 12 * s, 12 * s, 6 * s, 46 * s, ObservatoryPalette.alpha(ObservatoryPalette.mix(accent, 0xFFFFFFFF, .35f), .34f * hover));
                }
            }
            if (pop > .01f) {
                try (var clip = r.clips.push(x + s, y + s, w - 2 * s, h - 2 * s)) {
                    float rx = orbitRippleX[i] != 0 ? orbitRippleX[i] : x + w - 30 * s, ry = orbitRippleY[i] != 0 ? orbitRippleY[i] : cy;
                    float reach = (1 - pop) * w;
                    r.sdf.circle(rx, ry, reach, ObservatoryPalette.alpha(module.isEnabled() ? accent : 0xFFFFFFFF, .20f * pop));
                    r.sdf.border(rx - reach, ry - reach, reach * 2, reach * 2, reach, 1.6f * s * pop + .4f * s, ObservatoryPalette.alpha(0xFFFFFFFF, .38f * pop));
                }
            }
            if (module == orbitDetail) r.sdf.roundedRect(x + 4 * s, y + 12 * s, 3 * s, h - 24 * s, 1.5f * s, 0xFFFFFFFF);

            TextRenderer bold = semibold(r);
            boolean listening = binding == module.bind();
            String bind = listening ? "Press a key" : module.bind().displayValue();
            float[] gear = orbitGearRect(new float[]{x, y, w, h});
            float[] star = orbitStarRect(new float[]{x, y, w, h});
            boolean favorite = Favorites.has(module);
            float starred = uiAnim(module.name(), favorite ? 1 : 0, 14);
            // The buttons only take room on the row that shows them.
            boolean buttons = hot || module == orbitDetail;
            float textX = x + (14 + 3 * hover) * s, right = (buttons ? star[0] - 6 * s : x + w - 56 * s);
            if (listening || !bind.equalsIgnoreCase("None")) {
                bind = fit(bold, bind, 9 * s, 90 * s);
                float chipW = bold.measure(bind, 9 * s).width() + 14 * s, chipH = 18 * s;
                right -= chipW;
                r.sdf.roundedRect(right, cy - chipH / 2, chipW, chipH, 6 * s, listening ? ObservatoryPalette.alpha(accent, .8f) : 0x59000000);
                r.sdf.border(right, cy - chipH / 2, chipW, chipH, 6 * s, .8f * s, listening ? 0xEEFFFFFF : 0x66FFFFFF);
                drawLabel(bold, bind, right + 7 * s, cy, 9 * s, 0xFFFFFFFF);
                right -= 6 * s;
            }
            float textW = right - textX;
            String shownName = fit(bold, module.name(), 13.5f * s, textW - 16 * s);
            drawModuleName(r, bold, shownName, textX, y + 19 * s, 13.5f * s);
            if (starred > .02f) {
                float sx = textX + bold.measure(shownName, 13.5f * s).width() + 11 * s;
                starIcon(r, sx, y + 19 * s, 12.5f * s * starred, StarArt.GOLD);
            }
            BotUnlock lock = module.locked() ? BotUnlock.of(module) : null;
            if (lock != null) {
                BotTutorial.drawLock(r, lock, x, y, w, h, s, hover, lockShake(module), accent);
                return;
            }
            String info = searchActive() || activeOnly ? module.category().title() + "  \u00b7  " + module.description() : module.description();
            String needle = query.strip().toLowerCase(Locale.ROOT);
            if (!needle.isEmpty() && searchRank(module, needle) == 3) {
                Setting<?> found = matchingSetting(module, needle);
                if (found != null) info = module.category().title() + "  \u00b7  Setting: " + found.label();
            }
            String line = orbitInfoLine(r.text, buttons ? module : module.bind(), info, 10 * s, textW);
            drawLabel(r.text, line, textX, y + 37 * s, 10 * s, ObservatoryPalette.mix(0xFFC3C5D2, 0xFFF1F2F8, Math.max(on, hover)));
            if (hot && !line.equals(info)) {
                if (tipModule != module) {
                    tipModule = module;
                    tipAge = 0;
                }
                tipAge += Math.min(deltaTime, .05f);
                tipText = module.description();
                tipX = x;
                tipY = y;
                tipW = w;
            }

            float show = module == orbitDetail ? 1 : hover;
            if (show > .02f) {
                boolean gearHot = inside(mx, my, gear[0], gear[1], gear[2], gear[3]), starHot = inside(mx, my, star[0], star[1], star[2], star[3]);
                try (var gearFade = r.pushOpacity(show)) {
                    r.sdf.roundedRect(star[0], star[1], star[2], star[3], 7 * s, starHot ? ObservatoryPalette.alpha(StarArt.GOLD, .38f) : 0x40FFFFFF);
                    starIcon(r, star[0] + star[2] / 2, cy, 14 * s, ObservatoryPalette.mix(0xFFFFFFFF, StarArt.GOLD, Math.max(starred, starHot ? 1 : 0)));
                    r.sdf.roundedRect(gear[0], gear[1], gear[2], gear[3], 7 * s, gearHot ? ObservatoryPalette.alpha(accent, .8f) : 0x40FFFFFF);
                    for (int d = -1; d <= 1; d++) r.sdf.circle(gear[0] + gear[2] / 2 + d * 5 * s, cy, 1.5f * s, 0xFFFFFFFF);
                }
            }
            drawOrbitSwitch(r, x + w - 12 * s, cy, slide, s * 1.1f);
        }
    }

    /** Single line cut with "..."; cached so long descriptions are not measured every frame. */
    private String orbitInfoLine(TextRenderer text, Object owner, String value, float size, float width) {
        ClampedText cached = clampedTexts.get(owner);
        if (cached == null || !cached.source().equals(value) || Math.abs(cached.width() - width) > .01f || cached.size() != size) {
            cached = new ClampedText(value, width, size, fit(text, value, size, width));
            clampedTexts.put(owner, cached);
        }
        return cached.text();
    }

    /** Text cut to a number of wrapped lines with a trailing "..."; cached per owner. */
    private String clampLines(TextRenderer text, Object owner, String value, float size, float width, int lines) {
        ClampedText cached = clampedTexts.get(owner);
        if (cached != null && cached.source().equals(value) && cached.width() == width && cached.size() == size) {
            return cached.text();
        }
        float limit = text.lineHeight(size) * (lines + .5f);
        String result = value;
        if (text.measureWrapped(value, size, width).height() > limit) {
            int low = 0, high = value.length();
            while (low < high) {
                int middle = (low + high + 1) / 2;
                String candidate = value.substring(0, middle).stripTrailing() + "...";
                if (text.measureWrapped(candidate, size, width).height() <= limit) low = middle;
                else high = middle - 1;
            }
            result = value.substring(0, low).stripTrailing() + "...";
        }
        clampedTexts.put(owner, new ClampedText(value, width, size, result));
        return result;
    }

    /** Remove button of friend row {@code i}: x, y, w, h. */
    private float[] orbitFriendRemoveRect(int i) {
        float s = orbitScale();
        return new float[]{orbitContentX() + orbitContentW() - 84 * s, orbitBodyY() + i * 60 * s - orbitScroll + 15 * s,
                68 * s, 24 * s};
    }

    /** The searched text when it is a valid player name that is not saved yet, otherwise null. */
    private String friendToAdd() {
        String name = query.strip();
        if (!orbitFriendsView() || !name.matches("[A-Za-z0-9_]{1,16}")) return null;
        for (String friend : SaturnClient.FRIENDS.list()) if (friend.equalsIgnoreCase(name)) return null;
        return name;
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
                String candidate = friendToAdd();
                float cx = bodyX + bodyW / 2, cy = bodyY + bodyH * .36f, disc = 27 * s;
                int accent = owner.accentColor() | 0xFF000000;
                r.sdf.circle(cx, cy, disc, ObservatoryPalette.alpha(accent, .22f));
                r.sdf.border(cx - disc, cy - disc, disc * 2, disc * 2, disc, 1.2f * s, ObservatoryPalette.alpha(accent, .7f));
                r.textures.icon(SaturnClient.id("icons/clickgui/friend.png"), cx - 14 * s, cy - 14 * s, 28 * s, 0xFFFFFFFF);
                TextRenderer bold = semibold(r);
                String head = candidate != null ? "Add " + candidate + "?" : noneSaved ? "No friends yet" : "No friend with that name";
                drawLabel(bold, head, cx - bold.measure(head, 14 * s).width() / 2, cy + 48 * s, 14 * s, 0xFFFFFFFF);
                orbitText(r, candidate != null ? "Press Enter to save this player." : noneSaved ? "Type a name above and press Enter," : "Try a different search.",
                        cx, cy + 70 * s, 10.5f * s, 0xFFC0C2D0);
                if (candidate == null && noneSaved) orbitText(r, "or middle-click a player in game.", cx, cy + 86 * s, 10.5f * s, 0xFFC0C2D0);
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

                if (hot) {
                    float[] remove = orbitFriendRemoveRect(i);
                    boolean removeHot = inside(mx, my, remove[0], remove[1], remove[2], remove[3]);
                    r.sdf.roundedRect(remove[0], remove[1], remove[2], remove[3], 7 * s, removeHot ? 0xCCE45858 : 0x33E45858);
                    r.sdf.border(remove[0], remove[1], remove[2], remove[3], 7 * s, .8f * s, removeHot ? 0xEEFFFFFF : 0x99E45858);
                    orbitText(r, "Remove", remove[0] + remove[2] / 2, remove[1] + remove[3] / 2, 9 * s, 0xFFFFFFFF);
                    continue;
                }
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

    /** Nearly white: a white knob would vanish on it. */
    private static boolean pale(int color) {
        return Math.min(color >> 16 & 255, Math.min(color >> 8 & 255, color & 255)) > 205;
    }

    /** Pill switch; {@code on} animates 0..1 so the knob slides and the track fills with accent. */
    private void drawOrbitSwitch(Renderer2D r, float right, float cy, float place, float s) {
        float on = Math.clamp(place, 0, 1);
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
        float squash = (float) Math.sin(on * Math.PI) * 5 * s;
        float knobR = h / 2 - 2 * s;
        float knob = left + h / 2 + (w - h) * Math.clamp(place, -.07f, 1.07f);
        r.sdf.shadow(knob - knobR, cy - knobR + 1.2f * s, knobR * 2, knobR * 2, knobR, 3 * s, 0x55000000);
        r.sdf.roundedRect(knob - knobR - squash / 2, cy - knobR, knobR * 2 + squash, knobR * 2, knobR,
                ObservatoryPalette.mix(0xFFD6D8E4, pale(accent) ? 0xFF16161E : 0xFFFFFFFF, on));
    }

    private void drawOrbitDetail(Renderer2D r, GuiGraphicsExtractor graphics, float mx, float my, float blend) {
        float s = orbitDetailScale(), in = blend;
        float px = orbitPanelX(), py = orbitPanelY();
        float dmx = (mx - px) / s + DETAIL_X, dmy = (my - py) / s + DETAIL_Y;
        graphics.pose().pushMatrix();
        try {
            graphics.pose().translate(px + (1 - in) * 60 * s, py);
            graphics.pose().scale(s, s);
            graphics.pose().translate(-DETAIL_X, -DETAIL_Y);
            try (var detailFade = r.pushOpacity(in)) {
                drawDetail(r, dmx, dmy);
                if (!owner.reduceMotion()) UiFx.trace(r, DETAIL_X, DETAIL_Y, DETAIL_W, detailH(), 14, (detailTime - .06f) / .85f, 1.3f, owner.accentColor());
            }
        } finally {
            graphics.pose().popMatrix();
        }
    }

    private static final float DETAIL_HEAD = 66;
    private static final float DETAIL_FOOT = 62;

    /** Height of the settings panel in its own coordinates. */
    private float detailH() { return orbitHome ? orbitCardH() / orbitDetailScale() : DETAIL_H; }

    /** Header controls of the settings panel, in its own coordinates. */
    private static final float[] DETAIL_CLOSE = {DETAIL_X + DETAIL_W - 38, DETAIL_Y + 18, 24, 24};
    private static final float[] DETAIL_TOGGLE = {DETAIL_X + DETAIL_W - 88, DETAIL_Y + 18, 42, 24};

    private void drawOrbitDetailFrame(Renderer2D r, Module module, float mx, float my) {
        orbitGlass(r, DETAIL_X, DETAIL_Y, DETAIL_W, detailH(), 14, .8f);
        TextRenderer bold = semibold(r);
        float textW = DETAIL_TOGGLE[0] - DETAIL_LEFT - 8;
        TextRenderer heavy = PageStyle.heavy(r);
        String heading = HudStyle.caps(module.name());
        float headSize = 16;
        while (headSize > 9 && heavy.measure(heading, headSize).width() > textW) headSize -= .5f;
        heavy.draw(heading, DETAIL_LEFT - 6, heavy.topInBox(DETAIL_Y + 14, 20, headSize), headSize, 0xFFFFFFFF);
        int count = 0;
        for (Setting<?> setting : module.settings()) if (setting.isVisible() && canReset(setting) && !setting.name().equals("Bind mode")) count++;
        drawLabel(r.text, count + (count == 1 ? " setting" : " settings") + "  \u00b7  " + (module.locked() ? "Locked" : BotQueue.waiting(module) ? "Starts when you join a world" : module.isEnabled() ? "Enabled" : "Disabled")
                + "  \u00b7  " + module.category().title(), DETAIL_LEFT - 6, DETAIL_Y + 43, 9, 0xFFC0C2D0);
        if (module.locked()) StarArt.padlock(r, DETAIL_TOGGLE[0] + 21 + lockShake(module) / orbitDetailScale(), DETAIL_TOGGLE[1] + 12, 20, 0, StarArt.GOLD, 1);
        else drawOrbitSwitch(r, DETAIL_TOGGLE[0] + 37, DETAIL_TOGGLE[1] + 12, switchAnim(module, BotQueue.on(module)), 1);
        float hover = uiAnim("detail-close", inside(mx, my, DETAIL_CLOSE[0], DETAIL_CLOSE[1], DETAIL_CLOSE[2], DETAIL_CLOSE[3]) ? 1 : 0, 16);
        orbitBevel(r, DETAIL_CLOSE[0], DETAIL_CLOSE[1], DETAIL_CLOSE[2], DETAIL_CLOSE[3], 7, .8f, hover, 0);
        float cx = DETAIL_CLOSE[0] + 12, cy = DETAIL_CLOSE[1] + 12;
        r.sdf.roundLine(cx - 3.5f, cy - 3.5f, cx + 3.5f, cy + 3.5f, 1.4f, 0xFFFFFFFF);
        r.sdf.roundLine(cx + 3.5f, cy - 3.5f, cx - 3.5f, cy + 3.5f, 1.4f, 0xFFFFFFFF);

        // What the module does, plus the one shortcut that is easy to miss.
        float footY = DETAIL_Y + detailH() - DETAIL_FOOT + 8;
        r.fill(DETAIL_LEFT - 8, footY, DETAIL_CONTENT_W + 16, 1, 0x40FFFFFF, false);
        r.text.drawWrapped(clampLines(r.text, DETAIL_CLOSE, module.description(), 9, DETAIL_CONTENT_W + 8, 2),
                DETAIL_LEFT - 4, footY + 7, 9, DETAIL_CONTENT_W + 8, 0xFFD4D6E0);
        float changed = uiAnim("detail-changed", changedSettings(module) > 0 ? 1 : 0, 14);
        drawLabel(r.text, "Right-click a setting to reset it", DETAIL_LEFT - 4, footY + 41, 8, 0xFFA4A6B6);
        if (changed > .02f) {
            float[] b = detailReset();
            boolean sure = System.nanoTime() < resetSureUntil;
            float lit = uiAnim("detail-reset", inside(mx, my, b[0], b[1], b[2], b[3]) ? 1 : 0, 16), warn = uiAnim("detail-sure", sure ? 1 : 0, 18);
            try (var fade = r.pushOpacity(changed)) {
                r.sdf.roundedRect(b[0], b[1], b[2], b[3], 6, ObservatoryPalette.mix(ObservatoryPalette.mix(0x1AFFFFFF, 0x38FFFFFF, lit), 0xD9D8475A, warn));
                r.sdf.border(b[0], b[1], b[2], b[3], 6, .8f, ObservatoryPalette.mix(0x38FFFFFF, 0x99FFFFFF, Math.max(lit, warn)));
                String label = sure ? "Click again" : "Reset all";
                drawLabel(bold, label, b[0] + (b[2] - bold.measure(label, 8.5f).width()) / 2, b[1] + b[3] / 2, 8.5f, 0xFFFFFFFF);
            }
        }
    }

    /** Until when a second click on "Reset all" really resets. */
    private long resetSureUntil;

    private float[] detailReset() {
        return new float[]{DETAIL_X + DETAIL_W - 14 - 76, DETAIL_Y + detailH() - 27, 76, 18};
    }

    private boolean overReset(float x, float y) {
        float[] b = detailReset();
        return orbitDetail != null && inside(x, y, b[0], b[1], b[2], b[3]) && changedSettings(orbitDetail) > 0;
    }

    private static int changedSettings(Module module) {
        int count = 0;
        for (Setting<?> setting : module.settings()) if (setting.isVisible() && canReset(setting) && !setting.isDefault()) count++;
        return count;
    }

    /** Puts every setting back; the first click only asks. */
    private void resetAll(Module module) {
        long now = System.nanoTime();
        if (now >= resetSureUntil) {
            resetSureUntil = now + 3_000_000_000L;
            return;
        }
        resetSureUntil = 0;
        expanded = null;
        for (Setting<?> setting : module.settings()) if (canReset(setting)) setting.reset();
        sound(SaturnSounds.SWIPE);
    }

    private void rotateOrbit(int direction) {
        orbitSelected = Math.floorMod(orbitSelected + direction, ORBIT_NAMES.length);
    }

    private void enterOrbitCategory(int index) {
        if (index < 0 || index >= ORBIT_RAIL.length) return;
        endInput();
        clearSearch();
        combatGroup = null;
        activeOnly = false;
        // Inside the open card the next page comes from the side it lies on; otherwise the card itself moves in.
        if (orbitCategory >= 0 && orbitCategory != index) {
            int way = Math.floorMod(index - orbitCategory, ORBIT_NAMES.length);
            pageFrom = way * 2 <= ORBIT_NAMES.length ? 1 : -1;
            pageTurn = 0;
        } else {
            pageFrom = 1;
            pageTurn = 1;
            traceTime = -.12f;
        }
        orbitPop[index] = 1;
        orbitKick = 1.5f;
        UiFx.calm();
        orbitSelected=index;
        orbitCategory=index;
        orbitFadingCategory=-1;
        orbitClosing=false;
        orbitDetail=null;
        orbitScroll=orbitTarget=0;
        java.util.Arrays.fill(orbitRowHover, 0);
        java.util.Arrays.fill(orbitRowPop, 0);
        orbitOpenTime=0;
        orbitPlaces.clear();
        keybindsPage.open();
        botsPage.open();
        statsPage.open();
        themePage.open();
        selectRail(ORBIT_RAIL[index]);
        if (categoryAtRail(railIndex) == Category.BOTS && !StarBank.tutorialSeen()) BotTutorial.start();
    }

    private void leaveOrbitCategory() {
        if (orbitCategory < 0) return;
        endInput();
        orbitFadingCategory = orbitCategory;
        orbitCategory = -1;
        orbitClosing = true;
        orbitDetail = null;
        orbitScroll = orbitTarget = 0;
        query = "";
        searching = false;
        selected = null;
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
        Module module = selectedModule();
        if (orbitHome) {
            if (module == null) return;
            drawOrbitDetailFrame(renderer, module, mx, my);
        } else {
            renderer.sdf.roundedRect(DETAIL_X, DETAIL_Y, DETAIL_W, DETAIL_H, 9, DEEP);
            renderer.sdf.border(DETAIL_X, DETAIL_Y, DETAIL_W, DETAIL_H, 9, 1, SaturnStyle.alpha(0xFFFFFFFF, 0x24));
            drawLabel(renderer.text, "SELECTED MODULE", DETAIL_LEFT, 160, TAG_FONT,
                    ObservatoryPalette.mix(accent, 0xFFFFFFFF, .45f));
            if (module == null) {
                drawLabel(renderer.text, "NO SELECTION", DETAIL_LEFT, 188, 20, CREAM);
                return;
            }
            drawDetailHeader(renderer, module);
        }

        // Slightly wider than the rows, so hover bars, changed dots and slider knobs are not cut off.
        try (var clip = renderer.clips.push(DETAIL_LEFT - 14, settingsTop(),
                DETAIL_CONTENT_W + 24, settingsBottom() - settingsTop())) {
            if (grown != expanded) {
                grown = expanded;
                expandGrow = 0;
            }
            boolean motion = orbitHome && !owner.reduceMotion();
            expandGrow = motion ? FrameClock.approach(expandGrow, 1, 15, deltaTime) : 1;
            int shown = 0;
            for (Placement placement : placements(module)) {
                if (!motion) {
                    drawSetting(renderer, module, placement, mx, my);
                    continue;
                }
                // Rows glide to their new place when one above them opens or closes.
                float place = placement.y() + settingsScroll;
                float[] seen = rowPlaces.computeIfAbsent(placement.setting(), key -> new float[]{place});
                seen[0] = FrameClock.approach(seen[0], place, 15, deltaTime);
                float y = seen[0] - settingsScroll;
                if (y > settingsBottom() || y + placement.height() < settingsTop()) continue;
                float enter = easeOutCubic((detailTime - .04f - shown++ * .024f) / .34f);
                if (enter <= .01f) continue;
                boolean open = placement.setting() == expanded;
                float seenHeight = open ? SETTING_ROW_H + (placement.height() - SETTING_ROW_H) * expandGrow : placement.height();
                renderer.graphics().pose().pushMatrix();
                renderer.graphics().pose().translate((1 - enter) * 22, 0);
                try (var fade = renderer.pushOpacity(enter);
                     var row = renderer.clips.push(DETAIL_LEFT - 14, y, DETAIL_CONTENT_W + 24, seenHeight + 1)) {
                    drawSetting(renderer, module, new Placement(placement.setting(), y, placement.height()), mx, my);
                } finally {
                    renderer.graphics().pose().popMatrix();
                }
            }
            if (module.settings().stream().noneMatch(Setting::isVisible)) {
                drawLabel(renderer.text, "No additional settings", DETAIL_LEFT,
                        settingsTop() + 18, SETTING_FONT, FAINT);
            }
        }
        drawScrollbar(renderer, DETAIL_RIGHT + 13, settingsTop(),
                settingsBottom() - settingsTop(), settingsHeight(module), settingsScroll);

        String status = friendsOnly
                ? "FRIENDS: " + SaturnClient.FRIENDS.list().size() + " SAVED"
                : "MODULES: " + visibleModules().size() + " / " + manager.modules().size();
        if (!orbitHome) drawLabel(renderer.text, status, DETAIL_LEFT, 558, TAG_FONT, 0xFFFFFFFF);
    }

    private void drawDetailHeader(Renderer2D renderer, Module module) {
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
        drawOrbitSwitch(renderer, right, centerY, switchAnim(key, enabled), .92f);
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
        float y = settingsTop();
        for (Setting<?> setting : module.settings()) {
            if (!setting.isVisible()) continue;
            float height = SETTING_ROW_H;
            if (setting == expanded) {
                if (setting instanceof ChoiceSetting choice) {
                    height += choiceVisibleRows(choice) * CHOICE_ROW_H + 4;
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
        if (orbitHome) {
            orbitBevel(renderer, DETAIL_LEFT - 9, y + 2, DETAIL_CONTENT_W + 18, SETTING_ROW_H - 4, 8, .8f,
                    rowHot, setting == expanded ? .5f : 0);
        } else if (rowHot > .01f || setting == expanded) {
            int accent = owner.accentColor() | 0xFF000000;
            float k = Math.max(rowHot, setting == expanded ? .6f : 0);
            renderer.sdf.gradientRoundedRect(DETAIL_LEFT - 6, y + 2, DETAIL_CONTENT_W + 12,
                    SETTING_ROW_H - 4, 7, dev.saturnclient.renderer.ObservatoryPalette.alpha(accent, .16f * k), dev.saturnclient.renderer.ObservatoryPalette.alpha(accent, .10f * k),
                    dev.saturnclient.renderer.ObservatoryPalette.alpha(0xFFFFFFFF, .02f * k), dev.saturnclient.renderer.ObservatoryPalette.alpha(0xFFFFFFFF, .05f * k));
            renderer.sdf.roundedRect(DETAIL_LEFT - 6, y + 10, 2, SETTING_ROW_H - 20, 1,
                    dev.saturnclient.renderer.ObservatoryPalette.alpha(dev.saturnclient.renderer.ObservatoryPalette.mix(accent, 0xFFFFFFFF, .35f), k));
        }
        if (!orbitHome) renderer.fill(DETAIL_LEFT, y + SETTING_ROW_H - 1, DETAIL_CONTENT_W, 1,
                SaturnStyle.alpha(0xFFFFFFFF, 0x14), false);

        String name = setting.label();
        if (canReset(setting) && !setting.isDefault()) {
            // Accent dot in the margin marks a value that differs from its default.
            renderer.sdf.circle(DETAIL_LEFT - 4.5f, centerY, 1.8f,
                    dev.saturnclient.renderer.ObservatoryPalette.mix(owner.accentColor() | 0xFF000000, 0xFFFFFFFF, .35f));
        }
        if (setting instanceof BooleanSetting) {
            drawLabel(renderer.text, fit(renderer.text, name, SETTING_FONT,
                    DETAIL_CONTENT_W - 44), DETAIL_LEFT, centerY, SETTING_FONT, orbitHome ? 0xFFF0F1F6 : MUTED);
            drawSwitch(renderer, DETAIL_RIGHT, centerY, ((BooleanSetting) setting).get(), setting);
        } else if (setting instanceof ChoiceSetting choice) {
            drawLabel(renderer.text, fit(renderer.text, name, SETTING_FONT,
                    DETAIL_CONTENT_W - 160), DETAIL_LEFT, centerY, SETTING_FONT, orbitHome ? 0xFFF0F1F6 : MUTED);
            float boxLeft = DETAIL_RIGHT - 150;
            controlBox(renderer, boxLeft, y + 8, 150, 26, setting == expanded);
            drawLabel(renderer.text, fit(renderer.text, SettingLabels.choice(choice.selectedChoice()), SETTING_FONT, 128),
                    boxLeft + 10, centerY, SETTING_FONT, CREAM);
            drawChevron(renderer, DETAIL_RIGHT - 16, centerY, setting == expanded ? -1 : 1);
            if (setting == expanded) {
                drawChoices(renderer, choice, y + SETTING_ROW_H, mx, my);
            }
        } else if (setting instanceof ColorSetting color) {
            drawLabel(renderer.text, fit(renderer.text, name, SETTING_FONT,
                    DETAIL_CONTENT_W - 120), DETAIL_LEFT, centerY, SETTING_FONT, orbitHome ? 0xFFF0F1F6 : MUTED);
            String hex = color.displayValue();
            drawLabel(renderer.text, hex, DETAIL_RIGHT - 76, centerY, SETTING_FONT, CREAM);
            renderer.sdf.roundedRect(DETAIL_RIGHT - 16, centerY - 9, 16, 18, 4,
                    SaturnStyle.alpha(color.get(), 0xFF));
            if (setting == expanded) {
                drawColorEditor(renderer, color, y + SETTING_ROW_H);
            }
        } else if (setting instanceof IntSetting number || setting instanceof SliderSetting) {
            drawNumberSetting(renderer, setting, y, centerY - 5);
        } else if (setting instanceof BindSetting bind) {
            drawLabel(renderer.text, fit(renderer.text, name, SETTING_FONT,
                    DETAIL_CONTENT_W - 150), DETAIL_LEFT, centerY, SETTING_FONT, orbitHome ? 0xFFF0F1F6 : MUTED);
            controlBox(renderer, DETAIL_RIGHT - 140, y + 8, 140, 26, setting == binding);
            String value = setting == binding ? "Press input..." : bind.displayValue();
            drawLabel(renderer.text, fit(renderer.text, value, SETTING_FONT, 124),
                    DETAIL_RIGHT - 130, centerY, SETTING_FONT,
                    setting == binding ? 0xFFFFFFFF : CREAM);
        } else if (setting instanceof StringSetting text) {
            drawLabel(renderer.text, fit(renderer.text, name, SETTING_FONT,
                    DETAIL_CONTENT_W - 150), DETAIL_LEFT, centerY, SETTING_FONT, orbitHome ? 0xFFF0F1F6 : MUTED);
            boolean editing = setting == editingText;
            float fieldW = textFieldWidth(text);
            controlBox(renderer, DETAIL_RIGHT - fieldW, y + 8, fieldW, 26, editing);
            if (editing) {
                sliderInputLeft = DETAIL_RIGHT - fieldW;
                sliderInputRight = DETAIL_RIGHT;
                sliderInputCenterY = centerY;
                int start = textWindowStart();
                float textX = DETAIL_RIGHT - fieldW + 10;
                try (var clip = renderer.clips.push(textX - 1, y + 8, fieldW - 18, 26)) {
                    drawLabel(renderer.text, sliderText.substring(start), textX, centerY, SETTING_FONT, 0xFFFFFFFF);
                    float caret = textX + renderer.text.measure(
                            sliderText.substring(start, Math.max(start, sliderCaret)), SETTING_FONT).width();
                    float idle = (System.nanoTime() - sliderEditedAt) * 1e-9f;
                    if (idle < 0.5f || idle % 1f < 0.5f) {
                        renderer.fill(caret, centerY - 8, 1, 16, 0xFFFFFFFF, false);
                    }
                }
            } else {
                String value = text.get().isBlank() ? "Not set" : text.get();
                drawLabel(renderer.text, fit(renderer.text, value, SETTING_FONT, fieldW - 16),
                        DETAIL_RIGHT - fieldW + 10, centerY, SETTING_FONT, text.get().isBlank() ? FAINT : CREAM);
            }
        } else if (setting instanceof ActionSetting) {
            drawLabel(renderer.text, fit(renderer.text, name, SETTING_FONT,
                    DETAIL_CONTENT_W - 60), DETAIL_LEFT, centerY, SETTING_FONT, CREAM);
            controlBox(renderer, DETAIL_RIGHT - 54, y + 8, 54, 26, true);
            drawLabel(renderer.text, "RUN", DETAIL_RIGHT - 38, centerY, SETTING_FONT, 0xFFFFFFFF);
        } else {
            drawLabel(renderer.text, fit(renderer.text, name, SETTING_FONT,
                    DETAIL_CONTENT_W * 0.55f), DETAIL_LEFT, centerY, SETTING_FONT, orbitHome ? 0xFFF0F1F6 : MUTED);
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

        drawLabel(renderer.text, fit(renderer.text, setting.label(), SETTING_FONT,
                DETAIL_CONTENT_W - valueWidth - 12), DETAIL_LEFT, centerY, SETTING_FONT, orbitHome ? 0xFFF0F1F6 : MUTED);
        if (orbitHome) renderer.sdf.roundedRect(bounds[0] - 5, centerY - 7, bounds[2] - bounds[0] + 10, 14, 5,
                editing ? ObservatoryPalette.alpha(owner.accentColor() | 0xFF000000, .6f) : 0x2EFFFFFF);
        drawLabel(renderer.text, value, bounds[0], centerY, SETTING_FONT, 0xFFFFFFFF);
        if (!suffix.isEmpty()) {
            drawLabel(renderer.text, suffix, bounds[1], centerY, SETTING_FONT, 0xFFB4B6C4);
        }
        if (editing) {
            String before = sliderText.substring(0, Math.clamp(sliderCaret, 0, sliderText.length()));
            float caret = bounds[0] + renderer.text.measure(before, SETTING_FONT).width();
            float idle = (System.nanoTime() - sliderEditedAt) * 1e-9f;
            if (idle < 0.5f || idle % 1f < 0.5f) {
                renderer.fill(caret, centerY - 8, 1, 16, 0xFFFFFFFF, false);
            }
        }

        float trackY = y + 31;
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
        float dip = direction > 0 ? 2 : -2;
        renderer.sdf.roundLine(centerX - 4, centerY - dip, centerX, centerY + dip, 1.4f, CREAM);
        renderer.sdf.roundLine(centerX, centerY + dip, centerX + 4, centerY - dip, 1.4f, CREAM);
    }

    private void drawChoices(Renderer2D renderer, ChoiceSetting choice, float top, float mx, float my) {
        int count = choice.choices().size();
        int shown = choiceVisibleRows(choice);
        choiceScrollTarget = Math.clamp(choiceScrollTarget, 0, maxChoiceScroll(choice));
        choiceScroll = owner.reduceMotion() ? choiceScrollTarget
                : FrameClock.approach(choiceScroll, choiceScrollTarget, 22, deltaTime);
        int selected = Math.max(0, choice.choices().indexOf(choice.selectedChoice()));
        float boxTop = top + 2;
        float boxH = shown * CHOICE_ROW_H;
        try (var clip = renderer.clips.push(DETAIL_LEFT, boxTop, DETAIL_CONTENT_W, boxH)) {
            // One row of margin on each side keeps partially scrolled rows filling the box.
            int first = Math.max(0, (int) Math.floor(choiceScroll / CHOICE_ROW_H) - 1);
            int last = Math.min(count, first + shown + 3);
            for (int i = first; i < last; i++) {
                float y = boxTop + i * CHOICE_ROW_H - choiceScroll;
                boolean active = i == selected;
                boolean hot = inside(mx, my, DETAIL_LEFT, Math.max(y, boxTop), DETAIL_CONTENT_W,
                        Math.min(y + CHOICE_ROW_H, boxTop + boxH) - Math.max(y, boxTop));
                renderer.sdf.roundedRect(DETAIL_LEFT, y, DETAIL_CONTENT_W, CHOICE_ROW_H - 2, 4,
                        active ? ObservatoryPalette.alpha(owner.accentColor() | 0xFF000000, .42f) : 0x14FFFFFF);
                if (hot) renderer.sdf.roundedRect(DETAIL_LEFT, y, DETAIL_CONTENT_W, CHOICE_ROW_H - 2, 4,
                        dev.saturnclient.renderer.ObservatoryPalette.alpha(owner.accentColor() | 0xFF000000, .35f));
                if (active) {
                    renderer.fill(DETAIL_LEFT, y + 3, 2, CHOICE_ROW_H - 8, 0xFFFFFFFF, false);
                }
                drawLabel(renderer.text, fit(renderer.text, SettingLabels.choice(choice.choices().get(i)), SETTING_FONT,
                        DETAIL_CONTENT_W - 24), DETAIL_LEFT + 12, y + (CHOICE_ROW_H - 2) / 2,
                        SETTING_FONT, active ? 0xFFFFFFFF : CREAM);
            }
        }
        drawScrollbar(renderer, DETAIL_RIGHT - 4, boxTop, boxH, count * CHOICE_ROW_H, choiceScroll);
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
        sound(SaturnSounds.TAB);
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

    private void sound(net.minecraft.sounds.SoundEvent event) {
        sounded = true;
        UiSounds.play(event);
    }

    private void sound(net.minecraft.sounds.SoundEvent event, float pitch) {
        sounded = true;
        UiSounds.play(event, pitch);
    }

    /** Ticks when the cursor moves onto another control; scrolling a list under a still cursor stays quiet. */
    private void hoverSound(float mx, float my) {
        if (dragging != null || AllBotsShow.playing() || BotTutorial.playing()) return;
        Object target = hoverTarget(mx, my);
        long now = System.nanoTime();
        // A category that drifts under a resting mouse makes no sound.
        boolean moved = mx != hoverX || my != hoverY || !(target instanceof String name && name.startsWith("category"));
        if (target != null && moved && !target.equals(hoverTarget) && now - hoverSoundAt > 35_000_000L) {
            hoverSoundAt = now;
            UiSounds.play(SaturnSounds.HOVER);
        }
        hoverTarget = target;
        hoverX = mx;
        hoverY = my;
    }

    /** The control under the cursor in the same order clicks are handled, or null over empty space. */
    private Object hoverTarget(float mx, float my) {
        if (closing || orbitClosing) return null;
        if (orbitCategory >= 0) {
            for (int i = 0; i < 3; i++) {
                float[] b = orbitHeaderButton(i);
                if (inside(mx, my, b[0], b[1], b[2], b[3])) return "header" + i;
            }
            float[] chip = orbitActiveChip();
            if (inside(mx, my, chip[0], chip[1], chip[2], chip[3])) return "active";
            int group = orbitGroupAt(mx, my);
            if (group >= 0) return "group" + group;
            if (orbitDetail != null && inside(mx, my, orbitPanelX(), orbitPanelY(),
                    ORBIT_DETAIL_W * orbitScale(), orbitCardH())) {
                float s = orbitDetailScale();
                return settingTarget((mx - orbitPanelX()) / s + DETAIL_X, (my - orbitPanelY()) / s + DETAIL_Y);
            }
            if (orbitConfigView()) {
                String config = configPanel.targetAt(mx, my);
                if (config != null) return config;
            } else if (orbitKeybindsView()) {
                String key = keybindsPage.targetAt(mx, my);
                if (key != null) return key;
            } else if (orbitStatsView()) {
                String stat = statsPage.targetAt(mx, my);
                if (stat != null) return stat;
            } else if (orbitBotsView()) {
                float[] code = orbitCodeRect();
                if (orbitCodesShown() && inside(mx, my, code[0], code[1], code[2], code[3])) return "code";
                String bot = botsPage.targetAt(mx, my);
                if (bot != null) return bot;
            } else if (orbitThemesView()) {
                String theme = themePage.targetAt(mx, my);
                if (theme != null) return theme;
            } else {
                float[] search = orbitSearchRect();
                if (inside(mx, my, search[0], search[1], search[2], search[3])) return "search";
                float[] code = orbitCodeRect();
                if (orbitCodesShown() && inside(mx, my, code[0], code[1], code[2], code[3])) return "code";
                if (orbitFriendsView()) {
                    if (inside(mx, my, orbitContentX(), orbitBodyY(), orbitContentW(), orbitBodyH())) {
                        for (int i = 0; i < orbitFriends().size(); i++) {
                            float[] b = orbitFriendRemoveRect(i);
                            if (inside(mx, my, b[0], b[1], b[2], b[3])) return "friend" + i;
                        }
                    }
                } else {
                    int cell = orbitCellAt(mx, my);
                    if (cell >= 0) {
                        float[] gear = orbitGearRect(orbitCellRect(cell));
                        float[] star = orbitStarRect(orbitCellRect(cell));
                        return inside(mx, my, gear[0], gear[1], gear[2], gear[3]) ? "gear" + cell
                                : inside(mx, my, star[0], star[1], star[2], star[3]) ? "star" + cell : orbitModules().get(cell);
                    }
                }
            }
            if (overPanels(mx, my)) return null;
        }
        int theme = orbitThemeAt(mx, my);
        if (theme >= 0) return "theme" + theme;
        int tile = orbitTileAt(mx, my);
        if (tile >= 0) return "category" + tile;
        int nav = orbitNavAt(mx, my);
        if (nav >= 0) return "nav" + nav;
        return orbitCategory < 0 && my > height * .92f ? "search" : null;
    }

    /** Control of the settings panel at a point in the panel's own coordinates. */
    private Object settingTarget(float x, float y) {
        if (inside(x, y, DETAIL_CLOSE[0], DETAIL_CLOSE[1], DETAIL_CLOSE[2], DETAIL_CLOSE[3])) return "close";
        if (inside(x, y, DETAIL_TOGGLE[0], DETAIL_TOGGLE[1], DETAIL_TOGGLE[2], DETAIL_TOGGLE[3])) return "toggle";
        if (overReset(x, y)) return "reset-all";
        if (!inside(x, y, DETAIL_LEFT - 4, settingsTop(), DETAIL_CONTENT_W + 8, settingsBottom() - settingsTop())) return null;
        for (Placement placement : placements(orbitDetail)) {
            Setting<?> setting = placement.setting();
            if (inside(x, y, DETAIL_LEFT - 4, placement.y, DETAIL_CONTENT_W + 8, SETTING_ROW_H)) return setting;
            if (setting != expanded) continue;
            if (setting instanceof ChoiceSetting choice && inside(x, y, DETAIL_LEFT, placement.y + SETTING_ROW_H,
                    DETAIL_CONTENT_W, choiceVisibleRows(choice) * CHOICE_ROW_H + 4)) {
                return "choice" + (int) Math.floor((y - placement.y - SETTING_ROW_H - 2 + choiceScroll) / CHOICE_ROW_H);
            }
            if (setting instanceof ColorSetting && inColorControl(x, y, placement.y)) return "color";
        }
        return null;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (AllBotsShow.playing()) {
            AllBotsShow.skip();
            return true;
        }
        if (BotTutorial.playing()) {
            if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) BotTutorial.click((float) event.x(), (float) event.y());
            return true;
        }
        Object target = orbitHome && event.button() == InputConstants.MOUSE_BUTTON_LEFT
                ? hoverTarget((float) event.x(), (float) event.y()) : null;
        sounded = false;
        if (target != null && !(target instanceof Module)) UiFx.tap(event.x(), event.y());
        boolean handled = handleClick(event, doubleClick);
        // Controls without a sound of their own get the plain click.
        if (target != null && !sounded) sound(SaturnSounds.CLICK);
        return handled;
    }

    private boolean handleClick(MouseButtonEvent event, boolean doubleClick) {
        if (closing) return true;
        float x = localX(event.x());
        float y = localY(event.y());
        int button = event.button();
        if (orbitHome) {
            if (orbitClosing) return true;
            float mx=(float)event.x(),my=(float)event.y(),size=orbitSize();
            boolean left = button == InputConstants.MOUSE_BUTTON_LEFT;
            boolean right = button == InputConstants.MOUSE_BUTTON_RIGHT;
            orbitCursor = -1;
            if (finishInputWithClick(mx, my, button)) return true;
            if (orbitCategory >= 0) {
                if (left && clickOrbitCode(mx, my)) return true;
                if (left) {
                    for (int i = 0; i < 3; i++) {
                        float[] b = orbitHeaderButton(i);
                        if (!inside(mx, my, b[0], b[1], b[2], b[3])) continue;
                        if (i == 0) leaveOrbitCategory();
                        else enterOrbitCategory(Math.floorMod(orbitCategory + (i == 1 ? -1 : 1), ORBIT_NAMES.length));
                        return true;
                    }
                    float[] chip = orbitActiveChip();
                    if (inside(mx, my, chip[0], chip[1], chip[2], chip[3])) {
                        boolean show = !activeOnly;
                        // Friends and configs have no module list to filter.
                        if (orbitFriendsView() || orbitPageView()) enterOrbitCategory(0);
                        clearSearch();
                        activeOnly = show;
                        sound(SaturnSounds.TAB);
                        return true;
                    }
                    int group = orbitGroupAt(mx, my);
                    if (group >= 0) {
                        CombatGroup picked = group == 0 ? null : CombatGroup.values()[group - 1];
                        combatGroup = picked == combatGroup ? null : picked;
                        orbitScroll = orbitTarget = 0;
                        orbitOpenTime = 0;
                        searching = false;
                        sound(SaturnSounds.TAB);
                        return true;
                    }
                }
                if (orbitDetail != null && inside(mx, my, orbitPanelX(), orbitPanelY(),
                        ORBIT_DETAIL_W * orbitScale(), orbitCardH())) {
                    float s = orbitDetailScale();
                    float dmx = (mx - orbitPanelX()) / s + DETAIL_X;
                    float dmy = (my - orbitPanelY()) / s + DETAIL_Y;
                    searching = false;
                    if (right) {
                        resetSettingAt(orbitDetail, dmx, dmy);
                    } else if (left && inside(dmx, dmy, DETAIL_CLOSE[0], DETAIL_CLOSE[1], DETAIL_CLOSE[2], DETAIL_CLOSE[3])) {
                        closeOrbitDetail();
                    } else if (left && inside(dmx, dmy, DETAIL_TOGGLE[0], DETAIL_TOGGLE[1], DETAIL_TOGGLE[2], DETAIL_TOGGLE[3])) {
                        toggleModule(orbitDetail);
                        switchFx(orbitDetail, orbitPanelX() + (DETAIL_TOGGLE[0] + 21 - DETAIL_X) * s, orbitPanelY() + (DETAIL_TOGGLE[1] + 12 - DETAIL_Y) * s);
                    } else if (left && overReset(dmx, dmy)) {
                        resetAll(orbitDetail);
                    } else if (left) {
                        clickSetting(orbitDetail, dmx, dmy);
                    }
                    return true;
                } else if (orbitConfigView() && overPanels(mx, my)) {
                    configPanel.mouseClicked(mx, my, button);
                    return true;
                } else if (orbitKeybindsView() && overPanels(mx, my)) {
                    if (left) keybindsPage.click(mx, my);
                    return true;
                } else if (orbitStatsView() && overPanels(mx, my)) {
                    if (left) statsPage.click(mx, my);
                    return true;
                } else if (orbitBotsView() && overPanels(mx, my)) {
                    if (left) botsPage.click(mx, my);
                    else if (right) botsPage.reset(mx, my);
                    return true;
                } else if (orbitThemesView() && overPanels(mx, my)) {
                    if (left) themePage.click(mx, my);
                    return true;
                } else if (!orbitPageView() && left && clickOrbitSearch(mx, my)) {
                    return true;
                } else if (orbitFriendsView()) {
                    if (inside(mx, my, orbitContentX(), orbitBodyY(), orbitContentW(), orbitBodyH())) {
                        List<String> friends = orbitFriends();
                        for (int i = 0; left && i < friends.size(); i++) {
                            float[] remove = orbitFriendRemoveRect(i);
                            if (inside(mx, my, remove[0], remove[1], remove[2], remove[3])) {
                                SaturnClient.FRIENDS.removeName(friends.get(i));
                                sound(SaturnSounds.TOGGLE_OFF);
                                break;
                            }
                        }
                        return true;
                    }
                } else if (left || right || button == InputConstants.MOUSE_BUTTON_MIDDLE) {
                    int cell = orbitCellAt(mx, my);
                    List<Module> modules = orbitModules();
                    if (cell >= 0 && cell < modules.size()) {
                        Module module = modules.get(cell);
                        float[] gear = orbitGearRect(orbitCellRect(cell)), star = orbitStarRect(orbitCellRect(cell));
                        if (button == InputConstants.MOUSE_BUTTON_MIDDLE) {
                            searching = false;
                            binding = module.bind();
                            capturedBindKey = -1;
                            sound(SaturnSounds.CLICK);
                        } else if (right || inside(mx, my, gear[0], gear[1], gear[2], gear[3])) {
                            if (module == orbitDetail) closeOrbitDetail();
                            else openOrbitDetail(module);
                        } else if (!module.locked() && inside(mx, my, star[0], star[1], star[2], star[3])) {
                            toggleFavorite(module);
                        } else {
                            toggleModule(module);
                            float[] row = orbitCellRect(cell);
                            switchFx(module, row[0] + row[2] - 29 * orbitScale(), row[1] + row[3] / 2);
                            if (cell < orbitRowPop.length) {
                                orbitRowPop[cell] = 1;
                                orbitRippleX[cell] = mx;
                                orbitRippleY[cell] = my;
                            }
                        }
                        return true;
                    }
                }
                configPanel.unfocus();
                // Empty space on the panels must not reach the planet behind them.
                if (overPanels(mx, my)) return true;
                if (left && clickOrbitTheme(mx, my)) return true;
                if (orbitRingFade > 0.2f) {
                    int tile = orbitTileAt(mx, my);
                    if (left && tile >= 0) {
                        enterOrbitCategory(tile); return true;
                    }
                }
                int nav = orbitNavAt(mx, my);
                if (left && nav >= 0) clickOrbitNav(nav);
                return true;
            }
            if (!left) return true;
            int tile = orbitTileAt(mx, my);
            if (tile >= 0) {
                enterOrbitCategory(tile); return true;
            }
            if (clickOrbitTheme(mx, my)) return true;
            int nav = orbitNavAt(mx, my);
            if (nav >= 0) clickOrbitNav(nav);
            else if (my > height * .92f) startOrbitSearch();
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
            // Minecraft 26.3 mouse buttons already start at 1, like the bind encoding.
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
                toggleModule(module);
            }
            return true;
        }

        Module module = selectedModule();
        if (module != null && left && clickSetting(module, x, y)) {
            return true;
        }
        return false;
    }

    /** Opens a searchable list if needed and puts the cursor in its search field. */
    private void startOrbitSearch() {
        // The wide pages have no search field, so search from the first module category instead.
        if (orbitCategory < 0 || orbitPageView()) {
            Category category = categoryAtRail(ORBIT_RAIL[orbitSelected]);
            enterOrbitCategory(category == Category.CONFIG || category == Category.KEYBINDS || category == Category.BOTS || category == Category.STATS || category == Category.THEMES ? 0 : orbitSelected);
        }
        searching = true;
        orbitCursor = -1;
    }

    private boolean clickOrbitTheme(float mx, float my) {
        int picked = orbitThemeAt(mx, my);
        ModeSetting setting = themeSetting();
        if (picked < 0 || setting == null) return false;
        int presets = Theme.presets();
        if (picked == themeDots() - 1) {
            sound(SaturnSounds.CLICK);
            for (int i = 0; i < ORBIT_RAIL.length; i++) {
                if (categoryAtRail(ORBIT_RAIL[i]) == Category.THEMES && !(orbitCategory == i && orbitThemesView())) enterOrbitCategory(i);
            }
            themePage.create();
            return true;
        }
        UserTheme own = picked >= presets ? UserThemes.all().get(picked - presets) : null;
        if (own != null ? !UserThemes.inUse(own) : Theme.values()[picked] != owner.theme()) {
            float[] dot = orbitThemeDot(picked);
            rippleX = dot[0];
            rippleY = dot[1];
            rippleTime = 0;
        }
        if (own != null) UserThemes.use(own);
        else setting.selectChoice(Theme.values()[picked].title);
        sound(SaturnSounds.CLICK);
        return true;
    }

    private boolean clickOrbitSearch(float mx, float my) {
        float[] search = orbitSearchRect();
        if (!inside(mx, my, search[0], search[1], search[2], search[3])) {
            searching = false;
            return false;
        }
        boolean clear = !query.isEmpty() && mx > search[0] + search[2] - 48 * orbitScale();
        if (clear) clearSearch();
        searching = true;
        return true;
    }

    /**
     * Ends an active bind or typed value with this click. Returns true when the click was used up:
     * by the bind, or by moving the caret inside the open field.
     */
    private boolean finishInputWithClick(float mx, float my, int button) {
        float s = orbitDetailScale();
        float x = (mx - orbitPanelX()) / s + DETAIL_X;
        float y = (my - orbitPanelY()) / s + DETAIL_Y;
        if (binding != null) {
            BindSetting target = binding;
            binding = null;
            capturedBindKey = -1;
            // On the Keybinds page a drawn key can be clicked instead of pressed.
            int drawn = orbitCategory >= 0 && orbitKeybindsView() && button == InputConstants.MOUSE_BUTTON_LEFT ? keybindsPage.keyAt(mx, my) : -1;
            if (drawn != -1) {
                target.bind(drawn);
                sound(SaturnSounds.KEY_LATCH);
                return true;
            }
            // Left click only binds on the field itself; anywhere else it cancels.
            boolean onField = orbitCategory >= 0 && orbitBotsView() && String.valueOf(botsPage.targetAt(mx, my)).endsWith("-key");
            for (Placement placement : placements(orbitDetail)) {
                onField |= placement.setting() == target
                        && inside(x, y, DETAIL_RIGHT - 140, placement.y + 8, 140, 26);
            }
            if (button != InputConstants.MOUSE_BUTTON_LEFT || onField) {
                target.bindMouse(button);
                sound(SaturnSounds.KEY_LATCH);
            }
            return true;
        }
        if (editingSlider == null && editingText == null) return false;
        if (inside(x, y, sliderInputLeft - 4, sliderInputCenterY - 10,
                sliderInputRight - sliderInputLeft + 8, 20)) {
            sliderCaret = editingText != null ? textCaretAt(x) : caretAt(sliderText, x - sliderInputLeft);
            sliderEditedAt = System.nanoTime();
            return true;
        }
        stopEditingSlider(true);
        stopEditingText(true);
        return false;
    }

    private boolean clickSetting(Module module, float x, float y) {
        if (!inside(x, y, DETAIL_LEFT - 4, settingsTop(),
                DETAIL_CONTENT_W + 8, settingsBottom() - settingsTop())) return false;
        for (Placement placement : placements(module)) {
            Setting<?> setting = placement.setting();
            float rowY = placement.y;
            // The viewport was checked above, so rows cut off by its edge stay clickable.
            if (inside(x, y, DETAIL_LEFT - 4, rowY, DETAIL_CONTENT_W + 8, SETTING_ROW_H)) {
                clickSettingRow(setting, rowY, x, y);
                if (setting == expanded) revealExpanded(module);
                return true;
            }
            if (setting == expanded) {
                if (setting instanceof ChoiceSetting choice
                        && inside(x, y, DETAIL_LEFT, rowY + SETTING_ROW_H,
                        DETAIL_CONTENT_W, choiceVisibleRows(choice) * CHOICE_ROW_H + 4)) {
                    int index = (int) Math.floor((y - rowY - SETTING_ROW_H - 2 + choiceScroll) / CHOICE_ROW_H);
                    if (index >= 0 && index < choice.choices().size()) {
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
        if (setting instanceof ChoiceSetting choice) {
            if (expanded == setting) {
                expanded = null;
                sound(SaturnSounds.TAB, .85f);
                return;
            }
            expanded = setting;
            sound(SaturnSounds.TAB, 1.12f);
            // Open with the selected choice centered so long lists (themes) start in view.
            int selected = Math.max(0, choice.choices().indexOf(choice.selectedChoice()));
            int shown = choiceVisibleRows(choice);
            float reveal = (selected - shown / 2f + .5f) * CHOICE_ROW_H;
            choiceScrollTarget = Math.clamp(reveal, 0, maxChoiceScroll(choice));
            choiceScroll = choiceScrollTarget;
            return;
        }
        if (setting instanceof ColorSetting) {
            expanded = expanded == setting ? null : setting;
            sound(SaturnSounds.TAB, expanded == null ? .85f : 1.12f);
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
            sound(booleanSetting.get() ? SaturnSounds.TOGGLE_ON : SaturnSounds.TOGGLE_OFF);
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
        sound(SaturnSounds.SLIDER);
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
        sound(SaturnSounds.SLIDER);
        editingText = setting;
        sliderText = setting.get();
        sliderInputLeft = DETAIL_RIGHT - textFieldWidth(setting);
        sliderInputRight = DETAIL_RIGHT;
        sliderInputCenterY = 0;
        sliderCaret = sliderText.length();
        sliderCaret = textCaretAt(clickX);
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

    /** First character shown in the text box, so the caret stays visible in long values. */
    private int textWindowStart() {
        int start = 0;
        while (start < sliderCaret
                && measureText.measure(sliderText.substring(start, sliderCaret), SETTING_FONT).width() > textFieldWidth(editingText) - 22) start++;
        return start;
    }

    private int textCaretAt(float x) {
        int start = textWindowStart();
        return start + caretAt(sliderText.substring(start), x - (DETAIL_RIGHT - textFieldWidth(editingText) + 10));
    }

    /** A text field takes the room its name leaves, so that a command or a chain of actions can be read. */
    private float textFieldWidth(StringSetting setting) {
        float name = measureText.measure(setting.label(), SETTING_FONT).width();
        return Math.clamp(DETAIL_CONTENT_W - name - 18, 140, DETAIL_CONTENT_W * .72f);
    }

    private static boolean canReset(Setting<?> setting) {
        return !(setting instanceof ActionSetting) && !(setting instanceof BindSetting);
    }

    private void resetSetting(Setting<?> setting) {
        if (setting instanceof BindSetting bind) {
            // The menu's own key goes back to Right Shift: clearing it would lock the player out.
            bind.bind(bind == owner.bind() ? InputConstants.KEY_RSHIFT : -1);
        } else if (canReset(setting)) {
            setting.reset();
        } else {
            return;
        }
        sound(SaturnSounds.SLIDER);
    }

    /** Right-click on a settings row puts its default back. */
    private boolean resetSettingAt(Module module, float x, float y) {
        if (!inside(x, y, DETAIL_LEFT - 4, settingsTop(),
                DETAIL_CONTENT_W + 8, settingsBottom() - settingsTop())) return false;
        for (Placement placement : placements(module)) {
            if (inside(x, y, DETAIL_LEFT - 4, placement.y, DETAIL_CONTENT_W + 8, SETTING_ROW_H)) {
                resetSetting(placement.setting());
                return true;
            }
        }
        return false;
    }

    /** Scrolls just enough to show an editor that opened below the visible area. */
    private void revealExpanded(Module module) {
        for (Placement placement : placements(module)) {
            if (placement.setting() != expanded) continue;
            float top = placement.y + settingsScroll - settingsTop();
            float bottom = top + placement.height - (settingsBottom() - settingsTop());
            settingsTarget = Math.clamp(Math.min(top, Math.max(settingsTarget, bottom)), 0, maxSettingsScroll());
            return;
        }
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
            UiSounds.slide(draggedSlider, fraction);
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
        if (botsPage.dragging()) {
            botsPage.drag((float) event.x(), (float) event.y());
            return true;
        }
        if (themePage.dragging()) return true;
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
        boolean handled = dragging != null || botsPage.dragging() || themePage.dragging();
        botsPage.release();
        themePage.release();
        releaseDrags();
        return handled || super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        if (closing || AllBotsShow.playing() || BotTutorial.playing()) return true;
        if (orbitHome) {
            if (orbitClosing) return true;
            orbitCursor = -1;
            if (orbitCategory >= 0) {
                float s = orbitScale();
                if (orbitDetail != null && mouseX >= orbitPanelX()) {
                    // Wheel inside an expanded dropdown scrolls the dropdown, not the list.
                    float dmx = ((float) mouseX - orbitPanelX()) / orbitDetailScale() + DETAIL_X;
                    float dmy = ((float) mouseY - orbitPanelY()) / orbitDetailScale() + DETAIL_Y;
                    float[] drop = choiceDropdownRect(orbitDetail);
                    if (drop != null && expanded instanceof ChoiceSetting choice
                            && inside(dmx, dmy, drop[0], drop[1], drop[2], drop[3])) {
                        choiceScrollTarget = Math.clamp(choiceScrollTarget - (float) vertical * CHOICE_ROW_H,
                                0, maxChoiceScroll(choice));
                        return true;
                    }
                    settingsTarget = Math.clamp(settingsTarget - (float) vertical * SETTING_ROW_H,
                            0, maxSettingsScroll());
                } else if (orbitConfigView()) {
                    configPanel.mouseScrolled((float) mouseX, (float) mouseY, vertical);
                } else if (orbitKeybindsView()) {
                    keybindsPage.scroll(vertical);
                } else if (orbitStatsView()) {
                    statsPage.scroll((float) mouseX, (float) mouseY, vertical);
                } else if (orbitBotsView()) {
                    botsPage.scroll(vertical);
                } else if (orbitThemesView()) {
                    themePage.scroll(vertical);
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
        float[] drop = choiceDropdownRect(module);
        if (drop != null && expanded instanceof ChoiceSetting choice
                && inside(x, y, drop[0], drop[1], drop[2], drop[3])) {
            choiceScrollTarget = Math.clamp(choiceScrollTarget - (float) vertical * CHOICE_ROW_H,
                    0, maxChoiceScroll(choice));
            return true;
        }
        if (module != null && inside(x, y, DETAIL_LEFT, settingsTop(),
                DETAIL_CONTENT_W, settingsBottom() - settingsTop())) {
            settingsTarget = Math.clamp(settingsTarget - (float) vertical * SETTING_ROW_H,
                    0, maxSettingsScroll());
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, horizontal, vertical);
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        if (closing || AllBotsShow.playing() || BotTutorial.playing() || binding != null || capturedBindKey != -1) return true;
        int codepoint = event.codepoint();
        if (botsPage.typing()) {
            botsPage.type(codepoint);
            return true;
        }
        if (editingText != null) {
            if (codepoint >= 32 && codepoint < 127 && sliderText.length() < TEXT_MAX) {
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
        if (themePage.typing()) return themePage.type(event);
        if (codeFocused) {
            if (codepoint > 32 && codepoint < 127) addCode(String.valueOf((char) codepoint));
            return true;
        }
        if (searching) {
            if (swallowSearchKey) {
                swallowSearchKey = false;
                if (codepoint == 'f' || codepoint == 'F') return true;
            }
            if (query.length() < 42 && codepoint >= 32 && codepoint < 127) {
                query += (char) codepoint;
                orbitCursor = -1;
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
        if (AllBotsShow.playing()) {
            AllBotsShow.skip();
            return true;
        }
        if (BotTutorial.playing()) {
            if (key == InputConstants.KEY_ESCAPE) BotTutorial.stop();
            return true;
        }
        if (botsPage.typing()) {
            botsPage.key(key, event.hasControlDown());
            return true;
        }
        if (codeFocused) {
            if (key == InputConstants.KEY_ESCAPE) {
                codeText = "";
                blurCode();
            } else if (key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER) {
                enterCode();
            } else if (key == InputConstants.KEY_BACKSPACE && !codeText.isEmpty()) {
                codeText = event.hasControlDown() ? "" : codeText.substring(0, codeText.length() - 1);
            } else if (key == InputConstants.KEY_V && event.hasControlDown()) {
                pasteCode();
            }
            return true;
        }
        if (searching) {
            if (key == InputConstants.KEY_ESCAPE) {
                clearSearch();
                selected = firstVisible();
            } else if (key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER) {
                String friend = friendToAdd();
                if (friend != null) {
                    if (SaturnClient.FRIENDS.addName(friend)) sound(SaturnSounds.TOGGLE_ON);
                    clearSearch();
                } else if (orbitCursor >= 0) {
                    toggleOrbitCursor();
                } else {
                    // Keep the results and move on to browsing them.
                    searching = false;
                    moveOrbitCursor(1);
                }
            } else if (key == InputConstants.KEY_DOWN) {
                moveOrbitCursor(1);
            } else if (key == InputConstants.KEY_UP) {
                moveOrbitCursor(-1);
            } else if (key == InputConstants.KEY_TAB && orbitCursorModule() != null) {
                openOrbitDetail(orbitCursorModule());
            } else if (key == InputConstants.KEY_V && event.hasControlDown()) {
                String pasted = minecraft.keyboardHandler.getClipboard().replaceAll("[\\p{Cntrl}]", " ").strip();
                query = (query + pasted).substring(0, Math.min(40, query.length() + pasted.length()));
                orbitCursor = -1;
                orbitTarget = orbitScroll = 0;
            } else if (key == InputConstants.KEY_BACKSPACE && !query.isEmpty()) {
                query = event.hasControlDown() ? "" : query.substring(0, query.length() - 1);
                orbitCursor = -1;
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
            } else if (key == InputConstants.KEY_V && event.hasControlDown()) {
                String pasted = minecraft.keyboardHandler.getClipboard().replaceAll("[^ -~]+", " ").strip();
                pasted = pasted.substring(0, Math.min(pasted.length(), TEXT_MAX - Math.min(TEXT_MAX, sliderText.length())));
                sliderText = sliderText.substring(0, sliderCaret) + pasted + sliderText.substring(sliderCaret);
                sliderCaret += pasted.length();
                sliderEditedAt = System.nanoTime();
            } else if (key == InputConstants.KEY_C && event.hasControlDown()) {
                minecraft.keyboardHandler.setClipboard(sliderText);
            } else if (key == InputConstants.KEY_BACKSPACE && sliderCaret > 0 && event.hasControlDown()) {
                int from = sliderText.substring(0, sliderCaret).stripTrailing().lastIndexOf(' ') + 1;
                sliderText = sliderText.substring(0, from) + sliderText.substring(sliderCaret);
                sliderCaret = from;
                sliderEditedAt = System.nanoTime();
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
            sound(SaturnSounds.KEY_LATCH);
            boolean clear = key == InputConstants.KEY_ESCAPE || key == InputConstants.KEY_BACKSPACE;
            // The menu's own key can be changed but not removed.
            if (!clear || binding != owner.bind()) binding.bind(clear ? -1 : key);
            binding = null;
            return true;
        }
        if (themePage.typing()) {
            themePage.key(event);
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
            if (orbitClosing && key != InputConstants.KEY_ESCAPE) return true;
            if(key==InputConstants.KEY_ESCAPE) {
                if (orbitDetail != null) closeOrbitDetail();
                else if (orbitCategory >= 0 && searchActive()) clearSearch();
                else if (orbitCategory >= 0 && activeOnly) activeOnly = false;
                else if (orbitKeybindsView() && keybindsPage.showAll()) sound(SaturnSounds.CLICK);
                else if (orbitCategory >= 0 && orbitBotsView() && botsPage.back()) sound(SaturnSounds.CLICK);
                else if (orbitThemesView() && themePage.back()) sound(SaturnSounds.CLICK);
                else if (orbitCategory >= 0) leaveOrbitCategory();
                else closeMenu();
            }
            else if(key==InputConstants.KEY_F) {
                startOrbitSearch();
                swallowSearchKey = !event.hasControlDown();
            }
            else if(key==InputConstants.KEY_H) owner.openHudEditor();
            else if (orbitCategory < 0 && (key==InputConstants.KEY_RIGHT || key==InputConstants.KEY_D)) rotateOrbit(1);
            else if (orbitCategory < 0 && (key==InputConstants.KEY_LEFT || key==InputConstants.KEY_A)) rotateOrbit(-1);
            else if (orbitCategory < 0 && (key==InputConstants.KEY_RETURN || key==InputConstants.KEY_SPACE))
                enterOrbitCategory(orbitSelected);
            else if (orbitCategory >= 0 && orbitBotsView()) {
                if (key == InputConstants.KEY_RIGHT) botsPage.step(1);
                else if (key == InputConstants.KEY_LEFT) botsPage.step(-1);
                else if (key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER) botsPage.power();
                else if (key == InputConstants.KEY_TAB) botsPage.settings();
            }
            else if (orbitCategory >= 0) {
                if (key == InputConstants.KEY_DOWN) moveOrbitCursor(1);
                else if (key == InputConstants.KEY_UP) moveOrbitCursor(-1);
                else if (key == InputConstants.KEY_RIGHT) enterOrbitCategory((orbitCategory + 1) % ORBIT_NAMES.length);
                else if (key == InputConstants.KEY_LEFT) enterOrbitCategory(Math.floorMod(orbitCategory - 1, ORBIT_NAMES.length));
                else if (key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER) toggleOrbitCursor();
                else if (key == InputConstants.KEY_TAB && orbitCursorModule() != null) openOrbitDetail(orbitCursorModule());
            }
            return true;
        }
        switch (key) {
            case InputConstants.KEY_ESCAPE -> { orbitHome=true; query=""; searching=false; }
            case InputConstants.KEY_H -> owner.openHudEditor();
            case InputConstants.KEY_F -> searching = true;
            case InputConstants.KEY_UP -> stepSelection(-1);
            case InputConstants.KEY_DOWN -> stepSelection(1);
            case InputConstants.KEY_RETURN, InputConstants.KEY_NUMPADENTER -> {
                if (selected != null) toggleModule(selected);
            }
            default -> {
                return super.keyPressed(event);
            }
        }
        return true;
    }

    private Module orbitCursorModule() {
        if (orbitPageView() || orbitFriendsView()) return null;
        List<Module> modules = orbitModules();
        return orbitCursor >= 0 && orbitCursor < modules.size() ? modules.get(orbitCursor) : null;
    }

    /** Moves the keyboard highlight and scrolls the list just enough to keep it in view. */
    private void moveOrbitCursor(int direction) {
        if (orbitPageView() || orbitFriendsView()) return;
        int count = orbitModules().size();
        if (count == 0) return;
        orbitCursor = orbitCursor < 0 ? 0 : Math.clamp(orbitCursor + direction, 0, count - 1);
        float s = orbitScale();
        float top = orbitCursor * (ORBIT_CELL_H + ORBIT_CELL_GAP) * s;
        float bottom = top + (ORBIT_CELL_H + ORBIT_CELL_GAP) * s + 10 * s - orbitBodyH();
        orbitTarget = Math.clamp(Math.min(top, Math.max(orbitTarget, bottom)), 0, maxOrbitScroll());
    }

    private void toggleOrbitCursor() {
        Module module = orbitCursorModule();
        if (module == null) return;
        toggleModule(module);
        if (orbitCursor < orbitRowPop.length) {
            orbitRowPop[orbitCursor] = 1;
            orbitRippleX[orbitCursor] = orbitRippleY[orbitCursor] = 0;
        }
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
        if (event.key() == InputConstants.KEY_F) swallowSearchKey = false;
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

    /** Pictures can be dropped on the window for the background of an own theme. */
    @Override
    public void onFilesDrop(List<java.nio.file.Path> files) {
        if (!closing && orbitHome && orbitThemesView()) themePage.drop(files);
    }

    @Override
    public void onClose() {
        if (!open || closing) return;
        themePage.leave();
        closing = true;
        releaseDrags();
        binding = null;
        expanded = null;
        searching = false;
        stopEditingSlider(false);
        stopEditingText(false);
        configPanel.unfocus();
        if (owner != null) owner.setEnabled(false);
        sound(SaturnSounds.PANEL_CLOSE);
    }

    private void closeMenu() {
        onClose();
        // Otherwise the planet flies off first; that takes a sixth of a second.
        if (owner.reduceMotion() && minecraft.gui.screen() == this) finishClose();
    }

    private void finishClose() {
        if (minecraft.gui.screen() == this) {
            minecraft.gui.setScreen(returnTo);
        }
        returnTo = null;
    }

    @Override
    public void removed() {
        BotTutorial.stop();
        AllBotsShow.stop();
        blurCode();
        codeText = "";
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
        return searching || codeFocused || binding != null || capturedBindKey != -1 || editingSlider != null
                || editingText != null || botsPage.typing() || configPanel.focused()
                || themePage != null && themePage.typing();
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
