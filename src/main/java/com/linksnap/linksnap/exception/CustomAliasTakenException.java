package com.linksnap.linksnap.exception;

/**
 * The requested custom alias is already used by another link. Mapped to 409 Conflict.
 */
public class CustomAliasTakenException extends RuntimeException {

    public CustomAliasTakenException() {
        super("Custom alias is already taken");
    }
}
