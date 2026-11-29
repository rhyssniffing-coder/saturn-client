package dev.saturnclient.gui.fc27;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.gui.screens.ConfigPanel;
import dev.saturnclient.gui.screens.HudEditorScreen;
import dev.saturnclient.renderer.Renderer2D;
import dev.saturnclient.renderer.SaturnStyle;
import dev.saturnclient.settings.BindSetting;
import dev.saturnclient.settings.ColorSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.settings.Setting;
import dev.saturnclient.systems.modules.Category;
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
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Saturn Client menu using the adapted FC27 layout, typography, and visual language. */
public final class FcScreen extends Screen {
    private static final float LEFT = 100;
    private static final float LIST_TOP = 210;
    private static final float LIST_WIDTH = 832;
    private static final float ROW = 84;
    private static final float LIST_BOTTOM = 966;
    private static final float DETAIL_X = 1000;
    private static final float DETAIL_W = 625;
    private static final float SETTINGS_TOP = 478;
    private static final float SETTINGS_BOTTOM = 898;
    private static final float[] TAB_WIDTHS = {168, 165, 176, 150, 168, 158, 158};
    private static final float COLOR_FIELD_X = 1230;
    private static final float COLOR_FIELD_W = 300;
    private static final float COLOR_FIELD_H = 90;
    private static final float COLOR_FIELD_OFFSET = 6;
    private static final float HUE_BAR_OFFSET = 104;
    private static final float HUE_BAR_H = 10;
    private static final float COLOR_EDITOR_H = 126;

    private final ModuleManager manager;
    private final ClickGuiModule owner;
    private final FcCatalog catalog;
    private final FcMenuState menu;
    private final FcInk ink = new FcInk();
    private final FcType body;
    private final FcType medium;
    private final FcType label;
    private final FcType headings;
    private final Map<FcModule, Float> selection = new IdentityHashMap<>();
    private final Map<FcModule, Float> hover = new IdentityHashMap<>();
    private final Map<String, Float> switches = new HashMap<>();

    private Renderer2D renderer;
    private Screen returnTo;
    private FcModule previous;
    private ConfigPanel configPanel;
    private Setting<?> dragging;
    private Setting<?> expanded;
    private BindSetting binding;
    private IntSetting editingSlider;
    private String sliderText = "";
    private int sliderCaret;
    private long sliderEditedAt;
    private float sliderInputLeft;
    private float sliderInputRight;
    private float sliderInputCenterY;
    private float dragRowY;
    private float zoom = 1;
    private float opacity;
    private float detailOpacity = 1;
    private float listScroll;
    private float listTarget;
    private float settingsScroll;
    private float settingsTarget;
    private float settingsHeight;
    private long lastFrame = System.nanoTime();
    private int capturedBindKey = -1;
    private boolean open = true;
    private boolean closing;
    private boolean searching;
    private boolean details = true;
    private boolean draggingHue;

    public FcScreen(ModuleManager manager, ClickGuiModule owner) {
        super(Component.literal("Saturn Client Menu"));
        this.manager = manager;
        this.owner = owner;
        catalog = new FcCatalog(manager);
        menu = new FcMenuState(catalog);
        body = new FcType(ink, "body");
        medium = new FcType(ink, "medium");
        label = new FcType(ink, "label");
        headings = new FcType(ink, "heading");
        revealSelection();
    }

    public float scale() {
        return Math.min(width / 2000f, height / 1125f) * zoom;
    }

    public float originX() {
        return (width - 2000 * scale()) / 2;
    }

    public float originY() {
        return (height - 1125 * scale()) / 2;
    }

    private float localX(double x) {
        return (float) ((x - originX()) / scale());
    }

    private float localY(double y) {
        return (float) ((y - originY()) / scale());
    }

    private static boolean inside(float x, float y, float bx, float by, float bw, float bh) {
        return x >= bx && x < bx + bw && y >= by && y < by + bh;
    }

    private float tabStart(int index) {
        float x = 226;
        for (int i = 0; i < index; i++) {
            x += tabWidth(i);
        }
        return x;
    }

    private float tabWidth(int index) {
        return index < TAB_WIDTHS.length ? TAB_WIDTHS[index] : 150;
    }

    @Override
    protected void init() {
        super.init();
        // The same screen instance is reused every time the menu opens. Without resetting this,
        // onClose() silently ignored ESC after the first close.
        open = true;
        closing = false;
        dragging = null;
        expanded = null;
        binding = null;
        capturedBindKey = -1;
        draggingHue = false;
        searching = false;
        details = true;
        zoom = 1;
        listTarget = 0;
        listScroll = 0;
        settingsTarget = 0;
        settingsScroll = 0;
        settingsHeight = 0;
        stopEditingSlider(false);
        if (configPanel != null) {
            configPanel.unfocus();
        }
        menu.filter(FcMenuState.Filter.ALL);
        menu.query("");
        opacity = 0;
        detailOpacity = 1;
        if (configPanel == null) {
            configPanel = new ConfigPanel(minecraft);
        } else {
            configPanel.refresh();
            configPanel.resetClock();
        }
        menu.refresh();
        revealSelection();
        previous = null;
        selectionChanged();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return true;
    }

    @Override
    public void onClose() {
        if (!open || closing) {
            return;
        }
        closing = true;
        dragging = null;
        expanded = null;
        binding = null;
        draggingHue = false;
        searching = false;
        stopEditingSlider(false);
        if (configPanel != null) {
            configPanel.unfocus();
        }
        if (owner != null) {
            owner.setEnabled(false);
        }
    }

    private void closeMenu() {
        if (!open || closing) {
            return;
        }
        onClose();
        if (minecraft.gui.screen() == this) {
            finishClose();
        }
    }

    @Override
    public void tick() {
        super.tick();
        if (closing && opacity < 0.015f) {
            finishClose();
        }
    }

    @Override
    public void removed() {
        dragging = null;
        expanded = null;
        binding = null;
        capturedBindKey = -1;
        draggingHue = false;
        searching = false;
        stopEditingSlider(false);
        if (configPanel != null) {
            configPanel.unfocus();
        }
        if (owner != null && open) {
            owner.setEnabled(false);
        }
        open = false;
        closing = false;
        opacity = 0;
        super.removed();
    }

