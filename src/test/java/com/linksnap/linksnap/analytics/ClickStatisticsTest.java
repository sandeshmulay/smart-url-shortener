package com.linksnap.linksnap.analytics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import com.linksnap.linksnap.entity.ShortUrl;
import com.linksnap.linksnap.exception.InvalidFieldException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;

class ClickStatisticsTest {

    @Test
    void periodDefaultsTo30Days() {
        assertThat(ClickStatistics.parseDays(null)).isEqualTo(30);
    }

    @ParameterizedTest
    @CsvSource({"1, 1", "7, 7", "' 90 ', 90", "365, 365", "007, 7"})
    void acceptsWholeNumbersFrom1To365(String days, int expected) {
        assertThat(ClickStatistics.parseDays(days)).isEqualTo(expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "366", "999", "1000", "-1", "+7", "7.0", "1e2", "seven", "", " ", "99999999999999999999"})
    void rejectsEverythingElseOnTheDaysField(String days) {
        assertThatThrownBy(() -> ClickStatistics.parseDays(days))
                .isInstanceOfSatisfying(InvalidFieldException.class, exception -> {
                    assertThat(exception.getField()).isEqualTo("days");
                    assertThat(exception.getMessage()).isEqualTo("days must be a whole number from 1 to 365");
                });
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1, 366})
    void refusesAPeriodOutOfRangeWithoutQuerying(int days) {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        ClickStatistics statistics = new ClickStatistics(jdbc, Clock.fixed(Instant.parse("2026-12-22T10:00:00Z"), ZoneOffset.UTC));

        assertThatThrownBy(() -> statistics.forLink(new ShortUrl("https://example.com", "abc123", Instant.EPOCH), days))
                .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(jdbc);
    }
}
