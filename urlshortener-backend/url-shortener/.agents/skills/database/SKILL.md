---
name: database
description: >
  Database operations guide for the URL Shortener project.
  Load when writing SQL migrations, MongoDB queries, Redis key operations,
  index definitions, or any data layer code. Covers all three databases
  (PostgreSQL, MongoDB, Redis), their schemas, query patterns, and
  operational guidelines.
---

# Database — Data Layer Operations Guide

> **Load when writing SQL migrations, MongoDB queries, Redis operations, or index definitions.**

---

## 1. Database Roles

| Database     | Role              | Data Stored                          | Durability        |
| ------------ | ----------------- | ------------------------------------ | ----------------- |
| PostgreSQL   | Source of truth    | Links, users, aggregated analytics   | Must never lose   |
| MongoDB      | Event store       | Raw click events                     | Acceptable loss   |
| Redis        | Ephemeral cache   | Link cache, rate limits, counters    | Expected to lose  |

**Rule of thumb:** If losing the data costs money or breaks trust, it goes in PostgreSQL. If losing it means slightly inaccurate analytics, it goes in MongoDB. If losing it means a cache miss (recoverable), it goes in Redis.

---

## 2. PostgreSQL — Schema

### Links Table

```sql
-- Master record for every short link
-- Source of truth — Redis is just a cache of this data

CREATE TABLE links (
    id              BIGSERIAL       PRIMARY KEY,
    short_code      VARCHAR(20)     NOT NULL UNIQUE,
    long_url        TEXT            NOT NULL,
    user_id         INTEGER         REFERENCES users(id),
    title           VARCHAR(200),
    is_active       BOOLEAN         NOT NULL DEFAULT TRUE,
    expires_at      TIMESTAMPTZ,
    created_at      TIMESTAMPTZ     NOT NULL DEFAULT NOW(),

    -- Format enforcement — only alphanumeric + hyphens + underscores
    CONSTRAINT chk_short_code_format CHECK (short_code ~ '^[a-zA-Z0-9_-]+$')
);
```

### Indexes

```sql
-- Index 1: Redirect lookup (hot path — used on every redirect)
-- This is the most critical index in the system
CREATE INDEX idx_links_short_code ON links(short_code);

-- Index 2: Dashboard — user's link list
-- Partial index: only rows with a user_id (anonymous links excluded)
CREATE INDEX idx_links_user_id ON links(user_id) WHERE user_id IS NOT NULL;

-- Index 3: Expiry cleanup job
-- Partial index: only rows with an expiry date set
CREATE INDEX idx_links_expires_at ON links(expires_at) WHERE expires_at IS NOT NULL;
```

### Aggregated Analytics Table

```sql
-- Daily click aggregates per link, country, and device
-- NOT raw clicks — PostgreSQL cannot handle raw click write volume at scale

CREATE TABLE link_analytics_daily (
    id              BIGSERIAL       PRIMARY KEY,
    link_id         BIGINT          NOT NULL REFERENCES links(id),
    date            DATE            NOT NULL,
    click_count     BIGINT          NOT NULL DEFAULT 0,
    country_code    VARCHAR(2),
    device_type     VARCHAR(20),    -- 'MOBILE', 'DESKTOP', 'TABLET'

    -- One row per link + date + country + device combination
    UNIQUE (link_id, date, country_code, device_type)
);

-- Index for querying a link's analytics over time
CREATE INDEX idx_analytics_link_date ON link_analytics_daily(link_id, date DESC);
```

### Users Table (Future)

```sql
CREATE TABLE users (
    id              SERIAL          PRIMARY KEY,
    email           VARCHAR(255)    NOT NULL UNIQUE,
    password_hash   VARCHAR(255)    NOT NULL,
    display_name    VARCHAR(100),
    is_active       BOOLEAN         NOT NULL DEFAULT TRUE,
    created_at      TIMESTAMPTZ     NOT NULL DEFAULT NOW()
);
```

---

## 3. PostgreSQL — Common Queries

### Redirect Lookup (Critical Path)

```sql
-- Called on every cache miss — must be fast
-- The idx_links_short_code index makes this O(1)
SELECT id, short_code, long_url, is_active, expires_at
FROM links
WHERE short_code = $1;
```

### Create Link

```sql
-- INSERT returns the auto-generated ID for Base62 encoding
INSERT INTO links (short_code, long_url, user_id, title, expires_at)
VALUES ($1, $2, $3, $4, $5)
RETURNING id, short_code, long_url, is_active, expires_at, created_at;
```

### User's Links (Dashboard)

