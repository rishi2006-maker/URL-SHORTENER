PROJECT 1 — URL SHORTENER

## 1. Problem Statement

Every link-sharing platform, marketing team, and analytics product needs URL
shortening. Bit.ly processes 10 billion clicks per month. TinyURL has been running
since 2002. This is not a toy problem — it is a system that must handle:

- Read-heavy traffic (redirects outnumber creates 1000:1)
- Global low latency (redirect must complete in < 100ms)
- Analytics at scale (who clicked, from where, on what device)
- Abuse prevention (spam, phishing, rate limiting)

**Real-world context:** A marketing team at a startup creates 500 short links per
campaign. Each link gets shared on social media and receives 50,000 clicks over
48 hours. The system must redirect each click in under 100ms, record analytics
without slowing down the redirect, and prevent competitors from scraping their
entire link database by iterating sequential IDs.

**Business context:** URL shorteners monetize through analytics dashboards (pro
tier), custom domains (enterprise tier), and link-in-bio pages. The core redirect
is free — the data around the redirect is the product.

---

## 2. Core Features

### MVP (Build First)

| Feature | Description | Endpoint |
|---|---|---|
| Create short URL | Accept long URL, return short code | `POST /api/links` |
| Redirect | Short code → 301/302 redirect to long URL | `GET /{code}` |
| Custom alias | User-defined short code (e.g., `/my-product`) | `POST /api/links` with `alias` field |
| Expiry | Links expire after N days | TTL field on creation |
| Basic analytics | Click count per link | `GET /api/links/{code}/stats` |

### Advanced Features (Build After MVP Works)

| Feature | Description | Engineering Challenge |
|---|---|---|
| Geographic analytics | Clicks by country, city | IP geolocation lookup + aggregation |
| Device analytics | Mobile vs desktop vs tablet | User-Agent parsing |
| Referrer analytics | Which site sent the click | Referer header parsing |
| UTM parameter passthrough | Preserve marketing parameters | Query string handling |
| QR code generation | Auto-generate QR for each link | Third-party library integration |
| Link-in-bio page | One page with multiple links | New page type in data model |
| Rate limiting | Max N links per user per hour | Token bucket in Redis |
| Abuse detection | Block known phishing domains | Blocklist in Redis Set |
| Dashboard | Analytics visualization | Next.js + Recharts |
| Custom domains | `go.yourcompany.com/code` | DNS + multi-tenancy |

---

## 3. System Design

### High-Level Architecture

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
Analytics event → async queue → PostgreSQL analytics table
```

### Why This Architecture

**Redis as primary read path:** Redirects are the hot path. Every millisecond
matters. PostgreSQL query takes 5-20ms. Redis lookup takes < 1ms. The redirect
endpoint must hit Redis first, fall back to PostgreSQL only on cache miss, then
populate the cache. This is the **cache-aside pattern** — the application manages
the cache, not the database.

**Async analytics recording:** You must never slow down the redirect to record
a click. The redirect happens in < 5ms. The analytics write happens in a separate
async thread after the response is sent. This is the **fire-and-forget pattern**.
If analytics recording fails, the click count is slightly off — acceptable. If the
redirect fails because analytics is slow — catastrophic.

**302 vs 301 redirect:** 301 is permanent — browsers cache it forever. 302 is
temporary — browsers always ask the server. For analytics, you must use 302.
If you use 301, browsers cache the destination and never hit your server again.
Your click count goes to zero after the first visit. This is a real production
mistake that teams make and spend days debugging.

### Database Design

```sql
-- PostgreSQL: source of truth for links
CREATE TABLE links (
    id              BIGSERIAL       PRIMARY KEY,
    short_code      VARCHAR(20)     NOT NULL UNIQUE,
    long_url        TEXT            NOT NULL,
    user_id         INTEGER         REFERENCES users(id),
    title           VARCHAR(200),
    is_active       BOOLEAN         NOT NULL DEFAULT TRUE,
    expires_at      TIMESTAMPTZ,
    created_at      TIMESTAMPTZ     NOT NULL DEFAULT NOW(),

    -- Indexes for the two query patterns
    -- 1. Redirect lookup by short_code (hot path)
    -- 2. User's link list (dashboard)
    CONSTRAINT chk_short_code_format CHECK (short_code ~ '^[a-zA-Z0-9_-]+$')
);

CREATE INDEX idx_links_short_code ON links(short_code);
CREATE INDEX idx_links_user_id ON links(user_id) WHERE user_id IS NOT NULL;
CREATE INDEX idx_links_expires_at ON links(expires_at) WHERE expires_at IS NOT NULL;

-- PostgreSQL: aggregated analytics (not raw clicks — too much write load)
CREATE TABLE link_analytics_daily (
    id              BIGSERIAL       PRIMARY KEY,
    link_id         BIGINT          NOT NULL REFERENCES links(id),
    date            DATE            NOT NULL,
    click_count     BIGINT          NOT NULL DEFAULT 0,
    country_code    VARCHAR(2),
    device_type     VARCHAR(20),     -- MOBILE, DESKTOP, TABLET
    UNIQUE (link_id, date, country_code, device_type)
);
```

```
MongoDB: raw click events (high write volume, flexible schema)

