package com.linksnap.linksnap.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.linksnap.linksnap.exception.InvalidUrlException;
import java.net.URI;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class UrlNormalizerTest {

    // --- accepted as-is ---

    @ParameterizedTest
    @ValueSource(strings = {
            "https://example.com",
            "http://example.com/",
            "https://example.com/some/long/path?q=1&lang=en#top",
            "https://example.com:8443/x",
            "https://sub.example.co.uk/a;b=c/d'e(f)*~!$,+:@/",
            "https://example.com/already%20encoded?q=%7Cpipe%7c",
            "https://example.com/?",
            "https://example.com/#",
            "https://xn--bcher-kva.de/",
            "https://example.com./",
    })
    void keepsValidUrlsExactly(String url) {
        assertThat(normalize(url)).isEqualTo(url);
    }

    // --- normalized ---

    @ParameterizedTest
    @CsvSource(delimiterString = "=>", value = {
            "HTTPS://example.com/Path      => https://example.com/Path",
            "Http://Example.COM/CaseKept   => http://example.com/CaseKept",
            "hTtP://EXAMPLE.com:8080       => http://example.com:8080",
    })
    void lowerCasesSchemeAndHostButNotThePath(String input, String expected) {
        assertThat(normalize(input)).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource(delimiterString = "=>", value = {
            "https://example.com/a b                    => https://example.com/a%20b",
            "https://example.com/search?q=a|b           => https://example.com/search?q=a%7Cb",
            "https://example.com/{id}                   => https://example.com/%7Bid%7D",
            "https://example.com/q?filter[name]=x       => https://example.com/q?filter%5Bname%5D=x",
            "https://example.com/\"quoted\"<b>          => https://example.com/%22quoted%22%3Cb%3E",
            "https://example.com/a^b`c\\d               => https://example.com/a%5Eb%60c%5Cd",
            "https://example.com/100%                   => https://example.com/100%25",
            "https://example.com/?d=50%off              => https://example.com/?d=50%25off",
            "https://example.com/%2fkept%zz             => https://example.com/%2fkept%25zz",
            "https://example.com/p#frag#more            => https://example.com/p#frag%23more",
            "https://example.com/p?a=1?b=2#f?g/h        => https://example.com/p?a=1?b=2#f?g/h",
            "https://de.wikipedia.org/wiki/Bücher       => https://de.wikipedia.org/wiki/B%C3%BCcher",
            "https://example.com/?q=日本                 => https://example.com/?q=%E6%97%A5%E6%9C%AC",
            "https://example.com/😀                     => https://example.com/%F0%9F%98%80",
    })
    void percentEncodesCharactersThatAreNotAllowedInUrls(String input, String expected) {
        assertThat(normalize(input)).isEqualTo(expected);
    }

    @Test
    void stripsSurroundingWhitespace() {
        assertThat(normalize("  https://example.com/a b  ")).isEqualTo("https://example.com/a%20b");
    }

    @Test
    void resultIsAlwaysUsableAsARedirectLocation() {
        URI normalized = UrlNormalizer.normalize("HTTPS://Example.com/a b|{c}?x=[1] \"y\"#z z");

        assertThat(URI.create(normalized.toString())).isEqualTo(normalized);
        assertThat(normalized.getScheme()).isEqualTo("https");
        assertThat(normalized.getHost()).isEqualTo("example.com");
    }

    @Test
    void allowsMaximumLength() {
        String url = "https://example.com/" + "a".repeat(UrlNormalizer.MAX_LENGTH - 20);

        assertThat(normalize(url)).hasSize(UrlNormalizer.MAX_LENGTH);
    }

    // --- rejected, with a reason ---

    @ParameterizedTest
    @ValueSource(strings = {
            "ftp://example.com/file",
            "javascript:alert(1)",
            "mailto:someone@example.com",
            "example.com",
            "www.example.com/path",
            "//example.com",
            "https:example.com",
            "https:/example.com",
            "https//example.com",
    })
    void rejectsAnythingThatIsNotAnAbsoluteHttpUrl(String url) {
        assertRejected(url, UrlNormalizer.SCHEME);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "http://",
            "https://.",
            "https:///example.com",
            "https://exa mple.com",
            "http://my_host.local/",
            "https://example.com\\@evil.example/",
            "https://%6cocalhost/",
            "https://example.123/",
            "https://[::1/",
            "https://[::1]x/",
            "https://exa<mple.com/",
    })
    void rejectsMissingOrInvalidHosts(String url) {
        assertRejected(url, UrlNormalizer.HOST);
    }

    @Test
    void rejectsNonAsciiHostNames() {
        assertRejected("https://bücher.de/", UrlNormalizer.NON_ASCII_HOST);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "https://example.com:0/",
            "https://example.com:65536/",
            "https://example.com:99999/",
            "https://example.com:123456/",
            "https://example.com:http/",
            "https://example.com:-1/",
            "https://[::1]:x/",
    })
    void rejectsInvalidPorts(String url) {
        assertRejected(url, UrlNormalizer.PORT);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "https://example.com/a\nb",
            "https://example.com/a\rb",
            "https://exa\tmple.com/",
            "https://example.com/\u0000",
            "https://example.com/\u007f",
    })
    void rejectsControlCharacters(String url) {
        assertRejected(url, UrlNormalizer.CONTROL_CHARACTERS);
    }

    @Test
    void rejectsUrlsThatAreTooLong() {
        assertRejected("https://example.com/" + "a".repeat(UrlNormalizer.MAX_LENGTH), UrlNormalizer.TOO_LONG);
    }

    @Test
    void rejectsUrlsThatAreTooLongOnceEncoded() {
        String url = "https://example.com/" + " ".repeat(700) + "end";

        assertThat(url.length()).isLessThan(UrlNormalizer.MAX_LENGTH);
        assertRejected(url, UrlNormalizer.TOO_LONG_ONCE_ENCODED);
    }

    @Test
    void rejectsUnpairedSurrogates() {
        assertRejected("https://example.com/\uD800x", InvalidUrlException.GENERIC_MESSAGE);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   "})
    void rejectsBlank(String url) {
        assertRejected(url, UrlNormalizer.REQUIRED);
    }

    private static String normalize(String url) {
        return UrlNormalizer.normalize(url).toString();
    }

    private static void assertRejected(String url, String reason) {
        assertThatThrownBy(() -> UrlNormalizer.normalize(url))
                .isInstanceOf(InvalidUrlException.class)
                .hasMessage(reason);
    }
}
