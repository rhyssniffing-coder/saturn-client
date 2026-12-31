package dev.saturnclient.systems.kits;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.saturnclient.systems.config.SafeFiles;
import net.minecraft.client.Minecraft;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** The saved layouts, in "Saturn Client/kit-layouts.json". They are not part of configs, so sharing a config keeps them private. */
public final class KitLayouts {
    private static final List<String> GAMEMODES = List.of("Sword", "Axe", "Pot", "UHC", "Crystal", "Mace", "Spear Mace", "Cart", "SMP", "Diamond SMP");
    private static List<KitLayout> layouts;

    private KitLayouts() {
    }

    private static Path file() {
        return Minecraft.getInstance().gameDirectory.toPath().resolve("Saturn Client").resolve("kit-layouts.json");
    }

    /** The player's own layouts, followed by every gamemode, saved or not. */
    public static List<KitLayout> all() {
        if (layouts == null) layouts = load();
        return layouts;
    }

    private static List<KitLayout> load() {
        var saved = new ArrayList<KitLayout>();
        if (Files.isRegularFile(file())) {
            try {
                for (var element : JsonParser.parseString(Files.readString(file())).getAsJsonObject().getAsJsonArray("layouts")) {
                    saved.add(KitLayout.read(element.getAsJsonObject()));
                }
            } catch (IOException | RuntimeException problem) {
                LoggerFactory.getLogger(KitLayouts.class).warn("Could not read {}", file(), problem);
                SafeFiles.keepUnreadable(file());
            }
        }
        var all = new ArrayList<KitLayout>();
        saved.stream().filter(KitLayout::own).forEach(all::add);
        for (String name : GAMEMODES) {
            all.add(saved.stream().filter(layout -> !layout.own() && layout.name().equals(name)).findFirst().orElse(KitLayout.blank(name, false)));
        }
        return List.copyOf(all);
    }

    /** Replaces the whole list, which also makes undoing simple. */
    public static void set(List<KitLayout> changed) {
        layouts = List.copyOf(changed);
        var array = new JsonArray();
        for (KitLayout layout : layouts) if (layout.own() || !layout.empty()) array.add(layout.json());
        var root = new JsonObject();
        root.add("layouts", array);
        try {
            SafeFiles.write(file(), new GsonBuilder().setPrettyPrinting().create().toJson(root));
        } catch (IOException problem) {
            LoggerFactory.getLogger(KitLayouts.class).warn("Could not save {}", file(), problem);
        }
    }

    public static void replace(int index, KitLayout layout) {
        var changed = new ArrayList<>(all());
        changed.set(index, layout);
        set(changed);
    }

    public static int add() {
        int number = 1;
        while (taken("My kit " + number, -1)) number++;
        var changed = new ArrayList<>(all());
        changed.addFirst(KitLayout.blank("My kit " + number, true));
        set(changed);
        return 0;
    }

    public static void remove(int index) {
        var changed = new ArrayList<>(all());
        changed.remove(index);
        set(changed);
    }

    /** Whether another layout has this name. */
    public static boolean taken(String name, int except) {
        for (int i = 0; i < all().size(); i++) if (i != except && all().get(i).name().equalsIgnoreCase(name)) return true;
        return false;
    }
}
