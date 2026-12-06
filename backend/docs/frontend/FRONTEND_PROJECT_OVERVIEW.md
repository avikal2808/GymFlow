# GymFlow Frontend — Project Overview

**Audience:** any developer (starting with Sumit) joining the GymFlow frontend.
**Status:** documentation only. No frontend file was modified while producing this document set.
**Scope:** the **existing** frontend application. This is not a greenfield project — a working frontend already exists and the Super Admin console is an **extension** of it.

All statements below were verified by reading the actual files in `frontend/` and the backend under `backend/`.

---

## 1. Repository layout

The Git repository root is `c:\Users\avika\Downloads\backend` and contains two top-level modules:

```
c:\Users\avika\Downloads\backend\
├── backend/     # Spring Boot (Java 21) API + PostgreSQL migrations
└── frontend/    # Vite + React 18 + TypeScript web app  ← this document
```

> **Important:** the frontend lives at `frontend/`, **not** inside `backend/`. Every command and path in this documentation is relative to `c:\Users\avika\Downloads\backend\frontend`.

---

## 2. Framework, toolchain and dependencies

| Concern | Value (verified from `frontend/package.json`) |
|---|---|
| Build tool | **Vite 6** (`vite` `^6.0.0`) |
| UI framework | **React 18.3** (`react`, `react-dom` `^18.3.1`) |
| Language | **TypeScript 5.6** (`typescript` `^5.6.3`), `strict: true` |
| Routing | **react-router-dom 6** (`^6.28.0`) |
| Icons | **lucide-react** (`^0.460.0`) |
| Test runner | **Vitest 2** (`^2.1.5`) + **jsdom** (`^25.0.1`) + **@testing-library/react** (`^16.0.1`) |
| Styling | Plain CSS (`src/styles/tokens.css`, `src/styles/global.css`) + inline styles. **No Tailwind, no CSS-in-JS, no component library.** |
| State management | React Context + component-local state. **No Redux / Zustand / React Query.** |

Scripts (`package.json`):

| Script | Command | Purpose |
|---|---|---|
| `dev` | `vite` | Dev server (default port **5173**) |
| `build` | `tsc -b && vite build` | Type-check then production build to `dist/` |
| `preview` | `vite preview` | Serve the built bundle locally |
| `test` | `vitest run` | Run the test suite once |
| `test:watch` | `vitest` | Watch mode |

---

## 3. Application entry points

```
frontend/
├── index.html          # HTML shell; loads Inter + Plus Jakarta Sans from Google Fonts
├── src/
│   ├── main.tsx        # createRoot → <App/> ; imports ./styles/global.css
│   ├── App.tsx         # AuthProvider + BrowserRouter + AppRoutes
│   ├── vite-env.d.ts
│   └── ...
├── vite.config.ts      # react() plugin, server.port 5173, Vitest config
├── tsconfig.json       # strict TS config for src/
├── tsconfig.node.json  # TS config for vite.config.ts
└── vercel.json         # SPA rewrite (all routes → /index.html)
```

`App.tsx` composes the app: `<AuthProvider><BrowserRouter><AppRoutes/></BrowserRouter></AuthProvider>`.

---

## 4. Routing structure (existing)

Defined in `src/App.tsx`:

| Path | Element | Guard |
|---|---|---|
| `/login` | `LoginPage` | public |
| `/` | `DashboardPage` | `RequireAuth` + `AppShell` |
| `/members` | `MembersPage` | `RequireAuth` + `AppShell` |
| `/members/:memberId` | `MemberProfilePage` | `RequireAuth` + `AppShell` |
| `/payments` | `PaymentsPage` | `RequireAuth` + `AppShell` |
| `/whatsapp` | `WhatsAppPage` | `RequireAuth` + `AppShell` |
| `/settings` | `SettingsPage` | `RequireAuth` + `AppShell` |
| `*` | `Navigate → /` | catch-all |

`RequireAuth` (in `App.tsx`) reads `useAuth()`; while `loading` it shows a "Loading GymFlow..." splash, and when unauthenticated it `<Navigate to="/login" replace/>`.

**Implication for the Super Admin console:** the existing route tree is the **owner/staff** app. The admin console must be added as a **separate guarded route subtree** (see `SUPER_ADMIN_FRONTEND_IMPLEMENTATION.md` §Implementation order) without disturbing these routes.

---

## 5. Authentication flow (existing)

Implemented in `src/context/AuthContext.tsx` + `src/api/client.ts`.

- **Provider:** `AuthProvider` holds `user`, `gym`, `usage`, `loading`, and exposes `login`, `logout`, `refreshSession`, `refreshUsage`.
- **On mount:** if an access token exists, it calls `authApi.me()` and `gymApi.usage()`; on failure it clears the session.
- **Login:** `authApi.login()` → `tokenStorage.setTokens(accessToken, refreshToken)` → sets user/gym → loads usage.
- **Logout:** best-effort `authApi.logout(refreshToken)` then always clears local tokens.
- **Token storage:** `localStorage` keys `gymflow_access_token` / `gymflow_refresh_token` (`tokenStorage` in `client.ts`). This is the documented convention; **tokens are never persisted server-side** (the backend is stateless).
- **Silent refresh:** `client.ts` has a single-flight `refreshAccessToken()` that calls `POST /api/auth/refresh` and retries the original request **once**. It is triggered only by 401 codes `TOKEN_INVALID` or `UNAUTHENTICATED`.
- **Unauthorized listener:** `setUnauthorizedListener()` lets the context clear the session when refresh cannot recover.

