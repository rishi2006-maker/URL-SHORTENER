---
name: imprint
description: >
  Code generation standards for the URL Shortener project.
  Load when generating any code — enforces naming conventions, file structure,
  comment style, constant usage, and architectural patterns.
  Prevents sloppy, inconsistent, or non-production code from being generated.
---

# Imprint — Code Generation Standards

> **Load this skill whenever generating or modifying any code file.**

---

## 1. Naming Conventions

### Frontend (Next.js / JavaScript)

| Element          | Convention         | Example                        |
| ---------------- | ------------------ | ------------------------------ |
| Component files  | PascalCase         | `LinkCard.js`, `QRDisplay.js`  |
| Page files       | `page.js`          | `app/dashboard/page.js`        |
| Layout files     | `layout.js`        | `app/layout.js`                |
| Utility files    | camelCase          | `storage.js`, `analytics.js`   |
| Hook files       | `use` + PascalCase | `useCopyToClipboard.js`        |
| Constants files  | camelCase          | `constants.js`                 |
| CSS files        | camelCase          | `globals.css`                  |
| Components       | PascalCase         | `<LinkCard />`, `<Navbar />`   |
| Functions        | camelCase          | `getLinks()`, `saveLink()`     |
| Constants        | UPPER_SNAKE_CASE   | `BASE_COUNTER_START`           |
| Hooks            | `use` + PascalCase | `useDarkMode()`, `useToast()`  |
| Event handlers   | `handle` + Action  | `handleSubmit`, `handleCopy`   |
| Boolean vars     | `is`/`has` prefix  | `isActive`, `hasExpiry`        |
| CSS classes      | kebab-case         | `link-card`, `nav-container`   |

### Backend (Spring Boot / Java) — Future

| Element          | Convention         | Example                        |
| ---------------- | ------------------ | ------------------------------ |
| Classes          | PascalCase         | `LinkService`, `RedirectController` |
| Interfaces       | PascalCase         | `LinkRepository`               |
| Methods          | camelCase          | `createShortLink()`            |
| Constants        | UPPER_SNAKE_CASE   | `BASE_COUNTER_START`           |
| Packages         | lowercase          | `com.snip.service`             |
| DTOs             | PascalCase + `Dto` | `LinkCreateDto`                |
| Entities         | PascalCase         | `Link`, `ClickEvent`           |
| Repositories     | PascalCase + `Repository` | `LinkRepository`        |
| Services         | PascalCase + `Service`    | `LinkService`            |
| Controllers      | PascalCase + `Controller` | `LinkController`         |
| Config classes   | PascalCase + `Config`     | `RedisConfig`            |
| Test classes     | PascalCase + `Test`       | `LinkServiceTest`        |

---

## 2. File Structure Rules

### Frontend

```
components/
├── layout/          # Shell components: Navbar, Footer, Sidebar
├── ui/              # Generic reusable: buttons, toggles, modals, toasts
├── features/        # Domain-specific: LinkCard, QRDisplay, StatsChart
└── forms/           # Form components: LinkCreateForm, AliasInput
```

**Rules:**
- One component per file.
- Components under 200 lines. Split if larger.
- Co-locate component-specific CSS as CSS Modules (`.module.css`) if needed.
- Shared hooks go in `lib/hooks/`.
- Shared utilities go in `lib/`.
- All constants go in `lib/constants.js` — never inline magic numbers.

### Backend (Future)

```
src/main/java/com/snip/
├── controller/      # REST controllers — thin, delegates to service
├── service/         # Business logic — all rules live here
├── repository/      # Data access — JPA repositories
├── model/           # JPA entities
├── dto/             # Request/response DTOs — never expose entities
├── config/          # Spring configuration classes
├── exception/       # Custom exceptions and global handler
└── util/            # Utility classes (Base62Encoder, etc.)
```

---

## 3. Comment Standards

### File Headers

Every file must start with a section comment explaining its purpose:

```js
// ---------------------------------------------------------------------------
//  ComponentName — one-line description of what this file does
// ---------------------------------------------------------------------------
```

### Function Documentation

Public/exported functions require JSDoc:

```js
/**
 * Generate a new short code from the next counter value.
 * Uses Base62 encoding of auto-increment ID — zero collisions.
 *
 * @returns {{ id: number, shortCode: string }}
 */
export function generateShortCode() { ... }
```

### Inline Comments

- Comment the **why**, not the **what**.
- Every non-obvious decision needs a comment.
- No commented-out code in committed files.

