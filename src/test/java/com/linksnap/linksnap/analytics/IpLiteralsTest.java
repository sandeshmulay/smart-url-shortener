package com.linksnap.linksnap.analytics;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class IpLiteralsTest {

    @ParameterizedTest
    @CsvSource(delimiterString = "=>", value = {
            "203.0.113.9          => 203.0.113.9",
            "' 203.0.113.9 '      => 203.0.113.9",
            "0.0.0.0              => 0.0.0.0",
            "255.255.255.255      => 255.255.255.255",
            "::ffff:203.0.113.9   => 203.0.113.9",
    })
    void parsesIpv4(String text, String expected) throws Exception {
        InetAddress address = IpLiterals.parse(text);

        assertThat(address).isInstanceOf(Inet4Address.class);
        assertThat(address).isEqualTo(InetAddress.getByAddress(InetAddress.getByName(expected).getAddress()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"2001:db8::1", "[2001:db8::1]", "::1", "0:0:0:0:0:0:0:1", "fe80::1%eth0", "fe80::1%3"})
    void parsesIpv6(String text) {
        assertThat(IpLiterals.parse(text)).isInstanceOf(Inet6Address.class);
    }

    /**
     * None of these may reach DNS: a lookup would be slow and would leak the value. Host
     * names and malformed literals are refused before {@code InetAddress} sees them.
     */
    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            " ", "localhost", "example.com", "unknown",
            "256.1.1.1", "1.2.3", "1.2.3.4.5", "01234.1.1.1", "1.2.3.4:80",
            "2001:db8::zz", "abc:def", ":::", "[2001:db8::1", "1.2.3.4]",
    })
    void refusesAnythingElse(String text) {
        assertThat(IpLiterals.parse(text)).isNull();
    }
}
