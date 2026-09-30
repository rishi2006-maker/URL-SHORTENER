---
name: recover
description: >
  Debugging and recovery guide for the URL Shortener project.
  Load when something is broken, the system is behaving unexpectedly,
  or you need to diagnose a failure. Covers systematic debugging workflows,
  common failure modes, diagnostic commands, and recovery procedures for
  all layers of the stack.
---

# Recover — Debugging & Recovery Guide

> **Load when something is broken or the system is behaving unexpectedly.**

---

## 1. Debugging Workflow

Follow this exact sequence. Do not skip steps.

```
Step 1: REPRODUCE
    → Can you make it fail consistently?
    → What are the exact steps to trigger the bug?
    → What is the expected behavior vs actual behavior?

Step 2: ISOLATE
    → Which layer is failing? (Frontend / API / Database / Cache)
    → Is the failure in the request, the processing, or the response?
    → Does it fail for all inputs or specific ones?

Step 3: DIAGNOSE
    → Read error messages carefully — the answer is often in the message.
    → Check logs at the failing layer.
    → Check the data state (localStorage / PostgreSQL / Redis / MongoDB).

Step 4: FIX
    → Fix the root cause, not the symptom.
    → Test the fix against the reproduction steps.
    → Check for regressions — did the fix break something else?

Step 5: PREVENT
    → Add validation/error handling to prevent recurrence.
    → Add a test case if applicable.
    → Update documentation if the failure was a knowledge gap.
```

---

## 2. Layer-by-Layer Diagnostics

### Frontend Failures

#### Page won't load / blank screen

```
Check 1: Browser console → Look for JavaScript errors
Check 2: Network tab → Are requests failing? What status codes?
Check 3: Is 'use client' directive present on interactive components?
Check 4: Next.js dev server running? → npm run dev
Check 5: Node modules installed? → npm install
Check 6: Port conflict? → Check if port 3000 is in use
```

#### Component not rendering

```
Check 1: Is the component imported correctly? (case-sensitive paths)
Check 2: Is it a server component trying to use useState/useEffect?
         → Add 'use client' at the top
Check 3: Is it conditionally rendered? Check the condition.
Check 4: React DevTools → Is the component in the tree?
Check 5: Is there an error boundary catching and swallowing the error?
```

#### localStorage errors

```
Check 1: Are you in a server-side rendering context?
         → localStorage only exists in browser
         → Wrap in useEffect or check typeof window !== 'undefined'
Check 2: Is storage full? → try/catch around setItem
Check 3: Is the data corrupted? → JSON.parse failing?
         → Clear storage: localStorage.removeItem('snip_links')
Check 4: Private/incognito mode? → localStorage may be unavailable
```

#### Styling broken

```
Check 1: Tailwind CSS processing → Check postcss.config.mjs
Check 2: globals.css imported in layout.js?
Check 3: Dark mode class on <html>? → Check useDarkMode hook
Check 4: CSS class typo? → Tailwind won't warn about invalid classes
Check 5: Specificity conflict? → Check for !important overrides
```

---

### Backend Failures (Future — Spring Boot)

#### Application won't start

```
Check 1: Java version → must be 21+
         → java --version
Check 2: Database connection → is PostgreSQL running?
         → Check spring.datasource.url in application.yml
Check 3: Port conflict → is port 8080 in use?
         → Change with server.port in application.yml
Check 4: Missing dependency → check pom.xml / build.gradle
         → mvn dependency:tree (or gradle dependencies)
Check 5: Bean creation error → read the full stack trace
         → Usually a missing @Bean or circular dependency
```

#### API returns wrong status code

```
Expected 201 → Getting 200?
    → Check controller: return ResponseEntity.status(201).body(dto)

Expected 302 → Getting 200?
    → Check: return ResponseEntity.status(302).header("Location", url).build()

Expected 404 → Getting 500?
    → Exception not caught by @ControllerAdvice
    → Add handler for the specific exception type

Expected 410 → Getting 404?
    → Check: expired/inactive links throw LinkExpiredException, not LinkNotFoundException
```

