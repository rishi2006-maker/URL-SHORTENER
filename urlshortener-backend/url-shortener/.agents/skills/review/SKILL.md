---
name: review
description: >
  Code review checklist for the URL Shortener project.
  Load when reviewing generated code before merge, checking for production
  readiness, or validating that code meets project standards. Covers security,
  performance, correctness, style, and architecture compliance checks.
---

# Review — Code Review Checklist

> **Load when reviewing code before merge or checking production readiness.**

---

## 1. Pre-Merge Review Process

Every code change must pass these checks before being accepted:

```
Step 1: Read the diff — understand what changed and why.
Step 2: Run the checklist below — every section.
Step 3: Test manually — verify the feature works end-to-end.
Step 4: Check for regressions — does anything else break?
Step 5: Approve or request changes — with specific feedback.
```

---

## 2. Security Checklist

### XSS Prevention

- [ ] No `innerHTML`, `dangerouslySetInnerHTML`, `eval()`, or `new Function()`.
- [ ] All user input rendered via React's default escaping: `{userInput}`.
- [ ] No template literals inserted into DOM without sanitization.

### Secret Exposure

- [ ] No API keys, tokens, or passwords hardcoded in source files.
- [ ] All secrets accessed via `process.env.*` or Spring `@Value`.
- [ ] No secrets logged to console or included in error responses.
- [ ] `.env` files are in `.gitignore`.

### Input Validation

- [ ] URL validation uses `new URL()` (frontend) or `java.net.URL` (backend).
- [ ] Custom alias validated against `ALIAS_REGEX` and `ALIAS_MAX_LENGTH`.
- [ ] Backend validates all input — frontend validation is UX only.
- [ ] SQL queries use parameterized statements — never string concatenation.
- [ ] MongoDB queries use driver methods — never string-built queries.

### Redirect Safety

- [ ] Only `http://` and `https://` URLs accepted as destinations.
- [ ] No `javascript:` or `data:` URLs allowed.
- [ ] Redirect uses 302 — never 301.

### Enumeration Prevention

- [ ] Short codes are not trivially sequential or guessable.
- [ ] Rate limiting applied to link creation endpoints.
- [ ] No endpoint exposes whether a short code exists without authentication.

---

## 3. Performance Checklist

### Frontend

- [ ] No unnecessary re-renders (check `useEffect` dependencies).
- [ ] Heavy components lazy-loaded with `React.lazy()`.
- [ ] Images use `loading="lazy"` and appropriate formats (WebP/AVIF).
- [ ] No blocking scripts in `<head>`.
- [ ] Bundle size impact checked — no heavy dependencies for trivial tasks.
- [ ] `debounce` applied to search inputs and rapid-fire events.
- [ ] Lists with > 20 items use virtualization or pagination.

### Backend

- [ ] Redirect endpoint targets < 100ms P99 latency.
- [ ] Redis is the first lookup on redirect — PostgreSQL is fallback only.
- [ ] Analytics recording is async (`@Async`) — never on redirect thread.
- [ ] Database queries use indexed columns — no full table scans.
- [ ] Connection pooling configured for PostgreSQL, MongoDB, and Redis.
- [ ] No N+1 query patterns (querying in loops).

### Caching

- [ ] Redis cache populated on miss — not eagerly for all links.
- [ ] Cache invalidated on link update/deactivation/deletion.
- [ ] TTL set on all cache keys (default: 1 hour for links).
- [ ] Redis failure handled gracefully — falls through to PostgreSQL.

---

## 4. Correctness Checklist

### Business Logic

- [ ] Base62 encoding uses the same alphabet as `lib/constants.js` / `Base62Encoder.java`.
- [ ] Base62 start ID is `100,000,000` — not modified.
- [ ] Expired links return 410 Gone — not 404.
- [ ] Inactive links return 410 Gone — not 404.
- [ ] Click count incremented on every successful redirect.
- [ ] Custom alias uniqueness enforced (UNIQUE constraint + application check).
- [ ] Expiry comparison uses timezone-aware timestamps.

### Data Integrity

- [ ] Link creation is atomic — no partial state on failure.
- [ ] Click analytics failure does not affect redirect success.
- [ ] Rate limit check happens before any database write.
- [ ] PostgreSQL sequence and Redis counter stay in sync.

### Edge Cases

- [ ] Empty URL input handled (show validation error).
- [ ] URL without protocol handled (auto-prepend `https://`? or reject?).
- [ ] Extremely long URLs handled (PostgreSQL TEXT has no limit, but validate sanity).
- [ ] Unicode in URLs handled correctly.
- [ ] Concurrent alias creation handled (DB constraint prevents duplicates).
- [ ] localStorage full or unavailable handled (prototype — `try/catch`).

---

## 5. Style & Convention Checklist

### Naming

