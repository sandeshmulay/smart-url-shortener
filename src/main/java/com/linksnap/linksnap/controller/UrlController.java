
package com.linksnap.linksnap.controller;

import com.linksnap.linksnap.dto.CreateUrlRequest;
import com.linksnap.linksnap.dto.UrlResponse;
import com.linksnap.linksnap.service.UrlService;

import jakarta.validation.Valid;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import org.springframework.web.bind.annotation.*;

import java.net.URI;

@RestController
public class UrlController {

    private final UrlService urlService;

    public UrlController(UrlService urlService) {
        this.urlService = urlService;
    }

    @PostMapping("/api/urls")
    public ResponseEntity<UrlResponse> createShortUrl(
            @Valid @RequestBody CreateUrlRequest request) {

        UrlResponse response =
                urlService.createShortUrl(request);

        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(response);
    }

    @GetMapping("/{shortCode}")
    public ResponseEntity<Void> redirectToOriginalUrl(
            @PathVariable String shortCode) {

        return redirectTo(
                urlService.resolveOriginalUrlAndCountClick(shortCode)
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

    @DeleteMapping("/api/urls/{shortCode}")
    public ResponseEntity<Void> deleteShortUrl(
            @PathVariable String shortCode) {

        urlService.deleteShortUrl(shortCode);

        return ResponseEntity.noContent().build();
    }

}
