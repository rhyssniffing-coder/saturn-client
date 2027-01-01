package dev.saturnclient.systems.modules;

import com.google.gson.JsonArray;
import com.google.gson.JsonParser;
import dev.saturnclient.systems.config.SafeFiles;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Set;

/** Modules marked with a star in the menu. They lead every list. Kept on this computer, not in configs. */
public final class Favorites {
    private static final Logger LOGGER = LoggerFactory.getLogger("Saturn Client");
    private static final Path FILE = FabricLoader.getInstance().getGameDir().resolve("Saturn Client").resolve("favorites.json");
    private static final Set<String> NAMES = new LinkedHashSet<>();
    private static boolean loaded;

    private Favorites() {
    }

    public static boolean any() {
        load();
        return !NAMES.isEmpty();
    }

    public static boolean has(Module module) {
        load();
        return NAMES.contains(module.name());
    }

    /** Returns whether the module has a star now. */
    public static boolean toggle(Module module) {
        load();
        boolean added = NAMES.add(module.name());
        if (!added) NAMES.remove(module.name());
        save();
        return added;
    }

    private static void load() {
        if (loaded) return;
        loaded = true;
        if (!Files.isRegularFile(FILE)) return;
        try {
            for (var name : JsonParser.parseString(Files.readString(FILE)).getAsJsonArray()) NAMES.add(name.getAsString());
        } catch (IOException | RuntimeException error) {
            LOGGER.error("Could not read the favorite modules", error);
            SafeFiles.keepUnreadable(FILE);
        }
    }

    private static void save() {
        JsonArray names = new JsonArray();
        NAMES.forEach(names::add);
        try {
            SafeFiles.write(FILE, names.toString());
        } catch (IOException error) {
            LOGGER.error("Could not save the favorite modules", error);
        }
    }
}
