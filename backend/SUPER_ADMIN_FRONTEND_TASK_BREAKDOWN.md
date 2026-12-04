# GymFlow — Super Admin Frontend Task Breakdown

**Purpose:** a practical, ordered implementation plan for Sumit, with dependencies and completion criteria.
**Companion docs:** [`SUPER_ADMIN_FRONTEND_HANDOVER.md`](file:///c:/Users/avika/Downloads/backend/backend/SUPER_ADMIN_FRONTEND_HANDOVER.md) · [`SUPER_ADMIN_FRONTEND_API_MAPPING.md`](file:///c:/Users/avika/Downloads/backend/backend/SUPER_ADMIN_FRONTEND_API_MAPPING.md) · [`SUPER_ADMIN_FRONTEND_GAP_REPORT.md`](file:///c:/Users/avika/Downloads/backend/backend/SUPER_ADMIN_FRONTEND_GAP_REPORT.md)

> Terminology: **T#** = task, **D#** = dependency. Each task lists *Deliverable*, *Depends on*, *Done when*. "API" references are the exact endpoints in the mapping doc.

> **Repo note (verified):** the Super Admin console is added to the **existing** `frontend/` app (Vite 6 + React 18 + TypeScript 5.6 + `react-router-dom` 6 + `lucide-react` + Vitest). Reuse its HTTP client/token layer (`src/api/client.ts`), its `authApi` (`src/api/endpoints.ts`), its shared types (`src/types/api.ts`), and its design tokens (`src/styles/tokens.css` + `global.css`). These tasks are **additive**, not a greenfield build. See HANDOVER §7 "Reuse map".

---

## Phase 0 — Foundations

### T1. Extend the existing frontend: admin API module, DTO types, theme reuse
- **Deliverable:** extend the existing `frontend/` app — add an `adminApi` module that wraps the existing `apiRequest` client, add admin DTO types (HANDOVER §7.3) in a new `types/admin.ts`, and reuse `tokenStorage`, the `VITE_API_BASE_URL` convention, `tokens.css` and `global.css`. No new project or toolchain is needed (`frontend/` already has Vite + React + TS + router + Vitest).
- **Depends on:** —
- **Done when:** the app builds; a call to the backend succeeds against `VITE_API_BASE_URL`; admin DTO types compile and mirror `AdminDtos`/`AuthDtos` exactly; error normalization returns `ApiError { status, code, message, requestId, details[] }` through the existing client.

### T2. Authentication, token storage, refresh, protected routes
- **Deliverable:** reuse `frontend/src/api/client.ts` (`tokenStorage`, single-flight refresh) and the `AuthProvider`/`RequireAuth` pattern; add a SUPER_ADMIN role check (and widen `UserRole` to include `SUPER_ADMIN`). Concretely: Super Admin login screen; auth store (`accessToken`, `refreshToken`, `currentUser`); `POST /api/auth/login` integration; silent `POST /api/auth/refresh` interceptor (single-flight, replay-once) — extended so admin 401 codes (`ACCOUNT_DISABLED`/`ACCOUNT_ROLE_CHANGED`/`TOKEN_REVOKED`) force re-login; logout (`POST /api/auth/logout` + clear); `ProtectedAdminRoute` guard; self-identity via `GET /api/auth/me`.
- **Depends on:** T1.
- **Done when:** a SUPER_ADMIN can log in and reach a guarded placeholder; a non-admin login is rejected by the console; unauthenticated deep-links redirect to `/login` with `returnTo`; an expired access token is transparently refreshed once; a failed/refused refresh forces re-login; logout clears state and returns to login.

### T3. App shell (sidebar + top bar + routing)
- **Deliverable:** reuse the layout pattern from `frontend/src/components/AppShell.tsx` and the existing tokens to build an `AdminShell`: responsive shell with sidebar (Dashboard, Gyms, Audit History, Failed Notifications — **no Admins list**), top bar (title/breadcrumb + admin menu + Logout), and the route table from HANDOVER §7.2.
- **Depends on:** T2.
- **Done when:** all six routes render; sidebar highlights the active route; Logout works; the shell is responsive (collapsible/drawer on tablet/mobile).

---

## Phase 1 — Read screens

### T4. Dashboard
- **Deliverable:** `GET /api/admin/dashboard` integration; statistic cards (all 10 counters); loading skeleton, error+retry.
- **Depends on:** T3.
- **Done when:** cards render the API values; `failedNotifications` links to the failure feed; error state recovers on retry.

### T5. Gym list — search, filters, pagination
- **Deliverable:** `GET /api/admin/gyms` table with `q` (debounced), `status`/`tier` filters, server-driven pagination (`PageResponse`), and loading/empty/error states.
- **Depends on:** T3.
- **Done when:** search/filters reset to `page=0`; pagination shows correct `totalElements`/`first`/`last`; a bad filter value surfaces a friendly message; row click navigates to Gym Details.

### T6. Gym details
- **Deliverable:** `GET /api/admin/gyms/{gymId}` header/summary (profile, subscription, capacity, `writesAllowed`, owners) with loading/`404` states; plus a per-gym **notification history** panel using `GET /api/admin/gyms/{gymId}/notifications`.
- **Depends on:** T5.
- **Done when:** all `AdminGymDetail` fields render (nullables handled); `remaining`/`writesAllowed` displayed; owners list shown; unknown gym shows a clean not-found state; notification history paginates and filters by `status`.

---

## Phase 2 — Mutations

### T7. Subscription actions
- **Deliverable:** Activate, Suspend (mandatory reason), Reactivate, and Update-subscription (status/tier/grace/reason) modals calling the four endpoints; confirmations for destructive actions; success toasts; error handling for `REASON_REQUIRED`, `INVALID_REASON`, `INVALID_GRACE_PERIOD`, `ILLEGAL_SUBSCRIPTION_TRANSITION`, `CONCURRENT_UPDATE`.
- **Depends on:** T6.
- **Done when:** each action updates the detail view from the returned `AdminGymDetail`; illegal transitions are disabled/blocked with a clear message; suspend cannot submit a blank reason; `CONCURRENT_UPDATE` refetches the gym; Dashboard and Gym list reflect the change after navigation/refetch.

### T8. Audit history
- **Deliverable:** `GET /api/admin/audit` read-only table with filters (`gymId`, `action`, `from`, `to`) and pagination; parse+render `details` JSON string safely.
- **Depends on:** T3.
- **Done when:** rows show actor/action/gym/reason/timestamp; `SYSTEM` actor renders without an email; malformed `details` does not crash the row; **no** edit/delete affordances exist.

### T9. Failed notifications (global + per-gym)
- **Deliverable:** `GET /api/admin/notifications/failures` table (filter by gym + `since`) and the per-gym view from T6; loading/empty/error states.
- **Depends on:** T3 (global), T6 (per-gym).
- **Done when:** only `FAILED` rows appear globally with `gymName`; `since` and `gymId` filters work; per-gym view is scoped and filterable by `status`.

### T10. Admin deactivation
- **Deliverable:** deactivation dialog calling `POST /api/admin/admins/{userId}/deactivate`; **self-deactivation disabled** using `GET /api/auth/me` `user.id`; irreversible-action messaging; handling of `SELF_DEACTIVATION_FORBIDDEN` and `404 ADMIN_NOT_FOUND`.
- **Depends on:** T2 (needs current identity), T3.
- **Done when:** the current admin's own row/action is disabled; confirmation clearly states irreversibility (no reactivate/create API); success shows a `204`-based toast; backend `409`/`404` are surfaced correctly. *(Note: there is no admin list API — see Gap Report GAP-02; wire this to whatever admin entry point you expose.)*

---

## Phase 3 — Quality

### T11. Responsive + full integration/acceptance pass
- **Deliverable:** responsive polish for desktop/tablet/mobile; end-to-end pass of the acceptance matrix (HANDOVER §9); consistent UX states across all screens.
- **Depends on:** T4–T10.
- **Done when:** the acceptance checklist passes; tables degrade gracefully on mobile; toasts/skeletons/empty states are consistent; no console errors; no `[TBD]`/mock endpoints remain.

---

## Dependency graph (condensed)

```text
T1 → T2 → T3 → { T4, T5, T8, T9(global) }
                T5 → T6 → { T7, T9(per-gym) }
                T2 → T10
                T4,T5,T6,T7,T8,T9,T10 → T11
```

**Critical path:** T1 → T2 → T3 → T5 → T6 → T7 → T11.

## Cross-cutting completion criteria (apply to every screen)

- Every list/card defines **loading**, **empty**, and **error** states.
- Every mutating action has a **confirmation** and a **success/failure toast**.
- Every error is branched on `code` and never shown as a raw stack/JSON blob.
- No screen calls an endpoint outside the mapping doc; no implicit gym id is ever sent.
