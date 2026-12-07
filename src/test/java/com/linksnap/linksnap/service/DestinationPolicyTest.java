package com.linksnap.linksnap.service;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.linksnap.linksnap.config.AppProperties;
import com.linksnap.linksnap.exception.InvalidUrlException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Runs URLs through the same steps as link creation: {@link UrlNormalizer} first, then
 * {@link DestinationPolicy}, with {@code app.base-url = https://lnk.test}.
 */
class DestinationPolicyTest {

    private final DestinationPolicy policy = new DestinationPolicy(new AppProperties("https://lnk.test"));

    @ParameterizedTest
    @ValueSource(strings = {
            "https://example.com/",
            "https://sub.example.co.uk/path?q=1",
            "https://example.com./",
            "https://example.com:8443/",
            "https://localhost.example.com/",
            "https://internal.example.com/",
            "https://my-local.com/",
            "https://123.example.com/",
            "https://1password.com/",
            "https://example.com/redirect?to=http://127.0.0.1/",
            "https://example.com/@user",
            "https://www.lnk.test.example.com/",
            "https://xn--bcher-kva.de/",
    })
    void allowsPublicDomainNames(String url) {
        assertThatCode(() -> check(url)).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "https://user@example.com/",
            "https://user:password@example.com/",
            "https://@example.com/",
            "https://example.com@evil.example/",
            "https://user:pass@127.0.0.1/",
    })
    void rejectsUserInfo(String url) {
        assertRejected(url, DestinationPolicy.USER_INFO);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            // loopback, private, link-local, metadata, unspecified
            "http://127.0.0.1/",
            "http://127.255.255.254:8080/admin",
            "http://10.0.0.1/",
            "http://172.16.0.1/",
            "http://192.168.1.1/",
            "http://169.254.169.254/latest/meta-data/",
            "http://100.100.100.200/",
            "http://0.0.0.0/",
            // public IP literals are refused too
            "http://8.8.8.8/",
            "http://1.1.1.1:443/",
            // IPv6
            "http://[::1]/",
            "http://[::]/",
            "http://[0:0:0:0:0:0:0:1]/",
            "http://[::ffff:127.0.0.1]/",
            "http://[::ffff:7f00:1]/",
            "http://[fe80::1]/",
            "http://[fd00:ec2::254]/",
            "http://[2001:4860:4860::8888]/",
            // forms browsers read as IPv4
            "http://2130706433/",
            "HTTP://127.0.0.1:80/",
    })
    void rejectsIpLiterals(String url) {
        assertRejected(url, DestinationPolicy.IP_ADDRESS);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "http://localhost/",
            "http://LOCALHOST:8080/",
            "http://localhost./",
            "http://app.localhost/",
            "http://localhost.localdomain/",
            "http://printer.local/",
            "http://metadata.google.internal/computeMetadata/v1/",
            "http://instance-data.ec2.internal/",
            "http://metadata/",
            "http://intranet/",
            "http://nas.home.arpa/",
            "http://router.lan/",
            "http://wiki.corp/",
    })
    void rejectsLocalAndPrivateHostNames(String url) {
        assertRejected(url, DestinationPolicy.PRIVATE_HOST);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "https://lnk.test/aB3xY9",
            "http://LNK.test:8080/x",
            "https://lnk.test./aB3xY9",
            "https://lnk.test",
    })
    void rejectsLinksToThisShortener(String url) {
        assertRejected(url, "URL must not point to this link shortener: lnk.test");
    }

    @ParameterizedTest
    @ValueSource(strings = {"http://127.1/", "http://127.0.0.1./", "http://0x7f.0.0.1/", "http://0177.0.0.1/", "http://0x7f000001/",
            "http://%31%32%37.0.0.1/", "http://１２７.0.0.1/", "http://[::1/"})
    void otherIpv4SpellingsAreRejectedToo(String url) {
        // Most are not valid hosts for java.net.URI, so UrlNormalizer rejects them first
        // (invalid or non-ASCII host); the rest reach the IP rule. Either way: refused.
        assertThatThrownBy(() -> check(url)).isInstanceOf(InvalidUrlException.class);
    }

    @Test
    void baseUrlWithoutAValidHostIsAConfigurationError() {
        assertThatThrownBy(() -> new DestinationPolicy(new AppProperties("https://not_a_host")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("app.base-url");
    }

    private void check(String url) {
        policy.check(UrlNormalizer.normalize(url));
    }

    private void assertRejected(String url, String reason) {
        assertThatThrownBy(() -> check(url))
                .isInstanceOf(InvalidUrlException.class)
                .hasMessage(reason);
    }
}
