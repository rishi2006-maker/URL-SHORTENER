# Performance Testing & Load Testing Documentation

## URL Shortener — Complete Test Suite

---

## Table of Contents

- [1. Tool Selection](#1-tool-selection)
- [2. Test Environment Setup](#2-test-environment-setup)
- [3. Test Categories Overview](#3-test-categories-overview)
- [4. Endpoint Inventory & SLOs](#4-endpoint-inventory--slos)
- [5. Test Scenarios](#5-test-scenarios)
  - [5.1 Smoke Test](#51-smoke-test)
  - [5.2 Load Test](#52-load-test)
  - [5.3 Stress Test](#53-stress-test)
  - [5.4 Spike Test](#54-spike-test)
  - [5.5 Soak / Endurance Test](#55-soak--endurance-test)
  - [5.6 Breakpoint Test](#56-breakpoint-test)
  - [5.7 Rate Limit Validation Test](#57-rate-limit-validation-test)
  - [5.8 Cache Performance Test](#58-cache-performance-test)
  - [5.9 Database Bottleneck Test](#59-database-bottleneck-test)
  - [5.10 Concurrent Write Test](#510-concurrent-write-test)
- [6. k6 Test Scripts](#6-k6-test-scripts)
  - [6.1 Shared Helpers](#61-shared-helpers)
  - [6.2 Smoke Test Script](#62-smoke-test-script)
  - [6.3 Load Test Script](#63-load-test-script)
  - [6.4 Stress Test Script](#64-stress-test-script)
  - [6.5 Spike Test Script](#65-spike-test-script)
  - [6.6 Soak Test Script](#66-soak-test-script)
  - [6.7 Rate Limit Test Script](#67-rate-limit-test-script)
  - [6.8 Cache Performance Test Script](#68-cache-performance-test-script)
- [7. Expected Output & Metrics](#7-expected-output--metrics)
- [8. Pass/Fail Criteria (Thresholds)](#8-passfail-criteria-thresholds)
- [9. Sample k6 Output](#9-sample-k6-output)
- [10. CI/CD Integration](#10-cicd-integration)
- [11. Monitoring During Tests](#11-monitoring-during-tests)
- [12. Troubleshooting Playbook](#12-troubleshooting-playbook)
- [13. Test Schedule](#13-test-schedule)

---

## 1. Tool Selection

### Why k6?

| Tool | Language | Cloud | CI/CD | Protocol Support | Verdict |
|---|---|---|---|---|---|
| **k6** | JavaScript | Grafana Cloud | ✅ Native | HTTP/1.1, HTTP/2, WebSocket, gRPC | ✅ **Selected** |
| Gatling | Scala/Java | Gatling Enterprise | ✅ Plugin | HTTP/1.1, HTTP/2, WebSocket | Good but steep learning curve |
| JMeter | XML/GUI | BlazeMeter | ✅ Plugin | Everything | Heavy, GUI-dependent, slow |
| Locust | Python | Locust Cloud | ✅ Plugin | HTTP primarily | Good but limited metrics |
| Artillery | JavaScript | Artillery Cloud | ✅ Native | HTTP, WebSocket | Simpler but less powerful |
| wrk/wrk2 | Lua | None | Manual | HTTP only | Too basic for real scenarios |

### k6 Advantages for This Project

1. **JavaScript API** — Write tests in the same language as the Next.js frontend
2. **Developer-first** — Tests are code, stored in Git, reviewed in PRs
3. **Built-in metrics** — P50, P90, P95, P99 latencies out of the box
4. **Thresholds** — Define pass/fail criteria that can gate CI/CD pipelines
5. **Scenarios** — Model real traffic patterns (ramp-up, spike, constant)
6. **Low resource usage** — Single k6 binary can generate 10k+ RPS on a laptop
7. **Grafana integration** — Stream results to Grafana dashboards in real-time
8. **No JVM warm-up** — Go binary, instant start (unlike Gatling/JMeter)

### Installation

```bash
# Windows (winget)
winget install grafana.k6

# Windows (chocolatey)
choco install k6

# macOS
brew install k6

# Linux
sudo apt-get install k6

# Docker
docker run --rm -i grafana/k6 run - < script.js

# Verify installation
k6 version
```

---

## 2. Test Environment Setup

### Prerequisites

```
┌──────────────┐     ┌──────────────┐     ┌──────────────┐
│   k6 Runner  │────▶│  Spring Boot │────▶│  PostgreSQL  │
│  (localhost)  │     │   :8080      │     │   :5432      │
└──────────────┘     └──────┬───────┘     └──────────────┘
                           │
                     ┌─────┴─────┐
                     │           │
               ┌─────▼──┐  ┌────▼────┐
               │ MongoDB │  │  Redis  │
               │ :27017  │  │  :6379  │
               └─────────┘  └─────────┘
```

### Environment Checklist

```bash
# 1. Start infrastructure
cd urlshortener-backend/url-shortener
docker compose up -d postgres mongodb redis

# 2. Start the application
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev

# 3. Verify the app is healthy
curl http://localhost:8080/actuator/health

# 4. Seed test data (create a test user)
curl -X POST http://localhost:8080/api/auth/register \
  -H "Content-Type: application/json" \
  -d '{"username":"perftest","email":"perftest@test.com","password":"TestPass123!"}'

# 5. Save the JWT token for authenticated tests
TOKEN=$(curl -s -X POST http://localhost:8080/api/auth/login \
  -H "Content-Type: application/json" \
  -d '{"usernameOrEmail":"perftest","password":"TestPass123!"}' | jq -r '.token')

echo $TOKEN
```

### Test Data Seeding

For meaningful load tests, pre-seed the database:

```bash
# Create 1000 test links
for i in $(seq 1 1000); do
  curl -s -X POST http://localhost:8080/api/links \
    -H "Content-Type: application/json" \
    -H "Authorization: Bearer $TOKEN" \
    -d "{\"longUrl\":\"https://example.com/page/$i\",\"expiryDays\":30}" > /dev/null
done
```

### Directory Structure

```
urlshortener-backend/url-shortener/
├── perf-tests/
│   ├── scripts/
│   │   ├── helpers.js          # Shared utility functions
│   │   ├── smoke-test.js       # Quick health check
│   │   ├── load-test.js        # Normal load simulation
│   │   ├── stress-test.js      # Beyond-capacity testing
│   │   ├── spike-test.js       # Sudden traffic burst
│   │   ├── soak-test.js        # Long-duration endurance
│   │   ├── rate-limit-test.js  # Rate limiter validation
│   │   └── cache-test.js       # Cache hit/miss performance
│   ├── results/                # Output reports (gitignored)
│   └── README.md               # Quick-start instructions
```

---

## 3. Test Categories Overview

```
                        ┌─────────────────────┐
                        │   PERFORMANCE TESTS  │
                        └─────────┬───────────┘
          ┌───────────────────────┼───────────────────────┐
          │                       │                       │
    ┌─────▼─────┐          ┌─────▼─────┐          ┌─────▼─────┐
    │   LOAD    │          │  STRESS   │          │   SOAK    │
    │  TESTS    │          │  TESTS    │          │  TESTS    │
    └─────┬─────┘          └─────┬─────┘          └─────┬─────┘
          │                      │                      │
   Normal traffic          Beyond capacity        Long duration
   Expected users          Find breaking point    Memory leaks
   SLO validation          Error behavior         Connection leaks
                                                  Resource exhaustion
          │                      │
    ┌─────▼─────┐          ┌─────▼─────┐
    │   SMOKE   │          │   SPIKE   │
    │  TESTS    │          │  TESTS    │
    └───────────┘          └───────────┘
   Quick sanity            Sudden traffic bursts
   CI/CD gate              Auto-scaling behavior
```

| Test Type | VUs | Duration | Purpose |
|---|---|---|---|
| Smoke | 1–5 | 30s–1min | Sanity check — does the system work at all? |
| Load | 50–200 | 5–15min | Does the system handle expected traffic within SLOs? |
| Stress | 200–1000+ | 10–20min | Where does the system break? What fails first? |
| Spike | 10→500→10 | 5min | Can the system handle sudden traffic bursts? |
| Soak | 100 | 1–4hrs | Do memory leaks or connection leaks appear over time? |
| Breakpoint | 10→∞ | Until failure | What is the absolute max RPS before 5xx errors? |

---

## 4. Endpoint Inventory & SLOs

### Critical Path (Hot Path)

These endpoints are hit on every user interaction. Performance here directly impacts UX.

| Endpoint | Method | Auth | Rate Limit | Target P95 | Target P99 | Max RPS |
|---|---|---|---|---|---|---|
| `/{code}` | GET | No | 60/min/IP | **< 50ms** | < 100ms | 1000+ |
| `/api/links` | POST | Optional | 3/min/IP | < 200ms | < 500ms | 50 |
| `/api/links` | GET | Optional | 30/min/IP | < 150ms | < 300ms | 200 |

### Standard Path

| Endpoint | Method | Auth | Rate Limit | Target P95 | Target P99 |
|---|---|---|---|---|---|
| `/api/links/{code}` | GET | No | 30/min/IP | < 100ms | < 200ms |
| `/api/links/{code}` | PATCH | JWT | 10/min/IP | < 200ms | < 400ms |
| `/api/links/{code}` | DELETE | JWT | 10/min/IP | < 200ms | < 400ms |
| `/api/links/{code}/stats` | GET | No | 30/min/IP | < 300ms | < 600ms |
| `/api/links/{code}/qr` | GET | No | 30/min/IP | < 150ms | < 300ms |
| `/api/links/{code}/stats/export` | GET | No | 30/min/IP | < 500ms | < 1000ms |
| `/api/links/bulk-delete` | POST | JWT | 10/min/IP | < 500ms | < 1000ms |

### Auth Endpoints

| Endpoint | Method | Target P95 | Target P99 |
|---|---|---|---|
| `/api/auth/register` | POST | < 300ms | < 500ms |
| `/api/auth/login` | POST | < 200ms | < 400ms |
| `/api/auth/me` | GET | < 50ms | < 100ms |

### Infrastructure

| Endpoint | Method | Purpose | Target P95 |
|---|---|---|---|
| `/actuator/health` | GET | Health check | < 20ms |

---

## 5. Test Scenarios

### 5.1 Smoke Test

**Goal:** Verify every endpoint is reachable and returns correct status codes.

| Parameter | Value |
|---|---|
| Virtual Users | 1–3 |
| Duration | 30 seconds |
| Ramp-up | None |
| Pass Criteria | 0 errors, all P95 < 500ms |

**Traffic Pattern:**
```
VUs │
  3 │ ████████████████████████████████
  2 │ ████████████████████████████████
  1 │ ████████████████████████████████
    └────────────────────────────────── time
    0s                              30s
```

**Expected Output:**
- All endpoints return expected status codes (200, 201, 302, 204)
- Zero 5xx errors
- P95 latency under 500ms for all endpoints
- Used as a **CI/CD gate** — blocks deployment if it fails

---

### 5.2 Load Test

**Goal:** Validate the system handles normal expected traffic within SLOs.

| Parameter | Value |
|---|---|
| Virtual Users | 50 → 200 (ramp) |
| Duration | 10 minutes |
| Ramp-up | 2 minutes |
| Steady state | 6 minutes |
| Ramp-down | 2 minutes |
| Pass Criteria | P95 within SLOs, error rate < 1% |

**Traffic Pattern:**
```
VUs │
200 │          ┌──────────────────┐
150 │        /                      \
100 │      /                          \
 50 │    /                              \
  0 │──/                                  \──
    └────────────────────────────────────────── time
    0m    2m                    8m        10m
```

**Traffic Mix (models real user behavior):**

| Action | Weight | Description |
|---|---|---|
| Redirect (`GET /{code}`) | 60% | Most common action — someone clicking a short link |
| List links (`GET /api/links`) | 15% | Dashboard page load |
| Create link (`POST /api/links`) | 10% | User shortening a new URL |
| View stats (`GET /api/links/{code}/stats`) | 8% | Checking analytics |
| Get QR code (`GET /api/links/{code}/qr`) | 5% | Generating QR image |
| Update link (`PATCH /api/links/{code}`) | 2% | Editing a link |

**Expected Output:**
- Request rate: ~500-1500 req/s (depending on hardware)
- Redirect P95: < 50ms (served from Redis cache)
- Create link P95: < 200ms
- List links P95: < 150ms
- Error rate: < 1% (rate limit 429s are expected and excluded)
- HTTP 302 redirect response is the dominant status code

---

### 5.3 Stress Test

**Goal:** Push the system beyond expected capacity to find the breaking point.

| Parameter | Value |
|---|---|
| Virtual Users | 200 → 1000 (ramp) |
| Duration | 15 minutes |
| Ramp-up | 5 minutes (continuous) |
| Pass Criteria | Graceful degradation, no data corruption |

**Traffic Pattern:**
```
VUs  │
1000 │                              ╱
 800 │                           ╱
 600 │                        ╱
 400 │                     ╱
 200 │──────────────────╱
   0 │
     └────────────────────────────────── time
     0m              5m            15m
```

**Expected Output:**
- Identify at what VU count errors start appearing
- P99 latency starts climbing (which endpoint breaks first?)
- Rate limiter returns 429s proportionally
- HikariCP pool exhaustion warnings in logs (if pool is too small)
- Redis connection failures (if Redis maxes out)
- **No data corruption** — this is the critical validation
- System should recover once load decreases

---

### 5.4 Spike Test

**Goal:** Simulate a sudden viral link — traffic surges from normal to 10x in seconds.

| Parameter | Value |
|---|---|
| Virtual Users | 20 → 500 → 20 |
| Duration | 5 minutes |
| Spike-up | 10 seconds |
| Spike duration | 2 minutes |
| Recovery | 10 seconds |
| Pass Criteria | Recovery time < 30s, no crashes |

**Traffic Pattern:**
```
VUs │
500 │          ┌──────────────┐
    │          │              │
    │          │              │
 20 │─────────┘              └──────────
    └────────────────────────────────────── time
    0m    1m                3m        5m
           ↑ spike          ↑ drop
```

**Expected Output:**
- During spike: latency increases, some 429 rate limit responses
- Redis cache absorbs most redirect traffic (cache hit ratio stays high)
- After spike drops: system returns to normal within 30 seconds
- No lingering thread pool exhaustion or memory pressure
- No 500 errors during recovery

---

### 5.5 Soak / Endurance Test

**Goal:** Run sustained load for hours to detect memory leaks, connection leaks, and resource exhaustion.

| Parameter | Value |
|---|---|
| Virtual Users | 100 (constant) |
| Duration | 2–4 hours |
| Pass Criteria | No P95 drift, no memory growth, stable error rate |

**What to Monitor:**
- JVM heap usage via `/actuator/metrics/jvm.memory.used`
- HikariCP active connections via `/actuator/metrics/hikaricp.connections.active`
- Redis connection count
- MongoDB connection count
- P95 latency trend (should be flat, not climbing)
- Thread count (should be stable)

**Expected Output:**
- Flat latency over time (no gradual degradation)
- JVM heap stays within bounds (GC reclaims memory)
- HikariCP connections cycle normally (no leak)
- Thread count doesn't grow unbounded
- If P95 drifts upward over hours → indicates a leak

---

### 5.6 Breakpoint Test

**Goal:** Find the absolute maximum throughput before the system fails.

| Parameter | Value |
|---|---|
| Virtual Users | 10 → +50 every minute |
| Duration | Until 5% error rate |
| Focus | Redirect endpoint only |

**Expected Output:**
- A clear number: "System handles **X req/s** before errors exceed 5%"
- Identifies the first bottleneck (CPU? DB connections? Redis? Network?)
- Becomes the baseline for capacity planning

---

### 5.7 Rate Limit Validation Test

**Goal:** Verify rate limiter correctly blocks excess requests per the config.

| Config | Limit |
|---|---|
| Create links | 3/min/IP |
| Redirect | 60/min/IP |
| Read | 30/min/IP |
| Write | 10/min/IP |

**Expected Output:**
- Requests 1–3 for create: `201 Created`
- Request 4+ for create: `429 Too Many Requests` with `Retry-After` header
- Response includes `X-RateLimit-Limit`, `X-RateLimit-Remaining`, `X-RateLimit-Reset` headers
- Rate limit resets after window expires (60s)

---

### 5.8 Cache Performance Test

**Goal:** Measure the performance difference between cache hit and cache miss.

**Expected Output:**
- **Cache hit** (Redis): Redirect P95 < 15ms
- **Cache miss** (PostgreSQL fallback): Redirect P95 < 80ms
- Cache hit ratio after warm-up: > 90%
- Redis failure graceful degradation: latency increases but no 5xx errors

---

### 5.9 Database Bottleneck Test

**Goal:** Isolate database performance under concurrent query load.

**Focus areas:**
- Paginated listing with search (`LIKE '%query%'`) under 500 VUs
- Concurrent click count increments (atomic `UPDATE`)
- Analytics upsert contention on composite unique key

**Expected Output:**
- pg_trgm indexes reduce search P95 from ~200ms to ~30ms (vs without index)
- Atomic increment doesn't produce lost updates
- Analytics upsert doesn't deadlock under concurrency

---

### 5.10 Concurrent Write Test

**Goal:** Verify data integrity under concurrent writes to the same resource.

**Scenarios:**
- 100 VUs simultaneously click the same short link → click_count should equal exactly 100
- 50 VUs simultaneously create links with auto-generated codes → no duplicate short codes
- 20 VUs simultaneously update the same link → no lost updates

**Expected Output:**
- Final `click_count` matches exactly the number of requests
- Zero duplicate key violations
- All updates are reflected (last-write-wins is acceptable)

---

## 6. k6 Test Scripts

### 6.1 Shared Helpers

```javascript
// perf-tests/scripts/helpers.js

export const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080';

// Default headers for JSON requests
export const jsonHeaders = {
  'Content-Type': 'application/json',
};

// Get auth headers with JWT token
export function authHeaders(token) {
  return {
    'Content-Type': 'application/json',
    'Authorization': `Bearer ${token}`,
  };
}

// Register a test user and return JWT token
export function setupTestUser(http) {
  const uniqueId = `perf_${Date.now()}_${Math.random().toString(36).substring(7)}`;
  
  const registerRes = http.post(`${BASE_URL}/api/auth/register`, JSON.stringify({
    username: uniqueId,
    email: `${uniqueId}@test.com`,
    password: 'TestPass123!',
  }), { headers: jsonHeaders });

  if (registerRes.status === 201) {
    return JSON.parse(registerRes.body).token;
  }

  // If registration fails (user exists), try login
  const loginRes = http.post(`${BASE_URL}/api/auth/login`, JSON.stringify({
    usernameOrEmail: uniqueId,
    password: 'TestPass123!',
  }), { headers: jsonHeaders });

  return JSON.parse(loginRes.body).token;
}

// Create a test link and return the short code
export function createTestLink(http, token) {
  const res = http.post(`${BASE_URL}/api/links`, JSON.stringify({
    longUrl: `https://example.com/page/${Date.now()}`,
    expiryDays: 30,
  }), { headers: authHeaders(token) });

  if (res.status === 201) {
    return JSON.parse(res.body).shortCode;
  }
  return null;
}

// Common thresholds applied to all tests
export const defaultThresholds = {
  'http_req_failed': ['rate<0.01'],         // < 1% error rate
  'http_req_duration': ['p(95)<500'],        // Global P95 < 500ms
};

// Redirect-specific thresholds
export const redirectThresholds = {
  'http_req_duration{endpoint:redirect}': ['p(95)<50', 'p(99)<100'],
};
```

---

### 6.2 Smoke Test Script

```javascript
// perf-tests/scripts/smoke-test.js
// Run: k6 run perf-tests/scripts/smoke-test.js

import http from 'k6/http';
import { check, sleep } from 'k6';
import { BASE_URL, jsonHeaders, authHeaders, defaultThresholds } from './helpers.js';

export const options = {
  vus: 3,
  duration: '30s',
  thresholds: {
    ...defaultThresholds,
    'checks': ['rate>0.99'],  // 99% of checks must pass
  },
};

export default function () {
  // 1. Health check
  let res = http.get(`${BASE_URL}/actuator/health`);
  check(res, {
    'health: status 200': (r) => r.status === 200,
    'health: status UP': (r) => JSON.parse(r.body).status === 'UP',
  });

  // 2. Register a user
  const uniqueId = `smoke_${__VU}_${__ITER}_${Date.now()}`;
  res = http.post(`${BASE_URL}/api/auth/register`, JSON.stringify({
    username: uniqueId,
    email: `${uniqueId}@test.com`,
    password: 'TestPass123!',
  }), { headers: jsonHeaders });
  check(res, { 'register: status 201': (r) => r.status === 201 });
  const token = res.status === 201 ? JSON.parse(res.body).token : null;

  // 3. Login
  res = http.post(`${BASE_URL}/api/auth/login`, JSON.stringify({
    usernameOrEmail: uniqueId,
    password: 'TestPass123!',
  }), { headers: jsonHeaders });
  check(res, { 'login: status 200': (r) => r.status === 200 });

  // 4. Get current user
  if (token) {
    res = http.get(`${BASE_URL}/api/auth/me`, { headers: authHeaders(token) });
    check(res, { 'me: status 200': (r) => r.status === 200 });
  }

  // 5. Create a link
  res = http.post(`${BASE_URL}/api/links`, JSON.stringify({
    longUrl: 'https://example.com/smoke-test',
    expiryDays: 1,
  }), { headers: token ? authHeaders(token) : jsonHeaders });
  check(res, { 'create link: status 201': (r) => r.status === 201 });

  let shortCode = null;
  if (res.status === 201) {
    shortCode = JSON.parse(res.body).shortCode;
  }

  if (shortCode) {
    // 6. Get link
    res = http.get(`${BASE_URL}/api/links/${shortCode}`);
    check(res, { 'get link: status 200': (r) => r.status === 200 });

    // 7. Redirect (don't follow redirect)
    res = http.get(`${BASE_URL}/${shortCode}`, { redirects: 0 });
    check(res, { 'redirect: status 302': (r) => r.status === 302 });

    // 8. QR code
    res = http.get(`${BASE_URL}/api/links/${shortCode}/qr`);
    check(res, {
      'qr: status 200': (r) => r.status === 200,
      'qr: content-type PNG': (r) => r.headers['Content-Type'] === 'image/png',
    });

    // 9. Stats
    res = http.get(`${BASE_URL}/api/links/${shortCode}/stats`);
    check(res, { 'stats: status 200': (r) => r.status === 200 });

    // 10. Update link
    res = http.patch(`${BASE_URL}/api/links/${shortCode}`, JSON.stringify({
      title: 'Smoke Test Link',
    }), { headers: token ? authHeaders(token) : jsonHeaders });
    check(res, { 'update: status 200': (r) => r.status === 200 });

    // 11. Delete link
    res = http.del(`${BASE_URL}/api/links/${shortCode}`, null, {
      headers: token ? authHeaders(token) : jsonHeaders,
    });
    check(res, { 'delete: status 204': (r) => r.status === 204 });
  }

  // 12. List links
  res = http.get(`${BASE_URL}/api/links?page=0&size=10`);
  check(res, { 'list links: status 200': (r) => r.status === 200 });

  sleep(1);
}
```

---

### 6.3 Load Test Script

```javascript
// perf-tests/scripts/load-test.js
// Run: k6 run perf-tests/scripts/load-test.js

import http from 'k6/http';
import { check, sleep, group } from 'k6';
import { Counter, Trend } from 'k6/metrics';
import { BASE_URL, jsonHeaders, authHeaders } from './helpers.js';

// Custom metrics
const redirectLatency = new Trend('redirect_latency', true);
const createLatency = new Trend('create_latency', true);
const listLatency = new Trend('list_latency', true);
const cacheHits = new Counter('cache_hits');
const cacheMisses = new Counter('cache_misses');

export const options = {
  scenarios: {
    load_test: {
      executor: 'ramping-vus',
      startVUs: 0,
      stages: [
        { duration: '2m', target: 100 },   // Ramp to 100 VUs
        { duration: '6m', target: 200 },   // Ramp to 200 VUs (steady state)
        { duration: '2m', target: 0 },     // Ramp down
      ],
    },
  },
  thresholds: {
    'http_req_failed': ['rate<0.01'],
    'redirect_latency': ['p(95)<50', 'p(99)<100'],
    'create_latency': ['p(95)<200', 'p(99)<500'],
    'list_latency': ['p(95)<150', 'p(99)<300'],
    'checks': ['rate>0.95'],
  },
};

// Setup: runs once before the test
export function setup() {
  // Register a test user
  const uniqueId = `loadtest_${Date.now()}`;
  const res = http.post(`${BASE_URL}/api/auth/register`, JSON.stringify({
    username: uniqueId,
    email: `${uniqueId}@test.com`,
    password: 'TestPass123!',
  }), { headers: jsonHeaders });

  const token = JSON.parse(res.body).token;

  // Pre-create 50 links for redirect testing
  const shortCodes = [];
  for (let i = 0; i < 50; i++) {
    const linkRes = http.post(`${BASE_URL}/api/links`, JSON.stringify({
      longUrl: `https://example.com/load-test/page/${i}`,
      expiryDays: 1,
    }), { headers: authHeaders(token) });

    if (linkRes.status === 201) {
      shortCodes.push(JSON.parse(linkRes.body).shortCode);
    }
    sleep(0.1); // Respect rate limits during setup
  }

  return { token, shortCodes };
}

export default function (data) {
  const { token, shortCodes } = data;
  const randomCode = shortCodes[Math.floor(Math.random() * shortCodes.length)];

  // Weighted random action (models real traffic)
  const roll = Math.random() * 100;

  if (roll < 60) {
    // 60% — Redirect (the hot path)
    group('redirect', () => {
      const res = http.get(`${BASE_URL}/${randomCode}`, {
        redirects: 0,
        tags: { endpoint: 'redirect' },
      });
      redirectLatency.add(res.timings.duration);
      check(res, { 'redirect: 302': (r) => r.status === 302 });

      // Track cache performance from latency
      if (res.timings.duration < 20) {
        cacheHits.add(1);
      } else {
        cacheMisses.add(1);
      }
    });

  } else if (roll < 75) {
    // 15% — List links (dashboard)
    group('list_links', () => {
      const page = Math.floor(Math.random() * 5);
      const res = http.get(`${BASE_URL}/api/links?page=${page}&size=20&sort=newest`, {
        headers: authHeaders(token),
      });
      listLatency.add(res.timings.duration);
      check(res, { 'list: 200': (r) => r.status === 200 });
    });

  } else if (roll < 85) {
    // 10% — Create link
    group('create_link', () => {
      const res = http.post(`${BASE_URL}/api/links`, JSON.stringify({
        longUrl: `https://example.com/load/${Date.now()}/${__VU}`,
        expiryDays: 1,
      }), { headers: authHeaders(token) });
      createLatency.add(res.timings.duration);
      check(res, { 'create: 201 or 429': (r) => r.status === 201 || r.status === 429 });
    });

  } else if (roll < 93) {
    // 8% — View stats
    group('view_stats', () => {
      const res = http.get(`${BASE_URL}/api/links/${randomCode}/stats`);
      check(res, { 'stats: 200': (r) => r.status === 200 });
    });

  } else if (roll < 98) {
    // 5% — QR code
    group('qr_code', () => {
      const res = http.get(`${BASE_URL}/api/links/${randomCode}/qr`);
      check(res, { 'qr: 200': (r) => r.status === 200 });
    });

  } else {
    // 2% — Update link
    group('update_link', () => {
      const res = http.patch(`${BASE_URL}/api/links/${randomCode}`, JSON.stringify({
        title: `Updated at ${Date.now()}`,
      }), { headers: authHeaders(token) });
      check(res, { 'update: 200 or 429': (r) => r.status === 200 || r.status === 429 });
    });
  }

  sleep(Math.random() * 2 + 0.5); // 0.5–2.5s think time
}

// Teardown: runs once after the test
export function teardown(data) {
  console.log(`Test completed. ${data.shortCodes.length} test links were created.`);
}
```

---

### 6.4 Stress Test Script

```javascript
// perf-tests/scripts/stress-test.js
// Run: k6 run perf-tests/scripts/stress-test.js

import http from 'k6/http';
import { check, sleep } from 'k6';
import { BASE_URL } from './helpers.js';

export const options = {
  scenarios: {
    stress: {
      executor: 'ramping-vus',
      startVUs: 50,
      stages: [
        { duration: '2m', target: 200 },
        { duration: '3m', target: 400 },
        { duration: '3m', target: 600 },
        { duration: '3m', target: 800 },
        { duration: '2m', target: 1000 },
        { duration: '2m', target: 0 },     // Recovery
      ],
    },
  },
  thresholds: {
    'http_req_failed': ['rate<0.05'],       // < 5% errors (relaxed for stress)
    'http_req_duration': ['p(95)<1000'],     // P95 under 1s
  },
};

export function setup() {
  // Create test links for stress testing
  const codes = [];
  for (let i = 0; i < 20; i++) {
    const res = http.post(`${BASE_URL}/api/links`, JSON.stringify({
      longUrl: `https://example.com/stress/${i}`,
    }), { headers: { 'Content-Type': 'application/json' } });
    if (res.status === 201) {
      codes.push(JSON.parse(res.body).shortCode);
    }
    sleep(0.5);
  }
  return { codes };
}

export default function (data) {
  const code = data.codes[Math.floor(Math.random() * data.codes.length)];

  // Focus on the redirect hot path for stress testing
  const res = http.get(`${BASE_URL}/${code}`, { redirects: 0 });
  check(res, {
    'stress redirect: not 5xx': (r) => r.status < 500,
  });

  sleep(Math.random() * 0.5);
}
```

---

### 6.5 Spike Test Script

```javascript
// perf-tests/scripts/spike-test.js
// Run: k6 run perf-tests/scripts/spike-test.js

import http from 'k6/http';
import { check, sleep } from 'k6';
import { BASE_URL } from './helpers.js';

export const options = {
  scenarios: {
    spike: {
      executor: 'ramping-vus',
      startVUs: 0,
      stages: [
        { duration: '1m', target: 20 },     // Normal load
        { duration: '10s', target: 500 },    // SPIKE!
        { duration: '2m', target: 500 },     // Hold spike
        { duration: '10s', target: 20 },     // Drop back
        { duration: '2m', target: 20 },      // Recovery observation
      ],
    },
  },
  thresholds: {
    'http_req_failed': ['rate<0.10'],        // < 10% during spike
    'http_req_duration': ['p(95)<2000'],      // P95 under 2s (relaxed)
  },
};

export function setup() {
  const codes = [];
  for (let i = 0; i < 10; i++) {
    const res = http.post(`${BASE_URL}/api/links`, JSON.stringify({
      longUrl: `https://example.com/spike/${i}`,
    }), { headers: { 'Content-Type': 'application/json' } });
    if (res.status === 201) codes.push(JSON.parse(res.body).shortCode);
    sleep(0.5);
  }
  return { codes };
}

export default function (data) {
  const code = data.codes[Math.floor(Math.random() * data.codes.length)];
  const res = http.get(`${BASE_URL}/${code}`, { redirects: 0 });
  check(res, {
    'spike: not 5xx': (r) => r.status < 500,
    'spike: responded': (r) => r.status !== 0,
  });
  sleep(Math.random() * 0.3);
}
```

---

### 6.6 Soak Test Script

```javascript
// perf-tests/scripts/soak-test.js
// Run: k6 run perf-tests/scripts/soak-test.js

import http from 'k6/http';
import { check, sleep } from 'k6';
import { Trend } from 'k6/metrics';
import { BASE_URL, jsonHeaders, authHeaders } from './helpers.js';

const latencyOverTime = new Trend('latency_over_time', true);

export const options = {
  scenarios: {
    soak: {
      executor: 'constant-vus',
      vus: 100,
      duration: '2h',    // 2 hours (adjust as needed: 1h, 2h, 4h)
    },
  },
  thresholds: {
    'http_req_failed': ['rate<0.01'],
    'http_req_duration': ['p(95)<200'],
    'latency_over_time': ['p(95)<100'],
  },
};

export function setup() {
  const uniqueId = `soak_${Date.now()}`;
  const res = http.post(`${BASE_URL}/api/auth/register`, JSON.stringify({
    username: uniqueId,
    email: `${uniqueId}@test.com`,
    password: 'TestPass123!',
  }), { headers: jsonHeaders });
  const token = JSON.parse(res.body).token;

  const codes = [];
  for (let i = 0; i < 30; i++) {
    const r = http.post(`${BASE_URL}/api/links`, JSON.stringify({
      longUrl: `https://example.com/soak/${i}`,
      expiryDays: 1,
    }), { headers: authHeaders(token) });
    if (r.status === 201) codes.push(JSON.parse(r.body).shortCode);
    sleep(0.3);
  }
  return { token, codes };
}

export default function (data) {
  const code = data.codes[Math.floor(Math.random() * data.codes.length)];
  const roll = Math.random();

  if (roll < 0.7) {
    // 70% redirects
    const res = http.get(`${BASE_URL}/${code}`, { redirects: 0 });
    latencyOverTime.add(res.timings.duration);
    check(res, { 'soak redirect: ok': (r) => r.status === 302 });
  } else if (roll < 0.85) {
    // 15% list
    http.get(`${BASE_URL}/api/links?page=0&size=20`, {
      headers: authHeaders(data.token),
    });
  } else {
    // 15% stats
    http.get(`${BASE_URL}/api/links/${code}/stats`);
  }

  sleep(1 + Math.random());
}
```

---

### 6.7 Rate Limit Test Script

```javascript
// perf-tests/scripts/rate-limit-test.js
// Run: k6 run perf-tests/scripts/rate-limit-test.js

import http from 'k6/http';
import { check, sleep } from 'k6';
import { Counter } from 'k6/metrics';
import { BASE_URL, jsonHeaders } from './helpers.js';

const rateLimited = new Counter('rate_limited_requests');
const allowed = new Counter('allowed_requests');

export const options = {
  scenarios: {
    rate_limit_burst: {
      executor: 'per-vu-iterations',
      vus: 1,
      iterations: 20,   // Send 20 rapid requests (limit is 3/min for create)
      maxDuration: '30s',
    },
  },
  thresholds: {
    'rate_limited_requests': ['count>10'],   // At least 10 should be blocked
    'allowed_requests': ['count<=5'],         // At most 5 should pass
  },
};

export default function () {
  const res = http.post(`${BASE_URL}/api/links`, JSON.stringify({
    longUrl: `https://example.com/ratelimit/${__ITER}`,
  }), { headers: jsonHeaders });

  if (res.status === 429) {
    rateLimited.add(1);
    check(res, {
      'rate limit: has Retry-After header': (r) => r.headers['Retry-After'] !== undefined,
      'rate limit: body has message': (r) => JSON.parse(r.body).message.includes('Rate limit'),
    });
  } else if (res.status === 201) {
    allowed.add(1);
  }

  check(res, {
    'rate limit: valid response': (r) => r.status === 201 || r.status === 429,
  });

  sleep(0.1); // Rapid fire
}
```

---

### 6.8 Cache Performance Test Script

```javascript
// perf-tests/scripts/cache-test.js
// Run: k6 run perf-tests/scripts/cache-test.js

import http from 'k6/http';
import { check, sleep } from 'k6';
import { Trend, Counter } from 'k6/metrics';
import { BASE_URL, jsonHeaders } from './helpers.js';

const coldLatency = new Trend('cold_cache_latency', true);
const warmLatency = new Trend('warm_cache_latency', true);
const cacheHitCount = new Counter('estimated_cache_hits');
const cacheMissCount = new Counter('estimated_cache_misses');

// Threshold: 20ms is the rough boundary between cache hit (Redis) and miss (DB)
const CACHE_HIT_THRESHOLD_MS = 20;

export const options = {
  scenarios: {
    // Phase 1: Cold cache (first access)
    cold_cache: {
      executor: 'per-vu-iterations',
      vus: 1,
      iterations: 1,
      exec: 'coldCache',
      startTime: '0s',
    },
    // Phase 2: Warm cache (repeated access)
    warm_cache: {
      executor: 'constant-vus',
      vus: 50,
      duration: '2m',
      exec: 'warmCache',
      startTime: '10s',
    },
  },
  thresholds: {
    'warm_cache_latency': ['p(95)<20', 'p(99)<50'],
    'cold_cache_latency': ['p(95)<100'],
  },
};

let testCode = null;

export function setup() {
  // Create a single link to test cache on
  const res = http.post(`${BASE_URL}/api/links`, JSON.stringify({
    longUrl: 'https://example.com/cache-perf-test',
    expiryDays: 1,
  }), { headers: jsonHeaders });

  const code = JSON.parse(res.body).shortCode;
  return { code };
}

export function coldCache(data) {
  // First request — guaranteed cache miss (hits PostgreSQL)
  const res = http.get(`${BASE_URL}/${data.code}`, { redirects: 0 });
  coldLatency.add(res.timings.duration);
  cacheMissCount.add(1);
  check(res, {
    'cold: redirected': (r) => r.status === 302,
  });
  console.log(`Cold cache latency: ${res.timings.duration}ms`);
}

export function warmCache(data) {
  // Subsequent requests — should be cache hits (Redis)
  const res = http.get(`${BASE_URL}/${data.code}`, { redirects: 0 });
  warmLatency.add(res.timings.duration);

  if (res.timings.duration < CACHE_HIT_THRESHOLD_MS) {
    cacheHitCount.add(1);
  } else {
    cacheMissCount.add(1);
  }

  check(res, {
    'warm: redirected': (r) => r.status === 302,
    'warm: fast response': (r) => r.timings.duration < 50,
  });

  sleep(0.1);
}
```

---

## 7. Expected Output & Metrics

### k6 Built-in Metrics

Every k6 test run automatically reports these:

| Metric | Description | What to Watch |
|---|---|---|
| `http_reqs` | Total HTTP requests made | Your throughput — higher is better |
| `http_req_duration` | End-to-end latency (send + wait + receive) | **The primary metric** — check P95 and P99 |
| `http_req_waiting` | Time waiting for server response (TTFB) | Server processing time |
| `http_req_connecting` | TCP connection time | Should be near 0 with keep-alive |
| `http_req_tls_handshaking` | TLS handshake time | 0 for HTTP, watch for HTTPS |
| `http_req_sending` | Time sending request body | Usually < 1ms |
| `http_req_receiving` | Time receiving response body | Indicates payload size issues |
| `http_req_blocked` | Time waiting for a free TCP connection | High = connection pool exhaustion |
| `http_req_failed` | Percentage of failed requests | **Must be < 1% in load tests** |
| `http_reqs` | Requests per second | Your throughput ceiling |
| `vus` | Current active virtual users | Correlate with latency |
| `vus_max` | Peak virtual users | Max concurrency reached |
| `iterations` | Completed test iterations | Successful user journeys |
| `iteration_duration` | Time for one full VU iteration | Full user flow timing |
| `data_received` | Total bytes received | Bandwidth usage |
| `data_sent` | Total bytes sent | Payload size check |
| `checks` | Pass rate of check() assertions | Must be > 95% |

### Custom Metrics (From Our Scripts)

| Metric | Type | Description |
|---|---|---|
| `redirect_latency` | Trend | Redirect endpoint latency (the hot path) |
| `create_latency` | Trend | Link creation latency |
| `list_latency` | Trend | Dashboard listing latency |
| `cache_hits` | Counter | Estimated Redis cache hits (latency < 20ms) |
| `cache_misses` | Counter | Estimated cache misses (latency ≥ 20ms) |
| `cold_cache_latency` | Trend | First-access latency (cache miss) |
| `warm_cache_latency` | Trend | Repeated-access latency (cache hit) |
| `rate_limited_requests` | Counter | Requests blocked by rate limiter |
| `allowed_requests` | Counter | Requests allowed through |
| `latency_over_time` | Trend | Latency tracked over soak test duration |

---

## 8. Pass/Fail Criteria (Thresholds)

### Smoke Test

| Metric | Threshold | Rationale |
|---|---|---|
| `checks` | > 99% pass | Every endpoint must work |
| `http_req_failed` | < 1% | Essentially zero errors |
| `http_req_duration` P95 | < 500ms | Everything should be fast with 1 VU |

### Load Test

| Metric | Threshold | Rationale |
|---|---|---|
| `redirect_latency` P95 | < 50ms | Cache-served redirects must be instant |
| `redirect_latency` P99 | < 100ms | Even the worst redirect is fast |
| `create_latency` P95 | < 200ms | DB write + cache warm |
| `list_latency` P95 | < 150ms | Paginated query with indexes |
| `http_req_failed` | < 1% | Excludes expected 429s |
| `checks` | > 95% | Most assertions pass |

### Stress Test

| Metric | Threshold | Rationale |
|---|---|---|
| `http_req_failed` | < 5% | Errors are expected, but limited |
| `http_req_duration` P95 | < 1000ms | Degradation ok, not failure |

### Spike Test

| Metric | Threshold | Rationale |
|---|---|---|
| `http_req_failed` | < 10% | During spike, some failures ok |
| `http_req_duration` P95 | < 2000ms | Relaxed during extreme load |

### Soak Test

| Metric | Threshold | Rationale |
|---|---|---|
| `http_req_failed` | < 1% | No drift over hours |
| `latency_over_time` P95 | < 100ms | Flat line, no degradation |

---

## 9. Sample k6 Output

```
          /\      |‾‾| /‾‾/   /‾‾/
     /\  /  \     |  |/  /   /  /
    /  \/    \    |     (   /   ‾‾\
   /          \   |  |\  \ |  (‾)  |
  / __________ \  |__| \__\ \_____/ .io

  execution: local
     script: perf-tests/scripts/load-test.js
     output: -

  scenarios: (100.00%) 1 scenario, 200 max VUs, 10m30s max duration
           * load_test: Up to 200 looping VUs for 10m0s

  ✓ redirect: 302
  ✓ list: 200
  ✓ create: 201 or 429
  ✓ stats: 200
  ✓ qr: 200
  ✓ update: 200 or 429

     █ redirect
       ✓ 302 response................: 98.7%

     █ list_links
       ✓ 200 response................: 99.9%

     █ create_link
       ✓ 201 or 429..................: 100.0%

     checks...........................: 98.32% ✓ 45623  ✗ 782

     cache_hits.......................: 38291  382.91/s
     cache_misses.....................: 4231   42.31/s

   ✓ redirect_latency................: avg=12.3ms  min=2.1ms  med=8.4ms  max=234.5ms  p(90)=22.1ms   p(95)=34.2ms   p(99)=78.4ms
   ✓ create_latency..................: avg=45.2ms  min=12.4ms med=38.1ms max=412.3ms  p(90)=89.2ms   p(95)=132.1ms  p(99)=287.4ms
   ✓ list_latency....................: avg=28.4ms  min=5.2ms  med=22.1ms max=345.2ms  p(90)=52.3ms   p(95)=78.4ms   p(99)=156.2ms

     data_received....................: 142 MB  1.4 MB/s
     data_sent........................: 28 MB   280 kB/s
   ✓ http_req_duration................: avg=18.2ms  min=1.2ms  med=10.4ms max=456.3ms  p(90)=32.1ms   p(95)=52.3ms   p(99)=134.5ms
   ✓ http_req_failed..................: 0.12%   ✓ 56       ✗ 46349
     http_req_receiving...............: avg=0.3ms   min=0.01ms med=0.2ms  max=12.4ms   p(90)=0.5ms    p(95)=0.8ms
     http_req_sending.................: avg=0.1ms   min=0.01ms med=0.08ms max=5.2ms    p(90)=0.2ms    p(95)=0.3ms
     http_req_waiting.................: avg=17.8ms  min=1.1ms  med=10.1ms max=453.1ms  p(90)=31.6ms   p(95)=51.8ms
     http_reqs........................: 46405   464.05/s
     iteration_duration...............: avg=1.82s   min=512ms  med=1.65s  max=4.23s
     iterations.......................: 46405   464.05/s
     vus..............................: 200     min=0      max=200
     vus_max..........................: 200     min=200    max=200

  STATUS: PASSED (all thresholds met)
```

### Reading the Output

| Line | Meaning |
|---|---|
| `p(95)=34.2ms` on `redirect_latency` | 95% of redirects completed in under 34.2ms ✅ (target: < 50ms) |
| `http_req_failed: 0.12%` | Only 0.12% of requests failed ✅ (target: < 1%) |
| `http_reqs: 464.05/s` | System handled ~464 requests per second |
| `cache_hits: 38291` vs `cache_misses: 4231` | ~90% cache hit ratio — Redis is working |
| `checks: 98.32%` | 98.32% of assertions passed ✅ (target: > 95%) |
| `STATUS: PASSED` | All thresholds met — safe to deploy |

---

## 10. CI/CD Integration

### GitHub Actions Workflow

```yaml
# .github/workflows/perf-test.yml
name: Performance Tests

on:
  pull_request:
    branches: [main]
    paths:
      - 'urlshortener-backend/**'
  # Manual trigger for full suite
  workflow_dispatch:
    inputs:
      test_type:
        description: 'Test type to run'
        required: true
        default: 'smoke'
        type: choice
        options: [smoke, load, stress, spike]

jobs:
  perf-test:
    runs-on: ubuntu-latest
    
    services:
      postgres:
        image: postgres:15-alpine
        env:
          POSTGRES_USER: postgres
          POSTGRES_PASSWORD: testpass
          POSTGRES_DB: urlshortener
        ports: ['5432:5432']
        options: >-
          --health-cmd pg_isready
          --health-interval 10s
          --health-timeout 5s
          --health-retries 5
      
      mongodb:
        image: mongo:6.0
        ports: ['27017:27017']
      
      redis:
        image: redis:7-alpine
        ports: ['6379:6379']

    steps:
      - uses: actions/checkout@v4

      - name: Set up JDK 21
        uses: actions/setup-java@v4
        with:
          java-version: '21'
          distribution: 'temurin'
          cache: maven

      - name: Build and start app
        working-directory: ./urlshortener-backend/url-shortener
        run: |
          ./mvnw package -DskipTests -q
          java -jar target/url-shortener-0.0.1-SNAPSHOT.jar \
            --spring.profiles.active=dev \
            --spring.datasource.password=testpass &
          
          # Wait for app to be ready
          for i in $(seq 1 30); do
            curl -sf http://localhost:8080/actuator/health && break
            sleep 2
          done

      - name: Install k6
        run: |
          sudo gpg -k
          sudo gpg --no-default-keyring --keyring /usr/share/keyrings/k6-archive-keyring.gpg \
            --keyserver hkp://keyserver.ubuntu.com:80 --recv-keys C5AD17C747E3415A3642D57D77C6C491D6AC1D69
          echo "deb [signed-by=/usr/share/keyrings/k6-archive-keyring.gpg] https://dl.k6.io/deb stable main" \
            | sudo tee /etc/apt/sources.list.d/k6.list
          sudo apt-get update && sudo apt-get install k6 -y

      - name: Run smoke test (always on PRs)
        if: github.event_name == 'pull_request' || github.event.inputs.test_type == 'smoke'
        working-directory: ./urlshortener-backend/url-shortener
        run: k6 run perf-tests/scripts/smoke-test.js

      - name: Run load test (manual only)
        if: github.event.inputs.test_type == 'load'
        working-directory: ./urlshortener-backend/url-shortener
        run: k6 run perf-tests/scripts/load-test.js

      - name: Run stress test (manual only)
        if: github.event.inputs.test_type == 'stress'
        working-directory: ./urlshortener-backend/url-shortener
        run: k6 run perf-tests/scripts/stress-test.js
```

### Pipeline Rules

| Trigger | Test Run | Gate? |
|---|---|---|
| Every PR to `main` | Smoke test | ✅ Blocks merge on failure |
| Manual dispatch | Load / Stress / Spike | ⚠️ Reports only, doesn't block |
| Pre-release tag | Full load test | ✅ Blocks release on failure |
| Weekly schedule | Soak test (2h) | ⚠️ Alert on failure |

---

## 11. Monitoring During Tests

### Actuator Endpoints to Watch

```bash
# JVM heap usage (watch for growth during soak tests)
curl http://localhost:8080/actuator/metrics/jvm.memory.used

# HikariCP active connections (should stay under max-pool-size)
curl http://localhost:8080/actuator/metrics/hikaricp.connections.active

# HikariCP pending connection requests (> 0 = pool exhaustion)
curl http://localhost:8080/actuator/metrics/hikaricp.connections.pending

# Thread count (should be stable, not growing)
curl http://localhost:8080/actuator/metrics/jvm.threads.live

# HTTP server request count and duration
curl http://localhost:8080/actuator/metrics/http.server.requests
```

### Key Indicators During Load Tests

| Metric | Healthy | Warning | Critical |
|---|---|---|---|
| HikariCP active connections | < 10 | 10–14 | = 15 (pool exhaustion) |
| HikariCP pending | 0 | 1–5 | > 5 |
| JVM heap used | < 300 MB | 300–450 MB | > 450 MB (near max) |
| Thread count | 30–50 | 50–100 | > 200 |
| P95 latency | < 50ms | 50–200ms | > 500ms |
| Error rate | < 0.1% | 0.1–1% | > 5% |

---

## 12. Troubleshooting Playbook

### High Redirect Latency (P95 > 50ms)

| Possible Cause | How to Diagnose | Fix |
|---|---|---|
| Redis cache miss | Check `cache_hits` vs `cache_misses` ratio | Increase `app.cache.link-ttl-seconds` |
| Redis connection failure | Check app logs for "Redis GET failed" | Verify Redis is healthy, check connection pool |
| PostgreSQL slow query | Check for Hibernate slow query logs (> 250ms) | Add missing indexes, optimize query |
| GC pause | Check `/actuator/metrics/jvm.gc.pause` | Tune ZGC with `-XX:ZCollectionInterval` |

### High Error Rate (> 1%)

| Error Code | Cause | Fix |
|---|---|---|
| 429 | Rate limiter working correctly | Exclude 429 from error rate calculation, or adjust limits |
| 500 | Unhandled exception | Check application logs for stack trace |
| 502/503 | App overwhelmed or crashed | Check HikariCP pool, thread pool, memory |
| Connection refused | App not running or port exhaustion | Check if app is healthy, check OS `ulimit` |

### Memory Growth During Soak Test

| Possible Cause | Diagnosis | Fix |
|---|---|---|
| Connection leak | HikariCP `leak-detection-threshold` logs a warning | Fix unclosed connections (check stack trace in log) |
| Thread leak | Thread count grows monotonically | Check async task pool — ensure tasks complete |
| Object retention | Heap dump analysis | Profile with VisualVM or async-profiler |
| MongoDB cursor leak | MongoDB connection count grows | Ensure all cursors are closed |

### HikariCP Pool Exhaustion

```
Symptoms: 
  - hikaricp.connections.pending > 0
  - http_req_blocked metric spikes
  - Requests timeout with "Connection is not available"

Fix:
  1. Increase maximum-pool-size (but don't exceed PostgreSQL max_connections)
  2. Reduce long-running queries (check slow query log)
  3. Ensure @Transactional scopes are as narrow as possible
  4. Check for N+1 queries in ORM
```

---

## 13. Test Schedule

| Frequency | Test | Duration | Who Runs |
|---|---|---|---|
| Every PR | Smoke test | 30s | CI (automated) |
| Pre-release | Load test | 10min | CI (automated) |
| Weekly | Stress test | 15min | Developer (manual) |
| Monthly | Soak test | 2–4hrs | Developer (manual) |
| Quarterly | Full suite + breakpoint | 1 day | Team |
| After major changes | Load + stress | 30min | Developer |

### Run Commands Quick Reference

```bash
# Navigate to project
cd urlshortener-backend/url-shortener

# Smoke (quick sanity)
k6 run perf-tests/scripts/smoke-test.js

# Load (normal traffic)
k6 run perf-tests/scripts/load-test.js

# Stress (find breaking point)
k6 run perf-tests/scripts/stress-test.js

# Spike (sudden burst)
k6 run perf-tests/scripts/spike-test.js

# Soak (memory leak detection — runs 2 hours)
k6 run perf-tests/scripts/soak-test.js

# Rate limit validation
k6 run perf-tests/scripts/rate-limit-test.js

# Cache performance
k6 run perf-tests/scripts/cache-test.js

# Override base URL for staging/prod
k6 run -e BASE_URL=https://staging.example.com perf-tests/scripts/load-test.js

# Output results to JSON for further analysis
k6 run --out json=results/load-test.json perf-tests/scripts/load-test.js

# Output to CSV
k6 run --out csv=results/load-test.csv perf-tests/scripts/load-test.js
```