    private void finishClose() {
        if (minecraft.gui.screen() == this) {
            minecraft.gui.setScreen(returnTo);
        }
        returnTo = null;
    }

    public boolean isOpen() {
        return open;
    }

    public boolean isBinding() {
        return binding != null;
    }

    public boolean isTyping() {
        return searching || binding != null || capturedBindKey != -1 || editingSlider != null
                || menu.category() == Category.CONFIG && configPanel != null && configPanel.focused();
    }

    public boolean reopen() {
        if (!open) {
            return false;
        }
        closing = false;
        return true;
    }

    public void returnTo(Screen screen) {
        returnTo = screen;
    }

    public Screen returnTo() {
        return returnTo;
    }

    /** Closes without restoring a previous screen; used when swapping menu styles. */
    public void closeNow() {
        if (!open || closing) {
            return;
        }
        open = false;
        closing = false;
        returnTo = null;
        dragging = null;
        expanded = null;
        binding = null;
        capturedBindKey = -1;
        draggingHue = false;
        stopEditingSlider(false);
        searching = false;
        if (configPanel != null) {
            configPanel.unfocus();
        }
    }

    public void cleanViewBackground(Screen screen) {
    }

    public void carryWindow() {
    }

    public void tickClosedAnimations() {
    }

    public void openHudEditor() {
        stopEditingSlider(false);
        if (configPanel != null) {
            configPanel.unfocus();
        }
        Screen current = minecraft.gui.screen();
        Screen behind = current == this ? returnTo : current;
        minecraft.gui.setScreen(new HudEditorScreen(manager, owner::accentColor, behind, false));
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        Screen behind = returnTo;
        if (behind == null || behind == this || behind instanceof FcScreen || behind instanceof HudEditorScreen) {
            return;
        }
        behind.extractBackground(graphics, -1, -1, partialTick);
        graphics.nextStratum();
        behind.extractRenderState(graphics, -1, -1, partialTick);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        long now = System.nanoTime();
        double dt = Math.min(0.05, (now - lastFrame) / 1e9);
        lastFrame = now;
        opacity = FcMenuState.approach(opacity, closing ? 0 : 1, closing ? 30 : 24, dt);
        if (closing && opacity < 0.015f) {
            finishClose();
            return;
        }

        selectionChanged();
        detailOpacity = FcMenuState.approach(detailOpacity, 1, 26, dt);
        List<FcModule> modules = menu.visible();
        listTarget = Math.clamp(listTarget, 0, Math.max(0, modules.size() * ROW - LIST_BOTTOM + LIST_TOP));
        listScroll = FcMenuState.approach(listScroll, listTarget, 22, dt);
        if (Math.abs(listScroll - listTarget) < 0.05f) {
            listScroll = listTarget;
        }
        settingsHeight = calculateSettingsHeight();
        settingsTarget = Math.clamp(settingsTarget, 0, Math.max(0, settingsHeight - SETTINGS_BOTTOM + SETTINGS_TOP));
        settingsScroll = FcMenuState.approach(settingsScroll, settingsTarget, 22, dt);
        if (Math.abs(settingsScroll - settingsTarget) < 0.05f) {
            settingsScroll = settingsTarget;
        }

        graphics.nextStratum();
        try (Renderer2D created = new Renderer2D(graphics)) {
            renderer = created;
            ink.begin(renderer);
            renderer.opacity(opacity);
            // Opaque themed base: the ambience image and the blurred scene are only layers over it.
            ink.rect(0, 0, graphics.guiWidth(), graphics.guiHeight(), SaturnStyle.menuBackdrop());
            renderer.blur.backdrop(renderer, 0, 0, graphics.guiWidth(), graphics.guiHeight(), 4, 3,
                    SaturnStyle.menuBackdrop());

            graphics.pose().pushMatrix();
            try {
                graphics.pose().translate(originX(), originY());
                graphics.pose().scale(scale(), scale());
                float mx = localX(mouseX);
                float my = localY(mouseY);
                ink.image("ambience", 0, 0, 2000, 1125, 2000, 1125, color(SaturnStyle.text()));
                drawBranding();
                drawTabs(mx, my);
                if (menu.category() == Category.CONFIG) {
                    drawConfigPanel(mx, my);
                } else {
                    drawFilters(mx, my, now);
                    drawModules(mx, my, modules, dt);
                    if (details) {
                        drawDetails(mx, my, dt);
                    }
                }
                drawFooter();
            } finally {
                graphics.pose().popMatrix();
                renderer = null;
            }
        }
    }

    private void drawBranding() {
        ink.image("gear", 100, 88, 38, 38, 128, 128, color(SaturnStyle.text()));
        ink.rect(185, 85, 1, 44, color(SaturnStyle.border()));
        headings.draw(104, 50, "SATURN", 27, color(SaturnStyle.text()));
        label.draw(179, 59, "CLIENT MENU", 17, 1.4f, color(SaturnStyle.muted()));
        SaturnStyle.orbit(renderer, 179 + label.width("CLIENT MENU", 17, 1.4f) + 26, 70, 11);
    }

