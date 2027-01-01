package dev.saturnclient.systems.themes;

import dev.saturnclient.renderer.Theme;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;

/**
 * The own theme a config was saved with. A config only names its theme, which says everything about one that comes with
 * Saturn; for an own theme its look is saved next to that. Only used on the client thread.
 */
public final class ConfigTheme {
    private static final Logger LOGGER = LoggerFactory.getLogger(ConfigTheme.class);

    /** The pictures behind a theme, read from the server. */
    public record Pictures(byte[] full, byte[] small) {
    }

    private ConfigTheme() {
    }

    /** Describes the own theme in use for a config on this computer, or null when there is none. */
    public static JsonObject save() {
        UserTheme theme = UserThemes.active();
        if (theme == null) return null;
        var data = new JsonObject();
        data.addProperty("id", theme.id);
        data.addProperty("title", theme.title);
        data.addProperty("author", theme.author);
        data.addProperty("online", theme.online);
        data.add("look", theme.look());
        return data;
    }

    /**
     * Rebuilds a description so that it may travel, or gives null when it isn't one. The picture itself never travels with a
     * config: when the theme is shared online the config points to it there, otherwise only the colors go along.
     */
    public static JsonObject portable(JsonElement element) {
        if (!(element instanceof JsonObject data) || !(data.get("look") instanceof JsonObject look)) return null;
        var theme = new UserTheme("00000000", UserTheme.clean(text(data, "title")));
        if (theme.title.isEmpty()) theme.title = "My theme";
        theme.readLook(look);
        String online = text(data, "online"), author = text(data, "author");
        if (!online.matches("[0-9a-f]{32}")) online = "";
        if (theme.hasPicture() && online.isEmpty()) theme.scene = Theme.Backdrop.NONE;
        var result = new JsonObject();
        result.addProperty("title", theme.title);
        result.addProperty("author", author.matches("[A-Za-z0-9_]{1,16}") ? author : "");
        result.addProperty("online", theme.hasPicture() ? online : "");
        result.add("look", theme.look());
        return result;
    }

    /** Where the picture of a described theme is on the server, or empty when it has none. */
    public static String picture(JsonElement element) {
        JsonObject data = portable(element);
        return data == null ? "" : text(data, "online");
    }

    /**
     * Switches to the described theme. One that is already among the own themes is used again, any other is added.
     * False when there is no room for another one.
     */
    public static boolean use(JsonObject data, String author, Pictures pictures) {
        if (!(data.get("look") instanceof JsonObject saved)) return false;
        String id = text(data, "id");
        for (UserTheme own : UserThemes.all()) {
            if (own.id.equals(id)) {
                UserThemes.use(own);
                return true;
            }
        }
        var wanted = new UserTheme("00000000", "");
        wanted.readLook(saved);
        for (UserTheme own : UserThemes.all()) {
            if (sameLook(own, wanted)) {
                UserThemes.use(own);
                return true;
            }
        }
        if (pictures == null && wanted.hasPicture()) wanted.scene = Theme.Backdrop.NONE;
        String title = UserTheme.clean(text(data, "title")), maker = text(data, "author");
        UserTheme theme = UserThemes.add(title.isEmpty() ? "My theme" : title, maker.isEmpty() ? author : maker, wanted.look());
        if (theme == null) return false;
        if (theme.hasPicture()) {
            try {
                ThemePictures.keep(theme, pictures.full(), pictures.small());
                theme.picture = 1;
            } catch (IOException error) {
                LOGGER.warn("Could not keep the picture of a config's theme", error);
                theme.scene = Theme.Backdrop.NONE;
            }
        }
        UserThemes.use(theme);
        return true;
    }

    /** The same look, also when one of them had to leave its picture behind. */
    private static boolean sameLook(UserTheme own, UserTheme wanted) {
        JsonObject look = own.look();
        if (look.toString().equals(wanted.look().toString())) return true;
        if (!own.hasPicture() || wanted.scene != Theme.Backdrop.NONE) return false;
        look.addProperty("scene", "none");
        return look.toString().equals(wanted.look().toString());
    }

    private static String text(JsonObject data, String key) {
        return data.has(key) && data.get(key).isJsonPrimitive() ? data.get(key).getAsString() : "";
    }
}
