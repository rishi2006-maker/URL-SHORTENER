---
name: ui
description: >
  Frontend development guide for the URL Shortener project.
  Load when building any Next.js component, form, dashboard, QR display,
  redirect page, error page, or stats view. Covers component architecture,
  page structure, styling patterns, animation guidelines, and accessibility.
---

# UI — Frontend Development Guide

> **Load when building any Next.js page, component, form, or UI feature.**

---

## 1. Project Frontend Stack

| Technology      | Version | Purpose                                    |
| --------------- | ------- | ------------------------------------------ |
| Next.js         | 16      | App Router, pages, layouts, routing         |
| React           | 19      | Component model                             |
| Tailwind CSS    | v4      | Utility-first styling                       |
| Framer Motion   | 12.x    | Page transitions, micro-animations          |
| Lucide React    | 1.x     | Icon library (tree-shakable SVGs)           |
| Recharts        | 3.x     | Charts and data visualization              |
| qrcode.react    | 4.x     | QR code rendering                           |

---

## 2. App Router Structure

```
app/
├── layout.js              # Root layout — wraps all pages
│                          #   Contains: <html>, <body>, Navbar, Footer, ToastProvider
│                          #   Dark mode class applied at <html> level
├── page.js                # Home page — link creation form + result display
├── globals.css            # Global styles + Tailwind directives
├── [code]/                # Dynamic route: /{shortCode}
│   └── page.js            #   Redirect page — countdown → redirect to longUrl
│                          #   Shows 410 for expired, 404 for not found
├── dashboard/
│   └── page.js            # Dashboard — list all links, search, filter, manage
├── stats/
│   └── page.js            # Per-link analytics — charts, breakdowns, heatmap
└── bio/
    └── page.js            # Link-in-bio page (future feature)
```

---

## 3. Component Architecture

### Directory Layout

```
components/
├── layout/
│   ├── Navbar.js          # Top bar: logo, nav links, dark mode toggle
│   └── Footer.js          # Bottom bar: credits, links
├── ui/
│   ├── DarkModeToggle.js  # Theme switcher with localStorage persistence
│   └── ToastProvider.js   # Toast notification system (context-based)
├── features/              # Domain-specific components (create as needed)
│   ├── LinkCard.js        # Dashboard link card with actions
│   ├── LinkCreateForm.js  # URL input + alias + expiry form
│   ├── QRDisplay.js       # QR code rendering + download
│   ├── StatsChart.js      # Recharts line/bar chart wrapper
│   └── CountdownRedirect.js  # Countdown timer before redirect
└── forms/                 # Form-specific primitives (create as needed)
    ├── URLInput.js         # URL input with validation feedback
    └── AliasInput.js       # Custom alias input with availability check
```

### Component Rules

1. **One component per file** — named exports match filename.
2. **Under 200 lines** — split if approaching this limit.
3. **`'use client'` directive** — required for any component using state, effects, or browser APIs.
4. **Props destructured** in the function signature.
5. **No prop drilling** beyond 3 levels — use React Context.

---

## 4. Page Templates

### Home Page (`app/page.js`)

Responsibilities:
- URL input form with validation
- Optional custom alias input
- Optional expiry selector
- Submit handler → generates short code → shows result card
- Result card: short URL, copy button, QR code

State:
```js
const [longUrl, setLongUrl] = useState('');
const [alias, setAlias] = useState('');
const [expiry, setExpiry] = useState(null);
const [result, setResult] = useState(null);   // { shortCode, shortUrl }
const [loading, setLoading] = useState(false);
const [error, setError] = useState('');
```

### Dashboard Page (`app/dashboard/page.js`)

Responsibilities:
- List all links from storage
- Search/filter by title, URL, or short code
- Per-link actions: copy, view stats, deactivate, reactivate, delete
- Empty state when no links exist
- Total click count summary

### Stats Page (`app/stats/page.js`)

Responsibilities:
- Read `code` from query params
- Display link metadata (title, URL, created date, status)
- 30-day click chart (Recharts AreaChart)
- Device breakdown (pie/bar)
- Country breakdown (table)
- Referrer breakdown (table)
- Hourly heatmap

### Redirect Page (`app/[code]/page.js`)

Responsibilities:
- Look up short code in storage
- If not found → 404 error state
- If expired → 410 "Link Expired" state
- If inactive → 410 "Link Deactivated" state
- If valid → countdown timer → 302-style redirect via `window.location.href`
- Increment click count on redirect

---

## 5. Styling Patterns

### Tailwind Usage

- Use Tailwind utilities for all styling.
- Use `globals.css` only for CSS variables, base resets, and custom animations.
- Never use inline `style={{}}` for static styles.
- Use responsive prefixes: `sm:`, `md:`, `lg:`.

### Dark Mode

- Applied via `class="dark"` on `<html>` element.
- Use Tailwind dark variants: `dark:bg-gray-900 dark:text-white`.
- Persist preference in localStorage via `useDarkMode` hook.
- Respect `prefers-color-scheme` as initial value.

### Color Palette (Project Specific)

```
Primary:    Indigo (#6366f1) — buttons, links, accents
Secondary:  Blue (#3b82f6) — charts, secondary actions
Accent:     Violet (#8b5cf6) — highlights, badges
Success:    Emerald (#10b981) — active states, confirmations
Warning:    Amber (#f59e0b) — expiry warnings
Danger:     Red (#ef4444) — delete, deactivate, errors
Neutral:    Slate (#64748b) — text, borders, backgrounds
```