#### Redis connection failure

```
Check 1: Is Redis running / accessible?
         → redis-cli ping → should return PONG
Check 2: Connection string correct?
         → spring.data.redis.host / port / password
Check 3: Firewall / network issue?
         → Can you telnet to the Redis host:port?
Check 4: Is the fallback to PostgreSQL working?
         → The redirect should still work, just slower

Recovery:
    → Redis failure should NEVER cause 500
    → Code must catch RedisConnectionFailureException and fall through
    → If it's causing 500, fix the exception handling
```

#### Database connection exhausted

```
Check 1: Connection pool size → spring.datasource.hikari.maximum-pool-size
         → Default is 10, may need more under load
Check 2: Leaking connections? → Are connections being returned?
         → Check for missing @Transactional or unclosed resources
Check 3: Slow queries holding connections?
         → Enable slow query logging
         → Check EXPLAIN ANALYZE on suspect queries
Check 4: Too many concurrent requests?
         → Check if rate limiting is working

Recovery:
    → Restart the application (connections will be reset)
    → Increase pool size if legitimate load
    → Fix connection leaks if found
```

---

### Database Failures

#### PostgreSQL — Data inconsistency

```
Symptom: Link exists in DB but redirect says "not found"
Check:
    SELECT * FROM links WHERE short_code = 'abc123';
    → Does the row exist?
    → Is is_active = true?
    → Is expires_at in the future?

Symptom: Click count not incrementing
Check:
    SELECT * FROM link_analytics_daily WHERE link_id = X;
    → Is the async analytics writer running?
    → Is there a MongoDB error preventing click recording?
    → Check application logs for analytics errors
```

#### Redis — Stale cache

```
Symptom: Updated a link but old data still being used
Cause: Cache not invalidated after update

Fix:
    1. Delete the stale key:
       redis-cli DEL "link:abc123"
    2. Fix the code: ensure update/deactivate/delete operations
       always call redis.delete("link:" + shortCode)

Prevention:
    → Every write to links table MUST invalidate the Redis cache
    → TTL is a safety net, not the primary invalidation mechanism
```

#### MongoDB — Click events not recording

```
Check 1: MongoDB Atlas connection → is the cluster accessible?
Check 2: Async thread pool → is it exhausted?
         → Check spring.task.execution.pool.core-size
Check 3: Write concern → are writes acknowledged?
Check 4: TTL index deleting too aggressively?
         → Verify expireAfterSeconds = 7776000 (90 days)

Recovery:
    → Click events are fire-and-forget
    → Lost events are acceptable (slightly inaccurate analytics)
    → Fix the connection/config and events will resume recording
```

---

## 3. Common Failure Scenarios

### Scenario: "Short link redirects to wrong URL"

```
Diagnosis:
    1. Check localStorage (prototype) or PostgreSQL (production):
       → Is the short_code → long_url mapping correct?
    2. Check Redis cache:
       → Is the cached value stale?
       → redis-cli GET "link:abc123"
    3. Check if the link was updated after caching:
       → Cache invalidation might have failed

Fix:
    → If cache is stale: DEL the Redis key
    → If DB data is wrong: this is a data corruption issue — investigate
    → If mapping was never correct: bug in link creation logic
```

### Scenario: "All redirects are slow (> 100ms)"

```
Diagnosis:
    1. Is Redis responding?
       → redis-cli ping
       → If no PONG: Redis is down, all reads hitting PostgreSQL
    2. Is the PostgreSQL query slow?
       → EXPLAIN ANALYZE SELECT * FROM links WHERE short_code = 'abc123';
       → Missing index? Check idx_links_short_code exists
    3. Is analytics blocking the redirect?
       → Analytics must be @Async — check if it's on the main thread

Fix:
    → Redis down: fix Redis connection, redirects will speed up when cache warms
    → Slow query: add/rebuild index
    → Blocking analytics: make it @Async, wrap in try/catch
```

