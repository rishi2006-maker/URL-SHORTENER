---
name: remember
description: >
  Session context restoration for the URL Shortener project.
  Load this ALWAYS at the start of every AI coding session.
  Restores full project identity, architecture decisions, current build state,
  file map, and constraints so the AI never asks "what project is this?" again.
---

# Remember — Session Context Restoration

> **Load this skill at the start of every session. No exceptions.**

---

## Project Identity

| Field              | Value                                              |
| ------------------ | -------------------------------------------------- |
| Project Name       | URL Shortener (Snip)                               |
| Purpose            | Portfolio project — SDE interview preparation       |
| Phase              | Prototype (frontend-only, localStorage, no backend) |
| Repository Root    | `d:\URLSHORTNER`                                   |
| Frontend Root      | `d:\URLSHORTNER\url-shortener-ui`                  |
| Backend Root       | `d:\URLSHORTNER\urlshortener-backend` (empty — future) |
| Framework (UI)     | Next.js 16 (App Router)                            |
| Framework (API)    | Spring Boot 3.x + Java 21 (planned)                |
| Styling            | Tailwind CSS v4 + globals.css                      |
| Animation          | Framer Motion                                      |
| Icons              | Lucide React                                       |
| Charts             | Recharts                                           |
| QR Codes           | qrcode.react                                       |

---

## Tech Stack — Full Production Target

| Layer        | Technology              | Purpose                                        |
| ------------ | ----------------------- | ---------------------------------------------- |
| Frontend     | Next.js 16              | Dashboard, link creation, QR display, stats    |
| Backend API  | Spring Boot 3.x         | REST API, redirect logic, rate limiting         |
| Language     | Java 21                 | Backend language                                |
| Primary DB   | PostgreSQL (Supabase)   | Links master data, aggregated analytics         |
| Cache        | Redis (Upstash)         | Link cache, rate limit state, click counters    |
| Analytics DB | MongoDB Atlas           | Raw click events, flexible schema, TTL cleanup  |
| Hosting (FE) | Vercel                  | Next.js deployment                              |
| Hosting (BE) | Render                  | Spring Boot deployment                          |

---

## Architecture Decisions — Never Revisit These

1. **Base62 encoding** of auto-increment PostgreSQL ID — no hash collisions, deterministic, no DB round-trip to check existence.
2. **Base62 start ID**: `100_000_000` — first code is `5WBTo`, not `b`. **Never change this.**
3. **Redirect type**: `302 ALWAYS` — never 301. 301 is browser-cached, kills analytics.
4. **Analytics recording**: Async fire-and-forget — never on the redirect thread.
5. **Redis failure mode**: Fall through to PostgreSQL — **never return 500**.
6. **Cache pattern**: Cache-aside — application manages the cache, not the database.
7. **Redis key format**: `link:{shortCode}` → JSON `{ longUrl, isActive, expiresAt, linkId }`.
8. **Redis TTL**: 1 hour for cached links.
9. **MongoDB click events**: TTL index auto-deletes after 90 days.
10. **Rate limiting**: Token bucket — 10 links/min authenticated, 3 links/min anonymous.

---

## Current File Map (Frontend)

```
url-shortener-ui/
├── app/
│   ├── layout.js              # Root layout — Navbar + Footer + ToastProvider
│   ├── page.js                # Home page — link creation form + result card
│   ├── globals.css            # Global styles + Tailwind directives
│   ├── [code]/                # Dynamic redirect route — /{shortCode}
│   ├── dashboard/             # Dashboard — list, search, manage links
│   ├── stats/                 # Per-link analytics page
│   └── bio/                   # Link-in-bio page (future)
├── components/
│   ├── layout/
│   │   ├── Navbar.js          # Top navigation bar
│   │   └── Footer.js          # Footer with credits
│   └── ui/
│       ├── DarkModeToggle.js  # Dark mode toggle component
│       └── ToastProvider.js   # Toast notification system
├── lib/
│   ├── constants.js           # All magic numbers and config values
│   ├── base62.js              # Base62 encoding function
│   ├── storage.js             # localStorage CRUD — links, clicks, counter
│   ├── analytics.js           # Deterministic fake analytics data generators
│   ├── utils.js               # Shared utilities (debounce)
│   └── hooks/
│       ├── useCopyToClipboard.js  # Copy-to-clipboard hook
│       ├── useDarkMode.js         # Dark mode persistence hook
│       └── useToast.js            # Toast notification hook
├── package.json
├── next.config.mjs
├── postcss.config.mjs
├── eslint.config.mjs
├── jsconfig.json
└── AGENTS.md                  # Frontend implementation rules
```

