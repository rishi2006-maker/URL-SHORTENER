# Database Schema Specifications — Snip.ly URL Shortener

This document outlines the data shapes and schemas across **PostgreSQL**, **MongoDB**, and **Redis** for the Snip.ly URL Shortener backend. Each database tier is optimized for its specific workload (Source of Truth, High-Write Raw Event Streaming, and In-Memory Caching/Rate Limiting).

---

## Architecture Overview

```
                          ┌──────────────────────────┐
                          │    Client (HTTP GET)     │
                          └─────────────┬────────────┘
                                        │
                                        ▼ (Redirect Request)
                          ┌──────────────────────────┐
                          │   Redirect Controller    │
                          └──────┬────────────┬──────┘
                                 │            │
                  Cache HIT      │            │ Cache MISS
                  (< 1ms)        │            │
            ┌────────────────────┘            └────────────────────┐
            ▼                                                      ▼
 ┌──────────────────────┐                               ┌──────────────────────┐
 │     Redis Cache      │                               │ PostgreSQL DB (Main) │
 │                      │                               │                      │
 │ link:{shortCode}     │                               │ links table          │
 └──────────────────────┘                               └──────────┬───────────┘
                                                                   │
                                                                   ▼
                                                         Write Cache & Redirect
                                                        ┌──────────────────────┐
                                                        │     Redis Cache      │
                                                        └──────────────────────┘
                                                                   │
                                                                   ▼
                                                      Async Event Log Fire-&-Forget
                                                        ┌──────────────────────┐
                                                        │    MongoDB Queue     │
                                                        │                      │
                                                        │ click_events coll.   │
                                                        └──────────┬───────────┘
                                                                   │
                                                                   ▼ (Daily Cron Aggregator)
                                                        ┌──────────────────────┐
                                                        │ PostgreSQL DB (Anal.)│
                                                        │                      │
                                                        │ link_analytics_daily │
                                                        └──────────────────────┘
```

---

## 1. PostgreSQL (Relational Database)
PostgreSQL serves as the **source of truth** for configuration, user links, and pre-aggregated daily analytics data. It enforces strong data integrity, references, and transactional consistency.

### Table: `links`
Stores shortened URLs, custom aliases, visibility/privacy settings (with hashed passwords), and activation state.

```sql
CREATE TABLE links (
    id              BIGSERIAL       PRIMARY KEY,
    short_code      VARCHAR(20)     NOT NULL UNIQUE,
    long_url        TEXT            NOT NULL,
    title           VARCHAR(200)    DEFAULT '',
    is_active       BOOLEAN         NOT NULL DEFAULT TRUE,
    is_private      BOOLEAN         NOT NULL DEFAULT FALSE,
    password_hash   VARCHAR(255)    NULL, -- BCrypt hash (e.g. $2a$10$...)
    click_count     BIGINT          NOT NULL DEFAULT 0, -- Atomic fast counter
    expires_at      TIMESTAMPTZ     NULL, -- Link rot expiration date
    created_at      TIMESTAMPTZ     NOT NULL DEFAULT NOW(),
    updated_at      TIMESTAMPTZ     NOT NULL DEFAULT NOW()
);
```

#### SQL Indexes & Constraints:
* **`idx_links_short_code` (Unique Index):** Explicit index for fast O(1) matching on short codes.
* **`chk_short_code_format`:** Enforces alphanumeric characters and hyphens only:
  ```sql
  CONSTRAINT chk_short_code_format CHECK (short_code ~ '^[a-zA-Z0-9_-]+$')
  ```
* **`idx_links_expires_at`:** Optimizes cleanups and filtering of expired links:
  ```sql
  CREATE INDEX idx_links_expires_at ON links(expires_at) WHERE expires_at IS NOT NULL;
  ```

---

### Table: `link_analytics_daily`
Stores pre-aggregated click records. Instead of keeping millions of rows of individual clicks in PostgreSQL, this table aggregates data hourly/daily, keeping query times fast for the dashboard charts.

```sql
CREATE TABLE link_analytics_daily (
    id              BIGSERIAL       PRIMARY KEY,
    link_id         BIGINT          NOT NULL REFERENCES links(id) ON DELETE CASCADE,
    date            DATE            NOT NULL,
    click_count     BIGINT          NOT NULL DEFAULT 0,
    country_code    VARCHAR(2)      NULL, -- ISO-3166-1 Alpha-2 code (e.g., "US", "IN")
    device_type     VARCHAR(20)     NULL, -- "MOBILE", "DESKTOP", "TABLET", "UNKNOWN"
    referrer_domain VARCHAR(255)    NULL, -- Aggregated domain (e.g. "twitter.com", "direct")
    
    UNIQUE (link_id, date, country_code, device_type, referrer_domain)
);
```

