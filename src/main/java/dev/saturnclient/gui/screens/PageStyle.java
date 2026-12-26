package dev.saturnclient.gui.screens;

import dev.saturnclient.renderer.HudStyle;
import dev.saturnclient.renderer.Renderer2D;
import dev.saturnclient.renderer.SaturnStyle;
import dev.saturnclient.renderer.TextRenderer;

/** What the wide pages of the menu, Keybinds and Configs, have in common: flat dark cards, buttons and type. */
final class PageStyle {
    /** The wide pages are laid out this wide and then scaled to the room they get. */
    static final float WIDTH = 1048;
    static final float CARD_RADIUS = 10;
    static final float BUTTON_RADIUS = 8;
    static final float BUTTON_HEIGHT = 30;
    static final float TITLE = 13;
    static final float TEXT = 10.5f;

    private PageStyle() {
    }

    /** Card colour; hover runs from 0 to 1. */
    static int card(float hover) {
        return SaturnStyle.alpha(SaturnStyle.mix(HudStyle.base(), 0xFFFFFFFF, .06f + .04f * hover), 0xE0);
    }

    static void card(Renderer2D r, float x, float y, float w, float h, float hover) {
        r.sdf.roundedRect(x, y, w, h, CARD_RADIUS, card(hover));
        r.sdf.border(x, y, w, h, CARD_RADIUS, 1, glow(0x22, 0x55, hover));
    }

    /** A button. The main one of a group is filled with the theme colour. */
    static void button(Renderer2D r, String text, float x, float y, float w, float h, float hover, boolean main) {
        int accent = SaturnStyle.accent();
        int fill = main ? SaturnStyle.mix(accent, 0xFFFFFFFF, .14f * hover) : glow(0x14, 0x30, hover);
        r.sdf.roundedRect(x, y, w, h, BUTTON_RADIUS, fill);
        if (!main) r.sdf.border(x, y, w, h, BUTTON_RADIUS, 1, glow(0x1E, 0x55, hover));
        int ink = main ? HudStyle.on(accent) : SaturnStyle.mix(0xFFC4C6D4, 0xFFFFFFFF, hover);
        semibold(r).centeredInBox(text, x, y, w, h, 11, ink);
    }

    /** White that gets stronger with hover, for edges and quiet fills. */
    static int glow(int rest, int lit, float hover) {
        return Math.round(rest + (lit - rest) * hover) << 24 | 0xFFFFFF;
    }

    static TextRenderer semibold(Renderer2D r) {
        return r.text.withFont(TextRenderer.Font.INTER_SEMIBOLD);
    }

    static TextRenderer heavy(Renderer2D r) {
        return r.text.withFont(TextRenderer.Font.HITMARKER);
    }
}