---

## Constants — Source of Truth

These live in `lib/constants.js`. Never hardcode these values elsewhere.

| Constant                  | Value            | Purpose                               |
| ------------------------- | ---------------- | ------------------------------------- |
| `STORAGE_KEYS.LINKS`     | `snip_links`     | localStorage key for link array       |
| `STORAGE_KEYS.COUNTER`   | `snip_counter`   | localStorage key for auto-increment   |
| `STORAGE_KEYS.CLICKS_PREFIX` | `snip_clicks_` | localStorage prefix for click counts |
| `BASE62_CHARS`            | `a-zA-Z0-9`     | 62-character encoding alphabet        |
| `BASE_COUNTER_START`      | `100_000_000`   | Starting ID — never change            |
| `EXPIRY_OPTIONS`          | 1, 7, 30, null  | Dropdown values for link expiry       |
| `ALIAS_REGEX`             | `^[a-zA-Z0-9-]+$` | Valid custom alias pattern          |
| `ALIAS_MAX_LENGTH`        | `20`             | Maximum alias length                  |
| `ARTIFICIAL_DELAY_MS`     | `300`            | Simulated network delay (prototype)   |
| `REDIRECT_COUNTDOWN_SECONDS` | `2`          | Countdown before redirect fires       |

---

## Link Object Shape (localStorage)

```js
{
  id: 100000000,            // Auto-increment integer
  shortCode: "5WBTo",       // Base62-encoded ID or custom alias
  longUrl: "https://...",   // Original destination URL
  title: "My Link",         // User-provided or auto-extracted
  isActive: true,           // Can be deactivated from dashboard
  expiresAt: "2026-07-21",  // ISO date string or null
  createdAt: "2026-06-21",  // ISO date string
  isCustomAlias: false      // true if user chose custom short code
}
```

---

## Prototype vs Production Boundary

| Feature               | Prototype (Current)     | Production (Future)              |
| --------------------- | ----------------------- | -------------------------------- |
| Storage               | localStorage            | PostgreSQL + Redis + MongoDB     |
| Short code generation | Client-side Base62      | Server-side Base62 of DB ID      |
| Redirect              | Client-side JS redirect | Spring Boot 302 redirect         |
| Analytics             | Fake deterministic data | Real click events in MongoDB     |
| Auth                  | None                    | Spring Security + JWT            |
| Rate limiting         | None                    | Redis token bucket               |
| QR code               | Client-side rendering   | Client-side (stays)              |

---

## What NOT To Do

- **Never change `BASE_COUNTER_START`** — breaks all existing short codes.
- **Never use 301 redirect** — kills analytics forever.
- **Never block the redirect path** with analytics writes.
- **Never store secrets in client-side code** — even in prototype.
- **Never use `innerHTML`** or `dangerouslySetInnerHTML`.
- **Never add dependencies** without checking bundle impact.
- **Never use sequential/predictable short codes** in production.

---

## Session Checklist

Before writing any code, confirm you know:

- [ ] Which phase you're in (prototype vs production)
- [ ] Which file(s) you're modifying
- [ ] Whether the change touches constants (use `lib/constants.js`)
- [ ] Whether the change touches storage (use `lib/storage.js`)
- [ ] Whether the change needs a new component (follow component structure)
- [ ] Whether the change is frontend-only or needs backend planning
