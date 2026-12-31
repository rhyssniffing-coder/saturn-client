package dev.saturnclient.renderer;

public enum Theme {
    SATURN("Saturn Client", 0xFF8B3DFF, 0xFF5B21B6),
    HAUNT("Haunt", 0xFFFF7518, 0xFFB8420F),
    COFFEE("Coffee", 0xFFC69263, 0xFF8B5A3C),
    SAKURA("Sakura", 0xFFFF6FA8, 0xFFFFFFFF),
    GOON("Goon", 0xFFFFFFFF, 0xFFFFF3C4),
    CANDY("Candy", 0xFFFF4CC7, 0xFF7A61FF),
    FROST("Frost", 0xFF7DD3FC, 0xFF1D4ED8),
    CYBER_TEAL("Cyber Teal", 0xFF35E0C8, 0xFF0E8F8C),
    ORBIT_BLOOM("Orbit Bloom", 0xFFFFB86B, 0xFF9B6CFF, 0xFF141020, 0xFFFFF8EA, false),
    MONO_LOW_MOTION("Mono / Low Motion", 0xFFD8DCE6, 0xFF8A90A0, 0xFF101014, 0xFFF0F0F4, true),
    HIGH_CONTRAST("High Contrast", 0xFFFFE14D, 0xFFFFFFFF, 0xFF000000, 0xFFFFFFFF, false),
    // Ported Vape/CPP GUI accent themes
    VIOLET("Violet", 0xFF9E57FF, 0xFF21B8FF),
    SUNSET("Sunset", 0xFFFF4C8C, 0xFFFFB847),
    AQUA("Aqua", 0xFF2EE3E6, 0xFF4C7AFF),
    EMERALD("Emerald", 0xFF29F299, 0xFF2BB8DB),
    CRIMSON("Crimson", 0xFFFF3B5C, 0xFFFF8A3D),
    // Full looks with their own palette and full-screen procedural backdrop
    EVANGELION("Evangelion", 0xFF4CFF5C, 0xFFFF6B0A, 0xFF9E5CFF,
            0xFF0F081C, 0xFF08040F, 0.14f, Backdrop.HEX, "SPECIAL AGENCY NERV", true),
    EDGERUNNERS("Edgerunners", 0xFFFCEE0A, 0xFF00F0FF, 0xFFFF2A6D,
            0xFF070912, 0xFF04050C, 0.16f, Backdrop.SKYLINE, "EDGERUNNER MODE", true),
    WAIFU("Waifu", 0xFFFF80C2, 0xFF80D1FF, 0xFFCC9EFF,
            0xFF120A1C, 0xFF0D0615, 0.30f, Backdrop.DREAM, "WAIFU MODE", false),
    JUJUTSU("Jujutsu", 0xFF5CB8FF, 0xFFBD75FF, 0xFFFF476B,
            0xFF080916, 0xFF03040B, 0.14f, Backdrop.VOID, "CURSED ENERGY", true),
    CHAINSAW("Chainsaw", 0xFFFF4D1A, 0xFFF7E6C2, 0xFFFFC238,
            0xFF0F0505, 0xFF070202, 0.16f, Backdrop.PRESS, "CHAINSAW DEVIL", true),
    BLACK_HOLE("Black Hole", 0xFFFFAD3D, 0xFF99CCFF, 0xFFFF5C33,
            0xFF080609, 0xFF010103, 0.20f, Backdrop.HOLE, "EVENT HORIZON", true),
    // Original anime-style scenes
    LAST_TRAIN("Last Train", 0xFFFFC48A, 0xFF6FA8FF, 0xFFB8455A,
            0xFF120C14, 0xFF08060C, 0.20f, Backdrop.TRAIN, "LAST TRAIN HOME", false),
    HIGH_TIDE("High Tide", 0xFFFFC15E, 0xFFFF7A5C, 0xFF2FA6B8,
            0xFF0E0F1A, 0xFF070A12, 0.24f, Backdrop.TIDE, "OUT AT SEA", false),
    LANTERN_RIVER("Lantern River", 0xFFFFA64D, 0xFFFF6F91, 0xFF5B6BD6,
            0xFF0D0A1A, 0xFF06050F, 0.14f, Backdrop.LANTERNS, "FESTIVAL NIGHT", false),
    SUMMER_ROOF("Summer Roof", 0xFF6CC8FF, 0xFFFFE27A, 0xFF5FD6A0,
            0xFF0A1220, 0xFF060C16, 0.32f, Backdrop.ROOFTOP, "AFTER CLASS", false),
    STORMFRONT("Stormfront", 0xFF9FB8FF, 0xFFF2C15C, 0xFF4C6FB8,
            0xFF090D16, 0xFF04070D, 0.18f, Backdrop.STORM, "STORM WARNING", true),
    STARGAZER("Stargazer", 0xFF8FB4FF, 0xFFC79BFF, 0xFF3F66C8,
            0xFF080B1A, 0xFF04060F, 0.12f, Backdrop.LAKE, "MAKE A WISH", false),
    SPIRIT_GROVE("Spirit Grove", 0xFF9CF28A, 0xFF3FD9C4, 0xFF2E8F78,
            0xFF07130F, 0xFF030A08, 0.14f, Backdrop.GROVE, "DEEP FOREST", false),
    EMBER_PEAK("Ember Peak", 0xFFFF6A2B, 0xFFFFC24A, 0xFFA83250,
            0xFF140809, 0xFF0A0405, 0.18f, Backdrop.VOLCANO, "ERUPTION", true),
    SKY_ISLES("Sky Isles", 0xFFFF9FBE, 0xFF8FC7FF, 0xFFFFD79A,
            0xFF110D1E, 0xFF0B0814, 0.32f, Backdrop.ISLES, "ABOVE THE CLOUDS", false),
    AURORA_GATE("Aurora Gate", 0xFF5CF2B4, 0xFFA884FF, 0xFFE8503F,
            0xFF07101A, 0xFF03080F, 0.16f, Backdrop.AURORA, "NORTHERN LIGHTS", false),
    /** Stands for the player's own theme in use; UserThemes gives it its colors. Has to stay the last one. */
    CUSTOM("My theme", 0xFF8B3DFF, 0xFF37C8FF);

