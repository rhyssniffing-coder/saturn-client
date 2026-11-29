package dev.saturnclient.gui.screens;

import dev.saturnclient.renderer.SaturnStyle;
import dev.saturnclient.renderer.Theme;
import dev.saturnclient.renderer.ThemeColors;

public final class ClickGuiStyle {
    static final float CARD_RADIUS = 9.2f;
    static final float MODULE_FONT_SIZE = 14;
    static final float SETTING_FONT_SIZE = 11;
    static final float FONT_SIZE = 12.5f;
    static final float SETTINGS_SPACING = 4;
    static final float SETTING_ROW_HEIGHT = 24;
    static final float SLIDER_HEIGHT = 36;
    static final float PICKER_HEIGHT = 104;
    private static final int OBSIDIAN = Theme.SATURN.header;
    private static final int INDIGO = Theme.SATURN.secondary;
    private static final int TEXT_BASE = Theme.SATURN.text;

    static final int PANEL_HEADER = surface(0.06f, 0xF2);
    static final int PANEL_BODY = surface(0.12f, 0xF2);
    static final int PANEL_INSET = surface(0.05f, 0xF7);
    static final int CONTROL = surface(0.26f, 0xFF);
    static final int CONTROL_DARK = surface(0.16f, 0xFF);
    static final int TRACK = SaturnStyle.alpha(SaturnStyle.mix(OBSIDIAN, TEXT_BASE, 0.16f), 0xFF);
    static final int TITLE = TEXT_BASE;
    static final int MODULE_TEXT = SaturnStyle.mix(OBSIDIAN, TEXT_BASE, 0.70f);
    static final int MODULE_HOVER = SaturnStyle.mix(OBSIDIAN, TEXT_BASE, 0.88f);
    static final int LABEL = SaturnStyle.mix(OBSIDIAN, TEXT_BASE, 0.46f);
    static final int KEY_TEXT = SaturnStyle.mix(OBSIDIAN, TEXT_BASE, 0.56f);
    static final int ARROW = SaturnStyle.mix(OBSIDIAN, TEXT_BASE, 0.34f);

    static int header() {
        return SaturnStyle.panelHeader();
    }

    static int raised() {
        return SaturnStyle.panelSoft();
    }

    public static int disabled() {
        return ThemeColors.theme().disabled;
    }

    public static int text() {
        return SaturnStyle.text();
    }

    static int muted() {
        return SaturnStyle.muted();
    }

    private static int surface(float indigo, int alpha) {
        return SaturnStyle.alpha(SaturnStyle.mix(OBSIDIAN, INDIGO, indigo), alpha);
    }

    private ClickGuiStyle() {
    }
}
