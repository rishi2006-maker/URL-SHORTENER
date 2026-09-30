# CONTEXT SUMMARY

**Project Name**: URL Shortener Backend
**Tech**: Java 21, Spring Boot 3.5, PostgreSQL, MongoDB, Redis, Flyway.

## Mental Model
This project is a high-performance URL shortener built for speed on the read-path and comprehensive analytics collection on the backend. 

Think of the application in two halves:
1. **The Management APIs (`LinkController`)**: Standard CRUD operations where users create short links, set aliases, add passwords, or specify expiry dates. This writes heavily to PostgreSQL.
2. **The Redirect Engine (`RedirectController`)**: The hot path. When a user visits a short code, the system aggressively uses Redis (cache-aside) to instantly retrieve the destination URL and return a 302 redirect.

To prevent the redirect engine from slowing down, **Analytics are decoupled**. As the 302 redirect is sent, a background thread (`@Async` in `AnalyticsService`) is spun up. This thread parses the user's browser, OS, and IP, then writes a granular log to MongoDB and updates an aggregated daily counter in PostgreSQL.

## Key Mechanisms
- **Rate Limiting**: Custom interceptor uses Redis to enforce distinct rate limits for creates, reads, writes, and redirects.
- **Short Codes**: Generated via Base62 encoding of the PostgreSQL sequential ID + a large base offset (e.g., 100,000,000) to ensure codes look random but remain unique and collision-free.
- **Caching**: Redis caches the `CachedLink` DTO. Evicted upon link update/deletion.
- **Security**: No global auth, but individual links can be password protected using BCrypt hashing.
- **Data Retention**: Raw click data in MongoDB uses a TTL index to auto-delete after 90 days, while PostgreSQL keeps the daily aggregated counts forever.

This is a strictly layered, highly cohesive, Spring Boot microservice designed specifically to separate the fast redirect path from the slow analytics and management paths.
