package dev.saturnclient.systems.config;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.systems.themes.ConfigTheme;
import dev.saturnclient.systems.themes.OnlineThemes;
import dev.saturnclient.systems.themes.UserThemes;
import dev.saturnclient.systems.online.SaturnService;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.Collectors;

/**
 * Configs on Saturn's server. Public ones can be found and loaded by everybody, private ones only by the account that
 * made them. What a config may contain, both on the way out and on the way in, is decided by {@link ConfigManager}.
 * Nothing is sent before the player opens the Configs page.
 */
public final class OnlineConfigs {
    public enum Tag {
        SWORD("Sword", 0xFF6FB6FF), MACE("Mace", 0xFFB89BFF), CRYSTAL("Crystal", 0xFFFF8FD8),
        LEGIT("Legit", 0xFF6FE0A0), BLATANT("Blatant", 0xFFFF7A7A);

        public final String title;
        public final int color;

        Tag(String title, int color) {
            this.title = title;
            this.color = color;
        }

        private String key() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    /** What the player chose for one of the configs on this computer; the id is empty while it isn't online. */
    public record Choice(boolean shared, Set<Tag> tags, String about, String id) {
        public Choice offline() {
            return new Choice(shared, tags, about, "");
        }

        public boolean online() {
            return !id.isEmpty();
        }
    }

    public record Entry(String id, String title, String about, String author, boolean shared, Set<Tag> tags, int loads, long updated) {
    }

    /** One page of public configs. */
    public record Page(List<Entry> entries, int number, int count) {
    }

    /** Told on the client thread how a request went, in words for the player. */
    public interface Done {
        void accept(String message, boolean failed);
    }

