---
name: architecture
description: >
  System architecture and design reference for the URL Shortener project.
  Load when making design decisions, explaining the system, preparing for
  system design interviews, or evaluating architectural trade-offs.
---

# Architecture — System Design Reference

> **Load this skill when making design decisions, explaining the system, or doing interview prep.**

---

## High-Level Architecture

```
User clicks short link
        ↓
Next.js / CDN edge (optional)
        ↓
Spring Boot redirect endpoint
        ↓
Redis cache lookup (O(1), < 1ms)
    → HIT: redirect immediately, fire analytics event async
    → MISS: PostgreSQL lookup, cache result, redirect
        ↓
Analytics event → async queue → MongoDB click_events collection
```

---

## Data Flow Diagrams

### Link Creation Flow

```
User submits long URL + optional alias + optional expiry
        ↓
POST /api/links
        ↓
Spring Boot LinkController
    → Validate URL format (regex + java.net.URL)
    → Validate alias (if provided): regex, length, uniqueness
    → Check rate limit (Redis token bucket)
        ↓
LinkService.createLink()
    → If no alias: insert row into PostgreSQL → get auto-increment ID → Base62 encode
    → If alias: validate uniqueness → insert with alias as short_code
    → Set expires_at if expiry provided
        ↓
Cache new link in Redis
    → key: "link:{shortCode}"
    → value: JSON { longUrl, isActive, expiresAt, linkId }
    → TTL: 1 hour
        ↓
Return 201 Created with LinkResponseDto
```

### Redirect Flow (Hot Path — must be < 100ms)

```
GET /{shortCode}
        ↓
Spring Boot RedirectController
        ↓
Redis lookup: GET "link:{shortCode}"
    → HIT: parse JSON, check isActive + expiresAt
    → MISS: PostgreSQL lookup
        → NOT FOUND: return 404
        → FOUND: populate Redis cache, proceed
        ↓
Check link validity:
    → Inactive: return 410 Gone
    → Expired: return 410 Gone
    → Active: proceed to redirect
        ↓
302 Redirect to longUrl  ← Response sent to user HERE
        ↓  (async, after response)
Fire analytics event (fire-and-forget):
    → Parse User-Agent (device type)
    → Parse IP → country/city (geo lookup)
    → Parse Referer header
    → Insert click_event document into MongoDB
    → Increment daily aggregate in PostgreSQL
```

### Analytics Query Flow

```
GET /api/links/{code}/stats
        ↓
AnalyticsController
        ↓
PostgreSQL: link_analytics_daily (aggregated, fast)
MongoDB: click_events (raw, for detailed drilldown)
        ↓
Return StatsResponseDto
```

---

## Database Design

### PostgreSQL — Source of Truth

```sql
-- Links table — master record for every short link
CREATE TABLE links (
    id              BIGSERIAL       PRIMARY KEY,
    short_code      VARCHAR(20)     NOT NULL UNIQUE,
    long_url        TEXT            NOT NULL,
    user_id         INTEGER         REFERENCES users(id),
    title           VARCHAR(200),
    is_active       BOOLEAN         NOT NULL DEFAULT TRUE,
    expires_at      TIMESTAMPTZ,
    created_at      TIMESTAMPTZ     NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_short_code_format CHECK (short_code ~ '^[a-zA-Z0-9_-]+$')
);

-- Index strategy (optimized for the two main query patterns)
CREATE INDEX idx_links_short_code ON links(short_code);          -- Redirect lookup
CREATE INDEX idx_links_user_id ON links(user_id) WHERE user_id IS NOT NULL;  -- Dashboard
CREATE INDEX idx_links_expires_at ON links(expires_at) WHERE expires_at IS NOT NULL;  -- Cleanup

-- Aggregated daily analytics — not raw clicks
CREATE TABLE link_analytics_daily (
    id              BIGSERIAL       PRIMARY KEY,
    link_id         BIGINT          NOT NULL REFERENCES links(id),
    date            DATE            NOT NULL,
    click_count     BIGINT          NOT NULL DEFAULT 0,
    country_code    VARCHAR(2),
    device_type     VARCHAR(20),
    UNIQUE (link_id, date, country_code, device_type)
);
```

### MongoDB — Click Events

```
Collection: click_events
{
    "_id": ObjectId,
    "shortCode": "abc123",
    "linkId": 42,
    "timestamp": ISODate,
    "ipAddress": "hashed_value",    // Hashed, never raw
    "userAgent": "Mozilla/5.0...",
    "referer": "https://twitter.com",
    "country": "IN",
    "city": "Chennai",
    "deviceType": "MOBILE",
    "utmSource": "twitter",
    "utmCampaign": "launch-2026"
}

Indexes:
    { linkId: 1, timestamp: -1 }    // Per-link analytics queries
    { timestamp: -1 }               // TTL index: delete after 90 days
    { shortCode: 1 }                // Lookup by code
```

### Redis — Ephemeral State

```
Link cache:
    Key:    "link:{shortCode}"
    Value:  JSON { longUrl, isActive, expiresAt, linkId }
    TTL:    3600 seconds (1 hour)

Rate limit:
    Key:    "ratelimit:create:{userId}:{minuteWindow}"
    Type:   Sorted Set (sliding window log)
    TTL:    120 seconds

Click counter (real-time):
    Key:    "clicks:{shortCode}"
    Type:   String (INCR atomic counter)
    TTL:    None (persisted to PostgreSQL by batch job)
```

