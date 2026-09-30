# FOLDER GUIDE

## `src/main/java/com/rishi/url_shortener/config`
- **Purpose**: Houses Spring Boot configuration classes.
- **Responsibilities**: Bootstrapping beans and setting up global rules for Security, WebMvc, Redis Caching, OpenAPI, and Interceptor registration.
- **Entry point**: Configuration applies globally during startup.
- **Important files**: `SecurityConfig.java`, `RateLimitInterceptor.java` (registered here via `WebMvcConfig.java` - assumed).
- **Dependencies**: Spring context, Spring Security, Swagger.

## `src/main/java/com/rishi/url_shortener/controller`
- **Purpose**: Defines the HTTP API layer.
- **Responsibilities**: Maps HTTP requests (GET, POST, PATCH, DELETE) to Java methods, validates input, calls Services, and returns HTTP responses.
- **Entry point**: Web requests entering Tomcat hit these classes via Spring Web.
- **Important files**: `LinkController.java` (REST APIs), `RedirectController.java` (302 redirects).
- **Dependencies**: DTOs, Services, Swagger annotations.

## `src/main/java/com/rishi/url_shortener/dto`
- **Purpose**: Defines Data Transfer Objects.
- **Responsibilities**: Encapsulates data sent to and from the API to decouple the internal domain (Entities) from the external contract. Also used for caching models.
- **Important files**: `CreateLinkRequest.java`, `LinkResponse.java`, `CachedLink.java`.
- **Dependencies**: Validation framework (`@Valid`, etc.), Lombok.

## `src/main/java/com/rishi/url_shortener/entity`
- **Purpose**: Domain models mapped to Databases.
- **Responsibilities**: Defines the shape of the data stored in PostgreSQL and MongoDB. Contains no business logic beyond simple expiry checks.
- **Important files**: `Link.java`, `ClickEvent.java`, `LinkAnalyticsDaily.java`.
- **Dependencies**: JPA (`@Entity`), Spring Data MongoDB (`@Document`).

## `src/main/java/com/rishi/url_shortener/exception`
- **Purpose**: Error handling.
- **Responsibilities**: Defines custom domain exceptions and centralized logic to convert Java exceptions to HTTP JSON responses.
- **Important files**: `GlobalExceptionHandler.java`, `LinkNotFoundException.java`.

## `src/main/java/com/rishi/url_shortener/ratelimit`
- **Purpose**: API usage protection.
- **Responsibilities**: IP-based rate limiting via Redis token bucket or counter algorithms. Short-circuits excessive requests.
- **Entry point**: `RateLimitInterceptor.java` intercepts requests before they reach controllers.
- **Important files**: `RateLimitInterceptor.java`, `RateLimiterService.java`, `RateLimitConfig.java`.
- **Dependencies**: Redis, Servlet API.

## `src/main/java/com/rishi/url_shortener/repository`
- **Purpose**: Data Access Layer.
- **Responsibilities**: Provides methods to read/write/update data in PostgreSQL and MongoDB without writing raw queries.
- **Important files**: `LinkRepository.java`, `ClickEventRepository.java`, `LinkAnalyticsDailyRepository.java`.
- **Dependencies**: Spring Data JPA, Spring Data MongoDB, Entities.

## `src/main/java/com/rishi/url_shortener/service`
- **Purpose**: Core Business Logic.
- **Responsibilities**: Executes rules (alias uniqueness, passwords), implements caching (cache-aside), manages DB transactions, and asynchronously dispatches analytics.
- **Important files**: `LinkService.java`, `AnalyticsService.java`.
- **Dependencies**: Repositories, Redis services, password encoders.

## `src/main/resources/db/migration`
- **Purpose**: Database schema management.
- **Responsibilities**: Contains raw SQL scripts to build and update the PostgreSQL schema version-by-version.
- **Entry point**: Executed by Flyway during application boot.
- **Important files**: `V1__initial_schema.sql`.
- **Dependencies**: Flyway.
