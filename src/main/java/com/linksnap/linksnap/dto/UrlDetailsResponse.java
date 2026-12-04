
package com.linksnap.linksnap.dto;

import java.time.LocalDateTime;

public record UrlDetailsResponse(
        Long id,
        String originalUrl,
        String shortCode,
        String shortUrl,
        LocalDateTime createdAt,
        LocalDateTime expiresAt,
        Long clickCount
) {
}
