package com.linksnap.linksnap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.jayway.jsonpath.JsonPath;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * {@code GET /api/urls/{code}/stats} over HTTP, with click events inserted directly so their
 * dates are known. Days are UTC; results are looked up by date rather than position, so a
 * test running across midnight cannot shift them.
 */
@IntegrationTest
class ClickStatisticsIntegrationTest {

    private final HttpClient httpClient = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    private final LocalDate today = LocalDate.now(ZoneOffset.UTC);

    private String code;
    private String token;

    @BeforeEach
    void createLinkWithKnownClicks() throws Exception {
        HttpResponse<String> created = send("POST", "/api/urls", Map.of(), "{\"originalUrl\":\"https://example.com/stats\"}");
        code = JsonPath.read(created.body(), "$.shortCode");
        token = JsonPath.read(created.body(), "$.managementToken");
        long id = linkId(code);
        jdbc.update("update short_urls set click_count = 42 where id = ?", id);

        insert(id, today, LocalTime.MIDNIGHT, "www.google.com", "Chrome", "Desktop", "GB");
        insert(id, today, LocalTime.of(0, 30), "www.google.com", "Chrome", "Desktop", "GB");
        insert(id, today, LocalTime.of(0, 45), null, "Safari", "Mobile", "US");
        insert(id, today.minusDays(1), LocalTime.of(23, 59, 59), "t.co", "Firefox", "Desktop", null);
        insert(id, today.minusDays(29), LocalTime.MIDNIGHT, "www.google.com", "Chrome", "Desktop", "GB");
        insert(id, today.minusDays(30), LocalTime.of(23, 59, 59), null, "Edge", "Desktop", "DE");
        insert(id, today.minusDays(400), LocalTime.NOON, "www.google.com", "Chrome", "Desktop", "GB");

        // another link's clicks never leak into these statistics
        HttpResponse<String> other = send("POST", "/api/urls", Map.of(), "{\"originalUrl\":\"https://example.com/other\"}");
        insert(linkId(JsonPath.read(other.body(), "$.shortCode")), today, LocalTime.NOON, "evil.example", "Opera", "Tablet", "FR");
    }

    @Test
    void defaultPeriodIsTheLast30DaysIncludingToday() throws Exception {
        HttpResponse<String> response = stats(code, token, null);

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("Cache-Control")).hasValue("no-store");
        String body = response.body();
        assertThat(JsonPath.<String>read(body, "$.shortCode")).isEqualTo(code);
        assertThat(JsonPath.<Integer>read(body, "$.totalClicks")).as("all-time clickCount").isEqualTo(42);
        assertThat(JsonPath.<Integer>read(body, "$.days")).isEqualTo(30);
        assertThat(JsonPath.<String>read(body, "$.from")).isEqualTo(today.minusDays(29).toString());
        assertThat(JsonPath.<String>read(body, "$.to")).isEqualTo(today.toString());

        List<Map<String, Object>> perDay = JsonPath.read(body, "$.clicksPerDay");
        assertThat(perDay).hasSize(30);
        assertThat(perDay.getFirst().get("date")).isEqualTo(today.minusDays(29).toString());
        assertThat(perDay.getLast().get("date")).isEqualTo(today.toString());
        assertThat(clicksOn(body, today)).isEqualTo(3);
        assertThat(clicksOn(body, today.minusDays(1))).isEqualTo(1);
        assertThat(clicksOn(body, today.minusDays(29))).isEqualTo(1);
        assertThat(clicksOn(body, today.minusDays(2))).as("days without clicks are listed with 0").isZero();
        assertThat(perDay).extracting(day -> ((Number) day.get("clicks")).longValue())
                .containsOnly(0L, 1L, 3L).hasSize(30);

