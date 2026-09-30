# SECURITY REVIEW

## Security mechanisms
- **Rate Limiting**: Custom `RateLimitInterceptor` protects against brute force attacks, denial of service, and API abuse. Limits are strictly separated by action (create, redirect, read, write) on a per-IP basis.
- **Privacy Hashing**: IP addresses in raw click logs are hashed using SHA-256 (`AnalyticsService.hashIpAddress()`) to maintain GDPR compliance and prevent storage of Personally Identifiable Information (PII).

## Authentication
- **Global Auth**: None. The APIs do not require API keys, OAuth, or sessions. The endpoints are publicly exposed (see `SecurityConfig.java` where `anyRequest().permitAll()` is explicitly set).

## Authorization (Link Level)
- **Private Links**: Users can secure a link by setting `isPrivate=true` and providing a password during link creation.
- **Password Protection**: Passwords are mathematically hashed via BCrypt before being saved to PostgreSQL (`link.setPasswordHash(...)`).
- **Access Control**: Attempting to resolve a private short code without the `?password=` parameter yields a 401 Unauthorized. The provided password is cryptographically verified against the hash using Spring Security's `BCryptPasswordEncoder.matches()`.

## Validation
- **Input Sanitization**: Strings like `longUrl` and `alias` are trimmed before persistence.
- **Type Checking**: Spring Boot Validation (`@Valid`) prevents malformed JSON payloads from reaching the business logic.
- **IP Spoofing Protection**: `RateLimitInterceptor` and `RedirectController` check `X-Forwarded-For` and `X-Real-IP` headers securely, defaulting to `request.getRemoteAddr()` to prevent trivial spoofing (assuming the server runs behind a trusted reverse proxy that strips malicious forwarded headers).

## Secrets management
- **Configuration**: Sensitive credentials for databases (`DATABASE_PASSWORD`, `REDIS_PASSWORD`) are not hardcoded. They are injected via Environment Variables in `application.properties` (e.g., `${DATABASE_PASSWORD:rishi2006}`). (Note: The default fallback `rishi2006` is present for local dev but overridden in production).
