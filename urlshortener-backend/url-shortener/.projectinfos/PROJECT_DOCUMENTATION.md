# Portfolio Project Documentation
### Version: 1.0
---
## OVERVIEW
---
# PROJECT 1 — URL SHORTENER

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

---

## 5. Key Engineering Concepts You Will Learn

**Caching patterns:** Cache-aside vs write-through vs write-behind. When to
invalidate. What happens when cache and DB diverge. You will break your analytics
once by caching stale data and learn why cache invalidation is called one of the
hardest problems in computer science.

**Hash collision handling:** Why sequential IDs are a security risk. Why random
strings have collision probability. Why Base62 encoding of auto-increment IDs
is the production answer. Bit.ly and TinyURL both use variants of this approach.

**Async write patterns:** Fire-and-forget for analytics. Why you cannot block
the hot path. What happens when the async writer fails — are you okay with
losing some click counts? (Yes — this is an explicit business decision, not
an oversight.)

**HTTP redirect semantics:** 301 vs 302 vs 307. Why the choice matters for
analytics, SEO, and browser caching. Most candidates cannot explain this in
interviews despite using redirects daily.

**Read-heavy system design:** When reads vastly outnumber writes, your
architecture changes completely. Cache everything readable. Denormalize for
query performance. Accept slightly stale analytics data.

**Rate limiting algorithms:** Fixed window (simple, burst problem), sliding
window log (accurate, memory cost), token bucket (smooth, industry standard).
Implement all three and understand the trade-offs.

---

## 6. SDE Interview Relevance

**System design questions this directly prepares you for:**
- "Design a URL shortener" — the most common warm-up system design question
  at Google, Meta, Amazon, and every startup. You've built it.
- "Design a read-heavy system" — same principles apply to any high-read,
  low-write system (product catalog, configuration service, feature flags)
- "Design an analytics pipeline" — async event collection, aggregation strategy,
  storage tier selection

**Concepts interviewers probe:**
- Why Base62 over MD5 hash? (Collision-free, deterministic, no DB check needed)
- How do you handle cache invalidation? (Explicit invalidation on update, TTL as safety net)
- Why 302 not 301? (Analytics — 301 is browser-cached, never hits server again)
- How do you prevent abuse? (Rate limiting by user + IP, domain blocklist in Redis Set)
- How does analytics scale? (Async writes, daily aggregation, MongoDB TTL for cleanup)

**Resume bullet point:**
```
URL Shortener — High-throughput redirect service with sub-100ms P99 latency
• Base62 ID encoding eliminating hash collisions with O(1) deterministic code generation
• Cache-aside pattern in Redis reducing PostgreSQL load by 95% on redirect hot path
• Async click analytics via fire-and-forget pattern — redirect latency unaffected
  by analytics write failures
• Token bucket rate limiting in Redis preventing link creation abuse
• 302 redirect enforced over 301 preserving analytics accuracy across all clients
```

---

# PROJECT 2 — ORDERSTREAM

## 1. Problem Statement

Every e-commerce platform, marketplace, and logistics company runs an order
management system. Amazon processes 1.6 million orders per day. Flipkart handles
order state changes across payment, inventory, warehouse, and delivery systems —
each of which can fail independently.

The core engineering problem: **an order is not a row in a database. An order
is a sequence of things that happened to it.** When you model it as a mutable
row, you lose history, can't audit changes, and can't recover from partial
failures without data corruption.

**Real-world context:** A customer places an order. Payment succeeds. The system
then tries to reserve inventory. Inventory reservation fails — item went out of
stock in the 200ms between the customer clicking "Buy" and the reservation
executing. You've already charged the customer. What do you do? How do you ensure
the refund always happens? How do you ensure it never happens twice?

**Business context:** Order management systems directly touch money. A bug that
double-charges 0.01% of customers at Flipkart's scale means thousands of customers
per day. A bug that fails to trigger refunds on cancelled orders creates legal
liability. The engineering here is not academic — it has direct revenue and
compliance implications.

---

## 2. Core Features

### MVP (Build First)

| Feature | Description | Endpoint |
|---|---|---|
| Place order | Cart → Order with line items | `POST /api/orders` |
| Order status | Current state of an order | `GET /api/orders/{id}` |
| Order history | Full event timeline per order | `GET /api/orders/{id}/events` |
| Cancel order | Cancel if not yet shipped | `POST /api/orders/{id}/cancel` |
| List orders | Paginated order list for user | `GET /api/orders` |

### Advanced Features

| Feature | Description | Engineering Challenge |
|---|---|---|
| Payment integration | Stripe payment intent flow | Idempotent payment processing |
| Inventory reservation | Reserve stock atomically | Saga pattern for distributed transaction |
| Warehouse notification | Async pick/pack job | Reliable async delivery |
| Shipment tracking | Status updates from carrier | Webhook ingestion + event append |
| Partial fulfillment | Ship available items, backorder rest | Complex state machine |
| Returns and refunds | Item return → refund flow | Compensating transactions |
| Event replay | Rebuild order state from events | Projection rebuilding |
| Analytics dashboard | Revenue, order volume, return rates | CQRS read model |
| Dead letter queue | Failed job monitoring | Observability |

