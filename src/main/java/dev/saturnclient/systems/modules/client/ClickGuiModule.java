package dev.saturnclient.systems.modules.client;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.gui.fc27.FcScreen;
import dev.saturnclient.gui.screens.HudEditorScreen;
import dev.saturnclient.gui.screens.OgModernScreen;
import dev.saturnclient.renderer.Theme;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.settings.ModeSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.systems.modules.ModuleManager;

import com.mojang.blaze3d.platform.InputConstants;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.GenericMessageScreen;
import net.minecraft.client.gui.screens.GenericWaitingScreen;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import net.minecraft.client.gui.screens.ProgressScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;

import java.util.Arrays;


public class ClickGuiModule extends Module {
    private static final String OG_MENU = "OG Saturn Client";
    private static final String MODERN_MENU = "Modern Saturn Client";

    private final BooleanSetting reduceMotion = addSetting(new BooleanSetting("Reduce motion", false));
    private final BooleanSetting scanlines = addSetting(new BooleanSetting("Scanlines", false));
    private final BooleanSetting afterimages = addSetting(new BooleanSetting("Afterimages", false));
    private final BooleanSetting focusMode = addSetting(new BooleanSetting("Focus mode", false));
    private final IntSetting guiScale = addSetting(new IntSetting("GUI scale", 100, 60, 140) {
        @Override
        protected String formatValue(int value) {
            return value + "%";
        }
    }.bounded());
    private final ModeSetting theme = addSetting(new ModeSetting("Theme", Theme.SATURN.title,
            Arrays.stream(Theme.values()).map(value -> value.title).toArray(String[]::new))
            .onChanged(choice -> {
                if (Theme.named(choice).lowMotion) reduceMotion.setValue(true);
            }));
    private final ModeSetting menuStyle = addSetting(new ModeSetting("Menu Style", MODERN_MENU,
            OG_MENU, MODERN_MENU));
    private final BooleanSetting menuBackground = addSetting(new BooleanSetting("MenuBackground", false));
    private final FcScreen modernScreen;
    private final OgModernScreen ogScreen;
    private final ModuleManager manager;
    private boolean returning;
    private boolean switchingStyle;

    public ClickGuiModule(ModuleManager manager) {
        super("ClickGUI", "Opens the Saturn Client menu to browse, configure, toggle, and search modules.", Category.CLIENT);
        this.manager = manager;
        modernScreen = new FcScreen(manager, this);
        ogScreen = new OgModernScreen(manager, this);
        bind().bind(InputConstants.KEY_RSHIFT);
    }

    public void returnFromHudEditor() {
        returning = true;
        try {
            if (isEnabled()) onEnable();
            else setEnabled(true);
        } finally {
            returning = false;
        }
    }

    public void openHudEditor() {
        var gui = Minecraft.getInstance().gui;
        var current = gui.screen();
        if (current == modernScreen) {
            modernScreen.openHudEditor();
        } else if (current == ogScreen) {
            ogScreen.openHudEditor();
        } else if (!(current instanceof HudEditorScreen)) {
            gui.setScreen(new HudEditorScreen(manager, this::accentColor,
                    current != null && restorable(current) ? current : null, false));
        }
    }

    @Override
    protected void onEnable() {
        var gui = Minecraft.getInstance().gui;
        var current = gui.screen();
        if (current instanceof HudEditorScreen editor && !returning) {
            setEnabled(false);
            editor.exit();
            return;
        }
        Screen target = activeScreen();
        if (current == target && reopen(target)) return;
        if (current instanceof HudEditorScreen editor) {
            prepare(target, editor.returnTo(), true);
        } else if (current != target) {
            prepare(target, restorable(current) ? current : null, false);
        }
        gui.setScreen(target);
    }

    private static void prepare(Screen target, Screen behind, boolean carry) {
        if (target instanceof FcScreen modern) {
            modern.returnTo(behind);
            modern.cleanViewBackground(behind);
            if (carry) modern.carryWindow();
        } else if (target instanceof OgModernScreen og) {
            og.returnTo(behind);
            og.cleanViewBackground(behind);
            if (carry) og.carryWindow();
        }
    }

    private static boolean reopen(Screen screen) {
        return screen instanceof FcScreen modern ? modern.reopen()
                : screen instanceof OgModernScreen og && og.reopen();
    }

