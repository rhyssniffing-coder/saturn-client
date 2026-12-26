package dev.saturnclient.systems.stars;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/**
 * A code that unlocks bots without points. Codes are signed, and only the public key is in the mod: it can check
 * a code but not make one. Short codes that are a single word come with the mod in {@code stars/words.txt}: a signed
 * line for each, which holds a hash of the word instead of the word itself.
 *
 * @param bots      one bit for each {@link BotUnlock}, in their order
 * @param lastDay   last day it can be entered, in days since 1970, or 0 for no end
 * @param forPlayer true when it only works for the player name it was signed for
 */
public record UnlockCode(int bots, int lastDay, boolean forPlayer, byte[] payload, byte[] signature) {
    private static final Logger LOGGER = LoggerFactory.getLogger(UnlockCode.class);
    private static final String PREFIX = "SATURN-";
    private static final String ALPHABET = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz";
    private static final byte[] CONTEXT = "saturn-unlock-v1".getBytes(StandardCharsets.UTF_8);
    /** Standard header of an Ed25519 key, followed by the key itself. */
    private static final String PUBLIC_KEY = "302a300506032b6570032100" + "399d94e6b54cafc793004e12aa86f0b24aa446145ffc8db5e0527b019caee4c1";
    private static final int VERSION = 1, WORD_VERSION = 2, FOR_PLAYER = 0x80, PAYLOAD = 7, SIGNATURE = 64;
    private static final int WORD_HASH = 16, WORD_ROUNDS = 50_000;
    private static List<UnlockCode> words;
    static final int MAX_LENGTH = 160;

    /** Reads a code, with or without spaces around it; null when it cannot be one. */
    public static UnlockCode read(String text) {
        String code = text.replaceAll("\\s", "");
        boolean prefixed = code.regionMatches(true, 0, PREFIX, 0, PREFIX.length());
        if (prefixed || code.length() > 24) {
            byte[] data = decode(prefixed ? code.substring(PREFIX.length()) : code, PAYLOAD + SIGNATURE);
            return data == null || (data[0] & ~FOR_PLAYER & 0xFF) != VERSION ? null : of(data, PAYLOAD);
        }
        if (!code.matches("[A-Za-z0-9_-]{4,24}")) return null;
        for (UnlockCode word : words()) if (word.matches(code)) return word;
        return null;
    }

    private static UnlockCode of(byte[] data, int payload) {
        return new UnlockCode(data[1] & 0x7F, (data[2] & 0xFF) << 8 | data[3] & 0xFF, (data[0] & FOR_PLAYER) != 0,
                Arrays.copyOf(data, payload), Arrays.copyOfRange(data, payload, data.length));
    }

    private static byte[] decode(String code, int length) {
        if (code.isEmpty() || code.length() > MAX_LENGTH) return null;
        BigInteger number = BigInteger.ZERO, base = BigInteger.valueOf(ALPHABET.length());
        for (int i = 0; i < code.length(); i++) {
            int digit = ALPHABET.indexOf(code.charAt(i));
            if (digit < 0) return null;
            number = number.multiply(base).add(BigInteger.valueOf(digit));
        }
        byte[] data = number.toByteArray();
        // A set top bit makes BigInteger put a zero in front.
        if (data.length == length + 1 && data[0] == 0) return Arrays.copyOfRange(data, 1, data.length);
        return data.length == length ? data : null;
    }

    private static synchronized List<UnlockCode> words() {
        if (words != null) return words;
        words = new ArrayList<>();
        try (var in = UnlockCode.class.getResourceAsStream("/assets/saturnclient/stars/words.txt")) {
            if (in == null) return words;
            for (String line : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\\s+")) {
                byte[] data = decode(line, PAYLOAD + WORD_HASH + SIGNATURE);
                if (data != null && data[0] == WORD_VERSION) words.add(of(data, PAYLOAD + WORD_HASH));
            }
        } catch (IOException error) {
            LOGGER.error("Could not read the word codes", error);
        }
        return words;
    }

    /** Slow on purpose, so that the words cannot be found by trying a dictionary in a moment. */
    private boolean matches(String word) {
        byte[] salt = Arrays.copyOf(CONTEXT, CONTEXT.length + 3);
        System.arraycopy(payload, 4, salt, CONTEXT.length, 3);
        try {
            byte[] hash = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                    .generateSecret(new PBEKeySpec(word.toUpperCase(Locale.ROOT).toCharArray(), salt, WORD_ROUNDS, WORD_HASH * 8)).getEncoded();
            return Arrays.equals(hash, Arrays.copyOfRange(payload, PAYLOAD, PAYLOAD + WORD_HASH));
        } catch (GeneralSecurityException error) {
            return false;
        }
    }

    /** True when the signature is ours and, for a personal code, was made for this player. */
    public boolean genuine(String player) {
        try {
            PublicKey key = KeyFactory.getInstance("Ed25519").generatePublic(new X509EncodedKeySpec(HexFormat.of().parseHex(PUBLIC_KEY)));
            Signature check = Signature.getInstance("Ed25519");
            check.initVerify(key);
            check.update(CONTEXT);
            check.update(payload);
            if (forPlayer) check.update(player.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8));
            return check.verify(signature);
        } catch (GeneralSecurityException error) {
            return false;
        }
    }

    public boolean expired() {
        return lastDay != 0 && LocalDate.now(ZoneOffset.UTC).toEpochDay() > lastDay;
    }

    public boolean opens(BotUnlock unlock) {
        return (bots >> unlock.ordinal() & 1) != 0;
    }
}
