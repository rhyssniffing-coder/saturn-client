package dev.saturnclient.renderer;

import dev.saturnclient.systems.themes.ThemePictures;
import dev.saturnclient.systems.themes.UserTheme;
import dev.saturnclient.systems.themes.UserThemes;

/**
 * Full-screen animated backdrops for the themed GUI looks. Each one is a scene in theme_scene.fsh, drawn per pixel
 * at the window's own resolution, so nothing is stretched and no edges show.
 */
public final class ThemeBackdrop {
    private ThemeBackdrop() {
    }

    /** {@code still} is the menu's reduced animations setting: {@code time} stands still and the scene is drawn once. */
    public static void draw(Renderer2D r, Theme theme, float w, float h, float time, boolean still) {
        // Same numbers as the scene list at the top of theme_scene.fsh.
        int scene = switch (theme.backdrop) {
            case NONE -> 0;
            case SKYLINE -> 1;
            case DREAM -> 2;
            case HEX -> 3;
            case VOID -> 4;
            case PRESS -> 5;
            case HOLE -> 6;
            case TRAIN -> 7;
            case TIDE -> 8;
            case LANTERNS -> 9;
            case ROOFTOP -> 10;
            case STORM -> 11;
            case LAKE -> 12;
            case GROVE -> 13;
            case VOLCANO -> 14;
            case ISLES -> 15;
            case AURORA -> 16;
            case PICTURE -> -1;
        };
        if (scene == 0 || !(w > 0 && h > 0)) return;
        if (scene < 0) {
            picture(r, theme, w, h, still ? 0 : time);
            return;
        }
        float halfW = w / h / 2;
        // The own theme can change its colors at any time, so they are part of what makes a remembered picture valid.
        long look = theme != Theme.CUSTOM ? 0 : (theme.primary * 31L + theme.secondary) * 31L + theme.tertiary;
        BackdropCache.MENU.draw(r, w, h, look * 64 + scene, still, () ->
                SceneShaders.quad(r, Pipelines.THEME_SCENE, 0, 0, w, h, -halfW, -0.5f, halfW, 0.5f,
                        theme.primary, theme.secondary, theme.tertiary, time, scene));
        if (theme == Theme.CUSTOM) shade(r, theme, w, h);
    }

    private static void shade(Renderer2D r, Theme theme, float w, float h) {
        if (theme.dim > .001f) r.fill(0, 0, w, h, SaturnStyle.alpha(theme.ink, theme.dim), false);
    }

    /** The player's own picture over the whole screen, cut where the shape differs, with a slow drift if they want it. */
    private static void picture(Renderer2D r, Theme theme, float w, float h, float time) {
        UserTheme own = UserThemes.active();
        ThemePictures.Picture picture = own == null ? null : ThemePictures.full(own);
        if (picture == null) {
            r.fill(0, 0, w, h, theme.ink | 0xFF000000, false);
            return;
        }
        boolean moving = own.drift && time > 0;
        float zoom = moving ? 1.09f + .04f * (float) Math.sin(time * .11) : 1;
        float across = Math.min(1, w / h * picture.height() / picture.width()) / zoom;
        float down = Math.min(1, h / w * picture.width() / picture.height()) / zoom;
        float u = (1 - across) / 2, v = (1 - down) / 2;
        if (moving) {
            u += Math.min(u, .03f) * (float) Math.sin(time * .083);
            v += Math.min(v, .03f) * (float) Math.sin(time * .061 + 1);
        }
        r.textures.region(picture.texture(), 0, 0, w, h, u, v, u + across, v + down, -1);
        shade(r, theme, w, h);
    }

    /** Moving light in the theme's colours over the blurred world, for the themes without a scene of their own. */
    public static void drift(Renderer2D r, Theme theme, float w, float h, float time) {
        if (!(w > 0 && h > 0)) return;
        float halfW = w / h / 2;
        SceneShaders.quad(r, Pipelines.THEME_SCENE, 0, 0, w, h, -halfW, -0.5f, halfW, 0.5f,
                theme.primary, theme.secondary, theme.tertiary, time, 17);
    }
}