---

## 3. System Design

### The Central Insight — Event Sourcing

Traditional approach (what everyone builds first):

```sql
-- Mutable row. History is lost on every update.
UPDATE orders SET status = 'SHIPPED', updated_at = NOW() WHERE id = 123;
```

Questions you cannot answer:
- Who changed the status and when?
- What was the order doing between PAID and SHIPPED?
- Why was it in PAYMENT_FAILED for 3 minutes?
- What if the UPDATE succeeded but the downstream notification failed?

Event sourcing approach (what this project teaches):

```
APPEND: { orderId: 123, type: "OrderCreated",    version: 1, payload: {...} }
APPEND: { orderId: 123, type: "PaymentCapture d", version: 2, payload: {...} }
APPEND: { orderId: 123, type: "InventoryReserved",version: 3, payload: {...} }
APPEND: { orderId: 123, type: "OrderShipped",    version: 4, payload: {...} }
APPEND: { orderId: 123, type: "OrderDelivered",  version: 5, payload: {...} }
```

Current state = replay of all events. History is permanent. Audit trail is free.
Debugging is trivial — you can see every state transition.

### High-Level Architecture

```
POST /api/orders/checkout
        ↓
Spring Boot command handler
    → Validate business rules
    → Load current order state (replay events from MongoDB)
    → Check business invariants (can we transition to this state?)
    → Append new event to MongoDB events collection
    → Trigger async Saga for payment + inventory
        ↓
Saga Orchestrator (Spring Boot service)
    Step 1: Charge payment via Stripe
        → Success: append PaymentCaptured event, proceed to Step 2
        → Failure: append PaymentFailed event, END (no compensation needed)
    Step 2: Reserve inventory
        → Success: append InventoryReserved event, proceed to Step 3
        → Failure: append InventoryReservationFailed event
                   → compensate: append RefundInitiated event
                   → execute: call Stripe refund API
                   → append RefundCompleted event, END
    Step 3: Notify warehouse
        → Async job queued in MongoDB jobs collection
        ↓
PostgreSQL projection builder (event listener)
    Subscribes to all order events
    Maintains denormalized read model for fast queries:
        orders table: current state, status, total
        order_line_items table: items per order
        order_timeline table: human-readable status history
```

### CQRS — Command Query Responsibility Segregation

**Write path (Commands):**
- MongoDB event store — append only, never update or delete
- One collection: `order_events`
- Optimized for: write throughput, event ordering, replay

**Read path (Queries):**
- PostgreSQL projections — denormalized, query-optimized
- Multiple tables per read use case
- Optimized for: query speed, pagination, reporting

```
Why separate these?
    Write model cares about: correctness, ordering, immutability
    Read model cares about: query speed, pagination, search, filtering

They have different optimization targets.
Trying to serve both from one model means neither is optimal.
```

### MongoDB Event Store Schema

```
Collection: order_events
{
    "_id": ObjectId,
    "orderId": "ORD-2026-001",
    "eventType": "OrderCreated",
    "version": 1,              // Monotonically increasing per order
    "occurredAt": ISODate,     // When it happened (business time)
    "recordedAt": ISODate,     // When we stored it (system time)
    "causationId": "...",      // What command caused this event
    "correlationId": "...",    // Request ID for distributed tracing
    "payload": {
        // Different shape per event type — MongoDB handles this naturally
        // OrderCreated:       { customerId, items, shippingAddress, total }
        // PaymentCaptured:    { stripePaymentId, amount, currency }
        // InventoryReserved:  { reservationId, warehouseId, items }
        // OrderShipped:       { trackingNumber, carrier, estimatedDelivery }
    }
}

Indexes:
    { orderId: 1, version: 1 }  UNIQUE  -- Prevents duplicate events
    { orderId: 1, occurredAt: -1 }      -- Fetch all events for an order
    { eventType: 1, occurredAt: -1 }    -- Analytics: events by type over time
    { recordedAt: -1 }                  -- Catch up from last processed position
```

### PostgreSQL Read Model Schema

```sql
-- Current order state — for API responses
CREATE TABLE orders (
    order_id        VARCHAR(30)     PRIMARY KEY,
    customer_id     INTEGER         NOT NULL,
    status          VARCHAR(30)     NOT NULL,
    total_amount    DECIMAL(12,2)   NOT NULL,
    currency        VARCHAR(3)      NOT NULL DEFAULT 'INR',
    event_version   INTEGER         NOT NULL,  -- Last event version applied
    created_at      TIMESTAMPTZ     NOT NULL,
    updated_at      TIMESTAMPTZ     NOT NULL
);

-- Line items — denormalized for order detail page
CREATE TABLE order_line_items (
    id              BIGSERIAL       PRIMARY KEY,
    order_id        VARCHAR(30)     NOT NULL REFERENCES orders(order_id),
    sku             VARCHAR(30)     NOT NULL,
    product_name    VARCHAR(200)    NOT NULL,
    quantity        INTEGER         NOT NULL,
    unit_price      DECIMAL(10,2)   NOT NULL,
    total_price     DECIMAL(10,2)   NOT NULL
);

-- Human-readable timeline — for order tracking page
CREATE TABLE order_timeline (
    id              BIGSERIAL       PRIMARY KEY,
    order_id        VARCHAR(30)     NOT NULL,
    event_type      VARCHAR(50)     NOT NULL,
    display_message VARCHAR(300)    NOT NULL,  -- "Your order was shipped via BlueDart"
    occurred_at     TIMESTAMPTZ     NOT NULL,
    event_version   INTEGER         NOT NULL
);
```

