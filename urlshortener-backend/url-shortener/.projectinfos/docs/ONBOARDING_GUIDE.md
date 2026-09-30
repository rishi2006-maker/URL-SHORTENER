# ONBOARDING GUIDE

Welcome to the URL Shortener Backend! This document explains how the project is structured to help you get up to speed quickly.

## How the project starts
This is a Spring Boot application. The main entry point is `com.rishi.url_shortener.UrlShortenerApplication`.
When run, Spring Boot automatically:
1. Starts an embedded Tomcat server on port 8080.
2. Connects to PostgreSQL, MongoDB, and Redis based on credentials in `src/main/resources/application.properties`.
3. Runs Flyway migrations (`db/migration/V1__initial_schema.sql`) to configure the PostgreSQL schema.

To run locally, simply ensure your Docker containers are up (PostgreSQL, Mongo, Redis) and execute `./mvnw spring-boot:run`.

## How requests flow
1. **API Requests**: Fall under `/api/links`. They are intercepted by `RateLimitInterceptor`, validated, mapped in `LinkController`, processed in `LinkService`, and persisted to PostgreSQL.
2. **Redirect Requests**: End users clicking a link hit `/{code}`. This triggers `RedirectController`. The controller asks `LinkService` to resolve the code. The service checks Redis first. If found, it triggers an async task in `AnalyticsService` to log the click, then returns the long URL. The controller returns a 302 Redirect to the browser.

## Where business logic lives
All business logic resides in the `src/main/java/com/rishi/url_shortener/service` folder.
- `LinkService.java`: Logic for checking passwords, generating codes, validating expiry, and caching.
- `AnalyticsService.java`: Logic for parsing User-Agents, extracting UTMs, grouping data, and saving it.

## Where configuration lives
- **Properties**: `src/main/resources/application.properties` (Database URLs, Redis hosts, cache TTLs, API rate limits).
- **Java Config**: `src/main/java/com/rishi/url_shortener/config` (Security, OpenAPI, CORS).

## Where persistence lives
- **Entities**: The shapes of the tables/collections are defined in `src/main/java/com/rishi/url_shortener/entity` (`Link`, `LinkAnalyticsDaily`, `ClickEvent`).
- **Repositories**: Database interactions happen via Spring Data interfaces in `src/main/java/com/rishi/url_shortener/repository`. You will rarely write raw SQL.

## Where authentication lives
There is no system-wide user authentication (no login, no JWTs).
However, **link-level authentication** exists. `SecurityConfig.java` provides a `BCryptPasswordEncoder`. Private links store a password hash. When resolving a private link, `LinkService` compares the provided `?password=...` query parameter against the stored hash.

## Where logging lives
Logging is configured via `src/main/resources/logback-spring.xml`. 
Additionally, there is a `RequestLoggingFilter.java` in the config package that likely intercepts and logs incoming HTTP payloads for debugging purposes.

## Where background jobs live
There are no cron jobs (like `@Scheduled`), but there are **asynchronous workers**. 
`AnalyticsService.recordClickAsync` is annotated with `@Async`. When a user clicks a link, this method fires on a separate thread to save the tracking data without slowing down the user's redirect.

## Where utilities live
- `ShortCodeGenerator.java` in the service package acts as a utility to convert Base10 database IDs into Base62 strings.
- `GlobalExceptionHandler.java` in the exception package is a utility that traps thrown exceptions and turns them into clean HTTP JSON error messages.
