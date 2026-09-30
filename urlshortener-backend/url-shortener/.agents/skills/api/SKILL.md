---
name: api
description: >
  Backend API development guide for the URL Shortener project.
  Load when building any Spring Boot endpoint, service, repository, DTO,
  configuration class, or middleware. Covers the Controller → Service →
  Repository layered architecture, endpoint specs, error handling, and
  the transition from prototype to production backend.
---

# API — Spring Boot Backend Development Guide

> **Load when building any backend endpoint, service, repository, or DTO.**

---

## 1. Backend Stack

| Technology       | Version | Purpose                                       |
| ---------------- | ------- | --------------------------------------------- |
| Spring Boot      | 3.x     | REST API framework                             |
| Java             | 21      | Backend language                               |
| Spring Data JPA  | —       | PostgreSQL ORM layer                           |
| Spring Data MongoDB | —    | MongoDB document access                        |
| Spring Data Redis | —      | Redis cache and rate limit operations           |
| PostgreSQL       | 16+     | Links master data, aggregated analytics         |
| Redis (Upstash)  | —       | Link cache, rate limiting, click counters       |
| MongoDB Atlas    | —       | Raw click events                               |
| Maven/Gradle     | —       | Build tool                                     |

---

## 2. Layered Architecture

```
HTTP Request
    ↓
Controller        — Receives request, validates input shape, delegates to Service
    ↓
Service           — Business logic, orchestration, calls Repository
    ↓
Repository        — Data access, database queries
    ↓
Database          — PostgreSQL / Redis / MongoDB
```

### Layer Rules

| Layer        | Can Call          | Cannot Call       | Returns              |
| ------------ | ----------------- | ----------------- | -------------------- |
| Controller   | Service           | Repository, DB    | ResponseEntity + DTO |
| Service      | Repository, other Services | Controller | Domain objects / DTOs |
| Repository   | Database          | Service, Controller | Entities / Documents |

**Never let a Controller talk directly to a Repository.**
**Never let a Repository contain business logic.**
**Never expose JPA entities in API responses — always use DTOs.**

---

## 3. Package Structure

```
src/main/java/com/snip/
├── controller/
│   ├── LinkController.java          # POST /api/links, GET /api/links
│   ├── RedirectController.java      # GET /{code} — the hot path
│   └── AnalyticsController.java     # GET /api/links/{code}/stats
├── service/
│   ├── LinkService.java             # Link CRUD business logic
│   ├── RedirectService.java         # Redirect lookup + cache logic
│   ├── AnalyticsService.java        # Click recording + stats retrieval
│   ├── Base62Service.java           # ID → short code encoding
│   └── RateLimitService.java        # Token bucket rate limiting
├── repository/
│   ├── LinkRepository.java          # JPA — PostgreSQL links table
│   ├── LinkAnalyticsRepository.java # JPA — daily aggregated analytics
│   └── ClickEventRepository.java   # Spring Data MongoDB — click events
├── model/
│   ├── Link.java                    # JPA entity for links table
│   ├── LinkAnalyticsDaily.java      # JPA entity for aggregated analytics
│   └── ClickEvent.java             # MongoDB document for click events
├── dto/
│   ├── LinkCreateRequest.java       # Incoming: longUrl, alias, expiryDays
│   ├── LinkResponse.java           # Outgoing: shortCode, shortUrl, createdAt
│   ├── LinkStatsResponse.java      # Outgoing: click data, breakdowns
│   └── ErrorResponse.java          # Outgoing: error code, message, timestamp
├── config/
│   ├── RedisConfig.java            # Redis connection + template beans
│   ├── CorsConfig.java             # CORS for Next.js frontend
│   └── AsyncConfig.java            # Thread pool for fire-and-forget analytics
├── exception/
│   ├── LinkNotFoundException.java   # 404 — short code not found
│   ├── LinkExpiredException.java    # 410 — link expired or inactive
│   ├── AliasAlreadyExistsException.java  # 409 — custom alias taken
│   ├── RateLimitExceededException.java   # 429 — too many requests
│   └── GlobalExceptionHandler.java       # @ControllerAdvice
└── util/
    └── Base62Encoder.java           # Static Base62 encode/decode methods
```

---

## 4. Endpoint Specifications

### POST /api/links — Create Short Link

```
Request:
    POST /api/links
    Content-Type: application/json

    {
        "longUrl": "https://example.com/very-long-path",  // required
        "alias": "my-product",                              // optional
        "title": "Example Link",                            // optional
        "expiryDays": 30                                    // optional, null = never
    }

Response (201 Created):
    {
        "id": 100000042,
        "shortCode": "5WC3o",
        "shortUrl": "https://snip.to/5WC3o",
        "longUrl": "https://example.com/very-long-path",
        "title": "Example Link",
        "isActive": true,
        "expiresAt": "2026-07-21T00:00:00Z",
        "createdAt": "2026-06-21T00:00:00Z"
    }

Errors:
    400 — Invalid URL format, invalid alias format, alias too long
    409 — Alias already exists
    429 — Rate limit exceeded
```

