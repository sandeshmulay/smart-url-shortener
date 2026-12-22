package com.linksnap.linksnap.analytics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class GeoLite2CountryResolverTest {

    private static final Map<String, String> NETWORKS = Map.of(
            "81.2.69.0/24", "GB",
            "216.160.83.56/29", "US",
            "2.125.160.216/29", "gb"); // lower case in the data is normalised

    @ParameterizedTest
    @ValueSource(strings = {"GeoLite2-Country", "GeoIP2-Country", "GeoLite2-City", "GeoIP2-City"})
    void findsTheCountryInCountryAndCityDatabases(String databaseType) throws Exception {
        try (GeoLite2CountryResolver resolver = new GeoLite2CountryResolver(TestGeoDatabase.write(databaseType, NETWORKS))) {
            assertThat(resolver.databaseType()).isEqualTo(databaseType);
            assertThat(resolver.countryCode("81.2.69.160")).isEqualTo("GB");
            assertThat(resolver.countryCode("81.2.69.0")).isEqualTo("GB");
            assertThat(resolver.countryCode("81.2.69.255")).isEqualTo("GB");
            assertThat(resolver.countryCode("216.160.83.60")).isEqualTo("US");
            assertThat(resolver.countryCode("2.125.160.217")).isEqualTo("GB");
        }
    }

    @Test
    void acceptsTheFormsTheServletContainerReports() throws Exception {
        try (GeoLite2CountryResolver resolver = resolver()) {
            assertThat(resolver.countryCode(" 81.2.69.160 ")).isEqualTo("GB");
            assertThat(resolver.countryCode("::ffff:81.2.69.160")).as("IPv4-mapped IPv6").isEqualTo("GB");
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "81.2.70.1",        // just outside the network
            "216.160.83.64",    // just outside the /29
            "127.0.0.1",        // loopback
            "10.0.0.1",         // private
            "0.0.0.0",
    })
    void addressOutsideTheDatabaseHasNoCountry(String address) throws Exception {
        try (GeoLite2CountryResolver resolver = resolver()) {
            assertThat(resolver.countryCode(address)).isNull();
        }
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            " ",
            "2001:db8::1",          // IPv6 in an IPv4-only database: the reader throws, we answer null
            "0:0:0:0:0:0:0:1",
            "unknown",
            "example.com",           // a host name is never resolved
            "81.2.69.256",
            "81.2.69",
            "81.2.69.160:8080",
    })
    void unusableAddressHasNoCountryAndNeverThrows(String address) throws Exception {
        try (GeoLite2CountryResolver resolver = resolver()) {
            assertThat(resolver.countryCode(address)).isNull();
        }
    }

    @Test
    void missingFileStopsStartupNamingTheSetting() {
        Path missing = Path.of("target", "test-geoip", "does-not-exist.mmdb");

        assertThatThrownBy(() -> new GeoLite2CountryResolver(missing))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("not found")
                .hasMessageContaining("does-not-exist.mmdb")
                .hasMessageContaining("app.analytics.geoip-database-path");
    }

    @Test
    void fileThatIsNotAMaxMindDatabaseStopsStartup() {
        Path garbage = TestGeoDatabase.writeGarbage();

        assertThatThrownBy(() -> new GeoLite2CountryResolver(garbage))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Not a valid MaxMind database");
    }

    @Test
    void databaseWithoutCountriesStopsStartup() {
        Path asn = TestGeoDatabase.write("GeoLite2-ASN", NETWORKS);

        assertThatThrownBy(() -> new GeoLite2CountryResolver(asn))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("GeoLite2-ASN")
                .hasMessageContaining("Country or City database is needed");
    }

    private static GeoLite2CountryResolver resolver() {
        return new GeoLite2CountryResolver(TestGeoDatabase.write("GeoLite2-Country", NETWORKS));
    }
}
