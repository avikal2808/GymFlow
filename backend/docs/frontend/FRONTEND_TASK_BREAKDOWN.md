# Super Admin Frontend — Task Breakdown

**Audience:** Sumit.
**Purpose:** an actionable, ordered plan to build the Super Admin console **inside the existing frontend app**, with dependencies, acceptance criteria, API dependencies and testing requirements per task.
**Companions:** [`SUMIT_FRONTEND_HANDOFF.md`](file:///c:/Users/avika/Downloads/backend/backend/docs/frontend/SUMIT_FRONTEND_HANDOFF.md) · [`SUPER_ADMIN_FRONTEND_IMPLEMENTATION.md`](file:///c:/Users/avika/Downloads/backend/backend/docs/frontend/SUPER_ADMIN_FRONTEND_IMPLEMENTATION.md) · [`SUPER_ADMIN_API_INTEGRATION.md`](file:///c:/Users/avika/Downloads/backend/backend/docs/frontend/SUPER_ADMIN_API_INTEGRATION.md) · [`FRONTEND_DESIGN_SYSTEM.md`](file:///c:/Users/avika/Downloads/backend/backend/docs/frontend/FRONTEND_DESIGN_SYSTEM.md) · [`FRONTEND_BACKEND_GAP_ANALYSIS.md`](file:///c:/Users/avika/Downloads/backend/backend/docs/frontend/FRONTEND_BACKEND_GAP_ANALYSIS.md)

> **Repo note (verified):** the frontend lives at `frontend/` (sibling of `backend/`) — Vite 6 + React 18 + TypeScript 5.6 + `react-router-dom` 6 + `lucide-react`, tested with Vitest + jsdom + Testing Library. These tasks are **additive**; reuse `src/api/client.ts`, `authApi`, `src/types/api.ts`, `src/styles/` and `src/components/AppShell.tsx`. Do not create a second app.

**Legend:** `M#` = milestone. **∥** = parallelisable with sibling tasks in the same milestone. Each task lists *Objective · Files/folders · Depends on · Expected result · Acceptance criteria · Backend API dependencies · Testing*.

---

## Milestone 1 — Existing frontend audit and preparation

### M1.1 Audit the existing app and confirm conventions
- **Objective:** read the existing frontend and confirm exactly what is reusable, so the admin work extends conventions rather than fighting them.
- **Files/folders:** `frontend/src/{App.tsx, main.tsx}`, `frontend/src/api/{client.ts, endpoints.ts}`, `frontend/src/context/AuthContext.tsx`, `frontend/src/types/api.ts`, `frontend/src/styles/{tokens.css, global.css}`, `frontend/src/components/{AppShell.tsx, BottomSheet.tsx}`, `frontend/package.json`, `frontend/vite.config.ts`, `frontend/docs/FRONTEND_IMPLEMENTATION.md`.
- **Depends on:** —
- **Expected result:** a short written confirmation of: entry points, route table, client API surface (`apiRequest` signature + `RequestOptions` fields), token keys, the exact 401-refresh trigger codes, and the reusable components.
- **Acceptance criteria:** the audit note matches the code; any discrepancy with these docs is raised **before** writing admin code.
- **Backend API dependencies:** none.
- **Testing:** run `npm run test` in `frontend/`; confirm the existing suite passes on the current `main`.

### M1.2 Preparation: branches, env, foundations
- **Objective:** set up a clean working branch and the shared foundations the admin work needs.
- **Files/folders:** new `frontend/src/types/admin.ts`; widen `UserRole` and make `gym` nullable in `frontend/src/types/api.ts`; new `frontend/src/styles/admin-tokens.css` (dark tokens).
- **Depends on:** M1.1.
- **Expected result:** a feature branch; admin token file added and imported; type corrections compile.
- **Acceptance criteria:** `npm run build` (`tsc -b && vite build`) passes; the owner app still renders unchanged (light theme intact); no existing token value overwritten.
- **Backend API dependencies:** none.
- **Testing:** `npm run test` green; add a type-level assertion that `UserRole` includes `'SUPER_ADMIN'`.

---

## Milestone 2 — API client and authentication

### M2.1 Admin API service module
- **Objective:** add `adminApi` wrapping the existing `apiRequest`.
- **Files/folders:** new `frontend/src/api/adminEndpoints.ts`; `frontend/src/types/admin.ts`.
- **Depends on:** M1.2.
- **Expected result:** one function per endpoint in the API guide §8, reusing `toQuery()`; DTO types mirror the Java records exactly.
- **Acceptance criteria:** no second HTTP client; every call goes through `apiRequest`; `204` handled for deactivate; optional query params omitted when unset.
- **Backend API dependencies:** all 11 `/api/admin/**` endpoints (API guide §8).
- **Testing:** unit-test each function with a stubbed `fetch` asserting method, path, query string and body.

### M2.2 Extend auth handling for admin
- **Objective:** make terminal admin 401 codes force re-login while keeping silent refresh for owner flows.
- **Files/folders:** `frontend/src/api/client.ts`; `frontend/src/context/AuthContext.tsx`.
- **Depends on:** M1.2.
- **Expected result:** `ACCOUNT_DISABLED` / `ACCOUNT_ROLE_CHANGED` / `TOKEN_REVOKED` clear tokens and redirect to login; `UNAUTHENTICATED`/`TOKEN_INVALID` still refresh-and-replay once; `AUTH_UNAVAILABLE` (503) does not log out.
- **Acceptance criteria:** no refresh loop on terminal codes; existing owner behaviour unchanged.
- **Backend API dependencies:** `POST /api/auth/refresh`, `POST /api/auth/logout`.
- **Testing:** extend the existing 401-refresh test to cover a terminal admin code (assert logout path) and a recoverable code (assert replay).

---

## Milestone 3 — Login and protected routing

### M3.1 Super Admin login screen
- **Objective:** dark-theme admin login (Screen 1).
- **Files/folders:** new `frontend/src/pages/admin/AdminLoginPage.tsx`; reuse the visual structure of `frontend/src/pages/LoginPage.tsx`; styles in `admin-tokens.css`.
- **Depends on:** M2.2.
- **Expected result:** email + password form; on success require `user.role === 'SUPER_ADMIN'`; store tokens; redirect to `/admin`.
- **Acceptance criteria:** non-admin logins are rejected with a clear message; `gym: null` handled; field-level `VALIDATION_FAILED` mapped to inputs; loading + error states present.
- **Backend API dependencies:** `POST /api/auth/login`, `GET /api/auth/me`.
- **Testing:** render test (empty fields, invalid credentials, non-admin rejection, success redirect).

### M3.2 Protected admin routing + AdminShell ∥
- **Objective:** guard the `/admin/**` subtree and provide the shell (Screen infra).
- **Files/folders:** new `frontend/src/routes/adminRoutes.tsx` (or extend `App.tsx`); new `frontend/src/components/AdminShell.tsx` + `ProtectedAdminRoute`; reuse `BottomSheet` pattern.
- **Depends on:** M2.2.
- **Expected result:** unauthenticated `/admin/**` deep-links redirect to `/admin/login` with `returnTo`; authenticated admins get the sidebar + top bar; logout works.
- **Acceptance criteria:** owner routes are untouched; active nav highlighting works; shell is responsive (drawer < 768px); no "Admins" nav item (GAP-02).
- **Backend API dependencies:** `GET /api/auth/me`, `POST /api/auth/logout`.
- **Testing:** routing test — unauthenticated redirect, authenticated render, logout clears and redirects.

---

## Milestone 4 — Dashboard

### M4.1 Admin Dashboard (Screen 2)
- **Objective:** platform counters grid.
- **Files/folders:** new `frontend/src/pages/admin/AdminDashboardPage.tsx`; `StatCard` component (new `frontend/src/components/StatCard.tsx`).
- **Depends on:** M3.2.
- **Expected result:** 10 counters rendered from `GET /api/admin/dashboard`; "Failed notifications" links to Screen 7.
- **Acceptance criteria:** skeleton cards while loading; error banner + Retry; no charts/trends (GAP-03/GAP-08); values use `tabular-nums`.
- **Backend API dependencies:** `GET /api/admin/dashboard`.
- **Testing:** render test with a mocked payload (all 10 fields) + error/retry test.

---

## Milestone 5 — Gym listing and details

### M5.1 Gym listing (Screen 3)
- **Objective:** searchable, filterable, paginated directory.
- **Files/folders:** new `frontend/src/pages/admin/AdminGymsPage.tsx`; new `DataTable`, `Pagination`, `StatusBadge` components (or shared equivalents).
- **Depends on:** M3.2.
- **Expected result:** `GET /api/admin/gyms` with debounced `q` (~300 ms), `status`/`tier` filters, server-driven pagination.
- **Acceptance criteria:** any filter change resets `page` to 0; empty state with "Clear filters"; `INVALID_PARAMETER` resets the bad filter; **no sort controls** (GAP-06); row "Open" navigates to `/admin/gyms/{id}`.
- **Backend API dependencies:** `GET /api/admin/gyms`.
- **Testing:** pagination math test (`first`/`last`/`totalPages`), debounce test, filter-reset test, empty + error states.

### M5.2 Gym details (Screen 4) — ∥ after M5.1
- **Objective:** full gym profile, subscription, capacity, owners.
- **Files/folders:** new `frontend/src/pages/admin/AdminGymDetailPage.tsx`; `DetailCard` component.
- **Depends on:** M5.1.
- **Expected result:** `GET /api/admin/gyms/{gymId}` rendered; nullables handled; `remaining`/`writesAllowed` shown; owners table (name-sorted, not paginated).
- **Acceptance criteria:** `404 GYM_NOT_FOUND` → clean not-found state with a back link; skeleton page while loading.
- **Backend API dependencies:** `GET /api/admin/gyms/{gymId}`.
- **Testing:** render with a full payload, a null-heavy payload, and a 404.

---

## Milestone 6 — Subscription management

### M6.1 Subscription actions (Screen 5)
- **Objective:** Activate / Suspend / Reactivate / Update-subscription.
- **Files/folders:** `AdminGymDetailPage.tsx` action toolbar; new `ConfirmDialog` + `FormDialog` (extend `BottomSheet`).
- **Depends on:** M5.2.
- **Expected result:** four calls hitting the endpoints; dialogs for confirm/inputs; success toast; in-place view update from the returned `AdminGymDetail`.
- **Acceptance criteria:** legal transitions enforce UI enable/disable; suspend blocks blank reason; `reason` required iff `status=SUSPENDED` on the update form; `graceEndsAt` enabled only for `PAST_DUE`; error codes (`REASON_REQUIRED`, `INVALID_REASON`, `INVALID_GRACE_PERIOD`, `ILLEGAL_SUBSCRIPTION_TRANSITION`, `CONCURRENT_UPDATE`) each handled; `CONCURRENT_UPDATE` refetches.
- **Backend API dependencies:** `POST …/activate`, `POST …/suspend`, `POST …/reactivate`, `PATCH …/subscription`.
- **Testing:** one test per action (success + representative error); a transition-guard unit test.

---

## Milestone 7 — Audit logs

### M7.1 Audit Logs (Screen 6)
- **Objective:** read-only admin audit trail with filters.
- **Files/folders:** new `frontend/src/pages/admin/AdminAuditPage.tsx`.
- **Depends on:** M3.2.
- **Expected result:** `GET /api/admin/audit` with `gymId`, `action`, `from`, `to` filters + pagination.
- **Acceptance criteria:** `SYSTEM` rows render without email; `gymId: null` rows handled; `details` JSON string parsed defensively (try/catch, fallback to raw); `from <= to` enforced client-side; **no** edit/delete affordances.
- **Backend API dependencies:** `GET /api/admin/audit`.
- **Testing:** render test with `ADMIN` + `SYSTEM` rows and a malformed `details` string; filter-validation test.

---

## Milestone 8 — Notification monitoring

### M8.1 Failed Notifications (Screen 7) ∥
- **Objective:** cross-tenant failure feed.
- **Files/folders:** new `frontend/src/pages/admin/AdminNotificationFailuresPage.tsx`.
- **Depends on:** M3.2.
- **Expected result:** `GET /api/admin/notifications/failures` with `gymId` + `since` filters and pagination.
- **Acceptance criteria:** only `FAILED` rows with `gymName`; empty state "No failed notifications"; **no** type/date-range filter (GAP-05).
- **Backend API dependencies:** `GET /api/admin/notifications/failures`.
- **Testing:** render + empty + error states; `since` filter serialisation.

### M8.2 Gym Notification History (Screen 8) ∥
- **Objective:** per-gym notification log panel inside Gym Details.
- **Files/folders:** panel in `AdminGymDetailPage.tsx`.
- **Depends on:** M5.2.
- **Expected result:** `GET /api/admin/gyms/{gymId}/notifications` with `status` filter + pagination.
- **Acceptance criteria:** only `status` filter exposed; nullable timestamps handled; empty state.
- **Backend API dependencies:** `GET /api/admin/gyms/{gymId}/notifications`.
- **Testing:** render + status-filter test.

### M8.3 Admin Deactivation action (Screen 9)
- **Objective:** deactivate an administrator (irreversible).
- **Files/folders:** new dialog component wired wherever an admin `userId` is known (no directory exists).
- **Depends on:** M3.2 (needs current identity).
- **Expected result:** `POST /api/admin/admins/{userId}/deactivate`; self-deactivation prevented using `user.id` from `GET /api/auth/me`.
- **Acceptance criteria:** confirmation states irreversibility; `409 SELF_DEACTIVATION_FORBIDDEN` prevented in UI and surfaced if returned; `404 ADMIN_NOT_FOUND` shown clearly; success toast on `204`; **no** admin list screen (GAP-02/GAP-07).
- **Backend API dependencies:** `POST /api/admin/admins/{userId}/deactivate`, `GET /api/auth/me`.
- **Testing:** success + self-guard + not-found tests.

---

## Milestone 9 — Error handling and responsive polish

### M9.1 Unified error handling
- **Objective:** every screen branches on `ApiError.code` consistently.
- **Files/folders:** `adminEndpoints.ts` / a small `src/api/adminErrors.ts` mapper; screens.
- **Depends on:** M4–M8.
- **Expected result:** a single code→message/handler map (API guide §9) used everywhere; toasts + field errors consistent; no raw JSON/stack shown.
- **Acceptance criteria:** each error code has defined UX; `403` does not refresh-loop; `503` shows retry without logout.
- **Backend API dependencies:** error envelope `ApiErrorResponse`.
- **Testing:** a table-driven test asserting the mapper for each code.

### M9.2 Responsive + accessibility polish ∥
- **Objective:** desktop/tablet/mobile quality and a11y.
- **Files/folders:** `admin-tokens.css`, screens, components.
- **Depends on:** M4–M8.
- **Expected result:** tables → cards on mobile; filter bar → sheet; skeleton/empty states consistent; focus styles; keyboard operability; contrast verified.
- **Acceptance criteria:** the design-system §7 checklist passes; no horizontal scroll on tables at 390px.
- **Backend API dependencies:** none.
- **Testing:** manual responsive pass at 390 / 768 / 1280 px; keyboard-only pass on login + gym list + dialogs.

---

## Milestone 10 — Testing and deployment

### M10.1 Automated test pass
- **Objective:** meaningful coverage of the new surfaces.
- **Files/folders:** `frontend/src/test/*`, colocated `*.test.tsx`.
- **Depends on:** M4–M9.
- **Expected result:** Vitest suite covering auth, routing, each screen's loading/empty/error, each mutation, and the error mapper.
- **Acceptance criteria:** `npm run test` green; `npm run build` green (type-check included).
- **Backend API dependencies:** none (mocked `fetch`).
- **Testing:** the suite itself.

### M10.2 Deployment verification
- **Objective:** confirm the console deploys and talks to the backend.
- **Files/folders:** `frontend/vercel.json` (SPA rewrite — already present); deployment env `VITE_API_BASE_URL`.
- **Depends on:** M10.1.
- **Expected result:** production build served; SPA routes resolve; admin login works against the deployed backend.
- **Acceptance criteria:** no 404 on deep links; **CORS** origin configured on the backend (GAP-11) or dev run on a default origin (`localhost:5173`); no secrets in the repo.
- **Backend API dependencies:** backend CORS config (`CORS_ORIGINS`) must include the deployed frontend origin.
- **Testing:** post-deploy smoke: login → dashboard → gym list → detail → audit → failures.

---

## Dependency graph

```text
M1.1 → M1.2 → { M2.1, M2.2 }
M2.2 → { M3.1, M3.2 }
M3.2 → { M4.1, M5.1, M7.1, M8.1, M8.3 }
M5.1 → M5.2 → { M6.1, M8.2 }
{ M4.1, M5.2, M6.1, M7.1, M8.1, M8.2, M8.3 } → M9.1, M9.2 → M10.1 → M10.2
```

**Critical path:** M1.1 → M1.2 → M2.2 → M3.2 → M5.1 → M5.2 → M6.1 → M9 → M10.

**Parallelisable:** after M3.2, Dashboard (M4.1), Gym listing (M5.1), Audit logs (M7.1), Failed Notifications (M8.1) and Admin Deactivation (M8.3) can proceed in parallel. M9.1 and M9.2 can also run in parallel.

---

## Cross-cutting completion criteria (apply to every screen)

- Loading (**skeleton**), **empty**, and **error** states defined.
- Every mutation has a **confirmation** (when destructive) and a **success/failure toast**.
- Errors branched on `code`; never a raw stack/JSON.
- No endpoint used outside the API guide §8; `gymId` only ever as the explicit path variable.
- Accessible (keyboard + contrast) and responsive (no desktop-only table at 390px).
- No `[TBD]`/mock endpoints left in admin code; mocked surfaces are explicitly out of scope.
