package dev.saturnclient.systems.fights;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import dev.saturnclient.systems.config.SafeFiles;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/** Every decided fight, oldest first, in "Saturn Client/fight-stats.json". Stays on this computer. */
public final class FightHistory {
    private static final Logger LOGGER = LoggerFactory.getLogger(FightHistory.class);
    private static final Gson GSON = new Gson();
    private static final int KEPT = 10_000;

    private static final class Store {
        List<Fight> fights = new ArrayList<>();
    }

    private static FightHistory shared;

    private final Path file;
    private final List<Fight> fights;
    private int version;
    private int saved;

    private FightHistory(Path file) {
        this.file = file;
        fights = read(file);
    }

    public static FightHistory shared() {
        if (shared == null) {
            shared = new FightHistory(FabricLoader.getInstance().getGameDir().resolve("Saturn Client").resolve("fight-stats.json"));
        }
        return shared;
    }

    public List<Fight> fights() {
        return Collections.unmodifiableList(fights);
    }

    /** Goes up with every change, so that a page knows when to count again. */
    public int version() {
        return version;
    }

    void add(Fight fight) {
        fights.add(fight);
        if (fights.size() > KEPT) fights.subList(0, fights.size() - KEPT).clear();
        int now = ++version;
        var store = new Store();
        store.fights = new ArrayList<>(fights);
        CompletableFuture.runAsync(() -> save(store, now));
    }

    private synchronized void save(Store store, int number) {
        // Two fights right after each other may be written in the wrong order.
        if (number <= saved) return;
        try {
            SafeFiles.write(file, GSON.toJson(store));
            saved = number;
        } catch (IOException error) {
            LOGGER.warn("Could not save the fight stats", error);
        }
    }

    private static List<Fight> read(Path file) {
        if (!Files.isRegularFile(file)) return new ArrayList<>();
        try {
            Store store = GSON.fromJson(Files.readString(file), Store.class);
            if (store != null && store.fights != null) {
                store.fights.removeIf(fight -> fight == null || fight.mode == null || fight.lostTo == null);
                return new ArrayList<>(store.fights);
            }
        } catch (IOException | JsonParseException error) {
            LOGGER.warn("Could not read the fight stats, starting over", error);
        }
        SafeFiles.keepUnreadable(file);
        return new ArrayList<>();
    }
}
