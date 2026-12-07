package com.linksnap.linksnap.config;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * Limits on link creation ({@code POST /api/urls}) per client IP, bound from
 * {@code app.rate-limit.create-links.*}.
 *
 * @param enabled           whether the limit applies at all
 * @param capacity          links a client may create in a burst
 * @param refillPeriod      time in which the full allowance refills, continuously
 *                          (default: 10 per minute, so one more every 6 seconds)
 * @param maxTrackedClients clients held in memory at once; beyond it, new clients are
 *                          refused until idle ones expire
 */
@Validated
@ConfigurationProperties(prefix = "app.rate-limit.create-links")
public record RateLimitProperties(

        @DefaultValue("true")
        boolean enabled,

        @DefaultValue("10")
        @Positive
        int capacity,

        @DefaultValue("1m")
        @NotNull
        Duration refillPeriod,

        @DefaultValue("100000")
        @Positive
        int maxTrackedClients

) {

    public RateLimitProperties {
        if (refillPeriod != null && (refillPeriod.isZero() || refillPeriod.isNegative())) {
            throw new IllegalArgumentException("app.rate-limit.create-links.refill-period must be positive");
        }
    }
}
