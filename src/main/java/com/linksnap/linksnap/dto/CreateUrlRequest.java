package com.linksnap.linksnap.dto;

import com.linksnap.linksnap.service.ExpiryTimes;
import com.linksnap.linksnap.service.ShortCodes;
import com.linksnap.linksnap.service.UrlNormalizer;
import jakarta.validation.constraints.NotBlank;

/**
 * Request to create a short URL.
 *
 * <p>Bean validation here only checks that a URL was sent. The rules for each field live in
 * one place each, so layers cannot disagree: {@link UrlNormalizer} and
 * {@link com.linksnap.linksnap.service.DestinationPolicy} for the URL, {@link ShortCodes}
 * for the alias, {@link ExpiryTimes} for the expiry.
 *
 * @param originalUrl the destination
 * @param customAlias optional path for the short link instead of a generated code; omit it
 *                    or send null to get a generated code
 * @param expiresAt   optional ISO-8601 date-time with offset after which the link returns
 *                    410 Gone; omit it or send null for a link that never expires
 */
public record CreateUrlRequest(

        @NotBlank(message = UrlNormalizer.REQUIRED)
        String originalUrl,

        String customAlias,

        String expiresAt

) {
}
