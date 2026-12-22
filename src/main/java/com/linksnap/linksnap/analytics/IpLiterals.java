package com.linksnap.linksnap.analytics;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * Parses IP address literals without ever touching DNS.
 *
 * <p>{@link InetAddress#getByName} resolves anything that is not a valid literal as a host
 * name, so handing it an unchecked value (a malformed forwarded address, say) could make a
 * redirect's analytics wait for DNS, or leak the value to a DNS server. Here only strict
 * dotted-quad IPv4 and bracketed IPv6 text reaches it: Java parses those itself and
 * rejects invalid ones without a lookup.
 */
final class IpLiterals {

    private static final Pattern IPV4 = Pattern.compile("(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})");

    private static final Pattern IPV6_CHARACTERS = Pattern.compile("[0-9A-Fa-f:.]+");

    private IpLiterals() {
    }

    /**
     * @param text {@code 203.0.113.9}, {@code 2001:db8::1}, {@code [2001:db8::1]} or
     *             {@code fe80::1%eth0} (the zone is ignored)
     * @return the address, or null if {@code text} is not an IP address literal
     */
    static @Nullable InetAddress parse(@Nullable String text) {
        if (text == null) {
            return null;
        }
        String address = text.strip();
        if (address.startsWith("[") && address.endsWith("]")) {
            address = address.substring(1, address.length() - 1);
        }

        Matcher ipv4 = IPV4.matcher(address);
        if (ipv4.matches()) {
            for (int group = 1; group <= 4; group++) {
                if (Integer.parseInt(ipv4.group(group)) > 255) {
                    return null;
                }
            }
            return byName(address);
        }

        int zone = address.indexOf('%');
        if (zone >= 0) {
            address = address.substring(0, zone);
        }
        if (address.indexOf(':') >= 0 && IPV6_CHARACTERS.matcher(address).matches()) {
            // brackets make Java insist on an IPv6 literal instead of falling back to DNS
            return byName("[" + address + "]");
        }
        return null;
    }

    private static @Nullable InetAddress byName(String literal) {
        try {
            return InetAddress.getByName(literal);
        } catch (UnknownHostException notALiteral) {
            return null;
        }
    }
}
