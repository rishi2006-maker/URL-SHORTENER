# PERFORMANCE REVIEW

## Current architecture
The system is built for read-heavy workloads (typical of URL shorteners). The critical path—redirecting a user from a short code to a long URL—is highly optimized. It decouples the act of resolving the URL from the act of recording the analytics.

## Current caching
- **Cache-Aside Pattern**: `LinkService.resolveAndTrack()` relies heavily on Redis. 
  - **Hit**: Redis returns the long URL, Active status, Expiry, and Password Hash. The database is bypassed entirely for read operations.
  - **Miss**: Falls back to PostgreSQL, then writes the result to Redis to warm the cache for subsequent requests.
- **TTL**: Cache entries have a TTL (Time-To-Live) defined in `application.properties` (`app.cache.link-ttl-seconds=3600`, 1 hour), ensuring memory is freed.
- **Eviction**: When a link is updated or deleted, `linkCacheService.evictLink()` immediately purges the Redis entry to prevent stale redirects.

## Current database usage
- **PostgreSQL**: Used for strong consistency (Links). The `click_count` increment is implemented as an atomic SQL `UPDATE` statement via the repository (`incrementClickCount`), bypassing the Hibernate read-modify-write cycle to prevent race conditions.
- **MongoDB**: Used for high-throughput write-heavy workloads (ClickEvents). Mongo easily absorbs the raw event stream.

## Current bottlenecks
- **Synchronous Click Increment**: While raw analytics are saved asynchronously on a background thread, the `LinkRepository.incrementClickCount(shortCode)` is executed synchronously during the redirect hot path. This means every redirect still requires a write to PostgreSQL, which could become a bottleneck under extreme load, despite the read being cached.
- **Background Thread Pool**: `AnalyticsService.recordClickAsync` uses `@Async`. By default, Spring uses a SimpleAsyncTaskExecutor which creates a new thread for every task rather than pooling. If not configured correctly (not explicitly seen in the config files read), this could lead to thread exhaustion under heavy traffic.
