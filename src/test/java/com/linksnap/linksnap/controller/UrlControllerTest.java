package com.linksnap.linksnap.controller;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.linksnap.linksnap.dto.UrlDetailsResponse;
import com.linksnap.linksnap.exception.InvalidUrlException;
import com.linksnap.linksnap.exception.ShortUrlExpiredException;
import com.linksnap.linksnap.exception.ShortUrlNotFoundException;
import com.linksnap.linksnap.service.UrlService;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(UrlController.class)
class UrlControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private UrlService urlService;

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
        when(urlService.resolveOriginalUrlAndCountClick("nope00")).thenThrow(new ShortUrlNotFoundException());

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
        when(urlService.resolveOriginalUrlAndCountClick("old000")).thenThrow(new ShortUrlExpiredException());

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
    void schemeValidationFailureListsTheField() throws Exception {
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
    void missingUrlListsTheField() throws Exception {
        mockMvc.perform(postJson("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors", hasSize(1)))
                .andExpect(jsonPath("$.errors[0].field").value("originalUrl"))
                .andExpect(jsonPath("$.errors[0].message").value("Original URL is required"));
    }

    @Test
    void tooLongUrlListsTheField() throws Exception {
        String longUrl = "https://example.com/" + "a".repeat(2048);

        mockMvc.perform(postJson("{\"originalUrl\":\"" + longUrl + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].message").value("URL must not exceed 2048 characters"));
    }

    @Test
    void urlRejectedByServiceListsTheField() throws Exception {
        when(urlService.createShortUrl(any())).thenThrow(new InvalidUrlException());

        mockMvc.perform(postJson("{\"originalUrl\":\"https://exa mple.com\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("Request validation failed"))
                .andExpect(jsonPath("$.errors[0].field").value("originalUrl"))
                .andExpect(jsonPath("$.errors[0].message").value("Invalid URL. Provide a valid HTTP or HTTPS URL."));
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
