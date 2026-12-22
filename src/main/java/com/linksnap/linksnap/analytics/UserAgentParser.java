package com.linksnap.linksnap.analytics;

import org.jspecify.annotations.Nullable;

/**
 * Reduces a {@code User-Agent} header to a browser family, an operating system and a device
 * type. Only these three coarse values are stored, never the header itself, which is detailed
 * enough to help fingerprint a visitor.
 *
 * <p>Deliberately small: a handful of ordered token checks that cover the browsers people
 * actually use, instead of a full user-agent database. Order matters because user agents
 * impersonate each other: Edge, Opera and Samsung Internet also claim to be Chrome, Chrome
 * claims to be Safari, and iOS claims to be "like Mac OS X". Anything not recognised is
 * {@value #OTHER}.
 */
public final class UserAgentParser {

    public static final String OTHER = "Other";

    public static final String EDGE = "Edge";
    public static final String OPERA = "Opera";
    public static final String SAMSUNG_INTERNET = "Samsung Internet";
    public static final String FIREFOX = "Firefox";
    public static final String CHROME = "Chrome";
    public static final String INTERNET_EXPLORER = "Internet Explorer";
    public static final String SAFARI = "Safari";

    public static final String WINDOWS = "Windows";
    public static final String IOS = "iOS";
    public static final String ANDROID = "Android";
    public static final String CHROME_OS = "ChromeOS";
    public static final String MACOS = "macOS";
    public static final String LINUX = "Linux";

    public static final String DESKTOP = "Desktop";
    public static final String MOBILE = "Mobile";
    public static final String TABLET = "Tablet";

    /** The coarse description of a visitor's software that is stored with a click. */
    public record Client(String browser, String os, String deviceType) {

        static final Client UNKNOWN = new Client(OTHER, OTHER, OTHER);
    }

    private UserAgentParser() {
    }

    public static Client parse(@Nullable String userAgent) {
        if (userAgent == null || userAgent.isBlank()) {
            return Client.UNKNOWN;
        }
        String os = os(userAgent);
        return new Client(browser(userAgent), os, deviceType(userAgent, os));
    }

    private static String browser(String ua) {
        if (containsAny(ua, "Edg/", "Edge/", "EdgA/", "EdgiOS/")) {
            return EDGE;
        }
        if (containsAny(ua, "OPR/", "Opera", "OPiOS/")) {
            return OPERA;
        }
        if (ua.contains("SamsungBrowser/")) {
            return SAMSUNG_INTERNET;
        }
        if (containsAny(ua, "Firefox/", "FxiOS/")) {
            return FIREFOX;
        }
        if (containsAny(ua, "Chrome/", "CriOS/", "Chromium/")) {
            return CHROME;
        }
        if (containsAny(ua, "MSIE ", "Trident/")) {
            return INTERNET_EXPLORER;
        }
        if (ua.contains("Safari/")) {
            return SAFARI;
        }
        return OTHER;
    }

    private static String os(String ua) {
        if (ua.contains("Windows")) {
            return WINDOWS;
        }
        if (containsAny(ua, "iPhone", "iPad", "iPod")) {
            return IOS;
        }
        if (ua.contains("Android")) {
            return ANDROID;
        }
        if (ua.contains("CrOS")) {
            return CHROME_OS;
        }
        if (containsAny(ua, "Macintosh", "Mac OS X")) {
            return MACOS;
        }
        if (containsAny(ua, "Linux", "X11")) {
            return LINUX;
        }
        return OTHER;
    }

    /**
     * Android tablets are the Android devices that do not say "Mobile"; Firefox for Android
     * says "Tablet" explicitly. iPads that request desktop sites report macOS and count as
     * desktops: the header gives no way to tell them apart.
     */
    private static String deviceType(String ua, String os) {
        if (containsAny(ua, "iPad", "Tablet") || (os.equals(ANDROID) && !ua.contains("Mobile"))) {
            return TABLET;
        }
        if (containsAny(ua, "Mobi", "iPhone", "iPod", "Windows Phone")) {
            return MOBILE;
        }
        return switch (os) {
            case WINDOWS, MACOS, LINUX, CHROME_OS -> DESKTOP;
            default -> OTHER;
        };
    }

    private static boolean containsAny(String text, String... tokens) {
        for (String token : tokens) {
            if (text.contains(token)) {
                return true;
            }
        }
        return false;
    }
}
