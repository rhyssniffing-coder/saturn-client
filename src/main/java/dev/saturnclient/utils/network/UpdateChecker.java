package dev.saturnclient.utils.network;

import dev.saturnclient.systems.modules.client.CinematicMenuModule;
import dev.saturnclient.SaturnClient;
import java.util.regex.Pattern;
import java.util.regex.Matcher;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Lightweight update checker: pings the GitHub releases API in the background and
 * exposes whether a newer Saturn Client build is available.
 */
public final class UpdateChecker {
    private static final Logger LOGGER = LoggerFactory.getLogger(UpdateChecker.class);
    private static final String API = "https://api.github.com/repos/rhyssniffing-coder/saturn-client/releases?per_page=5";
    private static final long REFRESH_MILLIS = 30L * 60 * 1000;

    private static final Pattern VERSION = Pattern.compile("\\d{1,9}(\\.\\d{1,9})*");

    private static volatile boolean available;
    private static volatile String latestTag = "";
    private static volatile String releaseUrl = "";

    private UpdateChecker() {
    }

    public static void start() {
        Thread thread = new Thread(UpdateChecker::loop, "Saturn Client update checker");
        thread.setDaemon(true);
        thread.start();
    }

    public static boolean available() {
        return available;
    }

    public static String latestTag() {
        return latestTag;
    }

    public static String releaseUrl() {
        return releaseUrl;
    }

    private static void loop() {
        try {
            Thread.sleep(4000);
        } catch (InterruptedException ignored) {
            return;
        }
        while (true) {
            try {
                if (SaturnClient.MODULES.get(CinematicMenuModule.class).checksForUpdates()) refresh();
            } catch (Exception error) {
                LOGGER.debug("Update check failed", error);
            }
            try {
                Thread.sleep(REFRESH_MILLIS);
            } catch (InterruptedException ignored) {
                return;
            }
        }
    }

    private static void refresh() throws Exception {
        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
        HttpRequest request = HttpRequest.newBuilder(URI.create(API))
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "SaturnClient-UpdateChecker")
                .timeout(Duration.ofSeconds(15))
                .GET()
                .build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            return;
        }
        JsonArray releases = JsonParser.parseString(response.body()).getAsJsonArray();
        if (releases.isEmpty()) {
            return;
        }
        // GitHub lists releases by date, so a late fix for an old version can come first.
        JsonObject release = null;
        for (var element : releases) {
            JsonObject candidate = element.getAsJsonObject();
            if (candidate.has("draft") && candidate.get("draft").getAsBoolean()) continue;
            // The betas before 1.0 have higher numbers and are marked as prereleases.
            if (candidate.has("prerelease") && candidate.get("prerelease").getAsBoolean()) continue;
            if (release == null || isNewer(candidate.get("tag_name").getAsString(), release.get("tag_name").getAsString())) {
                release = candidate;
            }
        }
        if (release == null) return;
        String tag = release.get("tag_name").getAsString();
        String url = release.has("html_url") ? release.get("html_url").getAsString() : "";
        String current = FabricLoader.getInstance().getModContainer("saturnclient")
                .map(container -> container.getMetadata().getVersion().getFriendlyString())
                .orElse("");
        if (isNewer(tag, current)) {
            available = true;
            latestTag = tag;
            releaseUrl = url;
        }
    }

    /** Compares numeric segments of e.g. 1.1.10-beta vs 1.1.9-beta. */
    static boolean isNewer(String candidate, String current) {
        List<Integer> candidateParts = numericParts(candidate);
        List<Integer> currentParts = numericParts(current);
        int size = Math.max(candidateParts.size(), currentParts.size());
        for (int i = 0; i < size; i++) {
            int a = i < candidateParts.size() ? candidateParts.get(i) : 0;
            int b = i < currentParts.size() ? currentParts.get(i) : 0;
            if (a != b) {
                return a > b;
            }
        }
        return false;
    }

    private static List<Integer> numericParts(String version) {
        List<Integer> parts = new ArrayList<>();
        // Only the leading version counts: 1.2.0-beta.4+26.3 is 1.2.0, not 1.2.0.426.3.
        Matcher matcher = VERSION.matcher(version);
        if (!matcher.find()) return parts;
        for (String part : matcher.group().split("\\.")) {
            parts.add(Integer.parseInt(part));
        }
        return parts;
    }
}
