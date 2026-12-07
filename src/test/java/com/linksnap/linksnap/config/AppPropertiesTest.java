package com.linksnap.linksnap.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class AppPropertiesTest {

    @ParameterizedTest
    @ValueSource(strings = {"https://lnk.example.com", "https://lnk.example.com/", "https://lnk.example.com//", " https://lnk.example.com/ "})
    void buildsShortUrlRegardlessOfTrailingSlash(String baseUrl) {
        AppProperties properties = new AppProperties(baseUrl);

        assertThat(properties.shortUrlFor("aB3xY9")).isEqualTo("https://lnk.example.com/aB3xY9");
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://example.com/s", "https://example.com/s/"})
    void keepsBasePath(String baseUrl) {
        assertThat(new AppProperties(baseUrl).shortUrlFor("aB3xY9")).isEqualTo("https://example.com/s/aB3xY9");
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://lnk.example.com", "http://lnk.example.com:8080/s/"})
    void exposesTheHost(String baseUrl) {
        assertThat(new AppProperties(baseUrl).host()).isEqualTo("lnk.example.com");
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://not_a_host", "https://exa mple.com"})
    void hostIsNullWhenTheBaseUrlHasNoValidHost(String baseUrl) {
        assertThat(new AppProperties(baseUrl).host()).isNull();
    }
}
