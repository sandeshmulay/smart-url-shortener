package com.linksnap.linksnap.exception;

/**
 * No short URL exists for the requested code. Mapped to 404 Not Found.
 */
public class ShortUrlNotFoundException extends RuntimeException {

    public ShortUrlNotFoundException() {
        super("Short URL not found");
    }
}