### The Saga Pattern — Distributed Transaction Without 2PC

Two-phase commit (2PC) is the traditional solution for distributed transactions.
It is slow, fragile, and doesn't work across microservices or external APIs.
Modern systems use Sagas instead.

**The payment + inventory problem:**

```
Traditional 2PC (wrong approach):
    BEGIN DISTRIBUTED TRANSACTION
        Charge Stripe
        Reserve inventory
    COMMIT
Problem: Stripe doesn't support 2PC. This is impossible.

Saga approach (correct):
    Step 1: Charge Stripe
        → Succeeds: record PaymentCaptured event, proceed
        → Fails: record PaymentFailed event, abort (nothing to compensate)

    Step 2: Reserve inventory
        → Succeeds: record InventoryReserved event, proceed
        → Fails: record InventoryFailed event
                 → COMPENSATE Step 1: call Stripe refund
                 → Record RefundCompleted event

Each step either succeeds (and we proceed) or fails (and we run
compensating transactions for all previously succeeded steps).
Compensating transactions are the undo operations.
```

**Idempotency is critical for Saga:** If the Saga orchestrator crashes between
steps and restarts, it must be able to resume without re-executing completed steps.
Every step checks: "has this step already been completed for this order?"

```java
// Idempotency check before executing each Saga step
public void executePaymentStep(String orderId) {
    // Check if PaymentCaptured event already exists for this order
    boolean alreadyExecuted = eventRepository
        .existsByOrderIdAndEventType(orderId, "PaymentCaptured");

    if (alreadyExecuted) {
        logger.info("Payment step already completed for order {}, skipping", orderId);
        return;  // Idempotent — safe to skip
    }

    // Execute payment
    StripePaymentResult result = stripeService.charge(orderId);
    appendEvent(orderId, "PaymentCaptured", result);
}
```

### The Job Queue — Built From Scratch

The job queue handles warehouse notifications, email sends, and analytics
aggregation asynchronously.

```
MongoDB collection: background_jobs
{
    "_id": ObjectId,
    "jobType": "SEND_ORDER_CONFIRMATION_EMAIL",
    "status": "PENDING",           // PENDING → PROCESSING → COMPLETED/FAILED
    "payload": { orderId: "...", customerEmail: "..." },
    "priority": 1,                 // Lower = higher priority
    "attempts": 0,
    "maxAttempts": 3,
    "retryAt": ISODate,            // When to retry after failure
    "workerId": null,              // Set when worker picks up job
    "lastHeartbeat": null,         // Worker updates every 10 seconds
    "createdAt": ISODate,
    "completedAt": null,
    "errorDetail": null            // Last error message on failure
}

Job acquisition (atomic):
    db.background_jobs.findOneAndUpdate(
        { status: "PENDING", retryAt: { $lte: NOW }, priority: { $lte: X } },
        { $set: { status: "PROCESSING", workerId: "worker-1", lastHeartbeat: NOW } },
        { sort: { priority: 1, createdAt: 1 }, returnDocument: "after" }
    )

Watchdog (runs every 30 seconds):
    Find jobs WHERE status = "PROCESSING" AND lastHeartbeat < NOW - 30 seconds
    These workers died — reset to PENDING with incremented attempts

Dead letter queue:
    Jobs with attempts >= maxAttempts → status = "DEAD"
    Alert dashboard shows DLQ depth
    Manual retry available via admin API
```

**Exponential backoff with jitter:**
```java
// Without jitter: all 500 failed email jobs retry at exactly T+60s
// → thundering herd → mail server overwhelmed → all fail again → repeat

// With jitter: retries spread across a window
private LocalDateTime calculateRetryAt(int attempts) {
    long baseDelaySeconds = (long) Math.pow(2, attempts) * 30;  // 30, 60, 120...
    long jitterSeconds = (long) (Math.random() * 30);           // 0-30 second jitter
    return LocalDateTime.now().plusSeconds(baseDelaySeconds + jitterSeconds);
}
```

### Failure Scenarios and Handling

| Failure | Detection | Behavior |
|---|---|---|
| Stripe API timeout | HTTP timeout after 10s | Retry with idempotency key. Check payment status before retrying charge. |
| Inventory service down | Circuit breaker open | Saga pauses, retries inventory step after 30s backoff |
| Event store write fails | MongoDB exception | Command fails with 500. No partial state. Client retries. |
| Projection builder lags | version gap in PostgreSQL | Read model serves slightly stale data. Acceptable. |
| Saga orchestrator crashes | Heartbeat timeout | Saga resumes from last completed step on restart |
| Worker OOM killed | Heartbeat timeout | Watchdog re-queues job. Worker was stateless. |

