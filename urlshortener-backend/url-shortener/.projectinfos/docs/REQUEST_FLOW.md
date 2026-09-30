# REQUEST FLOW

This traces the hot path request flow for a URL redirection.

**Scenario**: A user visits `http://localhost:8080/xyz123` in their browser.

1. **Client**
   - The browser sends an HTTP `GET /xyz123` request, including headers (`User-Agent`, `Referer`, `X-Forwarded-For`).

2. **DispatcherServlet / Filter Chain**
   - Spring Boot receives the request.
   - Cross-cutting filters (like `RequestLoggingFilter` and Security) inspect the request. Because `SecurityConfig` allows all requests, it passes through.

3. **RateLimitInterceptor**
   - Intercepts the request before it reaches the controller.
   - Extracts the request method (`GET`) and path (`/xyz123`).
   - Identifies the category as `redirect` (since it's not starting with `/api/`).
   - Queries Redis (via `RateLimiterService`) for the IP's usage within the current minute window.
   - If limit exceeded, returns `429 Too Many Requests` and halts.
   - Otherwise, injects `X-RateLimit-*` headers into the response and proceeds.

4. **RedirectController**
   - The `GET /{code}` route matches `xyz123`.
   - The controller extracts tracking metadata: `User-Agent`, `Referer`, Client IP, and UTM marketing parameters (from query string).
   - Calls `linkService.resolveAndTrack(code, password, userAgent, referer, clientIp, utmParams)`.

5. **LinkService (Cache-Aside Strategy)**
   - Queries `LinkCacheService` (Redis) for the short code `xyz123`.
   - **Cache Hit**: Validates active status, expiry, and password. Skips the database read.
   - **Cache Miss**: Queries `LinkRepository` (PostgreSQL) to find the Link. Validates rules, then writes the `CachedLink` DTO into Redis.
   - Triggers an atomic increment on the link's click count in PostgreSQL (`linkRepository.incrementClickCount(shortCode)`).
   - Calls `analyticsService.recordClickAsync(...)`.
   - Returns the destination `longUrl` to the Controller.

6. **AnalyticsService (Asynchronous Thread)**
   - Executes on a separate background thread pool (via `@Async`).
   - Parses the `User-Agent` to determine Browser, OS, and Device Type.
   - Extracts the Referrer domain.
   - Hashes the IP address for privacy (SHA-256).
   - **MongoDB Operation**: Builds a raw `ClickEvent` document containing all granular request context and saves it to the `click_events` collection (which has a 90-day TTL index).
   - **PostgreSQL Operation**: Calls an upsert operation on `LinkAnalyticsDailyRepository` to atomically increment the aggregated daily stats for that link, date, country, device, and referrer.

7. **RedirectController (Response)**
   - Receives the `longUrl` from `LinkService`.
   - Sets the HTTP status to `302 FOUND`.
   - Calls `response.sendRedirect(longUrl)`, passing the header back to the client.

8. **Client**
   - Receives the `302` response and immediately navigates to the destination URL.