    private void drawConfigPanel(float mx, float my) {
        if (configPanel == null) {
            configPanel = new ConfigPanel(minecraft);
        }

        ink.rounded(100, 210, 832, 756, 10, color(SaturnStyle.menuPanel()));
        ink.rounded(100, 210, 832, 5, 2, color(SaturnStyle.accent()));
        headings.draw(140, 258, "CONFIGURATION", 28, color(SaturnStyle.text()));
        body.draw(140, 316, "Presets keep your module settings, binds, and themes together.", 22,
                color(SaturnStyle.muted()));

        ink.rounded(140, 390, 360, 140, 10, color(SaturnStyle.menuCard()));
        headings.draw(165, 412, Integer.toString(configPanel.count()), 48, color(SaturnStyle.accent()));
        label.draw(165, 480, "SAVED PRESETS", 18, 1.2f, color(SaturnStyle.muted()));
        ink.rounded(520, 390, 372, 140, 10, color(SaturnStyle.menuCard()));
        label.draw(545, 414, "ACTIVE PRESET", 18, 1.2f, color(SaturnStyle.muted()));
        String active = configPanel.loaded();
        String activeText = active.isEmpty() ? "None" : active.length() > 18 ? active.substring(0, 17) + "…" : active;
        headings.draw(545, 452, activeText, 23, color(active.isEmpty() ? SaturnStyle.muted() : SaturnStyle.text()));

        configGuide(140, 580, "1", "Name a preset", "Type a name in the field on the right.");
        configGuide(140, 690, "2", "Press Create", "Saves the client's current configuration.");
        configGuide(140, 800, "3", "Click to load", "Use Save or Delete on an existing preset.");
        ink.rounded(140, 900, 752, 44, 8, color(SaturnStyle.menuControl()));
        label.draw(160, 912, "Loaded presets are marked with your active theme color.", 18,
                color(SaturnStyle.muted()));

        ink.rounded(DETAIL_X, 210, DETAIL_W, 824, 9, color(SaturnStyle.menuDetail()));
        headings.draw(1044, 249, "CONFIGS", 29, color(SaturnStyle.text()));
        body.draw(1044, 313, "Save, load, and delete Saturn Client configuration presets.", 24,
                color(SaturnStyle.muted()));
        label.draw(1044, 354, "SAVED PRESETS", 17, 1.2f, color(SaturnStyle.accent()));
        configPanel.shape(210, 824, 9);
        try (var scope = renderer.clips.push(1032, 380, 590, 520)) {
            configPanel.render(renderer, 1044, 390, 565, 500, mx, my, SaturnStyle.accent());
        }
        body.draw(1044, 930, "Click a preset to load it. Create saves the current settings.", 22,
                color(SaturnStyle.muted()));
    }

    private void configGuide(float x, float y, String step, String title, String detail) {
        ink.pill(x, y + 2, 38, 38, color(SaturnStyle.menuControl()));
        headings.draw(x + (38 - headings.width(step, 19)) / 2, y + 11, step, 19, color(SaturnStyle.accent()));
        body.draw(x + 56, y, title, 22, color(SaturnStyle.text()));
        label.draw(x + 56, y + 30, detail, 17, color(SaturnStyle.muted()));
    }

    private void selectionChanged() {
        if (previous != menu.selected()) {
            previous = menu.selected();
            detailOpacity = 0.45f;
            settingsScroll = settingsTarget = 0;
            dragging = null;
            expanded = null;
            draggingHue = false;
            stopEditingSlider(false);
        }
    }

    private void category(int index) {
        stopEditingSlider(false);
        if (configPanel != null) {
            configPanel.unfocus();
        }
        menu.category(index);
        revealSelection();
        searching = false;
        selectionChanged();
    }

    private void revealSelection() {
        int index = menu.visible().indexOf(menu.selected());
        int rows = (int) ((LIST_BOTTOM - LIST_TOP) / ROW);
        listTarget = listScroll = Math.max(0, index - rows + 1) * ROW;
    }

    private void drawTabs(float mx, float my) {
        for (int i = 0; i < catalog.categories.size(); i++) {
            float x = tabStart(i);
            float width = tabWidth(i);
            Category category = catalog.categories.get(i);
            boolean selected = i == menu.categoryIndex();
            boolean hot = inside(mx, my, x, 87, width, 51);
            String title = category.title();
            label.draw(x, 101, title, 25, color(selected || hot ? SaturnStyle.text() : SaturnStyle.muted()));
            if (selected) {
                ink.rect(x, 132, label.width(title, 25), 2, color(SaturnStyle.accent()));
            }
        }
        ink.rounded(233, 54, 29, 23, 7, color(SaturnStyle.menuControl()));
        ink.rounded(275, 54, 29, 23, 7, color(SaturnStyle.menuControl()));
        ink.image("arrow_left", 239, 58, 14, 14, 32, 32, color(SaturnStyle.text()));
        ink.image("arrow", 282, 58, 14, 14, 32, 32, color(SaturnStyle.text()));
    }

    private void drawFilters(float mx, float my, long now) {
        if (searching || !menu.query().isEmpty()) {
            String cursor = searching && now / 500_000_000L % 2 == 0 ? "_" : "";
            label.draw(135, 174, "Search: " + menu.query() + cursor, 21, color(SaturnStyle.accent()));
            return;
        }
        String[] labels = {"All", "Enabled", "Favorites"};
        float[] x = {135, 235, 370};
        for (int i = 0; i < labels.length; i++) {
            int base = menu.filter().ordinal() == i || inside(mx, my, x[i] - 15, 160, 110, 35)
                    ? SaturnStyle.text() : SaturnStyle.muted();
            label.draw(x[i], 176, labels[i], 18, color(base));
        }
    }

    private void drawModules(float mx, float my, List<FcModule> modules, double dt) {
        int hovered = rowAt(mx, my, modules);
        try (var scope = renderer.clips.push(LEFT, LIST_TOP, LIST_WIDTH, LIST_BOTTOM - LIST_TOP)) {
            for (int i = 0; i < modules.size(); i++) {
                FcModule module = modules.get(i);
                float selected = FcMenuState.approach(selection.getOrDefault(module, 0f),
                        module == menu.selected() ? 1 : 0, 26, dt);
                float hot = FcMenuState.approach(hover.getOrDefault(module, 0f), i == hovered ? 1 : 0, 24, dt);
                selection.put(module, selected);
                hover.put(module, hot);
                float y = LIST_TOP + i * ROW - listScroll;
                if (y < LIST_TOP - 0.01f || y + ROW > LIST_BOTTOM + 0.01f) {
                    continue;
                }
                if (hot > 0.004f) {
                    ink.rounded(LEFT, y, LIST_WIDTH, 82, 7, FcInk.alpha(SaturnStyle.hover(), hot));
                }
                if (selected > 0.004f) {
                    ink.image("selection", LEFT, y, LIST_WIDTH, 82, 1664, 164,
                            SaturnStyle.alpha(SaturnStyle.accent(), selected));
                }
                label.fit(135, y + 31, module.name, 25, 508, color(SaturnStyle.text()));
                if (menu.favorite(module) || i == hovered) {
                    ink.star(676, y + 42, 8, color(menu.favorite(module) ? SaturnStyle.accent() : SaturnStyle.muted()));
                }
                String state = module.enabled() ? "ON" : "OFF";
                float stateX = module == menu.selected() ? 815 - headings.width(state, 26) / 2 : 899 - headings.width(state, 26);
                headings.draw(stateX, y + 29, state, 26,
                        detailColor(module.enabled() ? SaturnStyle.accent() : SaturnStyle.text()));
                if (module == menu.selected()) {
                    ink.image("arrow_left", 713, y + 29, 20, 20, 32, 32, color(SaturnStyle.text()));
                    ink.image("arrow", 881, y + 29, 20, 20, 32, 32, color(SaturnStyle.text()));
                    dots(815, y + 59, 2, module.enabled() ? 1 : 0, false);
                } else {
                    ink.rect(117, y + 82, 812, 1, color(SaturnStyle.divider()));
                }
            }
            if (modules.isEmpty()) {
                label.draw(135, 245, "No matching modules", 25, color(SaturnStyle.muted()));
            }
        }
        scrollbar(948, LIST_TOP, LIST_BOTTOM - LIST_TOP, modules.size() * ROW, listScroll);
    }

