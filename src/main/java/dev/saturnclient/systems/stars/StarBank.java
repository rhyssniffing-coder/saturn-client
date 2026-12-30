package dev.saturnclient.systems.stars;

import dev.saturnclient.systems.config.SafeFiles;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Points earned in the shooting star game and played with in the Gamble menu. They have their own file next to the configs, so loading,
 * sharing or resetting a config never changes what is unlocked.
 */
public final class StarBank {
    private static final Logger LOGGER = LoggerFactory.getLogger(StarBank.class);
    private static final Path FILE = FabricLoader.getInstance().getGameDir().resolve("Saturn Client").resolve("stars.json");
    private static final long SAVE_EVERY = 3_000_000_000L;

    private static boolean loaded;
    private static boolean changed;
    private static long savedAt;
    private static int points;
    /** The most points there have ever been; it decides which bots are open. */
    private static int peak;
    /** Rounds played in the Gamble menu, and the most points one of them has won. */
    private static int rounds;
    private static int biggestWin;
    private static int caught;
    private static int best;
    private static boolean tutorialSeen;
    /** Player has been told that the leaderboard shows their name and points. */
    private static boolean noticeSeen;
    /** Entered codes as {player, code}. Their signatures are checked again after every start, so the file cannot be used to unlock bots. */
    private static final List<String[]> CODES = new ArrayList<>();
    private static int codedBots;

    public enum Redeemed { UNLOCKED, WRONG, OTHER_PLAYER, EXPIRED, NOTHING_NEW }

    private StarBank() {
    }

    public static int points() {
        load();
        return points;
    }

    static int peak() {
        load();
        return peak;
    }

    static int rounds() {
        load();
        return rounds;
    }

    public static int biggestWin() {
        load();
        return biggestWin;
    }

    /** Takes a bet, at once and on disk; false when there are not enough points. */
    public static boolean stake(int amount, boolean newRound) {
        load();
        if (amount <= 0 || amount > points) return false;
        points -= amount;
        if (newRound && rounds < Integer.MAX_VALUE) rounds++;
        changed = true;
        save();
        return true;
    }

    /** Gives back what a round is worth, 0 included, and returns the bots that opened. */
    public static List<BotUnlock> pay(int amount, int won) {
        load();
        List<BotUnlock> opened = new ArrayList<>();
        for (BotUnlock unlock : BotUnlock.values()) if (!unlock.unlocked()) opened.add(unlock);
        give(amount);
        biggestWin = Math.max(biggestWin, won);
        changed = true;
        save();
        opened.removeIf(unlock -> !unlock.unlocked());
        return opened;
    }

    private static void give(int amount) {
        points = (int) Math.min(Integer.MAX_VALUE, (long) points + Math.max(0, amount));
        peak = Math.max(peak, points);
    }

    /** Stars caught in total. */
    public static int caught() {
        load();
        return caught;
    }

    /** Longest streak so far. */
    public static int best() {
        load();
        return best;
    }

    public static boolean tutorialSeen() {
        load();
        return tutorialSeen;
    }

    public static void markTutorialSeen() {
        load();
        if (tutorialSeen) return;
        tutorialSeen = true;
        changed = true;
        save();
    }

    /** True once there is a score to rank. */
    static boolean played() {
        load();
        return caught > 0 || rounds > 0;
    }

    static boolean noticeSeen() {
        load();
        return noticeSeen;
    }

    static void markNoticeSeen() {
        load();
        if (noticeSeen) return;
        noticeSeen = true;
        changed = true;
        save();
    }

    /** True when a code has opened this bot. */
    static boolean coded(BotUnlock unlock) {
        load();
        return (codedBots >> unlock.ordinal() & 1) != 0;
    }

    /** Enters a code; adds the bots it newly opened to {@code opened}. */
    public static Redeemed redeem(String text, String player, List<BotUnlock> opened) {
        load();
        UnlockCode code = UnlockCode.read(text);
        if (code == null) return Redeemed.WRONG;
        if (!code.genuine(player)) return code.forPlayer() ? Redeemed.OTHER_PLAYER : Redeemed.WRONG;
        if (code.expired()) return Redeemed.EXPIRED;
        for (BotUnlock unlock : BotUnlock.values()) if (code.opens(unlock) && !unlock.unlocked()) opened.add(unlock);
        if (opened.isEmpty()) return Redeemed.NOTHING_NEW;
        CODES.add(new String[]{player, text.replaceAll("\\s", "")});
        codedBots |= code.bots();
        changed = true;
        save();
        return Redeemed.UNLOCKED;
    }

    /** Books one caught star and returns the bot it unlocked, or null. */
    static BotUnlock add(int amount, int streak) {
        load();
        BotUnlock next = BotUnlock.next();
        give(amount);
        caught++;
        best = Math.max(best, streak);
        changed = true;
        boolean unlocked = next != null && next.unlocked();
        if (unlocked || System.nanoTime() - savedAt > SAVE_EVERY) save();
        return unlocked ? next : null;
    }

    static void save() {
        if (!changed) return;
        savedAt = System.nanoTime();
        var root = new JsonObject();
        root.addProperty("points", points);
        root.addProperty("peak", peak);
        root.addProperty("rounds", rounds);
        root.addProperty("biggestWin", biggestWin);
        root.addProperty("caught", caught);
        root.addProperty("bestStreak", best);
        root.addProperty("tutorialSeen", tutorialSeen);
        root.addProperty("leaderboardNotice", noticeSeen);
        var codes = new JsonArray();
        for (String[] entry : CODES) {
            var one = new JsonObject();
            one.addProperty("player", entry[0]);
            one.addProperty("code", entry[1]);
            codes.add(one);
        }
        root.add("codes", codes);
        try {
            SafeFiles.write(FILE, root.toString());
            changed = false;
        } catch (IOException error) {
            LOGGER.error("Could not save the star points", error);
        }
    }

    private static void load() {
        if (loaded) return;
        loaded = true;
        if (!Files.isRegularFile(FILE)) return;
        try {
            JsonObject root = JsonParser.parseString(Files.readString(FILE)).getAsJsonObject();
            points = Math.max(0, root.get("points").getAsInt());
            // Files from before the Gamble menu have no peak: points could only grow then.
            peak = Math.max(points, root.has("peak") ? root.get("peak").getAsInt() : 0);
            rounds = root.has("rounds") ? Math.max(0, root.get("rounds").getAsInt()) : 0;
            biggestWin = root.has("biggestWin") ? Math.max(0, root.get("biggestWin").getAsInt()) : 0;
            caught = Math.max(0, root.get("caught").getAsInt());
            best = Math.max(0, root.get("bestStreak").getAsInt());
            tutorialSeen = root.get("tutorialSeen").getAsBoolean();
            // Up to 1.0 players joined by themselves; "leaderboard" is true for those who did, and they know what it shows.
            String notice = root.has("leaderboardNotice") ? "leaderboardNotice" : "leaderboard";
            noticeSeen = root.has(notice) && root.get(notice).getAsBoolean();
            if (!root.has("codes")) return;
            for (var element : root.getAsJsonArray("codes")) {
                JsonObject one = element.getAsJsonObject();
                String player = one.get("player").getAsString(), text = one.get("code").getAsString();
                UnlockCode code = UnlockCode.read(text);
                if (code == null || !code.genuine(player)) continue;
                CODES.add(new String[]{player, text});
                codedBots |= code.bots();
            }
        } catch (IOException | RuntimeException error) {
            LOGGER.error("Could not read the star points", error);
            SafeFiles.keepUnreadable(FILE);
        }
    }
}
