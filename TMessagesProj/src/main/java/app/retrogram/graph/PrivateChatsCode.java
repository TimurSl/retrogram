package app.retrogram.graph;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/**
 * The code that opens locked chats and the hidden chats list (docs/plans/06-graph-features.md, WP 6.1 / 6.2).
 *
 * Pure Java (no Android classes), so it is unit-tested on the JVM. Only a salted PBKDF2 hash of the code is stored,
 * in the form {@code v1$<iterations>$<salt base64>$<hash base64>}. The code is a 4-digit PIN or a password of at least
 * {@link #MIN_PASSWORD_LENGTH} characters.
 */
public final class PrivateChatsCode {

    public static final int TYPE_PIN = 0;
    public static final int TYPE_PASSWORD = 1;

    public static final int PIN_LENGTH = 4;
    public static final int MIN_PASSWORD_LENGTH = 4;

    static final int ITERATIONS = 20_000;
    private static final int SALT_BYTES = 16;
    private static final int HASH_BITS = 256;
    private static final String PREFIX = "v1";

    private static final SecureRandom RANDOM = new SecureRandom();

    private PrivateChatsCode() {
    }

    /** Whether [code] is acceptable as a new code of [type]. */
    public static boolean isValid(int type, String code) {
        if (code == null) {
            return false;
        }
        if (type == TYPE_PIN) {
            if (code.length() != PIN_LENGTH) {
                return false;
            }
            for (int i = 0; i < code.length(); i++) {
                char c = code.charAt(i);
                if (c < '0' || c > '9') {
                    return false;
                }
            }
            return true;
        }
        return type == TYPE_PASSWORD && code.length() >= MIN_PASSWORD_LENGTH && !code.trim().isEmpty();
    }

    /** Hashes [code] with a fresh random salt. */
    public static String hash(String code) {
        byte[] salt = new byte[SALT_BYTES];
        RANDOM.nextBytes(salt);
        return hash(code, salt, ITERATIONS);
    }

    static String hash(String code, byte[] salt, int iterations) {
        byte[] derived = derive(code, salt, iterations);
        Base64.Encoder enc = Base64.getEncoder();
        return PREFIX + "$" + iterations + "$" + enc.encodeToString(salt) + "$" + enc.encodeToString(derived);
    }

    /** Whether [code] matches [stored] (a value made by {@link #hash(String)}). A malformed [stored] never matches. */
    public static boolean verify(String code, String stored) {
        if (code == null || stored == null) {
            return false;
        }
        String[] parts = stored.split("\\$");
        if (parts.length != 4 || !PREFIX.equals(parts[0])) {
            return false;
        }
        try {
            int iterations = Integer.parseInt(parts[1]);
            if (iterations < 1 || iterations > 10_000_000) {
                return false;
            }
            Base64.Decoder dec = Base64.getDecoder();
            byte[] salt = dec.decode(parts[2]);
            byte[] expected = dec.decode(parts[3]);
            byte[] actual = derive(code, salt, iterations);
            return MessageDigest.isEqual(expected, actual);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static byte[] derive(String code, byte[] salt, int iterations) {
        char[] chars = code.toCharArray();
        PBEKeySpec spec = new PBEKeySpec(chars, salt, iterations, HASH_BITS);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } catch (Exception e) {
            // PBKDF2WithHmacSHA256 exists on Android 8+ (minSdk 27) and every desktop JVM; fall back to salted SHA-256
            // rounds so a missing provider cannot lock the user out.
            try {
                MessageDigest md = MessageDigest.getInstance("SHA-256");
                byte[] data = code.getBytes(StandardCharsets.UTF_8);
                byte[] out = new byte[0];
                for (int i = 0; i < iterations; i++) {
                    md.reset();
                    md.update(salt);
                    md.update(out);
                    md.update(data);
                    out = md.digest();
                }
                return out;
            } catch (Exception e2) {
                throw new IllegalStateException(e2);
            }
        } finally {
            spec.clearPassword();
            java.util.Arrays.fill(chars, '\0');
        }
    }
}
