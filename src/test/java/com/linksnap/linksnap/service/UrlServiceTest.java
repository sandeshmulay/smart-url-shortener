package com.linksnap.linksnap.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.linksnap.linksnap.config.AppProperties;
import com.linksnap.linksnap.dto.CreateUrlRequest;
import com.linksnap.linksnap.dto.UrlResponse;
import com.linksnap.linksnap.entity.ShortUrl;
import com.linksnap.linksnap.repository.UrlRepository;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;

@ExtendWith(MockitoExtension.class)
class UrlServiceTest {

    @Mock
    private UrlRepository urlRepository;

    private UrlService urlService;

    @BeforeEach
    void setUp() {
        urlService = new UrlService(urlRepository, new AppProperties("https://lnk.test"),
                Clock.fixed(Instant.parse("2026-01-01T10:00:00Z"), ZoneOffset.UTC));
    }

    // --- short code collisions ---

    @Test
    void retriesWithNewCodeOnShortCodeCollision() {
        when(urlRepository.saveAndFlush(any(ShortUrl.class)))
                .thenThrow(uniqueViolation())
                .thenAnswer(invocation -> invocation.getArgument(0));

        UrlResponse response = urlService.createShortUrl(new CreateUrlRequest("https://example.com"));

        verify(urlRepository, times(2)).saveAndFlush(any(ShortUrl.class));
        assertThat(response.shortUrl()).isEqualTo("https://lnk.test/" + response.shortCode());
    }

    @Test
    void givesUpAfterMaxAttempts() {
        when(urlRepository.saveAndFlush(any(ShortUrl.class))).thenThrow(uniqueViolation());

        assertThatThrownBy(() -> urlService.createShortUrl(new CreateUrlRequest("https://example.com")))
                .isInstanceOf(IllegalStateException.class);
        verify(urlRepository, times(UrlService.MAX_CODE_ATTEMPTS)).saveAndFlush(any(ShortUrl.class));
    }

    @Test
    void doesNotRetryOtherIntegrityViolations() {
        DataIntegrityViolationException notNullViolation = new DataIntegrityViolationException(
                "null value", new SQLException("null value in column", "23502"));
        when(urlRepository.saveAndFlush(any(ShortUrl.class))).thenThrow(notNullViolation);

        assertThatThrownBy(() -> urlService.createShortUrl(new CreateUrlRequest("https://example.com")))
                .isSameAs(notNullViolation);
        verify(urlRepository, times(1)).saveAndFlush(any(ShortUrl.class));
    }

    private static DataIntegrityViolationException uniqueViolation() {
        return new DataIntegrityViolationException(
                "duplicate key", new SQLException("duplicate key value violates unique constraint", "23505"));
    }
}
