# GymFlow — Frontend Design System (Super Admin Console)

**Audience:** Sumit.
**Purpose:** a consistent, professional visual specification for the GymFlow **Super Admin** console, expressed as concrete design tokens and component rules that **extend** the existing frontend design system.

**Design direction (required):** modern SaaS administration dashboard · **dark professional theme** · **no blue as the primary colour** · neutral charcoal / near-black surfaces · subtle borders · clear typography · restrained accents · generous spacing and clear hierarchy · responsive desktop **and** mobile · accessible contrast and keyboard interaction.

> **Reality check (verified):** the existing app in [`tokens.css`](file:///c:/Users/avika/Downloads/backend/frontend/src/styles/tokens.css) is a **light** theme with an **emerald/green** primary (`--color-primary: #006C4A`) — the primary is already **not blue**, which satisfies the "no blue primary" rule. The admin console needs a **dark** surface palette layered on top. **Extend** the existing token file (add a `.theme-admin-dark` scope / extra custom properties) and the existing utility classes in [`global.css`](file:///c:/Users/avika/Downloads/backend/frontend/src/styles/global.css); do not invent a parallel system or a component library.

---

## 1. Guiding principles

1. **Neutral charcoal surfaces, restrained colour.** Colour is a signal (status, action), not decoration. Neon "admin" blues are explicitly out.
2. **One primary action per view.** Everything else is a secondary/ghost control.
3. **Subtle borders over heavy shadows.** Dark themes read better with 1px hairline borders than with elevation.
4. **Status is always dual-encoded.** Never rely on colour alone — pair a colour with a label (and, where useful, an icon).
5. **Data-dense but calm.** Tables are the core surface: high information density, generous row height, clear numeric alignment.
6. **Accessible by default.** Target WCAG AA contrast (≥ 4.5:1 for body text, ≥ 3:1 for large text and UI borders). Every interactive element is keyboard reachable.
7. **Responsive by construction.** Desktop is the primary admin target; mobile must degrade to cards/drawers, never to horizontal-scroll tables.

---

## 2. Colour

### 2.1 Base palette (dark admin surfaces)

Neutral charcoal ramp. These are the foundation of the admin theme.

| Token | Hex | Use |
|---|---|---|
| `--adm-bg` | `#0E1116` | App background (near-black, slightly warm) |
| `--adm-surface` | `#151A21` | Cards, panels, sidebar |
| `--adm-surface-2` | `#1B212B` | Raised rows, table header, inputs |
| `--adm-surface-3` | `#232B36` | Hover / active row, popovers |
| `--adm-border` | `#2A333F` | Default 1px borders/hairlines |
| `--adm-border-strong` | `#3A4653` | Divider emphasis, focus rings (base) |
| `--adm-text` | `#E6EAF0` | Primary text |
| `--adm-text-muted` | `#9AA6B4` | Secondary text, labels |
| `--adm-text-faint` | `#6B7686` | Placeholder, disabled |
| `--adm-overlay` | `rgba(6, 9, 13, 0.72)` | Modal/sheet backdrop |

### 2.2 Primary accent (NOT blue)

The primary is an **emerald/teal** that is consistent with the existing brand emerald (`#059669`) but tuned for dark surfaces.

| Token | Hex | Use |
|---|---|---|
| `--adm-primary` | `#10B981` | Primary buttons, active nav, focus accents |
| `--adm-primary-hover` | `#34D399` | Hover |
| `--adm-primary-press` | `#059669` | Active/pressed |
| `--adm-on-primary` | `#06251B` | Text on primary (dark ink for contrast) |
| `--adm-primary-tint` | `rgba(16, 185, 129, 0.14)` | Selected/row highlight, subtle fills |

> There is a deliberate reason the primary is not blue: it keeps the console visually distinct from the generic "enterprise blue" and matches the GymFlow brand. Do not substitute a blue.

### 2.3 Semantic / status colours

Each status has a foreground (for text/icon) and a tint (for badge background). Tints are low-alpha overlays so they blend on any surface.

| Meaning | Text token | Hex | Tint token | Hex |
|---|---|---|---|---|
| Success / Active | `--adm-success` | `#34D399` | `--adm-success-tint` | `rgba(52,211,153,0.14)` |
| Warning / PAST_DUE | `--adm-warning` | `#FBBF24` | `--adm-warning-tint` | `rgba(251,191,36,0.14)` |
| Danger / Suspended / Failed | `--adm-danger` | `#F87171` | `--adm-danger-tint` | `rgba(248,113,113,0.14)` |
| Neutral / CANCELLED / Read-only | `--adm-neutral` | `#9AA6B4` | `--adm-neutral-tint` | `rgba(154,166,180,0.12)` |
| Info / SENT / DELIVERED | `--adm-info` | `#2DD4BF` | `--adm-info-tint` | `rgba(45,212,191,0.14)` |

`--adm-info` is teal (a dark-theme-safe variant of the brand), **not** blue.

### 2.4 Subscription-status mapping (used by every badge)

| Backend value | Visual | Token |
|---|---|---|
| `TRIAL` | neutral/warn chip | `--adm-warning` (soft) |
| `ACTIVE` | success chip | `--adm-success` |
| `PAST_DUE` | warning chip | `--adm-warning` |
| `SUSPENDED` | danger chip | `--adm-danger` |
| `CANCELLED` | neutral chip | `--adm-neutral` |

Notification status mapping: `PENDING` neutral, `SENT`/`DELIVERED` info, `READ` success, `FAILED` danger.

### 2.5 Contrast targets (verify before shipping)

- Body text `--adm-text` on `--adm-bg`/`--adm-surface`: ≥ 7:1 (should pass easily).
- Muted text `--adm-text-muted` on surfaces: ≥ 4.5:1.
- Primary button: `--adm-on-primary` on `--adm-primary` ≥ 4.5:1.
- Status chips: status text colour on its tint, composited over the surface, ≥ 4.5:1.

---

## 3. Typography

Reuse the existing font stack from `tokens.css`: **`--font-display` = Plus Jakarta Sans** (headings, stat values), **`--font-body` = Inter** (UI, tables, body).

| Role | Size / line-height | Weight | Font |
|---|---|---|---|
| Page title | 24px / 32px | 700 | display |
| Section title | 18px / 26px | 600 | display |
| Stat value | 30px / 36px | 700 | display, `font-variant-numeric: tabular-nums` |
| Stat label | 12px / 16px | 600, `letter-spacing: .04em`, uppercase | body |
| Body | 14px / 22px | 400 | body |
| Table header | 12px / 16px | 600, uppercase, muted | body |
| Table cell | 14px / 20px | 400 | body |
| Label | 12px / 16px | 600, muted | body |
| Helper / error | 12px / 16px | 400 | body |
| Code / id (mono) | 12.5px | 400 | `ui-monospace, SFMono-Regular, Menlo, monospace` |

- All **numeric** cells and stat values use `font-variant-numeric: tabular-nums` (there is an existing `.tabular-nums` utility).
- UUIDs, `details` JSON and provider ids render in the mono stack, truncated with a copy-on-click affordance.
- Use the existing type-scale utility classes where they fit (`.t-display-mobile`, `.t-label-sm`, …) and extend only where a class is missing.

---

## 4. Spacing, radius, shadow, motion

**Spacing scale** — reuse the existing `--space-*` tokens:

| Token | px | Typical use |
|---|---|---|
| `--space-xs` | 4 | chip padding, icon gaps |
| `--space-sm` | 8 | inline gaps, tight padding |
| `--space-md` | 12 | input padding, cell padding |
| `--space-lg` | 16 | card padding (compact) |
| `--space-xl` | 20 | card padding (default), grid gap |
| `--space-2xl` | 24 | section gap, page padding (mobile) |
| `--space-3xl` | 32 | page padding (desktop), major section gap |

**Radius** — reuse existing: `--radius-sm` 8 · `--radius-default` 10 · `--radius-md` 12 · `--radius-lg` 18 · `--radius-full` 9999. Buttons/inputs use `--radius-default`; cards use `--radius-md`; badges/pills use `--radius-full`.

**Shadow** — dark themes prefer borders. Add light, dark-tuned elevations:

| Token | Value | Use |
|---|---|---|
| `--adm-shadow-pop` | `0 8px 24px rgba(0,0,0,0.45)` | dropdowns, popovers |
| `--adm-shadow-modal` | `0 24px 64px rgba(0,0,0,0.6)` | modals |

Cards and tables get **no** shadow — use `1px solid var(--adm-border)`.

**Motion** — reuse `--duration-state` (100ms), `--duration-enter` (250ms), `--duration-exit` (150ms), `--ease-enter` (`cubic-bezier(0.2,0,0,1)`). Respect `prefers-reduced-motion: reduce` by disabling non-essential transitions.

**Focus** — a single visible focus style everywhere:
`outline: 2px solid var(--adm-primary); outline-offset: 2px;` (never `outline: none` without replacement).

---

## 5. Layout and responsive behaviour

| Breakpoint | Behaviour |
|---|---|
| `≥ 1280px` | Full sidebar (fixed, ~248px) + content max-width ~1200px. Tables show all columns. |
| `768–1279px` | Sidebar collapses to icons or a drawer; content fluid; tables may hide low-priority columns. |
| `< 768px` | Sidebar becomes a slide-over drawer behind a hamburger; **tables convert to stacked cards**; filter bar collapses into a "Filters" sheet. |

Reuse the existing shell idioms from [`global.css`](file:///c:/Users/avika/Downloads/backend/frontend/src/styles/global.css) (`.app-shell`, `.app-sidebar`, `.page-header`, `.page-main`) and the `--sidebar-width: 248px` token for the admin shell. The existing bottom-nav pattern is owner-mobile-specific; the admin console uses a **top bar + drawer** instead.

Grid: stat cards use CSS grid — 4-up desktop, 2-up tablet, 1-up mobile — with `gap: var(--space-xl)`.

---

## 6. Components

All components are composed from CSS classes (no component library in this project). Names are indicative; keep them consistent with the existing `.card`, `.btn`, `.input`, `.badge`, `.sheet-*` conventions.

### 6.1 Buttons (`Button`)

| Variant | Background | Text | Border | Use |
|---|---|---|---|---|
| Primary | `--adm-primary` | `--adm-on-primary` | none | main action |
| Secondary | `--adm-surface-2` | `--adm-text` | `--adm-border` | alternate action |
| Ghost | transparent | `--adm-text-muted` | none | tertiary, toolbar icons |
| Danger | `--adm-danger` | `#2A0A0A` | none | destructive (Suspend, Deactivate) |

Sizes: `sm` (28px), `md` (36px), `lg` (44px tap target). States: hover (lighter), active (darker), `:disabled` (`opacity:.5`, `cursor:not-allowed`), loading (spinner replaces label, button disabled). Always show a spinner + "…ing" label during an in-flight mutation.

### 6.2 Inputs and form fields (`Input`, `Select`, `Field`)

- Background `--adm-surface-2`; border `1px solid var(--adm-border)`; radius `--radius-default`; height 36–40px; padding `--space-md`.
- Placeholder `--adm-text-faint`; text `--adm-text`.
- Focus: `--adm-border-strong` border + the global focus ring.
- `Field` wraps label (12px muted, weight 600), control, optional helper, and an error line (`--adm-danger`). Errors are mirrored by an `aria-describedby` and `aria-invalid`.
- Date inputs (`from`/`to`) enforced `from <= to` client-side.

### 6.3 Tables (`DataTable`)

The primary surface. Rules:

- Container: `--adm-surface`, `1px solid var(--adm-border)`, radius `--radius-md`, no shadow.
- Header row: `--adm-surface-2`, uppercase 12px muted labels; **not sortable** (server is fixed `createdAt desc` — do not render sort affordances).
- Rows: 1px bottom hairline `--adm-border`; hover → `--adm-surface-3`; selected → `--adm-primary-tint` with a left 2px `--adm-primary` marker.
- Numeric/monetary cells right-aligned and `tabular-nums`; status cells render `StatusBadge`; date cells use the existing `formatDateTime`/`formatDate` helpers.
- Row actions: a trailing "…" menu or an "Open" link — always keyboard reachable.
- Sticky first column on desktop when a table has many columns.
- `< 768px`: render each row as a stacked card (label/value pairs), actions in the card footer.

### 6.4 Cards / panels (`Card`, `DetailCard`, `StatCard`)

- `Card`: `--adm-surface`, 1px border, radius `--radius-md`, padding `--space-xl`.
- `StatCard`: label (uppercase muted) + large `tabular-nums` value + optional icon + optional delta placeholder (no delta data exists — see gap analysis; do not fake trends). Status grouping uses small chips.
- `DetailCard`: a titled block of label/value rows for Gym Details (profile, subscription, capacity).

### 6.5 Badges (`StatusBadge`)

Pill, `--radius-full`, padding `4px 10px`, 12px weight 600. Background = status tint; text = status colour; optional leading dot. Always paired with a text label (dual encoding). See §2.4 for the mapping.

### 6.6 Modals / dialogs (`Modal`, `ConfirmDialog`, `FormDialog`)

- Reuse the accessible-dialog behaviour of the existing [`BottomSheet.tsx`](file:///c:/Users/avika/Downloads/backend/frontend/src/components/BottomSheet.tsx) (Esc to close, backdrop click, focus trap): on desktop it renders as a **centered modal**, on mobile as a **bottom sheet**.
- Surface `--adm-surface`, radius `--radius-lg`, `--adm-shadow-modal`, backdrop `--adm-overlay`.
- `ConfirmDialog`: title, message, Cancel (ghost) + Confirm (primary or **danger**). `FormDialog`: fields + validation + in-flight disabled state.
- Destructive confirmations (Suspend, Deactivate) use the danger button and state consequences explicitly (Deactivate: irreversibility).

### 6.7 Toasts (`Toast`)

- Bottom-right (desktop) / top (mobile), auto-dismiss ~4s, stack up to 3, dismissible.
- Variants: success (`--adm-success`), error (`--adm-danger`), info (`--adm-info`). Icon + message + optional action ("Retry").
- Every mutation ends in a toast; errors branch on `ApiError.code` (see the API guide §9) and never dump raw JSON.

### 6.8 Sidebar / navigation (`AdminShell`)

- Fixed left sidebar (`--sidebar-width`), background `--adm-surface`, right hairline `--adm-border`.
- Brand lockup at top ("GymFlow · Platform Admin").
- Nav items: Dashboard, Gyms, Audit Logs, Failed Notifications. Active item: `--adm-primary-tint` background + `--adm-primary` left marker + primary icon/text; hover → `--adm-surface-3`.
- Bottom of sidebar: current admin identity (name/email from `GET /api/auth/me`) + Logout.
- **No "Admins" nav item** — there is no admin directory API (gap analysis GAP-02).
- Top bar: page title/breadcrumb, page-level actions (e.g. "Refresh"), and the admin menu.

### 6.9 Loading skeletons (`Skeleton`)

- `--adm-surface-3` blocks with a subtle shimmer (disabled under reduced-motion).
- Stat grid → 4 skeleton cards; tables → N skeleton rows matching column widths; detail pages → skeleton blocks for each `DetailCard`.
- Never show a spinner as the only loading state on a data-dense page.

### 6.10 Empty states (`EmptyState`)

- Centered, muted icon + short title + one-line explanation + optional primary action.
- Examples: "No gyms match your filters" (+ "Clear filters"); "No audit entries for these filters"; "No failed notifications"; "No notifications for this gym".
- Distinguish **empty** (no data) from **error** (failed to load) — different copy and (for errors) a Retry button.

### 6.11 Full-page error / not-found

- `404 GYM_NOT_FOUND` → a clean "Gym not found" panel with a link back to the gym list.
- Generic load failure → error panel + Retry.
- `403 FORBIDDEN` / terminal 401 codes → redirect to login (handled by the client, not a component).

---

## 7. Accessibility checklist

- All interactive elements are `<button>`/`<a>`/proper controls, keyboard reachable, with visible focus.
- Modals trap focus, restore focus on close, close on Esc, and set `aria-modal`/`role="dialog"`.
- Tables use semantic `<table>`/`<th scope>`; card-mode mobile retains accessible labels via visually-hidden text or `aria-label`.
- Status is never colour-only (always labelled).
- Form errors are programmatically associated (`aria-describedby`, `aria-invalid`).
- Contrast targets in §2.5 pass for text and non-text UI.
- Respect `prefers-reduced-motion`.
- Live regions (`aria-live="polite"`) announce toast messages and async result counts.

---

## 8. Implementation notes (extend, don't rebuild)

- Add the admin dark tokens as a scoped block (e.g. `.admin-theme { --adm-…: … }`) in a **new** file `src/styles/admin-tokens.css` (or an appended section of `tokens.css`), imported alongside the existing styles. **Do not overwrite** existing light-theme tokens — the owner app must keep its light theme.
- Reuse `global.css` utilities (`.card`, `.btn*`, `.input`, `.field`, `.badge*`, `.sheet-*`, `.tabular-nums`) where they already fit; add admin-specific classes (`.adm-…`) only where a gap exists.
- Reuse [`BottomSheet.tsx`](file:///c:/Users/avika/Downloads/backend/frontend/src/components/BottomSheet.tsx) for dialogs and the [`AppShell.tsx`](file:///c:/Users/avika/Downloads/backend/frontend/src/components/AppShell.tsx) pattern for the shell; keep icons on `lucide-react`.
- One global focus style, one toast system, one skeleton component, one badge component — used everywhere.

---

## 9. What NOT to build

- No charts/trend widgets — the backend returns absolute counters only (gap analysis GAP-03/GAP-08).
- No sortable column headers — the backend has no sort parameter (GAP-06).
- No blue primary or blue-dominant gradients.
- No new UI component library or CSS framework — stay with the existing CSS-class approach.
- No invented fields on badges/cards that the API does not return.