**Gap to be aware of (verified):** the admin 401 codes are `ACCOUNT_DISABLED`, `ACCOUNT_ROLE_CHANGED` and `TOKEN_REVOKED` — these are **not** in the current refresh trigger list, so they must be made to force re-login in the admin console. See `FRONTEND_BACKEND_GAP_ANALYSIS.md`.

---

## 6. API integration architecture (existing)

Two files under `src/api/`:

**`client.ts`** — transport layer:
- `BASE_URL` = `import.meta.env.VITE_API_BASE_URL` (trailing slash stripped), default `http://localhost:8080`.
- `ApiError` class exposing `{ status, code, details }` and a human `message`.
- `tokenStorage` (`getAccessToken` / `getRefreshToken` / `setTokens` / `clear`).
- `apiRequest<T>(path, options)` — injects `Content-Type: application/json` when there is a body, injects `Authorization: Bearer <token>` unless `skipAuth`, runs the 401 refresh-and-replay, throws `ApiError` on non-2xx, returns `undefined` for `204`, otherwise the parsed JSON.
- `apiDownloadCsv(path, filename)` — authenticated blob download.
- `RequestOptions` supports `skipAuth` and `isMultipart` (used for CSV upload).

**`endpoints.ts`** — typed endpoint groups built on `apiRequest`:
- `authApi` (`login`, `refresh`, `logout`, `me`, `changePassword`)
- `gymApi` (`get`, `update`, `usage`)
- `dashboardApi` (`summary`)
- `membersApi`, `plansApi`, `membershipsApi`, `paymentsApi`, `notificationsApi`, `walletApi`
- a shared `toQuery()` helper that omits `undefined`/empty values.

**Types:** all API DTOs are hand-written TypeScript interfaces in `src/types/api.ts` (`PageResponse<T>`, `ApiErrorResponse`, `AuthResponse`, `MeResponse`, and the domain types). They mirror the backend Java records manually — there is **no code generation** (no OpenAPI/Swagger).

---

## 7. State management

- **Global auth state:** `AuthContext` (React Context).
- **Everything else:** local component state via `useState`/`useEffect`, with data fetched directly from the endpoint modules.
- There is **no** global cache/query library. Each screen owns its own loading/error/empty state.

---

## 8. Styling, theme and design system (existing)

- **Tokens:** `src/styles/tokens.css` defines CSS custom properties on `:root` — semantic colours (`--color-emerald`, `--color-primary`, `--color-surface`, `--color-on-surface`, …), status tints, `--font-display` (Plus Jakarta Sans) / `--font-body` (Inter), a spacing scale (`--space-xs` … `--space-3xl`), radii (`--radius-sm` … `--radius-full`), shadows, motion durations and layout widths.
- **Utilities:** `src/styles/global.css` defines the type scale (`.t-display-mobile` … `.t-label-sm`, `.tabular-nums`), layout (`.app-shell`, `.app-sidebar`, `.app-viewport`, `.page-header`, `.page-main`, `.bottom-nav`), and components (`.card`, `.hero-card`, `.badge`, `.btn` + variants, `.input`, `.field`, `.segmented`, `.sheet-*`, `.switch`, `.banner-*`).
- **Current theme:** a **light** theme with an **emerald/green** primary and a navy secondary. The `--color-primary` is `#006C4A` (green) — not blue.
- **Responsiveness:** mobile-first. `< 768px` renders a `390px` column with a frosted 5-tab bottom nav; `>= 768px` switches to a fixed `248px` left sidebar with a `960px` content column.
- **Icons:** `lucide-react`.

> The Super Admin console requires a **dark** administration theme. It should be built by extending these same token/utility conventions (add dark-theme tokens) rather than inventing a parallel system. The exact tokens are specified in `FRONTEND_DESIGN_SYSTEM.md`.

---

## 9. Reusable components (existing)

| Component | Path | Reuse |
|---|---|---|
| `AppShell` | `src/components/AppShell.tsx` | Owner/staff shell (sidebar + bottom nav). Pattern reference for the new `AdminShell`. |
| `BottomSheet` | `src/components/BottomSheet.tsx` | Accessible dialog (Esc to close, backdrop click, optional subtitle). Becomes a centered modal ≥768px. Reusable for admin modals/confirmations. |
| `UpgradeLimitModal` | `src/components/UpgradeLimitModal.tsx` | Domain-specific; example of the `BottomSheet` usage pattern. |

Everything else (tables, cards, inputs) is composed from the CSS utility classes rather than a component library.

---

## 10. Environment configuration

- Only variable: `VITE_API_BASE_URL` (`frontend/.env.example` → `VITE_API_BASE_URL=http://localhost:8080`).
- `.env` and `.env.local` are **gitignored** (`frontend/.gitignore`). Never commit `.env` or secrets.
- Vite exposes only `VITE_`-prefixed vars to the client.

