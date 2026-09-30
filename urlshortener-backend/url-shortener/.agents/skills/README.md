# URL Shortener — AI Skill Directory

This directory contains all SKILL.md files for the URL Shortener project.
Load the appropriate skill file(s) at the start of each AI coding session.

---

## Skill Files and When to Load Them

| File | Load When |
|---|---|
| `architecture/SKILL.md` | Making a design decision. Explaining the system. System design interview prep. |
| `ui/SKILL.md` | Building any Next.js component, form, dashboard, QR display, or error page. |
| `api/SKILL.md` | Building any Spring Boot endpoint, service, repository, or DTO. |
| `database/SKILL.md` | Writing SQL migrations, MongoDB queries, Redis key operations, or index definitions. |
| `review/SKILL.md` | Reviewing generated code before merge. Checking for production readiness. |
| `remember/SKILL.md` | Starting any session — restores full project context. **Load this ALWAYS.** |
| `imprint/SKILL.md` | Generating any code — enforces naming, structure, comments, and constants. |
| `recover/SKILL.md` | Something is broken. System is behaving unexpectedly. Debugging needed. |

---

## Recommended Session Starters

### "Build a feature"
Load: `remember` + `imprint` + (`ui` or `api` or `database`)

### "Review code"
Load: `remember` + `review`

### "Something is broken"
Load: `remember` + `recover`

### "Explain the system design"
Load: `architecture`

### "All of the above"
Load: `remember` + `imprint` + all relevant domain skills

---

## Project Identity

- **Stack:** Next.js 16 · Spring Boot 3.x · Java 21 · PostgreSQL (Supabase) · Redis (Upstash) · MongoDB Atlas
- **Prototype phase:** Frontend-only, localStorage, no backend
- **Base62 start ID:** 100,000,000 (never change)
- **Redirect type:** 302 always (never 301)
- **Analytics:** Async fire-and-forget (never on redirect thread)
- **Redis failure:** Fall through to PostgreSQL — never return 500
