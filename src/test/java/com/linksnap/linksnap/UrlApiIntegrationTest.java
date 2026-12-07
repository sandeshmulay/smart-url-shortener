package com.linksnap.linksnap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.jayway.jsonpath.JsonPath;
import com.linksnap.linksnap.entity.ShortUrl;
import com.linksnap.linksnap.repository.UrlRepository;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * End-to-end API behaviour over real HTTP against the Testcontainers PostgreSQL.
 */
@IntegrationTest
class UrlApiIntegrationTest {

    private final HttpClient httpClient = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    @LocalServerPort
    private int port;

    @Autowired
    private UrlRepository urlRepository;

    @Test
    void createRedirectInspectAndDelete() throws Exception {
        String target = "https://example.com/some/long/path?q=1&lang=en";

        HttpResponse<String> created = send("POST", "/api/urls", "{\"originalUrl\":\"" + target + "\"}");
        assertThat(created.statusCode()).isEqualTo(201);
        String code = JsonPath.read(created.body(), "$.shortCode");
        assertThat(code).matches("[0-9A-Za-z]{6}");
        assertThat(JsonPath.<String>read(created.body(), "$.shortUrl")).isEqualTo("https://lnk.test/" + code);
        assertThat(JsonPath.<String>read(created.body(), "$.originalUrl")).isEqualTo(target);
        assertThat(Instant.parse(JsonPath.read(created.body(), "$.createdAt")))
                .isCloseTo(Instant.now(), within(1, ChronoUnit.MINUTES));

        HttpResponse<String> redirect = send("GET", "/" + code, null);
        assertThat(redirect.statusCode()).isEqualTo(302);
        assertThat(redirect.headers().firstValue("Location")).hasValue(target);

        HttpResponse<String> details = send("GET", "/api/urls/" + code, null);
        assertThat(details.statusCode()).isEqualTo(200);
        assertThat(JsonPath.<Number>read(details.body(), "$.clickCount").longValue()).isEqualTo(1);
        assertThat(JsonPath.<String>read(details.body(), "$.createdAt"))
                .isEqualTo(JsonPath.<String>read(created.body(), "$.createdAt"));

        HttpResponse<String> deleted = send("DELETE", "/api/urls/" + code, null);
        assertThat(deleted.statusCode()).isEqualTo(204);

        HttpResponse<String> afterDelete = send("GET", "/" + code, null);
        assertThat(afterDelete.statusCode()).isEqualTo(404);
        assertThat(afterDelete.headers().firstValue("Content-Type")).hasValue("application/problem+json");
        assertThat(JsonPath.<String>read(afterDelete.body(), "$.detail")).isEqualTo("Short URL not found");
        assertThat(JsonPath.<String>read(afterDelete.body(), "$.instance")).isEqualTo("/" + code);
    }

    @Test
    void expiredLinkIsGoneForGetAndHeadAndNotCounted() throws Exception {
        ShortUrl link = new ShortUrl("https://example.com/old", "exp001", Instant.now().minus(2, ChronoUnit.DAYS));
        link.setExpiresAt(Instant.now().minus(1, ChronoUnit.DAYS));
        urlRepository.save(link);

        HttpResponse<String> get = send("GET", "/exp001", null);
        assertThat(get.statusCode()).isEqualTo(410);
        assertThat(get.headers().firstValue("Content-Type")).hasValue("application/problem+json");
        assertThat(JsonPath.<String>read(get.body(), "$.detail")).isEqualTo("Short URL has expired");
        assertThat(send("HEAD", "/exp001", null).statusCode()).isEqualTo(410);
        assertThat(urlRepository.findByShortCode("exp001").orElseThrow().getClickCount()).isZero();
    }

    @Test
    void linkWithFutureExpiryRedirectsAndReportsExpiry() throws Exception {
        Instant expiresAt = Instant.now().plus(1, ChronoUnit.DAYS).truncatedTo(ChronoUnit.MICROS);
        ShortUrl link = new ShortUrl("https://example.com/soon", "fut001", Instant.now());
        link.setExpiresAt(expiresAt);
        urlRepository.save(link);

        assertThat(send("GET", "/fut001", null).statusCode()).isEqualTo(302);
        HttpResponse<String> details = send("GET", "/api/urls/fut001", null);
        assertThat(Instant.parse(JsonPath.read(details.body(), "$.expiresAt"))).isEqualTo(expiresAt);
    }

    @Test
    void beanValidationFailureIsAProblemWithFieldErrors() throws Exception {
        HttpResponse<String> response = send("POST", "/api/urls", "{\"originalUrl\":\"ftp://example.com\"}");

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(response.headers().firstValue("Content-Type")).hasValue("application/problem+json");
        assertThat(JsonPath.<String>read(response.body(), "$.errors[0].field")).isEqualTo("originalUrl");
        assertThat(JsonPath.<String>read(response.body(), "$.errors[0].message"))
                .isEqualTo("URL must start with http:// or https://");
    }

    @Test
    void serviceValidationFailureIsAProblemWithFieldErrors() throws Exception {
        HttpResponse<String> response = send("POST", "/api/urls", "{\"originalUrl\":\"https://exa mple.com\"}");

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(JsonPath.<String>read(response.body(), "$.errors[0].field")).isEqualTo("originalUrl");
        assertThat(JsonPath.<String>read(response.body(), "$.errors[0].message"))
                .isEqualTo("Invalid URL. Provide a valid HTTP or HTTPS URL.");
    }

    private HttpResponse<String> send(String method, String path, String jsonBody) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
        if (jsonBody == null) {
            request.method(method, HttpRequest.BodyPublishers.noBody());
        } else {
            request.header("Content-Type", "application/json")
                    .method(method, HttpRequest.BodyPublishers.ofString(jsonBody));
        }
        return httpClient.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
}
