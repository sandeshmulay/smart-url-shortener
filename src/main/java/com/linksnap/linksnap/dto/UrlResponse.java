package com.linksnap.linksnap.dto;

import java.time.Instant;

public record UrlResponse(
        String originalUrl,
        String shortUrl,
        String shortCode,
        Instant createdAt
) {
}
