package dev.saturnclient.systems.stars;

import dev.saturnclient.systems.online.SaturnService;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Online ranking of the shooting star game. Nothing is sent until the player joins. After that it is their name,
 * account id, points, best streak and stars caught, signed with the chat key of their Minecraft account so that
 * nobody else can post under their name. The server is in the folder cloudflare/leaderboard.
 */
public final class Leaderboard {
    private static final Logger LOGGER = LoggerFactory.getLogger(Leaderboard.class);
    private static final long SEND_EVERY = 20_000_000_000L;
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "Saturn Client leaderboard");
        thread.setDaemon(true);
        return thread;
    });

    public record Row(int rank, String name, int points, int best, boolean you) {
    }

    public record Board(int total, List<Row> top, Row you) {
    }

    private static volatile Board board;
    private static volatile String problem = "";
    private static volatile boolean busy;
    private static int sentPoints = -1;
    private static long sentAt;

    private Leaderboard() {
    }

    /** False while no server is set up; the mod then only shows the player's own score. */
    public static boolean online() {
        return SaturnService.online();
    }

    /** Newest ranking, or null before the first answer. */
    public static Board board() {
        return board;
    }

    /** What went wrong last, in words for the player, or empty. */
    public static String problem() {
        return problem;
    }

    public static boolean busy() {
        return busy;
    }

    public static void refresh() {
        if (!online() || busy) return;
        update();
        if (busy) return;
        UUID player = StarBank.shared() ? Minecraft.getInstance().getUser().getProfileId() : null;
        run(() -> board = read(SaturnService.get("/top" + (player == null ? "" : "?player=" + player))));
    }

    public static void join() {
        if (!online() || busy || StarBank.shared()) return;
        run(() -> {
            signed("score");
            Minecraft.getInstance().execute(() -> StarBank.share(true));
        });
    }

    public static void leave() {
        if (!online() || busy || !StarBank.shared()) return;
        run(() -> {
            signed("leave");
            Minecraft.getInstance().execute(() -> StarBank.share(false));
        });
    }

    /** Sends the new score of a player who has joined; called when a streak ends and when the title screen or the Gamble menu closes. */
    public static void update() {
        if (!StarBank.shared() || !online() || busy) return;
        if (StarBank.points() == sentPoints || sentPoints >= 0 && System.nanoTime() - sentAt < SEND_EVERY) return;
        run(() -> signed("score"));
    }

    private interface Job {
        void run() throws Exception;
    }

    private static void run(Job job) {
        busy = true;
        WORKER.execute(() -> {
            try {
                job.run();
                problem = "";
            } catch (SaturnService.Refused refused) {
                problem = explain(refused.getMessage());
            } catch (Exception error) {
                LOGGER.debug("Leaderboard request failed", error);
                problem = "Can't reach the leaderboard. Try again later.";
            } finally {
                busy = false;
            }
        });
    }

    private static void signed(String action) throws Exception {
        Minecraft client = Minecraft.getInstance();
        var user = client.getUser();
        int points = StarBank.points(), best = StarBank.best(), caught = StarBank.caught(), rounds = StarBank.rounds();
        long now = System.currentTimeMillis();
        String text = String.join("\n", "saturn-leaderboard-v2", action, user.getProfileId().toString(), user.getName(),
                String.valueOf(points), String.valueOf(best), String.valueOf(caught), String.valueOf(rounds), String.valueOf(now));
        var body = new JsonObject();
        body.addProperty("uuid", user.getProfileId().toString());
        body.addProperty("name", user.getName());
        body.addProperty("points", points);
        body.addProperty("best", best);
        body.addProperty("caught", caught);
        body.addProperty("rounds", rounds);
        body.addProperty("time", now);
        sentAt = System.nanoTime();
        String answer = SaturnService.post("/" + action, body, text);
        sentPoints = points;
        board = read(answer);
    }

    private static String explain(String error) {
        return switch (error) {
            case "no account" -> "Sign in with a Microsoft account to join.";
            case "clock" -> "Your computer's clock is wrong. Set it and try again.";
            case "blocked" -> "This account can't join the leaderboard.";
            case "impossible score" -> "The leaderboard didn't accept this score.";
            case "signature", "expired key" -> "The leaderboard couldn't confirm your account. Restart Minecraft and try again.";
            case "too soon" -> "Wait a few seconds and try again.";
            default -> "Can't reach the leaderboard. Try again later.";
        };
    }

    private static Board read(String text) {
        JsonObject root = JsonParser.parseString(text).getAsJsonObject();
        List<Row> rows = new ArrayList<>();
        for (var element : root.getAsJsonArray("top")) rows.add(row(element.getAsJsonObject()));
        return new Board(root.get("total").getAsInt(), List.copyOf(rows), root.get("you").isJsonNull() ? null : row(root.getAsJsonObject("you")));
    }

    private static Row row(JsonObject row) {
        return new Row(row.get("rank").getAsInt(), row.get("name").getAsString(), row.get("points").getAsInt(), row.get("best").getAsInt(),
                row.get("you").getAsBoolean());
    }
}
