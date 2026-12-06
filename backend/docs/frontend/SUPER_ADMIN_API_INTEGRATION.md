# Super Admin — API Integration Guide

**Audience:** Sumit.
**Purpose:** the exact, verified backend contract for the GymFlow Super Admin console (all endpoints that exist today), plus how to call it from the existing frontend.
**Source of truth:** this document was written by reading the actual backend sources:

- [`AdminController.java`](file:///c:/Users/avika/Downloads/backend/backend/src/main/java/com/gymflow/backend/web/AdminController.java) (endpoints + query params)
- [`AdminDtos.java`](file:///c:/Users/avika/Downloads/backend/backend/src/main/java/com/gymflow/backend/web/dto/AdminDtos.java) (request/response records)
- [`NotificationDtos.java`](file:///c:/Users/avika/Downloads/backend/backend/src/main/java/com/gymflow/backend/web/dto/NotificationDtos.java)
- [`PageResponse.java`](file:///c:/Users/avika/Downloads/backend/backend/src/main/java/com/gymflow/backend/common/PageResponse.java)
- [`AuthController.java`](file:///c:/Users/avika/Downloads/backend/backend/src/main/java/com/gymflow/backend/web/AuthController.java) / [`AuthDtos.java`](file:///c:/Users/avika/Downloads/backend/backend/src/main/java/com/gymflow/backend/web/dto/AuthDtos.java)
- `service/AdminGymService.java`, `AdminAuditQueryService.java`, `AdminNotificationQueryService.java`, `AdminAccountService.java`, `SubscriptionLifecycleService.java`, `AdminPagination.java`
- `security/SecurityConfig.java`, `AdminAccessGuard.java`, `JwtService.java`, `SecurityErrorWriter.java`
- `common/GlobalExceptionHandler.java`, `common/ApiErrorResponse.java`
- domain enums: `SubscriptionStatus`, `GymTier`, `NotificationStatus`, `NotificationType`

**Rule:** do not invent endpoints, fields, filters or formats. If it is not in this document, it is not part of the contract. Anything not implemented is listed in §11 and in [`FRONTEND_BACKEND_GAP_ANALYSIS.md`](file:///c:/Users/avika/Downloads/backend/backend/docs/frontend/FRONTEND_BACKEND_GAP_ANALYSIS.md).

---

## 1. Base URL and path layout

| Item | Value |
|---|---|
| Frontend env var | `VITE_API_BASE_URL` (already used by the existing app; default `http://localhost:8080`) |
| Admin base path | `/api/admin` |
| Auth base path | `/api/auth` |
| Local dev backend | `http://localhost:8080` (Spring Boot default) |
| Local dev frontend | `http://localhost:5173` (Vite; default CORS origin) |

The existing client already normalises this: `BASE_URL = (import.meta.env.VITE_API_BASE_URL || 'http://localhost:8080').replace(/\/$/, '')` in [`client.ts`](file:///c:/Users/avika/Downloads/backend/frontend/src/api/client.ts). **Reuse it — do not build a second client.**

Admin console route prefix (frontend URL, not API): `/admin/**` (see the implementation doc). The API prefix and the UI route prefix are unrelated.

---

## 2. Authentication requirements

- Every `/api/admin/**` request requires an **active `SUPER_ADMIN`** access token: `Authorization: Bearer <accessToken>`.
- The `/api/admin/**` security chain (`@Order(2)`) does **not** trust the token signature alone. Per request, `AdminAccessGuard` reloads the admin account and **fails closed** by checking, in order: account exists → account active → role is still `SUPER_ADMIN` → token version `atv` still matches. This means an admin who is disabled, demoted or token-revoked is rejected on the **next** request, even with a cryptographically valid token.
- `SUPER_ADMIN` tokens carry **no `gid` (gym) claim**. A Super Admin token is therefore rejected by all gym-owner endpoints (`/api/gym/**`, `/api/members/**`, …). The admin console must **only** call `/api/admin/**` and `/api/auth/**`.
- The **target gym is always the explicit `{gymId}` path variable** — never an implicit tenant and never read from a request body.

**JWT claims** (from `JwtService`): `sub` (user id), `role`, `email`, `name`, optional `gid` (absent for SUPER_ADMIN), and `atv` (admin token version — SUPER_ADMIN only). The frontend never needs to read these; it uses the decoded user from the login/`me` responses.

---

## 3. JWT storage and handling

Reuse the existing conventions in [`client.ts`](file:///c:/Users/avika/Downloads/backend/frontend/src/api/client.ts):

| Concern | Existing implementation |
|---|---|
| Access token key | `localStorage['gymflow_access_token']` |
| Refresh token key | `localStorage['gymflow_refresh_token']` |
| Helpers | `tokenStorage.getAccessToken() / getRefreshToken() / setTokens(a, r) / clear()` |
| Header injection | `Authorization: Bearer <accessToken>` added automatically unless `skipAuth` |

**Recommendations:**

- Store both tokens via the existing `tokenStorage`; **do not** introduce a second storage mechanism or a different key namespace for admin.
- The backend is stateless; tokens are never persisted server-side (only the refresh-token hash is stored, and only to support rotation/revocation).
- Do not decode the JWT on the client for role decisions beyond a quick guard — always confirm identity with `GET /api/auth/me` (and expect `user.role === 'SUPER_ADMIN'` for this console).
- Accept that `localStorage` is XSS-readable. This matches the existing app's posture at this development stage.

---

## 4. Request headers

| Header | When | Notes |
|---|---|---|
| `Authorization: Bearer <accessToken>` | all admin/auth requests except login/refresh/logout | injected by the client |
| `Content-Type: application/json` | any request with a JSON body | injected by the client when `body` is present |
| `Accept: application/json` | optional | not required |
| `X-Request-Id` | optional | the backend echoes a `requestId` in error envelopes; the client does **not** currently send this header. `X-Request-Id` is an allowed CORS header if you wire it later. |

The backend CORS config allows request headers `Authorization`, `Content-Type`, `X-Request-Id`, `X-Internal-Api-Key` (last one is for internal-only endpoints and must not be used by the console).

---

## 5. Response envelopes

### 5.1 List envelope — `PageResponse<T>`

Every `/api/admin/**` list returns this exact shape (`common/PageResponse.java`):

```json
{
  "content": [ /* T[] */ ],
  "page": 0,
  "size": 20,
  "totalElements": 128,
  "totalPages": 7,
  "first": true,
  "last": false
}
```

- `page` is **zero-based**.
- `first` / `last` are server-computed — use them to enable/disable pagination controls; do not infer from arithmetic if you can avoid it.

### 5.2 Error envelope — `ApiErrorResponse`

Every error (from controllers *and* from security filters) uses this shape (`common/ApiErrorResponse.java` + `security/SecurityErrorWriter.java`):

```json
{
  "timestamp": "2026-12-04T09:15:30Z",
  "status": 409,
  "code": "ILLEGAL_SUBSCRIPTION_TRANSITION",
  "message": "The gym cannot move from CANCELLED to ACTIVE",
  "path": "/api/admin/gyms/1f2e3d4c-.../activate",
  "requestId": "b1c2d3e4-...",
  "details": [ { "field": "reason", "message": "must not be blank" } ]
}
```

- `details` is present for `VALIDATION_FAILED` (field-level) and may be absent/empty otherwise.
- The existing `ApiError` class in `client.ts` surfaces `{ status, code, details }` plus a human `message`. Branch UX on `code`, never on `message` text.

---

## 6. Pagination, sorting and dates

| Concern | Rule (verified) |
|---|---|
| Defaults | `page=0`, `size=20` |
| Max size | `100` (`AdminPagination.MAX_PAGE_SIZE`; `NotificationService` also caps at 100) |
| Out-of-range | `page < 0` → `400 INVALID_PAGE`; `size` invalid → `400 INVALID_PAGE_SIZE` |
| Sorting | **Fixed `createdAt desc` on every admin list. There is no `sort`/`direction` parameter.** Do not build sortable columns that imply server sorting. |
| Instant fields | ISO-8601 UTC string, e.g. `2026-12-04T09:15:30Z`. May be `null` where documented. |
| Audit `from` / `to` | ISO **date** `YYYY-MM-DD`. `from` is inclusive from start-of-day; `to` is inclusive to end-of-day, both in the business timezone (`APP_TIMEZONE`). |
| Failures `since` | ISO **instant**; filters `createdAt >= since`. |

---

## 7. Authentication endpoints (used by the console)

These already exist in the app as `authApi` in [`endpoints.ts`](file:///c:/Users/avika/Downloads/backend/frontend/src/api/endpoints.ts) — reuse them.

### 7.1 `POST /api/auth/login` — public

**Request**

```json
{ "email": "root@example.com", "password": "Password123!" }
```

Validation: `email` non-blank + valid; `password` non-blank.

**200** `AuthResponse`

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

**Errors:** `400 VALIDATION_FAILED` (`details[]`), `401 INVALID_CREDENTIALS`, `401 ACCOUNT_DISABLED`.

**Frontend:** require `user.role === 'SUPER_ADMIN'` before entering the console; note `gym` is `null` for an admin (the current type models it non-null — see §12).

### 7.2 `POST /api/auth/refresh` — public

**Request**

```json
{ "refreshToken": "8Kd3..." }
```

**200** `AuthResponse` — **rotates both tokens**; persist the new access **and** refresh token.

**Errors:** `401 INVALID_REFRESH_TOKEN` (invalid/already used), `401 REFRESH_TOKEN_EXPIRED`, `401 ACCOUNT_DISABLED`.

### 7.3 `POST /api/auth/logout` — public

**Request** `{ "refreshToken": "8Kd3..." }` → **204** (empty). Always clear client tokens regardless of the response.

### 7.4 `GET /api/auth/me` — authenticated

**200** `{ "user": AuthUser, "gym": AuthGym | null }`. For an admin, `gym` is `null`. Use `user.id` for the self-deactivation guard and `user.role` for UX.

**Errors:** `401 UNAUTHENTICATED`.

---

## 8. Admin endpoints (all 11)

Every endpoint below requires an **active SUPER_ADMIN**. Common auth failures: `401 UNAUTHENTICATED` / `ACCOUNT_DISABLED` / `ACCOUNT_ROLE_CHANGED` / `TOKEN_REVOKED`, `403 FORBIDDEN`, `503 AUTH_UNAVAILABLE`. These are not repeated per endpoint.

### 8.1 `GET /api/admin/dashboard` — read

- **Screen:** Dashboard (Screen 2).
- **Params/body:** none.
- **200** `AdminDashboardResponse`

```json
{
  "totalGyms": 128, "trialGyms": 12, "activeGyms": 96, "pastDueGyms": 8,
  "suspendedGyms": 7, "cancelledGyms": 5, "totalMembers": 18432, "totalUsers": 311,
  "totalNotifications": 90211, "failedNotifications": 143
}
```

- **Rules:** `totalMembers` = non-archived members; `failedNotifications` = logs with status `FAILED`; `totalUsers` counts **every** account **including SUPER_ADMIN accounts**.
- **Errors:** auth errors only (no query validation).

### 8.2 `GET /api/admin/gyms` — read

- **Screen:** Gym Management (Screen 3).
- **Query params (all optional):**

| Param | Type | Rules |
|---|---|---|
| `page` | int | def `0`, zero-based |
| `size` | int | def `20`, max `100` |
| `q` | string | case-insensitive substring over gym name / owner name / city / email; truncated to 120 chars |
| `status` | enum | `TRIAL \| ACTIVE \| PAST_DUE \| SUSPENDED \| CANCELLED` |
| `tier` | enum | `STARTER \| PRO` |

- **200** `PageResponse<AdminGymSummary>`

```json
{
  "content": [
    {
      "id": "1f2e3d4c-...", "name": "Iron House", "ownerName": "Ravi Kumar", "city": "Mumbai",
      "tier": "PRO", "activeMemberLimit": 200, "subscriptionStatus": "ACTIVE",
      "trialEndsAt": "2026-11-01T00:00:00Z", "graceEndsAt": null,
      "suspensionReason": null, "suspendedAt": null, "createdAt": "2026-05-14T06:20:11Z"
    }
  ],
  "page": 0, "size": 20, "totalElements": 1, "totalPages": 1, "first": true, "last": true
}
```

- **Sorting:** fixed `createdAt desc` (no sort param).
- **Errors:** `400 INVALID_PAGE`, `400 INVALID_PAGE_SIZE`, `400 INVALID_PARAMETER` (bad enum/type). `q` is **not** matched against gym id.

### 8.3 `GET /api/admin/gyms/{gymId}` — read

- **Screen:** Gym Details (Screen 4).
- **Path:** `gymId` UUID.
- **200** `AdminGymDetail`

```json
{
  "id": "1f2e3d4c-...", "name": "Iron House", "ownerName": "Ravi Kumar",
  "phone": "9876543210", "email": "owner@ironhouse.example", "address": "12 Marine Drive",
  "city": "Mumbai", "tier": "PRO", "activeMemberLimit": 200, "activeMembers": 154, "remaining": 46,
  "subscriptionStatus": "ACTIVE", "trialEndsAt": "2026-11-01T00:00:00Z", "graceEndsAt": null,
  "writesAllowed": true, "suspensionReason": null, "suspendedAt": null,
  "whatsappNumber": "919876543210", "whatsappConnected": true, "createdAt": "2026-05-14T06:20:11Z",
  "owners": [
    { "id": "a1b2...", "name": "Ravi Kumar", "email": "owner@ironhouse.example",
      "role": "OWNER", "active": true, "lastLoginAt": "2026-12-03T18:02:00Z" }
  ]
}
```

- **Rules:** `remaining = max(0, activeMemberLimit - activeMembers)`; `writesAllowed` mirrors the subscription write gate; `owners` = the gym's OWNER/STAFF accounts, name-sorted, **not paginated**.
- **Nullable:** `phone`, `email`, `address`, `city`, `whatsappNumber`, `trialEndsAt`, `graceEndsAt`, `suspensionReason`, `suspendedAt`.
- **Errors:** `404 GYM_NOT_FOUND`.

### 8.4 `POST /api/admin/gyms/{gymId}/activate` — mutating

- **Screen:** Subscription Management (Screen 5). **Body:** none.
- **200** `AdminGymDetail` with `subscriptionStatus = "ACTIVE"` (suspension + grace cleared).
- **Audit:** `SUBSCRIPTION_STATUS_CHANGED` **only when the status actually changes**.
- **Legal from:** `TRIAL`, `PAST_DUE`, `SUSPENDED` → `ACTIVE`.
- **Errors:** `404 GYM_NOT_FOUND`, `409 ILLEGAL_SUBSCRIPTION_TRANSITION`, `409 CONCURRENT_UPDATE`.

### 8.5 `POST /api/admin/gyms/{gymId}/suspend` — mutating

- **Screen:** Subscription Management (Screen 5).
- **Request** `SuspendGymRequest`

```json
{ "reason": "non-payment" }
```

Validation: `reason` **required** (blank/absent → `400 REASON_REQUIRED`); `@Size(max=500)` → `400 VALIDATION_FAILED` when exceeded.

- **200** `AdminGymDetail` with `subscriptionStatus = "SUSPENDED"`; `suspensionReason` and `suspendedAt` set.
- **Audit:** `SUBSCRIPTION_STATUS_CHANGED`.
- **Errors:** `400 REASON_REQUIRED`, `400 VALIDATION_FAILED`, `404 GYM_NOT_FOUND`, `409 ILLEGAL_SUBSCRIPTION_TRANSITION`, `409 CONCURRENT_UPDATE`.

### 8.6 `POST /api/admin/gyms/{gymId}/reactivate` — mutating

- **Screen:** Subscription Management (Screen 5). **Body:** none.
- **200** `AdminGymDetail` with `subscriptionStatus = "ACTIVE"`, suspension metadata cleared.
- **Audit:** `SUBSCRIPTION_STATUS_CHANGED` when the status changes.
- **Errors:** `404 GYM_NOT_FOUND`, `409 ILLEGAL_SUBSCRIPTION_TRANSITION`, `409 CONCURRENT_UPDATE`.

### 8.7 `PATCH /api/admin/gyms/{gymId}/subscription` — mutating

- **Screen:** Subscription Management (Screen 5).
- **Request** `AdminUpdateSubscriptionRequest` (all fields optional)

```json
{ "status": "PAST_DUE", "tier": "STARTER", "graceEndsAt": "2026-12-20T00:00:00Z", "reason": null }
```

| Field | Type | Rules |
|---|---|---|
| `status` | enum | one of the five statuses |
| `tier` | enum | `STARTER \| PRO` |
| `graceEndsAt` | Instant | valid **only while the target is `PAST_DUE`**; must be in the future and after `trialEndsAt` |
| `reason` | string | **required iff `status = SUSPENDED`**; must be omitted otherwise; `@Size(max=500)` |

- **200** `AdminGymDetail` reflecting the new state.
- **Audit:** `SUBSCRIPTION_STATUS_CHANGED` (status/grace changed) and/or `SUBSCRIPTION_TIER_CHANGED`.
- **Legal transitions (server-enforced — drive UI enable/disable):**
  `TRIAL → {ACTIVE, SUSPENDED}`; `ACTIVE → {PAST_DUE, SUSPENDED, CANCELLED}`; `PAST_DUE → {ACTIVE, SUSPENDED, CANCELLED}`; `SUSPENDED → {ACTIVE, CANCELLED}`; `CANCELLED` is terminal.
- **Errors:** `400 REASON_REQUIRED` / `INVALID_REASON` / `INVALID_GRACE_PERIOD` / `VALIDATION_FAILED`, `404 GYM_NOT_FOUND`, `409 ILLEGAL_SUBSCRIPTION_TRANSITION` / `CONCURRENT_UPDATE`.

### 8.8 `GET /api/admin/audit` — read

- **Screen:** Audit Logs (Screen 6).
- **Query params (all optional):**

| Param | Type | Rules |
|---|---|---|
| `page` | int | def `0` |
| `size` | int | def `20`, max `100` |
| `gymId` | UUID | filter to one gym |
| `action` | string | exact action code (e.g. `SUBSCRIPTION_STATUS_CHANGED`) |
| `from` | date `YYYY-MM-DD` | inclusive start-of-day (business tz) |
| `to` | date `YYYY-MM-DD` | inclusive whole day (business tz) |

- **200** `PageResponse<AdminAuditEntry>`

```json
{
  "content": [
    {
      "id": "9c8b7a6d-...", "actorType": "ADMIN", "actorUserId": "a1b2c3d4-...",
      "actorEmail": "root@example.com", "gymId": "1f2e3d4c-...",
      "action": "SUBSCRIPTION_STATUS_CHANGED", "reason": "non-payment",
      "details": "{\"previousStatus\":\"ACTIVE\",\"newStatus\":\"SUSPENDED\",\"suspensionReason\":\"non-payment\"}",
      "createdAt": "2026-12-04T09:15:30Z"
    }
  ],
  "page": 0, "size": 20, "totalElements": 1, "totalPages": 1, "first": true, "last": true
}
```

- **`details` is a JSON object serialized as a string** (may be `null`); `JSON.parse` it inside a `try/catch`.
- `actorType` is `ADMIN` (with `actorUserId` + `actorEmail`) or `SYSTEM` (both `null`).
- `gymId` may be `null` for platform-level rows (e.g. `ADMIN_DEACTIVATED`). **No gym name is included.**
- **Read-only:** `PATCH`/`DELETE` → `405 METHOD_NOT_ALLOWED`.
- **Errors:** `400 INVALID_PAGE` / `INVALID_PAGE_SIZE` / `INVALID_PARAMETER`.

### 8.9 `GET /api/admin/notifications/failures` — read

- **Screen:** Failed Notifications (Screen 7).
- **Query params (all optional):**

| Param | Type | Rules |
|---|---|---|
| `page` | int | def `0` |
| `size` | int | def `20`, max `100` |
| `gymId` | UUID | filter to one gym |
| `since` | Instant | `createdAt >= since` |

- **200** `PageResponse<AdminNotificationEntry>`

```json
{
  "content": [
    {
      "id": "3d4e5f6a-...", "gymId": "1f2e3d4c-...", "gymName": "Iron House",
      "memberId": "77aa...", "type": "EXPIRY_7D", "status": "FAILED",
      "errorMessage": "recipient not on WhatsApp", "cost": 0.00,
      "sentAt": null, "createdAt": "2026-12-04T08:00:00Z"
    }
  ],
  "page": 0, "size": 20, "totalElements": 1, "totalPages": 1, "first": true, "last": true
}
```

- **Rules:** only `FAILED` rows, newest first, each enriched with `gymName`. No `type` or date-range filter.
- **Errors:** `400 INVALID_PAGE` / `INVALID_PAGE_SIZE` / `INVALID_PARAMETER`.

### 8.10 `GET /api/admin/gyms/{gymId}/notifications` — read

- **Screen:** Gym Notification History (Screen 8, inside Gym Details).
- **Path:** `gymId` UUID. **Query params:**

| Param | Type | Rules |
|---|---|---|
| `page` | int | def `0` |
| `size` | int | def `20`, max `100` |
| `status` | enum | `PENDING \| SENT \| DELIVERED \| READ \| FAILED` |

- **200** `PageResponse<NotificationDtos.NotificationResponse>`

```json
{
  "content": [
    {
      "id": "3d4e5f6a-...", "memberId": "77aa...", "membershipId": "88bb...",
      "type": "PAYMENT_REMINDER", "templateName": "payment_due", "status": "SENT",
      "providerMessageId": "wamid.HBg...", "errorMessage": null, "cost": 0.85,
      "sentAt": "2026-12-04T08:00:00Z", "deliveredAt": "2026-12-04T08:00:05Z",
      "readAt": null, "createdAt": "2026-12-04T08:00:00Z"
    }
  ],
  "page": 0, "size": 20, "totalElements": 1, "totalPages": 1, "first": true, "last": true
}
```

- **Rules:** strictly scoped to the supplied `gymId`. Same shape as the owner-side `GET /api/notifications`, so the existing `NotificationResponse` TypeScript type matches except this admin variant.
- **Errors:** `404 GYM_NOT_FOUND`, `400 INVALID_PAGE` / `INVALID_PAGE_SIZE`.

### 8.11 `POST /api/admin/admins/{userId}/deactivate` — mutating

- **Screen:** Admin Deactivation action (Screen 9).
- **Path:** `userId` UUID. **Body:** none. **Success:** `204 No Content`.
- **Audit:** `ADMIN_DEACTIVATED` (acting admin recorded as `ADMIN`; target id + email stored in `details`).
- **Rules:** self-deactivation → `409 SELF_DEACTIVATION_FORBIDDEN`; target must be an existing `SUPER_ADMIN`, else `404 ADMIN_NOT_FOUND` (OWNER/STAFF ids are not revealed). Deactivation disables the account, revokes all refresh tokens, and advances the access-token generation — the target's old access tokens are rejected immediately.
- **Errors:** `404 ADMIN_NOT_FOUND`, `409 SELF_DEACTIVATION_FORBIDDEN`.

---

## 9. Error code → frontend handling

| `code` | HTTP | Frontend behaviour |
|---|---|---|
| `UNAUTHENTICATED` | 401 | Silent refresh; if it fails, force re-login |
| `ACCOUNT_DISABLED` | 401 | Force re-login with an "account disabled" message |
| `ACCOUNT_ROLE_CHANGED` | 401 | Force re-login; the account is no longer an admin |
| `TOKEN_REVOKED` | 401 | Force re-login |
| `INVALID_CREDENTIALS` | 401 | Login only: "Incorrect email or password" |
| `INVALID_REFRESH_TOKEN` / `REFRESH_TOKEN_EXPIRED` | 401 | Force re-login |
| `AUTH_UNAVAILABLE` | 503 | Toast "temporarily unavailable, retry"; **do not** log out |
| `FORBIDDEN` | 403 | "Not authorized" state; do **not** start a refresh loop |
| `VALIDATION_FAILED` | 400 | Map `details[].field` → form inputs |
| `INVALID_PARAMETER` | 400 | Bad query value; reset the offending filter |
| `INVALID_PAGE` / `INVALID_PAGE_SIZE` | 400 | Clamp pagination and retry |
| `REASON_REQUIRED` | 400 | Highlight the suspend reason field |
| `INVALID_REASON` | 400 | Explain the reason is only valid for `SUSPENDED` |
| `INVALID_GRACE_PERIOD` | 400 | Explain grace rules (only `PAST_DUE`, future, after trial) |
| `GYM_NOT_FOUND` | 404 | Empty "not found" state; return to list |
| `ADMIN_NOT_FOUND` | 404 | "No such administrator" |
| `ILLEGAL_SUBSCRIPTION_TRANSITION` | 409 | Explain the state blocks the action; refresh the gym |
| `SELF_DEACTIVATION_FORBIDDEN` | 409 | Prevent in UI; if it occurs, show a blocking message |
| `CONCURRENT_UPDATE` | 409 | Toast "record changed, reloading" → refetch and retry |
| `METHOD_NOT_ALLOWED` | 405 | Programming error — surface in dev logs |
| `MALFORMED_REQUEST` | 400 | Malformed JSON body — dev error |
| `DATA_CONFLICT` | 409 | Generic conflict toast |
| `FILE_TOO_LARGE` | 413 | Not expected on admin endpoints |
| `INTERNAL_ERROR` | 500 | Generic "something went wrong" + retry |

(Full backend code list is in `common/GlobalExceptionHandler.java`.)

---

## 10. Frontend API service structure

Add **one** module that mirrors the existing `endpoints.ts` style. Do not create a parallel HTTP client.

```text
src/api/
├── client.ts          # EXISTING — do not duplicate (apiRequest, ApiError, tokenStorage)
├── endpoints.ts       # EXISTING — authApi etc. (reuse authApi)
└── adminEndpoints.ts  # NEW — adminApi, built on apiRequest
src/types/
├── api.ts             # EXISTING — shared envelope types
└── admin.ts           # NEW — admin DTO interfaces (mirror AdminDtos.java)
```

Suggested `adminApi` shape (names indicative; payload types mirror the Java records exactly):

```ts
// src/api/adminEndpoints.ts
import { apiRequest } from './client';
import { toQuery } from './endpoints'; // reuse the existing helper
import type { PageResponse } from '../types/api';
import type {
  AdminDashboardResponse, AdminGymSummary, AdminGymDetail,
  AdminAuditEntry, AdminNotificationEntry, AdminUpdateSubscriptionRequest,
  SuspendGymRequest,
} from '../types/admin';

const base = '/api/admin';

export const adminApi = {
  dashboard: () => apiRequest<AdminDashboardResponse>(`${base}/dashboard`),

  listGyms: (q: { page?: number; size?: number; q?: string; status?: string; tier?: string }) =>
    apiRequest<PageResponse<AdminGymSummary>>(`${base}/gyms${toQuery(q)}`),

  gym: (gymId: string) => apiRequest<AdminGymDetail>(`${base}/gyms/${gymId}`),

  activate: (gymId: string) =>
    apiRequest<AdminGymDetail>(`${base}/gyms/${gymId}/activate`, { method: 'POST' }),

  suspend: (gymId: string, body: SuspendGymRequest) =>
    apiRequest<AdminGymDetail>(`${base}/gyms/${gymId}/suspend`, { method: 'POST', body }),

  reactivate: (gymId: string) =>
    apiRequest<AdminGymDetail>(`${base}/gyms/${gymId}/reactivate`, { method: 'POST' }),

  updateSubscription: (gymId: string, body: AdminUpdateSubscriptionRequest) =>
    apiRequest<AdminGymDetail>(`${base}/gyms/${gymId}/subscription`, { method: 'PATCH', body }),

  audit: (q: { page?: number; size?: number; gymId?: string; action?: string; from?: string; to?: string }) =>
    apiRequest<PageResponse<AdminAuditEntry>>(`${base}/audit${toQuery(q)}`),

  notificationFailures: (q: { page?: number; size?: number; gymId?: string; since?: string }) =>
    apiRequest<PageResponse<AdminNotificationEntry>>(`${base}/notifications/failures${toQuery(q)}`),

  gymNotifications: (gymId: string, q: { page?: number; size?: number; status?: string }) =>
    apiRequest<PageResponse<NotificationResponse>>(`${base}/gyms/${gymId}/notifications${toQuery(q)}`),

  deactivateAdmin: (userId: string) =>
    apiRequest<void>(`${base}/admins/${userId}/deactivate`, { method: 'POST' }),
};
```

Notes:
- The exact `method`/`body` option names must match the existing `RequestOptions` in `client.ts` (`body`, `skipAuth`, `isMultipart`). Verify before writing.
- `toQuery()` already omits `undefined`/empty values — reuse it so optional filters behave.
- `deactivateAdmin` returns `204`; `apiRequest` returns `undefined` for `204`, so the generic may be `void`.

---

## 11. Token expiry and unauthorized handling

**Current behaviour (verified in `client.ts`):** the client has a single-flight `refreshAccessToken()` calling `POST /api/auth/refresh`, retrying the original request **once**. It is triggered **only** on `TOKEN_INVALID` or `UNAUTHENTICATED`. A `setUnauthorizedListener()` lets the auth context clear the session when refresh cannot recover.

**Required extension for the admin console:**

- The admin chain's 401 codes are `ACCOUNT_DISABLED`, `ACCOUNT_ROLE_CHANGED` and `TOKEN_REVOKED`. These are **terminal** — the account will not recover by refreshing. The client must **force re-login** (clear tokens + redirect to `/admin/login`) on any of them, and must **not** enter the refresh loop.
- Keep the silent-refresh-and-replay behaviour for `UNAUTHENTICATED` / `TOKEN_INVALID` (owner app + admin).
- On `refresh` returning `INVALID_REFRESH_TOKEN` / `REFRESH_TOKEN_EXPIRED`, clear tokens and redirect to `/admin/login`.
- On `AUTH_UNAVAILABLE` (503), show a retry toast and keep the session (transient backend trouble, not an auth failure).
- Do not start refresh loops on `403 FORBIDDEN`.

Implementation sketch (extend the existing `apiRequest`, do not fork it): after a `401`, inspect `ApiError.code`; if it is a terminal admin code, clear tokens and notify the unauthorized listener instead of refreshing.

---

## 12. TypeScript DTOs to add (`src/types/admin.ts`)

Mirror the Java records **exactly**. Reuse existing shared enums where they already match.

```ts
import type { NotificationType, NotificationStatus, SubscriptionStatus, GymTier } from './api';

export interface AdminDashboardResponse {
  totalGyms: number; trialGyms: number; activeGyms: number; pastDueGyms: number;
  suspendedGyms: number; cancelledGyms: number; totalMembers: number; totalUsers: number;
  totalNotifications: number; failedNotifications: number;
}

export interface AdminGymSummary {
  id: string; name: string; ownerName: string; city: string | null;
  tier: GymTier; activeMemberLimit: number; subscriptionStatus: SubscriptionStatus;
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

export interface SuspendGymRequest { reason: string; }

export interface AdminUpdateSubscriptionRequest {
  status?: SubscriptionStatus; tier?: GymTier; graceEndsAt?: string | null; reason?: string | null;
}

export interface AdminAuditEntry {
  id: string; actorType: 'ADMIN' | 'SYSTEM'; actorUserId: string | null; actorEmail: string | null;
  gymId: string | null; action: string; reason: string | null;
  details: string | null; createdAt: string; // details is a JSON string
}

export interface AdminNotificationEntry {
  id: string; gymId: string; gymName: string | null; memberId: string | null;
  type: NotificationType; status: NotificationStatus; errorMessage: string | null;
  cost: number | null; sentAt: string | null; createdAt: string;
}
```

**Existing-type corrections required** (see [`FRONTEND_PROJECT_OVERVIEW.md`](file:///c:/Users/avika/Downloads/backend/backend/docs/frontend/FRONTEND_PROJECT_OVERVIEW.md) §14):

1. `UserRole` must include `'SUPER_ADMIN'`.
2. `AuthResponse.gym` and `MeResponse.gym` must become `AuthGym | null` (an admin's gym is `null`).

---

## 13. Endpoints that do NOT exist (do not call, do not mock)

- No `GET /api/admin/admins` (no admin directory, list, search, detail).
- No create / promote / reactivate / recover administrator endpoint.
- No admin activity feed / dashboard trends / charts endpoint.
- No `sort`/`direction` on any admin list.
- No `type` or `from`/`to` filter on the failures feed.
- No gym-name lookup by id for audit rows.
- No OpenAPI/Swagger schema in the backend.

Anything missing from §8 does not exist. See [`FRONTEND_BACKEND_GAP_ANALYSIS.md`](file:///c:/Users/avika/Downloads/backend/backend/docs/frontend/FRONTEND_BACKEND_GAP_ANALYSIS.md) for classification and safe workarounds.