### Scenario: "Link creation returns 409 but alias is not taken"

```
Diagnosis:
    1. Check PostgreSQL:
       SELECT * FROM links WHERE short_code = 'my-alias';
       → Does a row exist?
    2. Check Redis:
       → Is there a rate limit key blocking?
    3. Check for deleted links:
       → Was the link deleted but short_code not released?
       → Soft-delete (is_active = false) vs hard-delete

Fix:
    → If row exists in DB: the alias IS taken — user error
    → If no row exists: bug in uniqueness check — investigate
    → If soft-deleted: decide policy — reuse deleted aliases or not
```

### Scenario: "Dashboard shows 0 clicks but I clicked the link"

```
Diagnosis:
    1. Did the redirect actually happen?
       → Check browser network tab — was there a 302?
    2. Is the click being recorded?
       → Check MongoDB: db.click_events.find({ shortCode: "abc123" })
       → Check PostgreSQL: SELECT * FROM link_analytics_daily WHERE link_id = X
    3. Is the dashboard reading from the right source?
       → Prototype: localStorage click counter
       → Production: PostgreSQL analytics table

Fix:
    → If click not recorded: analytics writer is broken — check logs
    → If click recorded but not showing: dashboard query is wrong
    → If prototype: check lib/storage.js incrementClicks() is being called
```

### Scenario: "Frontend build fails"

```
Check 1: npm install → resolve dependency issues
Check 2: Node.js version → check .nvmrc or engines in package.json
Check 3: Clear .next cache:
         → Remove .next directory
         → npm run build
Check 4: TypeScript / ESLint errors → read the error output carefully
Check 5: Import path errors → case-sensitive file systems may fail
         → Verify exact casing of import paths
```

---

## 4. Emergency Recovery Procedures

### Reset Prototype Data (localStorage)

```javascript
// In browser console:
localStorage.removeItem('snip_links');
localStorage.removeItem('snip_counter');
// Clear all click counts:
Object.keys(localStorage)
  .filter(k => k.startsWith('snip_clicks_'))
  .forEach(k => localStorage.removeItem(k));
```

### Reset Redis Cache (Production)

```bash
# Delete all link cache keys (careful in production!)
redis-cli KEYS "link:*" | xargs redis-cli DEL

# Delete all rate limit keys
redis-cli KEYS "ratelimit:*" | xargs redis-cli DEL

# Nuclear option — flush entire Redis (LAST RESORT)
redis-cli FLUSHDB
```

### Rebuild PostgreSQL Analytics from MongoDB

```javascript
// If PostgreSQL analytics table is corrupted or lost,
// rebuild from MongoDB click_events:
db.click_events.aggregate([
    { $group: {
        _id: { linkId: "$linkId", date: { $dateToString: { format: "%Y-%m-%d", date: "$timestamp" } }, country: "$country", device: "$deviceType" },
        count: { $sum: 1 }
    }}
]);
// Insert results into link_analytics_daily table
```

---

## 5. Health Check Endpoints (Production)

```
GET /actuator/health        → Overall system health
GET /actuator/health/db     → PostgreSQL connectivity
GET /actuator/health/redis  → Redis connectivity
GET /actuator/health/mongo  → MongoDB connectivity

Expected response:
{
    "status": "UP",
    "components": {
        "db": { "status": "UP" },
        "redis": { "status": "UP" },
        "mongo": { "status": "UP" }
    }
}
```

---

## 6. When to Escalate

If you've followed this guide and the issue persists:

1. **Data corruption in PostgreSQL** → Check Supabase backups, consider restore.
2. **MongoDB cluster unreachable** → Check Atlas dashboard for maintenance/outage.
3. **Redis consistently failing** → Check Upstash dashboard, consider free tier limits.
4. **Consistent 500 errors with no clear cause** → Enable debug logging, capture full stack traces.
5. **Production data leak** → Immediately disable affected endpoints. Investigate access logs.
