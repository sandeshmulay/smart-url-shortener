package com.linksnap.linksnap.exception;

/**
 * A request that needs the link's management token did not send one.
 * Mapped to 401 Unauthorized.
 */
public class ManagementTokenRequiredException extends RuntimeException {

    public ManagementTokenRequiredException() {
        super("Management token required: send it in the X-Management-Token header");
    }
}
