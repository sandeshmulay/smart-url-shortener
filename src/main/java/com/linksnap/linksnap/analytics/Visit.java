package com.linksnap.linksnap.analytics;

import org.jspecify.annotations.Nullable;

/**
 * What a redirect request tells us about the visitor, copied out of the request on the
 * request thread (the request object must not be used once the response is sent).
 *
 * <p>{@code clientAddress} is kept in memory only, to look up a country; it is never stored
 * or logged. The full referrer URL is reduced to its domain before anything is stored. So
 * that neither can reach a log by accident, {@link #toString()} shows only the user agent.
 *
 * @param userAgent     the {@code User-Agent} header, or null
 * @param referrer      the {@code Referer} header, or null
 * @param clientAddress the client's IP address as the servlet container reports it, or null
 */
public record Visit(@Nullable String userAgent, @Nullable String referrer, @Nullable String clientAddress) {

    @Override
    public String toString() {
        return "Visit[userAgent=" + userAgent + "]";
    }
}
