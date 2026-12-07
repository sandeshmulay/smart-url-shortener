package com.linksnap.linksnap.service;

import com.linksnap.linksnap.config.AppProperties;
import com.linksnap.linksnap.dto.CreateUrlRequest;
import com.linksnap.linksnap.dto.UrlDetailsResponse;
import com.linksnap.linksnap.dto.UrlResponse;
import com.linksnap.linksnap.entity.ShortUrl;
import com.linksnap.linksnap.exception.InvalidUrlException;
import com.linksnap.linksnap.exception.ShortUrlExpiredException;
import com.linksnap.linksnap.exception.ShortUrlNotFoundException;
import com.linksnap.linksnap.repository.UrlRepository;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.security.SecureRandom;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

@Service
public class UrlService {

    private static final Logger log = LoggerFactory.getLogger(UrlService.class);

    private static final String CHARACTERS =
            "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";

    private static final int CODE_LENGTH = 6;

    static final int MAX_CODE_ATTEMPTS = 5;

    /** SQLState for unique_violation (PostgreSQL and the SQL standard). */
    private static final String UNIQUE_VIOLATION_SQL_STATE = "23505";

    private final UrlRepository urlRepository;

    private final AppProperties appProperties;

    private final Clock clock;

    private final SecureRandom secureRandom = new SecureRandom();

    public UrlService(UrlRepository urlRepository, AppProperties appProperties, Clock clock) {
        this.urlRepository = urlRepository;
        this.appProperties = appProperties;
        this.clock = clock;
    }

    /**
     * Creates a short URL with a random code. Uniqueness is enforced by the
     * database's unique index: on a collision the insert fails and is retried with
     * a new code. This avoids the race of check-then-insert.
     *
     * <p>Intentionally not {@code @Transactional}: each {@code saveAndFlush} runs in
     * its own transaction, so a failed insert does not poison the retry.
     */
    public UrlResponse createShortUrl(CreateUrlRequest request) {

        String originalUrl = request.originalUrl();

        validateUrl(originalUrl);

        Instant createdAt = now();

        for (int attempt = 1; attempt <= MAX_CODE_ATTEMPTS; attempt++) {
            try {
                ShortUrl savedUrl = urlRepository.saveAndFlush(
                        new ShortUrl(originalUrl, generateRandomCode(), createdAt)
                );

                return new UrlResponse(
                        savedUrl.getOriginalUrl(),
                        appProperties.shortUrlFor(savedUrl.getShortCode()),
                        savedUrl.getShortCode(),
                        savedUrl.getCreatedAt()
                );

            } catch (DataIntegrityViolationException exception) {
                if (!isUniqueViolation(exception)) {
                    throw exception;
                }
                log.warn("Short code collision on attempt {} of {}, retrying with a new code",
                        attempt, MAX_CODE_ATTEMPTS);
            }
        }

        throw new IllegalStateException(
                "Could not generate a unique short code after " + MAX_CODE_ATTEMPTS + " attempts");
    }

    /**
     * Resolves a short code for a real visit (GET) and counts the click.
     */
    @Transactional
    public String resolveOriginalUrlAndCountClick(String shortCode) {

        ShortUrl shortUrl = findActiveShortUrl(shortCode);

        urlRepository.incrementClickCount(shortUrl.getId());

        return shortUrl.getOriginalUrl();
    }

    /**
     * Resolves a short code without side effects, for requests that must not
     * count as clicks (HEAD).
     */
    @Transactional(readOnly = true)
    public String resolveOriginalUrl(String shortCode) {

        return findActiveShortUrl(shortCode).getOriginalUrl();
    }

    @Transactional(readOnly = true)
    public UrlDetailsResponse getUrlDetails(String shortCode) {

        ShortUrl shortUrl = findShortUrl(shortCode);

        return new UrlDetailsResponse(
                shortUrl.getId(),
                shortUrl.getOriginalUrl(),
                shortUrl.getShortCode(),
                appProperties.shortUrlFor(shortUrl.getShortCode()),
                shortUrl.getCreatedAt(),
                shortUrl.getExpiresAt(),
                shortUrl.getClickCount()
        );
    }

    @Transactional
    public void deleteShortUrl(String shortCode) {

        urlRepository.delete(findShortUrl(shortCode));
    }

    private ShortUrl findShortUrl(String shortCode) {

        return urlRepository
                .findByShortCode(shortCode)
                .orElseThrow(ShortUrlNotFoundException::new);
    }

    private ShortUrl findActiveShortUrl(String shortCode) {

        ShortUrl shortUrl = findShortUrl(shortCode);

        if (shortUrl.isExpiredAt(now())) {
            throw new ShortUrlExpiredException();
        }

        return shortUrl;
    }

    /**
     * Current time at PostgreSQL's microsecond precision, so values returned to clients
     * match what is stored and later read back.
     */
    private Instant now() {

        return Instant.now(clock).truncatedTo(ChronoUnit.MICROS);
    }

    private String generateRandomCode() {

        StringBuilder code = new StringBuilder(CODE_LENGTH);

        for (int i = 0; i < CODE_LENGTH; i++) {
            code.append(CHARACTERS.charAt(secureRandom.nextInt(CHARACTERS.length())));
        }

        return code.toString();
    }

    private void validateUrl(String url) {

        try {
            URI uri = URI.create(url);

            String scheme = uri.getScheme();

            if (scheme == null ||
                    (!scheme.equalsIgnoreCase("http") &&
                            !scheme.equalsIgnoreCase("https")) ||
                    uri.getHost() == null) {

                throw new InvalidUrlException();
            }

        } catch (IllegalArgumentException exception) {

            throw new InvalidUrlException();
        }
    }

    static boolean isUniqueViolation(DataIntegrityViolationException exception) {

        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLException sqlException
                    && UNIQUE_VIOLATION_SQL_STATE.equals(sqlException.getSQLState())) {
                return true;
            }
        }

        return false;
    }
}
