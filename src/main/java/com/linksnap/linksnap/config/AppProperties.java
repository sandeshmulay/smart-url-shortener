package com.linksnap.linksnap.config;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import java.net.URI;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Application settings bound from {@code app.*} properties.
 *
 * @param baseUrl public base URL that short codes are appended to, for example
 *                {@code https://lnk.example.com}. A trailing slash is ignored.
 */
@Validated
@ConfigurationProperties(prefix = "app")
public record AppProperties(

        @NotBlank(message = "app.base-url must be set")
        @Pattern(regexp = "^https?://\\S+$", message = "app.base-url must be an http:// or https:// URL")
        String baseUrl

) {

    public AppProperties {
        if (baseUrl != null) {
            baseUrl = baseUrl.strip().replaceAll("/+$", "");
        }
    }

    public String shortUrlFor(String shortCode) {
        return baseUrl + "/" + shortCode;
    }

    /** The host of {@link #baseUrl()}, or null if it has no valid host name. */
    public @Nullable String host() {
        if (baseUrl == null) {
            return null;
        }
        try {
            return URI.create(baseUrl).getHost();
        } catch (IllegalArgumentException invalidUri) {
            return null;
        }
    }
}
