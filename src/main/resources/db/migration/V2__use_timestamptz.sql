-- Store timestamps as absolute instants (timestamptz) instead of zone-less local times.
--
-- Existing values were written as LocalDateTime.now() in the application JVM's default
-- time zone. Without a USING clause PostgreSQL interprets them in the session TimeZone,
-- which the PostgreSQL JDBC driver sets to that same JVM default zone, so every value
-- keeps the moment it originally represented.

ALTER TABLE short_urls
    ALTER COLUMN created_at TYPE TIMESTAMP(6) WITH TIME ZONE,
    ALTER COLUMN expires_at TYPE TIMESTAMP(6) WITH TIME ZONE;
