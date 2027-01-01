package dev.saturnclient.systems.themes;

import dev.saturnclient.systems.online.SaturnService;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Themes that players share on Saturn's server. A shared theme is only colors, choices from fixed lists and one
 * JPEG; everything is checked on the server and again here. Nothing is sent before the player opens the Themes page.
 */
public final class OnlineThemes {
    public record Entry(String id, String title, String author, UserTheme look, int loads, long updated) {
    }

    public record Page(List<Entry> entries, int number, int count) {
    }

    /** Told on the client thread how a request went, in words for the player. */
    public interface Done {
        void accept(String message, boolean failed);
    }

    private static final Logger LOGGER = LoggerFactory.getLogger(OnlineThemes.class);
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "Saturn Client online themes");
        thread.setDaemon(true);
        return thread;
    });

    private static Page page;
    private static boolean listing;
    private static String problem = "";
    private static int search;
    private static int working;
    private static long lastTime;
    private static final Set<String> REPORTED = new HashSet<>();

    private OnlineThemes() {
    }

    public static boolean online() {
        return SaturnService.online();
    }

    public static Page page() {
        return page;
    }

    public static boolean listing() {
        return listing;
    }

    public static boolean working() {
        return working > 0;
    }

    public static String problem() {
        return problem;
    }

    public static void browse(String words, boolean newest, int number) {
        if (!online()) return;
        int mark = ++search;
        listing = true;
        problem = "";
        String query = "/themes?q=" + URLEncoder.encode(words.strip(), StandardCharsets.UTF_8) + (newest ? "&sort=new" : "") + "&page=" + number;
        WORKER.execute(() -> {
            Page found = null;
            String failure = "";
            try {
                JsonObject answer = JsonParser.parseString(SaturnService.get(query)).getAsJsonObject();
                List<Entry> entries = new ArrayList<>();
                for (JsonElement each : answer.getAsJsonArray("themes")) entries.add(entry(each.getAsJsonObject()));
                found = new Page(List.copyOf(entries), answer.get("page").getAsInt(), answer.get("pages").getAsInt());
            } catch (Exception error) {
                failure = explain(error);
            }
            Page result = found;
            String message = failure;
            Minecraft.getInstance().execute(() -> {
                if (mark != search) return;
                page = result;
                problem = message;
                listing = false;
            });
        });
    }

    /** The small picture of a shared theme, or null while it is on its way. */
    public static ThemePictures.Picture small(Entry entry) {
        return ThemePictures.get("online/" + entry.id() + "/" + entry.updated(),
                () -> SaturnService.getBytes("/themes/picture?small=1&id=" + entry.id(), ThemePictures.MAX_SMALL));
    }

    /** Shares a theme with everybody, or replaces the version that is already there. */
    public static void share(UserTheme theme, Done done) {
        String look = theme.look().toString(), title = theme.title, online = theme.online;
        boolean pictured = theme.hasPicture();
        run(done, () -> {
            byte[] full = pictured ? Files.readAllBytes(ThemePictures.file(theme)) : new byte[0];
            byte[] small = pictured ? Files.readAllBytes(ThemePictures.smallFile(theme)) : new byte[0];
            String id = JsonParser.parseString(post("save", online, title, look, full, small)).getAsJsonObject().get("id").getAsString();
            return () -> {
                theme.online = id;
                UserThemes.changed();
                done.accept(title + " is online for everyone", false);
            };
        });
    }

    public static void stopSharing(UserTheme theme, Done done) {
        String id = theme.online;
        run(done, () -> {
            post("delete", id, "", "", new byte[0], new byte[0]);
            return () -> {
                theme.online = "";
                UserThemes.changed();
                done.accept(theme.title + " is no longer online", false);
            };
        });
    }

    /** Copies a shared theme to this computer and switches to it. */
    public static void add(Entry entry, Done done) {
        for (UserTheme own : UserThemes.all()) {
            if (own.online.equals(entry.id()) && own.author.isEmpty()) {
                UserThemes.use(own);
                done.accept("Switched to your own " + own.title, false);
                return;
            }
        }
        if (UserThemes.all().size() >= UserThemes.MAX) {
            done.accept("You have " + UserThemes.MAX + " themes. Delete one first.", true);
            return;
        }
        run(done, () -> {
            boolean pictured = entry.look().hasPicture();
            byte[] full = new byte[0], small = full;
            if (pictured) {
                full = SaturnService.getBytes("/themes/picture?id=" + entry.id(), ThemePictures.MAX_BYTES);
                small = SaturnService.getBytes("/themes/picture?small=1&id=" + entry.id(), ThemePictures.MAX_SMALL);
                ThemePictures.decode(full);
                ThemePictures.decode(small);
            }
            try {
                post("load", entry.id(), "", "", new byte[0], new byte[0]);
            } catch (SaturnService.Refused uncounted) {
                LOGGER.debug("The load wasn't counted: {}", uncounted.getMessage());
            }
            byte[] picture = full, preview = small;
            return () -> {
                UserTheme theme = UserThemes.add(entry.title(), entry.author(), entry.look().look());
                if (theme == null) return;
                if (pictured) {
                    try {
                        ThemePictures.keep(theme, picture, preview);
                        theme.picture = 1;
                    } catch (java.io.IOException error) {
                        LOGGER.warn("Could not keep a theme picture", error);
                        UserThemes.delete(theme);
                        done.accept("The picture couldn't be saved on this PC", true);
                        return;
                    }
                }
                UserThemes.use(theme);
                done.accept("Added " + theme.title + " by " + entry.author(), false);
            };
        });
    }

    /** Reads the pictures of a shared theme; runs in the background. Null when they are gone. */
    public static ConfigTheme.Pictures pictures(String id) {
        try {
            byte[] full = SaturnService.getBytes("/themes/picture?id=" + id, ThemePictures.MAX_BYTES);
            byte[] small = SaturnService.getBytes("/themes/picture?small=1&id=" + id, ThemePictures.MAX_SMALL);
            ThemePictures.decode(full);
            ThemePictures.decode(small);
            return new ConfigTheme.Pictures(full, small);
        } catch (Exception gone) {
            LOGGER.debug("Could not read the picture of theme {}", id, gone);
            return null;
        }
    }

    public static boolean reported(Entry entry) {
        return REPORTED.contains(entry.id());
    }

    /** Tells the server that a theme isn't okay; after a few reports it is hidden for everybody. */
    public static void report(Entry entry, Done done) {
        run(done, () -> {
            post("report", entry.id(), "", "", new byte[0], new byte[0]);
            return () -> {
                REPORTED.add(entry.id());
                done.accept("Thanks. " + entry.title() + " was reported.", false);
            };
        });
    }

    private interface Request {
        /** Runs in the background; what it returns runs on the client thread. */
        Runnable run() throws Exception;
    }

    private static void run(Done done, Request request) {
        if (!online()) {
            done.accept("Online themes aren't open yet", true);
            return;
        }
        working++;
        WORKER.execute(() -> {
            Runnable result;
            try {
                result = request.run();
            } catch (Exception error) {
                String message = explain(error);
                result = () -> done.accept(message, true);
            }
            Runnable then = result;
            Minecraft.getInstance().execute(() -> {
                working--;
                then.run();
            });
        });
    }

    private static String post(String action, String id, String title, String look, byte[] picture, byte[] small) throws Exception {
        var user = Minecraft.getInstance().getUser();
        // The server refuses a second request with the same time.
        long now = lastTime = Math.max(lastTime + 1, System.currentTimeMillis());
        String text = String.join("\n", "saturn-theme-v1", action, user.getProfileId().toString(), user.getName(), String.valueOf(now), id, title,
                hash(look.getBytes(StandardCharsets.UTF_8)), hash(picture), hash(small));
        var body = new JsonObject();
        body.addProperty("uuid", user.getProfileId().toString());
        body.addProperty("name", user.getName());
        body.addProperty("time", now);
        body.addProperty("id", id);
        body.addProperty("title", title);
        body.addProperty("look", look);
        body.addProperty("picture", Base64.getEncoder().encodeToString(picture));
        body.addProperty("small", Base64.getEncoder().encodeToString(small));
        return SaturnService.post("/themes/" + action, body, text);
    }

    private static String hash(byte[] data) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
    }

    private static String explain(Exception error) {
        if (!(error instanceof SaturnService.Refused)) {
            LOGGER.debug("Online theme request failed", error);
            return "Can't reach the online themes. Try again later.";
        }
        return switch (String.valueOf(error.getMessage())) {
            case "not found" -> "Online themes aren't open yet";
            case "no account" -> "Sign in with a Microsoft account to do that";
            case "clock" -> "Your computer's clock is wrong. Set it and try again.";
            case "blocked" -> "This account can't share themes";
            case "signature", "expired key" -> "Your account couldn't be confirmed. Restart Minecraft and try again.";
            case "too soon", "old request" -> "Wait a few seconds and try again";
            case "too many" -> "You already share 10 themes. Stop sharing one first.";
            case "title used" -> "You already share another theme with this name";
            case "hidden" -> "This theme was reported and can't be shared";
            case "bad title" -> "Give it a name of 3 to 24 letters or numbers";
            case "too large", "not a theme", "not a picture" -> "This theme can't be put online";
            case "gone" -> "This theme is no longer online";
            default -> "Can't reach the online themes. Try again later.";
        };
    }

    private static Entry entry(JsonObject row) {
        String id = row.get("id").getAsString(), title = row.get("title").getAsString(), author = row.get("author").getAsString();
        if (!id.matches("[0-9a-f]{32}") || title.isEmpty() || !title.equals(UserTheme.clean(title)) || !author.matches("[A-Za-z0-9_]{1,16}")) {
            throw new IllegalArgumentException("Unexpected entry");
        }
        var look = new UserTheme("00000000", title);
        look.readLook(row.getAsJsonObject("look"));
        return new Entry(id, title, author, look, row.get("loads").getAsInt(), row.get("updated").getAsLong());
    }
}