### GET /{code} — Redirect (Hot Path)

```
Request:
    GET /5WC3o

Response (302 Found):
    Location: https://example.com/very-long-path

Errors:
    404 — Short code not found
    410 — Link expired or deactivated

Performance Target: < 100ms total including Redis lookup
```

### GET /api/links — List User's Links

```
Request:
    GET /api/links?page=0&size=20&search=example

Response (200 OK):
    {
        "content": [ ...LinkResponse objects... ],
        "page": 0,
        "size": 20,
        "totalElements": 42,
        "totalPages": 3
    }
```

### GET /api/links/{code}/stats — Link Analytics

```
Request:
    GET /api/links/5WC3o/stats

Response (200 OK):
    {
        "shortCode": "5WC3o",
        "totalClicks": 1247,
        "dailyClicks": [
            { "date": "2026-06-20", "clicks": 42 },
            { "date": "2026-06-21", "clicks": 58 }
        ],
        "deviceBreakdown": [
            { "device": "MOBILE", "percentage": 54 },
            { "device": "DESKTOP", "percentage": 38 },
            { "device": "TABLET", "percentage": 8 }
        ],
        "countryBreakdown": [
            { "country": "IN", "clicks": 847 },
            { "country": "US", "clicks": 231 }
        ],
        "referrerBreakdown": [
            { "source": "Direct", "clicks": 521 },
            { "source": "Twitter", "clicks": 312 }
        ]
    }

Errors:
    404 — Short code not found
```

### PATCH /api/links/{code} — Update Link

```
Request:
    PATCH /api/links/5WC3o
    Content-Type: application/json

    {
        "title": "Updated Title",         // optional
        "isActive": false                  // optional — deactivate
    }

Response (200 OK):
    { ...updated LinkResponse... }

Side Effect:
    If isActive changed → invalidate Redis cache for this code
```

### DELETE /api/links/{code} — Delete Link

```
Request:
    DELETE /api/links/5WC3o

Response:
    204 No Content

Side Effect:
    Delete from PostgreSQL + invalidate Redis cache
```

---

## 5. Key Service Implementations

### Base62 Encoding (Must Match Frontend)

```java
public class Base62Encoder {
    private static final String CHARS =
        "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789";
    private static final int BASE = 62;

    // Start ID — NEVER CHANGE THIS
    public static final long BASE_COUNTER_START = 100_000_000L;

    public static String encode(long id) {
        if (id == 0) return String.valueOf(CHARS.charAt(0));

        StringBuilder sb = new StringBuilder();
        while (id > 0) {
            sb.append(CHARS.charAt((int)(id % BASE)));
            id /= BASE;
        }
        return sb.reverse().toString();
    }

    public static long decode(String code) {
        long result = 0;
        for (char c : code.toCharArray()) {
            result = result * BASE + CHARS.indexOf(c);
        }
        return result;
    }
}
```

### Redirect Service (Hot Path)

```java
@Service
public class RedirectService {

    private final RedisTemplate<String, String> redis;
    private final LinkRepository linkRepo;
    private final AnalyticsService analytics;

    public String resolve(String shortCode) {
        // 1. Try Redis first (< 1ms)
        String cached = redis.opsForValue().get("link:" + shortCode);
        if (cached != null) {
            LinkCacheDto dto = parse(cached);
            if (!dto.isActive()) throw new LinkExpiredException();
            if (dto.isExpired()) throw new LinkExpiredException();
            // Fire analytics async — NEVER block redirect
            analytics.recordClickAsync(shortCode, dto.getLinkId());
            return dto.getLongUrl();
        }

        // 2. Redis miss — fall through to PostgreSQL (5-20ms)
        Link link = linkRepo.findByShortCode(shortCode)
            .orElseThrow(() -> new LinkNotFoundException(shortCode));

        if (!link.isActive()) throw new LinkExpiredException();
        if (link.isExpired()) throw new LinkExpiredException();

        // 3. Populate cache for next time
        cacheLink(link);

        // 4. Fire analytics async
        analytics.recordClickAsync(shortCode, link.getId());

        return link.getLongUrl();
    }
}
```

### Async Analytics (Fire-and-Forget)

```java
@Service
public class AnalyticsService {

    @Async("analyticsExecutor")  // Custom thread pool
    public void recordClickAsync(String shortCode, Long linkId) {
        try {
            ClickEvent event = ClickEvent.builder()
                .shortCode(shortCode)
                .linkId(linkId)
                .timestamp(Instant.now())
                .ipAddress(hashIp(request.getRemoteAddr()))
                .userAgent(request.getHeader("User-Agent"))
                .referer(request.getHeader("Referer"))
                .deviceType(parseDeviceType(request))
                .build();

            clickEventRepository.save(event);  // MongoDB
            incrementDailyAggregate(linkId);    // PostgreSQL
        } catch (Exception e) {
            // Log but NEVER propagate — redirect already sent
            log.warn("Analytics recording failed for {}: {}", shortCode, e.getMessage());
        }
    }
}
```

---

## 6. Error Handling

### Global Exception Handler