        assertThat(breakdown(body, "topReferrers")).containsExactly(
                entry("www.google.com", 3), entry("t.co", 1), entry(null, 1));
        assertThat(breakdown(body, "browsers")).containsExactly(
                entry("Chrome", 3), entry("Firefox", 1), entry("Safari", 1));
        assertThat(breakdown(body, "devices")).containsExactly(entry("Desktop", 4), entry("Mobile", 1));
        assertThat(breakdown(body, "countries")).containsExactly(entry("GB", 3), entry("US", 1), entry(null, 1));
    }

    @Test
    void longerPeriodReachesFurtherBack() throws Exception {
        String body = stats(code, token, "31").body();

        assertThat(JsonPath.<List<?>>read(body, "$.clicksPerDay")).hasSize(31);
        assertThat(clicksOn(body, today.minusDays(30))).isEqualTo(1);
        assertThat(breakdown(body, "browsers")).contains(entry("Edge", 1));
        assertThat(breakdown(body, "countries")).contains(entry("DE", 1));
    }

    @Test
    void oneDayIsTodaySoFar() throws Exception {
        String body = stats(code, token, "1").body();

        assertThat(JsonPath.<List<?>>read(body, "$.clicksPerDay")).hasSize(1);
        assertThat(clicksOn(body, today)).isEqualTo(3);
        assertThat(breakdown(body, "browsers")).containsExactly(entry("Chrome", 2), entry("Safari", 1));
    }

    @Test
    void maximumPeriodIs365Days() throws Exception {
        String body = stats(code, token, "365").body();

        assertThat(JsonPath.<List<?>>read(body, "$.clicksPerDay")).hasSize(365);
        assertThat(JsonPath.<String>read(body, "$.from")).isEqualTo(today.minusDays(364).toString());
        assertThat(breakdown(body, "browsers")).as("the click 400 days ago is outside")
                .contains(entry("Chrome", 3));
    }

    @Test
    void breakdownsListTheTop10MostClickedFirst() throws Exception {
        long id = linkId(code);
        for (int i = 1; i <= 12; i++) {
            insert(id, today, LocalTime.NOON, String.format("site%02d.example", i), "Chrome", "Desktop", "GB");
        }
        insert(id, today, LocalTime.NOON, "site12.example", "Chrome", "Desktop", "GB");

        List<Map<String, Object>> referrers = breakdown(stats(code, token, "1").body(), "topReferrers");

        assertThat(referrers).hasSize(10);
        assertThat(referrers.get(0)).as("ties by name").isEqualTo(entry("site12.example", 2));
        assertThat(referrers.get(1)).isEqualTo(entry("www.google.com", 2));
        assertThat(referrers.get(2)).isEqualTo(entry("site01.example", 1));
        assertThat(referrers.get(9)).isEqualTo(entry("site08.example", 1));
        assertThat(referrers).as("direct visits rank after named referrers with as many clicks")
                .doesNotContain(entry(null, 1));
    }

    @Test
    void realClickShowsUpInTheStatistics() throws Exception {
        HttpResponse<String> created = send("POST", "/api/urls", Map.of(), "{\"originalUrl\":\"https://example.com/live\"}");
        String liveCode = JsonPath.read(created.body(), "$.shortCode");
        String liveToken = JsonPath.read(created.body(), "$.managementToken");

        send("GET", "/" + liveCode, Map.of("User-Agent", Browsers.CHROME_ON_WINDOWS, "Referer", "https://news.example.org/a"));
        send("GET", "/" + liveCode, Map.of("User-Agent", "Twitterbot/1.0")); // a bot: not counted

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            String body = stats(liveCode, liveToken, "1").body();
            assertThat(JsonPath.<Integer>read(body, "$.totalClicks")).isEqualTo(1);
            assertThat(clicksOn(body, today)).isEqualTo(1);
            assertThat(breakdown(body, "topReferrers")).containsExactly(entry("news.example.org", 1));
            assertThat(breakdown(body, "browsers")).containsExactly(entry("Chrome", 1));
            assertThat(breakdown(body, "devices")).containsExactly(entry("Desktop", 1));
            assertThat(breakdown(body, "countries")).containsExactly(entry(null, 1));
        });
    }

    @Test
    void missingTokenIs401() throws Exception {
        HttpResponse<String> response = send("GET", "/api/urls/" + code + "/stats", Map.of(), null);

        assertThat(response.statusCode()).isEqualTo(401);
        assertThat(response.headers().firstValue("Content-Type")).hasValue("application/problem+json");
    }

    @Test
    void anotherLinksTokenIs403() throws Exception {
        String otherToken = JsonPath.read(
                send("POST", "/api/urls", Map.of(), "{\"originalUrl\":\"https://example.com/x\"}").body(),
                "$.managementToken");

        HttpResponse<String> response = stats(code, otherToken, null);

        assertThat(response.statusCode()).isEqualTo(403);
        assertThat(JsonPath.<String>read(response.body(), "$.detail")).isEqualTo("Management token does not match this link");
    }

    @Test
    void unknownLinkIs404() throws Exception {
        assertThat(stats("nostats", token, null).statusCode()).isEqualTo(404);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "366", "-5", "abc", "7.5"})
    void invalidPeriodIs400OnTheDaysField(String days) throws Exception {
        HttpResponse<String> response = stats(code, token, days);

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(JsonPath.<String>read(response.body(), "$.errors[0].field")).isEqualTo("days");
        assertThat(JsonPath.<String>read(response.body(), "$.errors[0].message"))
                .isEqualTo("days must be a whole number from 1 to 365");
    }

    private void insert(long linkId, LocalDate day, LocalTime time, String referrer, String browser, String device,
                        String country) {
        jdbc.update("insert into click_events (short_url_id, clicked_at, referrer_domain, browser, device_type, os, "
                        + "country_code) values (?, ?, ?, ?, ?, 'Windows', ?)",
                linkId, OffsetDateTime.of(day, time, ZoneOffset.UTC), referrer, browser, device, country);
    }

    private long linkId(String shortCode) {
        return jdbc.queryForObject("select id from short_urls where short_code = ?", Long.class, shortCode);
    }

    private static long clicksOn(String body, LocalDate day) {
        List<Number> clicks = JsonPath.read(body, "$.clicksPerDay[?(@.date == '" + day + "')].clicks");
        assertThat(clicks).as("entry for %s", day).hasSize(1);
        return clicks.getFirst().longValue();
    }

    private static List<Map<String, Object>> breakdown(String body, String name) {
        return JsonPath.read(body, "$." + name);
    }

    private static Map<String, Object> entry(String value, int clicks) {
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("value", value);
        entry.put("clicks", clicks);
        return entry;
    }

    private HttpResponse<String> stats(String shortCode, String managementToken, String days) throws Exception {
        String query = days == null ? "" : "?days=" + days;
        return send("GET", "/api/urls/" + shortCode + "/stats" + query, Map.of("X-Management-Token", managementToken), null);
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
