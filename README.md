# LinkSnap

LinkSnap is a URL shortener REST API built with Spring Boot and PostgreSQL. It turns long URLs
into short links (a random code or a custom alias), redirects visitors, counts clicks, and lets
whoever created a link delete it with a secret management token.

## Features

- Short links with a random 6-character alphanumeric code (generated with `SecureRandom`) or a
  [custom alias](#custom-alias) of your choice
- Redirect from a short code to the original URL (HTTP 302). `HEAD` requests and
  [bots](#bots) get the same answer but are not counted as clicks
- Click counting, done atomically in the database so concurrent visits are never lost
- Privacy-preserving [click analytics](#click-analytics): each click's time, referring domain,
  browser, device type, OS and (with an optional local [GeoLite2](#country-lookup-geolite2)
  database) country are recorded in the background, without ever storing an IP address, and
  without slowing down or breaking the redirect
- Optional [expiry](#expiry): expired links return HTTP 410 Gone
- A per-link [management token](#management-token), returned once on creation and required to
  read the statistics or delete the link; only its SHA-256 hash is stored
- [Click statistics](#click-statistics) for the link owner: clicks per day and the top referrers,
  browsers, devices and countries, with old click details deleted after a [retention](#retention) period
- A PNG [QR code](#qr-code) for every link
- A per-IP [rate limit](#rate-limit) on link creation (HTTP 429 with `Retry-After`)
- Input validation: absolute `http://` or `https://` URLs (scheme in any case) with a valid host, at most 2048 characters.
  Characters people paste but URLs do not allow (spaces, `|`, `{ }`, non-ASCII letters, ...) are percent-encoded the
  way browsers encode them, and the normalized URL is what is stored and returned
- Destination safety: links to IP addresses (including private, loopback, link-local and cloud metadata addresses
  such as `127.0.0.1`, `10.x`, `192.168.x`, `169.254.169.254`, `::1`), to `localhost` and private network names
  (`intranet`, `*.local`, `*.internal`, ...), URLs with credentials (`user@host`) and links back to this shortener
  are refused with `400` and the reason in `errors[0].message`. Host names are not resolved through DNS
- Every error is an [RFC 9457 problem details](#error-responses) response (`application/problem+json`)
- The database schema is versioned with [Flyway](#database-migrations-flyway)

## Tech Stack

- Java 21
- Spring Boot 4.2 (Web MVC, Data JPA, Validation)
- PostgreSQL, with Flyway migrations
- MaxMind GeoIP2 reader for the optional country lookup
- ZXing (core) for QR codes
- JUnit 5, Mockito and Testcontainers for tests
- Maven (wrapper included), GitHub Actions for CI

## Getting Started

### Prerequisites

- JDK 21 or later
- PostgreSQL, to run the application locally
- Docker, to run the tests (see [Running the tests](#running-the-tests))

### 1. Clone the repository

```bash
git clone https://github.com/sandeshmulay/smart-url-shortener.git linksnap
cd linksnap
```

### 2. Create the database

```sql
CREATE DATABASE linksnap_db;
```

Create only the empty database: Flyway creates and updates the tables when the application
starts (see [Database migrations](#database-migrations-flyway)).

### 3. Configure environment variables

Copy `.env.example` to `.env`:

```bash
cp .env.example .env
```

Then open `.env` and fill in your local database username and password:

```properties
DB_URL=jdbc:postgresql://localhost:5432/linksnap_db
DB_USERNAME=your_db_username
DB_PASSWORD=your_db_password
APP_BASE_URL=http://localhost:8080
```

| Variable                 | Required                                         | Meaning                                                      |
|--------------------------|--------------------------------------------------|--------------------------------------------------------------|
| `APP_BASE_URL`           | Yes (the `dev` profile defaults to `http://localhost:8080`) | Public base URL of the short links; see [below](#app_base_url) |
| `DB_URL`                 | Yes (the `dev` profile defaults to `jdbc:postgresql://localhost:5432/linksnap_db`) | JDBC URL of the PostgreSQL database |
| `DB_USERNAME`            | Yes                                              | Database user                                                |
| `DB_PASSWORD`            | Yes                                              | Database password                                            |
| `SPRING_PROFILES_ACTIVE` | No                                               | `dev` or `prod`; see [Profiles](#profiles)                   |
| `GEOIP_DATABASE_PATH`    | No                                               | GeoLite2 Country database for click countries; see [Country lookup](#country-lookup-geolite2) |

`.env` is read from the working directory and is listed in `.gitignore`, so your credentials
stay out of version control. Real environment variables take precedence over `.env`.

### 4. Run the application

```bash
./mvnw spring-boot:run
```

On Windows:

```bash
mvnw.cmd spring-boot:run
```

This uses the `dev` profile. The API starts at `http://localhost:8080`.

### APP_BASE_URL

`APP_BASE_URL` (property `app.base-url`) is the public address of the short links: a short code
is appended to it to build `shortUrl` in the responses, for example `https://lnk.example.com`
gives `https://lnk.example.com/aB3xY9`. It must be an `http://` or `https://` URL with a host
name; a trailing slash is ignored. Links that point to this host are refused, so the shortener
cannot be used to build redirect loops. In production, set it to the domain your users see,
not to the server's internal address.

## Profiles

| Profile | Activated by                                    | Behaviour |
|---------|-------------------------------------------------|-----------|
| `dev`   | `./mvnw spring-boot:run` (set in `pom.xml`)     | Local defaults for `APP_BASE_URL` and `DB_URL`, SQL logging, and adoption of a database that Hibernate created before Flyway was added |
| `prod`  | `SPRING_PROFILES_ACTIVE=prod`                   | No defaults: `APP_BASE_URL`, `DB_URL`, `DB_USERNAME` and `DB_PASSWORD` must be set. SQL is never logged (it can contain user URLs), fallback error pages show no stack traces or messages, and an unknown existing schema is never adopted |
| none    | e.g. `java -jar` without `SPRING_PROFILES_ACTIVE` | Shared settings only. They have no localhost fallbacks either, so the application refuses to start until every required value is set (in the environment or `.env`) |

To run the packaged application:

```bash
./mvnw clean package
SPRING_PROFILES_ACTIVE=prod \
APP_BASE_URL=https://lnk.example.com \
DB_URL=jdbc:postgresql://db.example.com:5432/linksnap_db \
DB_USERNAME=linksnap DB_PASSWORD=change-me \
java -jar target/linksnap-0.0.1-SNAPSHOT.jar
```

`./mvnw clean package` runs the tests too, so it needs Docker; add `-DskipTests` to skip them.

## Configuration

Settings that are not secrets live in `src/main/resources/application.properties` and can be
overridden like any Spring Boot property, for example with an environment variable: upper
case, dots replaced by `_` and dashes removed (`APP_RATELIMIT_CREATELINKS_CAPACITY=20`).

| Property                                         | Default    | Meaning |
|--------------------------------------------------|------------|---------|
| `app.base-url`                                   | `${APP_BASE_URL}` | Public base URL of the short links |
| `app.rate-limit.create-links.enabled`            | `true`     | Whether link creation is rate-limited |
| `app.rate-limit.create-links.capacity`           | `10`       | Links a client may create at once |
| `app.rate-limit.create-links.refill-period`      | `1m`       | Time in which that allowance refills, continuously |
| `app.rate-limit.create-links.max-tracked-clients`| `100000`   | Clients tracked in memory at once; beyond it new clients get `429` until idle ones expire |
| `app.analytics.queue-capacity`                   | `10000`    | Clicks waiting to be written to `click_events` at most; beyond it clicks are dropped from the statistics (and logged), never delaying redirects |
| `app.analytics.geoip-database-path`              | `${GEOIP_DATABASE_PATH:}` (empty) | GeoLite2/GeoIP2 Country or City `.mmdb` file for click countries; empty records no country. See [Country lookup](#country-lookup-geolite2) |
| `app.analytics.retention-days`                   | `90`       | Click events older than this many days are deleted; see [Retention](#retention) |
| `app.analytics.retention-cleanup-cron`           | `0 30 3 * * *` | When the retention cleanup runs (Spring cron, UTC: daily at 03:30); `-` disables it |

## Database migrations (Flyway)

The schema belongs to Flyway. The SQL scripts in `src/main/resources/db/migration` run in
version order when the application starts, and each one that has run is recorded in the
`flyway_schema_history` table, so it never runs twice. Hibernate only validates
(`spring.jpa.hibernate.ddl-auto=validate`): if the entities and the tables disagree, the
application refuses to start instead of changing the schema.

| Migration                                 | Change |
|-------------------------------------------|--------|
| `V1__create_short_urls.sql`               | The `short_urls` table |
| `V2__use_timestamptz.sql`                 | Timestamps stored as `timestamptz` (absolute instants) |
| `V3__add_management_token_hash.sql`       | `management_token_hash` column |
| `V4__widen_short_code_for_aliases.sql`    | `short_code` widened to 30 characters for custom aliases |
| `V5__create_click_events.sql`             | The `click_events` table for [click analytics](#click-analytics) |
| `V6__index_click_events_clicked_at.sql`   | Index on `click_events.clicked_at` for the [retention](#retention) cleanup |

To change the schema, add a new file with the next version number, such as
`V<next>__add_something.sql`. Never edit a migration that has already run anywhere: Flyway checks
their checksums and refuses to start if one has changed.

A database created by Hibernate before Flyway was introduced already has the V1 tables. The
`dev` profile sets `spring.flyway.baseline-on-migrate=true`, so Flyway records such a database
as being at V1 and applies only the later migrations. The `prod` profile never does this.

## Running the tests

```bash
./mvnw clean verify
```

**Docker must be running.** The integration tests start a throwaway PostgreSQL container
(`postgres:18-alpine`) with Testcontainers, run the Flyway migrations against it, and remove it
afterwards. Tests never touch the database in your `.env`:
`src/test/resources/config/application.properties` points the datasource at an unreachable
address that only the container connection overrides, so a test that does not use the
container fails instead of reaching your data.

GitHub Actions runs the same build on every push to `main` and on every pull request
(`.github/workflows/ci.yml`).

## API Endpoints

| Method | Endpoint                 | Description                                         | Success response |
|--------|--------------------------|-----------------------------------------------------|------------------|
| POST   | `/api/urls`              | Create a short URL                                  | `201 Created`    |
| GET    | `/{shortCode}`           | Redirect to the original URL and count the click (not for [bots](#bots)) | `302 Found`      |
| HEAD   | `/{shortCode}`           | Same status and `Location` as `GET`, not counted     | `302 Found`      |
| GET    | `/api/urls/{shortCode}`  | Get details for a short URL                         | `200 OK`         |
| DELETE | `/api/urls/{shortCode}`  | Delete a short URL (needs its management token)     | `204 No Content` |
| GET    | `/api/urls/{shortCode}/stats` | [Click statistics](#click-statistics) (needs its management token) | `200 OK` |
| GET    | `/api/urls/{shortCode}/qr` | [QR code](#qr-code) of the short URL as a PNG (`?size=64..1024`, default 256) | `200 OK` |

### Create a short URL

```bash
curl -X POST http://localhost:8080/api/urls \
  -H "Content-Type: application/json" \
  -d '{"originalUrl": "https://example.com/some/long/path"}'
```

Response (`201 Created`):

```json
{
  "originalUrl": "https://example.com/some/long/path",
  "shortUrl": "http://localhost:8080/aB3xY9",
  "shortCode": "aB3xY9",
  "createdAt": "2026-01-01T10:00:00Z",
  "expiresAt": null,
  "managementToken": "q9V1nX0yLk3hJt8RwZ2mB5cE7pA4sD6fG1uI0oP2rTw"
}
```

| Field            | Type     | Required | Meaning |
|------------------|----------|----------|---------|
| `originalUrl`    | string   | Yes      | The destination |
| `customAlias`    | string   | No       | Short code of your choice; see [Custom alias](#custom-alias) |
| `expiresAt`      | string   | No       | When the link stops working; see [Expiry](#expiry) |

Timestamps are ISO-8601 in UTC.

### Management token

`managementToken` is the only way to delete the link or read its [statistics](#click-statistics). It is returned **once**, in the create
response (sent with `Cache-Control: no-store`): the server stores only a SHA-256 hash of it
and cannot show it again. Keep it somewhere safe. Send it in the `X-Management-Token` header.

Links created before management tokens were introduced have no token and cannot be deleted
through the API.

### Custom alias

Add an optional `customAlias` to choose the short code yourself:

```bash
curl -X POST http://localhost:8080/api/urls \
  -H "Content-Type: application/json" \
  -d '{"originalUrl": "https://example.com/sale", "customAlias": "summer-sale"}'
```

An alias is 3 to 30 letters, digits, `-` or `_` and is case-sensitive. It cannot be a reserved
word (`api`, `actuator`, `admin`, `error`, `favicon.ico`, `robots.txt`, ..., in any case), and it
cannot look like a generated code (exactly 6 letters or digits), so aliases and generated codes
never collide. An invalid alias is a `400` with `errors[0].field` = `customAlias`; an alias that
is already taken is a `409 Conflict`.

### Expiry

Add an optional `expiresAt` to make the link stop working at a given moment. It must be an
ISO-8601 date-time **with an offset** (`Z` or `+05:30`), in the future, and no later than
`9999-12-31T23:59:59Z`. It is returned (in UTC) in the create and details responses, and is
`null` for links that never expire. After it, the short link returns `410 Gone`. An invalid
value is a `400` with `errors[0].field` = `expiresAt`.

```bash
curl -X POST http://localhost:8080/api/urls \
  -H "Content-Type: application/json" \
  -d '{"originalUrl": "https://example.com/promo", "expiresAt": "2026-12-31T23:59:59+05:30"}'
```

### Delete a short URL

```bash
curl -X DELETE http://localhost:8080/api/urls/aB3xY9 \
  -H "X-Management-Token: q9V1nX0yLk3hJt8RwZ2mB5cE7pA4sD6fG1uI0oP2rTw"
```

Returns `204 No Content`. Without the header the response is `401`; with a wrong token, or for
a link that has no token, it is `403`.

### Get short URL details

```bash
curl http://localhost:8080/api/urls/aB3xY9
```

Response:

```json
{
  "id": 1,
  "originalUrl": "https://example.com/some/long/path",
  "shortCode": "aB3xY9",
  "shortUrl": "http://localhost:8080/aB3xY9",
  "createdAt": "2026-01-01T10:00:00Z",
  "expiresAt": null,
  "clickCount": 3
}
```

### QR code

A PNG QR code of a link's short URL, for print or slides. It needs no token: it holds
nothing that the short link itself does not. Scanning it is an ordinary visit to the short
URL, so it is redirected and counted like any other click; fetching the image is not a click.

```bash
curl -o aB3xY9.png "http://localhost:8080/api/urls/aB3xY9/qr?size=512"
```

The optional `size` parameter is the width and height in pixels: `256` by default, from
`64` to `1024`. Anything else, including a fraction or a unit such as `512px`, is a `400`
with `errors[0].field` = `size`. The code uses error correction level M (it still scans
with about 15% of it covered) and the white 4-module border scanners need, and it is
centred in the square, so the image is always exactly `size` x `size` pixels. It is a
black-and-white PNG of a few kB at most, sent as `image/png` with
`Cache-Control: max-age=3600, public`. An unknown link is `404` and an expired one `410`,
both as problem details even when the request accepts only images.

### Click statistics

The owner of a link can read its statistics with its management token. The optional `days`
parameter chooses the period: the last `days` calendar days in UTC, today included (default
`30`, from `1` to `365`).

```bash
curl "http://localhost:8080/api/urls/aB3xY9/stats?days=7" \
  -H "X-Management-Token: q9V1nX0yLk3hJt8RwZ2mB5cE7pA4sD6fG1uI0oP2rTw"
```

Response (`200 OK`, sent with `Cache-Control: no-store`):

```json
{
  "shortCode": "aB3xY9",
  "totalClicks": 42,
  "days": 7,
  "from": "2026-12-16",
  "to": "2026-12-22",
  "clicksPerDay": [
    { "date": "2026-12-16", "clicks": 0 },
    { "date": "2026-12-17", "clicks": 4 },
    { "date": "2026-12-18", "clicks": 0 },
    { "date": "2026-12-19", "clicks": 1 },
    { "date": "2026-12-20", "clicks": 0 },
    { "date": "2026-12-21", "clicks": 2 },
    { "date": "2026-12-22", "clicks": 3 }
  ],
  "topReferrers": [ { "value": "www.google.com", "clicks": 6 }, { "value": null, "clicks": 4 } ],
  "browsers":     [ { "value": "Chrome", "clicks": 7 }, { "value": "Safari", "clicks": 3 } ],
  "devices":      [ { "value": "Mobile", "clicks": 6 }, { "value": "Desktop", "clicks": 4 } ],
  "countries":    [ { "value": "GB", "clicks": 8 }, { "value": null, "clicks": 2 } ]
}
```

| Field          | Meaning |
|----------------|---------|
| `totalClicks`  | Every click by a person since the link was created (its `clickCount`), whatever the period |
| `days`, `from`, `to` | The period: `to` is today (UTC), `from` is `days - 1` days earlier |
| `clicksPerDay` | One entry per day of the period, oldest first; days without clicks have `0` |
| `topReferrers` | Referring domains, `null` for direct visits (no or unusable `Referer`) |
| `browsers`, `devices`, `countries` | The values described in [Click analytics](#click-analytics); a `null` country is unknown |

The four breakdowns cover the same period as `clicksPerDay`. Each lists at most the 10 values
with the most clicks, most first (ties in alphabetical order, `null` last). Without the
header the response is `401`; with a wrong token, or for a link that has no token, it is
`403`; an invalid `days` is a `400` with `errors[0].field` = `days`. Statistics stay
available after a link expires.

`totalClicks` counts every click since the link was created, so it can be higher than the
sum of `clicksPerDay`, which only covers the period, and click details older than the
[retention](#retention) period (90 days by default) are deleted: a longer period shows `0`
for those days. In rare cases, a click that the
analytics queue had to drop is counted there but missing from the details (see below).

### Click analytics

Every real click (a `GET` from a person, not a [bot](#bots), that is redirected) is counted in `clickCount` and also recorded in
the `click_events` table for the link's statistics. Each event holds only:

| Column            | Example          | Source |
|-------------------|------------------|--------|
| `clicked_at`      | `2026-12-01T08:30:00Z` | Time of the redirect (UTC) |
| `referrer_domain` | `www.google.com` | Host name of the `Referer` header; the path and query are dropped. `null` for a direct visit, an unusable header or an IP address |
| `browser`         | `Chrome`         | `Chrome`, `Safari`, `Firefox`, `Edge`, `Opera`, `Samsung Internet`, `Internet Explorer` or `Other` |
| `device_type`     | `Mobile`         | `Desktop`, `Mobile`, `Tablet` or `Other` |
| `os`              | `Android`        | `Windows`, `macOS`, `iOS`, `Android`, `Linux`, `ChromeOS` or `Other` |
| `country_code`    | `GB`             | ISO 3166-1 alpha-2 country code from the optional [GeoIP database](#country-lookup-geolite2); `null` when unknown or when no database is configured |

No IP address, raw `User-Agent` or full referrer URL is ever stored. `HEAD` requests are not
recorded. A link's events are deleted with the link, and every event is deleted after the
[retention](#retention) period.

Recording happens in the background: the redirect only puts the click in a bounded in-memory
queue (`app.analytics.queue-capacity`) and is answered at once. If the database is slow or
down, a full queue drops further clicks from the statistics, and a failed write is dropped
too; both are logged (at most once a minute) and the redirect is never delayed or broken.
`clickCount` is updated synchronously and does not depend on this. Clicks still queued when
the application stops get a few seconds to be written.

### Retention

Click details are personal data in aggregate, so they are not kept forever. A scheduled
cleanup deletes the `click_events` older than `app.analytics.retention-days` (default `90`),
every day at 03:30 UTC by default (`app.analytics.retention-cleanup-cron`, a Spring cron
expression: second, minute, hour, day, month, weekday; `-` turns the cleanup off). It
deletes in batches of 10,000 rows, each in its own short transaction, so recording clicks
is never blocked; the log reports how many events were deleted. A failed run is logged and
retried at the next run.

Only the details go: `clickCount` (and `totalClicks` in the statistics) keeps counting every
click since the link was created. Statistics for a period longer than the retention show `0`
for the days that have been cleaned up, so raise `app.analytics.retention-days` (up to `365`
or more) if you want full yearly statistics. With several application instances, each runs
the cleanup; that is harmless, since deleting is idempotent.

### Bots

Bots are redirected like everyone else (same `302`, `404` or `410`), but they are **not
counted and not recorded**: `clickCount` and the statistics only reflect people. A request is
a bot when its `User-Agent`:

- is missing or empty (every browser sends one);
- names a crawler, SEO tool or monitor: contains `bot`, `crawl`, `spider` or `slurp`
  (Googlebot, bingbot, GPTBot, AhrefsBot, UptimeRobot, ...);
- names a link-preview fetcher, which opens a link the moment it is posted in a chat or a
  feed: `facebookexternalhit`, `WhatsApp`, `Twitterbot`, `Slackbot`, `Discordbot`,
  `LinkedInBot`, `TelegramBot`, Skype/Teams `Preview`, `Embedly`, `Iframely`, Mastodon, ...;
- is a headless browser or audit tool (`HeadlessChrome`, `Lighthouse`), or an HTTP library
  or command-line client: `curl`, `Wget`, `HTTPie`, `python-requests`, Java, Go and Node
  clients, `PostmanRuntime`, ... These are scripts, not people following a link, so **to
  count a click from the command line, send a browser user agent** (`curl -A "Mozilla/5.0 ..."`).

In-app browsers (Facebook, Instagram, Pinterest, ...) are people and are counted. The full
list is in `BotDetector`.

Bots are skipped rather than stored with a flag. That is the simplest design that gives
correct numbers: no extra column, no filter that every statistics query must remember,
`clickCount` and `click_events` stay consistent, and crawler traffic does not grow the
table. The cost is that bot traffic itself is not visible; if that is ever wanted, a
per-link bot counter can be added without touching the click data.

### Country lookup (GeoLite2)

The country of a click is looked up in a local MaxMind database file: the free
[GeoLite2](https://dev.maxmind.com/geoip/geolite2-free-geolocation-data) Country (or City)
database, or the commercial GeoIP2 equivalent. The lookup runs on the server, in
microseconds; the visitor's IP address is passed to it in memory only and is never stored,
logged or sent anywhere. Without a database file every `country_code` is `null` and
everything else works the same.

The database is licensed by MaxMind and is **not part of this repository** (`*.mmdb` is in
`.gitignore`). To use it:

1. Create a free account at <https://www.maxmind.com/en/geolite2/signup>, then, under
   *Manage License Keys*, generate a license key.
2. Download **GeoLite2 Country** in *GZIP* format from *Download Databases* and extract
   `GeoLite2-Country.mmdb` from the archive. From a shell, with your account ID and license key:

   ```bash
   mkdir -p geoip
   curl -fL -u "ACCOUNT_ID:LICENSE_KEY" -o geoip/GeoLite2-Country.tar.gz \
     "https://download.maxmind.com/geoip/databases/GeoLite2-Country/download?suffix=tar.gz"
   tar -xzf geoip/GeoLite2-Country.tar.gz -C geoip --strip-components=1 --wildcards '*.mmdb'
   ```

   MaxMind's [`geoipupdate`](https://dev.maxmind.com/geoip/updating-databases) tool can do
   this and keep the file current.
3. Point the application at the file, in `.env` or the environment (relative paths are
   resolved from the working directory):

   ```properties
   GEOIP_DATABASE_PATH=geoip/GeoLite2-Country.mmdb
   ```

   or set the property `app.analytics.geoip-database-path` directly.
4. Restart the application. The log says `Click countries are looked up in the
   GeoLite2-Country database ...`.

If the path is set but the file is missing, unreadable, not a MaxMind database, or another
edition (such as ASN), the application refuses to start with a message naming the file,
rather than silently recording no countries. Private, loopback and unknown addresses get
`null`, so clicks from your own machine have no country.

MaxMind publishes updates twice a week, and its license asks you to keep the database up to
date and to credit it: *This product includes GeoLite2 data created by MaxMind, available
from <https://www.maxmind.com>.* Replace the file and restart to use a new release. Behind a
reverse proxy, enable forwarded headers (see [Rate limit](#rate-limit)), or every click gets
the proxy's country.

### Rate limit

Link creation (`POST /api/urls`) is limited per client IP address (per /64 network for
IPv6): by default 10 links at once, refilling at 10 per minute. Over the limit the API
answers `429 Too Many Requests` with a `Retry-After` header (seconds). Invalid requests
count too. Configure it with `app.rate-limit.create-links.*` (see
[Configuration](#configuration)). Redirects, details and deletes are not limited.

The limit is kept in memory, per application instance.

**Behind a reverse proxy or load balancer**, every request comes from the proxy's address,
so all clients would share one limit. Have the proxy set `X-Forwarded-For` and set
`server.forward-headers-strategy=native`; Tomcat then uses the forwarded client IP for
requests coming from trusted proxy addresses (`server.tomcat.remoteip.internal-proxies`).
Do not use `framework` for this, which trusts the header from any client. Without a proxy,
leave the setting unset.

### Error responses

Every error, including unknown paths, unsupported methods and malformed JSON, is returned as
[RFC 9457](https://www.rfc-editor.org/rfc/rfc9457) problem details with the content type
`application/problem+json`:

```json
{
  "title": "Not Found",
  "status": 404,
  "detail": "Short URL not found",
  "instance": "/aB3xY9"
}
```

`title` is the HTTP status text, `detail` explains this occurrence, and `instance` is the
request path. `type` is omitted, which RFC 9457 defines as `about:blank`: the status code
itself says what kind of problem it is.

When request fields are invalid, the response is a `400` with `detail` set to
`Request validation failed` and an `errors` array, one entry per invalid field:

```json
{
  "title": "Bad Request",
  "status": 400,
  "detail": "Request validation failed",
  "instance": "/api/urls",
  "errors": [
    { "field": "originalUrl", "message": "URL must start with http:// or https://" }
  ]
}
```

Unexpected server errors are a `500` with the generic detail `An unexpected error occurred`;
the cause is logged on the server and never sent to the client.

| Status                  | When                                                        |
|-------------------------|-------------------------------------------------------------|
| `400 Bad Request`       | A field is invalid: the URL (missing, malformed, unsafe destination), `customAlias`, `expiresAt`, the `days` parameter of the statistics or the `size` of a QR code; `errors[]` names the field and the reason. Also malformed JSON (without `errors`) |
| `401 Unauthorized`      | `DELETE` or statistics without the `X-Management-Token` header |
| `403 Forbidden`         | `DELETE` or statistics with a wrong token, or for a link that has no token |
| `404 Not Found`         | The short code (or the path) does not exist                 |
| `405 Method Not Allowed`| The path exists but not with this HTTP method               |
| `409 Conflict`          | The requested `customAlias` is already taken                |
| `410 Gone`              | The short URL has expired (redirect and QR code)            |
| `415 Unsupported Media Type` | `POST /api/urls` with a body that is not JSON          |
| `429 Too Many Requests` | Too many links created from your address; see `Retry-After` |
| `500 Internal Server Error` | An unexpected error                                     |

## Project Structure

```
src/main/java/com/linksnap/linksnap/
├── config/       # Typed settings (app.*), clock, MVC setup
├── controller/   # REST endpoints (UrlController)
├── dto/          # Request and response records
├── entity/       # JPA entity (ShortUrl)
├── exception/    # Domain exceptions and the RFC 9457 error handler
├── analytics/    # Click recording: user-agent and referrer reduction, async writer
├── ratelimit/    # Per-IP token-bucket limit on link creation
├── repository/   # Spring Data repository (UrlRepository)
└── service/      # Business logic: links, URL rules, aliases, expiry, tokens
src/main/resources/
├── application*.properties   # Shared, dev and prod settings
└── db/migration/             # Flyway migrations
```

## Author

**Sandesh Mulay** — [GitHub](https://github.com/sandeshmulay)
