package com.linksnap.linksnap.analytics;

import org.jspecify.annotations.Nullable;

/**
 * Looks up the country of a visitor's IP address for the click statistics. The address is
 * only used for the lookup, never stored.
 *
 * <p>Implementations must be fast, thread-safe and must never throw: when the country
 * cannot be determined, for whatever reason, the answer is null.
 */
@FunctionalInterface
public interface CountryResolver {

    /** Used when no GeoIP database is configured: every country is unknown. */
    CountryResolver NONE = ipAddress -> null;

    /**
     * @param ipAddress an IPv4 or IPv6 address literal, as the servlet container reports it
     * @return the ISO 3166-1 alpha-2 country code in upper case, such as {@code GB}, or null
     */
    @Nullable String countryCode(@Nullable String ipAddress);
}
