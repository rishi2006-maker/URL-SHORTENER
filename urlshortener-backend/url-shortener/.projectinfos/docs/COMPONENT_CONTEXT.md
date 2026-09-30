# COMPONENT CONTEXT

## `LinkController`
- **Responsibility**: Provides RESTful CRUD APIs for managing links.
- **Inputs**: JSON payloads containing `CreateLinkRequest`, `UpdateLinkRequest`, pagination params.
- **Outputs**: JSON `LinkResponse`, `PagedResponse`, `LinkStatsResponse`.
- **Dependencies**: `LinkService`, `AnalyticsService`.
- **Side effects**: None directly; delegates database state changes to the service layer.

## `RedirectController`
- **Responsibility**: Intercepts visits to short codes, triggers analytics, and bounces the user to the long URL.
- **Inputs**: The `{code}` path variable, `?password=` query param, HTTP Request (for extracting headers/IP).
- **Outputs**: HTTP 302 Redirect via `HttpServletResponse`.
- **Dependencies**: `LinkService`.
- **Side effects**: Triggers an asynchronous click tracking process.

## `LinkService`
- **Responsibility**: Orchestrates core business rules for links. Manages the cache-aside pattern.
- **Inputs**: DTOs from controllers, raw short codes, headers for analytics.
- **Outputs**: DTOs or primitive long URLs back to controllers.
- **Dependencies**: `LinkRepository`, `LinkCacheService`, `AnalyticsService`, `ShortCodeGenerator`, `BCryptPasswordEncoder`.
- **Side effects**: Modifies PostgreSQL rows. Modifies Redis cache. Enqueues Async background jobs.

## `AnalyticsService`
- **Responsibility**: Parses raw HTTP metadata into structured dimensions (Browser, OS, Geo) and saves them for dashboards.
- **Inputs**: Raw IPs, User-Agent strings, Referer strings.
- **Outputs**: Void (for writes), or `List<LinkStatsResponse>` (for reads).
- **Dependencies**: `ClickEventRepository` (Mongo), `LinkAnalyticsDailyRepository` (PG), `LinkRepository`.
- **Side effects**: Performs an upsert in PostgreSQL and an insert in MongoDB on a background thread.

## `RateLimitInterceptor`
- **Responsibility**: Blocks abusive traffic on a per-IP basis.
- **Inputs**: Incoming HTTP Request.
- **Outputs**: Boolean (true to proceed, false to halt). Directly writes HTTP 429 response if halted.
- **Dependencies**: `RateLimiterService`, `RateLimitConfig`.
- **Side effects**: Updates rate limit counters in Redis.

## `ShortCodeGenerator` (Inferred context)
- **Responsibility**: Transforms integers (like a database ID) into a short alphanumeric string (Base62 encoding).
- **Inputs**: `long` database ID.
- **Outputs**: `String` short code.
- **Dependencies**: None. Pure computational class.
- **Side effects**: None. Pure function.

## `Link` (Entity)
- **Responsibility**: Holds the state of a shortened URL.
- **Inputs**: Setup via builder.
- **Outputs**: Data fields (URL, password hash, status).
- **Dependencies**: None.
- **Side effects**: Provides `@PrePersist` and `@PreUpdate` hooks to automatically manage timestamps.
