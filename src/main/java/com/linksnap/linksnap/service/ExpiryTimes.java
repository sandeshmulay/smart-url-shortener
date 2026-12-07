package com.linksnap.linksnap.service;

import com.linksnap.linksnap.exception.InvalidFieldException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;

/**
 * The single place where a requested expiry time ({@code expiresAt}) is parsed and checked.
 *
 * <p>The request carries it as text so that a malformed value gets a precise error on the
 * {@code expiresAt} field instead of a generic "unreadable request". It must be an
 * ISO-8601 date-time with an offset ({@code 2026-12-31T23:59:59Z} or
 * {@code 2027-01-01T05:29:59+05:30}): without one the moment would be ambiguous.
 */
public final class ExpiryTimes {

    public static final String FIELD = "expiresAt";

    /** Upper bound: four-digit years, well inside PostgreSQL's timestamptz range. */
    static final Instant LATEST = Instant.parse("9999-12-31T23:59:59Z");

    public static final String FORMAT =
            "expiresAt must be an ISO-8601 date-time with a time zone offset, for example 2026-12-31T23:59:59Z";
    public static final String NOT_IN_FUTURE =
            "expiresAt must be in the future";
    public static final String TOO_LATE =
            "expiresAt must not be later than 9999-12-31T23:59:59Z";

    private ExpiryTimes() {
    }

    /**
     * Parses a requested expiry, truncated to microseconds (the database's precision).
     *
     * @param now the creation time; the expiry must be strictly after it
     * @throws InvalidFieldException on field {@value #FIELD} with the reason
     */
    public static Instant parse(String value, Instant now) {

        Instant expiresAt;
        try {
            expiresAt = OffsetDateTime.parse(value.strip()).toInstant().truncatedTo(ChronoUnit.MICROS);
        } catch (DateTimeParseException exception) {
            throw new InvalidFieldException(FIELD, FORMAT);
        }

        if (!expiresAt.isAfter(now)) {
            throw new InvalidFieldException(FIELD, NOT_IN_FUTURE);
        }
        if (expiresAt.isAfter(LATEST)) {
            throw new InvalidFieldException(FIELD, TOO_LATE);
        }
        return expiresAt;
    }
}