    public static final int MAX_TITLE = 32, MAX_ABOUT = 50;
    private static final Logger LOGGER = LoggerFactory.getLogger(OnlineConfigs.class);
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "Saturn Client online configs");
        thread.setDaemon(true);
        return thread;
    });

    // Everything below is only used on the client thread, except the last request time.
    private static Map<String, Choice> choices;
    private static Page page;
    /** The player's own configs, or null before the first answer. */
    private static List<Entry> mine;
    private static boolean listing;
    private static String problem = "";
    private static int search;
    private static int working;
    private static long lastTime;

    private OnlineConfigs() {
    }

    public static boolean online() {
        return SaturnService.online();
    }

    /** The page of public configs that arrived last, or null. */
    public static Page page() {
        return page;
    }

    /** The player's own online configs, public and private, or null while they aren't known. */
    public static List<Entry> mine() {
        return mine;
    }

    public static boolean listing() {
        return listing;
    }

    public static boolean working() {
        return working > 0;
    }

    /** Why the list couldn't be loaded, or empty. */
    public static String problem() {
        return problem;
    }

    /** Loads one page of public configs. A newer search always wins over an older one that is still running. */
    public static void browse(Set<Tag> tags, String words, boolean newest, int number) {
        if (!online()) return;
        int mark = ++search;
        listing = true;
        problem = "";
        String query = "/configs?tags=" + keys(tags) + "&q=" + URLEncoder.encode(words.strip(), StandardCharsets.UTF_8)
                + (newest ? "&sort=new" : "") + "&page=" + number;
        WORKER.execute(() -> {
            Page found = null;
            String failure = "";
            try {
                JsonObject answer = JsonParser.parseString(SaturnService.get(query)).getAsJsonObject();
                found = new Page(entries(answer), answer.get("page").getAsInt(), answer.get("pages").getAsInt());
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

    /** Asks for the player's own configs. Silent when it fails: the ones on this computer are shown anyway. */
    public static void refreshMine() {
        if (!online()) return;
        WORKER.execute(() -> {
            try {
                List<Entry> found = entries(JsonParser.parseString(post("mine", "", "", "", false, Set.of(), "")).getAsJsonObject());
                Minecraft.getInstance().execute(() -> mine = found);
            } catch (Exception error) {
                LOGGER.debug("Could not list the player's own configs", error);
            }
        });
    }

    private static List<Entry> entries(JsonObject answer) {
        List<Entry> found = new ArrayList<>();
        for (JsonElement element : answer.getAsJsonArray("configs")) found.add(entry(element.getAsJsonObject()));
        return List.copyOf(found);
    }

    /** Puts a config of this computer online, or replaces the version that is already there. */
    public static void publish(String name, String about, boolean shared, Set<Tag> tags, Done done) {
        if (name.length() > MAX_TITLE) {
            done.accept("Names of online configs have at most " + MAX_TITLE + " characters", true);
            return;
        }
        String data;
        try {
            data = SaturnClient.CONFIGS.export(name, shared);
        } catch (IOException | RuntimeException error) {
            done.accept(error.getMessage(), true);
            return;
        }
        Set<Tag> chosen = Set.copyOf(tags);
        run(done, () -> {
            String id = JsonParser.parseString(post("save", "", name, about, shared, chosen, data)).getAsJsonObject().get("id").getAsString();
            return () -> {
                remember(name, new Choice(shared, chosen, about, id));
                refreshMine();
                done.accept(name + (shared ? " is online for everyone" : " is online for your account only"), false);
            };
        });
    }

    /** Downloads a config and applies it. The setup from before is kept as "Previous setup". */
    public static void load(Entry entry, boolean own, Done done) {
        run(done, () -> {
            String data = download(entry.id(), own);
            String picture = ConfigTheme.picture(JsonParser.parseString(data).getAsJsonObject().get("theme"));
            ConfigTheme.Pictures pictures = picture.isEmpty() ? null : OnlineThemes.pictures(picture);
            return () -> {
                try {
                    boolean themed = SaturnClient.CONFIGS.loadOnline(data, entry.title(), own, entry.author(), pictures);
                    done.accept("Loaded " + entry.title() + (themed ? ". Your old setup is saved as " + ConfigManager.PREVIOUS
                            : " without its theme. You have " + UserThemes.MAX + " themes, delete one first."), false);
                } catch (IOException | RuntimeException error) {
                    LOGGER.warn("Could not load the online config {}", entry.id(), error);
                    done.accept("This config can't be used with your version of Saturn", true);
                }
            };
        });
    }

    /** Copies one of the player's own online configs to this computer without applying it, then goes on. */
    public static void keep(Entry entry, Runnable then, Done failed) {
        run(failed, () -> {
            String data = download(entry.id(), true);
            return () -> {
                try {
                    SaturnClient.CONFIGS.keep(entry.title(), data);
                    remember(entry.title(), new Choice(entry.shared(), entry.tags(), entry.about(), entry.id()));
                } catch (IOException | RuntimeException error) {
                    LOGGER.warn("Could not keep the online config {}", entry.id(), error);
                    failed.accept("This config can't be used with your version of Saturn", true);
                    return;
                }
                then.run();
            };
        });
    }

    /** A signed request counts the load, once per account. Without an account, public configs still load. */
    private static String download(String id, boolean own) throws Exception {
        String answer;
        try {
            answer = post("get", id, "", "", false, Set.of(), "");
        } catch (SaturnService.Refused refused) {
            if (own || "gone".equals(refused.getMessage())) throw refused;
            answer = SaturnService.get("/configs/get?id=" + id);
        }
        return JsonParser.parseString(answer).getAsJsonObject().get("data").getAsString();
    }

    /** Takes one of the player's own configs offline; the file on this computer stays. */
    public static void remove(String id, String title, Done done) {
        run(done, () -> {
            post("delete", id, "", "", false, Set.of(), "");
            return () -> {
                for (var choice : List.copyOf(choices().entrySet())) {
                    if (choice.getValue().id().equals(id)) remember(choice.getKey(), choice.getValue().offline());
                }
                if (mine != null) mine = mine.stream().filter(entry -> !entry.id().equals(id)).toList();
                done.accept(title + " is no longer online", false);
            };
        });
    }

    private interface Request {
        /** Runs in the background; what it returns runs on the client thread. */
        Runnable run() throws Exception;
    }

    private static void run(Done done, Request request) {
        if (!online()) {
            done.accept("Online configs aren't open yet", true);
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

    private static String post(String action, String id, String title, String about, boolean shared, Set<Tag> tags, String data) throws Exception {
        var user = Minecraft.getInstance().getUser();
        // The server refuses a second request with the same time.
        long now = lastTime = Math.max(lastTime + 1, System.currentTimeMillis());
        String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data.getBytes(StandardCharsets.UTF_8)));
        String text = String.join("\n", "saturn-config-v2", action, user.getProfileId().toString(), user.getName(), String.valueOf(now), id, title, about,
                shared ? "public" : "private", keys(tags), hash);
        var body = new JsonObject();
        body.addProperty("uuid", user.getProfileId().toString());
        body.addProperty("name", user.getName());
        body.addProperty("time", now);
        body.addProperty("id", id);
        body.addProperty("title", title);
        body.addProperty("about", about);
        body.addProperty("public", shared);
        body.add("tags", array(tags));
        body.addProperty("data", data);
        return SaturnService.post("/configs/" + action, body, text);
    }

    private static String explain(Exception error) {
        if (!(error instanceof SaturnService.Refused)) {
            LOGGER.debug("Online config request failed", error);
            return "Can't reach the online configs. Try again later.";
        }
        return switch (String.valueOf(error.getMessage())) {
            case "no account" -> "Sign in with a Microsoft account to have online configs";
            case "clock" -> "Your computer's clock is wrong. Set it and try again.";
            case "blocked" -> "This account can't put configs online";
            case "signature", "expired key" -> "Your account couldn't be confirmed. Restart Minecraft and try again.";
            case "too soon", "old request" -> "Wait a few seconds and try again";
            case "too many" -> "You already have 20 online configs. Remove one first.";
            case "too large", "not a config" -> "This config can't be put online";
            case "gone" -> "This config is no longer online";
            default -> "Can't reach the online configs. Try again later.";
        };
    }

    private static Entry entry(JsonObject row) {
        String id = row.get("id").getAsString(), title = row.get("title").getAsString(), author = row.get("author").getAsString(), about = row.get("about").getAsString();
        if (!id.matches("[0-9a-f]{32}") || !title.matches("[A-Za-z0-9 _.-]{1,32}") || !author.matches("[A-Za-z0-9_]{1,16}")
                || !about.matches("[ -~]{0,50}")) {
            throw new IllegalArgumentException("Unexpected entry");
        }
        return new Entry(id, title, about, author, row.get("public").getAsBoolean(), tags(row.getAsJsonArray("tags")), row.get("loads").getAsInt(),
                row.get("updated").getAsLong());
    }

    private static String keys(Set<Tag> tags) {
        return tags.stream().sorted().map(Tag::key).collect(Collectors.joining(","));
    }

    private static JsonArray array(Set<Tag> tags) {
        var result = new JsonArray();
        tags.stream().sorted().map(Tag::key).forEach(result::add);
        return result;
    }

    private static Set<Tag> tags(JsonArray keys) {
        Set<Tag> result = EnumSet.noneOf(Tag.class);
        for (JsonElement key : keys) for (Tag tag : Tag.values()) if (tag.key().equals(key.getAsString())) result.add(tag);
        return result;
    }

    // ------------------------------------------------------------------ choices for the configs on this computer

    /** What was chosen for a config on this computer, or null when it was never asked. */
    public static Choice choice(String name) {
        return choices().get(name);
    }

    /** Remembers the choice, or forgets it when it is null. */
    public static void remember(String name, Choice choice) {
        if (choice == null) choices().remove(name);
        else choices().put(name, choice);
        var root = new JsonObject();
        for (var entry : choices().entrySet()) {
            var data = new JsonObject();
            data.addProperty("public", entry.getValue().shared());
            data.add("tags", array(entry.getValue().tags()));
            data.addProperty("about", entry.getValue().about());
            data.addProperty("id", entry.getValue().id());
            root.add(entry.getKey(), data);
        }
        try {
            SafeFiles.write(file(), root.toString());
        } catch (IOException error) {
            LOGGER.error("Could not save the online config choices", error);
        }
    }

    private static Map<String, Choice> choices() {
        if (choices != null) return choices;
        choices = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        Path file = file();
        if (!Files.isRegularFile(file)) return choices;
        try {
            for (var entry : JsonParser.parseString(Files.readString(file)).getAsJsonObject().entrySet()) {
                var data = entry.getValue().getAsJsonObject();
                choices.put(entry.getKey(), new Choice(data.get("public").getAsBoolean(), tags(data.getAsJsonArray("tags")),
                        data.has("about") ? data.get("about").getAsString() : "", data.get("id").getAsString()));
            }
        } catch (IOException | RuntimeException error) {
            LOGGER.error("Could not read the online config choices", error);
            SafeFiles.keepUnreadable(file);
        }
        return choices;
    }

    private static Path file() {
        return SaturnClient.CONFIGS.folder().resolve("online-configs.json");
    }
}
