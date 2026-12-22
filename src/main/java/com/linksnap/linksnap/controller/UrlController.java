
package com.linksnap.linksnap.controller;

import com.linksnap.linksnap.analytics.Visit;
import com.linksnap.linksnap.dto.ClickStatsResponse;
import com.linksnap.linksnap.dto.CreateUrlRequest;
import com.linksnap.linksnap.dto.UrlResponse;
import com.linksnap.linksnap.service.UrlService;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.time.Duration;

@RestController
public class UrlController {

    /** Request header carrying the secret returned when the link was created. */
    public static final String MANAGEMENT_TOKEN_HEADER = "X-Management-Token";

    static final Duration QR_CODE_MAX_AGE = Duration.ofHours(1);

    private final UrlService urlService;

    public UrlController(UrlService urlService) {
        this.urlService = urlService;
    }

    /**
     * The response contains the link's management token, so it must not be stored by
     * browsers or intermediate caches ({@code Cache-Control: no-store}).
     */
    @PostMapping("/api/urls")
    public ResponseEntity<UrlResponse> createShortUrl(
            @Valid @RequestBody CreateUrlRequest request) {

        UrlResponse response =
                urlService.createShortUrl(request);

        return ResponseEntity
                .status(HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .body(response);
    }

    /**
     * Counts the click and records it for the statistics. The headers the statistics need
     * are copied here, on the request thread; the client address is used for the country
     * lookup only and is never stored.
     */
    @GetMapping("/{shortCode}")
    public ResponseEntity<Void> redirectToOriginalUrl(
            @PathVariable String shortCode,
            HttpServletRequest request) {

        Visit visit = new Visit(
                request.getHeader(HttpHeaders.USER_AGENT),
                request.getHeader(HttpHeaders.REFERER),
                request.getRemoteAddr());

        return redirectTo(
                urlService.resolveOriginalUrlAndCountClick(shortCode, visit)
        );
    }

    /**
     * HEAD gets the same status and Location as GET but is not counted as a
     * click. Without this explicit mapping Spring would route HEAD to the GET
     * handler above.
     */
    @RequestMapping(value = "/{shortCode}", method = RequestMethod.HEAD)
    public ResponseEntity<Void> headOriginalUrl(
            @PathVariable String shortCode) {

        return redirectTo(
                urlService.resolveOriginalUrl(shortCode)
        );
    }

    private ResponseEntity<Void> redirectTo(String originalUrl) {

        HttpHeaders headers = new HttpHeaders();

        headers.setLocation(URI.create(originalUrl));

        return ResponseEntity
                .status(HttpStatus.FOUND)
                .headers(headers)
                .build();
    }


    @GetMapping("/api/urls/{shortCode}")
    public ResponseEntity<com.linksnap.linksnap.dto.UrlDetailsResponse>
    getUrlDetails(@PathVariable String shortCode) {

        return ResponseEntity.ok(
                urlService.getUrlDetails(shortCode)
        );
    }

    /**
     * The link's click statistics for the last {@code days} days (default 30, at most 365).
     * Requires the link's management token in {@value #MANAGEMENT_TOKEN_HEADER}, like
     * {@code DELETE}. Statistics are private to the owner, so the response is never cached.
     */
    @GetMapping("/api/urls/{shortCode}/stats")
    public ResponseEntity<ClickStatsResponse> getClickStats(
            @PathVariable String shortCode,
            @RequestParam(name = "days", required = false) String days,
            @RequestHeader(name = MANAGEMENT_TOKEN_HEADER, required = false) String managementToken) {

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(urlService.getClickStats(shortCode, managementToken, days));
    }

    /**
     * A PNG QR code of the short link, {@code size} pixels square (default 256, 64 to 1024).
     * The image only changes if the link goes away, so it may be cached for an hour.
     * No {@code produces} is declared, so errors are still rendered as problem details
     * whatever the client accepts.
     */
    @GetMapping("/api/urls/{shortCode}/qr")
    public ResponseEntity<byte[]> getQrCode(
            @PathVariable String shortCode,
            @RequestParam(name = "size", required = false) String size) {

        return ResponseEntity.ok()
                .contentType(MediaType.IMAGE_PNG)
                .cacheControl(CacheControl.maxAge(QR_CODE_MAX_AGE).cachePublic())
                .body(urlService.getQrCode(shortCode, size));
    }

    /**
     * Requires the link's management token in {@value #MANAGEMENT_TOKEN_HEADER}:
     * 401 if it is missing, 403 if it is wrong or the link has none.
     */
    @DeleteMapping("/api/urls/{shortCode}")
    public ResponseEntity<Void> deleteShortUrl(
            @PathVariable String shortCode,
            @RequestHeader(name = MANAGEMENT_TOKEN_HEADER, required = false) String managementToken) {

        urlService.deleteShortUrl(shortCode, managementToken);

        return ResponseEntity.noContent().build();
    }

}