    private void scrollbar(float x, float y, float height, float content, float scroll) {
        if (content <= height) {
            return;
        }
        float thumb = Math.max(24, height * height / content);
        ink.rect(x, y, 2, height, color(SaturnStyle.borderSoft()));
        ink.rect(x, y + (height - thumb) * scroll / (content - height), 2, thumb, color(SaturnStyle.accentSoft()));
    }

    private float expandedHeight(FcSetting setting) {
        if (expanded != setting.setting) {
            return 0;
        }
        return switch (setting.kind) {
            case CHOICE -> setting.choices().size() * 42f;
            case COLOR -> COLOR_EDITOR_H;
            default -> 0;
        };
    }

    private float calculateSettingsHeight() {
        FcModule module = menu.selected();
        if (module == null) {
            return 0;
        }
        float height = 0;
        for (FcSetting setting : module.settings()) {
            height += ROW + expandedHeight(setting);
        }
        return height;
    }

    private List<SettingHit> settingHits() {
        List<SettingHit> result = new ArrayList<>();
        FcModule module = menu.selected();
        if (module == null) {
            return result;
        }
        float y = SETTINGS_TOP - settingsScroll;
        for (FcSetting setting : module.settings()) {
            result.add(new SettingHit(setting, y));
            y += ROW + expandedHeight(setting);
        }
        return result;
    }

    private void drawDetails(float mx, float my, double dt) {
        ink.rounded(DETAIL_X, 210, DETAIL_W, 824, 9, color(SaturnStyle.menuDetail()));
        FcModule module = menu.selected();
        if (module == null) {
            headings.draw(1044, 249, "NO MODULE SELECTED", 29, color(SaturnStyle.text()));
            body.draw(1044, 313, "Select a module from the list.", 24, color(SaturnStyle.muted()));
            return;
        }
        headings.fit(1044, 249, module.name.toUpperCase(Locale.ROOT), 29, 537, detailColor(SaturnStyle.text()));
        try (var scope = renderer.clips.push(1040, 303, 545, 95)) {
            body.wrap(1044, 313, module.description, 24, 537, detailColor(SaturnStyle.text()));
        }
        body.draw(1044, 406, "Enabled", 24, detailColor(SaturnStyle.text()));
        headings.draw(1461, 405, module.enabled() ? "ON" : "OFF", 25,
                detailColor(module.enabled() ? SaturnStyle.accent() : SaturnStyle.text()));
        toggle(module.id, 1525, 403, module.enabled(), dt);

        ink.rect(1044, 451, 537, 1, color(SaturnStyle.borderSoft()));
        try (var scope = renderer.clips.push(1028, SETTINGS_TOP, 568, SETTINGS_BOTTOM - SETTINGS_TOP)) {
            float y = SETTINGS_TOP - settingsScroll;
            for (FcSetting setting : module.settings()) {
                drawSetting(module, setting, y, mx, my, dt);
                y += ROW;
                if (expanded == setting.setting) {
                    drawExpandedSetting(setting, y);
                    y += expandedHeight(setting);
                }
            }
            settingsHeight = y + settingsScroll - SETTINGS_TOP;
            if (module.settings().isEmpty()) {
                body.draw(1044, y + 30, "No additional settings", 23, detailColor(SaturnStyle.muted()));
            }
        }
        scrollbar(1600, SETTINGS_TOP, SETTINGS_BOTTOM - SETTINGS_TOP, settingsHeight, settingsScroll);
        drawSessionMeter();
    }

