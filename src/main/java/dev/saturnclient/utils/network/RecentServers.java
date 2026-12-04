package dev.saturnclient.utils.network;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.ServerList;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Remembers the servers the player actually joined, newest first, so the title
 * screen can offer a one-click "Last Played Server" entry. Stored as a tiny
 * tab-separated text file next to the other Saturn Client data.
 */
public final class RecentServers {
    private static final Logger LOGGER = LoggerFactory.getLogger("Saturn Client/RecentServers");
    private static final int LIMIT = 6;
    private static final int MAX_FIELD = 128;
    private static List<Entry> cache;

    public record Entry(String name, String address) {
    }

    private RecentServers() {
    }

    /** Called right before a multiplayer connection starts. */
    public static synchronized void record(String name, String address) {
        if (address == null || address.isBlank()) return;
        String cleanAddress = clean(address);
        String cleanName = name == null || name.isBlank() ? cleanAddress : clean(name);
        List<Entry> entries = new ArrayList<>(load());
        entries.removeIf(entry -> entry.address().equalsIgnoreCase(cleanAddress));
        entries.addFirst(new Entry(cleanName, cleanAddress));
        while (entries.size() > LIMIT) entries.removeLast();
        cache = List.copyOf(entries);
        save(cache);
    }

    /**
     * Joined servers first, then entries from the vanilla server list so a fresh
     * install still has something useful to show.
     */
    public static synchronized List<Entry> menuEntries(int max) {
        List<Entry> result = new ArrayList<>(load());
        if (result.size() < max) {
            try {
                ServerList list = new ServerList(Minecraft.getInstance());
                list.load();
                for (int i = 0; i < list.size() && result.size() < max; i++) {
                    ServerData data = list.get(i);
                    if (data == null || data.ip == null || data.ip.isBlank()) continue;
                    String address = clean(data.ip);
                    if (result.stream().noneMatch(entry -> entry.address().equalsIgnoreCase(address))) {
                        result.add(new Entry(data.name == null || data.name.isBlank() ? address : clean(data.name), address));
                    }
                }
            } catch (RuntimeException error) {
                LOGGER.debug("Could not read the vanilla server list", error);
            }
        }
        return result.size() > max ? List.copyOf(result.subList(0, max)) : List.copyOf(result);
    }

    /** Forces the next menu open to re-read the file (it may have been edited). */
    public static synchronized void invalidate() {
        cache = null;
    }

    private static List<Entry> load() {
        if (cache != null) return cache;
        List<Entry> entries = new ArrayList<>();
        Path file = file();
        try {
            if (Files.isRegularFile(file) && Files.size(file) < 64 * 1024) {
                for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                    int tab = line.indexOf('\t');
                    if (tab <= 0) continue;
                    String address = clean(line.substring(0, tab));
                    String name = clean(line.substring(tab + 1));
                    if (!address.isEmpty()) entries.add(new Entry(name.isEmpty() ? address : name, address));
                    if (entries.size() >= LIMIT) break;
                }
            }
        } catch (IOException | RuntimeException error) {
            LOGGER.debug("Could not read recent servers", error);
        }
        cache = List.copyOf(entries);
        return cache;
    }

    private static void save(List<Entry> entries) {
        Path file = file();
        try {
            Files.createDirectories(file.getParent());
            StringBuilder out = new StringBuilder();
            for (Entry entry : entries) out.append(entry.address()).append('\t').append(entry.name()).append('\n');
            Path temp = file.resolveSibling(".recent_servers.saving.tmp");
            Files.writeString(temp, out, StandardCharsets.UTF_8);
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException | RuntimeException error) {
            LOGGER.debug("Could not save recent servers", error);
        }
    }

    private static Path file() {
        return Minecraft.getInstance().gameDirectory.toPath().resolve("Saturn Client").resolve("recent_servers.txt");
    }

    private static String clean(String value) {
        String stripped = value.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ').strip();
        // Drop Minecraft formatting codes so names render cleanly in the menu font.
        stripped = stripped.replaceAll("(?i)§[0-9A-FK-OR]", "");
        return stripped.length() > MAX_FIELD ? stripped.substring(0, MAX_FIELD) : stripped;
    }

    public static String displayAddress(String address) {
        String lower = address.toLowerCase(Locale.ROOT);
        return lower.endsWith(":25565") ? address.substring(0, address.length() - 6) : address;
    }
}