---

## 4. Tech Stack Usage

| Technology | Used For | Why This Technology |
|---|---|---|
| Spring Boot | Command handlers, Saga orchestrator, REST API | Mature ecosystem, excellent MongoDB and PostgreSQL drivers |
| MongoDB | Event store (append-only), job queue | Append-only writes, flexible event payload schema, TTL indexes |
| PostgreSQL | Read model projections, reporting | Query optimization, joins for reporting, ACID for read model consistency |
| Redis | Idempotency key cache, distributed locks | Fast existence checks for idempotency, TTL for key expiry |
| Next.js | Order dashboard, customer order tracking | Server-rendered order pages, real-time status via polling |

---

## 5. Key Engineering Concepts You Will Learn

**Event sourcing:** Orders are sequences of immutable facts, not mutable rows.
You will understand why Stripe, Airbnb, and all fintech companies store financial
events this way — it makes auditing, debugging, and time-travel queries trivial.

**CQRS:** Write models and read models have different optimization targets.
Separating them lets each be optimized for its purpose. You will build a new
analytics report by creating a new read projection from existing events — without
touching the write model at all.

**Saga pattern:** Distributed transactions without 2PC. Compensating transactions
as the undo mechanism. You will implement both choreography (events triggering
events) and orchestration (one coordinator) variants and understand why Netflix
and Uber chose orchestration for complex workflows.

**Idempotency:** Processing the same event twice must produce the same result.
This concept appears in payment processing, webhook handling, job queues, and
API design. Master it once here and you'll apply it everywhere.

**Eventual consistency:** Your PostgreSQL read model will lag behind your MongoDB
event store. You'll decide which reads can tolerate staleness (order list page —
yes) and which cannot (payment confirmation — no, serve from event store directly).

**Dead letter queues and observability:** Jobs that fail permanently land in DLQ.
The DLQ depth is a business metric — a spike means a systemic failure in a
downstream dependency. You'll wire this to an alert.

---

## 6. SDE Interview Relevance

**System design questions this directly prepares you for:**
- "Design an order management system" — asked at Amazon, Flipkart, Swiggy
- "How do you handle distributed transactions without 2PC?" — staff-level question
- "Design a reliable job queue" — asked at every company with async processing
- "How do you make your payment system idempotent?" — fintech interview standard

**Concepts interviewers probe:**
- Why append-only events vs mutable rows? (Audit, replay, debugging, compensations)
- How does the Saga handle partial failures? (Compensating transactions per step)
- How do you prevent double-charging? (Idempotency keys per payment intent)
- What happens if the projection builder falls behind? (Eventual consistency — acceptable for most reads)
- Why MongoDB for events and PostgreSQL for projections? (Append throughput vs query optimization)

**Resume bullet point:**
```
OrderStream — Event-Sourced Order Processing Engine
• Implemented Event Sourcing with MongoDB append-only event store —
  full audit trail with point-in-time order state reconstruction
• Saga orchestration pattern for payment + inventory distributed transaction —
  compensating transactions ensure zero orphaned charges on inventory failures
• CQRS architecture separating MongoDB write model from PostgreSQL read projections —
  new analytics views built without touching order write path
• Custom job queue with exponential backoff + jitter, heartbeat-based crash recovery,
  and dead letter queue — zero silent job failures
• Idempotent Stripe payment processing via idempotency keys — safe to retry on timeout
```

---

# PROJECT 3 — SYNCSPACE

## 1. Problem Statement

Figma, Notion, Google Docs, and Miro all solve the same core problem: multiple
users editing shared state simultaneously, with all changes converging to identical
state regardless of network delays or operation ordering.

This is the hardest distributed systems problem in consumer software. Google
reportedly spent 3+ years building Google Docs' real-time collaboration engine.
Figma's multiplayer system is considered one of the most sophisticated in the
industry.

**Real-world context:** Two product managers are editing a requirements document
simultaneously. PM-A types "The user should be able to" at position 50. At the
exact same millisecond, PM-B deletes the word "able" at position 41. Both operations
arrive at the server in unknown order. Both users must end up with identical,
correct text — not a corrupted merge, not one person's changes silently discarded.

**Business context:** Real-time collaboration is one of the highest-value features
in B2B SaaS. It is the primary reason companies pay for Figma over Sketch, for
Notion over Confluence, for Google Workspace over Microsoft Office desktop.
The technical complexity directly enables the business model — no collaboration,
no premium pricing.

---

## 2. Core Features

### MVP (Build First)

| Feature | Description | Engineering Challenge |
|---|---|---|
| Document creation | Create and title a document | Basic CRUD |
| Single-user editing | Rich text editing | Quill.js or ProseMirror integration |
| Real-time presence | See who is in the document | Redis TTL-based presence |
| Cursor sharing | See other users' cursors | WebSocket broadcast |
| Basic OT | Concurrent edits converge | Operational Transform for insert/delete |
| Document persistence | Save document state | MongoDB document storage |

### Advanced Features

