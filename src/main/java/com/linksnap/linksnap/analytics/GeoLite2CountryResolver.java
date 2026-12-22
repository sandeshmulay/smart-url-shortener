package com.linksnap.linksnap.analytics;

import com.maxmind.db.CHMCache;
import com.maxmind.geoip2.DatabaseReader;
import com.maxmind.geoip2.model.CityResponse;
import com.maxmind.geoip2.model.CountryResponse;
import com.maxmind.geoip2.record.Country;
import java.io.Closeable;
import java.io.IOException;
import java.net.InetAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Looks up countries in a local MaxMind database file: GeoLite2 (free) or GeoIP2, in its
 * Country or City edition ({@code .mmdb}). Lookups are local and take microseconds: no
 * address ever leaves the server.
 *
 * <p>The file is memory-mapped and read-only, so one instance serves all threads. Replace
 * the file and restart the application to use a newer release.
 */
public final class GeoLite2CountryResolver implements CountryResolver, Closeable {

    private static final Logger log = LoggerFactory.getLogger(GeoLite2CountryResolver.class);

    private static final Pattern ISO_CODE = Pattern.compile("[A-Z]{2}");

    private final DatabaseReader reader;

    private final boolean cityDatabase;

    private final String databaseType;

    /**
     * Opens the database.
     *
     * @throws IllegalStateException if the file is missing, unreadable, not a MaxMind
     *                               database, or not a Country or City database
     */
    public GeoLite2CountryResolver(Path database) {
        if (!Files.isRegularFile(database) || !Files.isReadable(database)) {
            throw new IllegalStateException("GeoIP database file not found or not readable: "
                    + database.toAbsolutePath() + " (set by app.analytics.geoip-database-path)");
        }
        try {
            this.reader = new DatabaseReader.Builder(database.toFile()).withCache(new CHMCache()).build();
        } catch (IOException | RuntimeException exception) {
            throw new IllegalStateException("Not a valid MaxMind database: " + database.toAbsolutePath()
                    + " (set by app.analytics.geoip-database-path)", exception);
        }

        this.databaseType = reader.metadata().databaseType();
        if (databaseType.contains("City")) {
            this.cityDatabase = true;
        } else if (databaseType.contains("Country")) {
            this.cityDatabase = false;
        } else {
            closeQuietly();
            throw new IllegalStateException("GeoIP database " + database.toAbsolutePath() + " is a " + databaseType
                    + " database; a GeoLite2 or GeoIP2 Country or City database is needed");
        }
    }

    /** The database edition, such as {@code GeoLite2-Country}. */
    public String databaseType() {
        return databaseType;
    }

    @Override
    public @Nullable String countryCode(@Nullable String ipAddress) {
        InetAddress address = IpLiterals.parse(ipAddress);
        if (address == null) {
            return null;
        }
        try {
            Optional<Country> country = cityDatabase
                    ? reader.tryCity(address).map(CityResponse::country)
                    : reader.tryCountry(address).map(CountryResponse::country);
            return country.map(Country::isoCode)
                    .map(code -> code.toUpperCase(Locale.ROOT))
                    .filter(code -> ISO_CODE.matcher(code).matches())
                    .orElse(null);
        } catch (Exception lookupFailed) {
            // Never log the exception message: it contains the visitor's address.
            log.debug("GeoIP lookup failed: {}", lookupFailed.getClass().getName());
            return null;
        }
    }

    @Override
    public void close() throws IOException {
        reader.close();
    }

    private void closeQuietly() {
        try {
            reader.close();
        } catch (IOException ignored) {
            // nothing useful to do: the constructor is already failing
        }
    }
}
