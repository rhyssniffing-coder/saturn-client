package dev.saturnclient.systems.utility;

import net.minecraft.client.Minecraft;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/** Remembers areas, chests and building sites per world in "Saturn Client/utility-bots.properties", so they stay out of shared configs. */
final class WorkStore {
    private static Properties values;

    private WorkStore() {
    }

    private static Path file() {
        return Minecraft.getInstance().gameDirectory.toPath().resolve("Saturn Client").resolve("utility-bots.properties");
    }

    private static Properties values() {
        if (values != null) return values;
        values = new Properties();
        if (Files.isRegularFile(file())) {
            try (var in = Files.newBufferedReader(file())) {
                values.load(in);
            } catch (IOException | IllegalArgumentException problem) {
                LoggerFactory.getLogger(WorkStore.class).warn("Could not read {}", file(), problem);
            }
        }
        return values;
    }

    /** This world and dimension; the same name on another server is another place. */
    private static String here(String name) {
        var client = Minecraft.getInstance();
        var server = client.getCurrentServer();
        String world = server != null ? server.ip : client.getSingleplayerServer() != null
                ? client.getSingleplayerServer().getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).toAbsolutePath().normalize().getFileName().toString() : "?";
        String dimension = client.level == null ? "" : client.level.dimension().identifier().getPath();
        return name + "|" + world + "|" + dimension;
    }

    static String get(String name) {
        return values().getProperty(name, "");
    }

    static void put(String name, String value) {
        if (value.isEmpty()) values().remove(name);
        else values().setProperty(name, value);
        try {
            Files.createDirectories(file().getParent());
            Path draft = file().resolveSibling("utility-bots.properties.tmp");
            try (var out = Files.newBufferedWriter(draft)) {
                values().store(out, null);
            }
            Files.move(draft, file(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException problem) {
            LoggerFactory.getLogger(WorkStore.class).warn("Could not save {}", file(), problem);
        }
    }

    /** Any number of blocks saved for this world. */
    static java.util.List<net.minecraft.core.BlockPos> places(String name) {
        var places = new java.util.ArrayList<net.minecraft.core.BlockPos>();
        int[] numbers = place(name, get(here(name)).split(" ").length);
        for (int i = 0; numbers != null && i + 2 < numbers.length; i += 3) places.add(new net.minecraft.core.BlockPos(numbers[i], numbers[i + 1], numbers[i + 2]));
        return places;
    }

    static void places(String name, java.util.Collection<net.minecraft.core.BlockPos> places) {
        place(name, places.stream().flatMapToInt(pos -> java.util.stream.IntStream.of(pos.getX(), pos.getY(), pos.getZ())).toArray());
    }

    /** Whole numbers saved for this world, or null. */
    static int[] place(String name, int length) {
        String[] parts = get(here(name)).split(" ");
        if (parts.length != length) return null;
        var numbers = new int[length];
        try {
            for (int i = 0; i < length; i++) numbers[i] = Integer.parseInt(parts[i]);
        } catch (NumberFormatException broken) {
            return null;
        }
        return numbers;
    }

    static void place(String name, int... numbers) {
        var text = new StringBuilder();
        for (int number : numbers) text.append(text.isEmpty() ? "" : " ").append(number);
        put(here(name), text.toString());
    }
}
