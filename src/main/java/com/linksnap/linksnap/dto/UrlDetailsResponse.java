package com.linksnap.linksnap.dto;

import java.time.Instant;

public record UrlDetailsResponse(
        Long id,
        String originalUrl,
        String shortCode,
        String shortUrl,
        Instant createdAt,
        Instant expiresAt,
        Long clickCount
) {
}