    private void drawSetting(FcModule module, FcSetting setting, float y, float mx, float my, double dt) {
        if (y < SETTINGS_TOP - 0.01f || y + ROW > SETTINGS_BOTTOM + 0.01f) {
            return;
        }
        boolean hot = inside(mx, my, 1032, y, 549, ROW);
        if (hot || expanded == setting.setting) {
            ink.rounded(1032, y + 2, 549, 80, 7, color(hot ? SaturnStyle.hover() : SaturnStyle.borderSoft()));
        }
        ink.rect(1044, y + 83, 537, 1, color(SaturnStyle.borderSoft()));
        float labelWidth = setting.kind == FcSetting.Kind.BOOLEAN ? 355 : 235;
        if (body.width(setting.name(), 23) <= labelWidth) {
            body.draw(1044, y + 29, setting.name(), 23, detailColor(SaturnStyle.text()));
        } else {
            body.wrap(1044, y + 17, setting.name(), 23, labelWidth, detailColor(SaturnStyle.text()));
        }
        switch (setting.kind) {
            case BOOLEAN -> {
                boolean checked = setting.setting instanceof dev.saturnclient.settings.BooleanSetting flag && flag.get();
                headings.draw(1461, y + 28, checked ? "ON" : "OFF", 25, detailColor(SaturnStyle.text()));
                toggle(module.id + '/' + setting.name(), 1525, y + 26, checked, dt);
            }
            case NUMBER -> {
                slider(setting, 1320, y + 40, 170);
                ink.rounded(1507, y + 17, 74, 49, 8, detailColor(SaturnStyle.menuControl()));
                boolean editing = editingSlider == setting.setting;
                String value = editing ? sliderText : setting.formatted(setting.fraction());
                float textWidth = Math.min(64, headings.width(value, 25));
                float textLeft = 1507 + (74 - textWidth) / 2;
                sliderInputLeft = textLeft;
                sliderInputRight = 1581;
                sliderInputCenterY = y + 30;
                headings.fit(textLeft, y + 30, value, 25, 64,
                        detailColor(editing ? SaturnStyle.accent() : SaturnStyle.text()));
                if (editing) {
                    String before = sliderText.substring(0, Math.clamp(sliderCaret, 0, sliderText.length()));
                    float caret = textLeft + Math.min(64, headings.width(before, 25));
                    float idle = (System.nanoTime() - sliderEditedAt) * 1e-9f;
                    if (idle < 0.5f || idle % 1f < 0.5f) {
                        ink.rect(caret, y + 22, 2, 23, detailColor(SaturnStyle.accent()));
                    }
                }
                if (setting.setting instanceof IntSetting number && !number.typedSuffix().isEmpty()) {
                    body.fit(1560, y + 49, number.typedSuffix(), 17, 24, detailColor(SaturnStyle.muted()));
                }
            }
            case CHOICE -> {
                String value = setting.displayValue().toUpperCase(Locale.ROOT);
                float size = Math.max(22, Math.min(25, 25 * 200 / Math.max(1, headings.width(value, 25))));
                List<String> lines = headings.lines(value, size, 200);
                float textY = y + (lines.size() > 1 ? 15 : 26);
                for (String line : lines) {
                    headings.draw(1440 - headings.width(line, size) / 2, textY, line, size, detailColor(SaturnStyle.text()));
                    textY += size * 1.05f;
                }
                ink.image("arrow_left", 1311, y + 28, 19, 19, 32, 32, detailColor(SaturnStyle.text()));
                ink.image("arrow", 1551, y + 28, 19, 19, 32, 32, detailColor(SaturnStyle.text()));
                dots(1440, y + 59, setting.choices().size(), setting.selectedIndex(), true);
            }
            case COLOR -> {
                ink.rounded(1440, y + 26, 74, 32, 6, detailColor(SaturnStyle.menuControl()));
                String hex = setting.displayValue();
                int swatch = hex.startsWith("#") && hex.length() == 7
                        ? Integer.parseUnsignedInt(hex.substring(1), 16) | 0xFF000000 : SaturnStyle.muted();
                ink.rect(1445, y + 31, 64, 22, detailColor(swatch));
                ink.image(expanded == setting.setting ? "arrow_left" : "arrow",
                        1540, y + 29, 19, 19, 32, 32, detailColor(SaturnStyle.text()));
                body.fit(1310, y + 31, hex, 22, 90, detailColor(SaturnStyle.text()));
            }
            case BIND -> {
                String value = setting.displayValue();
                ink.rounded(1400, y + 22, 150, 42, 8, detailColor(SaturnStyle.menuControl()));
                headings.fit(1475 - headings.width(value, 25) / 2, y + 32, value, 25, 130,
                        detailColor(binding == setting.setting ? SaturnStyle.accent() : SaturnStyle.text()));
            }
            case ACTION -> {
                ink.rounded(1440, y + 24, 120, 40, 8, detailColor(SaturnStyle.menuControl()));
                headings.draw(1485 - headings.width("RUN", 24) / 2, y + 33, "RUN", 24, detailColor(SaturnStyle.text()));
            }
            case TEXT -> body.fit(1320, y + 30, setting.displayValue(), 23, 240, detailColor(SaturnStyle.text()));
        }
    }

    private void drawExpandedSetting(FcSetting setting, float y) {
        switch (setting.kind) {
            case CHOICE -> drawChoices(setting, y);
            case COLOR -> drawColorEditor(setting, y);
            default -> {
            }
        }
    }

    private void drawChoices(FcSetting setting, float y) {
        try (var scope = renderer.clips.push(1028, SETTINGS_TOP, 568, SETTINGS_BOTTOM - SETTINGS_TOP)) {
            int selected = setting.selectedIndex();
            for (int i = 0; i < setting.choices().size(); i++) {
                float row = y + i * 42f;
                if (row < SETTINGS_TOP || row + 42 > SETTINGS_BOTTOM) {
                    continue;
                }
                ink.rect(1285, row, 296, 42, detailColor(SaturnStyle.menuInset()));
                if (i == selected) {
                    ink.rect(1285, row, 2, 42, detailColor(SaturnStyle.accent()));
                }
                body.fit(1306, row + 13, setting.choices().get(i), 22, 254, detailColor(SaturnStyle.text()));
            }
        }
    }

    private void drawColorEditor(FcSetting setting, float y) {
        if (!(setting.setting instanceof ColorSetting color)) {
            return;
        }
        try (var scope = renderer.clips.push(1028, SETTINGS_TOP, 568, SETTINGS_BOTTOM - SETTINGS_TOP)) {
            float fieldY = y + COLOR_FIELD_OFFSET;
            float hueY = y + HUE_BAR_OFFSET;
            renderer.colorField(COLOR_FIELD_X, fieldY, COLOR_FIELD_W, COLOR_FIELD_H, 6,
                    ColorSetting.rgb(color.hue(), 1, 1));
            renderer.hueBar(COLOR_FIELD_X, hueY, COLOR_FIELD_W, HUE_BAR_H);
            float cursorX = Math.clamp(COLOR_FIELD_X + color.saturation() * COLOR_FIELD_W,
                    COLOR_FIELD_X + 5, COLOR_FIELD_X + COLOR_FIELD_W - 5);
            float cursorY = Math.clamp(fieldY + (1 - color.brightness()) * COLOR_FIELD_H,
                    fieldY + 5, fieldY + COLOR_FIELD_H - 5);
            ink.rounded(cursorX - 5, cursorY - 5, 10, 10, 5, detailColor(SaturnStyle.menuBackdrop()));
            ink.rounded(cursorX - 3, cursorY - 3, 6, 6, 3, detailColor(SaturnStyle.text()));
            float hueX = Math.clamp(COLOR_FIELD_X + color.hue() * COLOR_FIELD_W,
                    COLOR_FIELD_X + 5, COLOR_FIELD_X + COLOR_FIELD_W - 5);
            ink.rounded(hueX - 6, hueY - 2, 12, HUE_BAR_H + 4, 6, detailColor(SaturnStyle.menuBackdrop()));
            ink.rounded(hueX - 4, hueY, 8, HUE_BAR_H, 4, detailColor(SaturnStyle.text()));
        }
    }

