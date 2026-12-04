package dev.saturnclient.renderer;

/** Saturn Client's shared "orbit" visual language for GUI and HUD surfaces. */
public final class SaturnStyle {
    public static final int GOLD = 0xFFD7A94A;
    public static final int GOLD_SOFT = 0x66D7A94A;
    public static final int DANGER = 0xFFE45858;
    public static final int FROST = 0xFFB9D7FF;

    private static final int VOID = 0xFF0A0712;

    public static int panel() {
        return alpha(mix(VOID, ThemeColors.primary(), 0.10f), 0xF2);
    }

    public static int panelSoft() {
        return alpha(mix(VOID, ThemeColors.secondary(), 0.16f), 0xEC);
    }

    public static int panelInset() {
        return alpha(mix(VOID, ThemeColors.primary(), 0.04f), 0xF7);
    }

    public static int panelHeader() {
        return alpha(mix(VOID, ThemeColors.text(), 0.05f), 0xF2);
    }

    public static int menuBackdrop() {
        return alpha(mix(VOID, ThemeColors.secondary(), 0.18f), 0xFF);
    }

    public static int menuPanel() {
        return alpha(mix(VOID, ThemeColors.secondary(), 0.14f), 0xFC);
    }

    public static int menuCard() {
        return alpha(mix(VOID, ThemeColors.primary(), 0.16f), 0xFC);
    }

    public static int menuDetail() {
        return alpha(mix(VOID, ThemeColors.secondary(), 0.18f), 0xF8);
    }

    public static int menuControl() {
        return alpha(mix(VOID, ThemeColors.primary(), 0.20f), 0xFF);
    }

    public static int menuInset() {
        return alpha(mix(VOID, ThemeColors.text(), 0.04f), 0xF5);
    }

    public static int hover() {
        return alpha(ThemeColors.primary(), 0x24);
    }

    public static int border() {
        return alpha(ThemeColors.primary(), 0x55);
    }

    public static int borderSoft() {
        return alpha(ThemeColors.text(), 0x16);
    }

    public static int divider() {
        return alpha(ThemeColors.text(), 0x12);
    }

    public static int accent() {
        return ThemeColors.primary();
    }

    public static int accentSoft() {
        return alpha(ThemeColors.primary(), 0x66);
    }

    public static int secondary() {
        return ThemeColors.secondary();
    }

    public static int ring() {
        return GOLD;
    }

    public static int ringSoft() {
        return GOLD_SOFT;
    }

    public static int text() {
        return ThemeColors.text();
    }

    public static int muted() {
        return ThemeColors.muted();
    }

    public static int track() {
        return alpha(mix(VOID, ThemeColors.text(), 0.12f), 0xFF);
    }

    public static int good() {
        return GOLD;
    }

    public static int caution() {
        return 0xFFE7B859;
    }

    public static int danger() {
        return DANGER;
    }

    public static int poison() {
        return alpha(ThemeColors.primary(), 0xE6);
    }

    public static int frozen() {
        return FROST;
    }

    public static int absorption() {
        return GOLD;
    }

    public static int alpha(int color, int value) {
        return color & 0xFFFFFF | value << 24;
    }

    public static int alpha(int color, float amount) {
        return alpha(color, Math.round(255 * Math.clamp(amount, 0, 1)));
    }

    public static int mix(int from, int to, float amount) {
        float t = Math.clamp(amount, 0, 1);
        int color = 0xFF000000;
        for (int shift = 0; shift < 24; shift += 8) {
            int channel = Math.round((from >>> shift & 255) + ((to >>> shift & 255) - (from >>> shift & 255)) * t);
            color |= channel << shift;
        }
        return color;
    }

    /** Draws a small Saturn mark: themed core, gold ring, and a spinning orbit line. */
    public static void orbit(Renderer2D renderer, float centerX, float centerY, float radius) {
        float t = (System.currentTimeMillis() % 3600_000L) / 1000f;
        float angle = t * 1.8f;
        float cos = (float) Math.cos(angle);
        float sin = (float) Math.sin(angle);
        float tilt = 0.28f;
        float rx = radius * 1.25f;
        float ry = radius * 0.34f;
        float x1 = centerX - cos * rx - sin * ry * tilt;
        float y1 = centerY - sin * rx + cos * ry;
        float x2 = centerX + cos * rx + sin * ry * tilt;
        float y2 = centerY + sin * rx - cos * ry;
        renderer.sdf.circle(centerX, centerY, radius, alpha(ring(), 0x55));
        renderer.sdf.circle(centerX, centerY, radius * 0.62f, panelInset());
        renderer.sdf.circle(centerX, centerY, radius * 0.26f, ring());
        renderer.sdf.roundLine(x1, y1, x2, y2, Math.max(1, radius * 0.12f), ring());
    }

    private SaturnStyle() {
    }
}
