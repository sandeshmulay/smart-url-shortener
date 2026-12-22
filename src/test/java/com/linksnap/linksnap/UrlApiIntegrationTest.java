package com.linksnap.linksnap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.jayway.jsonpath.JsonPath;
import com.linksnap.linksnap.entity.ShortUrl;
import com.linksnap.linksnap.repository.UrlRepository;
import com.linksnap.linksnap.service.ManagementTokens;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;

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

    @Autowired
    private JdbcTemplate jdbcTemplate;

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

        String token = JsonPath.read(created.body(), "$.managementToken");
        HttpResponse<String> deleted = sendWithToken("DELETE", "/api/urls/" + code, token);
        assertThat(deleted.statusCode()).isEqualTo(204);

        HttpResponse<String> afterDelete = send("GET", "/" + code, null);
        assertThat(afterDelete.statusCode()).isEqualTo(404);
        assertThat(afterDelete.headers().firstValue("Content-Type")).hasValue("application/problem+json");
        assertThat(JsonPath.<String>read(afterDelete.body(), "$.detail")).isEqualTo("Short URL not found");
        assertThat(JsonPath.<String>read(afterDelete.body(), "$.instance")).isEqualTo("/" + code);
    }

    @Test
    void managementTokenIsReturnedOnceAndOnlyItsHashIsStored() throws Exception {
        HttpResponse<String> created = send("POST", "/api/urls", "{\"originalUrl\":\"https://example.com/tok\"}");
        String code = JsonPath.read(created.body(), "$.shortCode");
        String token = JsonPath.read(created.body(), "$.managementToken");

        assertThat(created.headers().firstValue("Cache-Control")).hasValue("no-store");
        assertThat(token).matches("[A-Za-z0-9_-]{43}");
        assertThat(urlRepository.findByShortCode(code).orElseThrow().getManagementTokenHash())
                .isEqualTo(ManagementTokens.hash(token));
        String storedRow = jdbcTemplate.queryForObject(
                "select row_to_json(s)::text from short_urls s where short_code = ?", String.class, code);
        assertThat(storedRow).doesNotContain(token);

        HttpResponse<String> details = send("GET", "/api/urls/" + code, null);
        assertThat(details.body()).doesNotContain(token).doesNotContain("managementToken");
    }

    @Test
    void deleteRequiresTheLinksOwnToken() throws Exception {
        String code = JsonPath.read(
                send("POST", "/api/urls", "{\"originalUrl\":\"https://example.com/mine\"}").body(), "$.shortCode");
        String otherLinksToken = JsonPath.read(
                send("POST", "/api/urls", "{\"originalUrl\":\"https://example.com/other\"}").body(), "$.managementToken");

        HttpResponse<String> withoutToken = send("DELETE", "/api/urls/" + code, null);
        assertThat(withoutToken.statusCode()).isEqualTo(401);
        assertThat(withoutToken.headers().firstValue("Content-Type")).hasValue("application/problem+json");
        assertThat(JsonPath.<String>read(withoutToken.body(), "$.detail"))
                .isEqualTo("Management token required: send it in the X-Management-Token header");

        HttpResponse<String> wrongToken = sendWithToken("DELETE", "/api/urls/" + code, otherLinksToken);
        assertThat(wrongToken.statusCode()).isEqualTo(403);
        assertThat(JsonPath.<String>read(wrongToken.body(), "$.detail"))
                .isEqualTo("Management token does not match this link");

        assertThat(urlRepository.findByShortCode(code)).isPresent();
    }

    @Test
    void linkCreatedBeforeTokensExistedCannotBeDeleted() throws Exception {
        urlRepository.save(new ShortUrl("https://example.com/legacy", "leg001", Instant.now()));

        HttpResponse<String> response = sendWithToken("DELETE", "/api/urls/leg001", ManagementTokens.generate());

        assertThat(response.statusCode()).isEqualTo(403);
        assertThat(JsonPath.<String>read(response.body(), "$.detail")).contains("without a management token");
        assertThat(urlRepository.findByShortCode("leg001")).isPresent();
    }

    @Test
    void customAliasIsUsedForTheShortLinkAndCanBeManaged() throws Exception {
        String alias = "Spring_Sale-2026-limited-offer"; // 30 characters, the maximum

        HttpResponse<String> created = send("POST", "/api/urls",
                "{\"originalUrl\":\"https://example.com/sale\",\"customAlias\":\"" + alias + "\"}");

        assertThat(created.statusCode()).isEqualTo(201);
        assertThat(JsonPath.<String>read(created.body(), "$.shortCode")).isEqualTo(alias);
        assertThat(JsonPath.<String>read(created.body(), "$.shortUrl")).isEqualTo("https://lnk.test/" + alias);

        HttpResponse<String> redirect = send("GET", "/" + alias, null);
        assertThat(redirect.statusCode()).isEqualTo(302);
        assertThat(redirect.headers().firstValue("Location")).hasValue("https://example.com/sale");
        assertThat(send("GET", "/api/urls/" + alias, null).statusCode()).isEqualTo(200);

        String token = JsonPath.read(created.body(), "$.managementToken");
        assertThat(sendWithToken("DELETE", "/api/urls/" + alias, token).statusCode()).isEqualTo(204);
    }

    @Test
    void takenAliasIsAConflict() throws Exception {
        String body = "{\"originalUrl\":\"https://example.com/a\",\"customAlias\":\"taken-alias\"}";
        assertThat(send("POST", "/api/urls", body).statusCode()).isEqualTo(201);

        HttpResponse<String> second = send("POST", "/api/urls",
                "{\"originalUrl\":\"https://example.com/b\",\"customAlias\":\"taken-alias\"}");

        assertThat(second.statusCode()).isEqualTo(409);
        assertThat(second.headers().firstValue("Content-Type")).hasValue("application/problem+json");
        assertThat(JsonPath.<String>read(second.body(), "$.detail")).isEqualTo("Custom alias is already taken");
        assertThat(urlRepository.findByShortCode("taken-alias").orElseThrow().getOriginalUrl())
                .isEqualTo("https://example.com/a");
    }

    @ParameterizedTest
    @CsvSource(delimiterString = "=>", value = {
            "ab                => Custom alias must be 3 to 30 characters long and use only letters, digits, - and _",
            "has.dot           => Custom alias must be 3 to 30 characters long and use only letters, digits, - and _",
            "actuator          => This custom alias is reserved",
            "Admin             => This custom alias is reserved",
            "gen123            => Custom alias must not look like a generated code (exactly 6 letters or digits): add a - or _, or use a different length",
    })
    void invalidAliasIsAProblemOnTheAliasField(String alias, String reason) throws Exception {
        HttpResponse<String> response = send("POST", "/api/urls",
                "{\"originalUrl\":\"https://example.com\",\"customAlias\":\"" + alias + "\"}");

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(JsonPath.<String>read(response.body(), "$.errors[0].field")).isEqualTo("customAlias");
        assertThat(JsonPath.<String>read(response.body(), "$.errors[0].message")).isEqualTo(reason);
    }

    @Test
    void aliasCannotTakeAnExistingGeneratedCode() throws Exception {
        String generated = JsonPath.read(
                send("POST", "/api/urls", "{\"originalUrl\":\"https://example.com/gen\"}").body(), "$.shortCode");

        HttpResponse<String> response = send("POST", "/api/urls",
                "{\"originalUrl\":\"https://example.com/other\",\"customAlias\":\"" + generated + "\"}");

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(JsonPath.<String>read(response.body(), "$.errors[0].field")).isEqualTo("customAlias");
        assertThat(urlRepository.findByShortCode(generated).orElseThrow().getOriginalUrl())
                .isEqualTo("https://example.com/gen");
    }

    @Test
    void expiryIsSetThroughTheApiAndReturnedEverywhere() throws Exception {
        HttpResponse<String> created = send("POST", "/api/urls",
                "{\"originalUrl\":\"https://example.com/promo\",\"expiresAt\":\"2099-06-30T23:59:59+02:00\"}");

        assertThat(created.statusCode()).isEqualTo(201);
        assertThat(JsonPath.<String>read(created.body(), "$.expiresAt")).isEqualTo("2099-06-30T21:59:59Z");

        String code = JsonPath.read(created.body(), "$.shortCode");
        HttpResponse<String> details = send("GET", "/api/urls/" + code, null);
        assertThat(JsonPath.<String>read(details.body(), "$.expiresAt")).isEqualTo("2099-06-30T21:59:59Z");
        assertThat(send("GET", "/" + code, null).statusCode()).isEqualTo(302);
    }

    @Test
    void linkCreatedWithoutExpiryReportsNull() throws Exception {
        HttpResponse<String> created = send("POST", "/api/urls", "{\"originalUrl\":\"https://example.com/forever\"}");

        assertThat(created.body()).contains("\"expiresAt\":null");
    }

    @Test
    void linkExpiresAtTheRequestedTimeThenReturns410() throws Exception {
        Instant expiresAt = Instant.now().plusSeconds(2).truncatedTo(ChronoUnit.MILLIS);
        HttpResponse<String> created = send("POST", "/api/urls",
                "{\"originalUrl\":\"https://example.com/brief\",\"expiresAt\":\"" + expiresAt + "\"}");
        String code = JsonPath.read(created.body(), "$.shortCode");
        assertThat(send("GET", "/" + code, null).statusCode()).isEqualTo(302);

        // Poll with HEAD, which never counts as a click, until the expiry passes
        long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
        int headStatus;
        do {
            Thread.sleep(100);
            headStatus = send("HEAD", "/" + code, null).statusCode();
        } while (headStatus == 302 && System.nanoTime() < deadline);

        assertThat(headStatus).isEqualTo(410);
        assertThat(Instant.now()).isAfter(expiresAt);
        HttpResponse<String> afterExpiry = send("GET", "/" + code, null);
        assertThat(afterExpiry.statusCode()).isEqualTo(410);
        assertThat(JsonPath.<String>read(afterExpiry.body(), "$.detail")).isEqualTo("Short URL has expired");
        assertThat(urlRepository.findByShortCode(code).orElseThrow().getClickCount())
                .as("only the visit before expiry counts").isEqualTo(1);
    }

    @ParameterizedTest
    @CsvSource(delimiterString = "=>", value = {
            "2020-01-01T00:00:00Z     => expiresAt must be in the future",
            "2099-12-31T23:59:59      => expiresAt must be an ISO-8601 date-time with a time zone offset, for example 2026-12-31T23:59:59Z",
            "next week                => expiresAt must be an ISO-8601 date-time with a time zone offset, for example 2026-12-31T23:59:59Z",
            "+10000-01-01T00:00:00Z   => expiresAt must not be later than 9999-12-31T23:59:59Z",
    })
    void invalidExpiryIsAProblemOnTheExpiryField(String expiresAt, String reason) throws Exception {
        HttpResponse<String> response = send("POST", "/api/urls",
                "{\"originalUrl\":\"https://example.com\",\"expiresAt\":\"" + expiresAt + "\"}");

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(JsonPath.<String>read(response.body(), "$.errors[0].field")).isEqualTo("expiresAt");
        assertThat(JsonPath.<String>read(response.body(), "$.errors[0].message")).isEqualTo(reason);
    }

    @Test
    void expiryGivenAsAJsonNumberIsAProblemOnTheExpiryField() throws Exception {
        HttpResponse<String> response = send("POST", "/api/urls",
                "{\"originalUrl\":\"https://example.com\",\"expiresAt\":4102444800}");

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(JsonPath.<String>read(response.body(), "$.errors[0].field")).isEqualTo("expiresAt");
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
    void uppercaseSchemeAndUnencodedCharactersAreAcceptedAndNormalized() throws Exception {
        String pasted = "HTTPS://Example.com/my file|v2.pdf?tags={a,b}";
        String normalized = "https://example.com/my%20file%7Cv2.pdf?tags=%7Ba,b%7D";

        HttpResponse<String> created = send("POST", "/api/urls", "{\"originalUrl\":\"" + pasted + "\"}");
        assertThat(created.statusCode()).isEqualTo(201);
        assertThat(JsonPath.<String>read(created.body(), "$.originalUrl")).isEqualTo(normalized);

        String code = JsonPath.read(created.body(), "$.shortCode");
        HttpResponse<String> redirect = send("GET", "/" + code, null);
        assertThat(redirect.statusCode()).isEqualTo(302);
        assertThat(redirect.headers().firstValue("Location")).hasValue(normalized);
    }

    @Test
    void missingUrlIsAProblemWithFieldErrors() throws Exception {
        HttpResponse<String> response = send("POST", "/api/urls", "{\"originalUrl\":\"  \"}");

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(response.headers().firstValue("Content-Type")).hasValue("application/problem+json");
        assertThat(JsonPath.<String>read(response.body(), "$.errors[0].field")).isEqualTo("originalUrl");
        assertThat(JsonPath.<String>read(response.body(), "$.errors[0].message")).isEqualTo("Original URL is required");
    }

    @Test
    void unsupportedSchemeIsAProblemWithFieldErrors() throws Exception {
        HttpResponse<String> response = send("POST", "/api/urls", "{\"originalUrl\":\"ftp://example.com\"}");

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(response.headers().firstValue("Content-Type")).hasValue("application/problem+json");
        assertThat(JsonPath.<String>read(response.body(), "$.errors[0].field")).isEqualTo("originalUrl");
        assertThat(JsonPath.<String>read(response.body(), "$.errors[0].message"))
                .isEqualTo("URL must start with http:// or https://");
    }

    @Test
    void invalidHostIsAProblemWithTheReason() throws Exception {
        HttpResponse<String> response = send("POST", "/api/urls", "{\"originalUrl\":\"https://exa mple.com\"}");

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(JsonPath.<String>read(response.body(), "$.errors[0].field")).isEqualTo("originalUrl");
        assertThat(JsonPath.<String>read(response.body(), "$.errors[0].message"))
                .isEqualTo("URL must include a valid host name, such as example.com");
    }

    @ParameterizedTest
    @CsvSource(delimiterString = "=>", value = {
            "http://169.254.169.254/latest/meta-data/   => URL must use a domain name, not an IP address",
            "http://[::1]:8080/                         => URL must use a domain name, not an IP address",
            "http://localhost:8080/admin                => URL must not point to localhost, a private network name or a cloud metadata service",
            "http://metadata.google.internal/           => URL must not point to localhost, a private network name or a cloud metadata service",
            "https://user:secret@example.com/           => URL must not contain a user name or password (user@host)",
            "https://lnk.test/aB3xY9                    => URL must not point to this link shortener: lnk.test",
    })
    void unsafeDestinationsAreRefusedWithTheReason(String url, String reason) throws Exception {
        long linksBefore = urlRepository.count();

        HttpResponse<String> response = send("POST", "/api/urls", "{\"originalUrl\":\"" + url + "\"}");

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(response.headers().firstValue("Content-Type")).hasValue("application/problem+json");
        assertThat(JsonPath.<String>read(response.body(), "$.detail")).isEqualTo("Request validation failed");
        assertThat(JsonPath.<String>read(response.body(), "$.errors[0].field")).isEqualTo("originalUrl");
        assertThat(JsonPath.<String>read(response.body(), "$.errors[0].message")).isEqualTo(reason);
        assertThat(urlRepository.count()).isEqualTo(linksBefore);
    }

    @Test
    void tooLongUrlIsAProblemWithTheReason() throws Exception {
        String longUrl = "https://example.com/" + "a".repeat(2048);

        HttpResponse<String> response = send("POST", "/api/urls", "{\"originalUrl\":\"" + longUrl + "\"}");

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(JsonPath.<String>read(response.body(), "$.errors[0].message"))
                .isEqualTo("URL must not exceed 2048 characters");
    }

    private HttpResponse<String> sendWithToken(String method, String path, String token) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("User-Agent", Browsers.CHROME_ON_WINDOWS)
                .header("X-Management-Token", token)
                .method(method, HttpRequest.BodyPublishers.noBody())
                .build();
        return httpClient.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> send(String method, String path, String jsonBody) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("User-Agent", Browsers.CHROME_ON_WINDOWS);
        if (jsonBody == null) {
            request.method(method, HttpRequest.BodyPublishers.noBody());
        } else {
            request.header("Content-Type", "application/json")
                    .method(method, HttpRequest.BodyPublishers.ofString(jsonBody));
        }
        return httpClient.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
}
