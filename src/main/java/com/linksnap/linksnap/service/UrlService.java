
package com.linksnap.linksnap.service;

import com.linksnap.linksnap.config.AppProperties;
import com.linksnap.linksnap.dto.CreateUrlRequest;
import com.linksnap.linksnap.dto.UrlResponse;
import com.linksnap.linksnap.entity.ShortUrl;
import com.linksnap.linksnap.repository.UrlRepository;
import com.linksnap.linksnap.dto.UrlDetailsResponse;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import org.springframework.http.HttpStatus;

import java.net.URI;
import java.security.SecureRandom;

@Service
public class UrlService {

    private final UrlRepository urlRepository;

    private final AppProperties appProperties;

    private static final String CHARACTERS =
            "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";

    private static final int CODE_LENGTH = 6;

    private final SecureRandom secureRandom = new SecureRandom();

    public UrlService(UrlRepository urlRepository, AppProperties appProperties) {
        this.urlRepository = urlRepository;
        this.appProperties = appProperties;
    }

    @Transactional
    public UrlResponse createShortUrl(CreateUrlRequest request) {

        String originalUrl = request.originalUrl();

        validateUrl(originalUrl);

        String shortCode = generateUniqueShortCode();

        ShortUrl shortUrl = new ShortUrl(
                originalUrl,
                shortCode
        );

        ShortUrl savedUrl = urlRepository.save(shortUrl);

        return new UrlResponse(
                savedUrl.getOriginalUrl(),
                appProperties.shortUrlFor(savedUrl.getShortCode()),
                savedUrl.getShortCode(),
                savedUrl.getCreatedAt()
        );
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

    private ShortUrl findActiveShortUrl(String shortCode) {

        ShortUrl shortUrl = urlRepository
                .findByShortCode(shortCode)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Short URL not found"
                ));

        if (shortUrl.getExpiresAt() != null &&
                shortUrl.getExpiresAt().isBefore(
                        java.time.LocalDateTime.now())) {

            throw new ResponseStatusException(
                    HttpStatus.GONE,
                    "Short URL has expired"
            );
        }

        return shortUrl;
    }

    private String generateUniqueShortCode() {

        String shortCode;

        do {
            shortCode = generateRandomCode();
        } while (urlRepository.existsByShortCode(shortCode));

        return shortCode;
    }

    private String generateRandomCode() {

        StringBuilder code = new StringBuilder();

        for (int i = 0; i < CODE_LENGTH; i++) {

            int index = secureRandom.nextInt(
                    CHARACTERS.length()
            );

            code.append(CHARACTERS.charAt(index));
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

                throw new IllegalArgumentException();
            }

        } catch (IllegalArgumentException exception) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Invalid URL. Provide a valid HTTP or HTTPS URL."
            );
        }
    }


    @Transactional(readOnly = true)
    public UrlDetailsResponse getUrlDetails(String shortCode) {

        ShortUrl shortUrl = urlRepository
                .findByShortCode(shortCode)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Short URL not found"
                ));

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

        ShortUrl shortUrl = urlRepository
                .findByShortCode(shortCode)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Short URL not found"
                ));

        urlRepository.delete(shortUrl);
    }

}
