
package com.linksnap.linksnap.dto;

import java.time.LocalDateTime;

public record UrlResponse(
        String originalUrl,
        String shortUrl,
        String shortCode,
        LocalDateTime createdAt
) {
}
