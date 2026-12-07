package com.linksnap.linksnap.exception;

/**
 * The submitted URL passed bean validation but is not a usable HTTP(S) URL.
 * Mapped to 400 Bad Request with a field error on {@code originalUrl}.
 */
public class InvalidUrlException extends RuntimeException {

    public InvalidUrlException() {
        super("Invalid URL. Provide a valid HTTP or HTTPS URL.");
    }
}
