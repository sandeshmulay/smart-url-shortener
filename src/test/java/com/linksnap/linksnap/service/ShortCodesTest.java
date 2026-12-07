package com.linksnap.linksnap.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.linksnap.linksnap.exception.InvalidFieldException;
import java.security.SecureRandom;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ShortCodesTest {

    @Test
    void generatedCodesAreSixLettersOrDigits() {
        SecureRandom random = new SecureRandom();
        for (int i = 0; i < 1000; i++) {
            String code = ShortCodes.generate(random);

            assertThat(code).matches("[0-9A-Za-z]{6}");
            assertThat(ShortCodes.hasGeneratedShape(code)).isTrue();
        }
    }

    @Test
    void noGeneratedCodeIsEverAcceptedAsAnAlias() {
        SecureRandom random = new SecureRandom();
        for (int i = 0; i < 10_000; i++) {
            String code = ShortCodes.generate(random);

            assertThatThrownBy(() -> ShortCodes.validateCustomAlias(code))
                    .isInstanceOf(InvalidFieldException.class);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "abc",
            "my-link",
            "my_link",
            "abc-de",
            "abcde",
            "abcdefg",
            "Summer_Sale-2026",
            "---",
            "_a_",
            "ABCDEFGHIJKLMNOPQRSTUVWXYZ1234",
            "api-docs",
            "admin_panel",
    })
    void acceptsValidAliases(String alias) {
        assertThat(ShortCodes.validateCustomAlias(alias)).isEqualTo(alias);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            "ab",
            "ABCDEFGHIJKLMNOPQRSTUVWXYZ12345",
            "my link",
            "my.link",
            "my/link",
            "my%20link",
            "émile",
            "abc?x=1",
            "abc#top",
            " abc",
            "abc ",
    })
    void rejectsAliasesWithWrongLengthOrCharacters(String alias) {
        assertRejected(alias, ShortCodes.ALIAS_FORMAT);
    }

    @ParameterizedTest
    @ValueSource(strings = {"api", "API", "Api", "actuator", "admin", "ADMIN", "error", "favicon.ico", "robots.txt",
            "login", "swagger-ui", "health"})
    void rejectsReservedWordsInAnyCase(String alias) {
        assertRejected(alias, ShortCodes.ALIAS_RESERVED);
    }

    @ParameterizedTest
    @ValueSource(strings = {"abc123", "ABCDEF", "000000", "aB3xY9", "summer"})
    void rejectsAliasesShapedLikeGeneratedCodes(String alias) {
        assertRejected(alias, ShortCodes.ALIAS_LOOKS_GENERATED);
    }

    private static void assertRejected(String alias, String reason) {
        assertThatThrownBy(() -> ShortCodes.validateCustomAlias(alias))
                .isInstanceOfSatisfying(InvalidFieldException.class, exception -> {
                    assertThat(exception.getField()).isEqualTo("customAlias");
                    assertThat(exception.getMessage()).isEqualTo(reason);
                });
    }
}