| Feature | Description | Engineering Challenge |
|---|---|---|
| Operational history | Full edit history, who changed what | Operation log in MongoDB |
| Version restore | Revert to any previous version | Rebuild state from operation log |
| Comments and mentions | Inline comments on text ranges | Anchor comments to text positions (tricky with OT) |
| Sharing and permissions | View/edit/comment roles | RBAC per document |
| Offline editing | Edit without internet, sync on reconnect | CRDT or queued OT operations |
| Document templates | Start from a template | Template library |
| Export | PDF, Markdown, HTML | Server-side rendering |
| Workspace | Multiple documents in folders | Folder hierarchy, search |
| Dashboard | Recent documents, activity feed | PostgreSQL aggregation |

---

## 3. System Design

### The Core Problem — Concurrent Edits

**Last-write-wins (wrong, what everyone builds first):**
```
User A: INSERT "hello" at position 5  →  sent to server at T+0ms
User B: INSERT "world" at position 5  →  sent to server at T+10ms

Server applies A first, then B.
Document has "helloworldexisting" — correct.

But User A's client also applied their operation locally at T+0ms.
When User B's operation arrives at User A's client, A needs to transform it:
B wanted to insert at position 5, but A already inserted 5 chars.
Transformed: INSERT "world" at position 10.

If we skip this transformation:
User A sees: "hworldelloexisting"  ← WRONG
User B sees: "helloworldexisting" ← RIGHT

Divergence. Permanent. Requires page refresh to fix. Unacceptable.
```

**Operational Transform — the correct approach:**

Every operation is transformed against concurrent operations before application.
The transformation ensures commutativity: op_A transformed against op_B, then
applied — produces the same result as op_B transformed against op_A, then applied.

```java
// The two fundamental operations
public sealed interface Operation permits InsertOperation, DeleteOperation {}

public record InsertOperation(int position, String content, String clientId, int clientVersion) implements Operation {}
public record DeleteOperation(int position, int length, String clientId, int clientVersion) implements Operation {}

// Transform: given two concurrent operations, adjust the second
// so it can be applied after the first with correct result
public class OperationalTransform {

    // Transform op_b assuming op_a was applied first
    public static Operation transform(Operation opA, Operation opB) {
        if (opA instanceof InsertOperation a && opB instanceof InsertOperation b) {
            // A inserted before B's position: B's position shifts right
            if (a.position() <= b.position()) {
                return new InsertOperation(
                    b.position() + a.content().length(),
                    b.content(), b.clientId(), b.clientVersion()
                );
            }
            return b;  // A inserted after B's position: no shift needed
        }

        if (opA instanceof InsertOperation a && opB instanceof DeleteOperation b) {
            // A inserted before B's delete target: B's position shifts right
            if (a.position() <= b.position()) {
                return new DeleteOperation(
                    b.position() + a.content().length(),
                    b.length(), b.clientId(), b.clientVersion()
                );
            }
            return b;
        }

        if (opA instanceof DeleteOperation a && opB instanceof InsertOperation b) {
            // A deleted before B's insert position: B's position shifts left
            if (a.position() < b.position()) {
                int shift = Math.min(a.length(), b.position() - a.position());
                return new InsertOperation(
                    b.position() - shift,
                    b.content(), b.clientId(), b.clientVersion()
                );
            }
            return b;
        }

        if (opA instanceof DeleteOperation a && opB instanceof DeleteOperation b) {
            // Overlapping deletes need careful handling
            // This is where OT gets genuinely complex
            return transformDeleteDelete(a, b);
        }

        throw new IllegalArgumentException("Unknown operation types");
    }
}
```

### High-Level Architecture

```
User A types "hello" in browser
        ↓
Client: buffer operation locally, apply to local document immediately
        (optimistic update — user sees change instantly without waiting for server)
        ↓
Client: send Operation { type: INSERT, pos: 5, content: "hello",
                         clientVersion: 12, docId: "doc-123" }
        ↓
Spring Boot WebSocket endpoint
        ↓
OT Engine:
    Lock document (Redis distributed lock)
    Get server version for this document
    Transform incoming operation against all ops since clientVersion
    Apply transformed operation to server document state
    Increment server version
    Release lock
        ↓
Broadcast transformed operation to all other clients in document room
        ↓
Each client applies the transformed operation to their local document
        ↓
Persist operation to MongoDB operation log (async — non-blocking)
        ↓
Update document content snapshot in MongoDB (every 50 operations)
```

### WebSocket Scaling — The Multi-Instance Problem

Single instance works. Two instances break.

```
Spring Boot Instance 1:
    User A connected here (WebSocket in memory)

Spring Boot Instance 2:
    User B connected here (WebSocket in memory)

User A types → Instance 1 receives operation
Instance 1 must broadcast to User B
But User B's WebSocket is held by Instance 2
Instance 1 cannot directly call Instance 2's send() method
```

**Solution: Redis pub/sub as the broadcast bus:**

```java
// When Instance 1 receives an operation from User A:
// 1. Process OT
// 2. Publish to Redis channel
redisTemplate.convertAndSend("doc:updates:" + docId, transformedOperation);

// Both instances subscribe to all doc channels at startup:
// Instance 1 receives its own publish → skips User A (sender)
// Instance 2 receives the publish → sends to User B
// All clients in the document receive the operation
```

