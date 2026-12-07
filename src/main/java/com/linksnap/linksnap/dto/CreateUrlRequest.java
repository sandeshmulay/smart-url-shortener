package com.linksnap.linksnap.dto;

import com.linksnap.linksnap.service.UrlNormalizer;
import jakarta.validation.constraints.NotBlank;

/**
 * Request to create a short URL.
 *
 * <p>Bean validation here only checks that a URL was sent. Every rule about what the URL
 * may look like (scheme, host, length, characters) lives in {@link UrlNormalizer}, so
 * there is one source of truth and the two layers cannot disagree.
 */
public record CreateUrlRequest(

        @NotBlank(message = UrlNormalizer.REQUIRED)
        String originalUrl

) {
}
