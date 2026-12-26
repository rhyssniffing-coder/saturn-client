package dev.saturnclient.renderer;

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
        };
        if (scene == 0 || !(w > 0 && h > 0)) return;
        float halfW = w / h / 2;
        BackdropCache.MENU.draw(r, w, h, scene, still, () ->
                SceneShaders.quad(r, Pipelines.THEME_SCENE, 0, 0, w, h, -halfW, -0.5f, halfW, 0.5f,
                        theme.primary, theme.secondary, theme.tertiary, time, scene));
    }

    /** Moving light in the theme's colours over the blurred world, for the themes without a scene of their own. */
    public static void drift(Renderer2D r, Theme theme, float w, float h, float time) {
        if (!(w > 0 && h > 0)) return;
        float halfW = w / h / 2;
        SceneShaders.quad(r, Pipelines.THEME_SCENE, 0, 0, w, h, -halfW, -0.5f, halfW, 0.5f,
                theme.primary, theme.secondary, theme.tertiary, time, 17);
    }
}
