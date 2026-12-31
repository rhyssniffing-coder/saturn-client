package dev.saturnclient.gui.screens;

import dev.saturnclient.systems.config.SafeFiles;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** How the figure of each bot looks on the Bots page. Kept in a file of its own, because it is taste and not part of a config. */
final class BotLook {
    static final List<String> SKINS = List.of("Chrome", "Magma", "Shadow", "Circuit", "Ringed", "Yours");
    static final List<String> ARMOR = List.of("None", "Iron", "Diamond", "Netherite");
    static final List<String> POSES = List.of("Ready", "Relaxed", "Sneaking", "Walking", "Swinging");
    static final List<String> STAGES = List.of("Spotlight", "Rings", "Plain");
    /** The first one follows the theme. */
    static final int[] COLORS = {0, 0xFFFF4B4B, 0xFFFF8A3D, 0xFFFFC94D, 0xFF7BE05A, 0xFF35D6B5, 0xFF45B7FF, 0xFF6C7BFF, 0xFFB56BFF, 0xFFFF6FB5, 0xFFF2F4FA};

    private static final Logger LOGGER = LoggerFactory.getLogger(BotLook.class);
    private static final Path FILE = FabricLoader.getInstance().getGameDir().resolve("Saturn Client").resolve("bot-looks.json");
    private static final Map<String, BotLook> LOOKS = new HashMap<>();
    private static boolean loaded;

    String skin;
    String armor = ARMOR.getFirst();
    String pose = POSES.getFirst();
    String stage = STAGES.getFirst();
    int color;
    boolean turning;

    private BotLook(String skin) {
        this.skin = skin;
    }

    /** The look of a bot. Until it is changed, neighbours in the row of bots look different from each other. */
    static BotLook of(String bot, int place) {
        load();
        return LOOKS.computeIfAbsent(bot, name -> new BotLook(SKINS.get(Math.floorMod(place, SKINS.size() - 1))));
    }

    /** Gives every bot the same look as this one. */
    void copyTo(List<String> bots) {
        for (String bot : bots) {
            BotLook copy = new BotLook(skin);
            copy.armor = armor;
            copy.pose = pose;
            copy.stage = stage;
            copy.color = color;
            copy.turning = turning;
            LOOKS.put(bot, copy);
        }
        save();
    }

    void reset(String bot) {
        LOOKS.remove(bot);
        save();
    }

    static String step(List<String> all, String now, int direction) {
        return all.get(Math.floorMod(all.indexOf(now) + direction, all.size()));
    }

    private static void load() {
        if (loaded) return;
        loaded = true;
        if (!Files.isRegularFile(FILE)) return;
        try {
            for (var entry : JsonParser.parseString(Files.readString(FILE)).getAsJsonObject().entrySet()) {
                JsonObject saved = entry.getValue().getAsJsonObject();
                BotLook look = new BotLook(known(saved, "skin", SKINS));
                look.armor = known(saved, "armor", ARMOR);
                look.pose = known(saved, "pose", POSES);
                look.stage = known(saved, "stage", STAGES);
                int color = saved.has("color") ? saved.get("color").getAsInt() : 0;
                look.color = color >= 0 && color < COLORS.length ? color : 0;
                look.turning = saved.has("turning") && saved.get("turning").getAsBoolean();
                LOOKS.put(entry.getKey(), look);
            }
        } catch (IOException | RuntimeException error) {
            LOGGER.error("Could not read the looks of the bots", error);
            SafeFiles.keepUnreadable(FILE);
        }
    }

    private static String known(JsonObject saved, String key, List<String> allowed) {
        String value = saved.has(key) ? saved.get(key).getAsString() : "";
        return allowed.contains(value) ? value : allowed.getFirst();
    }

    static void save() {
        JsonObject all = new JsonObject();
        LOOKS.forEach((bot, look) -> {
            JsonObject saved = new JsonObject();
            saved.addProperty("skin", look.skin);
            saved.addProperty("armor", look.armor);
            saved.addProperty("pose", look.pose);
            saved.addProperty("stage", look.stage);
            saved.addProperty("color", look.color);
            saved.addProperty("turning", look.turning);
            all.add(bot, saved);
        });
        try {
            SafeFiles.write(FILE, all.toString());
        } catch (IOException error) {
            LOGGER.error("Could not save the looks of the bots", error);
        }
    }
}