```java
@ControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(LinkNotFoundException.class)
    public ResponseEntity<ErrorResponse> handleNotFound(LinkNotFoundException e) {
        return ResponseEntity.status(404).body(
            new ErrorResponse("LINK_NOT_FOUND", e.getMessage())
        );
    }

    @ExceptionHandler(LinkExpiredException.class)
    public ResponseEntity<ErrorResponse> handleExpired(LinkExpiredException e) {
        return ResponseEntity.status(410).body(
            new ErrorResponse("LINK_EXPIRED", "This link has expired or been deactivated")
        );
    }

    @ExceptionHandler(AliasAlreadyExistsException.class)
    public ResponseEntity<ErrorResponse> handleConflict(AliasAlreadyExistsException e) {
        return ResponseEntity.status(409).body(
            new ErrorResponse("ALIAS_TAKEN", "This alias is already in use")
        );
    }

    @ExceptionHandler(RateLimitExceededException.class)
    public ResponseEntity<ErrorResponse> handleRateLimit(RateLimitExceededException e) {
        return ResponseEntity.status(429)
            .header("Retry-After", String.valueOf(e.getRetryAfterSeconds()))
            .body(new ErrorResponse("RATE_LIMIT_EXCEEDED", "Too many requests"));
    }
}
```

### Error Response DTO

```java
public record ErrorResponse(
    String code,
    String message,
    Instant timestamp
) {
    public ErrorResponse(String code, String message) {
        this(code, message, Instant.now());
    }
}
```

---

## 7. Testing Strategy

### Level 1 — API Testing (Postman / curl)

```bash
# Create link
curl -X POST http://localhost:8080/api/links \
  -H "Content-Type: application/json" \
  -d '{"longUrl":"https://google.com"}'

# Expected: 201 with shortCode in response

# Redirect
curl -I http://localhost:8080/5WBTo
# Expected: 302, Location: https://google.com

# Stats
curl http://localhost:8080/api/links/5WBTo/stats
# Expected: 200 with click data
```

### Level 2 — Database Verification

```sql
-- After creating a link:
SELECT * FROM links WHERE short_code = '5WBTo';
-- Verify: row exists, long_url correct, is_active = true

-- After redirect:
SELECT * FROM link_analytics_daily WHERE link_id = 100000000;
-- Verify: click_count incremented
```

### Level 3 — Redirect Verification

Open browser: `http://localhost:8080/5WBTo`
Expected: Browser redirects to `https://google.com`

### Level 4 — End-to-End

```
Frontend → POST /api/links → DB insert → Redis cache
Frontend → GET /{code} → Redis hit → 302 redirect → Analytics recorded
```

---

## 8. Configuration

### application.yml

```yaml
server:
  port: 8080

spring:
  datasource:
    url: jdbc:postgresql://${DB_HOST}:5432/${DB_NAME}
    username: ${DB_USER}
    password: ${DB_PASS}
  jpa:
    hibernate:
      ddl-auto: validate    # Never auto-create in production
    show-sql: false
  data:
    mongodb:
      uri: ${MONGO_URI}
    redis:
      host: ${REDIS_HOST}
      port: ${REDIS_PORT}
      password: ${REDIS_PASSWORD}

app:
  base-url: ${BASE_URL:http://localhost:8080}
  base62:
    start-id: 100000000     # NEVER CHANGE
  rate-limit:
    authenticated: 10       # links per minute
    anonymous: 3            # links per minute
  cache:
    link-ttl-seconds: 3600  # 1 hour
  analytics:
    thread-pool-size: 4
    mongodb-ttl-days: 90
```

### CORS Configuration

```java
@Configuration
public class CorsConfig implements WebMvcConfigurer {
    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/api/**")
            .allowedOrigins("http://localhost:3000", "${FRONTEND_URL}")
            .allowedMethods("GET", "POST", "PATCH", "DELETE")
            .allowedHeaders("*");
    }
}
```

---

## 9. Security Considerations from Research

Based on the "Gone in Six Characters" research paper:

### URL Enumeration Prevention

- **Never use sequential short codes directly** — Base62 of large offset ID obscures sequence.
- **Rate limit redirect scans** — detect rapid sequential access patterns.
- **Monitor for enumeration** — alert on IPs accessing > N non-existent codes/minute.

### Short URL ≠ Access Control

- A short URL is **not** a security mechanism.
- Never treat "knowing the URL" as equivalent to "having permission."
- Sensitive destinations must require their own authentication.
- Display privacy warnings on link creation.

### Abuse Prevention

- Validate destination URL format on creation.
- Check against phishing/malware blocklists (future: Google Safe Browsing API).
- Provide report-abuse mechanism.
- Rate limit link creation per user and per IP.

### What to Say in Interviews

> "A major challenge in URL shortening is URL enumeration. If short codes are
> predictable or the code space is small, attackers can brute-force valid URLs.
> Research like 'Gone in Six Characters' showed cloud services were vulnerable
> because they treated short URLs as access control. Our system mitigates this
> with non-sequential IDs, rate limiting, large token spaces, and never treating
> the URL itself as a security mechanism."
