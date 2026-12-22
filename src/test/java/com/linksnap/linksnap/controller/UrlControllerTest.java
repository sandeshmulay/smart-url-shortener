package com.linksnap.linksnap.controller;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.linksnap.linksnap.analytics.Visit;
import com.linksnap.linksnap.config.ClockConfig;
import com.linksnap.linksnap.dto.ClickStatsResponse;
import com.linksnap.linksnap.dto.ClickStatsResponse.DailyClicks;
import com.linksnap.linksnap.dto.ClickStatsResponse.ValueCount;
import com.linksnap.linksnap.dto.CreateUrlRequest;
import com.linksnap.linksnap.dto.UrlDetailsResponse;
import com.linksnap.linksnap.dto.UrlResponse;
import com.linksnap.linksnap.exception.CustomAliasTakenException;
import com.linksnap.linksnap.exception.InvalidFieldException;
import com.linksnap.linksnap.exception.InvalidUrlException;
import com.linksnap.linksnap.exception.ManagementTokenRejectedException;
import com.linksnap.linksnap.exception.ManagementTokenRequiredException;
import com.linksnap.linksnap.exception.ShortUrlExpiredException;
import com.linksnap.linksnap.exception.ShortUrlNotFoundException;
import com.linksnap.linksnap.service.ExpiryTimes;
import com.linksnap.linksnap.service.ShortCodes;
import com.linksnap.linksnap.service.UrlNormalizer;
import com.linksnap.linksnap.service.UrlService;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(UrlController.class)
@Import(ClockConfig.class) // needed by the rate-limit interceptor that WebConfig registers
class UrlControllerTest {

    @Autowired
    private MockMvc mockMvc;

    private static final String TOKEN = "q9V1nX0yLk3hJt8RwZ2mB5cE7pA4sD6fG1uI0oP2rTw";

    @MockitoBean
    private UrlService urlService;

    // --- success paths ---

    @Test
    void createReturns201WithShortLinkAndUncacheableManagementToken() throws Exception {
        when(urlService.createShortUrl(new CreateUrlRequest("https://example.com/path", null, null))).thenReturn(new UrlResponse(
                "https://example.com/path", "https://lnk.test/aB3xY9", "aB3xY9", Instant.parse("2026-01-01T10:00:00Z"),
                null, TOKEN));

        mockMvc.perform(postJson("{\"originalUrl\":\"https://example.com/path\"}"))
                .andExpect(status().isCreated())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.originalUrl").value("https://example.com/path"))
                .andExpect(jsonPath("$.shortUrl").value("https://lnk.test/aB3xY9"))
                .andExpect(jsonPath("$.shortCode").value("aB3xY9"))
                .andExpect(jsonPath("$.createdAt").value("2026-01-01T10:00:00Z"))
                .andExpect(jsonPath("$", hasKey("expiresAt")))
                .andExpect(jsonPath("$.expiresAt").value(nullValue()))
                .andExpect(jsonPath("$.managementToken").value(TOKEN));
    }

    @Test
    void createPassesAliasAndExpiryToTheServiceAndReturnsTheExpiry() throws Exception {
        when(urlService.createShortUrl(new CreateUrlRequest(
                "https://example.com", "summer-sale", "2026-12-31T23:59:59+05:30"))).thenReturn(new UrlResponse(
                "https://example.com", "https://lnk.test/summer-sale", "summer-sale",
                Instant.parse("2026-01-01T10:00:00Z"), Instant.parse("2026-12-31T18:29:59Z"), TOKEN));

        mockMvc.perform(postJson("{\"originalUrl\":\"https://example.com\",\"customAlias\":\"summer-sale\","
                        + "\"expiresAt\":\"2026-12-31T23:59:59+05:30\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.shortCode").value("summer-sale"))
                .andExpect(jsonPath("$.expiresAt").value("2026-12-31T18:29:59Z"));
    }

