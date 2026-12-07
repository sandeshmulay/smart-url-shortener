package com.linksnap.linksnap.service;

import com.linksnap.linksnap.exception.InvalidUrlException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The single source of truth for what a destination URL must look like, and the form it
 * is stored and redirected to. The request DTO only checks that a URL was sent.
 *
 * <p><b>Accepted and normalized:</b> absolute {@code http} and {@code https} URLs with a
 * host. The scheme may be written in any case ({@code HTTPS://}); scheme and host are
 * stored in lower case. Characters that are not allowed in a URL but that people paste
 * anyway (space, {@code | { } " < > ^ `} and {@code \}, {@code [ ]} outside the host,
 * non-ASCII letters, a {@code %} not followed by two hex digits, a second {@code #}) are
 * percent-encoded as UTF-8 in the path, query and fragment, which is what browsers send for
 * them, so the link leads where a browser would have gone. Existing {@code %XX} escapes are
 * kept exactly as they are, so nothing is double-encoded.
 *
 * <p><b>Rejected rather than repaired</b>, because there is no single safe reading of them:
 * control characters (tabs and line breaks included), anything unusual in the host part
 * (spaces, backslashes, underscores, {@code %}), non-ASCII host names (they must be sent in
 * their {@code xn--} form), invalid ports, and anything {@link URI} cannot parse after
 * encoding. Whatever is returned is a valid {@link URI}, so the redirect's
 * {@code Location} header can always be built from it.
 */
public final class UrlNormalizer {

    public static final int MAX_LENGTH = 2048;

    public static final String REQUIRED =
            "Original URL is required";
    public static final String TOO_LONG =
            "URL must not exceed " + MAX_LENGTH + " characters";
    public static final String TOO_LONG_ONCE_ENCODED =
            "URL must not exceed " + MAX_LENGTH + " characters once special characters are percent-encoded";
    public static final String CONTROL_CHARACTERS =
            "URL must not contain control characters such as tabs or line breaks";
    public static final String SCHEME =
            "URL must start with http:// or https://";
    public static final String HOST =
            "URL must include a valid host name, such as example.com";
    public static final String NON_ASCII_HOST =
            "Internationalized domain names must be given in their ASCII (xn--) form";
    public static final String PORT =
            "URL port must be a number between 1 and 65535";

    private static final Pattern SCHEME_PREFIX = Pattern.compile("^([A-Za-z][A-Za-z0-9+.-]*):");

    // Character classes from RFC 3986
    private static final String UNRESERVED =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~";
    private static final String SUB_DELIMS = "!$&'()*+,;=";
    private static final String PATH_CHARS = UNRESERVED + SUB_DELIMS + ":@/";
    private static final String QUERY_OR_FRAGMENT_CHARS = PATH_CHARS + "?";
    /** userinfo, host (including IPv6 brackets) and port; percent signs are left for URI to judge. */
    private static final String AUTHORITY_CHARS = UNRESERVED + SUB_DELIMS + ":@[]%";

    private static final char[] HEX_DIGITS = "0123456789ABCDEF".toCharArray();

    private UrlNormalizer() {
    }

    /**
     * Validates a destination URL and returns its normal form.
     *
     * @throws InvalidUrlException with a client-facing reason if the URL is not acceptable
     */
    public static URI normalize(String rawUrl) {

        String url = rawUrl == null ? "" : rawUrl.strip();

        if (url.isEmpty()) {
            throw new InvalidUrlException(REQUIRED);
        }
        if (url.length() > MAX_LENGTH) {
            throw new InvalidUrlException(TOO_LONG);
        }
        if (url.chars().anyMatch(c -> c < 0x20 || c == 0x7F)) {
            throw new InvalidUrlException(CONTROL_CHARACTERS);
        }

        Matcher scheme = SCHEME_PREFIX.matcher(url);
        if (!scheme.lookingAt() || !url.startsWith("//", scheme.end())) {
            throw new InvalidUrlException(SCHEME);
        }
        String schemeName = scheme.group(1).toLowerCase(Locale.ROOT);
        if (!schemeName.equals("http") && !schemeName.equals("https")) {
            throw new InvalidUrlException(SCHEME);
        }

        String afterScheme = url.substring(scheme.end() + 2);
        int authorityEnd = indexOfAny(afterScheme, "/?#");
        String authority = normalizeAuthority(afterScheme.substring(0, authorityEnd));
        String rest = afterScheme.substring(authorityEnd);

        String fragment = null;
        int hash = rest.indexOf('#');
        if (hash >= 0) {
            fragment = rest.substring(hash + 1);
            rest = rest.substring(0, hash);
        }
        String query = null;
        int question = rest.indexOf('?');
        if (question >= 0) {
            query = rest.substring(question + 1);
            rest = rest.substring(0, question);
        }

        StringBuilder normalized = new StringBuilder(url.length() + 16)
                .append(schemeName).append("://").append(authority)
                .append(encode(rest, PATH_CHARS));
        if (query != null) {
            normalized.append('?').append(encode(query, QUERY_OR_FRAGMENT_CHARS));
        }
        if (fragment != null) {
            normalized.append('#').append(encode(fragment, QUERY_OR_FRAGMENT_CHARS));
        }

        if (normalized.length() > MAX_LENGTH) {
            throw new InvalidUrlException(TOO_LONG_ONCE_ENCODED);
        }

        URI uri;
        try {
            uri = new URI(normalized.toString());
        } catch (URISyntaxException exception) {
            throw new InvalidUrlException(InvalidUrlException.GENERIC_MESSAGE);
        }
        if (uri.getHost() == null) {
            // URI found no server-based authority: the host is not a valid name or IP address
            throw new InvalidUrlException(HOST);
        }
        return uri;
    }

    /** Checks the authority's characters and port, and lower-cases its host. */
    private static String normalizeAuthority(String authority) {

        int at = authority.lastIndexOf('@');
        String userInfoAndAt = authority.substring(0, at + 1);
        String hostAndPort = authority.substring(at + 1);

        if (hostAndPort.chars().anyMatch(c -> c > 0x7F)) {
            throw new InvalidUrlException(NON_ASCII_HOST);
        }
        if (hostAndPort.isEmpty() || authority.chars().anyMatch(c -> AUTHORITY_CHARS.indexOf(c) < 0)) {
            throw new InvalidUrlException(HOST);
        }

        int portSeparator;
        if (hostAndPort.startsWith("[")) {
            // IPv6 literal: [address] or [address]:port
            int close = hostAndPort.indexOf(']');
            if (close < 0 || (close + 1 < hostAndPort.length() && hostAndPort.charAt(close + 1) != ':')) {
                throw new InvalidUrlException(HOST);
            }
            portSeparator = close + 1 < hostAndPort.length() ? close + 1 : -1;
        } else {
            portSeparator = hostAndPort.indexOf(':');
        }
        if (portSeparator >= 0) {
            validatePort(hostAndPort.substring(portSeparator + 1));
        }

        return userInfoAndAt + hostAndPort.toLowerCase(Locale.ROOT);
    }

    /** An empty port ({@code example.com:}) means the default port, as in browsers. */
    private static void validatePort(String port) {

        if (port.isEmpty()) {
            return;
        }
        if (port.length() > 5 || !port.chars().allMatch(c -> c >= '0' && c <= '9')) {
            throw new InvalidUrlException(PORT);
        }
        int number = Integer.parseInt(port);
        if (number < 1 || number > 65535) {
            throw new InvalidUrlException(PORT);
        }
    }

    /**
     * Percent-encodes every character of {@code part} that is not in {@code allowed}, as
     * UTF-8. A {@code %} followed by two hex digits is an existing escape and is kept.
     */
    private static String encode(String part, String allowed) {

        StringBuilder encoded = new StringBuilder(part.length());

        for (int i = 0; i < part.length(); ) {
            int codePoint = part.codePointAt(i);
            int width = Character.charCount(codePoint);

            if (codePoint == '%' && i + 2 < part.length() && isHex(part.charAt(i + 1)) && isHex(part.charAt(i + 2))) {
                encoded.append(part, i, i + 3);
                i += 3;
                continue;
            }
            if (codePoint >= Character.MIN_SURROGATE && codePoint <= Character.MAX_SURROGATE) {
                // an unpaired UTF-16 surrogate is not a character and has no UTF-8 encoding
                throw new InvalidUrlException(InvalidUrlException.GENERIC_MESSAGE);
            }
            if (codePoint < 0x80 && allowed.indexOf(codePoint) >= 0) {
                encoded.append((char) codePoint);
            } else {
                for (byte b : new String(Character.toChars(codePoint)).getBytes(StandardCharsets.UTF_8)) {
                    encoded.append('%').append(HEX_DIGITS[(b >> 4) & 0xF]).append(HEX_DIGITS[b & 0xF]);
                }
            }
            i += width;
        }

        return encoded.toString();
    }

    private static boolean isHex(char c) {
        return (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
    }

    private static int indexOfAny(String text, String characters) {
        for (int i = 0; i < text.length(); i++) {
            if (characters.indexOf(text.charAt(i)) >= 0) {
                return i;
            }
        }
        return text.length();
    }
}
