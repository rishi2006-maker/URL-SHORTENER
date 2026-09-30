# ARCHITECTURE

## Folder structure
The codebase follows a standard Maven directory layout.
```text
src/main/java/com/rishi/url_shortener/
 ├── config/       # Spring configuration (Security, WebMvc, Redis, OpenAPI)
 ├── controller/   # REST controllers handling HTTP requests
 ├── dto/          # Data Transfer Objects (Requests, Responses, Cached models)
 ├── entity/       # Domain models mapping to Database schemas (JPA/MongoDB)
 ├── exception/    # Custom exception classes and Global Exception Handler
 ├── ratelimit/    # Interceptors and services for enforcing API rate limits
 ├── repository/   # Spring Data interfaces for DB operations
 └── service/      # Core business logic and use-case implementations
```

## Layered architecture
The architecture rigorously follows a 3-tier Layered Architecture design:
1. **Presentation Layer (Controllers/Interceptors)**: Contains Spring Web `@RestController` and `@Controller` classes. It performs input validation, handles HTTP mapping, and delegates purely to services. 
2. **Business Logic Layer (Services)**: Contains the core rules (e.g., alias uniqueness, password hashing, code generation, expiry validation, and analytics dispatching). Maintains transactional boundaries via `@Transactional`.
3. **Data Access Layer (Repositories)**: Abstracts database access using Spring Data JPA (PostgreSQL) and Spring Data MongoDB. Includes customized queries but keeps business logic out.

## Dependency flow
Dependencies strictly flow inwards or downwards.
- **Controllers** depend on **Services** and **DTOs**.
- **Services** depend on **Repositories**, **Entities**, and other helper **Services** (like `ShortCodeGenerator`).
- **Repositories** depend on **Entities**.
- Cyclic dependencies are avoided. Cross-cutting concerns (Rate Limiting, Exception Handling, Security) wrap the controllers via Interceptors and Filters.

## Module interactions
- **RateLimiter ↔ Controllers**: `RateLimitInterceptor` sits in front of the controllers. If a limit is exceeded, it short-circuits the response immediately without waking the controllers.
- **LinkController ↔ LinkService**: API requests are mapped to DTOs and passed to `LinkService`.
- **RedirectController ↔ LinkService ↔ AnalyticsService**: When a short code is visited, `RedirectController` calls `LinkService.resolveAndTrack`. The service fetches the long URL (often from Redis) and asynchronously delegates click tracking to `AnalyticsService`.

## Design patterns
- **Cache-Aside**: Used in `LinkService` for resolving redirects. The system first checks Redis; on a cache miss, it reads from PostgreSQL and populates Redis. Cache eviction happens on link updates or deletions.
- **Data Transfer Object (DTO)**: Used pervasively to decouple internal entities from the external API contract (`CreateLinkRequest`, `LinkResponse`).
- **Strategy/Interceptor**: `RateLimitInterceptor` applies cross-cutting rules to incoming requests.
- **Fire-and-Forget (Asynchronous processing)**: `AnalyticsService.recordClickAsync` processes tracking logic on a separate background thread (via `@Async`) so redirects are not blocked.

## SOLID usage
- **Single Responsibility Principle (SRP)**: Classes are highly focused. `ShortCodeGenerator` only generates codes. `LinkCacheService` only handles Redis operations. `RateLimitInterceptor` only handles rate limiting.
- **Dependency Inversion Principle (DIP)**: Controllers and services depend on abstractions (Spring Data repository interfaces) rather than concrete database implementations.

## DRY usage
- **Global Exception Handling**: Instead of try/catch blocks in every controller, a `GlobalExceptionHandler` (implied by the exceptions package) centralizes error mapping (e.g., mapping `LinkNotFoundException` to HTTP 404).
- **Reusable DTO Mapping**: Entities implement `fromEntity(...)` methods (like `LinkResponse.fromEntity`) to standardize transformations without duplicating logic.

## Important abstractions
- **Spring Data Repositories**: Abstracts away SQL and Mongo query construction, providing standard CRUD without boilerplate.
- **Spring Cache / RedisTemplate**: Abstracts the underlying Redis connection and operations, allowing the cache-aside mechanism to operate cleanly.
