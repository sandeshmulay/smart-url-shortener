package com.linksnap.linksnap.ratelimit;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.linksnap.linksnap.MutableClock;
import com.linksnap.linksnap.controller.UrlController;
import com.linksnap.linksnap.dto.UrlDetailsResponse;
import com.linksnap.linksnap.dto.UrlResponse;
import com.linksnap.linksnap.service.UrlService;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/**
 * The limit as clients see it: 2 links per minute per address (one more every 30 s).
 * Each test uses its own client address, since the limiter lives as long as the context.
 */
@WebMvcTest(UrlController.class)
@Import(LinkCreationRateLimitWebTest.TestClock.class)
@TestPropertySource(properties = {
        "app.rate-limit.create-links.capacity=2",
        "app.rate-limit.create-links.refill-period=1m"
})
class LinkCreationRateLimitWebTest {

    private static final String VALID_BODY = "{\"originalUrl\":\"https://example.com\"}";

    @TestConfiguration(proxyBeanMethods = false)
    static class TestClock {
        @Bean
        MutableClock clock() {
            return new MutableClock(Instant.parse("2026-01-01T10:00:00Z"));
        }
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private MutableClock clock;

    @MockitoBean
    private UrlService urlService;

    @BeforeEach
    void serviceCreatesLinks() {
        when(urlService.createShortUrl(any())).thenReturn(new UrlResponse(
                "https://example.com", "https://lnk.test/aB3xY9", "aB3xY9", Instant.parse("2026-01-01T10:00:00Z"),
                null, "token"));
    }

    @Test
    void creatingTooManyLinksReturns429WithRetryAfter() throws Exception {
        create("198.51.100.1").andExpect(status().isCreated());
        create("198.51.100.1").andExpect(status().isCreated());

        create("198.51.100.1")
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "30"))
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(429))
                .andExpect(jsonPath("$.title").value("Too Many Requests"))
                .andExpect(jsonPath("$.detail").value("Too many links created from your address. Try again in 30 seconds."))
                .andExpect(jsonPath("$.instance").value("/api/urls"));

        verify(urlService, times(2)).createShortUrl(any());
    }

    @Test
    void eachAddressHasItsOwnLimit() throws Exception {
        create("198.51.100.2").andExpect(status().isCreated());
        create("198.51.100.2").andExpect(status().isCreated());
        create("198.51.100.2").andExpect(status().isTooManyRequests());

        create("198.51.100.3").andExpect(status().isCreated());
    }

    @Test
    void ipv6AddressesInTheSameSlash64ShareALimit() throws Exception {
        create("2001:db8:1:2::1").andExpect(status().isCreated());
        create("2001:db8:1:2::2").andExpect(status().isCreated());
        create("2001:db8:1:2::3").andExpect(status().isTooManyRequests());

        create("2001:db8:1:3::1").andExpect(status().isCreated());
    }

    @Test
    void allowanceRefillsOverTime() throws Exception {
        create("198.51.100.4").andExpect(status().isCreated());
        create("198.51.100.4").andExpect(status().isCreated());
        create("198.51.100.4").andExpect(status().isTooManyRequests());

        clock.advance(Duration.ofSeconds(30));

        create("198.51.100.4").andExpect(status().isCreated());
        create("198.51.100.4").andExpect(status().isTooManyRequests());
    }

    @Test
    void rejectedAttemptsCountTowardsTheLimit() throws Exception {
        create("198.51.100.5", "{\"originalUrl\":").andExpect(status().isBadRequest());
        create("198.51.100.5", "{}").andExpect(status().isBadRequest());

        create("198.51.100.5").andExpect(status().isTooManyRequests());
        verify(urlService, never()).createShortUrl(any());
    }

    @Test
    void onlyLinkCreationIsLimited() throws Exception {
        when(urlService.resolveOriginalUrlAndCountClick(eq("aB3xY9"), any())).thenReturn("https://example.com");
        when(urlService.getUrlDetails("aB3xY9")).thenReturn(new UrlDetailsResponse(
                1L, "https://example.com", "aB3xY9", "https://lnk.test/aB3xY9", Instant.now(), null, 0L));
        create("198.51.100.6").andExpect(status().isCreated());
        create("198.51.100.6").andExpect(status().isCreated());
        create("198.51.100.6").andExpect(status().isTooManyRequests());

        mockMvc.perform(get("/aB3xY9").with(from("198.51.100.6"))).andExpect(status().isFound());
        mockMvc.perform(get("/api/urls/aB3xY9").with(from("198.51.100.6"))).andExpect(status().isOk());
        mockMvc.perform(delete("/api/urls/aB3xY9").header("X-Management-Token", "token").with(from("198.51.100.6")))
                .andExpect(status().isNoContent());
    }

    private ResultActions create(String clientAddress) throws Exception {
        return create(clientAddress, VALID_BODY);
    }

    private ResultActions create(String clientAddress, String body) throws Exception {
        return mockMvc.perform(post("/api/urls")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .with(from(clientAddress)));
    }

    private static org.springframework.test.web.servlet.request.RequestPostProcessor from(String address) {
        return request -> {
            request.setRemoteAddr(address);
            return request;
        };
    }
}
