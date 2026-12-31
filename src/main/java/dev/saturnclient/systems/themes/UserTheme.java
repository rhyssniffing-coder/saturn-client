package dev.saturnclient.systems.themes;

import dev.saturnclient.audio.MenuSounds;
import dev.saturnclient.renderer.Theme;

import com.google.gson.JsonObject;

import java.util.Locale;

/** A theme the player made or added: colors, what is behind the menu, and how the menu sounds. */
public final class UserTheme {
    public static final int MIN_TITLE = 3, MAX_TITLE = 24;
    public static final float MAX_DIM = .8f, MIN_PITCH = .7f, MAX_PITCH = 1.4f;

    /** Names the files of this theme; never shown. */
    public final String id;
    public String title;
    public int primary = 0xFF8B3DFF;
    public int secondary = 0xFF37C8FF;
    public int tertiary = 0xFFFF5CA8;
    public int base = 0xFF0B0812;
    public int text = 0xFFF6F2FF;
    public Theme.Backdrop scene = Theme.Backdrop.NONE;
    /** How much of the base color lies over the background, 0 to {@link #MAX_DIM}. */
    public float dim = .15f;
    /** A picture slowly moves and zooms. */
    public boolean drift = true;
    public MenuSounds sounds = MenuSounds.SATURN;
    public float pitch = 1;
    public float volume = 1;
    /** Who made it, for a theme that was added from the online list; otherwise empty. */
    public String author = "";
    /** Its place on the server, or empty while it is only on this computer. */
    public String online = "";
    /** Goes up with every new picture, so that a changed one is loaded again. */
    public int picture;

    public UserTheme(String id, String title) {
        this.id = id;
        this.title = title;
    }

    /** Starts from the look of another theme. */
    public void copyColors(Theme from) {
        primary = from.primary;
        secondary = from.secondary;
        tertiary = from.tertiary;
        base = from.ink;
        text = from.text;
    }

    public void copyLook(UserTheme from) {
        readLook(from.look());
        author = from.author;
    }

    public boolean hasPicture() {
        return scene == Theme.Backdrop.PICTURE;
    }

    /** Everything another player needs to see this theme, except its picture. */
    public JsonObject look() {
        var look = new JsonObject();
        look.addProperty("primary", hex(primary));
        look.addProperty("secondary", hex(secondary));
        look.addProperty("tertiary", hex(tertiary));
        look.addProperty("base", hex(base));
        look.addProperty("text", hex(text));
        look.addProperty("scene", scene.name().toLowerCase(Locale.ROOT));
        look.addProperty("dim", Math.round(dim * 100));
        look.addProperty("drift", drift);
        look.addProperty("sounds", sounds.key);
        look.addProperty("pitch", Math.round(pitch * 100));
        look.addProperty("volume", Math.round(volume * 100));
        return look;
    }

    /** Takes over a look; whatever is missing or makes no sense stays as it was. */
    public void readLook(JsonObject look) {
        primary = color(look, "primary", primary);
        secondary = color(look, "secondary", secondary);
        tertiary = color(look, "tertiary", tertiary);
        base = color(look, "base", base);
        text = color(look, "text", text);
        String name = string(look, "scene");
        for (Theme.Backdrop each : Theme.Backdrop.values()) if (each.name().equalsIgnoreCase(name)) scene = each;
        dim = Math.clamp(number(look, "dim", Math.round(dim * 100)) / 100f, 0, MAX_DIM);
        if (look.has("drift") && look.get("drift").isJsonPrimitive()) drift = look.get("drift").getAsBoolean();
        String set = string(look, "sounds");
        for (MenuSounds each : MenuSounds.values()) if (each.key.equals(set)) sounds = each;
        pitch = Math.clamp(number(look, "pitch", Math.round(pitch * 100)) / 100f, MIN_PITCH, MAX_PITCH);
        volume = Math.clamp(number(look, "volume", Math.round(volume * 100)) / 100f, 0, 1);
    }

    JsonObject save() {
        JsonObject data = look();
        data.addProperty("id", id);
        data.addProperty("title", title);
        data.addProperty("author", author);
        data.addProperty("online", online);
        data.addProperty("picture", picture);
        return data;
    }

    static UserTheme load(JsonObject data) {
        String id = string(data, "id"), title = clean(string(data, "title"));
        if (!id.matches("[0-9a-f]{8}")) return null;
        var theme = new UserTheme(id, title.isEmpty() ? "My theme" : title);
        theme.readLook(data);
        String author = string(data, "author"), online = string(data, "online");
        if (author.matches("[A-Za-z0-9_]{1,16}")) theme.author = author;
        if (online.matches("[0-9a-f]{32}")) theme.online = online;
        theme.picture = Math.max(0, number(data, "picture", 0));
        return theme;
    }

    /** Names are plain letters and numbers, because other players may see them. */
    public static String clean(String title) {
        String plain = title.replaceAll("[^A-Za-z0-9 _.-]", "").strip();
        while (!plain.isEmpty() && !Character.isLetterOrDigit(plain.charAt(0))) plain = plain.substring(1);
        while (plain.endsWith(".") || plain.endsWith(" ")) plain = plain.substring(0, plain.length() - 1);
        return plain.length() > MAX_TITLE ? clean(plain.substring(0, MAX_TITLE)) : plain;
    }

    public static String hex(int color) {
        return String.format(Locale.ROOT, "#%06x", color & 0xFFFFFF);
    }

    private static int color(JsonObject data, String key, int fallback) {
        String value = string(data, key);
        return value.matches("#[0-9a-fA-F]{6}") ? 0xFF000000 | Integer.parseInt(value.substring(1), 16) : fallback;
    }

    private static String string(JsonObject data, String key) {
        return data.has(key) && data.get(key).isJsonPrimitive() ? data.get(key).getAsString() : "";
    }

    private static int number(JsonObject data, String key, int fallback) {
        try {
            return data.has(key) ? data.get(key).getAsInt() : fallback;
        } catch (RuntimeException wrong) {
            return fallback;
        }
    }
}
