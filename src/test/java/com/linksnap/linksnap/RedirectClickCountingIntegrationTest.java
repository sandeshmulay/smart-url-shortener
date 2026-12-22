package com.linksnap.linksnap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.linksnap.linksnap.entity.ShortUrl;
import com.linksnap.linksnap.repository.UrlRepository;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;

@IntegrationTest
class RedirectClickCountingIntegrationTest {

    private final HttpClient httpClient = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    @LocalServerPort
    private int port;

    @Autowired
    private UrlRepository urlRepository;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void concurrentRedirectsAreAllCounted() throws Exception {
        String code = saveLink("conc01");
        int requests = 50;

        List<Callable<Integer>> calls = new ArrayList<>();
        for (int i = 0; i < requests; i++) {
            calls.add(() -> send("GET", code).statusCode());
        }
        ExecutorService pool = Executors.newFixedThreadPool(16);
        try {
            for (Future<Integer> status : pool.invokeAll(calls)) {
                assertThat(status.get()).isEqualTo(302);
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(clickCount(code)).isEqualTo(requests);
        // every click also reaches the statistics, written in the background
        Long linkId = urlRepository.findByShortCode(code).orElseThrow().getId();
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> assertThat(jdbc.queryForObject(
                "select count(*) from click_events where short_url_id = ?", Long.class, linkId)).isEqualTo(requests));
    }

    @Test
    void headRedirectsWithoutCountingAClick() throws Exception {
        String code = saveLink("head01");

        HttpResponse<Void> head = send("HEAD", code);
        HttpResponse<Void> get = send("GET", code);

        assertThat(head.statusCode()).isEqualTo(302);
        assertThat(head.headers().firstValue("Location")).hasValue("https://example.com/target");
        assertThat(get.statusCode()).isEqualTo(302);
        assertThat(clickCount(code)).isEqualTo(1);
    }

    private String saveLink(String code) {
        urlRepository.save(new ShortUrl("https://example.com/target", code, Instant.now()));
        return code;
    }

    private long clickCount(String code) {
        return urlRepository.findByShortCode(code).orElseThrow().getClickCount();
    }

    private HttpResponse<Void> send(String method, String code) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/" + code))
                .header("User-Agent", Browsers.CHROME_ON_WINDOWS)
                .method(method, HttpRequest.BodyPublishers.noBody())
                .build();
        return httpClient.send(request, HttpResponse.BodyHandlers.discarding());
    }
}
