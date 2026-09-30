# CODEBASE MAP

```text
src/
 ├── main/
 │    ├── java/com/rishi/url_shortener/
 │    │    ├── UrlShortenerApplication.java
 │    │    │      Spring Boot main class; entry point for the JVM.
 │    │    ├── config/
 │    │    │      Global configuration (CORS, Swagger, Redis, Security).
 │    │    ├── controller/
 │    │    │      HTTP entry points for REST APIs and browser redirects.
 │    │    ├── dto/
 │    │    │      Plain Old Java Objects used for request/response bodies and cache shapes.
 │    │    ├── entity/
 │    │    │      JPA and MongoDB models representing DB schemas.
 │    │    ├── exception/
 │    │    │      Domain exceptions (e.g., LinkNotFound) and the global `@ExceptionHandler`.
 │    │    ├── ratelimit/
 │    │    │      Interceptor and service to limit requests per IP via Redis.
 │    │    ├── repository/
 │    │    │      Spring Data interfaces for PostgreSQL and MongoDB access.
 │    │    └── service/
 │    │           Core business logic, analytics tracking, short code generation.
 │    └── resources/
 │         ├── application.properties
 │         │      Base configuration (DB URLs, ports, limits).
 │         ├── application-dev.properties
 │         ├── application-prod.properties
 │         ├── logback-spring.xml
 │         │      Logging configuration.
 │         └── db/migration/
 │                V1__initial_schema.sql (Flyway scripts).
 └── test/
      ├── java/com/rishi/url_shortener/
      │    ├── IntegrationTest.java
      │    ├── ...IntegrationTest.java
      │    │      Tests spinning up full app context with Testcontainers.
      │    ├── config/
      │    │      Testcontainers configuration beans.
      │    ├── controller/
      │    │      WebMvc tests for endpoints.
      │    ├── ratelimit/
      │    └── service/
      │           Unit tests for services (LinkServiceTest, AnalyticsServiceTest).
      └── resources/
           application-test.properties
                  Config used strictly during test runs.
```
