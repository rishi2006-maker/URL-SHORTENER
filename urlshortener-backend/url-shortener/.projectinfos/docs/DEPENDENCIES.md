# DEPENDENCIES

Based on `pom.xml`, here is a breakdown of all major dependencies in the project.

## Core Spring Boot Starters
- **`spring-boot-starter-web`**: Provides Tomcat embedded server and Spring MVC for building REST APIs and the redirect controller. Actively used in `LinkController` and `RedirectController`.
- **`spring-boot-starter-validation`**: Provides Hibernate Validator (JSR-380) for `@Valid` annotations in controllers to validate DTOs. Actively used.
- **`spring-boot-starter-security`**: Provides Spring Security. Actively used, but primarily to provide `BCryptPasswordEncoder` for private links, as HTTP security is explicitly disabled via `SecurityConfig`.
- **`spring-boot-starter-actuator`**: Provides production-ready features (health checks, metrics). Configured in `application.properties` to expose health, info, and metrics.

## Data & Persistence
- **`spring-boot-starter-data-jpa`**: Provides Hibernate ORM for interacting with PostgreSQL. Actively used in repositories like `LinkRepository`.
- **`postgresql`**: JDBC Driver for connecting to the PostgreSQL database. Required at runtime.
- **`flyway-core` & `flyway-database-postgresql`**: Database migration tools. Actively used to execute `V1__initial_schema.sql` on startup to define tables.
- **`spring-boot-starter-data-mongodb`**: Spring Data for MongoDB. Actively used by `ClickEventRepository` for storing unstructured, high-volume click logs.

## Caching & Rate Limiting
- **`spring-boot-starter-data-redis`**: Provides `RedisTemplate`. Actively used by the cache-aside pattern in `LinkService` and the `RateLimiterService`.
- **`spring-boot-starter-cache`**: Spring's caching abstraction. Present to support caching features, potentially used in conjunction with Redis.

## Documentation & Utilities
- **`springdoc-openapi-starter-webmvc-ui`**: Generates Swagger UI and OpenAPI 3 specs automatically from `@Operation` and `@ApiResponse` annotations found in the controllers. Actively used.
- **`lombok`**: Boilerplate reduction library. Actively used for `@RequiredArgsConstructor`, `@Getter`, `@Setter`, `@Builder`, `@Data` across entities, DTOs, and controllers.

## Testing
- **`spring-boot-starter-test`**: Provides JUnit 5, Mockito, and Spring Test context.
- **`spring-boot-testcontainers` & Testcontainer Modules (`junit-jupiter`, `mongodb`, `postgresql`, `testcontainers-redis`)**: Uses Docker to spin up ephemeral PostgreSQL, MongoDB, and Redis instances during integration tests to ensure tests run against real infrastructure rather than in-memory mocks (e.g. H2). Actively used in the `test/` directory.

## Runtime Impact
- **PostgreSQL**: Hard dependency. The application will fail to start if the JDBC connection is refused.
- **Redis**: Hard dependency. Required for both rate-limiting intercepts and link caching.
- **MongoDB**: Hard dependency. Required for the analytics asynchronous worker to save events.
