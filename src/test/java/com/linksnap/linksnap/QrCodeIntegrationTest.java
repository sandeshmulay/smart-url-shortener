package com.linksnap.linksnap;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;

/** {@code GET /api/urls/{code}/qr} over HTTP: a real PNG that scans to the short URL. */
@IntegrationTest
class QrCodeIntegrationTest {

    private final HttpClient httpClient = HttpClient.newHttpClient();

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void qrCodeScansToTheShortUrlAndCountsNoClick() throws Exception {
        String created = createLink("https://example.com/qr-target");
        String code = JsonPath.read(created, "$.shortCode");
        String shortUrl = JsonPath.read(created, "$.shortUrl");

        HttpResponse<byte[]> response = get("/api/urls/" + code + "/qr?size=300", "image/png");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("Content-Type")).hasValue("image/png");
        assertThat(response.headers().firstValue("Cache-Control")).hasValue("max-age=3600, public");
        assertThat(QrImages.isPng(response.body())).isTrue();
        assertThat(QrImages.read(response.body()).getWidth()).isEqualTo(300);
        assertThat(QrImages.decode(response.body())).isEqualTo(shortUrl);
        assertThat(jdbc.queryForObject("select click_count from short_urls where short_code = ?", Long.class, code))
                .isZero();
    }

    @Test
    void defaultSizeIs256() throws Exception {
        String code = JsonPath.read(createLink("https://example.com/qr-default"), "$.shortCode");

        HttpResponse<byte[]> response = get("/api/urls/" + code + "/qr", "*/*");

        assertThat(QrImages.read(response.body()).getWidth()).isEqualTo(256);
    }

    @Test
    void sizeOutOfRangeIs400ProblemEvenForAnImageClient() throws Exception {
        String code = JsonPath.read(createLink("https://example.com/qr-big"), "$.shortCode");

        HttpResponse<byte[]> response = get("/api/urls/" + code + "/qr?size=5000", "image/png");

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(response.headers().firstValue("Content-Type")).hasValue("application/problem+json");
        String body = new String(response.body());
        assertThat(JsonPath.<String>read(body, "$.errors[0].field")).isEqualTo("size");
    }

    @Test
    void unknownLinkIs404() throws Exception {
        assertThat(get("/api/urls/noqr00/qr", "image/png").statusCode()).isEqualTo(404);
    }

    @Test
    void expiredLinkIs410() throws Exception {
        String code = JsonPath.read(createLink("https://example.com/qr-old"), "$.shortCode");
        jdbc.update("update short_urls set expires_at = now() - interval '1 minute' where short_code = ?", code);

        assertThat(get("/api/urls/" + code + "/qr", "image/png").statusCode()).isEqualTo(410);
    }

    private String createLink(String target) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/urls"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"originalUrl\":\"" + target + "\"}"))
                .build();
        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(201);
        return response.body();
    }

    private HttpResponse<byte[]> get(String path, String accept) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Accept", accept)
                .GET()
                .build();
        return httpClient.send(request, HttpResponse.BodyHandlers.ofByteArray());
    }
}