#### SQL Indexes & Constraints:
* **`idx_analytics_composite`:** The `UNIQUE` constraint creates a composite index, optimizing aggregations and upsert (`ON CONFLICT`) updates.
* **`idx_analytics_link_id`:** Speeds up fetching analytics for a specific link:
  ```sql
  CREATE INDEX idx_analytics_link_id ON link_analytics_daily(link_id);
  ```

---

## 2. MongoDB (Document Database)
MongoDB functions as the high-throughput **event log** store. When a short link is clicked, a raw click event containing client information (IP, User-Agent, Referrer) is written asynchronously without blocking the redirect thread.

### Collection: `click_events`
Each document represents a single redirect click. Variable UTM marketing parameters are stored naturally due to MongoDB's flexible schema.

```json
{
  "_id": "ObjectId",
  "shortCode": "abc123",
  "linkId": 42,
  "timestamp": "ISODate",
  "ipAddress": "SHA-256 Hashed IP String (for GDPR compliance)",
  "userAgent": "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36...",
  "browser": "Chrome",
  "operatingSystem": "Windows 10",
  "deviceType": "DESKTOP",
  "referer": "https://t.co/xyz",
  "referrerDomain": "twitter.com",
  "country": "IN",
  "city": "Chennai",
  "utmSource": "twitter",
  "utmMedium": "social",
  "utmCampaign": "launch-2026",
  "utmTerm": "url-shortener",
  "utmContent": "ad-banner"
}
```

#### Indexing Strategy:
1. **TTL Index (Automatic Retention):** Deletes logs automatically after 90 days to comply with data privacy policies and prevent unbounded disk growth.
   ```javascript
   db.click_events.createIndex({ "timestamp": 1 }, { expireAfterSeconds: 7776000 })
   ```
2. **Composite Query Index:** Speeds up queries running against specific links for dashboard stats.
   ```javascript
   db.click_events.createIndex({ "linkId": 1, "timestamp": -1 })
   ```
3. **Lookup Index:**
   ```javascript
   db.click_events.createIndex({ "shortCode": 1 })
   ```

---

## 3. Redis (In-Memory Key-Value & Cache)
Redis provides sub-millisecond lookups on the redirect hot path and keeps track of rate-limiting states and security blocklists.

### Key 1: Link Metadata Cache (`String` Value)
Prevents database round-trips for highly popular links. When a redirect request is received, the app looks up the Redis cache first.

* **Key Pattern:** `link:{shortCode}` (e.g., `link:priv`)
* **Data Type:** `String` (JSON serialized metadata)
* **TTL:** `3600` (1 hour)
* **Value Schema:**
  ```json
  {
    "id": 6,
    "shortCode": "priv",
    "longUrl": "https://secret.example.com",
    "isActive": true,
    "isPrivate": true,
    "passwordHash": "$2a$10$Fp84tG1R9vAec32...",
    "expiresAt": null
  }
  ```
* **Cache Eviction Strategy:**
  * **Explicit Invalidation:** Deleted immediately when a link is updated or deactivated (`linkService.updateLink()`).
  * **Memory Pressure:** Evicted using the `allkeys-lru` policy.

---

### Key 2: Rate Limiting Sliding Window (`Sorted Set` Value)
Enforces creation boundaries per user (authenticated) or per IP address (anonymous) to block brute-forcing and short-code enumeration scans.

* **Key Pattern:** 
  * Authenticated: `ratelimit:create:user:{userId}:{minuteWindow}`
  * Anonymous: `ratelimit:create:ip:{ipAddress}:{minuteWindow}`
* **Data Type:** `Sorted Set (ZSET)`
* **TTL:** `120` (2 minutes)
* **Strategy (Sliding Window Log):**
  * `ZADD` adds the request time as a score: `ZADD ratelimit:create:ip:127.0.0.1 <timestamp> <unique_request_uuid>`
  * `ZREMRANGEBYSCORE` removes timestamps older than 60 seconds.
  * `ZCARD` counts the remaining requests. If the count exceeds the threshold (e.g., 5 requests per IP per minute), return `429 Too Many Requests`.

---

### Key 3: Abuse/Phishing Domain Blocklist (`Set` Value)
Speeds up URL safety verification. During link creation, the destination URL's domain is matched against a blocklist cached in Redis.

* **Key:** `abuse:blocked_domains`
* **Data Type:** `Set (SET)`
* **TTL:** Persistent (loaded from db or safety feed on startup)
* **Value Members:**
  * `malware-phishing-portal.com`
  * `scam-shortener-redirect.net`
* **Verification:** The application extracts the domain name from the `longUrl` and uses `SISMEMBER abuse:blocked_domains <domain>` to instantly block malicious submissions in O(1) time.
