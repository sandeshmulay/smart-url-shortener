package com.linksnap.linksnap.dto;

import java.time.Instant;

/**
 * Response to creating a short URL.
 *
 * @param managementToken secret needed to delete the link (header {@code X-Management-Token}).
 *                        It is only ever returned here: the server keeps just a hash of it.
 */
public record UrlResponse(
        String originalUrl,
        String shortUrl,
        String shortCode,
        Instant createdAt,
        String managementToken
) {
}
