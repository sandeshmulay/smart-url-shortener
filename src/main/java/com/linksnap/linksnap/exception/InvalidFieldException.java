package com.linksnap.linksnap.exception;

/**
 * A request field has an unacceptable value; the message says why. Mapped to 400 Bad
 * Request with an {@code errors} entry for the field, the same shape as bean-validation
 * failures.
 */
public class InvalidFieldException extends RuntimeException {

    private final String field;

    public InvalidFieldException(String field, String message) {
        super(message);
        this.field = field;
    }

    public String getField() {
        return field;
    }
}
