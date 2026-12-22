package com.linksnap.linksnap.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.linksnap.linksnap.QrImages;
import com.linksnap.linksnap.analytics.ClickRecorder;
import com.linksnap.linksnap.analytics.ClickStatistics;
import com.linksnap.linksnap.analytics.Visit;
import com.linksnap.linksnap.config.AppProperties;
import com.linksnap.linksnap.dto.ClickStatsResponse;
import com.linksnap.linksnap.dto.CreateUrlRequest;
import com.linksnap.linksnap.dto.UrlDetailsResponse;
import com.linksnap.linksnap.dto.UrlResponse;
import com.linksnap.linksnap.entity.ShortUrl;
import com.linksnap.linksnap.exception.CustomAliasTakenException;
import com.linksnap.linksnap.exception.InvalidFieldException;
import com.linksnap.linksnap.exception.InvalidUrlException;
import com.linksnap.linksnap.exception.ManagementTokenRejectedException;
import com.linksnap.linksnap.exception.ManagementTokenRequiredException;
import com.linksnap.linksnap.exception.ShortUrlExpiredException;
import com.linksnap.linksnap.exception.ShortUrlNotFoundException;
import com.linksnap.linksnap.repository.UrlRepository;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class UrlServiceTest {

    private static final Instant NOW = Instant.parse("2026-01-01T10:00:00Z");

    private static final String TARGET = "https://example.com/some/path";

    private static final Visit VISIT = new Visit(
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) Chrome/131.0 Safari/537.36", "https://example.org/", "203.0.113.9");

    @Mock
    private UrlRepository urlRepository;

    @Mock
    private ClickRecorder clickRecorder;

    @Mock
    private ClickStatistics clickStatistics;

    private UrlService urlService;

    @BeforeEach
    void setUp() {
        AppProperties appProperties = new AppProperties("https://lnk.test");
        urlService = new UrlService(urlRepository, appProperties, new DestinationPolicy(appProperties),
                clickRecorder, clickStatistics, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Nested
    class CreateShortUrl {

        @Test
        void returnsRandomAlphanumericCodeOnTheConfiguredBaseUrl() {
            when(urlRepository.saveAndFlush(any(ShortUrl.class))).thenAnswer(invocation -> invocation.getArgument(0));

            UrlResponse response = urlService.createShortUrl(new CreateUrlRequest(TARGET, null, null));

            assertThat(response.shortCode()).matches("[0-9A-Za-z]{6}");
            assertThat(response.shortUrl()).isEqualTo("https://lnk.test/" + response.shortCode());
            assertThat(response.originalUrl()).isEqualTo(TARGET);
            assertThat(response.createdAt()).isEqualTo(NOW);
        }

        @Test
        void returnsAManagementTokenAndStoresOnlyItsHash() {
            when(urlRepository.saveAndFlush(any(ShortUrl.class))).thenAnswer(invocation -> invocation.getArgument(0));

            UrlResponse response = urlService.createShortUrl(new CreateUrlRequest(TARGET, null, null));

            ArgumentCaptor<ShortUrl> saved = ArgumentCaptor.forClass(ShortUrl.class);
            verify(urlRepository).saveAndFlush(saved.capture());
            assertThat(response.managementToken()).matches("[A-Za-z0-9_-]{43}");
            assertThat(saved.getValue().getManagementTokenHash())
                    .isEqualTo(ManagementTokens.hash(response.managementToken()))
                    .isNotEqualTo(response.managementToken());
        }

        @Test
        void everyLinkGetsADifferentToken() {
            when(urlRepository.saveAndFlush(any(ShortUrl.class))).thenAnswer(invocation -> invocation.getArgument(0));

            UrlResponse first = urlService.createShortUrl(new CreateUrlRequest(TARGET, null, null));
            UrlResponse second = urlService.createShortUrl(new CreateUrlRequest(TARGET, null, null));

            assertThat(first.managementToken()).isNotEqualTo(second.managementToken());
        }

        @Test
        void keepsTheSameTokenAcrossShortCodeRetries() {
            when(urlRepository.saveAndFlush(any(ShortUrl.class)))
                    .thenThrow(uniqueViolation())
                    .thenAnswer(invocation -> invocation.getArgument(0));

            UrlResponse response = urlService.createShortUrl(new CreateUrlRequest(TARGET, null, null));

            ArgumentCaptor<ShortUrl> saved = ArgumentCaptor.forClass(ShortUrl.class);
            verify(urlRepository, times(2)).saveAndFlush(saved.capture());
            assertThat(saved.getAllValues()).extracting(ShortUrl::getManagementTokenHash)
                    .containsOnly(ManagementTokens.hash(response.managementToken()));
        }

        @Test
        void storesNewLinkWithClockTimeNoExpiryAndZeroClicks() {
            when(urlRepository.saveAndFlush(any(ShortUrl.class))).thenAnswer(invocation -> invocation.getArgument(0));

            urlService.createShortUrl(new CreateUrlRequest(TARGET, null, null));

            ArgumentCaptor<ShortUrl> saved = ArgumentCaptor.forClass(ShortUrl.class);
            verify(urlRepository).saveAndFlush(saved.capture());
            assertThat(saved.getValue().getOriginalUrl()).isEqualTo(TARGET);
            assertThat(saved.getValue().getCreatedAt()).isEqualTo(NOW);
            assertThat(saved.getValue().getExpiresAt()).isNull();
            assertThat(saved.getValue().getClickCount()).isZero();
        }

        @ParameterizedTest
        @ValueSource(strings = {
                "http://my_host.local/",
                "http://",
                "https://.",
                "ftp://example.com/file",
                "HTTPS:example.com",
                "https://example.com/a\nb"
        })
        void rejectsUrlsThatAreNotUsableHttpUrls(String url) {
            assertThatThrownBy(() -> urlService.createShortUrl(new CreateUrlRequest(url, null, null)))
                    .isInstanceOf(InvalidUrlException.class);
            verifyNoInteractions(urlRepository);
        }

        @ParameterizedTest
        @ValueSource(strings = {
                "http://127.0.0.1/",
                "http://169.254.169.254/latest/meta-data/",
                "http://localhost:8080/",
                "https://user:pw@example.com/",
                "https://lnk.test/abc123"
        })
        void rejectsUnsafeDestinationsBeforeSaving(String url) {
            assertThatThrownBy(() -> urlService.createShortUrl(new CreateUrlRequest(url, null, null)))
                    .isInstanceOf(InvalidUrlException.class);
            verifyNoInteractions(urlRepository);
        }

        @Test
        void storesAndReturnsTheNormalizedUrl() {
            when(urlRepository.saveAndFlush(any(ShortUrl.class))).thenAnswer(invocation -> invocation.getArgument(0));

            UrlResponse response = urlService.createShortUrl(
                    new CreateUrlRequest("HTTPS://Example.com/a b?q=x|y&t={z}", null, null));

            ArgumentCaptor<ShortUrl> saved = ArgumentCaptor.forClass(ShortUrl.class);
            verify(urlRepository).saveAndFlush(saved.capture());
            assertThat(saved.getValue().getOriginalUrl())
                    .isEqualTo("https://example.com/a%20b?q=x%7Cy&t=%7Bz%7D");
            assertThat(response.originalUrl()).isEqualTo(saved.getValue().getOriginalUrl());
        }

        @Test
        void retriesWithNewCodeOnShortCodeCollision() {
            when(urlRepository.saveAndFlush(any(ShortUrl.class)))
                    .thenThrow(uniqueViolation())
                    .thenAnswer(invocation -> invocation.getArgument(0));

            UrlResponse response = urlService.createShortUrl(new CreateUrlRequest(TARGET, null, null));

            verify(urlRepository, times(2)).saveAndFlush(any(ShortUrl.class));
            assertThat(response.shortUrl()).isEqualTo("https://lnk.test/" + response.shortCode());
        }

        @Test
        void givesUpAfterMaxAttempts() {
            when(urlRepository.saveAndFlush(any(ShortUrl.class))).thenThrow(uniqueViolation());

            assertThatThrownBy(() -> urlService.createShortUrl(new CreateUrlRequest(TARGET, null, null)))
                    .isInstanceOf(IllegalStateException.class);
            verify(urlRepository, times(UrlService.MAX_CODE_ATTEMPTS)).saveAndFlush(any(ShortUrl.class));
        }

        @Test
        void doesNotRetryOtherIntegrityViolations() {
            DataIntegrityViolationException notNullViolation = new DataIntegrityViolationException(
                    "null value", new SQLException("null value in column", "23502"));
            when(urlRepository.saveAndFlush(any(ShortUrl.class))).thenThrow(notNullViolation);

            assertThatThrownBy(() -> urlService.createShortUrl(new CreateUrlRequest(TARGET, null, null)))
                    .isSameAs(notNullViolation);
            verify(urlRepository, times(1)).saveAndFlush(any(ShortUrl.class));
        }
    }

    @Nested
    class CreateWithCustomAlias {

        @Test
        void storesTheLinkUnderTheAlias() {
            when(urlRepository.saveAndFlush(any(ShortUrl.class))).thenAnswer(invocation -> invocation.getArgument(0));

            UrlResponse response = urlService.createShortUrl(new CreateUrlRequest(TARGET, "summer-sale", null));

            ArgumentCaptor<ShortUrl> saved = ArgumentCaptor.forClass(ShortUrl.class);
            verify(urlRepository).saveAndFlush(saved.capture());
            assertThat(saved.getValue().getShortCode()).isEqualTo("summer-sale");
            assertThat(saved.getValue().getManagementTokenHash()).isEqualTo(ManagementTokens.hash(response.managementToken()));
            assertThat(response.shortCode()).isEqualTo("summer-sale");
            assertThat(response.shortUrl()).isEqualTo("https://lnk.test/summer-sale");
        }

        @Test
        void takenAliasIsAConflictAndIsNotRetried() {
            when(urlRepository.saveAndFlush(any(ShortUrl.class))).thenThrow(uniqueViolation());

            assertThatThrownBy(() -> urlService.createShortUrl(new CreateUrlRequest(TARGET, "summer-sale", null)))
                    .isInstanceOf(CustomAliasTakenException.class)
                    .hasMessage("Custom alias is already taken");
            verify(urlRepository, times(1)).saveAndFlush(any(ShortUrl.class));
        }

        @Test
        void otherIntegrityViolationsAreNotReportedAsConflicts() {
            DataIntegrityViolationException notNullViolation = new DataIntegrityViolationException(
                    "null value", new SQLException("null value in column", "23502"));
            when(urlRepository.saveAndFlush(any(ShortUrl.class))).thenThrow(notNullViolation);

            assertThatThrownBy(() -> urlService.createShortUrl(new CreateUrlRequest(TARGET, "summer-sale", null)))
                    .isSameAs(notNullViolation);
        }

        @ParameterizedTest
        @ValueSource(strings = {"ab", "api", "abc123", "has space"})
        void invalidAliasIsRejectedBeforeSaving(String alias) {
            assertThatThrownBy(() -> urlService.createShortUrl(new CreateUrlRequest(TARGET, alias, null)))
                    .isInstanceOfSatisfying(InvalidFieldException.class,
                            exception -> assertThat(exception.getField()).isEqualTo("customAlias"));
            verifyNoInteractions(urlRepository);
        }

        @Test
        void urlIsValidatedBeforeTheAlias() {
            assertThatThrownBy(() -> urlService.createShortUrl(new CreateUrlRequest("ftp://example.com", "api", null)))
                    .isInstanceOf(InvalidUrlException.class);
        }
    }

    @Nested
    class CreateWithExpiry {

        @Test
        void storesAndReturnsTheExpiryAsAnInstant() {
            when(urlRepository.saveAndFlush(any(ShortUrl.class))).thenAnswer(invocation -> invocation.getArgument(0));

            UrlResponse response = urlService.createShortUrl(
                    new CreateUrlRequest(TARGET, null, "2026-01-08T15:30:00+05:30"));

            ArgumentCaptor<ShortUrl> saved = ArgumentCaptor.forClass(ShortUrl.class);
            verify(urlRepository).saveAndFlush(saved.capture());
            assertThat(saved.getValue().getExpiresAt()).isEqualTo(Instant.parse("2026-01-08T10:00:00Z"));
            assertThat(response.expiresAt()).isEqualTo(Instant.parse("2026-01-08T10:00:00Z"));
        }

        @Test
        void worksTogetherWithACustomAlias() {
            when(urlRepository.saveAndFlush(any(ShortUrl.class))).thenAnswer(invocation -> invocation.getArgument(0));

            UrlResponse response = urlService.createShortUrl(
                    new CreateUrlRequest(TARGET, "flash-sale", "2026-01-02T10:00:00Z"));

            assertThat(response.shortCode()).isEqualTo("flash-sale");
            assertThat(response.expiresAt()).isEqualTo(Instant.parse("2026-01-02T10:00:00Z"));
        }

        @Test
        void noExpiryMeansTheLinkNeverExpires() {
            when(urlRepository.saveAndFlush(any(ShortUrl.class))).thenAnswer(invocation -> invocation.getArgument(0));

            UrlResponse response = urlService.createShortUrl(new CreateUrlRequest(TARGET, null, null));

            assertThat(response.expiresAt()).isNull();
        }

        @ParameterizedTest
        @ValueSource(strings = {"2026-01-01T10:00:00Z", "2025-12-31T00:00:00Z", "2026-02-01", "soon"})
        void expiryThatIsNotAFutureMomentIsRejectedBeforeSaving(String expiresAt) {
            assertThatThrownBy(() -> urlService.createShortUrl(new CreateUrlRequest(TARGET, null, expiresAt)))
                    .isInstanceOfSatisfying(InvalidFieldException.class,
                            exception -> assertThat(exception.getField()).isEqualTo("expiresAt"));
            verifyNoInteractions(urlRepository);
        }
    }

    @Nested
    class Resolve {

        @Test
        void visitReturnsTargetCountsTheClickAndRecordsIt() {
            when(urlRepository.findByShortCode("abc123")).thenReturn(Optional.of(link("abc123", null)));
            when(urlRepository.incrementClickCount(42L)).thenReturn(1);

            assertThat(urlService.resolveOriginalUrlAndCountClick("abc123", VISIT)).isEqualTo(TARGET);

            InOrder order = inOrder(urlRepository, clickRecorder);
            order.verify(urlRepository).incrementClickCount(42L);
            order.verify(clickRecorder).record(42L, NOW, VISIT);
        }

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = {
                "Mozilla/5.0 (compatible; Googlebot/2.1; +http://www.google.com/bot.html)",
                "facebookexternalhit/1.1 (+http://www.facebook.com/externalhit_uatext.php)",
                "curl/8.11.0",
        })
        void botIsRedirectedButNeitherCountedNorRecorded(String userAgent) {
            when(urlRepository.findByShortCode("abc123")).thenReturn(Optional.of(link("abc123", null)));

            Visit botVisit = new Visit(userAgent, "https://example.org/", "203.0.113.9");

            assertThat(urlService.resolveOriginalUrlAndCountClick("abc123", botVisit)).isEqualTo(TARGET);
            verify(urlRepository, never()).incrementClickCount(any());
            verifyNoInteractions(clickRecorder);
        }

        @Test
        void botGetsTheSameErrorsAsPeople() {
            Visit botVisit = new Visit("Twitterbot/1.0", null, "203.0.113.9");
            when(urlRepository.findByShortCode("nope00")).thenReturn(Optional.empty());
            when(urlRepository.findByShortCode("old000"))
                    .thenReturn(Optional.of(link("old000", NOW.minus(1, ChronoUnit.MICROS))));

            assertThatThrownBy(() -> urlService.resolveOriginalUrlAndCountClick("nope00", botVisit))
                    .isInstanceOf(ShortUrlNotFoundException.class);
            assertThatThrownBy(() -> urlService.resolveOriginalUrlAndCountClick("old000", botVisit))
                    .isInstanceOf(ShortUrlExpiredException.class);
        }

        @Test
        void linkDeletedDuringTheVisitStillRedirectsButIsNotRecorded() {
            when(urlRepository.findByShortCode("abc123")).thenReturn(Optional.of(link("abc123", null)));
            when(urlRepository.incrementClickCount(42L)).thenReturn(0);

            assertThat(urlService.resolveOriginalUrlAndCountClick("abc123", VISIT)).isEqualTo(TARGET);
            verifyNoInteractions(clickRecorder);
        }

        @Test
        void sideEffectFreeResolveDoesNotCount() {
            when(urlRepository.findByShortCode("abc123")).thenReturn(Optional.of(link("abc123", null)));

            assertThat(urlService.resolveOriginalUrl("abc123")).isEqualTo(TARGET);
            verify(urlRepository, never()).incrementClickCount(any());
            verifyNoInteractions(clickRecorder);
        }

        @Test
        void unknownCodeIsNotFound() {
            when(urlRepository.findByShortCode("nope00")).thenReturn(Optional.empty());

            assertThatThrownBy(() -> urlService.resolveOriginalUrlAndCountClick("nope00", VISIT))
                    .isInstanceOf(ShortUrlNotFoundException.class);
            assertThatThrownBy(() -> urlService.resolveOriginalUrl("nope00"))
                    .isInstanceOf(ShortUrlNotFoundException.class);
            verify(urlRepository, never()).incrementClickCount(any());
            verifyNoInteractions(clickRecorder);
        }

        @Test
        void expiredLinkIsGoneAndNotCounted() {
            when(urlRepository.findByShortCode("old000"))
                    .thenReturn(Optional.of(link("old000", NOW.minus(1, ChronoUnit.MICROS))));

            assertThatThrownBy(() -> urlService.resolveOriginalUrlAndCountClick("old000", VISIT))
                    .isInstanceOf(ShortUrlExpiredException.class);
            assertThatThrownBy(() -> urlService.resolveOriginalUrl("old000"))
                    .isInstanceOf(ShortUrlExpiredException.class);
            verify(urlRepository, never()).incrementClickCount(any());
            verifyNoInteractions(clickRecorder);
        }

        @Test
        void linkExpiringNowOrLaterStillResolves() {
            when(urlRepository.findByShortCode("now000")).thenReturn(Optional.of(link("now000", NOW)));
            when(urlRepository.findByShortCode("fut000"))
                    .thenReturn(Optional.of(link("fut000", NOW.plus(1, ChronoUnit.DAYS))));

            assertThat(urlService.resolveOriginalUrlAndCountClick("now000", VISIT)).isEqualTo(TARGET);
            assertThat(urlService.resolveOriginalUrlAndCountClick("fut000", VISIT)).isEqualTo(TARGET);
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

        private final String token = ManagementTokens.generate();

        @Test
        void deletesLinkWhenTheTokenMatches() {
            ShortUrl link = linkWithToken("abc123", token);
            when(urlRepository.findByShortCode("abc123")).thenReturn(Optional.of(link));

            urlService.deleteShortUrl("abc123", token);

            verify(urlRepository).delete(link);
        }

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = {" ", "\t"})
        void missingTokenIsRequiredBeforeTheLinkIsLookedUp(String missingToken) {
            assertThatThrownBy(() -> urlService.deleteShortUrl("abc123", missingToken))
                    .isInstanceOf(ManagementTokenRequiredException.class);
            verifyNoInteractions(urlRepository);
        }

        @Test
        void wrongTokenIsRejected() {
            when(urlRepository.findByShortCode("abc123")).thenReturn(Optional.of(linkWithToken("abc123", token)));

            assertThatThrownBy(() -> urlService.deleteShortUrl("abc123", ManagementTokens.generate()))
                    .isInstanceOf(ManagementTokenRejectedException.class)
                    .hasMessage("Management token does not match this link");
            verify(urlRepository, never()).delete(any());
        }

        @Test
        void storedHashIsNotAcceptedAsTheToken() {
            when(urlRepository.findByShortCode("abc123")).thenReturn(Optional.of(linkWithToken("abc123", token)));

            assertThatThrownBy(() -> urlService.deleteShortUrl("abc123", ManagementTokens.hash(token)))
                    .isInstanceOf(ManagementTokenRejectedException.class);
            verify(urlRepository, never()).delete(any());
        }

        @Test
        void linkWithoutATokenCannotBeDeleted() {
            when(urlRepository.findByShortCode("old123")).thenReturn(Optional.of(link("old123", null)));

            assertThatThrownBy(() -> urlService.deleteShortUrl("old123", token))
                    .isInstanceOf(ManagementTokenRejectedException.class)
                    .hasMessageContaining("without a management token");
            verify(urlRepository, never()).delete(any());
        }

        @Test
        void unknownCodeIsNotFound() {
            when(urlRepository.findByShortCode("nope00")).thenReturn(Optional.empty());

            assertThatThrownBy(() -> urlService.deleteShortUrl("nope00", token))
                    .isInstanceOf(ShortUrlNotFoundException.class);
            verify(urlRepository, never()).delete(any());
        }
    }

    @Nested
    class Stats {

        private final String token = ManagementTokens.generate();

        private final ClickStatsResponse stats = new ClickStatsResponse("abc123", 9L, 30,
                LocalDate.parse("2025-12-03"), LocalDate.parse("2026-01-01"), List.of(), List.of(), List.of(),
                List.of(), List.of());

        @Test
        void ownerGetsTheStatisticsForTheDefault30Days() {
            ShortUrl link = linkWithToken("abc123", token);
            when(urlRepository.findByShortCode("abc123")).thenReturn(Optional.of(link));
            when(clickStatistics.forLink(link, 30)).thenReturn(stats);

            assertThat(urlService.getClickStats("abc123", token, null)).isSameAs(stats);
        }

        @Test
        void requestedPeriodIsPassedOn() {
            ShortUrl link = linkWithToken("abc123", token);
            when(urlRepository.findByShortCode("abc123")).thenReturn(Optional.of(link));
            when(clickStatistics.forLink(link, 365)).thenReturn(stats);

            assertThat(urlService.getClickStats("abc123", token, "365")).isSameAs(stats);
        }

        @Test
        void expiredLinkStillHasStatistics() {
            ShortUrl link = linkWithToken("old000", token);
            link.setExpiresAt(NOW.minus(1, ChronoUnit.DAYS));
            when(urlRepository.findByShortCode("old000")).thenReturn(Optional.of(link));
            when(clickStatistics.forLink(link, 30)).thenReturn(stats);

            assertThat(urlService.getClickStats("old000", token, null)).isSameAs(stats);
        }

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = {" "})
        void missingTokenIsRequiredFirst(String missingToken) {
            assertThatThrownBy(() -> urlService.getClickStats("abc123", missingToken, "not a number"))
                    .isInstanceOf(ManagementTokenRequiredException.class);
            verifyNoInteractions(urlRepository, clickStatistics);
        }

        @ParameterizedTest
        @ValueSource(strings = {"0", "366", "-1", "abc", "1.5", "", " ", "1000000000000"})
        void invalidPeriodIsRejectedBeforeTheLinkIsLookedUp(String days) {
            assertThatThrownBy(() -> urlService.getClickStats("abc123", token, days))
                    .isInstanceOfSatisfying(InvalidFieldException.class, exception -> {
                        assertThat(exception.getField()).isEqualTo("days");
                        assertThat(exception.getMessage()).isEqualTo("days must be a whole number from 1 to 365");
                    });
            verifyNoInteractions(urlRepository, clickStatistics);
        }

        @Test
        void wrongTokenIsRejected() {
            when(urlRepository.findByShortCode("abc123")).thenReturn(Optional.of(linkWithToken("abc123", token)));

            assertThatThrownBy(() -> urlService.getClickStats("abc123", ManagementTokens.generate(), null))
                    .isInstanceOf(ManagementTokenRejectedException.class)
                    .hasMessage("Management token does not match this link");
            verifyNoInteractions(clickStatistics);
        }

        @Test
        void linkWithoutATokenHasNoAccessibleStatistics() {
            when(urlRepository.findByShortCode("old123")).thenReturn(Optional.of(link("old123", null)));

            assertThatThrownBy(() -> urlService.getClickStats("old123", token, null))
                    .isInstanceOf(ManagementTokenRejectedException.class)
                    .hasMessage("This link was created without a management token and cannot be managed through the API");
            verifyNoInteractions(clickStatistics);
        }

        @Test
        void unknownCodeIsNotFound() {
            when(urlRepository.findByShortCode("nope00")).thenReturn(Optional.empty());

            assertThatThrownBy(() -> urlService.getClickStats("nope00", token, null))
                    .isInstanceOf(ShortUrlNotFoundException.class);
            verifyNoInteractions(clickStatistics);
        }
    }

    @Nested
    class QrCode {

        @Test
        void encodesThePublicShortUrlAt256PixelsByDefault() throws Exception {
            when(urlRepository.findByShortCode("abc123")).thenReturn(Optional.of(link("abc123", null)));

            byte[] png = urlService.getQrCode("abc123", null);

            assertThat(QrImages.read(png).getWidth()).isEqualTo(256);
            assertThat(QrImages.decode(png)).isEqualTo("https://lnk.test/abc123");
        }

        @Test
        void requestedSizeIsUsed() throws Exception {
            when(urlRepository.findByShortCode("abc123")).thenReturn(Optional.of(link("abc123", null)));

            assertThat(QrImages.read(urlService.getQrCode("abc123", "512")).getWidth()).isEqualTo(512);
        }

        @Test
        void needsNoTokenEvenForALinkThatHasOne() throws Exception {
            when(urlRepository.findByShortCode("abc123"))
                    .thenReturn(Optional.of(linkWithToken("abc123", ManagementTokens.generate())));

            assertThat(QrImages.decode(urlService.getQrCode("abc123", null))).isEqualTo("https://lnk.test/abc123");
        }

        @Test
        void unknownLinkIsNotFound() {
            assertThatThrownBy(() -> urlService.getQrCode("nope00", null))
                    .isInstanceOf(ShortUrlNotFoundException.class);
        }

        @Test
        void expiredLinkIsGoneLikeItsRedirect() {
            when(urlRepository.findByShortCode("old000"))
                    .thenReturn(Optional.of(link("old000", NOW.minus(1, ChronoUnit.SECONDS))));

            assertThatThrownBy(() -> urlService.getQrCode("old000", null))
                    .isInstanceOf(ShortUrlExpiredException.class);
        }

        @ParameterizedTest
        @ValueSource(strings = {"63", "1025", "abc", ""})
        void invalidSizeIsRejectedBeforeTheLinkIsLookedUp(String size) {
            assertThatThrownBy(() -> urlService.getQrCode("abc123", size))
                    .isInstanceOfSatisfying(InvalidFieldException.class,
                            exception -> assertThat(exception.getField()).isEqualTo("size"));
            verifyNoInteractions(urlRepository);
        }

        @Test
        void neverCountsAClick() {
            when(urlRepository.findByShortCode("abc123")).thenReturn(Optional.of(link("abc123", null)));

            urlService.getQrCode("abc123", null);

            verify(urlRepository, never()).incrementClickCount(any());
            verifyNoInteractions(clickRecorder);
        }
    }

    private static ShortUrl linkWithToken(String code, String token) {
        ShortUrl link = link(code, null);
        link.setManagementTokenHash(ManagementTokens.hash(token));
        return link;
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