    /** Full-screen procedural backdrop drawn behind the GUI for the themed looks. */
    public enum Backdrop {
        NONE, SKYLINE, DREAM, HEX, VOID, PRESS, HOLE,
        TRAIN, TIDE, LANTERNS, ROOFTOP, STORM,
        LAKE, GROVE, VOLCANO, ISLES, AURORA,
        /** The player's own picture. */
        PICTURE
    }

    private static final int BASE = 0xFF0B0812;
    private static final int TEXT = 0xFFF6F2FF;

    /** Only CUSTOM ever changes after the start. */
    public final String title;
    public int primary;
    public int secondary;
    public int tertiary;
    public int ink;
    public int night;
    public float dim;
    public Backdrop backdrop;
    public final String tag;
    public final boolean techy;
    public int header;
    public int raised;
    public int disabled;
    public int muted;
    public int text;
    public int hudPanel;
    public int hudHeader;
    public final boolean lowMotion;

    Theme(String title, int primary, int secondary) {
        this(title, primary, secondary, BASE, TEXT, false);
    }

    Theme(String title, int primary, int secondary, int base, int text, boolean lowMotion) {
        this.title = title;
        this.primary = primary;
        this.secondary = secondary;
        this.tertiary = secondary;
        this.ink = base;
        this.night = base;
        this.dim = 0;
        this.backdrop = Backdrop.NONE;
        this.tag = "";
        this.techy = false;
        this.text = text;
        this.lowMotion = lowMotion;
        header = base;
        raised = layer(base, text, 0.18f);
        disabled = layer(base, text, 0.4f);
        muted = layer(base, text, 0.7f);
        hudPanel = base & 0xFFFFFF | 0xF2000000;
        hudHeader = layer(base, text, 0.04f);
    }

    Theme(String title, int a, int b, int c, int ink, int night, float dim,
          Backdrop backdrop, String tag, boolean techy) {
        this.title = title;
        this.primary = a;
        this.secondary = b;
        this.tertiary = c;
        this.ink = ink;
        this.night = night;
        this.dim = dim;
        this.backdrop = backdrop;
        this.tag = tag;
        this.techy = techy;
        this.text = TEXT;
        this.lowMotion = false;
        header = night;
        raised = layer(ink, TEXT, 0.18f);
        disabled = layer(ink, TEXT, 0.4f);
        muted = layer(ink, TEXT, 0.7f);
        hudPanel = ink & 0xFFFFFF | 0xF2000000;
        hudHeader = layer(ink, TEXT, 0.04f);
    }

    /** Gives the own theme a new look. */
    public void paint(int primary, int secondary, int tertiary, int base, int text, float dim, Backdrop backdrop) {
        if (this != CUSTOM) throw new IllegalStateException("Only the own theme can change");
        this.primary = primary;
        this.secondary = secondary;
        this.tertiary = tertiary;
        this.ink = base;
        this.night = base;
        this.dim = dim;
        this.backdrop = backdrop;
        this.text = text;
        header = base;
        raised = layer(base, text, 0.18f);
        disabled = layer(base, text, 0.4f);
        muted = layer(base, text, 0.7f);
        hudPanel = base & 0xFFFFFF | 0xF2000000;
        hudHeader = layer(base, text, 0.04f);
    }

    /** How many themes come with Saturn; they are the first ones of {@link #values()}. */
    public static int presets() {
        return CUSTOM.ordinal();
    }

    private static int layer(int base, int text, float amount) {
        int color = 0xFF000000;
        for (int shift = 0; shift < 24; shift += 8) {
            int from = base >>> shift & 255;
            int to = text >>> shift & 255;
            color |= Math.round(from + (to - from) * amount) << shift;
        }
        return color;
    }

    public static Theme named(String title) {
        for (Theme theme : values()) if (theme.title.equals(title)) return theme;
        return SATURN;
    }
}