    @Test
    void invalidExpiryListsTheExpiryField() throws Exception {
        when(urlService.createShortUrl(any()))
                .thenThrow(new InvalidFieldException("expiresAt", ExpiryTimes.NOT_IN_FUTURE));

        mockMvc.perform(postJson("{\"originalUrl\":\"https://example.com\",\"expiresAt\":\"2020-01-01T00:00:00Z\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("expiresAt"))
                .andExpect(jsonPath("$.errors[0].message").value("expiresAt must be in the future"));
    }

    @Test
    void getRedirectsWith302AndCountsTheClick() throws Exception {
        when(urlService.resolveOriginalUrlAndCountClick(eq("aB3xY9"), any())).thenReturn("https://example.com/path?q=1");

        mockMvc.perform(get("/aB3xY9"))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", "https://example.com/path?q=1"));

        verify(urlService, never()).resolveOriginalUrl(any());
    }

    @Test
    void redirectPassesTheVisitorsHeadersAndAddressToTheService() throws Exception {
        when(urlService.resolveOriginalUrlAndCountClick(eq("aB3xY9"), any())).thenReturn("https://example.com");

        mockMvc.perform(get("/aB3xY9")
                        .header("User-Agent", "Mozilla/5.0 (X11; Linux x86_64) Firefox/133.0")
                        .header("Referer", "https://news.example.org/story?id=7")
                        .with(request -> {
                            request.setRemoteAddr("203.0.113.9");
                            return request;
                        }))
                .andExpect(status().isFound());

        verify(urlService).resolveOriginalUrlAndCountClick("aB3xY9", new Visit(
                "Mozilla/5.0 (X11; Linux x86_64) Firefox/133.0", "https://news.example.org/story?id=7", "203.0.113.9"));
    }

    @Test
    void redirectWithoutHeadersPassesAnEmptyVisit() throws Exception {
        when(urlService.resolveOriginalUrlAndCountClick(eq("aB3xY9"), any())).thenReturn("https://example.com");

        mockMvc.perform(get("/aB3xY9")).andExpect(status().isFound());

        verify(urlService).resolveOriginalUrlAndCountClick("aB3xY9", new Visit(null, null, "127.0.0.1"));
    }

    @Test
    void headRedirectsWith302WithoutCounting() throws Exception {
        when(urlService.resolveOriginalUrl("aB3xY9")).thenReturn("https://example.com/path");

        mockMvc.perform(head("/aB3xY9"))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", "https://example.com/path"));

        verify(urlService, never()).resolveOriginalUrlAndCountClick(any(), any());
    }

    @Test
    void detailsReturn200WithAllFields() throws Exception {
        when(urlService.getUrlDetails("aB3xY9")).thenReturn(new UrlDetailsResponse(
                7L, "https://example.com", "aB3xY9", "https://lnk.test/aB3xY9",
                Instant.parse("2026-01-01T10:00:00Z"), null, 3L));

        mockMvc.perform(get("/api/urls/aB3xY9"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(7))
                .andExpect(jsonPath("$.originalUrl").value("https://example.com"))
                .andExpect(jsonPath("$.shortCode").value("aB3xY9"))
                .andExpect(jsonPath("$.shortUrl").value("https://lnk.test/aB3xY9"))
                .andExpect(jsonPath("$", hasKey("expiresAt")))
                .andExpect(jsonPath("$.expiresAt").value(nullValue()))
                .andExpect(jsonPath("$.clickCount").value(3));
    }

    @Test
    void statsReturn200WithAllFieldsAndAreNeverCached() throws Exception {
        when(urlService.getClickStats("aB3xY9", TOKEN, "7")).thenReturn(new ClickStatsResponse(
                "aB3xY9", 42L, 7, LocalDate.parse("2026-12-16"), LocalDate.parse("2026-12-22"),
                List.of(new DailyClicks(LocalDate.parse("2026-12-16"), 0L), new DailyClicks(LocalDate.parse("2026-12-22"), 5L)),
                List.of(new ValueCount("www.google.com", 3L), new ValueCount(null, 2L)),
                List.of(new ValueCount("Chrome", 4L), new ValueCount("Safari", 1L)),
                List.of(new ValueCount("Desktop", 5L)),
                List.of(new ValueCount("GB", 4L), new ValueCount(null, 1L))));

        mockMvc.perform(get("/api/urls/aB3xY9/stats").param("days", "7").header("X-Management-Token", TOKEN))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.shortCode").value("aB3xY9"))
                .andExpect(jsonPath("$.totalClicks").value(42))
                .andExpect(jsonPath("$.days").value(7))
                .andExpect(jsonPath("$.from").value("2026-12-16"))
                .andExpect(jsonPath("$.to").value("2026-12-22"))
                .andExpect(jsonPath("$.clicksPerDay[0].date").value("2026-12-16"))
                .andExpect(jsonPath("$.clicksPerDay[0].clicks").value(0))
                .andExpect(jsonPath("$.clicksPerDay[1].clicks").value(5))
                .andExpect(jsonPath("$.topReferrers[0].value").value("www.google.com"))
                .andExpect(jsonPath("$.topReferrers[0].clicks").value(3))
                .andExpect(jsonPath("$.topReferrers[1]", hasKey("value")))
                .andExpect(jsonPath("$.topReferrers[1].value").value(nullValue()))
                .andExpect(jsonPath("$.browsers[0].value").value("Chrome"))
                .andExpect(jsonPath("$.devices[0].value").value("Desktop"))
                .andExpect(jsonPath("$.countries[0].value").value("GB"))
                .andExpect(jsonPath("$.countries[1].value").value(nullValue()));
    }

    @Test
    void statsWithoutDaysLetTheServiceApplyTheDefault() throws Exception {
        when(urlService.getClickStats("aB3xY9", TOKEN, null)).thenReturn(new ClickStatsResponse(
                "aB3xY9", 0L, 30, LocalDate.parse("2026-11-23"), LocalDate.parse("2026-12-22"),
                List.of(), List.of(), List.of(), List.of(), List.of()));

        mockMvc.perform(get("/api/urls/aB3xY9/stats").header("X-Management-Token", TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.days").value(30));
    }

    @Test
    void statsWithoutTokenReturn401Problem() throws Exception {
        when(urlService.getClickStats("aB3xY9", null, null)).thenThrow(new ManagementTokenRequiredException());

        mockMvc.perform(get("/api/urls/aB3xY9/stats"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.instance").value("/api/urls/aB3xY9/stats"));
    }

    @Test
    void statsWithWrongTokenReturn403Problem() throws Exception {
        when(urlService.getClickStats("aB3xY9", "wrong", null)).thenThrow(ManagementTokenRejectedException.wrongToken());

        mockMvc.perform(get("/api/urls/aB3xY9/stats").header("X-Management-Token", "wrong"))
                .andExpect(status().isForbidden())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    void statsWithInvalidDaysListTheDaysField() throws Exception {
        when(urlService.getClickStats("aB3xY9", TOKEN, "400"))
                .thenThrow(new InvalidFieldException("days", "days must be a whole number from 1 to 365"));

        mockMvc.perform(get("/api/urls/aB3xY9/stats").param("days", "400").header("X-Management-Token", TOKEN))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errors[0].field").value("days"))
                .andExpect(jsonPath("$.errors[0].message").value("days must be a whole number from 1 to 365"));
    }

    @Test
    void qrCodeIsAPngCacheableForAnHour() throws Exception {
        byte[] png = {(byte) 0x89, 'P', 'N', 'G', 1, 2, 3};
        when(urlService.getQrCode("aB3xY9", "512")).thenReturn(png);

        mockMvc.perform(get("/api/urls/aB3xY9/qr").param("size", "512"))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.IMAGE_PNG))
                .andExpect(header().string("Cache-Control", "max-age=3600, public"))
                .andExpect(content().bytes(png));
    }

    @Test
    void qrCodeWithoutSizeLetsTheServiceApplyTheDefault() throws Exception {
        when(urlService.getQrCode("aB3xY9", null)).thenReturn(new byte[] {1});

        mockMvc.perform(get("/api/urls/aB3xY9/qr"))
                .andExpect(status().isOk());

        verify(urlService).getQrCode("aB3xY9", null);
    }

    @Test
    void qrCodeErrorsAreProblemDetailsEvenWhenOnlyImagesAreAccepted() throws Exception {
        when(urlService.getQrCode("aB3xY9", "9999"))
                .thenThrow(new InvalidFieldException("size", "size must be a whole number of pixels from 64 to 1024"));

        mockMvc.perform(get("/api/urls/aB3xY9/qr").param("size", "9999").accept(MediaType.IMAGE_PNG))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().doesNotExist("Cache-Control"))
                .andExpect(jsonPath("$.errors[0].field").value("size"))
                .andExpect(jsonPath("$.errors[0].message").value("size must be a whole number of pixels from 64 to 1024"));
    }

    @Test
    void qrCodeForUnknownLinkIs404Problem() throws Exception {
        when(urlService.getQrCode("nope00", null)).thenThrow(new ShortUrlNotFoundException());

        mockMvc.perform(get("/api/urls/nope00/qr").accept(MediaType.IMAGE_PNG, MediaType.ALL))
                .andExpect(status().isNotFound())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    void qrCodeForExpiredLinkIs410Problem() throws Exception {
        when(urlService.getQrCode("old000", null)).thenThrow(new ShortUrlExpiredException());

        mockMvc.perform(get("/api/urls/old000/qr"))
                .andExpect(status().isGone())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    void deleteWithTokenReturns204() throws Exception {
        mockMvc.perform(delete("/api/urls/aB3xY9").header("X-Management-Token", TOKEN))
                .andExpect(status().isNoContent());

        verify(urlService).deleteShortUrl("aB3xY9", TOKEN);
    }

    @Test
    void deleteWithoutTokenReturns401Problem() throws Exception {
        doThrow(new ManagementTokenRequiredException()).when(urlService).deleteShortUrl("aB3xY9", null);

        mockMvc.perform(delete("/api/urls/aB3xY9"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.detail").value(
                        "Management token required: send it in the X-Management-Token header"))
                .andExpect(jsonPath("$.instance").value("/api/urls/aB3xY9"));
    }

    @Test
    void deleteWithWrongTokenReturns403Problem() throws Exception {
        doThrow(ManagementTokenRejectedException.wrongToken()).when(urlService).deleteShortUrl("aB3xY9", "wrong");

        mockMvc.perform(delete("/api/urls/aB3xY9").header("X-Management-Token", "wrong"))
                .andExpect(status().isForbidden())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.detail").value("Management token does not match this link"));
    }

    @Test
    void deleteOfUnknownCodeReturns404Problem() throws Exception {
        doThrow(new ShortUrlNotFoundException()).when(urlService).deleteShortUrl("nope00", TOKEN);

        mockMvc.perform(delete("/api/urls/nope00").header("X-Management-Token", TOKEN))
                .andExpect(status().isNotFound())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON));
    }

    // --- response format ---

    @Test
    void timestampsAreIso8601Utc() throws Exception {
        when(urlService.getUrlDetails("aB3xY9")).thenReturn(new UrlDetailsResponse(
                1L, "https://example.com", "aB3xY9", "https://lnk.test/aB3xY9",
                Instant.parse("2026-01-01T10:00:00Z"), Instant.parse("2026-02-01T00:00:00.123456Z"), 3L));

        mockMvc.perform(get("/api/urls/aB3xY9"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.createdAt").value("2026-01-01T10:00:00Z"))
                .andExpect(jsonPath("$.expiresAt").value("2026-02-01T00:00:00.123456Z"));
    }

    // --- error responses (RFC 9457 problem details) ---

    @Test
    void unknownCodeReturns404Problem() throws Exception {
        when(urlService.resolveOriginalUrlAndCountClick(eq("nope00"), any())).thenThrow(new ShortUrlNotFoundException());

        mockMvc.perform(get("/nope00"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.title").value("Not Found"))
                .andExpect(jsonPath("$.detail").value("Short URL not found"))
                .andExpect(jsonPath("$.instance").value("/nope00"));
    }

    @Test
    void unknownCodeOnHeadReturns404() throws Exception {
        when(urlService.resolveOriginalUrl("nope00")).thenThrow(new ShortUrlNotFoundException());

        mockMvc.perform(head("/nope00"))
                .andExpect(status().isNotFound());
    }

    @Test
    void expiredCodeReturns410Problem() throws Exception {
        when(urlService.resolveOriginalUrlAndCountClick(eq("old000"), any())).thenThrow(new ShortUrlExpiredException());

        mockMvc.perform(get("/old000"))
                .andExpect(status().isGone())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(410))
                .andExpect(jsonPath("$.detail").value("Short URL has expired"));
    }

    @Test
    void unknownCodeOnDetailsReturns404Problem() throws Exception {
        when(urlService.getUrlDetails("nope00")).thenThrow(new ShortUrlNotFoundException());

        mockMvc.perform(get("/api/urls/nope00"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Short URL not found"));
    }

    @Test
    void missingUrlListsTheFieldWithoutCallingTheService() throws Exception {
        mockMvc.perform(postJson("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Request validation failed"))
                .andExpect(jsonPath("$.instance").value("/api/urls"))
                .andExpect(jsonPath("$.errors", hasSize(1)))
                .andExpect(jsonPath("$.errors[0].field").value("originalUrl"))
                .andExpect(jsonPath("$.errors[0].message").value("Original URL is required"));

        verify(urlService, never()).createShortUrl(any());
    }

    @Test
    void urlRejectedByServiceListsTheFieldAndReason() throws Exception {
        when(urlService.createShortUrl(any())).thenThrow(new InvalidUrlException(UrlNormalizer.SCHEME));

        mockMvc.perform(postJson("{\"originalUrl\":\"ftp://example.com\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Request validation failed"))
                .andExpect(jsonPath("$.instance").value("/api/urls"))
                .andExpect(jsonPath("$.errors", hasSize(1)))
                .andExpect(jsonPath("$.errors[0].field").value("originalUrl"))
                .andExpect(jsonPath("$.errors[0].message").value("URL must start with http:// or https://"));
    }

    @Test
    void invalidAliasListsTheAliasField() throws Exception {
        when(urlService.createShortUrl(any()))
                .thenThrow(new InvalidFieldException("customAlias", ShortCodes.ALIAS_RESERVED));

        mockMvc.perform(postJson("{\"originalUrl\":\"https://example.com\",\"customAlias\":\"api\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Request validation failed"))
                .andExpect(jsonPath("$.errors", hasSize(1)))
                .andExpect(jsonPath("$.errors[0].field").value("customAlias"))
                .andExpect(jsonPath("$.errors[0].message").value("This custom alias is reserved"));
    }

    @Test
    void takenAliasReturns409Problem() throws Exception {
        when(urlService.createShortUrl(new CreateUrlRequest("https://example.com", "summer-sale", null)))
                .thenThrow(new CustomAliasTakenException());

        mockMvc.perform(postJson("{\"originalUrl\":\"https://example.com\",\"customAlias\":\"summer-sale\"}"))
                .andExpect(status().isConflict())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.title").value("Conflict"))
                .andExpect(jsonPath("$.detail").value("Custom alias is already taken"))
                .andExpect(jsonPath("$.instance").value("/api/urls"));
    }

    @Test
    void malformedJsonReturns400Problem() throws Exception {
        mockMvc.perform(postJson("{\"originalUrl\":"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.instance").value("/api/urls"));
    }

    @Test
    void nonJsonBodyReturns415Problem() throws Exception {
        mockMvc.perform(post("/api/urls").contentType(MediaType.TEXT_PLAIN).content("https://example.com"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    void unexpectedErrorReturnsGeneric500WithoutInternals() throws Exception {
        when(urlService.getUrlDetails("boom00")).thenThrow(new IllegalStateException("connection pool exhausted"));

        mockMvc.perform(get("/api/urls/boom00"))
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("An unexpected error occurred"))
                .andExpect(content().string(not(containsString("connection pool"))));
    }

    private static org.springframework.test.web.servlet.RequestBuilder postJson(String body) {
        return post("/api/urls").contentType(MediaType.APPLICATION_JSON).content(body);
    }
}
