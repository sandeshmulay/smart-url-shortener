package com.linksnap.linksnap.ratelimit;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.linksnap.linksnap.config.ClockConfig;
import com.linksnap.linksnap.controller.UrlController;
import com.linksnap.linksnap.dto.UrlResponse;
import com.linksnap.linksnap.service.UrlService;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(UrlController.class)
@Import(ClockConfig.class)
@TestPropertySource(properties = {
        "app.rate-limit.create-links.enabled=false",
        "app.rate-limit.create-links.capacity=1"
})
class LinkCreationRateLimitDisabledWebTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private UrlService urlService;

    @Test
    void noLimitWhenDisabled() throws Exception {
        when(urlService.createShortUrl(any())).thenReturn(new UrlResponse(
                "https://example.com", "https://lnk.test/aB3xY9", "aB3xY9", Instant.now(), null, "token"));

        for (int i = 0; i < 5; i++) {
            mockMvc.perform(post("/api/urls").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"originalUrl\":\"https://example.com\"}"))
                    .andExpect(status().isCreated());
        }
    }
}
