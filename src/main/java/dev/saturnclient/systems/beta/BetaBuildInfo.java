package dev.saturnclient.systems.beta;

import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Properties;

/**
 * Local-only beta metadata for the ClickGUI footer and diagnostics.
 *
 * The SHA-256 is a fingerprint of the version/commit identity baked into the
 * build, not a remote lookup. No network calls and no account data are used.
 */
public final class BetaBuildInfo {
    private static final String RESOURCE = "saturnclient-beta.properties";
    private static final String FALLBACK_COMMIT = "unknown";

    private static final String VERSION = loadVersion();
    private static final String COMMIT = commit();
    private static final String SHA_256 = fingerprint(VERSION, COMMIT);

    public static String version() {
        return VERSION;
    }

    public static String commitPrefix() {
        return COMMIT.length() <= 7 ? COMMIT : COMMIT.substring(0, 7);
    }

    public static String sha256Prefix() {
        return SHA_256.substring(0, Math.min(12, SHA_256.length()));
    }

    public static String sha256() {
        return SHA_256;
    }

    /** Short footer line: "Saturn beta 1.1.5 - ff8b1e2 - sha256:abcd1234abcd - Paradox". */
    public static String footerLine() {
        return "Saturn beta " + VERSION + " - " + commitPrefix() + " - sha256:" + sha256Prefix() + " - Paradox";
    }

    public static String badge() {
        return "BETA - Paradox";
    }

    private static String loadVersion() {
        try {
            return FabricLoader.getInstance().getModContainer("saturnclient")
                    .map(container -> container.getMetadata().getVersion().getFriendlyString())
                    .orElse("dev");
        } catch (RuntimeException unavailable) {
            return "dev";
        }
    }

    private static String commit() {
        Properties properties = new Properties();
        try (InputStream stream = BetaBuildInfo.class.getClassLoader().getResourceAsStream(RESOURCE)) {
            if (stream != null) {
                properties.load(stream);
                String value = properties.getProperty("commit", FALLBACK_COMMIT).strip();
                if (!value.isEmpty()) return value;
            }
        } catch (IOException ignored) {
        }
        return FALLBACK_COMMIT;
    }

    private static String fingerprint(String version, String commit) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(("saturnclient|" + version + "|" + commit).getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder(bytes.length * 2);
            for (byte value : bytes) result.append(String.format("%02x", value & 255));
            return result.toString();
        } catch (NoSuchAlgorithmException impossible) {
            return "unavailable";
        }
    }

    private BetaBuildInfo() {
    }
}
