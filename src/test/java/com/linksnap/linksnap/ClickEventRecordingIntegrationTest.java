package com.linksnap.linksnap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.awaitility.Awaitility.await;

import com.jayway.jsonpath.JsonPath;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Clicks are written to {@code click_events} asynchronously, so these tests wait for rows
 * to appear (or check that none appear) instead of reading them right after the redirect.
 */
@IntegrationTest
class ClickEventRecordingIntegrationTest {

    private static final Duration ASYNC_TIMEOUT = Duration.ofSeconds(10);

    private final HttpClient httpClient = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void realClickIsRecordedWithReducedVisitorDetails() throws Exception {
        String code = createLink("https://example.com/recorded");

        HttpResponse<String> redirect = send("GET", "/" + code, Map.of(
                "User-Agent", Browsers.CHROME_ON_WINDOWS,
                "Referer", "https://www.Google.com/search?q=very+private+search"));
        assertThat(redirect.statusCode()).isEqualTo(302);

        Map<String, Object> event = awaitSingleEvent(code);
        assertThat(event.get("referrer_domain")).isEqualTo("www.google.com");
        assertThat(event.get("browser")).isEqualTo("Chrome");
        assertThat(event.get("os")).isEqualTo("Windows");
        assertThat(event.get("device_type")).isEqualTo("Desktop");
        assertThat(event.get("country_code")).isNull();
        assertThat(((Timestamp) event.get("clicked_at")).toInstant())
                .isCloseTo(Instant.now(), within(1, ChronoUnit.MINUTES));
    }

    @Test
    void noIpAddressRawUserAgentOrFullReferrerIsStored() throws Exception {
        String code = createLink("https://example.com/private");

        send("GET", "/" + code, Map.of(
                "User-Agent", Browsers.CHROME_ON_WINDOWS,
                "Referer", "https://mail.example.org/inbox?token=s3cr3t"));
        awaitSingleEvent(code);

        String row = jdbc.queryForObject(
                "select row_to_json(e)::text from click_events e "
                        + "join short_urls s on s.id = e.short_url_id where s.short_code = ?", String.class, code);
        assertThat(row)
                .doesNotContain("127.0.0.1").doesNotContain("0:0:0:0:0:0:0:1")
                .doesNotContain("s3cr3t").doesNotContain("inbox")
                .doesNotContain("AppleWebKit");
        assertThat(jdbc.queryForList(
                "select column_name from information_schema.columns "
                        + "where table_schema = 'public' and table_name = 'click_events' order by ordinal_position",
                String.class))
                .containsExactly("id", "short_url_id", "clicked_at", "referrer_domain", "browser",
                        "device_type", "os", "country_code");
    }

    @Test
    void headIsNotRecorded() throws Exception {
        String code = createLink("https://example.com/head");

        assertThat(send("HEAD", "/" + code, Map.of("User-Agent", Browsers.CHROME_ON_WINDOWS)).statusCode()).isEqualTo(302);
        assertThat(send("GET", "/" + code, Map.of("User-Agent", Browsers.CHROME_ON_WINDOWS)).statusCode()).isEqualTo(302);

        awaitSingleEvent(code);
        // the HEAD request came first: had it been queued, it would have been written by now
        await().during(Duration.ofMillis(500)).atMost(ASYNC_TIMEOUT)
                .until(() -> eventCount(code) == 1);
    }

    /**
     * A crawler, a link-preview fetcher, a script and a request without user agent (the JDK
     * client sends its own, so an empty one is sent explicitly) are all redirected, but none
     * is counted or recorded. A person's click afterwards is, and is the only one.
     */
    @Test
    void botsAreRedirectedButNeitherCountedNorRecorded() throws Exception {
        String code = createLink("https://example.com/bots");
        List<Map<String, String>> bots = List.of(
                Map.of("User-Agent", "Mozilla/5.0 (compatible; Googlebot/2.1; +http://www.google.com/bot.html)"),
                Map.of("User-Agent", "facebookexternalhit/1.1 (+http://www.facebook.com/externalhit_uatext.php)"),
                Map.of("User-Agent", "curl/8.11.0"),
                Map.of("User-Agent", ""),
                Map.of()); // the JDK's own Java-http-client user agent

        for (Map<String, String> bot : bots) {
            HttpResponse<String> redirect = send("GET", "/" + code, bot);
            assertThat(redirect.statusCode()).as("redirect for %s", bot).isEqualTo(302);
            assertThat(redirect.headers().firstValue("Location")).hasValue("https://example.com/bots");
        }
        send("GET", "/" + code, Map.of("User-Agent", Browsers.CHROME_ON_WINDOWS));

        awaitSingleEvent(code);
        await().during(Duration.ofMillis(500)).atMost(ASYNC_TIMEOUT).until(() -> eventCount(code) == 1);
        assertThat(jdbc.queryForObject("select click_count from short_urls where short_code = ?", Long.class, code))
                .isEqualTo(1);
    }

    @Test
    void eventsAreDeletedWithTheirLink() throws Exception {
        HttpResponse<String> created = send("POST", "/api/urls", Map.of(), "{\"originalUrl\":\"https://example.com/gone\"}");
        String code = JsonPath.read(created.body(), "$.shortCode");
        Long linkId = jdbc.queryForObject("select id from short_urls where short_code = ?", Long.class, code);
        send("GET", "/" + code, Map.of("User-Agent", Browsers.CHROME_ON_WINDOWS));
        awaitSingleEvent(code);

        String token = JsonPath.read(created.body(), "$.managementToken");
        assertThat(send("DELETE", "/api/urls/" + code, Map.of("X-Management-Token", token)).statusCode())
                .isEqualTo(204);

        assertThat(jdbc.queryForObject(
                "select count(*) from click_events where short_url_id = ?", Long.class, linkId)).isZero();
    }

    private Map<String, Object> awaitSingleEvent(String code) {
        await().atMost(ASYNC_TIMEOUT).until(() -> eventCount(code) == 1);
        return jdbc.queryForMap(
                "select e.* from click_events e join short_urls s on s.id = e.short_url_id where s.short_code = ?",
                code);
    }

    private long eventCount(String code) {
        return jdbc.queryForObject(
                "select count(*) from click_events e join short_urls s on s.id = e.short_url_id "
                        + "where s.short_code = ?", Long.class, code);
    }

    private String createLink(String url) throws Exception {
        HttpResponse<String> created = send("POST", "/api/urls", Map.of(), "{\"originalUrl\":\"" + url + "\"}");
        assertThat(created.statusCode()).isEqualTo(201);
        return JsonPath.read(created.body(), "$.shortCode");
    }

    private HttpResponse<String> send(String method, String path, Map<String, String> headers) throws Exception {
        return send(method, path, headers, null);
    }

    private HttpResponse<String> send(String method, String path, Map<String, String> headers, String jsonBody)
            throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
        headers.forEach(request::header);
        if (jsonBody == null) {
            request.method(method, HttpRequest.BodyPublishers.noBody());
        } else {
            request.header("Content-Type", "application/json")
                    .method(method, HttpRequest.BodyPublishers.ofString(jsonBody));
        }
        return httpClient.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
}
