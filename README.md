# Smart URL Shortener

A REST API for shortening URLs, built with Spring Boot and PostgreSQL. It generates short codes, redirects to the original URL, counts clicks, and lets you look up or delete short links.

## Features

- Create short URLs with a random 6-character alphanumeric code (generated with `SecureRandom`)
- Redirect from a short code to the original URL (HTTP 302)
- Click counting on every redirect
- Expired links return HTTP 410 Gone
- Look up details for a short URL (original URL, created time, expiry, click count)
- Delete short URLs
- Input validation: absolute `http://` or `https://` URLs (scheme in any case) with a valid host, at most 2048 characters.
  Characters people paste but URLs do not allow (spaces, `|`, `{ }`, non-ASCII letters, ...) are percent-encoded the
  way browsers encode them, and the normalized URL is what is stored and returned
- Destination safety: links to IP addresses (including private, loopback, link-local and cloud metadata addresses
  such as `127.0.0.1`, `10.x`, `192.168.x`, `169.254.169.254`, `::1`), to `localhost` and private network names
  (`intranet`, `*.local`, `*.internal`, ...), URLs with credentials (`user@host`) and links back to this shortener
  are refused with `400` and the reason in `errors[0].message`. Host names are not resolved through DNS

## Tech Stack

- Java 21
- Spring Boot 4.2 (Web MVC, Data JPA, Validation)
- PostgreSQL
- Maven (wrapper included)

## Getting Started

### Prerequisites

- Java 21 or later
- PostgreSQL running locally

### 1. Clone the repository

```bash
git clone https://github.com/sandeshmulay/smart-url-shortener.git
cd smart-url-shortener
```

### 2. Create the database

```sql
CREATE DATABASE linksnap_db;
```

The `short_urls` table is created automatically by Hibernate on startup (`spring.jpa.hibernate.ddl-auto=update`).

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
```

`.env` is listed in `.gitignore`, so your credentials stay out of version control. `DB_URL` is optional and defaults to `jdbc:postgresql://localhost:5432/linksnap_db`.

### 4. Run the application

```bash
./mvnw spring-boot:run
```

On Windows:

```bash
mvnw.cmd spring-boot:run
```

The API starts at `http://localhost:8080`.

## API Endpoints

| Method | Endpoint                 | Description                          | Success response |
|--------|--------------------------|--------------------------------------|------------------|
| POST   | `/api/urls`              | Create a short URL                   | `201 Created`    |
| GET    | `/{shortCode}`           | Redirect to the original URL         | `302 Found`      |
| GET    | `/api/urls/{shortCode}`  | Get details for a short URL          | `200 OK`         |
| DELETE | `/api/urls/{shortCode}`  | Delete a short URL (needs its management token) | `204 No Content` |

### Create a short URL

```bash
curl -X POST http://localhost:8080/api/urls \
  -H "Content-Type: application/json" \
  -d '{"originalUrl": "https://example.com/some/long/path"}'
```

Response:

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

`managementToken` is the only way to delete the link. It is returned **once**, in this
response (sent with `Cache-Control: no-store`): the server stores only a SHA-256 hash of it
and cannot show it again. Keep it somewhere safe.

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
`null` for links that never expire. After it, the short link returns `410 Gone`.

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

Returns `204 No Content`. Without the header the response is `401`; with a wrong token it
is `403`. Links created before management tokens were introduced have no token and cannot
be deleted through the API.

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
  "createdAt": "2026-01-01T10:00:00",
  "expiresAt": null,
  "clickCount": 3
}
```

### Rate limit

Link creation (`POST /api/urls`) is limited per client IP address (per /64 network for
IPv6): by default 10 links at once, refilling at 10 per minute. Over the limit the API
answers `429 Too Many Requests` with a `Retry-After` header (seconds). Invalid requests
count too. Configure it with `app.rate-limit.create-links.*` in `application.properties`.

The limit is kept in memory, per application instance.

**Behind a reverse proxy or load balancer**, every request comes from the proxy's address,
so all clients would share one limit. Have the proxy set `X-Forwarded-For` and set
`server.forward-headers-strategy=native`; Tomcat then uses the forwarded client IP for
requests coming from trusted proxy addresses (`server.tomcat.remoteip.internal-proxies`).
Do not use `framework` for this, which trusts the header from any client. Without a proxy,
leave the setting unset.

### Error responses

| Status            | When                                                        |
|-------------------|-------------------------------------------------------------|
| `400 Bad Request` | A field is invalid: the URL (missing, malformed, unsafe destination), `customAlias` or `expiresAt`; `errors[]` names the field and the reason |
| `401 Unauthorized`| `DELETE` without the `X-Management-Token` header            |
| `403 Forbidden`   | `DELETE` with a wrong token, or for a link that has no token |
| `404 Not Found`   | The short code does not exist                               |
| `409 Conflict`    | The requested `customAlias` is already taken                |
| `410 Gone`        | The short URL has expired                                   |
| `429 Too Many Requests` | Too many links created from your address; see `Retry-After` |

## Project Structure

```
src/main/java/com/linksnap/linksnap/
├── controller/   # REST endpoints (UrlController)
├── dto/          # Request and response records
├── entity/       # JPA entity (ShortUrl)
├── repository/   # Spring Data repository (UrlRepository)
└── service/      # Business logic (UrlService)
```

## Author

**Sandesh Mulay** — [GitHub](https://github.com/sandeshmulay)
