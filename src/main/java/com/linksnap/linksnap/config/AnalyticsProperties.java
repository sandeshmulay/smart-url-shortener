package com.linksnap.linksnap.config;

import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * Click analytics settings, bound from {@code app.analytics.*}.
 *
 * @param queueCapacity clicks waiting to be written at most; when the database falls this
 *                      far behind, further clicks are dropped (and logged) instead of
 *                      slowing down redirects or filling the memory
 */
@Validated
@ConfigurationProperties(prefix = "app.analytics")
public record AnalyticsProperties(

        @DefaultValue("10000")
        @Positive
        int queueCapacity

) {
}
