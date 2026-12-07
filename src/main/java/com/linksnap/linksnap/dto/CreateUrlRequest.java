package com.linksnap.linksnap.dto;

import com.linksnap.linksnap.service.ShortCodes;
import com.linksnap.linksnap.service.UrlNormalizer;
import jakarta.validation.constraints.NotBlank;

/**
 * Request to create a short URL.
 *
 * <p>Bean validation here only checks that a URL was sent. The rules for each field live in
 * one place each, so layers cannot disagree: {@link UrlNormalizer} and
 * {@link com.linksnap.linksnap.service.DestinationPolicy} for the URL, {@link ShortCodes}
 * for the alias.
 *
 * @param originalUrl the destination
 * @param customAlias optional path for the short link instead of a generated code; omit it
 *                    or send null to get a generated code
 */
public record CreateUrlRequest(

        @NotBlank(message = UrlNormalizer.REQUIRED)
        String originalUrl,

        String customAlias

) {
}
