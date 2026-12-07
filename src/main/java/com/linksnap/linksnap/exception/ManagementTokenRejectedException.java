package com.linksnap.linksnap.exception;

/**
 * A management token was sent but does not grant access to the link: it is wrong, or the
 * link predates management tokens and has none. Mapped to 403 Forbidden.
 */
public class ManagementTokenRejectedException extends RuntimeException {

    private ManagementTokenRejectedException(String message) {
        super(message);
    }

    public static ManagementTokenRejectedException wrongToken() {
        return new ManagementTokenRejectedException("Management token does not match this link");
    }

    public static ManagementTokenRejectedException linkHasNoToken() {
        return new ManagementTokenRejectedException(
                "This link was created without a management token and cannot be deleted through the API");
    }
}
