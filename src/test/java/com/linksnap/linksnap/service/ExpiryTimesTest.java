package com.linksnap.linksnap.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.linksnap.linksnap.exception.InvalidFieldException;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class ExpiryTimesTest {

    private static final Instant NOW = Instant.parse("2026-01-01T10:00:00Z");

    @ParameterizedTest
    @CsvSource(delimiterString = "=>", value = {
            "2026-12-31T23:59:59Z                 => 2026-12-31T23:59:59Z",
            "2026-12-31T23:59:59+05:30            => 2026-12-31T18:29:59Z",
            "2026-12-31T23:59:59-08:00            => 2027-01-01T07:59:59Z",
            "2026-06-01T12:00Z                    => 2026-06-01T12:00:00Z",
            "2026-06-01T12:00:00.5Z               => 2026-06-01T12:00:00.500Z",
            "'  2026-06-01T12:00:00Z  '           => 2026-06-01T12:00:00Z",
            "9999-12-31T23:59:59Z                 => 9999-12-31T23:59:59Z",
    })
    void acceptsIso8601DateTimesWithAnOffset(String value, String expected) {
        assertThat(ExpiryTimes.parse(value, NOW)).isEqualTo(Instant.parse(expected));
    }

    @Test
    void truncatesToTheDatabasePrecisionOfMicroseconds() {
        assertThat(ExpiryTimes.parse("2026-06-01T12:00:00.123456789Z", NOW))
                .isEqualTo(Instant.parse("2026-06-01T12:00:00.123456Z"));
    }

    @Test
    void acceptsOneMicrosecondAfterNow() {
        assertThat(ExpiryTimes.parse("2026-01-01T10:00:00.000001Z", NOW))
                .isEqualTo(Instant.parse("2026-01-01T10:00:00.000001Z"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "2026-12-31T23:59:59",
            "2026-12-31",
            "2026-12-31 23:59:59Z",
            "31/12/2026",
            "tomorrow",
            "1767225599",
            "",
            "2026-12-31T23:59:59+05:30[Asia/Kolkata]",
            "2026-13-01T00:00:00Z",
    })
    void rejectsValuesWithoutAnUnambiguousMoment(String value) {
        assertRejected(value, ExpiryTimes.FORMAT);
    }

    @ParameterizedTest
    @ValueSource(strings = {"2026-01-01T10:00:00Z", "2026-01-01T09:59:59Z", "2020-01-01T00:00:00Z",
            "2026-01-01T15:30:00+05:30", "2026-01-01T10:00:00.0000001Z"})
    void rejectsNowAndThePast(String value) {
        assertRejected(value, ExpiryTimes.NOT_IN_FUTURE);
    }

    @ParameterizedTest
    @ValueSource(strings = {"+10000-01-01T00:00:00Z", "+999999999-12-31T23:59:59Z"})
    void rejectsExpiriesBeyondYear9999(String value) {
        assertRejected(value, ExpiryTimes.TOO_LATE);
    }

    private static void assertRejected(String value, String reason) {
        assertThatThrownBy(() -> ExpiryTimes.parse(value, NOW))
                .isInstanceOfSatisfying(InvalidFieldException.class, exception -> {
                    assertThat(exception.getField()).isEqualTo("expiresAt");
                    assertThat(exception.getMessage()).isEqualTo(reason);
                });
    }
}
