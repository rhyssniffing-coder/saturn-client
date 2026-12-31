package dev.saturnclient.systems.online;

import dev.saturnclient.SaturnClient;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.ProfileKeyPair;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.Signature;
import java.time.Duration;
import java.util.Base64;
import java.util.concurrent.TimeUnit;

/**
 * Connection to Saturn's own small server (folder cloudflare/leaderboard), shared by the leaderboard and the online
 * configs. Requests that change something are signed with the chat key of the player's Minecraft account, so nobody can
 * act under another name. Call everything except {@link #online} from a background thread.
 */
public final class SaturnService {
    private static final Logger LOGGER = LoggerFactory.getLogger(SaturnService.class);
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();
    private static String address;

    /** The server answered, and said no; the message is its short code, such as "too soon". */
    public static final class Refused extends Exception {
        public Refused(String code) {
            super(code);
        }
    }

    private SaturnService() {
    }

    /** False while no server is set up; everything online then stays off. */
    public static boolean online() {
        return !address().isEmpty();
    }

    private static synchronized String address() {
        if (address != null) return address;
        address = System.getProperty("saturn.leaderboard", "");
        if (address.isEmpty()) {
            var id = SaturnClient.id("leaderboard.txt");
            try (var in = Minecraft.getInstance().getResourceManager().open(id)) {
                address = new String(in.readAllBytes(), StandardCharsets.UTF_8).strip();
            } catch (IOException error) {
                LOGGER.error("Could not read the server address", error);
            }
            if (!address.startsWith("https://")) address = "";
        }
        while (address.endsWith("/")) address = address.substring(0, address.length() - 1);
        return address;
    }

    public static String get(String path) throws Exception {
        return send(HttpRequest.newBuilder(URI.create(address() + path)).GET());
    }

    /** Downloads a small file; one that is larger than it may be is refused before all of it is here. */
    public static byte[] getBytes(String path, int limit) throws Exception {
        HttpResponse<InputStream> answer = HTTP.send(HttpRequest.newBuilder(URI.create(address() + path)).GET().header("User-Agent", "SaturnClient")
                .timeout(Duration.ofSeconds(20)).build(), HttpResponse.BodyHandlers.ofInputStream());
        try (InputStream in = answer.body()) {
            if (answer.statusCode() != 200) throw new Refused("gone");
            byte[] data = in.readNBytes(limit + 1);
            if (data.length > limit) throw new IOException("Too large");
            return data;
        }
    }

    /** Adds the signature over the text to the body and sends it. */
    public static String post(String path, JsonObject body, String text) throws Exception {
        ProfileKeyPair keys = Minecraft.getInstance().getProfileKeyPairManager().prepareKeyPair().get(20, TimeUnit.SECONDS)
                .orElseThrow(() -> new Refused("no account"));
        var key = keys.publicKey().data();
        Base64.Encoder base64 = Base64.getEncoder();
        body.addProperty("expires", key.expiresAt().toEpochMilli());
        body.addProperty("key", base64.encodeToString(key.key().getEncoded()));
        body.addProperty("keySignature", base64.encodeToString(key.keySignature()));
        body.addProperty("signature", base64.encodeToString(sign(keys, text)));
        return send(HttpRequest.newBuilder(URI.create(address() + path)).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString())));
    }

    private static byte[] sign(ProfileKeyPair keys, String text) throws GeneralSecurityException {
        Signature signature = Signature.getInstance("SHA256withRSA");
        signature.initSign(keys.privateKey());
        signature.update(text.getBytes(StandardCharsets.UTF_8));
        return signature.sign();
    }

    private static String send(HttpRequest.Builder request) throws Exception {
        HttpResponse<String> answer = HTTP.send(request.header("User-Agent", "SaturnClient").timeout(Duration.ofSeconds(12)).build(),
                HttpResponse.BodyHandlers.ofString());
        if (answer.statusCode() == 200) return answer.body();
        String error;
        try {
            error = JsonParser.parseString(answer.body()).getAsJsonObject().get("error").getAsString();
        } catch (RuntimeException unreadable) {
            error = "";
        }
        throw new Refused(error);
    }
}
