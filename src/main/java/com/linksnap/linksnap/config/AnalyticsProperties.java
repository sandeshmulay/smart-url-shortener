package com.linksnap.linksnap.config;

import jakarta.validation.constraints.Positive;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * Click analytics settings, bound from {@code app.analytics.*}. The schedule of the retention
 * cleanup, {@code app.analytics.retention-cleanup-cron}, is read by its {@code @Scheduled}
 * annotation directly.
 *
 * @param queueCapacity       clicks waiting to be written at most; when the database falls
 *                            this far behind, further clicks are dropped (and logged) instead
 *                            of slowing down redirects or filling the memory
 * @param geoipDatabasePath   path of a MaxMind GeoLite2 or GeoIP2 Country or City database
 *                            ({@code .mmdb}) used to look up each click's country; blank to
 *                            record no country. A path that is set but unusable stops startup.
 * @param retentionDays       click events older than this many days are deleted by the
 *                            retention cleanup; click counts are kept
 */
@Validated
@ConfigurationProperties(prefix = "app.analytics")
public record AnalyticsProperties(

        @DefaultValue("10000")
        @Positive
        int queueCapacity,

        @Nullable
        String geoipDatabasePath,

        @DefaultValue("90")
        @Positive(message = "app.analytics.retention-days must be at least 1")
        int retentionDays

) {

    public AnalyticsProperties {
        if (retentionDays < 1) {
            // also enforced here, so constructing the record directly cannot bypass it
            throw new IllegalArgumentException("app.analytics.retention-days must be at least 1");
        }
    }

    /** Whether a GeoIP database is configured. */
    public boolean hasGeoipDatabase() {
        return geoipDatabasePath != null && !geoipDatabasePath.isBlank();
    }
}