---

## 6. Animation Guidelines (Framer Motion)

### Page Transitions

```jsx
<motion.div
  initial={{ opacity: 0, y: 20 }}
  animate={{ opacity: 1, y: 0 }}
  transition={{ duration: 0.4 }}
>
  {/* Page content */}
</motion.div>
```

### Component Enter/Exit

```jsx
<AnimatePresence>
  {showResult && (
    <motion.div
      initial={{ opacity: 0, scale: 0.95 }}
      animate={{ opacity: 1, scale: 1 }}
      exit={{ opacity: 0, scale: 0.95 }}
    >
      <ResultCard />
    </motion.div>
  )}
</AnimatePresence>
```

### Rules

- Keep durations between 0.2s–0.5s.
- Use `ease` or `easeOut` for most transitions.
- Stagger lists with `transition={{ delay: index * 0.05 }}`.
- Never animate layout-shifting properties (`width`, `height`) without `layout` prop.
- Use `AnimatePresence` for mount/unmount animations.

---

## 7. Form Validation Rules

### URL Validation

```js
function isValidUrl(string) {
  try {
    const url = new URL(string);
    return url.protocol === 'http:' || url.protocol === 'https:';
  } catch {
    return false;
  }
}
```

### Alias Validation

```js
import { ALIAS_REGEX, ALIAS_MAX_LENGTH } from '@/lib/constants';

function isValidAlias(alias) {
  if (!alias) return true;  // alias is optional
  if (alias.length > ALIAS_MAX_LENGTH) return false;
  return ALIAS_REGEX.test(alias);
}
```

### Validation UX

- Validate on blur, not on every keystroke.
- Show error below the input field.
- Use red border + error text for invalid state.
- Use green border/checkmark for valid state.
- Disable submit button while form is invalid or loading.

---

## 8. Accessibility Checklist

Every UI change must satisfy:

- [ ] All interactive elements are keyboard accessible (Tab, Enter, Escape).
- [ ] Buttons have descriptive `aria-label` when icon-only.
- [ ] Form inputs have associated `<label>` elements.
- [ ] Color contrast meets WCAG AA (4.5:1 for text, 3:1 for large text).
- [ ] Focus states are visible (never `outline: none` without replacement).
- [ ] Loading states announced to screen readers (`aria-live="polite"`).
- [ ] Error messages linked to inputs via `aria-describedby`.
- [ ] No `<div onClick>` — use `<button>` for clickable elements.

---

## 9. QR Code Implementation

```jsx
import { QRCodeSVG } from 'qrcode.react';

<QRCodeSVG
  value={shortUrl}
  size={200}
  bgColor="transparent"
  fgColor="currentColor"
  level="M"                    // Error correction: L, M, Q, H
  includeMargin={false}
/>
```

### Download QR as PNG

```js
function downloadQR() {
  const svg = document.querySelector('#qr-code svg');
  const svgData = new XMLSerializer().serializeToString(svg);
  const canvas = document.createElement('canvas');
  const ctx = canvas.getContext('2d');
  const img = new Image();
  img.onload = () => {
    canvas.width = img.width;
    canvas.height = img.height;
    ctx.drawImage(img, 0, 0);
    const link = document.createElement('a');
    link.download = `qr-${shortCode}.png`;
    link.href = canvas.toDataURL('image/png');
    link.click();
  };
  img.src = 'data:image/svg+xml;base64,' + btoa(svgData);
}
```

---

## 10. Error Pages

### 404 — Link Not Found

- Friendly message: "This link doesn't exist."
- Suggestion: "Check the URL or create a new link."
- Link back to home page.

### 410 — Link Expired / Deactivated

- Clear message: "This link has expired." or "This link has been deactivated."
- Show expiry date if applicable.
- Do **not** reveal the destination URL.
- Link back to home page.

### Generic Error

- "Something went wrong."
- Retry button.
- Link back to home page.

---

## 11. Data Fetching Pattern (Prototype)

In prototype phase, all data comes from localStorage. Use this pattern:

```jsx
'use client';

import { useState, useEffect } from 'react';
import { getLinks } from '@/lib/storage';

export default function DashboardPage() {
  const [links, setLinks] = useState([]);
  const [loading, setLoading] = useState(true);

  useEffect(() => {
    // Simulate async data fetch (will become real API call in production)
    const timer = setTimeout(() => {
      setLinks(getLinks());
      setLoading(false);
    }, ARTIFICIAL_DELAY_MS);
    return () => clearTimeout(timer);
  }, []);

  if (loading) return <LoadingSkeleton />;
  if (!links.length) return <EmptyState />;
  return <LinkList links={links} />;
}
```

### Production Migration

When backend is ready, replace `getLinks()` with:

```js
const res = await fetch('/api/links', { headers: { Authorization: `Bearer ${token}` } });
const links = await res.json();
```

The component structure stays identical — only the data source changes.

---

## 12. Toast Notification Usage

```js
import { useToast } from '@/lib/hooks/useToast';

const { showToast } = useToast();

// Success
showToast('Link created successfully!', 'success');

// Error
showToast('Failed to create link', 'error');

// Info
showToast('Link copied to clipboard', 'info');
```
