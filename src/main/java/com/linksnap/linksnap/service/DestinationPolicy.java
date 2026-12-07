package com.linksnap.linksnap.service;

import com.linksnap.linksnap.config.AppProperties;
import com.linksnap.linksnap.exception.InvalidUrlException;
import java.net.URI;
import java.util.Locale;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Decides which destinations a public short link may point to. Runs on URLs that
 * {@link UrlNormalizer} has already validated and normalized.
 *
 * <p>A public shortener must not become a way to send visitors (or link-preview bots
 * that follow links) to addresses inside their own network or cloud, to hide
 * credentials in a URL, or to loop back to itself. Rejected, each with its own reason:
 * <ul>
 *   <li>user info, such as {@code https://user:pass@host} or
 *       {@code https://trusted.example@evil.example}</li>
 *   <li>IP literals of any kind, which also covers private, loopback, link-local and
 *       metadata addresses (127.x, 10.x, 172.16-31.x, 192.168.x, 169.254.169.254, ::1, fe80::,
 *       IPv4-mapped IPv6) and the numeric forms browsers read as IPv4, such as
 *       {@code 2130706433} or {@code 0x7f.1}</li>
 *   <li>local and private host names: {@code localhost} and {@code *.localhost},
 *       single-label names such as {@code intranet} or {@code metadata} (resolved through
 *       the visitor's local search domain), and private-use suffixes such as
 *       {@code .local}, {@code .internal} ({@code metadata.google.internal}) and
 *       {@code .home.arpa}</li>
 *   <li>this shortener's own host, from {@code app.base-url}</li>
 * </ul>
 *
 * <p>Host names are not resolved through DNS, so a public name that resolves to a private
 * address is not caught here: resolving at creation time would be slow and is defeated by
 * DNS rebinding anyway.
 */
@Component
public class DestinationPolicy {

    public static final String USER_INFO =
            "URL must not contain a user name or password (user@host)";
    public static final String IP_ADDRESS =
            "URL must use a domain name, not an IP address";
    public static final String PRIVATE_HOST =
            "URL must not point to localhost, a private network name or a cloud metadata service";
    public static final String OWN_DOMAIN_PREFIX =
            "URL must not point to this link shortener: ";

    /**
     * Suffixes reserved for local or private use, or never delegated in the public DNS
     * (RFC 6761, RFC 6762, RFC 8375, ICANN's .internal, and common de-facto LAN names).
     */
    private static final Set<String> PRIVATE_SUFFIXES = Set.of(
            "localhost", "localdomain", "local", "internal", "home.arpa",
            "lan", "intranet", "corp", "home", "private");

    private final String ownHost;

    public DestinationPolicy(AppProperties appProperties) {
        String host = appProperties.host();
        if (host == null) {
            throw new IllegalStateException(
                    "app.base-url must contain a valid host name so links to this shortener can be refused");
        }
        this.ownHost = canonicalHost(host);
    }

    /**
     * @throws InvalidUrlException with the reason if the destination is not allowed
     */
    public void check(URI destination) {

        if (destination.getRawUserInfo() != null) {
            throw new InvalidUrlException(USER_INFO);
        }

        String host = canonicalHost(destination.getHost());

        if (isIpLiteral(host)) {
            throw new InvalidUrlException(IP_ADDRESS);
        }
        if (isPrivateName(host)) {
            throw new InvalidUrlException(PRIVATE_HOST);
        }
        if (host.equals(ownHost)) {
            throw new InvalidUrlException(OWN_DOMAIN_PREFIX + ownHost);
        }
    }

    /** Lower case, without the trailing dot of a fully qualified name ({@code localhost.}). */
    private static String canonicalHost(String host) {
        String lowerCase = host.toLowerCase(Locale.ROOT);
        return lowerCase.endsWith(".") ? lowerCase.substring(0, lowerCase.length() - 1) : lowerCase;
    }

    /**
     * IPv6 literals are bracketed. For IPv4 this follows the WHATWG URL standard that
     * browsers implement: a host whose last label is a number (decimal, or hex with
     * {@code 0x}) is parsed as an IPv4 address, so {@code 127.0.0.1}, {@code 127.1},
     * {@code 2130706433} and {@code 0x7f.0.0.1} all mean 127.0.0.1. No real TLD is numeric.
     */
    private static boolean isIpLiteral(String host) {

        if (host.startsWith("[")) {
            return true;
        }
        String lastLabel = host.substring(host.lastIndexOf('.') + 1);
        if (lastLabel.isEmpty()) {
            return false;
        }
        if (lastLabel.chars().allMatch(c -> c >= '0' && c <= '9')) {
            return true;
        }
        return lastLabel.startsWith("0x")
                && lastLabel.chars().skip(2).allMatch(c -> Character.digit(c, 16) >= 0);
    }

    private static boolean isPrivateName(String host) {

        if (!host.contains(".")) {
            return true; // localhost, intranet, metadata, ...
        }
        for (String suffix : PRIVATE_SUFFIXES) {
            if (host.equals(suffix) || host.endsWith("." + suffix)) {
                return true;
            }
        }
        return false;
    }
}
