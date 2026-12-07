package com.linksnap.linksnap.ratelimit;

/**
 * Turns a client address into a rate-limit key.
 *
 * <p>An IPv4 address is its own key. IPv6 clients are limited per /64 network: a single
 * subscriber or server is normally given a whole /64 and can pick any of its 2^64
 * addresses, so limiting individual IPv6 addresses would not limit anyone.
 */
public final class ClientKeys {

    private ClientKeys() {
    }

    public static String forAddress(String remoteAddress) {

        if (remoteAddress == null || remoteAddress.isBlank()) {
            return "unknown";
        }
        String address = remoteAddress.strip();
        if (address.indexOf(':') < 0 || address.indexOf('.') >= 0) {
            // IPv4, or IPv6 with an embedded IPv4 address (::ffff:192.0.2.1): keep it whole
            return address;
        }

        int[] groups = parseIpv6(address);
        if (groups == null) {
            return address;
        }
        return String.format("%x:%x:%x:%x::/64", groups[0], groups[1], groups[2], groups[3]);
    }

    /**
     * The eight 16-bit groups of an IPv6 address such as {@code 2001:db8::1} or
     * {@code [fe80::1%eth0]}, or null if it is not one. Pure parsing, never a DNS lookup.
     */
    static int[] parseIpv6(String address) {

        String text = address;
        if (text.startsWith("[") && text.endsWith("]")) {
            text = text.substring(1, text.length() - 1);
        }
        int zone = text.indexOf('%');
        if (zone >= 0) {
            text = text.substring(0, zone);
        }

        int compression = text.indexOf("::");
        if (compression != text.lastIndexOf("::")) {
            return null;
        }
        String[] head;
        String[] tail;
        if (compression >= 0) {
            head = splitGroups(text.substring(0, compression));
            tail = splitGroups(text.substring(compression + 2));
        } else {
            head = splitGroups(text);
            tail = new String[0];
        }
        if (head == null || tail == null) {
            return null;
        }
        int missing = 8 - head.length - tail.length;
        if (compression >= 0 ? missing < 1 : missing != 0) {
            return null;
        }

        int[] groups = new int[8];
        for (int i = 0; i < head.length; i++) {
            groups[i] = parseGroup(head[i]);
        }
        for (int i = 0; i < tail.length; i++) {
            groups[8 - tail.length + i] = parseGroup(tail[i]);
        }
        for (int group : groups) {
            if (group < 0) {
                return null;
            }
        }
        return groups;
    }

    private static String[] splitGroups(String text) {
        if (text.isEmpty()) {
            return new String[0];
        }
        String[] parts = text.split(":", -1);
        return parts.length > 8 ? null : parts;
    }

    /** A group of 1 to 4 hex digits, or -1. */
    private static int parseGroup(String group) {
        if (group.isEmpty() || group.length() > 4) {
            return -1;
        }
        int value = 0;
        for (int i = 0; i < group.length(); i++) {
            int digit = Character.digit(group.charAt(i), 16);
            if (digit < 0) {
                return -1;
            }
            value = value * 16 + digit;
        }
        return value;
    }
}
