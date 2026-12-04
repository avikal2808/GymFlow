# GymFlow — Super Admin Frontend Handover (for Sumit)

**Audience:** Sumit (frontend developer building the GymFlow Super Admin console).
**Status:** Documentation only. No frontend code was written and no backend code was changed while producing this package.
**Backend source of truth:** [`SUPER_ADMIN_API_CONTRACT.md`](file:///c:/Users/avika/Downloads/backend/backend/SUPER_ADMIN_API_CONTRACT.md) (verified against `web/AdminController.java`, `web/dto/AdminDtos.java`, the admin services and `GlobalExceptionHandler`).

> Read this document first, then the three companion documents:
> - [`SUPER_ADMIN_FRONTEND_API_MAPPING.md`](file:///c:/Users/avika/Downloads/backend/backend/SUPER_ADMIN_FRONTEND_API_MAPPING.md) — exact endpoint ↔ screen mapping with request/response examples.
> - [`SUPER_ADMIN_FRONTEND_TASK_BREAKDOWN.md`](file:///c:/Users/avika/Downloads/backend/backend/SUPER_ADMIN_FRONTEND_TASK_BREAKDOWN.md) — ordered tasks, dependencies, completion criteria.
> - [`SUPER_ADMIN_FRONTEND_GAP_REPORT.md`](file:///c:/Users/avika/Downloads/backend/backend/SUPER_ADMIN_FRONTEND_GAP_REPORT.md) — integration gaps and unsupported features.

---

## 0. Read this before you start (important)

This Git repository (`c:\Users\avika\Downloads\backend`) contains a Spring Boot backend under `backend/` **and an existing frontend application under `frontend/`** — Vite 6 + React 18 + TypeScript 5.6 + `react-router-dom` 6, icons via `lucide-react`, tests via Vitest + jsdom + Testing Library. That frontend is the **gym-owner/staff** app. The Super Admin console is a **new surface you add to this existing project** — it is **not** a greenfield build, and there **is** a design system to reuse (see the **Gap Report**, GAP-01, and §7 "Reuse map").

Consequences you must plan around:

1. **Build on the existing app, don't start from scratch.** Reuse the HTTP client and token/refresh machinery (`frontend/src/api/client.ts`), the shared auth calls (`frontend/src/api/endpoints.ts`), the design tokens and utility CSS (`frontend/src/styles/`), the auth context / route-guard pattern (`frontend/src/context/AuthContext.tsx`, `App.tsx`) and the Vitest setup. Add a guarded `/admin` route tree plus an `adminApi` module. §7 "Reuse map" lists exactly what is reusable; §6 describes the Super Admin–specific UI on top of the existing design tokens.
2. **Only the Super Admin screens are in scope.** The gym-owner/staff application (members, plans, payments, CSV, wallet) is a *separate* surface described in [`docs/FRONTEND_HANDOFF_GUIDE.md`](file:///c:/Users/avika/Downloads/backend/backend/docs/FRONTEND_HANDOFF_GUIDE.md) and is **out of scope** for this handover.
3. **Some conventions already exist in documentation** and should be reused for consistency: bundler env var `VITE_API_BASE_URL`, token storage of `accessToken` + `refreshToken`, and parsing `ApiErrorResponse.code` for UX. These come from `docs/FRONTEND_HANDOFF_GUIDE.md` §3.
4. **A Super Admin token only works on `/api/admin/**`.** It has no `gid` claim, so it is rejected by the ordinary gym API. Build the console against `/api/admin/**` exclusively (plus the shared `/api/auth/**` endpoints).

---

## 1. Authentication model (verified)

The Super Admin console uses the **same** auth service as the gym app; the difference is the role and the API surface.

### 1.1 Endpoints

| Method | Path | Body | Success | Notes |
|---|---|---|---|---|
| `POST` | `/api/auth/login` | `{ email, password }` | `200 AuthResponse` | Public |
| `POST` | `/api/auth/refresh` | `{ refreshToken }` | `200 AuthResponse` | Public; **rotates** the refresh token |
| `POST` | `/api/auth/logout` | `{ refreshToken }` | `204` | Public |
| `GET` | `/api/auth/me` | — | `200 { user, gym }` | Requires a valid token |
| `POST` | `/api/auth/change-password` | `{ currentPassword, newPassword }` | `204` | Requires a valid token |

**`AuthResponse`** (from `web/dto/AuthDtos.java`):

```json
{
  "accessToken": "eyJ...",
  "refreshToken": "8Kd3...",
  "tokenType": "Bearer",
  "expiresIn": 1800,
  "user": { "id": "uuid", "name": "Root Admin", "email": "root@example.com", "role": "SUPER_ADMIN" },
  "gym": null
}
```

For a **Super Admin**, `gym` is `null` (the account has no tenant). `expiresIn` is seconds (default access TTL `30m`; refresh TTL `30d`, both configurable via `JWT_ACCESS_TTL` / `JWT_REFRESH_TTL`).

### 1.2 Login token flow

1. `POST /api/auth/login` with email + password.
2. On success (`200`) read `accessToken`, `refreshToken`, `expiresIn`, and `user.role`.
3. **Role validation (defence in depth, not a substitute for backend authz):** if `user.role !== "SUPER_ADMIN"`, treat as unauthorized *in this console*, discard the tokens, and show "This console is for platform administrators only." (The backend will already return `403 FORBIDDEN` on `/api/admin/**` for non-admins — see §1.4.)
4. Store tokens (see §1.3), then load the console.

### 1.3 Token storage & attachment

- Store `accessToken` and `refreshToken` (the documented convention is client storage of both; a memory + `sessionStorage`/`localStorage` strategy is a frontend decision — **never** hardcode or commit secrets).
- Attach on every admin request: `Authorization: Bearer <accessToken>`.
- The backend is **stateless**; there is no server session. Logout is client-side token disposal **plus** a best-effort `POST /api/auth/logout` with the refresh token.

### 1.4 How `401` / `403` are produced (verified)

`/api/admin/**` runs a dedicated security chain (`SecurityConfig.adminApiFilterChain`, `@Order(2)`) with a per-request `AdminAccessGuard`. Outcomes:

| HTTP | `code` | Cause |
|---|---|---|
| `401` | `UNAUTHENTICATED` | Missing/invalid token, or admin account deleted |
| `401` | `ACCOUNT_DISABLED` | Admin account is inactive |
| `401` | `ACCOUNT_ROLE_CHANGED` | Account no longer `SUPER_ADMIN` |
| `401` | `TOKEN_REVOKED` | Token generation (`atv`) advanced (recovery/deactivation) |
| `403` | `FORBIDDEN` | Valid **non-admin** token (OWNER/STAFF) |
| `503` | `AUTH_UNAVAILABLE` | Transient DB failure during the admin re-check (retry) |

All of the above use the same error envelope (§2). **Frontend handling:** on any `401`, attempt a single silent `POST /api/auth/refresh`; if refresh succeeds, replay the original request once. If refresh fails (`401 INVALID_REFRESH_TOKEN` / `REFRESH_TOKEN_EXPIRED` / `ACCOUNT_DISABLED`) or a second `401` occurs, clear tokens and route to the login screen. On `403`, show a "not authorized" state (do **not** loop refresh).

### 1.5 Refresh, logout, expiry

- **Refresh is supported.** `POST /api/auth/refresh` exchanges a valid refresh token for a new access **and** a new refresh token (rotation). The old refresh token is revoked on use, so persist the new pair atomically.
- **Expired access token:** the backend returns `401 UNAUTHENTICATED`; trigger the silent-refresh flow (§1.4).
- **Revoked/invalidated access token:** a disabled or recovered admin's old token returns `401 ACCOUNT_DISABLED` / `TOKEN_REVOKED`; the refresh flow will also fail, so force re-login.
- **Logout:** call `POST /api/auth/logout` with the current refresh token, then clear all stored tokens and redirect to login.

> The backend remains the authority. Never rely on a frontend role check to protect data — the console UI may hide actions, but every call is independently authorized server-side.

---

## 2. Error envelope & pagination (verified)

**Error envelope** (identical for MVC and filter-level errors):

```json
{
  "timestamp": "2026-12-04T09:15:30.123Z",
  "status": 400,
  "code": "REASON_REQUIRED",
  "message": "A suspension reason is required when suspending a gym",
  "path": "/api/admin/gyms/1f2e.../suspend",
  "requestId": "a1b2c3d4-...",
  "details": []
}
```

- `details` is `[]` unless the failure is a Bean-Validation error, where it is `[{ "field": "...", "message": "..." }]` (code `VALIDATION_FAILED`). Map `details[].field` onto form inputs.
- Always branch UX on `code`, and show `message` as the human-readable fallback. Surface `requestId` in error toasts for support.

**Pagination envelope** `PageResponse<T>`:

```json
{ "content": [ ... ], "page": 0, "size": 20, "totalElements": 42, "totalPages": 3, "first": true, "last": false }
```

- `page` is **zero-based** (default `0`); `size` default `20`, **max `100`**; server returns `400 INVALID_PAGE` / `INVALID_PAGE_SIZE` outside the bounds.
- List endpoints are sorted **newest-first** server-side (`createdAt desc`). There is **no user-selectable sort parameter** anywhere in the admin API (see Gap Report GAP-06).

---

## 3. Base URL, CORS & environment

- **Backend base URL:** read from `import.meta.env.VITE_API_BASE_URL` (documented convention). Local default `http://localhost:8080`.
- **Admin API base path:** `/api/admin`. **Auth base path:** `/api/auth`.
- **CORS (verified, `application.yml` + `SecurityConfig`):** default allowed origins are `http://localhost:5173`, `http://127.0.0.1:5173`, `http://localhost:3000`. Run the admin dev server on one of these, or ask the backend owner to add your origin to `CORS_ORIGINS` (a backend deployment setting — **not** something to change yourself).
- **Allowed headers include** `Authorization`, `Content-Type`, `X-Request-Id`. `X-Request-Id` is echoed back (useful for tracing).
- **Swagger/OpenAPI is disabled.** The contract and mapping documents are the reference.

---

## 4. Screen-by-screen specification

Only screens backed by an existing endpoint are specified. Screens/actions with no API are called out explicitly.

### 4.1 Super Admin Login

- **Uses:** `POST /api/auth/login`, `GET /api/auth/me`.
- **Layout:** centered card, product name "GymFlow — Platform Administration", email + password fields, submit button, inline error area.
- **Flow:** submit → on `200`, validate `user.role === "SUPER_ADMIN"` → store tokens → redirect to Dashboard. On non-admin role, show "not an administrator" and discard tokens.
- **Errors to handle:** `400 VALIDATION_FAILED` (map `details[].field`), `401 INVALID_CREDENTIALS` ("Incorrect email or password"), `401 ACCOUNT_DISABLED` ("This account has been disabled"), network failure.
- **Unauthorized access (deep link):** if an unauthenticated user opens any admin route, redirect to Login preserving the intended path.

### 4.2 Super Admin Dashboard

- **Uses:** `GET /api/admin/dashboard` (one call, no params).
- **Cards (all fields verified):** `totalGyms`; a status breakdown `trialGyms` / `activeGyms` / `pastDueGyms` / `suspendedGyms` / `cancelledGyms`; `totalMembers`; `totalUsers` (**includes SUPER_ADMIN accounts**); `totalNotifications`; `failedNotifications`.
- **Recommended extra affordance:** a "View failed notifications" shortcut that routes to §4.7 (the API supports it).
- **Recent activity: NOT available.** There is no recent-activity field or endpoint on the dashboard and no general admin activity feed. Do **not** build one. (See Gap Report GAP-03.)
- **States:** skeleton cards while loading; error banner with retry on failure; the counters are absolute (no empty state needed).

### 4.3 Gym Management (list)

- **Uses:** `GET /api/admin/gyms` with `page`, `size`, `q`, `status`, `tier`.
- **Columns (from `AdminGymSummary`):** name, owner name, city, tier, subscription status, active-member limit, created date; row action "Open" → Gym Details.
- **Search:** single text input bound to `q` (matches gym name, owner name, city, email; case-insensitive substring). Debounce ~300 ms; reset `page` to `0` on change.
- **Filters:** `status` (`TRIAL|ACTIVE|PAST_DUE|SUSPENDED|CANCELLED`) and `tier` (`STARTER|PRO`) dropdowns; "Clear".
- **Pagination:** server-driven using the `PageResponse` fields (`first`/`last`, `totalPages`); **no sort control** (fixed newest-first).
- **States:** loading skeleton rows; empty state ("No gyms match your filters"); error state with retry. A `400 INVALID_PARAMETER` on a query value indicates a bad enum value — surface a friendly message.

### 4.4 Gym Details

- **Uses:** `GET /api/admin/gyms/{gymId}` and `GET /api/admin/gyms/{gymId}/notifications`.
- **Shown (from `AdminGymDetail`):** profile (name, ownerName, phone, email, address, city, whatsappNumber, whatsappConnected, createdAt); subscription (subscriptionStatus, tier, activeMemberLimit, trialEndsAt, graceEndsAt, suspensionReason, suspendedAt, `writesAllowed`); capacity (`activeMembers`, `remaining`); and the `owners[]` list (id, name, email, role, active, lastLoginAt).
- **Notification history:** paginated table from §4.7-b using the same gym id, with a `status` filter. Fields: type, templateName, status, cost, sentAt, deliveredAt, readAt, errorMessage, createdAt.
- **Available administrative actions:** Activate / Suspend / Reactivate / Update subscription (all from §4.5). Render action buttons based on current `subscriptionStatus` and the transition rules (§4.5); `writesAllowed === false` is a strong visual cue that the gym is blocked but does **not** by itself disable admin actions.
- **Errors:** `404 GYM_NOT_FOUND` → "Gym not found" empty state; back to list.

### 4.5 Subscription Management

- **Uses:** `POST /api/admin/gyms/{gymId}/activate`, `POST /api/admin/gyms/{gymId}/suspend`, `POST /api/admin/gyms/{gymId}/reactivate`, `PATCH /api/admin/gyms/{gymId}/subscription`.
- **Actions & confirmations:**
  - **Activate** → confirm ("Move this gym to ACTIVE?") → `POST .../activate`.
  - **Suspend** → modal with a **mandatory** `reason` (≤ 500 chars; block submit when blank) → `POST .../suspend` `{ reason }`. Handle `400 REASON_REQUIRED`.
  - **Reactivate** → confirm → `POST .../reactivate`.
  - **Update subscription** → modal with optional `status`, `tier`, `graceEndsAt` (datetime), and a `reason` that is **required iff** `status = SUSPENDED` → `PATCH .../subscription`.
- **Success:** the endpoints return the updated `AdminGymDetail`; update the view in place and show a success toast.
- **Error handling:** `409 ILLEGAL_SUBSCRIPTION_TRANSITION` → explain the move is not allowed from the current state; `400 INVALID_REASON` (reason for a non-suspend target), `400 INVALID_GRACE_PERIOD` (grace only valid while `PAST_DUE`, must be future and after `trialEndsAt`), `400 VALIDATION_FAILED`, `409 CONCURRENT_UPDATE` (reload and retry), `404 GYM_NOT_FOUND`.
- **Legal transitions (server-enforced):** `TRIAL → {ACTIVE, SUSPENDED}`; `ACTIVE → {PAST_DUE, SUSPENDED, CANCELLED}`; `PAST_DUE → {ACTIVE, SUSPENDED, CANCELLED}`; `SUSPENDED → {ACTIVE, CANCELLED}`; `CANCELLED` is terminal. Use these to disable illegal options in the UI, but expect the server to be the final gate.

### 4.6 Audit History

- **Uses:** `GET /api/admin/audit` with `page`, `size`, `gymId`, `action`, `from`, `to`.
- **Columns (from `AdminAuditEntry`):** timestamp (`createdAt`), actor (`actorType` + `actorEmail`/`actorUserId`), `action`, target `gymId`, `reason`, and `details`.
- **`details` is a JSON object serialized as a string** (e.g. `"{\"previousStatus\":\"ACTIVE\",\"newStatus\":\"SUSPENDED\"}"`). Parse it client-side when you want structured fields; render gracefully if it is not parseable.
- **Filters:** target gym (UUID — ideally a picker/search backed by §4.3), action (exact code), and `from`/`to` **dates** (`YYYY-MM-DD`, `from` inclusive at start of day in `APP_TIMEZONE`, `to` inclusive whole day).
- **Read-only:** there is **no** edit or delete. A `PATCH`/`DELETE` to this path returns `405 METHOD_NOT_ALLOWED`. Do not render mutate actions.
- **Note:** audit rows carry `gymId` (a UUID) but **not** a gym name; resolve names via the gym list/detail if needed (Gap Report GAP-04).

### 4.7 Failed Notifications

- **Global feed:** `GET /api/admin/notifications/failures` with `page`, `size`, `gymId`, `since` (ISO instant). Returns `PageResponse<AdminNotificationEntry>`: id, gymId, **gymName**, memberId, type, status (always `FAILED`), errorMessage, cost, sentAt, createdAt.
- **Per-gym history:** `GET /api/admin/gyms/{gymId}/notifications` with `page`, `size`, `status` (`PENDING|SENT|DELIVERED|READ|FAILED`). Returns `PageResponse<NotificationResponse>` (id, memberId, membershipId, type, templateName, status, providerMessageId, errorMessage, cost, sentAt, deliveredAt, readAt, createdAt). `404 GYM_NOT_FOUND` for an unknown gym.
- **Filters:** the global feed filters by gym and "since"; the per-gym view filters by status. There is **no** filter by notification type/date-range on these endpoints (contract-exact behaviour).
- **States:** loading skeleton; empty state ("No failed notifications"); error state.

### 4.8 Admin Account Management

- **List admin accounts: NOT supported.** There is no endpoint that lists, searches, or reads administrator accounts.
- **Deactivate:** `POST /api/admin/admins/{userId}/deactivate` (no body) → `204`.
- **Self-deactivation prevention (UI):** the currently signed-in admin's id is available from `GET /api/auth/me` → `user.id` (also from the login response). Disable the "Deactivate" action for that id and label it "This is your own account". The backend enforces this too (`409 SELF_DEACTIVATION_FORBIDDEN`).
- **Target validation:** the target must be an existing `SUPER_ADMIN`; any other or unknown id returns `404 ADMIN_NOT_FOUND` (owners/staff are intentionally not revealed).
- **Irreversibility message:** because there is **no** "reactivate admin" or "create admin" API, the confirmation modal must state clearly that deactivation is **irreversible through this API**; the account is disabled, its refresh tokens are revoked and its existing access tokens are invalidated immediately. Account provisioning/recovery happens out-of-band (operator job), not via the console.
- **After success:** if the console somehow deactivated the current account it would be logged out immediately (it cannot, due to the self-check); otherwise just refresh the affected row if you have one.

---

## 5. Authentication & authorization — implementation rules

1. **Obtain token:** `POST /api/auth/login`; require `user.role === "SUPER_ADMIN"` to proceed in this console.
2. **Store:** persist `accessToken` + `refreshToken`; never persist a password.
3. **Attach:** `Authorization: Bearer <accessToken>` on every `/api/admin/**` and `/api/auth/me` call.
4. **Expired/revoked:** one silent `POST /api/auth/refresh`; replay once on success; otherwise clear and redirect to Login.
5. **`401`:** run the silent-refresh flow. **`403`:** show "not authorized", do not refresh-loop.
6. **Role verification:** the console checks `user.role` for UX only; the backend independently enforces `ROLE_SUPER_ADMIN` plus active account plus `atv` generation via `AdminAccessGuard`.
7. **Logout:** `POST /api/auth/logout` + clear all tokens.
8. **Refresh support:** yes (rotating). Persist the rotated pair atomically.
9. **Never** store credentials, JWTs, or the refresh token in source control, logs, or analytics.

---

## 6. UI/UX & design specification

> The existing frontend already defines the GymFlow design tokens (`frontend/src/styles/tokens.css`) and utility classes (`frontend/src/styles/global.css`). **Reuse them** for visual consistency; this section specifies the Super Admin layout and components in terms of those tokens. Add any new token (e.g. an admin accent) to the same theme module rather than inventing a parallel one.

### 6.1 Layout

- **App shell:** fixed **left sidebar** navigation + **top bar** + scrollable content region.
- **Sidebar items (only what the API supports):** Dashboard · Gyms · Audit History · Failed Notifications. (No "Admins" list item — see §4.8.) Footer of sidebar: signed-in admin's name + email.
- **Top bar:** page title/breadcrumb (left), admin menu with **Logout** (right); optionally a global "back to gyms" quick action.
- **Responsive:** desktop (≥1200px) persistent sidebar; tablet (768–1199px) collapsible sidebar (icon rail or drawer); mobile (<768px) top bar with hamburger → drawer overlay, content full-width, tables become card/stacked rows with a horizontal-scroll fallback.

### 6.2 Components

- **Statistic cards** (Dashboard): label, big value, subtle status accent, optional delta-free icon; equal-height grid, 4-up desktop / 2-up tablet / 1-up mobile.
- **Data tables** (Gyms, Audit, Notifications): sticky header, zebra or hairline row separation, status **badges**, right-aligned numeric/cost columns, row hover, empty + loading (skeleton) + error variants, and a footer pagination control (page size selector + prev/next + "showing X–Y of N").
- **Search & filters bar:** text search + selects + "Clear all", debounced, always resets pagination.
- **Modals:** used for all mutations; a `ConfirmDialog` for simple actions (Activate/Reactivate/Deactivate) and a `FormDialog` for Suspend / Update subscription. Destructive actions (Suspend, Deactivate) use a danger-styled primary button and, where the API has a reason, a required field.
- **Toasts:** success (green) and error (red) with the backend `message` + `code`; include `requestId` in an expandable detail.
- **Status badges:** map enum strings to a consistent palette — `ACTIVE` green, `TRIAL` blue, `PAST_DUE` amber, `SUSPENDED` red, `CANCELLED` neutral/grey; notification statuses `SENT/DELIVERED/READ` positive, `PENDING` neutral, `FAILED` red.
- **Empty/loading/error states:** every list and card area must define all three; never show a spinner forever — bound it with an error fallback.

### 6.3 Visual language

- Consistent spacing scale, 8px-based; medium-radius cards; subtle borders; low-elevation shadows; one accent colour; accessible contrast (WCAG AA) for text and status colours; focus-visible states on all interactive elements; keyboard-operable modals (focus trap + Esc).

---

## 7. Frontend architecture recommendation

> Extend the **existing** `frontend/` app rather than creating a new project. It already uses Vite 6, React 18, TypeScript 5.6, `react-router-dom` 6, `lucide-react` and Vitest — reuse those; avoid adding new libraries unless a screen genuinely needs one. The recommended shape is a guarded `/admin` route tree inside the existing app so the Super Admin console and the owner/staff app share one build, one design system and one auth/token layer.

### 7.0 Reuse map (verified against `frontend/src`)

Reuse these as-is; only extend where noted.

| Existing asset | Path | Reuse for the admin console |
|---|---|---|
| HTTP client + error normalization | `src/api/client.ts` | `apiRequest<T>()`, `ApiError { status, code, details }`, `parseError` → wrap admin endpoints with the same client |
| Token storage + silent refresh | `src/api/client.ts` | `tokenStorage` (`getAccessToken`/`getRefreshToken`/`setTokens`/`clear`), single-flight `refreshAccessToken()`, `setUnauthorizedListener()` |
| Auth API calls | `src/api/endpoints.ts` | `authApi` (`login`/`refresh`/`logout`/`me`/`changePassword`) and the `toQuery()` helper — use directly |
| Shared types | `src/types/api.ts` | `PageResponse<T>`, `ApiErrorResponse`, `AuthResponse`, `MeResponse`, `SubscriptionStatus`, `GymTier`, `NotificationStatus` |
| Design tokens | `src/styles/tokens.css` | colour/spacing/radius/shadow/motion/typography variables |
| Utility classes | `src/styles/global.css` | `.card`, `.btn`, `.input`, `.field`, `.banner-error`, `.t-*` type scale, `.tabular-nums` |
| Auth context + guard pattern | `src/context/AuthContext.tsx`, `App.tsx` | `AuthProvider`/`useAuth` and the `RequireAuth` redirect pattern |
| App shell pattern | `src/components/AppShell.tsx` | sidebar + responsive layout pattern (build an `AdminShell` with admin nav items) |
| Test setup | `src/test/setup.ts`, `vite.config.ts` (`test`) | Vitest + jsdom + Testing Library configuration |
| Build/deploy | `vite.config.ts` (port 5173), `vercel.json` | dev server already on a CORS-allowed origin; SPA rewrite already present |

**Extend (do not duplicate):**
- `src/types/api.ts` → add `'SUPER_ADMIN'` to `UserRole`; allow `gym` to be `null` for admins (`AuthResponse`/`MeResponse`).
- `src/api/client.ts` → the current 401 branch auto-refreshes only on `TOKEN_INVALID`/`UNAUTHENTICATED`. Admin `401`s use `ACCOUNT_DISABLED`, `ACCOUNT_ROLE_CHANGED`, `TOKEN_REVOKED`; those must **force re-login** (clear tokens → `/login`), not loop refresh.
- `src/api/endpoints.ts` → add a new `adminApi` module (see §7.3); do not modify `authApi`.

### 7.1 Suggested structure (additive to the existing `src/`)

```text
src/
  api/
    client.ts           # EXISTING — reuse; extend 401 handling for admin codes
    endpoints.ts        # EXISTING — reuse authApi; ADD the adminApi object here or in api/admin.ts
    admin.ts            # NEW — admin endpoints wrapper (uses apiRequest)
  types/
    api.ts              # EXISTING — extend UserRole, make gym nullable
    admin.ts            # NEW — admin DTO interfaces (§7.3)
  context/
    AuthContext.tsx     # EXISTING — reuse; add SUPER_ADMIN role handling
  components/
    AppShell.tsx        # EXISTING — owner/staff shell (unchanged)
    AdminShell.tsx      # NEW — admin sidebar/top bar (same tokens)
    ui/                 # NEW (optional) — Table, Modal, Toast, Badge, Pagination, Skeleton, EmptyState
  pages/
    admin/              # NEW — SuperAdminLogin, Dashboard, GymList, GymDetail, Audit, FailedNotifications
  styles/               # EXISTING — tokens.css + global.css reused
  app/                  # NEW — AdminRoutes.tsx + ProtectedAdminRoute.tsx (mirror the RequireAuth pattern)
```


### 7.2 Routes

| Path | Screen | Guard |
|---|---|---|
| `/login` | Super Admin Login | public (redirect to `/` if already authed) |
| `/` | Dashboard | `ProtectedAdminRoute` |
| `/gyms` | Gym Management | `ProtectedAdminRoute` |
| `/gyms/:gymId` | Gym Details | `ProtectedAdminRoute` |
| `/audit` | Audit History | `ProtectedAdminRoute` |
| `/notifications/failures` | Failed Notifications | `ProtectedAdminRoute` |

`ProtectedAdminRoute`: requires a stored access token; on `401` runs the refresh flow; on unrecoverable auth failure redirects to `/login` with `returnTo`.

### 7.3 API service layer & TypeScript interfaces

Centralize the HTTP client (base URL from env, `Authorization` header injection, `401` refresh interceptor, error-envelope normalization → throw a typed `ApiError { status, code, message, requestId, details[] }`).

```ts
// ---- enums (string unions) ----
export type SubscriptionStatus = 'TRIAL' | 'ACTIVE' | 'PAST_DUE' | 'SUSPENDED' | 'CANCELLED';
export type GymTier = 'STARTER' | 'PRO';
export type NotificationStatus = 'PENDING' | 'SENT' | 'DELIVERED' | 'READ' | 'FAILED';
export type AuditActorType = 'ADMIN' | 'SYSTEM';

// ---- shared envelope ----
export interface PageResponse<T> {
  content: T[]; page: number; size: number;
  totalElements: number; totalPages: number; first: boolean; last: boolean;
}
export interface ApiError {
  timestamp: string; status: number; code: string; message: string;
  path: string; requestId: string | null;
  details: { field: string; message: string }[];
}

// ---- auth ----
export interface UserSummary { id: string; name: string; email: string; role: string; }
export interface GymSummary { id: string; name: string; tier: string; subscriptionStatus: string; }
export interface AuthResponse {
  accessToken: string; refreshToken: string; tokenType: string; expiresIn: number;
  user: UserSummary; gym: GymSummary | null;
}
export interface MeResponse { user: UserSummary; gym: GymSummary | null; }

// ---- admin: dashboard ----
export interface AdminDashboardResponse {
  totalGyms: number; trialGyms: number; activeGyms: number; pastDueGyms: number;
  suspendedGyms: number; cancelledGyms: number; totalMembers: number; totalUsers: number;
  totalNotifications: number; failedNotifications: number;
}

// ---- admin: gyms ----
export interface AdminGymSummary {
  id: string; name: string; ownerName: string; city: string; tier: GymTier;
  activeMemberLimit: number; subscriptionStatus: SubscriptionStatus;
  trialEndsAt: string | null; graceEndsAt: string | null;
  suspensionReason: string | null; suspendedAt: string | null; createdAt: string;
}
export interface AdminGymOwner {
  id: string; name: string; email: string; role: string; active: boolean; lastLoginAt: string | null;
}
export interface AdminGymDetail {
  id: string; name: string; ownerName: string; phone: string | null; email: string | null;
  address: string | null; city: string | null; tier: GymTier; activeMemberLimit: number;
  activeMembers: number; remaining: number; subscriptionStatus: SubscriptionStatus;
  trialEndsAt: string | null; graceEndsAt: string | null; writesAllowed: boolean;
  suspensionReason: string | null; suspendedAt: string | null;
  whatsappNumber: string | null; whatsappConnected: boolean; createdAt: string;
  owners: AdminGymOwner[];
}
export interface SuspendGymRequest { reason: string; }               // required, ≤500
export interface AdminUpdateSubscriptionRequest {
  status?: SubscriptionStatus; tier?: GymTier; graceEndsAt?: string; reason?: string;
}

// ---- admin: audit ----
export interface AdminAuditEntry {
  id: string; actorType: AuditActorType; actorUserId: string | null; actorEmail: string | null;
  gymId: string | null; action: string; reason: string | null;
  details: string | null; createdAt: string;
}

// ---- admin: notifications ----
export interface AdminNotificationEntry {
  id: string; gymId: string; gymName: string | null; memberId: string | null;
  type: string; status: NotificationStatus; errorMessage: string | null;
  cost: number; sentAt: string | null; createdAt: string;
}
export interface NotificationResponse {
  id: string; memberId: string | null; membershipId: string | null; type: string;
  templateName: string | null; status: NotificationStatus; providerMessageId: string | null;
  errorMessage: string | null; cost: number; sentAt: string | null;
  deliveredAt: string | null; readAt: string | null; createdAt: string;
}
```

> Field names/types mirror the backend records exactly. `null`-able fields are marked `| null`.

### 7.4 Auth state & error strategy

- One auth store (context or a small store) holding `accessToken`, `refreshToken`, `currentUser`.
- A single HTTP interceptor owns refresh; components never implement token logic.
- Central error mapper converts every failure to `ApiError`; feature code switches on `code`.

---

## 8. Implementation sequence (summary)

Full detail with completion criteria is in [`SUPER_ADMIN_FRONTEND_TASK_BREAKDOWN.md`](file:///c:/Users/avika/Downloads/backend/backend/SUPER_ADMIN_FRONTEND_TASK_BREAKDOWN.md).

1. Extend the existing frontend: admin API module + admin DTO types (reuse the existing client, tokens and theme — no new project).
2. Auth: login, token storage, refresh interceptor, protected routes, logout.
3. App shell (sidebar/top bar) + routing.
4. Dashboard.
5. Gym list (search/filters/pagination).
6. Gym details (+ per-gym notifications).
7. Subscription actions (activate/suspend/reactivate/update).
8. Audit history.
9. Failed notifications (global + per-gym).
10. Admin deactivation (+ self-guard).
11. Responsive polish + full integration/acceptance testing.

**Key dependencies:** everything depends on (1) and (2); the app shell (3) gates all authenticated screens; Gym Details depends on Gym List for navigation; Subscription actions mutate data shown by Dashboard and Gym List (refresh those after success).

---

## 9. Testing & acceptance criteria (summary)

Detailed cases are in the task breakdown. At minimum verify: Super Admin login success; OWNER/STAFF login rejected by the console **and** blocked by the backend (`403`); unauthenticated deep-link redirect; expired/revoked token → refresh or forced re-login; dashboard counters match the API; gym search/filter/pagination; each subscription action incl. mandatory suspend reason and illegal-transition handling; audit read-only (no edit/delete affordances; `405` if forced); notification filters; self-deactivation disabled in UI and `409` from backend; network/`500` error toasts; responsive layouts at desktop/tablet/mobile.

---

## 10. Handover summary

- **Start with:** Task 1 (admin API module + DTO types, reusing the existing client/theme) and Task 2 (auth + protected routes) in the task breakdown — nothing works until these are done.
- **Read in this order:** (1) this document, (2) `SUPER_ADMIN_FRONTEND_API_MAPPING.md`, (3) `SUPER_ADMIN_FRONTEND_TASK_BREAKDOWN.md`, (4) `SUPER_ADMIN_FRONTEND_GAP_REPORT.md`, then (5) the backend contract `SUPER_ADMIN_API_CONTRACT.md` for exact payloads.
- **Non-negotiables:** build only against the 11 documented admin endpoints; never send an implicit gym id (always the explicit `{gymId}` path variable); treat the backend as the sole authorization authority; do not build screens/actions flagged as unsupported in the Gap Report.
