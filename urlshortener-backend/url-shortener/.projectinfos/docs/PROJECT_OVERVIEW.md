# PROJECT_OVERVIEW

## What the project does
This project is a production-ready URL shortener backend. It provides REST APIs for creating, managing, and deleting shortened URLs. It handles redirecting short codes to their original long URLs (via HTTP 302 redirects) and collects click analytics for each redirection asynchronously. Features include custom aliases, expiration dates, password protection for private links, and robust rate limiting per IP.

## High-level architecture
The application uses a standard Java/Spring Boot layered architecture:
- **API Layer**: Exposes REST endpoints (`/api/links`) and handles the main redirect endpoint (`/{code}`).
- **Service Layer**: Contains core business logic, orchestrating caching, analytics collection, and database operations. It implements the cache-aside pattern to ensure the redirect hot path is highly performant.
- **Data Access Layer (Repository)**: Interfaces with PostgreSQL for transactional data (Links, Daily Analytics) and MongoDB for document storage (raw Click Events).
- **Caching Layer**: Utilizes Redis to cache active links to minimize database reads during redirection.
- **Analytics Pipeline**: Employs an asynchronous, fire-and-forget approach for tracking analytics to ensure redirect speed is unaffected.

## Major modules
- **Link Management**: Core module for CRUD operations on shortened URLs, including Base62 short code generation, custom aliases, and password checks.
- **Redirect Engine**: The high-performance module handling incoming requests for short codes, validating cache, enforcing status/expiry, and returning a 302 redirect.
- **Analytics & Tracking**: Asynchronously tracks user agents, IPs, geolocations, referrer domains, and UTM parameters into both raw event logs (MongoDB) and aggregated daily tables (PostgreSQL).
- **Security & Rate Limiting**: Ensures application safety via IP-based rate limiting (using Redis) separated into categories (`create`, `redirect`, `read`, `write`) and BCrypt password protection for private links.

## Tech stack
- **Language**: Java 21
- **Framework**: Spring Boot 3.5.15
- **Databases**: 
  - **PostgreSQL**: Relational storage for links, users, and aggregated daily analytics.
  - **MongoDB**: Document storage for raw click events with TTL expiration.
  - **Redis**: Caching hot links and maintaining rate-limit counters.
- **Data Migrations**: Flyway (PostgreSQL)
- **Documentation**: OpenAPI / Swagger UI
- **Testing**: JUnit 5, Testcontainers (PostgreSQL, MongoDB, Redis)
- **Utilities**: Lombok for boilerplate reduction, BCrypt for password hashing.

## Entry points
- **API Entry Points**: `LinkController.java` (`/api/links` for CRUD and stats)
- **Redirect Entry Point**: `RedirectController.java` (`/{code}` for public URL redirection)
- **Application Startup**: `UrlShortenerApplication.java`

## Runtime overview
When the application starts, Flyway runs PostgreSQL migrations to ensure the schema is up to date. The application listens for HTTP requests on port 8080.
- When an API request comes in, the `RateLimitInterceptor` intercepts it, calculates the IP-based limit category from Redis, and either allows or rejects the request (429 Too Many Requests).
- Valid CRUD requests fall through to `LinkController`, execute business logic in `LinkService`, persist to PostgreSQL, and conditionally update the Redis cache.
- Redirect requests hit `RedirectController`, fetch the destination URL via `LinkService` (which heavily relies on Redis for fast reads), and simultaneously trigger an asynchronous analytics job via `AnalyticsService` before issuing an HTTP 302 redirect.
