package dev.saturnclient.systems.themes;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.renderer.Theme;
import dev.saturnclient.settings.ModeSetting;
import dev.saturnclient.settings.Setting;
import dev.saturnclient.systems.config.SafeFiles;
import dev.saturnclient.systems.modules.client.ClickGuiModule;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * The player's own themes, kept in "Saturn Client/themes". One of them at a time is painted onto {@link Theme#CUSTOM};
 * from there it colors the menu, the HUD and the cape like any other theme. Only used on the client thread.
 */
public final class UserThemes {
    public static final int MAX = 60;
    private static final Logger LOGGER = LoggerFactory.getLogger(UserThemes.class);
    private static final long SAVE_DELAY = 700_000_000L;
    private static final List<UserTheme> THEMES = new ArrayList<>();
    private static UserTheme active;
    private static boolean loaded;
    private static long changedAt;
    private static boolean dirty;

    private UserThemes() {
    }

    static Path folder() {
        return FabricLoader.getInstance().getGameDir().resolve("Saturn Client").resolve("themes");
    }

    private static Path file() {
        return folder().resolve("themes.json");
    }

    /** Reads the saved themes once; called when the game starts. */
    public static void load() {
        if (loaded) return;
        loaded = true;
        if (!Files.isRegularFile(file())) return;
        try {
            JsonObject root = JsonParser.parseString(Files.readString(file())).getAsJsonObject();
            for (JsonElement each : root.getAsJsonArray("themes")) {
                UserTheme theme = UserTheme.load(each.getAsJsonObject());
                if (theme != null && THEMES.size() < MAX) THEMES.add(theme);
            }
            String chosen = root.has("active") ? root.get("active").getAsString() : "";
            for (UserTheme theme : THEMES) if (theme.id.equals(chosen)) active = theme;
        } catch (IOException | RuntimeException error) {
            LOGGER.error("Could not read the own themes", error);
            SafeFiles.keepUnreadable(file());
        }
        if (active == null && !THEMES.isEmpty()) active = THEMES.getFirst();
        paint();
    }

    public static List<UserTheme> all() {
        return Collections.unmodifiableList(THEMES);
    }

    /** The own theme chosen last, or null. It is only in use while {@link #inUse()} says so. */
    public static UserTheme active() {
        return active;
    }

    public static boolean inUse() {
        return active != null && menu().theme() == Theme.CUSTOM;
    }

    public static boolean inUse(UserTheme theme) {
        return theme == active && inUse();
    }

    private static ClickGuiModule menu() {
        return SaturnClient.MODULES.get(ClickGuiModule.class);
    }

    /** Switches the menu, HUD and sounds over to this theme. */
    public static void use(UserTheme theme) {
        active = theme;
        paint();
        select(Theme.CUSTOM);
        changed();
    }

    public static void select(Theme theme) {
        for (Setting<?> setting : menu().settings()) {
            if (setting instanceof ModeSetting mode && mode.name().equals("Theme")) mode.selectChoice(theme.title);
        }
    }

    /** A new theme that starts with the look of the one in use, or null when there are too many. */
    public static UserTheme create() {
        if (THEMES.size() >= MAX) return null;
        var theme = new UserTheme(freshId(), freshTitle("My theme"));
        Theme now = menu().theme();
        if (inUse()) {
            theme.copyLook(active);
            theme.author = "";
            if (theme.hasPicture()) theme.scene = Theme.Backdrop.NONE;
        } else {
            theme.copyColors(now);
            theme.scene = now.backdrop;
        }
        THEMES.addFirst(theme);
        use(theme);
        return theme;
    }

    /** Puts a theme from the online list among the own ones. */
    static UserTheme add(String title, String author, JsonObject look) {
        if (THEMES.size() >= MAX) return null;
        var theme = new UserTheme(freshId(), freshTitle(title));
        theme.readLook(look);
        theme.author = author;
        THEMES.addFirst(theme);
        changed();
        return theme;
    }

    public static UserTheme duplicate(UserTheme from) {
        if (THEMES.size() >= MAX) return null;
        var theme = new UserTheme(freshId(), freshTitle(from.title));
        theme.copyLook(from);
        if (from.hasPicture()) {
            theme.picture = 1;
            if (!ThemePictures.copy(from, theme)) theme.scene = Theme.Backdrop.NONE;
        }
        THEMES.add(THEMES.indexOf(from) + 1, theme);
        changed();
        return theme;
    }

    public static void delete(UserTheme theme) {
        boolean used = inUse(theme);
        THEMES.remove(theme);
        ThemePictures.delete(theme);
        if (theme == active) {
            active = THEMES.isEmpty() ? null : THEMES.getFirst();
            if (used) select(Theme.SATURN);
            paint();
        }
        changed();
    }

    /** Call after every change; shows it at once and saves it a moment later. */
    public static void changed() {
        paint();
        dirty = true;
        changedAt = System.nanoTime();
    }

    private static void paint() {
        if (active != null) {
            Theme.CUSTOM.paint(active.primary, active.secondary, active.tertiary, active.base, active.text, active.dim, active.scene);
        }
    }

    /** Saves when the last change is a moment ago; {@code now} doesn't wait for that. */
    public static void settle(boolean now) {
        if (!dirty || !now && System.nanoTime() - changedAt < SAVE_DELAY) return;
        dirty = false;
        var root = new JsonObject();
        root.addProperty("version", 1);
        root.addProperty("active", active == null ? "" : active.id);
        var list = new JsonArray();
        for (UserTheme theme : THEMES) list.add(theme.save());
        root.add("themes", list);
        try {
            SafeFiles.write(file(), new GsonBuilder().setPrettyPrinting().create().toJson(root));
        } catch (IOException error) {
            LOGGER.error("Could not save the own themes", error);
        }
    }

    public static boolean titleTaken(String title, UserTheme except) {
        return THEMES.stream().anyMatch(theme -> theme != except && theme.title.equalsIgnoreCase(title));
    }

    private static String freshTitle(String wanted) {
        String title = wanted;
        for (int i = 2; titleTaken(title, null); i++) {
            String end = " " + i;
            title = wanted.substring(0, Math.min(wanted.length(), UserTheme.MAX_TITLE - end.length())).strip() + end;
        }
        return title;
    }

    private static String freshId() {
        String id;
        do {
            id = String.format("%08x", ThreadLocalRandom.current().nextInt());
        } while (taken(id));
        return id;
    }

    private static boolean taken(String id) {
        return THEMES.stream().anyMatch(theme -> theme.id.equals(id));
    }
}
