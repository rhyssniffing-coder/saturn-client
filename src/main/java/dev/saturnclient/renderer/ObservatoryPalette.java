package dev.saturnclient.renderer;

/**
 * Colour sets for the Observatory title screen. Every visible colour in the
 * scene (sky, nebula, planet, podium, UI glow) is derived from one of these, so
 * switching theme recolours the whole menu in one smooth cross-fade.
 */
public final class ObservatoryPalette {
    public static final String[] THEMES = {"Nebula", "Naruto", "Miku", "Zoro", "Custom"};

    /** Upper sky, horizon sky, lowest sky. */
    public int skyTop, skyMid, skyLow;
    /** Main nebula hues: cosmic purple, neon cyan, deep indigo. */
    public int nebulaA, nebulaB, nebulaC;
    /** UI glow / emissive colour. */
    public int accent;
    /** Planet lit side, planet night side, ring colour. */
    public int planetLight, planetDark, ring;

    public ObservatoryPalette() {
        set(named("Nebula", 0, 0, 0));
    }

    public static ObservatoryPalette named(String theme, int customA, int customB, int customC) {
        ObservatoryPalette p = new ObservatoryPalette(true);
        switch (theme) {
            case "Naruto" -> p.colors(0x120A02, 0x3A2406, 0x5A3608,
                    0xFACC15, 0xFB923C, 0xB45309, 0xFDE68A, 0xFFF7CC, 0x5A3506, 0xFCD34D);
            case "Miku" -> p.colors(0x021014, 0x063946, 0x0B5563,
                    0x22D3EE, 0x67E8F9, 0x0891B2, 0xA5F3FC, 0xE0FBFF, 0x0A4552, 0x99F6E4);
            case "Zoro" -> p.colors(0x02110A, 0x063A24, 0x0B5635,
                    0x34D399, 0xA3E635, 0x059669, 0x86EFAC, 0xE6FFF1, 0x0A4A2D, 0xBBF7D0);
            case "Custom" -> {
                int a = customA & 0xFFFFFF;
                int b = customB & 0xFFFFFF;
                int c = customC & 0xFFFFFF;
                p.colors(rgb(mix(0x020208, c, 0.10f)), rgb(mix(0x05040E, c, 0.28f)), rgb(mix(0x080612, a, 0.30f)),
                        a, b, c, rgb(mix(b, 0xFFFFFF, 0.35f)), rgb(mix(a, 0xFFFFFF, 0.82f)),
                        rgb(mix(c, 0x000000, 0.55f)), rgb(mix(b, 0xFFFFFF, 0.55f)));
            }
            default -> p.colors(0x04051A, 0x170E44, 0x2A1662,
                    0x8B45F0, 0x22D3EE, 0x3B2BB8, 0x7FE9FF, 0xF3DDFF, 0x351A6A, 0xCDBBFF);
        }
        return p;
    }

    private ObservatoryPalette(boolean ignored) {
    }

    private void colors(int skyTop, int skyMid, int skyLow, int a, int b, int c, int accent,
                        int planetLight, int planetDark, int ring) {
        this.skyTop = 0xFF000000 | skyTop;
        this.skyMid = 0xFF000000 | skyMid;
        this.skyLow = 0xFF000000 | skyLow;
        this.nebulaA = 0xFF000000 | a;
        this.nebulaB = 0xFF000000 | b;
        this.nebulaC = 0xFF000000 | c;
        this.accent = 0xFF000000 | accent;
        this.planetLight = 0xFF000000 | planetLight;
        this.planetDark = 0xFF000000 | planetDark;
        this.ring = 0xFF000000 | ring;
    }

    public void set(ObservatoryPalette other) {
        copyFrom(other);
    }

    public void copyFrom(ObservatoryPalette other) {
        skyTop = other.skyTop;
        skyMid = other.skyMid;
        skyLow = other.skyLow;
        nebulaA = other.nebulaA;
        nebulaB = other.nebulaB;
        nebulaC = other.nebulaC;
        accent = other.accent;
        planetLight = other.planetLight;
        planetDark = other.planetDark;
        ring = other.ring;
    }

    /** Moves this palette toward {@code target} by {@code amount} (0..1). */
    public void approach(ObservatoryPalette target, float amount) {
        skyTop = mix(skyTop, target.skyTop, amount);
        skyMid = mix(skyMid, target.skyMid, amount);
        skyLow = mix(skyLow, target.skyLow, amount);
        nebulaA = mix(nebulaA, target.nebulaA, amount);
        nebulaB = mix(nebulaB, target.nebulaB, amount);
        nebulaC = mix(nebulaC, target.nebulaC, amount);
        accent = mix(accent, target.accent, amount);
        planetLight = mix(planetLight, target.planetLight, amount);
        planetDark = mix(planetDark, target.planetDark, amount);
        ring = mix(ring, target.ring, amount);
    }

    /** Linear ARGB mix. */
    public static int mix(int from, int to, float amount) {
        float t = Math.clamp(amount, 0, 1);
        int a = Math.round(((from >>> 24) & 0xFF) + (((to >>> 24) & 0xFF) - ((from >>> 24) & 0xFF)) * t);
        int r = Math.round(((from >> 16) & 0xFF) + (((to >> 16) & 0xFF) - ((from >> 16) & 0xFF)) * t);
        int g = Math.round(((from >> 8) & 0xFF) + (((to >> 8) & 0xFF) - ((from >> 8) & 0xFF)) * t);
        int b = Math.round((from & 0xFF) + ((to & 0xFF) - (from & 0xFF)) * t);
        return a << 24 | r << 16 | g << 8 | b;
    }

    /** Colour with an explicit 0..1 alpha. */
    public static int alpha(int color, float amount) {
        return (color & 0xFFFFFF) | Math.round(255 * Math.clamp(amount, 0, 1)) << 24;
    }

    /** Multiplies RGB by {@code factor}, keeping alpha. */
    public static int shade(int color, float factor) {
        int r = Math.min(255, Math.round(((color >> 16) & 0xFF) * factor));
        int g = Math.min(255, Math.round(((color >> 8) & 0xFF) * factor));
        int b = Math.min(255, Math.round((color & 0xFF) * factor));
        return (color & 0xFF000000) | r << 16 | g << 8 | b;
    }

    private static int rgb(int color) {
        return color & 0xFFFFFF;
    }
}