This is the same Redis pub/sub bridge from SUTRAM — but now you'll build it
from scratch and understand every line.

### Presence System — Ephemeral State in Redis

```
Cursor positions change 10 times per second per user.
Storing in PostgreSQL = 600 writes per minute per user = DB overload.
Storing in MongoDB = overkill for temporary data.
Redis with TTL = correct tool.

Redis key:    "presence:{docId}:{userId}"
Redis value:  JSON { cursorPosition, selectionRange, userName, color, lastSeen }
Redis TTL:    30 seconds (auto-expires when user leaves or disconnects)

Cursor broadcast:
    Client sends cursor position every 100ms
    Server: SETEX presence:{docId}:{userId} 30 {payload}
    Server: PUBLISH "doc:cursors:{docId}" {userId, position}
    All clients receive cursor updates via WebSocket subscription

Who is online:
    KEYS presence:{docId}:*  → all users in this document
    (Use SCAN in production — never KEYS on large datasets)
```

### MongoDB Document Storage

```
Collection: documents
{
    "_id": "doc-123",
    "title": "Q3 Product Roadmap",
    "ownerId": "user-456",
    "workspaceId": "ws-789",
    "content": "...",           // Current document content snapshot
    "contentVersion": 142,      // Version of this snapshot
    "permissions": [
        { "userId": "user-456", "role": "OWNER" },
        { "userId": "user-789", "role": "EDITOR" }
    ],
    "createdAt": ISODate,
    "updatedAt": ISODate
}

Collection: operations
{
    "_id": ObjectId,
    "docId": "doc-123",
    "version": 143,                // Server version after this operation applied
    "clientVersion": 12,           // Client's version when operation was sent
    "clientId": "client-abc",
    "operationType": "INSERT",
    "position": 5,
    "content": "hello",
    "userId": "user-456",
    "occurredAt": ISODate
}

Indexes:
    { docId: 1, version: 1 }  UNIQUE  -- Fast range queries for OT transformation
    { docId: 1, occurredAt: -1 }      -- History view
    { occurredAt: -1 }  TTL: 90 days  -- Auto-cleanup old operations
```

### PostgreSQL — Documents Index and Dashboard

```sql
-- Document metadata for list views and search
-- Not content — content lives in MongoDB
CREATE TABLE documents (
    doc_id          VARCHAR(30)     PRIMARY KEY,
    title           VARCHAR(300)    NOT NULL,
    owner_id        INTEGER         NOT NULL REFERENCES users(id),
    workspace_id    INTEGER         REFERENCES workspaces(id),
    is_deleted      BOOLEAN         NOT NULL DEFAULT FALSE,
    created_at      TIMESTAMPTZ     NOT NULL DEFAULT NOW(),
    last_edited_at  TIMESTAMPTZ     NOT NULL DEFAULT NOW(),
    last_editor_id  INTEGER         REFERENCES users(id)
);

-- Permissions — who can do what to which document
CREATE TABLE document_permissions (
    id              BIGSERIAL       PRIMARY KEY,
    doc_id          VARCHAR(30)     NOT NULL REFERENCES documents(doc_id),
    user_id         INTEGER         NOT NULL REFERENCES users(id),
    role            VARCHAR(20)     NOT NULL,  -- OWNER, EDITOR, COMMENTER, VIEWER
    granted_at      TIMESTAMPTZ     NOT NULL DEFAULT NOW(),
    UNIQUE (doc_id, user_id)
);

-- Activity feed — who did what recently
CREATE TABLE document_activity (
    id              BIGSERIAL       PRIMARY KEY,
    doc_id          VARCHAR(30)     NOT NULL,
    user_id         INTEGER         NOT NULL,
    activity_type   VARCHAR(50)     NOT NULL,  -- EDITED, COMMENTED, SHARED, VIEWED
    occurred_at     TIMESTAMPTZ     NOT NULL DEFAULT NOW()
);
```

### The CAP Theorem — Applied to Real Decisions in This System

The CAP theorem states that a distributed system can only guarantee two of:
Consistency, Availability, Partition tolerance. Partition tolerance is mandatory
(network failures happen). So every distributed system chooses between
Consistency and Availability for each piece of state.

In SyncSpace, you make different choices for different data:

| Data | C or A? | Reasoning |
|---|---|---|
| Document content (OT state) | **Consistency** | Both users must converge to identical text. Inconsistency means corrupted document. |
| Cursor positions | **Availability** | Slightly stale cursor (200ms) is fine. Better than blocking on cursor broadcast. |
| Presence indicators | **Availability** | User shown as online for 30 extra seconds after disconnect is acceptable. |
| Document permissions | **Consistency** | User with revoked access must not be able to continue editing. |
| Operation log (MongoDB) | **Availability + Eventual Consistency** | Operations written async. Slight lag in history view acceptable. |

This is how senior engineers think. Not "we use consistency" or "we use availability" — but which consistency model for which data based on the business impact of getting it wrong.

### Failure Scenarios and Handling

