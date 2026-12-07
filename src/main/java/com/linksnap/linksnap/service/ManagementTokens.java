package com.linksnap.linksnap.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import org.jspecify.annotations.Nullable;

/**
 * Per-link management tokens: generated when a link is created, shown to the creator
 * once, and stored only as a hash.
 *
 * <p>A token is 256 random bits, so a plain SHA-256 is the right hash: with that much
 * entropy there is nothing to brute-force, unlike human-chosen passwords, which need a
 * slow, salted hash. A stolen database therefore does not reveal usable tokens.
 */
public final class ManagementTokens {

    /** 32 bytes = 256 bits of randomness (the minimum required is 128). */
    static final int TOKEN_BYTES = 32;

    private static final SecureRandom RANDOM = new SecureRandom();

    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();

    private static final HexFormat HEX = HexFormat.of();

    private ManagementTokens() {
    }

    /** A new random token: 43 URL-safe base64 characters, safe to put in an HTTP header. */
    public static String generate() {
        byte[] bytes = new byte[TOKEN_BYTES];
        RANDOM.nextBytes(bytes);
        return ENCODER.encodeToString(bytes);
    }

    /** The value to store for a token: its SHA-256 digest as 64 lowercase hex characters. */
    public static String hash(String token) {
        return HEX.formatHex(sha256(token));
    }

    /**
     * Whether a presented token belongs to a stored hash. The digests are compared in
     * constant time, so response timing does not reveal how much of a guess was right.
     *
     * @return false if no hash is stored (links created before management tokens existed)
     */
    public static boolean matches(String presentedToken, @Nullable String storedHash) {
        if (storedHash == null) {
            return false;
        }
        byte[] expected;
        try {
            expected = HEX.parseHex(storedHash);
        } catch (IllegalArgumentException malformedHash) {
            return false;
        }
        return MessageDigest.isEqual(sha256(presentedToken), expected);
    }

    private static byte[] sha256(String token) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is required on every Java platform", exception);
        }
    }
}