Collection: click_events
{
    "_id": ObjectId,
    "shortCode": "abc123",
    "linkId": 42,
    "timestamp": ISODate,
    "ipAddress": "203.0.113.1",     -- Hashed, never raw
    "userAgent": "Mozilla/5.0...",
    "referer": "https://twitter.com",
    "country": "IN",
    "city": "Chennai",
    "deviceType": "MOBILE",
    "utmSource": "twitter",
    "utmCampaign": "launch-2026"
}

Index strategy:
    { linkId: 1, timestamp: -1 }    -- Per-link analytics queries
    { timestamp: -1 }               -- TTL index: delete after 90 days
    { shortCode: 1 }                -- Lookup by code
```

**Why MongoDB for click events:** Click events are high-volume writes with
heterogeneous shape (UTM params may or may not exist, geolocation fields vary).
MongoDB's flexible document model handles variable fields naturally. More
importantly, you want a TTL index — MongoDB deletes old click events automatically
after 90 days without a cron job. PostgreSQL needs a scheduled deletion job.

**Why PostgreSQL for links:** Links are the source of truth. They have
relationships (user → links), need transactional consistency (create link +
assign to user atomically), and benefit from strong schema enforcement.

### The Hash Collision Problem

This is the core engineering challenge of URL shortening.

**Naive approach — sequential IDs:**
```
Link 1 → abc.ly/1
Link 2 → abc.ly/2
Link 3 → abc.ly/3
```
Problem: competitors can iterate your entire database. Privacy violation.
Also: short codes are guessable. Security issue.

**Naive approach — random string:**
```java
String code = RandomStringUtils.randomAlphanumeric(7);
// Check if exists in DB. If exists, retry.
```
Problem: at scale, collision probability increases. With 1 million links and
7-character codes (62^7 = 3.5 trillion possibilities), collision is rare but
possible. Each collision requires a DB round-trip. Under high load, this becomes
a thundering herd of retries.

**Production approach — Base62 encoding of ID:**
```java
// Take the auto-increment PostgreSQL ID
// Encode it in Base62 (a-z, A-Z, 0-9)
// ID 1 → "b", ID 1000 → "qi", ID 1000000 → "4c92"

public String encode(long id) {
    String chars = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789";
    StringBuilder result = new StringBuilder();
    while (id > 0) {
        result.append(chars.charAt((int)(id % 62)));
        id /= 62;
    }
    return result.reverse().toString();
}
```
Benefits: no collision possible (each ID is unique), deterministic, no DB
round-trip to check existence. Downside: sequential — mitigate by starting IDs
at a large random offset (e.g., start at ID 100,000,000 so first code is `5WBTo`
not `b`).

### Caching Strategy

```
Redis key:    "link:{shortCode}"
Redis value:  JSON { longUrl, isActive, expiresAt, linkId }
Redis TTL:    1 hour (links rarely change after creation)

Cache population:
    - On redirect: cache miss → DB lookup → cache set → redirect
    - On link update: invalidate cache key immediately

Cache eviction:
    - Redis LRU eviction when memory fills
    - Explicit invalidation on link deactivation

What NOT to cache:
    - Analytics data (always fresh from DB)
    - User authentication tokens (handled by Spring Security)
```

### Rate Limiting Design

```
Token bucket per user per action:

Link creation:    10 links per minute per authenticated user
                  3 links per minute per anonymous user (by IP)
Redirects:        No limit (public, unpredictable traffic)

Redis key:    "ratelimit:create:{userId}:{minuteWindow}"
Algorithm:    Sliding window log using Redis sorted set
    ZADD ratelimit:create:123:202603141430 <timestamp> <requestId>
    ZREMRANGEBYSCORE ... 0 <windowStart>
    count = ZCARD ratelimit:create:123:202603141430
    if count > 10: return 429

TTL on key: 2 minutes (auto-cleanup)
```

### Failure Scenarios and Handling

| Failure | Detection | Behavior |
|---|---|---|
| Redis down | Connection timeout | Fall back to PostgreSQL for redirect. Log warning. Do not crash. |
| PostgreSQL down | Connection pool exhausted | Return 503 with Retry-After header |
| Analytics queue full | Queue size check | Drop analytics event. Redirect still works. Log dropped event count. |
| Long URL unreachable | HTTP check on creation | Warn user but allow creation — URL may come online later |
| Malformed URL input | Regex validation | 400 Bad Request with clear error message |
| Expired link | Check expires_at | 410 Gone (not 404 — communicates "existed, now expired") |

---

## 4. Tech Stack Usage

| Technology | Used For | Why This Technology |
|---|---|---|
| Spring Boot | REST API, redirect logic, rate limiting | Handles high request volume efficiently, built-in connection pooling |
| PostgreSQL | Links master data, aggregated analytics | ACID transactions for link creation, strong schema enforcement |
| MongoDB | Raw click events | High write volume, TTL index for auto-cleanup, flexible event schema |
| Redis | Link cache, rate limit state, click counter | Sub-millisecond reads on hot redirect path |
| Next.js | Dashboard, link creation UI | Server-side rendering for SEO on public link pages |
