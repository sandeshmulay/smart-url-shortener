package com.linksnap.linksnap.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.linksnap.linksnap.analytics.CountryResolver;
import com.linksnap.linksnap.analytics.GeoLite2CountryResolver;
import com.linksnap.linksnap.analytics.TestGeoDatabase;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class CountryResolverConfigTest {

    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withUserConfiguration(CountryResolverConfig.class);

    @Test
    void withoutADatabaseEveryCountryIsUnknown() {
        context.run(app -> {
            assertThat(app).hasSingleBean(CountryResolver.class);
            assertThat(app.getBean(CountryResolver.class)).isSameAs(CountryResolver.NONE);
            assertThat(app.getBean(CountryResolver.class).countryCode("81.2.69.160")).isNull();
        });
    }

    @Test
    void blankPathMeansNoDatabase() {
        context.withPropertyValues("app.analytics.geoip-database-path=  ")
                .run(app -> assertThat(app.getBean(CountryResolver.class)).isSameAs(CountryResolver.NONE));
    }

    @Test
    void configuredDatabaseIsUsed() {
        Path database = TestGeoDatabase.write("GeoLite2-Country", Map.of("81.2.69.0/24", "GB"));

        context.withPropertyValues("app.analytics.geoip-database-path=" + database)
                .run(app -> {
                    assertThat(app.getBean(CountryResolver.class)).isInstanceOf(GeoLite2CountryResolver.class);
                    assertThat(app.getBean(CountryResolver.class).countryCode("81.2.69.160")).isEqualTo("GB");
                });
    }

    @Test
    void unusableDatabaseStopsStartup() {
        context.withPropertyValues("app.analytics.geoip-database-path=target/test-geoip/missing.mmdb")
                .run(app -> assertThat(app).hasFailed()
                        .getFailure().rootCause()
                        .hasMessageContaining("missing.mmdb")
                        .hasMessageContaining("app.analytics.geoip-database-path"));
    }
}
