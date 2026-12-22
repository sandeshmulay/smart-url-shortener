package com.linksnap.linksnap.config;

import com.linksnap.linksnap.analytics.CountryResolver;
import com.linksnap.linksnap.analytics.GeoLite2CountryResolver;
import java.nio.file.Path;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Chooses how click countries are found: from the GeoIP database named by
 * {@code app.analytics.geoip-database-path}, or not at all when it is blank.
 *
 * <p>A path that is set but unusable (missing file, wrong format, wrong edition) stops
 * startup, like any other invalid setting, rather than silently recording no countries.
 * The database is closed when the application stops (Spring infers {@code close()}).
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(AnalyticsProperties.class)
public class CountryResolverConfig {

    private static final Logger log = LoggerFactory.getLogger(CountryResolverConfig.class);

    @Bean
    CountryResolver countryResolver(AnalyticsProperties properties) {
        if (!properties.hasGeoipDatabase()) {
            log.info("No GeoIP database configured (app.analytics.geoip-database-path): "
                    + "click countries are recorded as unknown");
            return CountryResolver.NONE;
        }
        Path database = Path.of(properties.geoipDatabasePath().strip());
        GeoLite2CountryResolver resolver = new GeoLite2CountryResolver(database);
        log.info("Click countries are looked up in the {} database {}", resolver.databaseType(),
                database.toAbsolutePath());
        return resolver;
    }
}