```js
// 302 redirect — never 301. 301 is browser-cached and kills analytics.
return NextResponse.redirect(destination, 302);
```

### Section Dividers

Group related code with section dividers:

```js
// ---------------------------------------------------------------------------
//  Click counts
// ---------------------------------------------------------------------------
```

---

## 4. Constant Usage Rules

### Never Hardcode These

| Value             | Use This Instead               |
| ----------------- | ------------------------------ |
| `100000000`       | `BASE_COUNTER_START`           |
| `'snip_links'`   | `STORAGE_KEYS.LINKS`          |
| `'snip_counter'` | `STORAGE_KEYS.COUNTER`        |
| `20`              | `ALIAS_MAX_LENGTH`             |
| `300`             | `ARTIFICIAL_DELAY_MS`          |
| `2`               | `REDIRECT_COUNTDOWN_SECONDS`   |
| `62` (alphabet)   | `BASE62_CHARS.length`          |
| Expiry values     | `EXPIRY_OPTIONS`               |
| Alias pattern     | `ALIAS_REGEX`                  |

### Adding New Constants

1. Add to `lib/constants.js` with a descriptive name.
2. Export individually — no default export.
3. Add a comment explaining the value.
4. Import where needed — never copy the value.

```js
// Maximum links a single user can create in prototype mode
export const MAX_LINKS_PROTOTYPE = 100;
```

---

## 5. Component Patterns

### Standard Component Template

```jsx
'use client';

import { useState } from 'react';

// ---------------------------------------------------------------------------
//  ComponentName — one-line description
// ---------------------------------------------------------------------------

export default function ComponentName({ prop1, prop2 }) {
  // ---- state ----
  const [value, setValue] = useState(null);

  // ---- handlers ----
  function handleAction() {
    // ...
  }

  // ---- render ----
  return (
    <div>
      {/* Component markup */}
    </div>
  );
}
```

### Rules

- Always declare `'use client'` for interactive components.
- Group state declarations together.
- Group handler functions together.
- Return statement is the last thing in the function.
- Destructure props in the function signature.
- Use `function` declarations for handlers, not arrow functions in JSX.

---

## 6. Error Handling Patterns

### Frontend

Every async operation must handle:
1. **Loading state** — show spinner or skeleton.
2. **Success state** — show result.
3. **Error state** — show actionable message.
4. **Empty state** — show helpful guidance.

```jsx
if (loading) return <Spinner />;
if (error) return <ErrorMessage message={error} />;
if (!data.length) return <EmptyState />;
return <DataList data={data} />;
```

### Backend (Future)

- Never return raw exceptions to the client.
- Use a global `@ControllerAdvice` exception handler.
- Return structured error DTOs with HTTP status codes.
- Log full stack traces server-side, return user-friendly messages client-side.

---

## 7. Import Order

Maintain this import order in every file:

```js
// 1. React / Next.js
import { useState, useEffect } from 'react';
import { useRouter } from 'next/navigation';

// 2. Third-party libraries
import { motion } from 'framer-motion';
import { QRCodeSVG } from 'qrcode.react';

// 3. Local components
import Navbar from '@/components/layout/Navbar';

// 4. Local utilities, hooks, constants
import { getLinks, saveLink } from '@/lib/storage';
import { BASE_COUNTER_START } from '@/lib/constants';
import { useDarkMode } from '@/lib/hooks/useDarkMode';
```

---

## 8. Git Commit Messages

Format: `type(scope): description`

| Type     | When                        |
| -------- | --------------------------- |
| feat     | New feature                 |
| fix      | Bug fix                     |
| refactor | Code restructure, no behavior change |
| style    | CSS, formatting             |
| docs     | Documentation               |
| test     | Tests                       |
| chore    | Build, config, dependencies |

Examples:
```
feat(dashboard): add link search and filter
fix(redirect): use 302 instead of 301
refactor(storage): extract click count helpers
```

---

## 9. Prohibited Patterns

- ❌ `var` — use `const` or `let`
- ❌ `==` — use `===`
- ❌ `innerHTML` — use React rendering
- ❌ `eval()` or `new Function()`
- ❌ `console.log` in committed code (use toast/error UI)
- ❌ Inline styles for static styling — use CSS/Tailwind
- ❌ Anonymous default exports
- ❌ Barrel files (`index.js` re-exporting everything)
- ❌ Prop drilling through more than 3 levels — use Context
- ❌ `any` type if using TypeScript in future
- ❌ Unhandled promise rejections
- ❌ Magic numbers without constants