---

## Caching Strategy — Cache-Aside Pattern

```
READ:
    1. Check Redis for key "link:{shortCode}"
    2. If HIT → return cached value
    3. If MISS → query PostgreSQL → cache result in Redis with TTL → return

WRITE (link created):
    1. Insert into PostgreSQL
    2. SET Redis key with TTL

UPDATE (link deactivated/modified):
    1. Update PostgreSQL
    2. DELETE Redis key (invalidate)
    3. Next read will re-populate cache

REDIS DOWN:
    1. Catch connection exception
    2. Fall through to PostgreSQL
    3. Log warning — never return 500
    4. Performance degrades from <1ms to 5-20ms — acceptable
```

---

## Rate Limiting — Token Bucket via Redis

```
Algorithm: Sliding window log

ZADD ratelimit:create:{userId}:{window} {timestamp} {requestId}
ZREMRANGEBYSCORE ratelimit:create:{userId}:{window} 0 {windowStart}
count = ZCARD ratelimit:create:{userId}:{window}

If count > limit:
    Return 429 Too Many Requests
    Header: Retry-After: {seconds_until_window_reset}

Limits:
    Authenticated: 10 links/minute
    Anonymous (by IP): 3 links/minute
    Redirects: No limit (public, unpredictable)
```

---

## Base62 Encoding — Why Not Alternatives

| Approach       | Collision? | Predictable? | DB Check? | Production Ready? |
| -------------- | ---------- | ------------ | --------- | ----------------- |
| Sequential ID  | No         | Yes ❌       | No        | No — enumerable   |
| Random string  | Yes ❌     | No           | Yes ❌    | Fragile at scale  |
| MD5 hash       | Yes ❌     | No           | Yes ❌    | Overkill + collision |
| Base62 of ID   | No ✅      | Mitigated ✅ | No ✅     | Yes — production  |

**Mitigation for predictability:** Start at ID 100,000,000 instead of 1. First code is `5WBTo`, not `b`. Sequential nature is obscured without sacrificing collision-free property.

---

## Redirect Semantics — 302 vs 301

| Property              | 301 (Permanent)          | 302 (Temporary)          |
| --------------------- | ------------------------ | ------------------------ |
| Browser caching       | Cached forever           | Not cached               |
| Server hit on repeat  | No — browser handles it  | Yes — always hits server |
| Analytics tracking    | Broken after first visit | Works every time         |
| SEO link juice        | Passes to destination    | Stays on short URL       |
| **Our choice**        |                          | **302 ALWAYS** ✅        |

---

## Failure Matrix

| Failure               | Detection                | Behavior                                      |
| --------------------- | ------------------------ | --------------------------------------------- |
| Redis down            | Connection timeout       | Fall back to PostgreSQL. Log warning. No 500.  |
| PostgreSQL down       | Connection pool exhausted| 503 with Retry-After header.                   |
| Analytics queue full  | Queue size check         | Drop event. Redirect works. Log dropped count. |
| Long URL unreachable  | HTTP check on creation   | Warn user. Allow creation. URL may come online. |
| Malformed URL input   | Regex validation         | 400 Bad Request with clear message.            |
| Expired link          | Check expires_at         | 410 Gone (not 404 — communicates "was valid"). |
| Rate limit exceeded   | Redis counter check      | 429 Too Many Requests.                         |

---

## Interview Talking Points

### "Design a URL shortener" — your answer structure:

1. **Requirements**: Read-heavy (1000:1 ratio), sub-100ms redirect, analytics at scale.
2. **Short code generation**: Base62 of auto-increment ID. Explain why not MD5/random.
3. **Data model**: PostgreSQL for links, MongoDB for click events, Redis for cache.
4. **Redirect flow**: Redis → PostgreSQL fallback → 302 redirect → async analytics.
5. **Caching**: Cache-aside pattern. 1-hour TTL. Explicit invalidation on update.
6. **Rate limiting**: Token bucket in Redis. Per-user + per-IP.
7. **Failure handling**: Redis down → PostgreSQL fallback. Analytics fail → redirect still works.
8. **Scale**: Horizontal scaling with Redis as shared cache. No sticky sessions.

### Common follow-up questions:

- **"Why 302 not 301?"** → 301 is browser-cached. After first visit, browser never hits your server again. Click count drops to zero. Real production mistake.
- **"How do you handle cache invalidation?"** → Explicit DELETE on update/deactivation. TTL as safety net. Cache and DB can briefly diverge — acceptable for redirects.
- **"What if two users request the same custom alias?"** → PostgreSQL UNIQUE constraint. First INSERT wins. Second gets 409 Conflict.
- **"How does analytics scale?"** → Async fire-and-forget writes to MongoDB. Daily aggregation in PostgreSQL. MongoDB TTL index auto-cleans after 90 days.

---

## Scaling Considerations (Future)

| Concern           | Solution                                                |
| ----------------- | ------------------------------------------------------- |
| Read throughput   | Redis cache + read replicas                             |
| Write throughput  | PostgreSQL connection pooling + async analytics          |
| Global latency    | CDN for static assets, edge redirect (future)           |
| Storage growth    | MongoDB TTL for click events, PostgreSQL partitioning   |
| Multi-region      | Redis cluster, PostgreSQL logical replication            |
| Abuse prevention  | Rate limiting + domain blocklist in Redis Set            |
