package com.linksnap.linksnap.analytics;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import org.jspecify.annotations.Nullable;

/**
 * Reduces a {@code Referer} header to the host name of the referring page. The path and
 * query are dropped: they can identify a person or carry secrets (search terms, session or
 * reset tokens, private document ids).
 */
public final class ReferrerDomains {

    /** Longest valid DNS name. */
    static final int MAX_LENGTH = 253;

    private ReferrerDomains() {
    }

    /**
     * The referrer's host in lower case, such as {@code www.google.com} for
     * {@code https://www.Google.com/search?q=...}, or null when there is no usable domain: no
     * header, a malformed URL, a URL without a host, or an IP address (only domain names are
     * kept, so no IP address is ever stored). Any scheme with a host is accepted, so Android
     * app referrers ({@code android-app://com.google.android.gm/}) keep their package name.
     */
    public static @Nullable String domainOf(@Nullable String referrer) {
        if (referrer == null || referrer.isBlank()) {
            return null;
        }
        String host;
        try {
            host = new URI(referrer.strip()).getHost();
        } catch (URISyntaxException malformed) {
            return null;
        }
        if (host == null) {
            return null;
        }
        host = host.toLowerCase(Locale.ROOT);
        if (host.endsWith(".")) {
            host = host.substring(0, host.length() - 1);
        }
        if (host.isEmpty() || host.length() > MAX_LENGTH || isIpAddress(host)) {
            return null;
        }
        return host;
    }

    /** IPv6 hosts are bracketed; an IPv4 host is all digits and dots (no TLD is numeric). */
    private static boolean isIpAddress(String host) {
        if (host.startsWith("[")) {
            return true;
        }
        String lastLabel = host.substring(host.lastIndexOf('.') + 1);
        return !lastLabel.isEmpty() && lastLabel.chars().allMatch(c -> c >= '0' && c <= '9');
    }
}
