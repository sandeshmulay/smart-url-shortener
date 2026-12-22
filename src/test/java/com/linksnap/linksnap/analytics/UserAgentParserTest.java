package com.linksnap.linksnap.analytics;

import static org.assertj.core.api.Assertions.assertThat;

import com.linksnap.linksnap.analytics.UserAgentParser.Client;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class UserAgentParserTest {

    @ParameterizedTest(name = "{1} on {2} ({3})")
    @CsvSource(delimiter = '|', value = {
            // Desktop
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
                    + "                                                                  | Chrome            | Windows  | Desktop",
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36 Edg/131.0.2903.86"
                    + "                                                                  | Edge              | Windows  | Desktop",
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36 OPR/116.0.0.0"
                    + "                                                                  | Opera             | Windows  | Desktop",
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:133.0) Gecko/20100101 Firefox/133.0"
                    + "                                                                  | Firefox           | Windows  | Desktop",
            "Mozilla/5.0 (Windows NT 10.0; WOW64; Trident/7.0; rv:11.0) like Gecko"
                    + "                                                                  | Internet Explorer | Windows  | Desktop",
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.1 Safari/605.1.15"
                    + "                                                                  | Safari            | macOS    | Desktop",
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
                    + "                                                                  | Chrome            | macOS    | Desktop",
            "Mozilla/5.0 (X11; Linux x86_64; rv:133.0) Gecko/20100101 Firefox/133.0"
                    + "                                                                  | Firefox           | Linux    | Desktop",
            "Mozilla/5.0 (X11; CrOS x86_64 14541.0.0) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
                    + "                                                                  | Chrome            | ChromeOS | Desktop",
            // Phones
            "Mozilla/5.0 (iPhone; CPU iPhone OS 18_1 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.1 Mobile/15E148 Safari/604.1"
                    + "                                                                  | Safari            | iOS      | Mobile",
            "Mozilla/5.0 (iPhone; CPU iPhone OS 18_1 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) CriOS/131.0.6778.73 Mobile/15E148 Safari/604.1"
                    + "                                                                  | Chrome            | iOS      | Mobile",
            "Mozilla/5.0 (iPhone; CPU iPhone OS 18_1 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) FxiOS/133.0 Mobile/15E148 Safari/605.1.15"
                    + "                                                                  | Firefox           | iOS      | Mobile",
            "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
                    + "                                                                  | Chrome            | Android  | Mobile",
            "Mozilla/5.0 (Linux; Android 14; SM-S918B) AppleWebKit/537.36 (KHTML, like Gecko) SamsungBrowser/26.0 Chrome/122.0.0.0 Mobile Safari/537.36"
                    + "                                                                  | Samsung Internet  | Android  | Mobile",
            "Mozilla/5.0 (Android 14; Mobile; rv:133.0) Gecko/133.0 Firefox/133.0"
                    + "                                                                  | Firefox           | Android  | Mobile",
            "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36 EdgA/131.0.0.0"
                    + "                                                                  | Edge              | Android  | Mobile",
            // Tablets
            "Mozilla/5.0 (iPad; CPU OS 18_1 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.1 Mobile/15E148 Safari/604.1"
                    + "                                                                  | Safari            | iOS      | Tablet",
            "Mozilla/5.0 (Linux; Android 14; SM-X710) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
                    + "                                                                  | Chrome            | Android  | Tablet",
            "Mozilla/5.0 (Android 14; Tablet; rv:133.0) Gecko/133.0 Firefox/133.0"
                    + "                                                                  | Firefox           | Android  | Tablet",
    })
    void recognisesCommonBrowsers(String userAgent, String browser, String os, String deviceType) {
        assertThat(UserAgentParser.parse(userAgent.strip())).isEqualTo(new Client(browser, os, deviceType));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   ", "\t"})
    void missingUserAgentIsOtherEverywhere(String userAgent) {
        assertThat(UserAgentParser.parse(userAgent)).isEqualTo(new Client("Other", "Other", "Other"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"SomeUnknownApp/1.0", "x", "Mozilla/5.0 (compatible)"})
    void unrecognisedUserAgentIsOther(String userAgent) {
        assertThat(UserAgentParser.parse(userAgent)).isEqualTo(new Client("Other", "Other", "Other"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Mozilla/5.0 (Windows NT 10.0) Chrome/131.0 Safari/537.36",
            "Mozilla/5.0 (iPhone; CPU iPhone OS 18_1 like Mac OS X) Mobile/15E148",
            "Mozilla/5.0 (Linux; Android 14) Mobile",
            "\u0000\uFFFF weird \uD83D\uDE00 agent",
    })
    void valuesAlwaysFitTheirColumns(String userAgent) {
        assertFitsColumns(UserAgentParser.parse(userAgent));
    }

    @Test
    void hugeUserAgentIsReducedToShortValues() {
        assertFitsColumns(UserAgentParser.parse("Mozilla/5.0 (Windows NT 10.0) " + "A".repeat(10_000)));
    }

    private static void assertFitsColumns(Client client) {
        assertThat(client.browser()).hasSizeLessThanOrEqualTo(32);
        assertThat(client.os()).hasSizeLessThanOrEqualTo(32);
        assertThat(client.deviceType()).hasSizeLessThanOrEqualTo(16);
    }
}