    private void drawSessionMeter() {
        int active = (int) menu.active();
        int total = catalog.size();
        body.draw(1044, 925, "Session modules", 22, detailColor(SaturnStyle.text()));
        headings.draw(1482, 925, active + " / " + total, 24, detailColor(SaturnStyle.accent()));
        ink.rect(1044, 963, 537, 30, detailColor(SaturnStyle.track()));
        ink.rect(1044, 963, 537f * active / Math.max(1, total), 30, detailColor(SaturnStyle.ring()));
        ink.rect(1044, 1003, 17, 17, detailColor(SaturnStyle.ring()));
        body.draw(1074, 999, "ENABLED", 20, detailColor(SaturnStyle.text()));
    }

    private void dots(float center, float y, int count, int selected, boolean detail) {
        int visible = Math.min(count, 10);
        float x = center - (visible - 1) * 8;
        for (int i = 0; i < visible; i++) {
            int base = i == selected ? SaturnStyle.text() : SaturnStyle.muted();
            ink.pill(x + i * 16 - 4, y, 8, 8,
                    detail ? detailColor(base) : color(i == selected ? SaturnStyle.text() : SaturnStyle.muted()));
        }
    }

    private void toggle(String id, float x, float y, boolean checked, double dt) {
        float progress = FcMenuState.approach(switches.getOrDefault(id, checked ? 1f : 0f),
                checked ? 1 : 0, 24, dt);
        switches.put(id, progress);
        ink.pill(x, y, 56, 25, detailColor(SaturnStyle.track()));
        if (progress > 0.005f) {
            ink.pill(x, y, 56, 25, detailColor(FcInk.alpha(SaturnStyle.accent(), progress)));
        }
        ink.pill(x + 1 + 31 * progress, y + 1, 23, 23, detailColor(SaturnStyle.text()));
    }

    private void slider(FcSetting setting, float x, float y, float width) {
        ink.pill(x, y, width, 10, detailColor(SaturnStyle.track()));
        float filled = setting.fraction() * width;
        if (filled >= 10) {
            ink.pill(x, y, filled, 10, detailColor(SaturnStyle.accent()));
        } else {
            ink.rect(x, y, filled, 10, detailColor(SaturnStyle.accent()));
        }
    }

    private void footerKey(float x, String key) {
        ink.pill(x, 1071, 30, 30, color(SaturnStyle.border()));
        ink.pill(x + 3, 1074, 24, 24, color(SaturnStyle.menuInset()));
        if (key.equals("ESC")) {
            ink.pill(x + 8, 1079, 14, 14, color(SaturnStyle.border()));
            return;
        }
        float size = 19;
        while (headings.width(key, size) > 24 && size > 10) {
            size--;
        }
        headings.fit(x + (30 - headings.width(key, size)) / 2, 1080, key, size, 26, color(SaturnStyle.text()));
    }

    private void drawFooter() {
        footerKey(101, "ESC");
        body.draw(141, 1077, "Back", 23, color(SaturnStyle.text()));
        footerKey(217, "R");
        body.draw(258, 1077, "Restore Defaults", 23, color(SaturnStyle.text()));
        footerKey(650, "H");
        body.draw(691, 1077, "HUD Editor", 23, color(SaturnStyle.text()));
        footerKey(840, owner.menuStyleKeyLabel());
        label.draw(881, 1078, "Menu: " + owner.menuStyleLabel(), 20, color(SaturnStyle.text()));
        footerKey(1100, owner.themeKeyLabel());
        label.draw(1141, 1078, "Theme: " + owner.themeTitle(), 20, color(SaturnStyle.text()));
        ink.pill(1320, 1073, 34, 24, color(SaturnStyle.accent()));
        ink.pill(1327, 1080, 20, 10, color(SaturnStyle.secondary()));
        label.draw(1490, 1078, "F  Search", 20, color(SaturnStyle.muted()));
        headings.draw(1748, 1077, Long.toString(menu.active()), 24, color(SaturnStyle.accent()));
        label.draw(1774, 1078, " / " + catalog.size(), 23, color(SaturnStyle.text()));
        SaturnStyle.orbit(renderer, 1910, 1086, 13);
    }

    private int color(int base) {
        return base;
    }

    private int detailColor(int base) {
        return FcInk.alpha(base, detailOpacity);
    }

