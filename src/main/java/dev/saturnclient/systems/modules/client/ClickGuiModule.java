package dev.saturnclient.systems.modules.client;

import dev.saturnclient.SaturnClient;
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
    private final BooleanSetting menuBackground = addSetting(new BooleanSetting("MenuBackground", false));
    private final OgModernScreen ogScreen;
    private boolean returning;

    public ClickGuiModule(ModuleManager manager) {
        super("ClickGUI", "Opens the Saturn Client menu to browse, configure, toggle, and search modules.", Category.CLIENT);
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
        if (current == ogScreen) {
            ogScreen.openHudEditor();
        } else if (!(current instanceof HudEditorScreen)) {
            gui.setScreen(new HudEditorScreen(SaturnClient.MODULES, this::accentColor,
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
        if (current == ogScreen && ogScreen.reopen()) return;
        if (current instanceof HudEditorScreen editor) {
            prepare(ogScreen, editor.returnTo(), true);
        } else if (current != ogScreen) {
            prepare(ogScreen, restorable(current) ? current : null, false);
        }
        gui.setScreen(ogScreen);
    }

    private static void prepare(OgModernScreen target, Screen behind, boolean carry) {
        target.returnTo(behind);
        target.cleanViewBackground(behind);
        if (carry) target.carryWindow();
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

    public BooleanSetting menuBackground() {
        return menuBackground;
    }

    public int accentColor() {
        return theme().primary;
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
        if (current instanceof OgModernScreen og) {
            return og.isBinding();
        }
        return HudEditorScreen.isBinding();
    }

    public boolean isTyping() {
        Screen current = currentMenuScreen();
        if (current instanceof OgModernScreen og) {
            return og.isTyping();
        }
        return HudEditorScreen.isTyping();
    }

    private static Screen currentMenuScreen() {
        Screen current = Minecraft.getInstance().gui.screen();
        return current instanceof OgModernScreen ? current : null;
    }

    public void tickAnimations() {
        ogScreen.tickClosedAnimations();
    }
}
