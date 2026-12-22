
package com.linksnap.linksnap.controller;

import com.linksnap.linksnap.analytics.Visit;
import com.linksnap.linksnap.dto.CreateUrlRequest;
import com.linksnap.linksnap.dto.UrlResponse;
import com.linksnap.linksnap.service.UrlService;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import org.springframework.web.bind.annotation.*;

import java.net.URI;

@RestController
public class UrlController {

    /** Request header carrying the secret returned when the link was created. */
    public static final String MANAGEMENT_TOKEN_HEADER = "X-Management-Token";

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