    private int rowAt(float x, float y, List<FcModule> modules) {
        if (!inside(x, y, LEFT, LIST_TOP, LIST_WIDTH, LIST_BOTTOM - LIST_TOP)) {
            return -1;
        }
        int row = (int) ((y - LIST_TOP + listScroll) / ROW);
        float ry = LIST_TOP + row * ROW - listScroll;
        return row >= 0 && row < modules.size() && ry >= LIST_TOP - 0.01f && ry + ROW <= LIST_BOTTOM + 0.01f ? row : -1;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubled) {
        if (closing) {
            return true;
        }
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
        boolean left = button == InputConstants.MOUSE_BUTTON_LEFT;
        boolean right = button == InputConstants.MOUSE_BUTTON_RIGHT;
        if (!left && !right) {
            return super.mouseClicked(event, doubled);
        }
        if (left && configPanel != null) {
            configPanel.unfocus();
        }
        if (left) {
            if (inside(x, y, 100, 88, 38, 38)) {
                openHudEditor();
                return true;
            }
            for (int i = 0; i < catalog.categories.size(); i++) {
                if (inside(x, y, tabStart(i), 87, tabWidth(i), 51)) {
                    category(i);
                    return true;
                }
            }
            if (!searching) {
                float[] filterX = {120, 220, 355};
                for (int i = 0; i < filterX.length; i++) {
                    if (inside(x, y, filterX[i], 160, 110, 35)) {
                        menu.filter(FcMenuState.Filter.values()[i]);
                        listTarget = 0;
                        selectionChanged();
                        return true;
                    }
                }
            }
            if (inside(x, y, 100, 1060, 104, 48)) {
                closeMenu();
                return true;
            }
            if (inside(x, y, 217, 1060, 266, 48)) {
                menu.reset();
                return true;
            }
            if (inside(x, y, 650, 1060, 170, 48)) {
                openHudEditor();
                return true;
            }
            if (inside(x, y, 840, 1060, 240, 48)) {
                if (configPanel != null) {
                    configPanel.unfocus();
                }
                owner.cycleMenuStyle();
                return true;
            }
            if (inside(x, y, 1100, 1060, 360, 48)) {
                if (configPanel != null) {
                    configPanel.unfocus();
                }
                owner.cycleTheme();
                return true;
            }
            if (inside(x, y, 1480, 1060, 155, 48)) {
                searching = true;
                return true;
            }
            if (menu.category() == Category.CONFIG) {
                if (inside(x, y, 1044, 390, 565, 500)) {
                    if (configPanel == null) {
                        configPanel = new ConfigPanel(minecraft);
                    }
                    configPanel.mouseClicked(x, y, button);
                    return true;
                }
                return false;
            }
        }

        List<FcModule> modules = menu.visible();
        int row = rowAt(x, y, modules);
        if (row >= 0) {
            FcModule module = modules.get(row);
            menu.select(module);
            if (right || x >= 709) {
                menu.toggle();
            } else if (Math.abs(x - 676) < 19) {
                menu.favoriteToggle(module);
            }
            selectionChanged();
            return true;
        }
        if (!left || !details || menu.selected() == null) {
            return false;
        }
        if (inside(x, y, 1032, 390, 549, 55)) {
            menu.toggle();
            return true;
        }
        if (!inside(x, y, 1032, SETTINGS_TOP, 549, SETTINGS_BOTTOM - SETTINGS_TOP)) {
            return false;
        }
        FcModule selected = menu.selected();
        for (SettingHit hit : settingHits()) {
            FcSetting setting = hit.setting();
            float rowY = hit.y();
            if (rowY >= SETTINGS_TOP - 0.01f && rowY + ROW <= SETTINGS_BOTTOM + 0.01f
                    && inside(x, y, 1032, rowY, 549, ROW)) {
                return clickSetting(selected, setting, x, y, rowY);
            }
            if (expanded != setting.setting) {
                continue;
            }
            if (setting.kind == FcSetting.Kind.CHOICE
                    && inside(x, y, 1285, rowY + ROW, 296, setting.choices().size() * 42f)) {
                int choice = (int) ((y - rowY - ROW) / 42);
                float choiceY = rowY + ROW + choice * 42f;
                if (choiceY < SETTINGS_TOP || choiceY + 42 > SETTINGS_BOTTOM || choice < 0 || choice >= setting.choices().size()) {
                    return false;
                }
                setting.selectChoice(setting.choices().get(choice));
                expanded = null;
                return true;
            }
            if (setting.kind == FcSetting.Kind.COLOR && inColorControl(x, y, rowY)) {
                dragging = setting.setting;
                dragRowY = rowY;
                draggingHue = inHueBar(x, y, rowY);
                drag(x, y);
                return true;
            }
        }
        expanded = null;
        return false;
    }

    private static boolean inColorField(float x, float y, float rowY) {
        return inside(x, y, COLOR_FIELD_X, rowY + ROW + COLOR_FIELD_OFFSET, COLOR_FIELD_W, COLOR_FIELD_H);
    }

    private static boolean inHueBar(float x, float y, float rowY) {
        return inside(x, y, COLOR_FIELD_X, rowY + ROW + HUE_BAR_OFFSET, COLOR_FIELD_W, HUE_BAR_H);
    }

    private static boolean inColorControl(float x, float y, float rowY) {
        return inColorField(x, y, rowY) || inHueBar(x, y, rowY);
    }

    private boolean clickSetting(FcModule module, FcSetting setting, float x, float y, float rowY) {
        switch (setting.kind) {
            case BOOLEAN -> setting.toggleBoolean();
            case NUMBER -> {
                if (setting.setting instanceof IntSetting number && inside(x, y,
                        sliderInputLeft - 4, sliderInputCenterY - 10,
                        sliderInputRight - sliderInputLeft + 8, 20)) {
                    startEditingSlider(number, x);
                } else {
                    dragging = setting.setting;
                    dragRowY = rowY;
                    drag(x, y);
                }
            }
            case COLOR -> {
                if (x > 1530) {
                    setting.setFraction(setting.fraction() + 0.08f);
                } else {
                    expanded = expanded == setting.setting ? null : setting.setting;
                    settingsTarget += Math.max(0, rowY + ROW + COLOR_EDITOR_H - SETTINGS_BOTTOM);
                }
            }
            case BIND -> {
                binding = setting.setting instanceof BindSetting bind ? bind : null;
                capturedBindKey = -1;
            }
            case ACTION -> setting.run();
            case CHOICE -> {
                if ((x >= 1298 && x < 1338) || x > 1540) {
                    setting.cycleChoice(x < 1338 ? -1 : 1);
                    expanded = null;
                } else {
                    expanded = expanded == setting.setting ? null : setting.setting;
                    if (expanded != null) {
                        settingsTarget += Math.max(0, rowY + ROW
                                + Math.min(setting.choices().size() * 42f, SETTINGS_BOTTOM - SETTINGS_TOP - ROW)
                                - SETTINGS_BOTTOM);
                    }
                }
            }
            case TEXT -> setting.run();
        }
        return true;
    }

    private void startEditingSlider(IntSetting slider, float clickX) {
        editingSlider = slider;
        sliderText = slider.typedValue();
        sliderCaret = caretAt(sliderText, clickX - sliderInputLeft);
        sliderEditedAt = System.nanoTime();
    }