| Failure | Detection | Behavior |
|---|---|---|
| WebSocket disconnect during edit | Connection closed event | Client buffers pending operations. On reconnect, sends buffered ops with last known version. Server transforms against ops received while offline. |
| Redis pub/sub down | Connection error | WebSocket broadcast fails. Clients see stale cursors. OT still works (processes on single instance). Log alert. |
| OT lock timeout | Redis lock TTL expires | Operation rejected with 409. Client retries. Prevents deadlock. |
| MongoDB write fails | Exception on operation persist | Operation still applied in memory, broadcast to clients. Async retry for persistence. Document state correct; history slightly incomplete. |
| Server crash during OT | Client heartbeat timeout | Client reconnects. Server sends current document version. Client re-syncs from last acknowledged version. |

---

## 4. Tech Stack Usage

| Technology | Used For | Why This Technology |
|---|---|---|
| Spring Boot | WebSocket server, OT engine, REST API | Strong WebSocket support, good concurrency model for OT processing |
| MongoDB | Document content, operation log | Flexible document schema, TTL index for operation cleanup, fast writes |
| PostgreSQL | Document metadata, permissions, activity | ACID for permission changes, joins for dashboard queries |
| Redis | Presence state, pub/sub broadcast, OT locks | Sub-millisecond presence TTL, pub/sub enables multi-instance WebSocket routing |
| Next.js | Editor UI, dashboard | ProseMirror or Quill.js integration, WebSocket client, server-rendered document list |

---

## 5. Key Engineering Concepts You Will Learn

**Operational Transform:** The algorithm that makes Google Docs possible.
You'll implement insert/delete transformation, understand why the order of
transformation matters, and debug the edge cases that make two documents diverge.

**WebSocket scaling across instances:** Why a single WebSocket server doesn't
scale horizontally. How Redis pub/sub acts as the cross-instance broadcast bus.
Why sticky sessions are the fragile alternative you should avoid.

**Ephemeral vs durable state:** Cursor positions do not belong in a database.
Presence state does not need to survive a server restart. Redis TTL-based
presence is the correct tool. You'll understand why storage choice must match
the durability requirement of the data.

**Optimistic UI updates:** Clients apply operations locally before server
confirmation. This is why editors feel instantaneous. The client must be able
to roll back if the server rejects the operation. You'll build this and
understand why Figma and Notion feel faster than native apps.

**Distributed locking:** The OT engine must process operations for a document
one at a time. Redis distributed lock (SETNX with TTL) ensures this even across
multiple server instances. You'll handle lock acquisition failure, lock TTL
expiry, and deadlock prevention.

**The CAP theorem in practice:** Not as an interview concept but as a daily
engineering decision. Cursor positions are eventually consistent. Document
content is strongly consistent. Same system, two different consistency models,
intentional choice based on business impact of failure.

---

## 6. SDE Interview Relevance

**System design questions this directly prepares you for:**
- "Design Google Docs / Figma / Notion" — asked at Google, Meta, Atlassian, Figma
- "How do you scale WebSocket connections horizontally?" — common at any real-time product company
- "Explain the CAP theorem with a real example" — you have a concrete, nuanced answer
- "How do you handle concurrent updates to shared state?" — the core distributed systems problem

