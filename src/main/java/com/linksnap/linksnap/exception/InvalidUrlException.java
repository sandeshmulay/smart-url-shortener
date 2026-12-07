package com.linksnap.linksnap.exception;

/**
 * The submitted URL is not an acceptable destination. The message says why.
 * Mapped to 400 Bad Request with a field error on {@code originalUrl}.
 */
public class InvalidUrlException extends InvalidFieldException {

    public static final String GENERIC_MESSAGE = "Invalid URL. Provide a valid HTTP or HTTPS URL.";

    public InvalidUrlException() {
        this(GENERIC_MESSAGE);
    }

    public InvalidUrlException(String reason) {
        super("originalUrl", reason);
    }
}
