package com.linksnap.linksnap.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class ClientKeysTest {

    @ParameterizedTest
    @ValueSource(strings = {"203.0.113.7", "127.0.0.1", "::ffff:192.0.2.1"})
    void ipv4AddressesAreTheirOwnKey(String address) {
        assertThat(ClientKeys.forAddress(address)).isEqualTo(address);
    }

    @ParameterizedTest
    @CsvSource(delimiterString = "=>", value = {
            "2001:db8:1:2:3:4:5:6                => 2001:db8:1:2::/64",
            "2001:db8:1:2:ffff:ffff:ffff:ffff    => 2001:db8:1:2::/64",
            "2001:0DB8:0001:0002:0:0:0:1         => 2001:db8:1:2::/64",
            "2001:db8:1:2::1                     => 2001:db8:1:2::/64",
            "2001:db8::1                         => 2001:db8:0:0::/64",
            "[2001:db8:1:2::1]                   => 2001:db8:1:2::/64",
            "fe80::1%eth0                        => fe80:0:0:0::/64",
            "0:0:0:0:0:0:0:1                     => 0:0:0:0::/64",
            "::1                                 => 0:0:0:0::/64",
    })
    void ipv6AddressesAreGroupedPerSlash64(String address, String key) {
        assertThat(ClientKeys.forAddress(address)).isEqualTo(key);
    }

    @ParameterizedTest
    @ValueSource(strings = {"2001:db8:::1", "2001:db8::1::2", "1:2:3:4:5:6:7:8:9", "1:2:3", "2001:db8::zzzz",
            "12345::1", "unknown:host"})
    void unparseableIpv6IsKeptAsIs(String address) {
        assertThat(ClientKeys.forAddress(address)).isEqualTo(address);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"  "})
    void missingAddressSharesOneKey(String address) {
        assertThat(ClientKeys.forAddress(address)).isEqualTo("unknown");
    }
}
