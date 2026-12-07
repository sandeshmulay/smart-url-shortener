package com.linksnap.linksnap.dto;

import static org.assertj.core.api.Assertions.assertThat;

import com.linksnap.linksnap.service.UrlNormalizer;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import java.util.Set;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Bean validation on the request only checks presence; URL rules belong to
 * {@link UrlNormalizer} alone, so the two layers can never disagree.
 */
class CreateUrlRequestValidationTest {

    private static ValidatorFactory factory;
    private static Validator validator;

    @BeforeAll
    static void createValidator() {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void closeValidator() {
        factory.close();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   "})
    void missingUrlIsRejectedWithTheSameMessageTheNormalizerUses(String url) {
        Set<ConstraintViolation<CreateUrlRequest>> violations = validator.validate(new CreateUrlRequest(url, null, null));

        assertThat(violations).singleElement().satisfies(violation -> {
            assertThat(violation.getPropertyPath()).hasToString("originalUrl");
            assertThat(violation.getMessage()).isEqualTo(UrlNormalizer.REQUIRED);
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"HTTPS://example.com", "https://example.com/a b|{c}", "ftp://example.com", "not a url"})
    void anyPresentUrlIsLeftToTheNormalizer(String url) {
        assertThat(validator.validate(new CreateUrlRequest(url, null, null))).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"my-link", "x", "api", "has space"})
    void aliasRulesAreLeftToShortCodes(String alias) {
        assertThat(validator.validate(new CreateUrlRequest("https://example.com", alias, null))).isEmpty();
    }
}
