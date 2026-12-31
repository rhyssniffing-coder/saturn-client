package dev.saturnclient.systems.bots;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import dev.saturnclient.systems.config.SafeFiles;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.concurrent.CompletableFuture;

/**
 * What the bots learned from earlier fights, in "Saturn Client/bot-memory.json": for every bot, so for every gamemode,
 * how people play there and which techniques win. Every duel adds to it, whoever it was against, and no names are kept.
 * Stays on this computer.
 */
final class BotMemory {
    private static final Logger LOGGER = LoggerFactory.getLogger(BotMemory.class);
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    /** How far a single result can be off, for deciding how much still to try. */
    private static final double SPREAD = 0.22;
    /** The first choice starts with this many average fights behind it, so it takes proof to leave it. */
    private static final double TRUST = 3;
    private static final double AVERAGE = 0.5;
    /** Untried choices start a little lower. */
    private static final double UNTRIED = 0.42;
    /** Old fights fade, because both sides change. */
    private static final double KEPT_TRIES = 40;

    private static BotMemory shared;

    /** How people play in one gamemode. Averages move with every new observation. */
    static final class Habits {
        int fights;
        int won;
        int lost;
        /** Gap at which their hits land, in blocks. */
        double reach;
        int reachSeen;
        /** Ticks from one of their swings to the next while in range. */
        double rhythm;
        int rhythmSeen;
        int dives;

        void reach(double gap) {
            reach = mean(reach, reachSeen = Math.min(reachSeen + 1, 60), gap);
        }

        void rhythm(double ticks) {
            rhythm = mean(rhythm, rhythmSeen = Math.min(rhythmSeen + 1, 60), ticks);
        }

        private static double mean(double before, int count, double next) {
            return before + (next - before) / count;
        }
    }

    /** Results of one choice, by the bot or by an opponent: 1 for a clean win, 0 for a loss without landing a hit. */
    static final class Arm {
        double tries;
        double score;
    }

    /** {@code everyone} is keyed by "bot/question#choice". */
    private static final class Store {
        Map<String, Habits> gamemodes = new LinkedHashMap<>();
        Map<String, Arm> everyone = new LinkedHashMap<>();
    }

    private final Store store;
    private final Path file;
    private final Random random;

    BotMemory(Path file, Random random) {
        this.file = file;
        this.random = random;
        store = read(file);
    }

    static BotMemory shared() {
        if (shared == null) {
            shared = new BotMemory(FabricLoader.getInstance().getGameDir().resolve("Saturn Client").resolve("bot-memory.json"), new Random());
        }
        return shared;
    }

    Habits habits(String bot) {
        return store.gamemodes.computeIfAbsent(bot, key -> new Habits());
    }

    /**
     * Picks one of {@code count} choices for {@code question}. Mostly the one with the best results so far; choices with
     * few results still get their turn. The first choice counts as the usual one.
     */
    int choose(String question, int count) {
        int best = 0;
        double bestDraw = Double.NEGATIVE_INFINITY;
        for (int choice = 0; choice < count; choice++) {
            double weight = tries(question, choice) + (choice == 0 ? TRUST : 1);
            double draw = score(question, choice) + random.nextGaussian() * SPREAD / Math.sqrt(weight);
            if (draw > bestDraw) {
                bestDraw = draw;
                best = choice;
            }
        }
        return best;
    }

    /** The choice that did best so far. */
    int favourite(String question, int count) {
        int best = 0;
        for (int choice = 1; choice < count; choice++) if (score(question, choice) > score(question, best)) best = choice;
        return best;
    }

    private double tries(String question, int choice) {
        Arm arm = store.everyone.get(key(question, choice));
        return arm == null ? 0 : arm.tries;
    }

    private double score(String question, int choice) {
        Arm arm = store.everyone.get(key(question, choice));
        double prior = choice == 0 ? TRUST : 1;
        double usual = choice == 0 ? AVERAGE : UNTRIED;
        return arm == null ? usual : (arm.score + prior * usual) / (arm.tries + prior);
    }

    /**
     * Adds a finished fight. {@code choices} maps every question to what the bot chose, {@code seen} to what the opponent
     * did: their technique gets credit for their side of the result, so the bots take over what beats them.
     */
    void learn(String bot, Map<String, Integer> choices, Map<String, Integer> seen, double result, Boolean won) {
        Habits habits = habits(bot);
        habits.fights++;
        if (won != null) {
            if (won) habits.won++;
            else habits.lost++;
        }
        choices.forEach((question, choice) -> add(key(question, choice), result));
        seen.forEach((question, choice) -> add(key(question, choice), 1 - result));
        String text = GSON.toJson(store);
        CompletableFuture.runAsync(() -> save(text));
    }

    /** How well a fight went, from 0 to 1. */
    static double result(Boolean won, int landed, int taken) {
        double share = landed + taken == 0 ? 0.5 : landed / (double) (landed + taken);
        return won == null ? 0.2 + 0.6 * share : won ? 0.6 + 0.4 * share : 0.4 * share;
    }

    private void add(String key, double result) {
        Arm arm = store.everyone.computeIfAbsent(key, name -> new Arm());
        arm.tries++;
        arm.score += result;
        if (arm.tries > KEPT_TRIES) {
            arm.score *= KEPT_TRIES / arm.tries;
            arm.tries = KEPT_TRIES;
        }
    }

    private static String key(String question, int choice) {
        return question + "#" + choice;
    }

    private synchronized void save(String text) {
        try {
            SafeFiles.write(file, text);
        } catch (IOException error) {
            LOGGER.warn("Could not save what the bots learned", error);
        }
    }

    private static Store read(Path file) {
        if (!Files.isRegularFile(file)) return new Store();
        try {
            Store store = GSON.fromJson(Files.readString(file), Store.class);
            if (store != null && store.gamemodes != null && store.everyone != null) {
                store.gamemodes.values().removeIf(Objects::isNull);
                store.everyone.values().removeIf(Objects::isNull);
                return store;
            }
        } catch (IOException | JsonParseException error) {
            LOGGER.warn("Could not read what the bots learned, starting over", error);
        }
        SafeFiles.keepUnreadable(file);
        return new Store();
    }
}
