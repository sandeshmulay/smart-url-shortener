package com.linksnap.linksnap.analytics;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class ReferrerDomainsTest {

    @ParameterizedTest
    @CsvSource(delimiterString = "=>", value = {
            "https://www.google.com/                                 => www.google.com",
            "https://www.Google.COM/search?q=private+medical+question => www.google.com",
            "http://news.example.org:8080/a/b?token=secret#frag      => news.example.org",
            "https://user:password@example.com/path                  => example.com",
            "https://example.com./                                   => example.com",
            "android-app://com.google.android.gm/                    => com.google.android.gm",
            "  https://t.co/abc                                      => t.co",
    })
    void keepsOnlyTheHostName(String referrer, String domain) {
        assertThat(ReferrerDomains.domainOf(referrer)).isEqualTo(domain);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            " ",
            "not a url",
            "/relative/path",
            "about:blank",
            "javascript:alert(1)",
            "https://exa mple.com/",
            "http://192.168.1.10/intranet",
            "http://203.0.113.9:8080/",
            "http://[2001:db8::1]/",
    })
    void unusableOrIpAddressReferrerIsNull(String referrer) {
        assertThat(ReferrerDomains.domainOf(referrer)).isNull();
    }

    @Test
    void overlongHostIsNull() {
        String host = ("a".repeat(60) + ".").repeat(5) + "com"; // 308 characters

        assertThat(ReferrerDomains.domainOf("https://" + host + "/")).isNull();
    }
}