**Concepts interviewers probe:**
- How does OT handle three concurrent edits? (Transform each against all preceding operations)
- Why Redis for presence and not PostgreSQL? (Ephemeral state needs TTL, not ACID)
- How do you route WebSocket messages across instances? (Redis pub/sub — same pattern as Slack's internal architecture)
- What happens when a client is offline for 5 minutes then reconnects? (Re-sync from last version, server transforms buffered operations)
- Consistency vs availability for document state? (Content = strong consistency, cursors = eventual consistency, explicit trade-off)

**Resume bullet point:**
```
SyncSpace — Real-Time Collaborative Document Editor
• Operational Transform engine handling concurrent insert/delete convergence —
  multiple simultaneous editors always converge to identical document state
• Redis pub/sub WebSocket broadcast routing enabling horizontal scaling
  across multiple Spring Boot instances — no sticky sessions
• TTL-based presence system in Redis: cursor positions, online indicators —
  ephemeral state with zero cleanup logic required
• Optimistic UI updates with server-side OT validation and client rollback —
  sub-10ms perceived edit latency
• Explicit CAP theorem trade-offs: strong consistency for document content,
  eventual consistency for cursors and presence based on failure impact analysis
```

---

# CROSS-PROJECT CONCEPTS SUMMARY

The following concepts appear across all three projects. Mastering them through
repetition across different contexts is how senior engineers think.

## Idempotency

| Project | Where It Appears |
|---|---|
| URL Shortener | Creating the same short link twice → same result, not duplicate |
| OrderStream | Stripe webhook processed twice → payment captured once, not twice |
| SyncSpace | WebSocket reconnect sends operation twice → applied once, not twice |

**The pattern:** Before executing an operation, check if it has already been
executed. Use a unique key (idempotency key) to identify the operation. Store
execution results keyed by idempotency key.

## Async Processing

| Project | Where It Appears |
|---|---|
| URL Shortener | Analytics recording never slows down redirect |
| OrderStream | Warehouse notification, email sending after order confirmed |
| SyncSpace | Operation log persistence never slows down OT broadcast |

**The pattern:** The hot path (redirect, order confirmation, document edit)
executes and responds. Side effects (analytics, notifications, logging) execute
asynchronously without blocking the response.

## Redis for Ephemeral State

| Project | What Lives in Redis |
|---|---|
| URL Shortener | Link cache, rate limit counters |
| OrderStream | Idempotency key cache, distributed lock for Saga |
| SyncSpace | Presence state, pub/sub channels, OT distributed lock |

**The pattern:** If data is temporary, frequently read, and losing it is acceptable,
Redis is the right tool. PostgreSQL and MongoDB are for data you cannot afford
to lose.

## Eventual Consistency

| Project | Where It Appears |
|---|---|
| URL Shortener | Click count shown on dashboard may lag 30 seconds |
| OrderStream | Order list view may not show latest status for 100ms |
| SyncSpace | Cursor positions may be 200ms stale |

**The pattern:** Not all data needs to be consistent at all times. Identify
which reads can tolerate staleness and which cannot. Design accordingly.

---

# TECH STACK DECISION MATRIX

| Scenario | Use PostgreSQL | Use MongoDB | Use Redis |
|---|---|---|---|
| Relational data with FK constraints | ✅ | ❌ | ❌ |
| High write volume, flexible schema | ❌ | ✅ | ❌ |
| Append-only event log | ❌ | ✅ | ❌ |
| Sub-millisecond reads | ❌ | ❌ | ✅ |
| Temporary / ephemeral state | ❌ | ❌ | ✅ |
| Complex reporting / analytics | ✅ | ❌ | ❌ |
| Pub/sub messaging | ❌ | ❌ | ✅ |
| Data you cannot afford to lose | ✅ | ✅ | ❌ |
| TTL-based auto expiry | ❌ | ✅ (TTL index) | ✅ (key TTL) |
| Distributed locking | ❌ | ❌ | ✅ (SETNX) |

---

# BUILD ORDER AND TIMELINE

```
PHASE 0 — FOUNDATIONS (Weeks 1-5)
    Java basics (Helsinki MOOC Parts 1-7)
    Spring Boot core (official guides)
    Next.js dashboard tutorial
    MongoDB M001

PHASE 1 — URL SHORTENER (Weeks 6-10)
    Week 6:   Project setup, Base62 encoding, PostgreSQL schema, redirect endpoint
    Week 7:   Redis cache-aside, rate limiting (token bucket)
    Week 8:   MongoDB click events, async analytics recording
    Week 9:   Next.js dashboard, link management UI
    Week 10:  Tests, deploy to free tier, write documentation

PHASE 2 — ORDERSTREAM (Weeks 11-18)
    Week 11:  Event sourcing setup, MongoDB event store, basic order commands
    Week 12:  CQRS — PostgreSQL read model projections, event listener
    Week 13:  Saga pattern — payment + inventory with compensating transactions
    Week 14:  Job queue from scratch — acquisition, heartbeat, watchdog, DLQ
    Week 15:  Exponential backoff + jitter, idempotency throughout
    Week 16:  Next.js order dashboard, timeline view
    Week 17:  Tests, edge cases, failure scenarios
    Week 18:  Deploy, documentation, resume bullet points

PHASE 3 — SYNCSPACE (Weeks 19-28)
    Week 19:  WebSocket foundation in Spring Boot, basic document CRUD
    Week 20:  Operational Transform — insert/insert, insert/delete transforms
    Week 21:  OT — delete/delete, edge cases, convergence testing
    Week 22:  Redis pub/sub for multi-instance WebSocket routing
    Week 23:  Presence system — cursor sharing, online indicators
    Week 24:  Optimistic UI in Next.js, client-side OT application
    Week 25:  Offline support — buffer and re-sync on reconnect
    Week 26:  Permissions, sharing, workspace structure
    Week 27:  Tests — concurrent edit scenarios, connection failure scenarios
    Week 28:  Deploy, documentation, resume bullet points

TOTAL: 28 weeks (~7 months)
TOTAL COST: ₹0
```

---

# FREE HOSTING REFERENCE

| Service | Hosts | Free Limit |
|---|---|---|
| Vercel | All Next.js frontends | Unlimited personal projects |
| Render | All Spring Boot backends | 512MB RAM, sleeps after 15 min |
| Supabase | PostgreSQL | 500MB, 2 projects |
| MongoDB Atlas | MongoDB | 512MB M0 cluster |
| Upstash | Redis | 10,000 commands/day |
| cron-job.org | Keep Render awake | Free, unlimited pings |
| GitHub Actions | CI/CD pipelines | 2,000 min/month free |

**Keep Render awake:** Set cron-job.org to ping `/actuator/health` every 10
minutes. Render never spins down. Demo is always instant.

---

*Document version: 1.0*
*Projects: URL Shortener · OrderStream · SyncSpace*
*Stack: Next.js · Spring Boot · PostgreSQL · MongoDB · Redis*
*Timeline: 28 weeks · Total cost: ₹0*
*Purpose: SDE portfolio covering backend engineering, distributed systems, system design, business thinking*