```sql
-- Paginated, newest first
SELECT l.*, COALESCE(SUM(a.click_count), 0) as total_clicks
FROM links l
LEFT JOIN link_analytics_daily a ON a.link_id = l.id
WHERE l.user_id = $1
GROUP BY l.id
ORDER BY l.created_at DESC
LIMIT $2 OFFSET $3;
```

### Increment Daily Analytics

```sql
-- UPSERT: insert if new, increment if exists
-- Called asynchronously after every redirect
INSERT INTO link_analytics_daily (link_id, date, click_count, country_code, device_type)
VALUES ($1, CURRENT_DATE, 1, $2, $3)
ON CONFLICT (link_id, date, country_code, device_type)
DO UPDATE SET click_count = link_analytics_daily.click_count + 1;
```

### Deactivate Link

```sql
UPDATE links SET is_active = false WHERE short_code = $1;
-- ALSO: invalidate Redis cache key "link:{shortCode}"
```

### Cleanup Expired Links (Scheduled Job)

```sql
-- Run via cron or Spring @Scheduled — every hour
UPDATE links SET is_active = false
WHERE expires_at IS NOT NULL
  AND expires_at < NOW()
  AND is_active = true;
```

---

## 4. PostgreSQL — Rules

- **Never use `SELECT *` in production queries** — list columns explicitly.
- **Always use parameterized queries** (`$1`, `$2`) — never string concatenation.
- **Use transactions** for multi-step operations (create link + cache).
- **Use `RETURNING`** to get inserted data without a second query.
- **Use partial indexes** where possible — saves space, improves speed.
- **Never store raw IP addresses** — hash them before storage.
- **Auto-increment ID starts at 100,000,000** — configured in sequence:
  ```sql
  ALTER SEQUENCE links_id_seq RESTART WITH 100000000;
  ```

---

## 5. MongoDB — Schema

### Click Events Collection

```javascript
// Collection: click_events
// Purpose: Raw click data for detailed analytics drilldown
// Write pattern: High-volume appends, never updated
// Read pattern: Aggregate queries by link, time range, dimensions

{
    "_id": ObjectId("..."),
    "shortCode": "5WBTo",              // String — matches links.short_code
    "linkId": 100000042,               // Number — matches links.id
    "timestamp": ISODate("2026-06-21T10:30:00Z"),  // When click happened
    "ipAddress": "a1b2c3d4e5...",      // SHA-256 hashed — NEVER raw IP
    "userAgent": "Mozilla/5.0 ...",    // Raw User-Agent string
    "referer": "https://twitter.com",  // Referer header (may be null)
    "country": "IN",                   // ISO 3166-1 alpha-2
    "city": "Chennai",                 // From geo-IP lookup
    "deviceType": "MOBILE",            // MOBILE | DESKTOP | TABLET
    "utmSource": "twitter",            // UTM parameters (all optional)
    "utmMedium": "social",
    "utmCampaign": "launch-2026"
}
```

### Indexes

```javascript
// Index 1: Per-link analytics queries (most common read pattern)
db.click_events.createIndex({ linkId: 1, timestamp: -1 });

// Index 2: TTL index — auto-delete after 90 days
// MongoDB handles cleanup automatically — no cron job needed
db.click_events.createIndex(
    { timestamp: 1 },
    { expireAfterSeconds: 7776000 }  // 90 days = 90 * 24 * 60 * 60
);

// Index 3: Lookup by short code
db.click_events.createIndex({ shortCode: 1 });
```

### Common Queries

```javascript
// Total clicks for a link
db.click_events.countDocuments({ linkId: 42 });

// Clicks per day for last 30 days
db.click_events.aggregate([
    { $match: { linkId: 42, timestamp: { $gte: thirtyDaysAgo } } },
    { $group: {
        _id: { $dateToString: { format: "%Y-%m-%d", date: "$timestamp" } },
        clicks: { $sum: 1 }
    }},
    { $sort: { _id: 1 } }
]);

// Device breakdown
db.click_events.aggregate([
    { $match: { linkId: 42 } },
    { $group: { _id: "$deviceType", count: { $sum: 1 } } },
    { $sort: { count: -1 } }
]);

// Country breakdown
db.click_events.aggregate([
    { $match: { linkId: 42 } },
    { $group: { _id: "$country", count: { $sum: 1 } } },
    { $sort: { count: -1 } },
    { $limit: 10 }
]);

// Referrer breakdown
db.click_events.aggregate([
    { $match: { linkId: 42 } },
    { $group: { _id: "$referer", count: { $sum: 1 } } },
    { $sort: { count: -1 } },
    { $limit: 10 }
]);
```

---

## 6. MongoDB — Rules