- [ ] Components use PascalCase filenames.
- [ ] Functions use camelCase.
- [ ] Constants use UPPER_SNAKE_CASE.
- [ ] Event handlers prefixed with `handle`.
- [ ] Boolean variables prefixed with `is` or `has`.
- [ ] Java classes follow `Controller`/`Service`/`Repository` suffix convention.

### Structure

- [ ] One component per file.
- [ ] Components under 200 lines.
- [ ] Imports ordered: React → third-party → local components → local utils.
- [ ] No barrel files (`index.js` re-exporting).
- [ ] Constants in `lib/constants.js` — no magic numbers.

### Comments

- [ ] File header comment present (section divider + purpose).
- [ ] Public functions have JSDoc / Javadoc.
- [ ] Non-obvious logic has inline comments explaining **why**.
- [ ] No commented-out code committed.
- [ ] No `TODO` without a linked issue or description.

### Code Quality

- [ ] `const` preferred over `let`. No `var`.
- [ ] `===` used — never `==`.
- [ ] No `console.log` in committed code.
- [ ] Error boundaries present for critical UI sections.
- [ ] All async code has try/catch with user-facing error handling.

---

## 6. Architecture Compliance Checklist

### Layer Boundaries

- [ ] Controllers don't contain business logic — delegate to Services.
- [ ] Services don't return JPA entities to Controllers — use DTOs.
- [ ] Repositories don't contain business logic — only data access.
- [ ] Frontend doesn't call databases directly — only API endpoints (or localStorage in prototype).

### Design Decisions

- [ ] Redirect type is 302 — never 301.
- [ ] Analytics are fire-and-forget — never blocking the redirect.
- [ ] Redis failure falls through to PostgreSQL — never returns 500.
- [ ] Cache-aside pattern used — application manages the cache.
- [ ] MongoDB TTL index handles click event cleanup — no cron job.

### Prototype Awareness

- [ ] Code that will change in production is clearly marked.
- [ ] localStorage usage is isolated in `lib/storage.js` — easy to swap.
- [ ] Fake analytics data is in `lib/analytics.js` — easy to remove.
- [ ] No production-only features implemented in prototype (auth, rate limiting).

---

## 7. Accessibility Checklist

- [ ] All interactive elements keyboard accessible.
- [ ] Icon-only buttons have `aria-label`.
- [ ] Form inputs have `<label>` elements.
- [ ] Color contrast meets WCAG AA (4.5:1).
- [ ] Focus states visible (not removed with `outline: none`).
- [ ] Loading states announced via `aria-live`.
- [ ] Error messages linked via `aria-describedby`.
- [ ] No `<div onClick>` — use `<button>`.

---

## 8. Testing Checklist

### Frontend

- [ ] Component renders without errors.
- [ ] Form validation works (empty, invalid, valid states).
- [ ] Loading → success → error states all reachable.
- [ ] Dark mode toggle works and persists.
- [ ] Copy-to-clipboard works.
- [ ] QR code renders correctly.
- [ ] Navigation between pages works.
- [ ] Responsive layout verified at mobile, tablet, desktop widths.

### Backend

- [ ] All endpoints return correct HTTP status codes.
- [ ] Request validation returns 400 with clear error messages.
- [ ] Redirect returns 302 with correct `Location` header.
- [ ] Cache hit and cache miss paths both work.
- [ ] Rate limit returns 429 with `Retry-After` header.
- [ ] Concurrent requests don't create duplicate aliases.
- [ ] Analytics recorded asynchronously — redirect not delayed.

---

## 9. Common Mistakes to Catch

| Mistake                                | Why It's Bad                                  |
| -------------------------------------- | --------------------------------------------- |
| Using 301 instead of 302              | Kills analytics — browser caches redirect     |
| Blocking redirect with analytics write | Increases latency from <5ms to 50ms+          |
| Returning 500 when Redis is down      | Should fall through to PostgreSQL silently     |
| Exposing JPA entity in API response   | Leaks internal structure, breaks encapsulation |
| Hardcoding `100000000`                | Must use `BASE_COUNTER_START` constant         |
| Using `innerHTML` for user content    | XSS vulnerability                              |
| Missing `try/catch` on localStorage   | Crashes in private browsing / storage full     |
| No loading state on async operations  | Blank screen or frozen UI                      |
| Sequential short codes in production  | Enumeration attack vector                      |
| Storing raw IP addresses              | Privacy violation                              |

---

## 10. Review Response Template

When providing review feedback, use this format:

```
## Review Summary
- Status: ✅ APPROVED / ⚠️ CHANGES REQUESTED / ❌ REJECTED
- Files reviewed: [list]
- Scope: [what the change does]

## Issues Found

### 🔴 Critical (must fix before merge)
1. [Issue description + file + line]

### 🟡 Important (should fix)
1. [Issue description + suggestion]

### 🟢 Suggestion (nice to have)
1. [Improvement idea]

## What Looks Good
- [Positive feedback on well-done aspects]
```
