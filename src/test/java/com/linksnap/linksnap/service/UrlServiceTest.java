package com.linksnap.linksnap.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.linksnap.linksnap.config.AppProperties;
import com.linksnap.linksnap.dto.CreateUrlRequest;
import com.linksnap.linksnap.dto.UrlDetailsResponse;
import com.linksnap.linksnap.dto.UrlResponse;
import com.linksnap.linksnap.entity.ShortUrl;
import com.linksnap.linksnap.exception.InvalidUrlException;
import com.linksnap.linksnap.exception.ShortUrlExpiredException;
import com.linksnap.linksnap.exception.ShortUrlNotFoundException;
import com.linksnap.linksnap.repository.UrlRepository;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class UrlServiceTest {

    private static final Instant NOW = Instant.parse("2026-01-01T10:00:00Z");

    private static final String TARGET = "https://example.com/some/path";

    @Mock
    private UrlRepository urlRepository;

    private UrlService urlService;

    @BeforeEach
    void setUp() {
        urlService = new UrlService(urlRepository, new AppProperties("https://lnk.test"),
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Nested
    class CreateShortUrl {

        @Test
        void returnsRandomAlphanumericCodeOnTheConfiguredBaseUrl() {
            when(urlRepository.saveAndFlush(any(ShortUrl.class))).thenAnswer(invocation -> invocation.getArgument(0));

            UrlResponse response = urlService.createShortUrl(new CreateUrlRequest(TARGET));

            assertThat(response.shortCode()).matches("[0-9A-Za-z]{6}");
            assertThat(response.shortUrl()).isEqualTo("https://lnk.test/" + response.shortCode());
            assertThat(response.originalUrl()).isEqualTo(TARGET);
            assertThat(response.createdAt()).isEqualTo(NOW);
        }

        @Test
        void storesNewLinkWithClockTimeNoExpiryAndZeroClicks() {
            when(urlRepository.saveAndFlush(any(ShortUrl.class))).thenAnswer(invocation -> invocation.getArgument(0));

            urlService.createShortUrl(new CreateUrlRequest(TARGET));

            ArgumentCaptor<ShortUrl> saved = ArgumentCaptor.forClass(ShortUrl.class);
            verify(urlRepository).saveAndFlush(saved.capture());
            assertThat(saved.getValue().getOriginalUrl()).isEqualTo(TARGET);
            assertThat(saved.getValue().getCreatedAt()).isEqualTo(NOW);
            assertThat(saved.getValue().getExpiresAt()).isNull();
            assertThat(saved.getValue().getClickCount()).isZero();
        }

        @ParameterizedTest
        @ValueSource(strings = {
                "https://example.com/a b",
                "https://example.com/search?q=a|b",
                "https://example.com/{id}",
                "http://my_host.local/",
                "http://",
                "https://.",
                "ftp://example.com/file"
        })
        void rejectsUrlsThatAreNotUsableHttpUrls(String url) {
            assertThatThrownBy(() -> urlService.createShortUrl(new CreateUrlRequest(url)))
                    .isInstanceOf(InvalidUrlException.class);
            verifyNoInteractions(urlRepository);
        }

        @Test
        void retriesWithNewCodeOnShortCodeCollision() {
            when(urlRepository.saveAndFlush(any(ShortUrl.class)))
                    .thenThrow(uniqueViolation())
                    .thenAnswer(invocation -> invocation.getArgument(0));

            UrlResponse response = urlService.createShortUrl(new CreateUrlRequest(TARGET));

            verify(urlRepository, times(2)).saveAndFlush(any(ShortUrl.class));
            assertThat(response.shortUrl()).isEqualTo("https://lnk.test/" + response.shortCode());
        }

        @Test
        void givesUpAfterMaxAttempts() {
            when(urlRepository.saveAndFlush(any(ShortUrl.class))).thenThrow(uniqueViolation());

            assertThatThrownBy(() -> urlService.createShortUrl(new CreateUrlRequest(TARGET)))
                    .isInstanceOf(IllegalStateException.class);
            verify(urlRepository, times(UrlService.MAX_CODE_ATTEMPTS)).saveAndFlush(any(ShortUrl.class));
        }

        @Test
        void doesNotRetryOtherIntegrityViolations() {
            DataIntegrityViolationException notNullViolation = new DataIntegrityViolationException(
                    "null value", new SQLException("null value in column", "23502"));
            when(urlRepository.saveAndFlush(any(ShortUrl.class))).thenThrow(notNullViolation);

            assertThatThrownBy(() -> urlService.createShortUrl(new CreateUrlRequest(TARGET)))
                    .isSameAs(notNullViolation);
            verify(urlRepository, times(1)).saveAndFlush(any(ShortUrl.class));
        }
    }

    @Nested
    class Resolve {

        @Test
        void visitReturnsTargetAndCountsTheClick() {
            when(urlRepository.findByShortCode("abc123")).thenReturn(Optional.of(link("abc123", null)));

            assertThat(urlService.resolveOriginalUrlAndCountClick("abc123")).isEqualTo(TARGET);
            verify(urlRepository).incrementClickCount(42L);
        }

        @Test
        void sideEffectFreeResolveDoesNotCount() {
            when(urlRepository.findByShortCode("abc123")).thenReturn(Optional.of(link("abc123", null)));

            assertThat(urlService.resolveOriginalUrl("abc123")).isEqualTo(TARGET);
            verify(urlRepository, never()).incrementClickCount(any());
        }

        @Test
        void unknownCodeIsNotFound() {
            when(urlRepository.findByShortCode("nope00")).thenReturn(Optional.empty());

            assertThatThrownBy(() -> urlService.resolveOriginalUrlAndCountClick("nope00"))
                    .isInstanceOf(ShortUrlNotFoundException.class);
            assertThatThrownBy(() -> urlService.resolveOriginalUrl("nope00"))
                    .isInstanceOf(ShortUrlNotFoundException.class);
            verify(urlRepository, never()).incrementClickCount(any());
        }

        @Test
        void expiredLinkIsGoneAndNotCounted() {
            when(urlRepository.findByShortCode("old000"))
                    .thenReturn(Optional.of(link("old000", NOW.minus(1, ChronoUnit.MICROS))));

            assertThatThrownBy(() -> urlService.resolveOriginalUrlAndCountClick("old000"))
                    .isInstanceOf(ShortUrlExpiredException.class);
            assertThatThrownBy(() -> urlService.resolveOriginalUrl("old000"))
                    .isInstanceOf(ShortUrlExpiredException.class);
            verify(urlRepository, never()).incrementClickCount(any());
        }

        @Test
        void linkExpiringNowOrLaterStillResolves() {
            when(urlRepository.findByShortCode("now000")).thenReturn(Optional.of(link("now000", NOW)));
            when(urlRepository.findByShortCode("fut000"))
                    .thenReturn(Optional.of(link("fut000", NOW.plus(1, ChronoUnit.DAYS))));

            assertThat(urlService.resolveOriginalUrlAndCountClick("now000")).isEqualTo(TARGET);
            assertThat(urlService.resolveOriginalUrlAndCountClick("fut000")).isEqualTo(TARGET);
            verify(urlRepository, times(2)).incrementClickCount(42L);
        }
    }

    @Nested
    class Details {

        @Test
        void mapsAllFields() {
            ShortUrl link = link("abc123", NOW.plus(7, ChronoUnit.DAYS));
            link.setClickCount(9L);
            when(urlRepository.findByShortCode("abc123")).thenReturn(Optional.of(link));

            UrlDetailsResponse details = urlService.getUrlDetails("abc123");

            assertThat(details).isEqualTo(new UrlDetailsResponse(
                    42L, TARGET, "abc123", "https://lnk.test/abc123",
                    NOW.minus(1, ChronoUnit.DAYS), NOW.plus(7, ChronoUnit.DAYS), 9L));
        }

        @Test
        void unknownCodeIsNotFound() {
            when(urlRepository.findByShortCode("nope00")).thenReturn(Optional.empty());

            assertThatThrownBy(() -> urlService.getUrlDetails("nope00"))
                    .isInstanceOf(ShortUrlNotFoundException.class);
        }
    }

    @Nested
    class Delete {

        @Test
        void deletesExistingLink() {
            ShortUrl link = link("abc123", null);
            when(urlRepository.findByShortCode("abc123")).thenReturn(Optional.of(link));

            urlService.deleteShortUrl("abc123");

            verify(urlRepository).delete(link);
        }

        @Test
        void unknownCodeIsNotFound() {
            when(urlRepository.findByShortCode("nope00")).thenReturn(Optional.empty());

            assertThatThrownBy(() -> urlService.deleteShortUrl("nope00"))
                    .isInstanceOf(ShortUrlNotFoundException.class);
            verify(urlRepository, never()).delete(any());
        }
    }

    /** A stored link with id 42, created a day before NOW. */
    private static ShortUrl link(String code, Instant expiresAt) {
        ShortUrl link = new ShortUrl(TARGET, code, NOW.minus(1, ChronoUnit.DAYS));
        link.setExpiresAt(expiresAt);
        ReflectionTestUtils.setField(link, "id", 42L);
        return link;
    }

    private static DataIntegrityViolationException uniqueViolation() {
        return new DataIntegrityViolationException(
                "duplicate key", new SQLException("duplicate key value violates unique constraint", "23505"));
    }
}