- **Append-only** — never update or delete click events (TTL handles cleanup).
- **Flexible schema** — UTM fields and geo fields may be null/missing.
- **Hash IP addresses** before storage — privacy requirement.
- **TTL index on `timestamp`** — 90 days, automatic, no maintenance.
- **Do not index every field** — only fields used in query `$match` stages.
- **Use aggregation pipelines** for analytics — not `find()` with client-side processing.
- **Connection pool**: Use a shared `MongoClient` instance — never open per-request connections.

---

## 7. Redis — Key Schema

### Link Cache

```
Key:      link:{shortCode}
Type:     String (JSON)
Value:    {"longUrl":"https://...","isActive":true,"expiresAt":"2026-07-21","linkId":42}
TTL:      3600 seconds (1 hour)

SET:      On cache miss after PostgreSQL lookup
          On link creation
GET:      On every redirect (hot path)
DEL:      On link update, deactivation, or deletion
```

### Rate Limit — Sliding Window

```
Key:      ratelimit:create:{userId}:{minuteWindow}
Type:     Sorted Set
Members:  requestId (unique per request)
Scores:   timestamp (Unix epoch milliseconds)
TTL:      120 seconds (auto-cleanup)

Operations:
    ZADD    ratelimit:create:123:202606211030 {timestamp} {requestId}
    ZREMRANGEBYSCORE ratelimit:create:123:202606211030 0 {windowStart}
    ZCARD   ratelimit:create:123:202606211030
    → if count > limit → reject with 429
```

### Click Counter (Real-Time)

```
Key:      clicks:{shortCode}
Type:     String (integer via INCR)
TTL:      None — persisted to PostgreSQL by batch job

Operations:
    INCR    clicks:5WBTo     → atomic increment on every redirect
    GET     clicks:5WBTo     → current count for dashboard display
```

### Abuse Detection (Future)

```
Key:      blocklist:domains
Type:     Set
Members:  Known malicious domain strings

Operations:
    SISMEMBER blocklist:domains "malware.example.com"
    → if true → reject link creation with 400
```

---

## 8. Redis — Rules

- **Always set TTL** on cache keys — prevent stale data and memory leaks.
- **Always handle connection failures** — catch `RedisConnectionException`, fall back to PostgreSQL.
- **Never use `KEYS` in production** — use `SCAN` for iteration.
- **Use `INCR` for counters** — atomic, no race conditions.
- **Invalidate on write** — DEL cache key when the underlying data changes.
- **Never store sensitive data** — Redis is not encrypted at rest by default.
- **Connection pooling** — use Lettuce (Spring default) with pool configuration.

### Redis Failure Handling

```java
public String getFromCacheOrDb(String shortCode) {
    try {
        String cached = redis.opsForValue().get("link:" + shortCode);
        if (cached != null) return cached;
    } catch (RedisConnectionFailureException e) {
        // Redis is down — log warning, fall through to PostgreSQL
        log.warn("Redis unavailable, falling back to PostgreSQL: {}", e.getMessage());
    }

    // PostgreSQL fallback — slower but always works
    Link link = linkRepository.findByShortCode(shortCode)
        .orElseThrow(() -> new LinkNotFoundException(shortCode));

    // Try to populate cache for next time (may fail if Redis still down)
    tryCacheLink(link);

    return toJson(link);
}
```

---

## 9. Data Migration Patterns

### Prototype → Production Migration

```
Phase 1 (Current): localStorage
    → All data in browser
    → No migration needed — prototype data is disposable

Phase 2 (Backend MVP): PostgreSQL only
    → Create tables via SQL migration files
    → Sequence starts at 100,000,000
    → No Redis, no MongoDB yet

Phase 3 (Add caching): PostgreSQL + Redis
    → Redis for redirect cache only
    → Fall through to PostgreSQL on miss

Phase 4 (Add analytics): PostgreSQL + Redis + MongoDB
    → MongoDB for raw click events
    → PostgreSQL for daily aggregates
    → Full system operational
```

### SQL Migration File Naming

```
migrations/
├── V001__create_links_table.sql
├── V002__create_link_analytics_daily_table.sql
├── V003__create_users_table.sql
├── V004__add_indexes.sql
└── V005__alter_sequence_start.sql
```

Use sequential versioned naming. Each migration runs exactly once. Never edit a migration after it has been applied.

---

## 10. Backup Strategy

| Database   | Backup Method                    | Frequency    | Retention   |
| ---------- | -------------------------------- | ------------ | ----------- |
| PostgreSQL | Supabase automatic backups       | Daily        | 7 days      |
| MongoDB    | Atlas automatic backups          | Daily        | 7 days      |
| Redis      | None — ephemeral by design       | N/A          | N/A         |

**Redis data loss is acceptable.** On restart, the cache is cold. First few redirects hit PostgreSQL directly, then cache warms up organically.