    private void stopEditingSlider(boolean apply) {
        if (editingSlider == null) {
            return;
        }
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
            float distance = Math.abs(headings.width(text.substring(0, i), 25) - x);
            if (distance < nearest) {
                nearest = distance;
                best = i;
            }
        }
        return best;
    }

    private void drag(float x, float y) {
        if (dragging == null) {
            return;
        }
        if (dragging instanceof ColorSetting color) {
            float horizontal = Math.clamp((x - COLOR_FIELD_X) / COLOR_FIELD_W, 0, 1);
            if (draggingHue) {
                color.select(horizontal, color.saturation(), color.brightness());
            } else {
                float vertical = Math.clamp((y - dragRowY - ROW - COLOR_FIELD_OFFSET) / COLOR_FIELD_H, 0, 1);
                color.select(color.hue(), horizontal, 1 - vertical);
            }
        } else {
            new FcSetting(dragging).setFraction((x - 1320) / 170);
        }
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double deltaX, double deltaY) {
        if (closing) {
            return true;
        }
        if (dragging == null) {
            return super.mouseDragged(event, deltaX, deltaY);
        }
        drag(localX(event.x()), localY(event.y()));
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        boolean handled = dragging != null;
        dragging = null;
        draggingHue = false;
        return handled || super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        if (closing) {
            return true;
        }
        if (InputConstants.isKeyDown(InputConstants.KEY_LCONTROL) || InputConstants.isKeyDown(InputConstants.KEY_RCONTROL)) {
            zoom = Math.clamp(zoom + (vertical > 0 ? 0.1f : -0.1f), 0.6f, 1.6f);
            return true;
        }
        float x = localX(mouseX);
        float y = localY(mouseY);
        if (menu.category() == Category.CONFIG && configPanel != null
                && configPanel.mouseScrolled(x, y, vertical)) {
            return true;
        }
        if (inside(x, y, LEFT, LIST_TOP, 878, LIST_BOTTOM - LIST_TOP)) {
            listTarget = Math.clamp(listTarget - (float) vertical * ROW * 2, 0,
                    Math.max(0, menu.visible().size() * ROW - LIST_BOTTOM + LIST_TOP));
            return true;
        }
        if (details && inside(x, y, DETAIL_X, SETTINGS_TOP, DETAIL_W, SETTINGS_BOTTOM - SETTINGS_TOP)) {
            settingsTarget = Math.clamp(settingsTarget - (float) vertical * ROW, 0,
                    Math.max(0, settingsHeight - SETTINGS_BOTTOM + SETTINGS_TOP));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, horizontal, vertical);
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        if (closing || binding != null || capturedBindKey != -1) {
            return true;
        }
        int codepoint = event.codepoint();
        if (editingSlider != null) {
            if (Character.isDigit(codepoint) || codepoint == '.' || codepoint == '-' || codepoint == '+') {
                sliderText = sliderText.substring(0, sliderCaret) + (char) codepoint
                        + sliderText.substring(sliderCaret);
                sliderCaret++;
                sliderEditedAt = System.nanoTime();
            }
            return true;
        }
        if (menu.category() == Category.CONFIG && configPanel != null && configPanel.focused()) {
            return configPanel.charTyped(event);
        }
        if (searching) {
            if (menu.query().length() < 42 && codepoint >= 32 && codepoint < 127) {
                menu.query(menu.query() + (char) codepoint);
                listTarget = 0;
                selectionChanged();
            }
            return true;
        }
        return super.charTyped(event);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (closing) {
            return true;
        }
        int key = event.key();
        if (key == capturedBindKey) {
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
            boolean escape = key == InputConstants.KEY_ESCAPE;
            if (!escape || owner == null || binding != owner.bind()) {
                binding.bind(escape || key == InputConstants.KEY_BACKSPACE ? -1 : key);
            }
            binding = null;
            return true;
        }
        if (configPanel != null && configPanel.focused() && menu.category() != Category.CONFIG) {
            configPanel.unfocus();
        }
        if (menu.category() == Category.CONFIG && configPanel != null && configPanel.focused()) {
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
            } else if (key == InputConstants.KEY_BACKSPACE && !menu.query().isEmpty()) {
                menu.query(menu.query().substring(0, menu.query().length() - 1));
                selectionChanged();
            }
            return true;
        }
        switch (key) {
            case InputConstants.KEY_ESCAPE -> {
                if (expanded != null) {
                    expanded = null;
                } else {
                    closeMenu();
                }
            }
            case InputConstants.KEY_F -> searching = true;
            case InputConstants.KEY_H -> openHudEditor();
            case InputConstants.KEY_4 -> details = !details;
            case InputConstants.KEY_E -> menu.toggle();
            case InputConstants.KEY_R -> menu.reset();
            case InputConstants.KEY_V -> {
                if (menu.selected() != null) {
                    menu.favoriteToggle(menu.selected());
                }
            }
            case InputConstants.KEY_LEFT -> category(menu.categoryIndex() - 1);
            case InputConstants.KEY_RIGHT, InputConstants.KEY_TAB -> category(menu.categoryIndex() + 1);
            case InputConstants.KEY_UP, InputConstants.KEY_DOWN -> {
                menu.step(key == InputConstants.KEY_UP ? -1 : 1);
                int index = menu.visible().indexOf(menu.selected());
                if (index < 0) {
                    return true;
                }
                if (index * ROW < listTarget) {
                    listTarget = index * ROW;
                } else if ((index + 1) * ROW > listTarget + LIST_BOTTOM - LIST_TOP) {
                    listTarget = (index + 1) * ROW - LIST_BOTTOM + LIST_TOP;
                }
            }
            default -> {
                return super.keyPressed(event);
            }
        }
        selectionChanged();
        return true;
    }

    @Override
    public boolean keyReleased(KeyEvent event) {
        if (event.key() == capturedBindKey) {
            capturedBindKey = -1;
            return true;
        }
        return super.keyReleased(event);
    }

    private record SettingHit(FcSetting setting, float y) {
    }
}
