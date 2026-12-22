package com.linksnap.linksnap.service;

import com.linksnap.linksnap.analytics.BotDetector;
import com.linksnap.linksnap.analytics.ClickRecorder;
import com.linksnap.linksnap.analytics.ClickStatistics;
import com.linksnap.linksnap.analytics.Visit;
import com.linksnap.linksnap.config.AppProperties;
import com.linksnap.linksnap.dto.ClickStatsResponse;
import com.linksnap.linksnap.dto.CreateUrlRequest;
import com.linksnap.linksnap.dto.UrlDetailsResponse;
import com.linksnap.linksnap.dto.UrlResponse;
import com.linksnap.linksnap.entity.ShortUrl;
import com.linksnap.linksnap.exception.CustomAliasTakenException;
import com.linksnap.linksnap.exception.InvalidFieldException;
import com.linksnap.linksnap.exception.ManagementTokenRejectedException;
import com.linksnap.linksnap.exception.ManagementTokenRequiredException;
import com.linksnap.linksnap.exception.ShortUrlExpiredException;
import com.linksnap.linksnap.exception.ShortUrlNotFoundException;
import com.linksnap.linksnap.repository.UrlRepository;

import org.jspecify.annotations.Nullable;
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

    static final int MAX_CODE_ATTEMPTS = 5;

    /** SQLState for unique_violation (PostgreSQL and the SQL standard). */
    private static final String UNIQUE_VIOLATION_SQL_STATE = "23505";

    private final UrlRepository urlRepository;

    private final AppProperties appProperties;

    private final DestinationPolicy destinationPolicy;

    private final ClickRecorder clickRecorder;

    private final ClickStatistics clickStatistics;

    private final Clock clock;

    private final SecureRandom secureRandom = new SecureRandom();

    public UrlService(UrlRepository urlRepository, AppProperties appProperties,
                      DestinationPolicy destinationPolicy, ClickRecorder clickRecorder,
                      ClickStatistics clickStatistics, Clock clock) {
        this.urlRepository = urlRepository;
        this.appProperties = appProperties;
        this.destinationPolicy = destinationPolicy;
        this.clickRecorder = clickRecorder;
        this.clickStatistics = clickStatistics;
        this.clock = clock;
    }

    /**
     * Creates a short URL, under the requested custom alias or a random code. Uniqueness
     * is enforced by the database's unique index, which avoids the race of
     * check-then-insert: a taken alias is a 409, and a colliding random code is retried
     * with a new one.
     *
     * <p>A new management token is generated for the link. Only its hash is stored;
     * the token itself is in the response and cannot be retrieved again.
     *
     * <p>Intentionally not {@code @Transactional}: each {@code saveAndFlush} runs in
     * its own transaction, so a failed insert does not poison the retry.
     *
     * @throws CustomAliasTakenException if the custom alias is used by another link
     */
    public UrlResponse createShortUrl(CreateUrlRequest request) {

        URI destination = UrlNormalizer.normalize(request.originalUrl());
        destinationPolicy.check(destination);
        String customAlias = request.customAlias() == null
                ? null
                : ShortCodes.validateCustomAlias(request.customAlias());
        Instant createdAt = now();
        Instant expiresAt = request.expiresAt() == null
                ? null
                : ExpiryTimes.parse(request.expiresAt(), createdAt);

        NewLink link = new NewLink(destination.toString(), createdAt, expiresAt, ManagementTokens.generate());

        if (customAlias != null) {
            try {
                return link.save(customAlias);
            } catch (DataIntegrityViolationException exception) {
                if (isUniqueViolation(exception)) {
                    throw new CustomAliasTakenException();
                }
                throw exception;
            }
        }

        for (int attempt = 1; attempt <= MAX_CODE_ATTEMPTS; attempt++) {
            try {
                return link.save(ShortCodes.generate(secureRandom));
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

    /** A validated link waiting for its short code. */
    private final class NewLink {

        private final String originalUrl;
        private final Instant createdAt;
        private final @Nullable Instant expiresAt;
        private final String managementToken;
        private final String managementTokenHash;

        NewLink(String originalUrl, Instant createdAt, @Nullable Instant expiresAt, String managementToken) {
            this.originalUrl = originalUrl;
            this.createdAt = createdAt;
            this.expiresAt = expiresAt;
            this.managementToken = managementToken;
            this.managementTokenHash = ManagementTokens.hash(managementToken);
        }

        /** Inserts the link under {@code shortCode}; throws if the code is taken. */
        UrlResponse save(String shortCode) {

            ShortUrl shortUrl = new ShortUrl(originalUrl, shortCode, createdAt);
            shortUrl.setExpiresAt(expiresAt);
            shortUrl.setManagementTokenHash(managementTokenHash);

            ShortUrl savedUrl = urlRepository.saveAndFlush(shortUrl);

            return new UrlResponse(
                    savedUrl.getOriginalUrl(),
                    appProperties.shortUrlFor(savedUrl.getShortCode()),
                    savedUrl.getShortCode(),
                    savedUrl.getCreatedAt(),
                    savedUrl.getExpiresAt(),
                    managementToken
            );
        }
    }

    /**
     * Resolves a short code for a visit (GET). A person's visit is counted and queued for
     * the link's statistics; a bot ({@link BotDetector}) is redirected the same way but
     * leaves no trace: it is neither counted nor recorded.
     *
     * <p>Not {@code @Transactional}: the lookup and the atomic increment each commit on
     * their own, and the click is handed to the {@link ClickRecorder} only once the count
     * has been committed. Recording is asynchronous and cannot fail or slow down the
     * redirect. A link deleted between the lookup and the increment still redirects (it
     * existed when the visit arrived) but is neither counted nor recorded.
     */
    public String resolveOriginalUrlAndCountClick(String shortCode, Visit visit) {

        ShortUrl shortUrl = findActiveShortUrl(shortCode);

        if (BotDetector.isBot(visit.userAgent())) {
            return shortUrl.getOriginalUrl();
        }

        if (urlRepository.incrementClickCount(shortUrl.getId()) > 0) {
            clickRecorder.record(shortUrl.getId(), now(), visit);
        }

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

    /**
     * A PNG QR code of the link's public short URL. Needs no token: the code holds nothing
     * that the short link itself does not. Like the redirect, an expired link has none.
     *
     * @param size the {@code size} request parameter: null for 256, or 64 to 1024 pixels
     * @throws InvalidFieldException      if {@code size} is invalid (checked first)
     * @throws ShortUrlNotFoundException  if the link does not exist
     * @throws ShortUrlExpiredException   if the link has expired
     */
    @Transactional(readOnly = true)
    public byte[] getQrCode(String shortCode, @Nullable String size) {

        int pixels = QrCodes.parseSize(size);

        ShortUrl shortUrl = findActiveShortUrl(shortCode);

        return QrCodes.png(appProperties.shortUrlFor(shortUrl.getShortCode()), pixels);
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

    /**
     * Deletes a link if the caller presents its management token.
     *
     * @throws ManagementTokenRequiredException if no token was sent (checked first, before
     *                                          the link is looked up)
     * @throws ShortUrlNotFoundException        if the link does not exist
     * @throws ManagementTokenRejectedException if the token is wrong, or the link has no token
     */
    @Transactional
    public void deleteShortUrl(String shortCode, @Nullable String managementToken) {

        urlRepository.delete(findManagedShortUrl(shortCode, managementToken));
    }

    /**
     * A link's statistics for its owner, who must present its management token. Available
     * for expired links too.
     *
     * @param days the {@code days} request parameter: null for the default of 30, or 1 to 365
     * @throws ManagementTokenRequiredException if no token was sent (checked first)
     * @throws InvalidFieldException            if {@code days} is invalid (checked before the
     *                                          link is looked up)
     * @throws ShortUrlNotFoundException        if the link does not exist
     * @throws ManagementTokenRejectedException if the token is wrong, or the link has no token
     */
    @Transactional(readOnly = true)
    public ClickStatsResponse getClickStats(String shortCode, @Nullable String managementToken,
                                            @Nullable String days) {

        requireManagementToken(managementToken);
        int period = ClickStatistics.parseDays(days);

        return clickStatistics.forLink(findManagedShortUrl(shortCode, managementToken), period);
    }

    /** The link, if {@code managementToken} is its token; see {@link #deleteShortUrl}. */
    private ShortUrl findManagedShortUrl(String shortCode, @Nullable String managementToken) {

        requireManagementToken(managementToken);

        ShortUrl shortUrl = findShortUrl(shortCode);

        if (shortUrl.getManagementTokenHash() == null) {
            throw ManagementTokenRejectedException.linkHasNoToken();
        }
        if (!ManagementTokens.matches(managementToken, shortUrl.getManagementTokenHash())) {
            throw ManagementTokenRejectedException.wrongToken();
        }
        return shortUrl;
    }

    private static void requireManagementToken(@Nullable String managementToken) {

        if (managementToken == null || managementToken.isBlank()) {
            throw new ManagementTokenRequiredException();
        }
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