    public boolean canOpenOver(Screen current) {
        return !(current instanceof ChatScreen || current instanceof LevelLoadingScreen || current instanceof ConnectScreen
                || current instanceof ProgressScreen || current instanceof GenericMessageScreen
                || current instanceof GenericWaitingScreen || current.getFocused() instanceof EditBox);
    }

    private static boolean restorable(Screen current) {
        return !(current instanceof AbstractContainerScreen<?>) || current instanceof InventoryScreen
                || current instanceof CreativeModeInventoryScreen;
    }

    @Override
    protected void onDisable() {
        var gui = Minecraft.getInstance().gui;
        if (modernScreen.isOpen() && gui.screen() == modernScreen) {
            modernScreen.onClose();
        }
        if (ogScreen.isOpen() && gui.screen() == ogScreen) {
            ogScreen.onClose();
        }
    }

    public Theme theme() {
        return Theme.named(theme.get());
    }

    /** Global reduce-motion switch; the mono preset also enables it. */
    public boolean reduceMotion() {
        return reduceMotion.get() || theme().lowMotion;
    }

    public boolean scanlines() {
        return scanlines.get();
    }

    public boolean afterimages() {
        return afterimages.get();
    }

    public boolean focusMode() {
        return focusMode.get();
    }

    /** DPI-aware scale is clamped by the setting bounds; the screen also clamps to the viewport. */
    public float guiScale() {
        return guiScale.get() / 100f;
    }

    public void cycleTheme() {
        theme.cycle();
    }

    /** Safe defaults keep the original Genuise-style layout and disable accents. */
    public void applyBetaSafeDefaults() {
        theme.selectChoice(Theme.SATURN.title);
        reduceMotion.setValue(true);
        scanlines.setValue(false);
        afterimages.setValue(false);
        focusMode.setValue(false);
        guiScale.setValue(100);
    }

    public String themeTitle() {
        return theme().title;
    }

    public boolean modernMenu() {
        return MODERN_MENU.equals(menuStyle.get());
    }

    public String menuStyleLabel() {
        return modernMenu() ? "Modern" : "OG";
    }

    public void cycleMenuStyle() {
        if (switchingStyle) {
            return;
        }
        var gui = Minecraft.getInstance().gui;
        var current = gui.screen();
        boolean fromMenu = current instanceof FcScreen || current instanceof OgModernScreen;
        Screen behind = null;
        if (current instanceof FcScreen modern) {
            behind = modern.returnTo();
        } else if (current instanceof OgModernScreen og) {
            behind = og.returnTo();
        }
        menuStyle.cycle();
        if (!fromMenu) {
            return;
        }
        Screen target = activeScreen();
        if (current == target) {
            return;
        }
        switchingStyle = true;
        try {
            if (current instanceof FcScreen modern) {
                modern.closeNow();
            } else if (current instanceof OgModernScreen og) {
                og.closeNow();
            }
            prepare(target, behind, false);
            gui.setScreen(target);
        } finally {
            switchingStyle = false;
        }
    }

    private Screen activeScreen() {
        return modernMenu() ? modernScreen : ogScreen;
    }

    public BooleanSetting menuBackground() {
        return menuBackground;
    }

    public int accentColor() {
        return theme().primary;
    }

    public String menuStyleKeyLabel() {
        return bindLabel(MenuStyleModule.class, "M");
    }

    public String themeKeyLabel() {
        return bindLabel(CycleThemeModule.class, "T");
    }

    private static String bindLabel(Class<? extends Module> type, String fallback) {
        try {
            return SaturnClient.MODULES.get(type).bind().displayValue();
        } catch (RuntimeException missing) {
            return fallback;
        }
    }

    public boolean isBinding() {
        Screen current = currentMenuScreen();
        if (current instanceof FcScreen modern) {
            return modern.isBinding();
        }
        if (current instanceof OgModernScreen og) {
            return og.isBinding();
        }
        return HudEditorScreen.isBinding();
    }

    public boolean isTyping() {
        Screen current = currentMenuScreen();
        if (current instanceof FcScreen modern) {
            return modern.isTyping();
        }
        if (current instanceof OgModernScreen og) {
            return og.isTyping();
        }
        return HudEditorScreen.isTyping();
    }

    private static Screen currentMenuScreen() {
        Screen current = Minecraft.getInstance().gui.screen();
        return current instanceof FcScreen || current instanceof OgModernScreen ? current : null;
    }

    public void tickAnimations() {
        modernScreen.tickClosedAnimations();
        ogScreen.tickClosedAnimations();
    }
}
