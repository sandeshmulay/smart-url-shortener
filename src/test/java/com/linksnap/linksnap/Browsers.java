package com.linksnap.linksnap;

/**
 * User agents of real browsers for tests over HTTP. A redirect is only counted as a click
 * when it comes from a person: the JDK client's own {@code Java-http-client/21} user agent,
 * like any HTTP library's, is treated as a bot.
 */
public final class Browsers {

    public static final String CHROME_ON_WINDOWS = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

    private Browsers() {
    }
}
