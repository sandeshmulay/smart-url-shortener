package com.linksnap.linksnap.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.linksnap.linksnap.TestcontainersConfiguration;
import com.linksnap.linksnap.entity.ShortUrl;
import com.linksnap.linksnap.repository.UrlRepository;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;

/**
 * Checks the assumption behind the retry in {@link UrlService#createShortUrl}: a duplicate
 * short code inserted into real PostgreSQL surfaces as a unique violation we can recognise.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
class ShortCodeUniquenessIntegrationTest {

    @Autowired
    private UrlRepository urlRepository;

    @Test
    void duplicateShortCodeIsDetectedAsUniqueViolation() {
        urlRepository.saveAndFlush(new ShortUrl("https://example.com/a", "dup001", Instant.now()));

        assertThatThrownBy(() -> urlRepository.saveAndFlush(new ShortUrl("https://example.com/b", "dup001", Instant.now())))
                .isInstanceOfSatisfying(DataIntegrityViolationException.class,
                        exception -> assertThat(UrlService.isUniqueViolation(exception)).isTrue());
    }
}