---

## 11. Build, development and deployment

- **Develop:** `npm install` then `npm run dev` → `http://localhost:5173`.
- **Build:** `npm run build` → static assets in `frontend/dist/`.
- **Preview:** `npm run preview`.
- **Test:** `npm run test` (Vitest, jsdom).
- **Deploy:** Vercel. `frontend/vercel.json` rewrites every path to `/index.html` (SPA routing). The dev server port (`5173`) matches a default backend CORS origin, so local integration works out of the box.

---

## 12. Existing implementation status

Per `frontend/docs/FRONTEND_IMPLEMENTATION.md` (and verified against the code), the following owner/staff surfaces are built and wired to the backend:

| Screen | Route | Backend wiring |
|---|---|---|
| Login | `/login` | `POST /api/auth/login`, `POST /api/auth/refresh`, `GET /api/auth/me` |
| App shell | all protected | `GET /api/gym/usage` (suspension banner, member cap) |
| Dashboard | `/` | `GET /api/dashboard/summary` |
| Members | `/members` | `GET /api/members`, `POST /api/members` |
| Member profile | `/members/:memberId` | profile, update, archive/restore, quotes, memberships, payments |
| Payments | `/payments` | `GET /api/payments` |
| WhatsApp | `/whatsapp` | `GET /api/gym`, `GET /api/notifications` (some panels mocked) |
| Settings | `/settings` | gym, plans CRUD, change-password, CSV import/export |

**Mocked / not-yet-implemented surfaces** live in `src/mocks/whatsappMock.ts` (Central GymFlow Assistant status, WABA embedded-signup wizard, owner AI command logs). These are clearly flagged `[NOT YET IMPLEMENTED IN BACKEND]` and must not be mistaken for live features.

**No `/api/admin/**` integration exists yet** — the Super Admin console is entirely new work.

---

## 13. Tests (existing)

- Runner: Vitest with `environment: 'jsdom'` and `globals: true` (`vite.config.ts`).
- Setup: `src/test/setup.ts` imports `@testing-library/jest-dom`.
- Suite: `src/test/app.test.tsx` covers the `format` utilities, a `LoginPage` render check, and `apiRequest` 401-refresh-and-retry behaviour (using a stubbed `fetch`).
- Coverage is light — new admin screens should add their own tests following the same pattern.

---

## 14. Known technical debt / constraints

1. **`UserRole` omits `SUPER_ADMIN`** — `src/types/api.ts` declares `type UserRole = 'OWNER' | 'STAFF'`. Must be widened.
2. **`AuthGym` is modelled as non-null** in `AuthResponse`/`MeResponse`, but a Super Admin's `gym` is `null`. Must become nullable.
3. **Refresh trigger is narrow** — only `TOKEN_INVALID`/`UNAUTHENTICATED`. Admin 401 codes must force re-login.
4. **No OpenAPI/Swagger** in the backend — types are maintained by hand and can drift.
5. **No component library / design system package** — UI is CSS classes + inline styles; consistency depends on discipline.
6. **No data-fetching layer** — no caching, no request de-duplication beyond the single in-flight refresh.
7. **Tokens in `localStorage`** — acceptable for this stage; be mindful of XSS surfaces.

---

## 15. What to extend vs. rebuild

**Extend (do not rebuild):**
- the HTTP client, token storage and refresh machinery (`src/api/client.ts`);
- the shared auth calls (`authApi` in `src/api/endpoints.ts`);
- the shared envelope types (`PageResponse`, `ApiErrorResponse`) and enums (`SubscriptionStatus`, `GymTier`, `NotificationStatus`);
- the design tokens and utility classes (`src/styles/`);
- the auth-context + route-guard pattern;
- the shell/layout + dialog patterns;
- the Vitest/jsdom setup and Vercel deployment config.

**Build new (additive only):**
- an `adminApi` endpoint module and admin DTO types;
- a guarded `/admin/**` route subtree with an `AdminShell`;
- the Super Admin screens (see `SUPER_ADMIN_FRONTEND_IMPLEMENTATION.md`);
- dark-theme design tokens for the admin surface.

Relevant existing files (click to open): [App.tsx](file:///c:/Users/avika/Downloads/backend/frontend/src/App.tsx), [client.ts](file:///c:/Users/avika/Downloads/backend/frontend/src/api/client.ts), [endpoints.ts](file:///c:/Users/avika/Downloads/backend/frontend/src/api/endpoints.ts), [AuthContext.tsx](file:///c:/Users/avika/Downloads/backend/frontend/src/context/AuthContext.tsx), [api.ts](file:///c:/Users/avika/Downloads/backend/frontend/src/types/api.ts), [tokens.css](file:///c:/Users/avika/Downloads/backend/frontend/src/styles/tokens.css), [global.css](file:///c:/Users/avika/Downloads/backend/frontend/src/styles/global.css), [AppShell.tsx](file:///c:/Users/avika/Downloads/backend/frontend/src/components/AppShell.tsx).
