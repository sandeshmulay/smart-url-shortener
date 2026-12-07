package com.linksnap.linksnap.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Base64;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ManagementTokensTest {

    @Test
    void tokenHasAtLeast128BitsOfRandomnessAndIsHeaderSafe() {
        String token = ManagementTokens.generate();

        assertThat(token).matches("[A-Za-z0-9_-]{43}");
        byte[] raw = Base64.getUrlDecoder().decode(token);
        assertThat(raw.length * 8).isGreaterThanOrEqualTo(128).isEqualTo(256);
    }

    @Test
    void tokensAreUnique() {
        Set<String> tokens = new HashSet<>();
        for (int i = 0; i < 10_000; i++) {
            tokens.add(ManagementTokens.generate());
        }

        assertThat(tokens).hasSize(10_000);
    }

    @Test
    void hashIsSha256HexAndNeverTheTokenItself() {
        String token = ManagementTokens.generate();

        String hash = ManagementTokens.hash(token);

        assertThat(hash).matches("[0-9a-f]{64}").doesNotContain(token);
        assertThat(ManagementTokens.hash(token)).isEqualTo(hash);
    }

    @Test
    void hashMatchesAKnownSha256Vector() {
        // SHA-256("abc"), FIPS 180-2 test vector
        assertThat(ManagementTokens.hash("abc"))
                .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
    }

    @Test
    void matchesOnlyTheTokenThatWasHashed() {
        String token = ManagementTokens.generate();
        String storedHash = ManagementTokens.hash(token);

        assertThat(ManagementTokens.matches(token, storedHash)).isTrue();
        assertThat(ManagementTokens.matches(ManagementTokens.generate(), storedHash)).isFalse();
        assertThat(ManagementTokens.matches(token + "x", storedHash)).isFalse();
        assertThat(ManagementTokens.matches("", storedHash)).isFalse();
    }

    @Test
    void nothingMatchesAMissingOrMalformedHash() {
        String token = ManagementTokens.generate();

        assertThat(ManagementTokens.matches(token, null)).isFalse();
        assertThat(ManagementTokens.matches(token, "not-hex")).isFalse();
        assertThat(ManagementTokens.matches(token, "")).isFalse();
    }
}
