package com.linksnap.linksnap.exception;

/**
 * The short URL exists but its expiry time has passed. Mapped to 410 Gone.
 */
public class ShortUrlExpiredException extends RuntimeException {

    public ShortUrlExpiredException() {
        super("Short URL has expired");
    }
}
