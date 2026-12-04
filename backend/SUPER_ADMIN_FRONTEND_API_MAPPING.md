# GymFlow — Super Admin Frontend API Mapping

**Purpose:** exact, screen-to-endpoint mapping for the Super Admin console, with request/response payloads, DTO names, auth requirements, query parameters, pagination, success and error handling, and read-vs-mutate classification.
**Source of truth:** verified against `web/AdminController.java`, `web/dto/AdminDtos.java`, the admin services, `web/AuthController.java`, `service/AuthService.java` and `SUPER_ADMIN_API_CONTRACT.md`. **Do not invent endpoints.** Anything not listed here does not exist.

**Global rules**

- **Auth on every request:** `Authorization: Bearer <accessToken>` where the token belongs to an **active `SUPER_ADMIN`**. The `/api/admin/**` chain also re-checks account status and the `atv` token generation per request.
- **Target gym is always the explicit `{gymId}` path variable** — never an implicit tenant.
- **Envelope:** errors use `ApiErrorResponse`; lists use `PageResponse<T>` (both defined in the HANDOVER doc, §2).
- **Dates/times:** `Instant` = ISO-8601 UTC string (`2026-12-04T09:15:30Z`); audit `from`/`to` = ISO date (`YYYY-MM-DD`); failures `since` = ISO instant.
- **Pagination defaults:** `page=0` (zero-based), `size=20` (max `100`); all lists sorted `createdAt desc`.

**Frontend reuse (verified):** the existing `frontend/` app already provides a reusable HTTP client, token storage and the shared auth calls — `frontend/src/api/client.ts` (`apiRequest`, `apiDownloadCsv`, `ApiError`, `tokenStorage`) and `frontend/src/api/endpoints.ts` (`authApi`: login/refresh/logout/me/changePassword, plus the `toQuery()` helper). **Reuse them**; add only an `adminApi` module for the endpoints below. Caveat: the shared interceptor currently auto-refreshes only on `TOKEN_INVALID`/`UNAUTHENTICATED`; the admin 401 codes (`ACCOUNT_DISABLED`, `ACCOUNT_ROLE_CHANGED`, `TOKEN_REVOKED`) must force re-login instead. See HANDOVER §7 "Reuse map".

**Auth requirement legend:** `SA` = active SUPER_ADMIN (all `/api/admin/**`). `Public` = no token.

---

## 1. Screen → endpoint matrix

| Screen / action | Method | Endpoint | Mutating? | Audit entry |
|---|---|---|---|---|
| Login | `POST` | `/api/auth/login` | — (session) | no |
| Refresh token | `POST` | `/api/auth/refresh` | — (session) | no |
| Logout | `POST` | `/api/auth/logout` | — (session) | no |
| Current identity | `GET` | `/api/auth/me` | read | no |
| Dashboard | `GET` | `/api/admin/dashboard` | read | no |
| Gym list | `GET` | `/api/admin/gyms` | read | no |
| Gym details | `GET` | `/api/admin/gyms/{gymId}` | read | no |
| Activate gym | `POST` | `/api/admin/gyms/{gymId}/activate` | **mutating** | yes* |
| Suspend gym | `POST` | `/api/admin/gyms/{gymId}/suspend` | **mutating** | yes |
| Reactivate gym | `POST` | `/api/admin/gyms/{gymId}/reactivate` | **mutating** | yes* |
| Update subscription | `PATCH` | `/api/admin/gyms/{gymId}/subscription` | **mutating** | yes* |
| Audit history | `GET` | `/api/admin/audit` | read | no |
| Failed notifications (global) | `GET` | `/api/admin/notifications/failures` | read | no |
| Gym notification history | `GET` | `/api/admin/gyms/{gymId}/notifications` | read | no |
| Deactivate admin | `POST` | `/api/admin/admins/{userId}/deactivate` | **mutating** | yes |

\* audit row written only when the mutation actually changes the recorded state (see each endpoint).

---

## 2. Authentication endpoints

### 2.1 `POST /api/auth/login` — Public

**Request** `LoginRequest`
```json
{ "email": "root@example.com", "password": "Password123!" }
```
Validation: `email` `@NotBlank @Email`; `password` `@NotBlank`.

**200** `AuthResponse`
```json
{
  "accessToken": "eyJ...", "refreshToken": "8Kd3...",
  "tokenType": "Bearer", "expiresIn": 1800,
  "user": { "id": "uuid", "name": "Root Admin", "email": "root@example.com", "role": "SUPER_ADMIN" },
  "gym": null
}
```
**Errors:** `400 VALIDATION_FAILED` (`details[]`), `401 INVALID_CREDENTIALS`, `401 ACCOUNT_DISABLED`.
**Frontend:** require `user.role === "SUPER_ADMIN"`; store `accessToken` + `refreshToken`.

### 2.2 `POST /api/auth/refresh` — Public

**Request** `RefreshTokenRequest`
```json
{ "refreshToken": "8Kd3..." }
```
**200** `AuthResponse` (new access **and** new refresh token — persist both).
**Errors:** `401 INVALID_REFRESH_TOKEN` (invalid/already used), `401 REFRESH_TOKEN_EXPIRED`, `401 ACCOUNT_DISABLED`.

### 2.3 `POST /api/auth/logout` — Public

**Request** `RefreshTokenRequest` → **204** (empty). Always clear client tokens regardless of response.

### 2.4 `GET /api/auth/me` — Authenticated (any role)

**200** `MeResponse` → `{ user, gym }`. For an admin, `gym` is `null`. Use `user.id` for the self-deactivation guard and `user.role` for UX.
**Errors:** `401 UNAUTHENTICATED`.

---

## 3. Admin endpoints

Every endpoint below requires an active `SUPER_ADMIN`. Auth failures: `401 UNAUTHENTICATED` / `ACCOUNT_DISABLED` / `ACCOUNT_ROLE_CHANGED` / `TOKEN_REVOKED`, `403 FORBIDDEN` (non-admin), `503 AUTH_UNAVAILABLE` (transient re-check failure).

### 3.1 `GET /api/admin/dashboard` — read

- **Screen:** Dashboard.
- **Params/body:** none.
- **200** `AdminDashboardResponse`
```json
{
  "totalGyms": 128, "trialGyms": 12, "activeGyms": 96, "pastDueGyms": 8,
  "suspendedGyms": 7, "cancelledGyms": 5, "totalMembers": 18432, "totalUsers": 311,
  "totalNotifications": 90211, "failedNotifications": 143
}
```
- **Business rules:** `totalMembers` = non-archived members; `failedNotifications` = logs with status `FAILED`; **`totalUsers` counts every account, including SUPER_ADMIN accounts**.
- **Errors:** only the auth errors above (no query validation).

### 3.2 `GET /api/admin/gyms` — read

- **Screen:** Gym Management.
- **Query params:** `page` int (def 0), `size` int (def 20, max 100), `q` string (substring over name/owner name/city/email, case-insensitive, truncated to 120), `status` enum `TRIAL|ACTIVE|PAST_DUE|SUSPENDED|CANCELLED`, `tier` enum `STARTER|PRO`.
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
- **Errors:** `400 INVALID_PAGE`, `400 INVALID_PAGE_SIZE`, `400 INVALID_PARAMETER` (bad enum/type value).

### 3.3 `GET /api/admin/gyms/{gymId}` — read

- **Screen:** Gym Details.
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
- **Business rules:** `remaining = max(0, activeMemberLimit - activeMembers)`; `writesAllowed` mirrors the subscription gate; `owners` = the gym's OWNER/STAFF accounts sorted by name.
- **Errors:** `404 GYM_NOT_FOUND`.

### 3.4 `POST /api/admin/gyms/{gymId}/activate` — mutating

- **Screen:** Gym Details / Subscription actions.
- **Body:** none. **Returns:** `200 AdminGymDetail` with `subscriptionStatus = "ACTIVE"` (suspension + grace cleared).
- **Audit:** `SUBSCRIPTION_STATUS_CHANGED` when the status actually changes.
- **Legal from:** `TRIAL`, `PAST_DUE`, `SUSPENDED` → `ACTIVE`.
- **Errors:** `404 GYM_NOT_FOUND`, `409 ILLEGAL_SUBSCRIPTION_TRANSITION`, `409 CONCURRENT_UPDATE`.

### 3.5 `POST /api/admin/gyms/{gymId}/suspend` — mutating

- **Screen:** Gym Details / Subscription actions.
- **Request** `SuspendGymRequest`
```json
{ "reason": "non-payment" }
```
Validation: `reason` **required** (blank/absent → `400 REASON_REQUIRED`), max 500 chars.
- **200** `AdminGymDetail` with `subscriptionStatus = "SUSPENDED"`, `suspensionReason` + `suspendedAt` set.
- **Audit:** `SUBSCRIPTION_STATUS_CHANGED`.
- **Errors:** `400 REASON_REQUIRED`, `400 VALIDATION_FAILED` (>500), `404 GYM_NOT_FOUND`, `409 ILLEGAL_SUBSCRIPTION_TRANSITION`, `409 CONCURRENT_UPDATE`.

### 3.6 `POST /api/admin/gyms/{gymId}/reactivate` — mutating

- **Screen:** Gym Details / Subscription actions.
- **Body:** none. **200** `AdminGymDetail` with `subscriptionStatus = "ACTIVE"` and suspension metadata cleared.
- **Audit:** `SUBSCRIPTION_STATUS_CHANGED` when the status changes.
- **Errors:** `404 GYM_NOT_FOUND`, `409 ILLEGAL_SUBSCRIPTION_TRANSITION`, `409 CONCURRENT_UPDATE`.

### 3.7 `PATCH /api/admin/gyms/{gymId}/subscription` — mutating

- **Screen:** Subscription actions.
- **Request** `AdminUpdateSubscriptionRequest` (all optional)
```json
{ "status": "PAST_DUE", "tier": "STARTER", "graceEndsAt": "2026-12-20T00:00:00Z", "reason": null }
```
| Field | Type | Rules |
|---|---|---|
| `status` | enum | one of the five statuses |
| `tier` | enum | `STARTER` \| `PRO` |
| `graceEndsAt` | Instant | valid only while target is `PAST_DUE`; future and after `trialEndsAt` |
| `reason` | string | required **iff** `status = SUSPENDED`; max 500 |

- **200** `AdminGymDetail` reflecting the new state.
- **Audit:** `SUBSCRIPTION_STATUS_CHANGED` (status/grace changed) and/or `SUBSCRIPTION_TIER_CHANGED`.
- **Legal transitions:** `TRIAL→{ACTIVE,SUSPENDED}`; `ACTIVE→{PAST_DUE,SUSPENDED,CANCELLED}`; `PAST_DUE→{ACTIVE,SUSPENDED,CANCELLED}`; `SUSPENDED→{ACTIVE,CANCELLED}`; `CANCELLED` terminal.
- **Errors:** `400 REASON_REQUIRED` / `INVALID_REASON` / `INVALID_GRACE_PERIOD` / `VALIDATION_FAILED`, `404 GYM_NOT_FOUND`, `409 ILLEGAL_SUBSCRIPTION_TRANSITION` / `CONCURRENT_UPDATE`.

### 3.8 `GET /api/admin/audit` — read

- **Screen:** Audit History.
- **Query params:** `page`, `size`, `gymId` UUID (optional), `action` string exact code (optional), `from` ISO date (inclusive start-of-day in `APP_TIMEZONE`), `to` ISO date (inclusive whole day).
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
- **`details` is a JSON object serialized as a string.** `actorType` is `ADMIN` (with `actorUserId`+`actorEmail`) or `SYSTEM` (both null). `gymId` may be `null` (e.g. `ADMIN_DEACTIVATED`). No gym name is included.
- **Read-only:** no update/delete; `PATCH`/`DELETE` → `405 METHOD_NOT_ALLOWED`.
- **Errors:** `400 INVALID_PAGE` / `INVALID_PAGE_SIZE` / `INVALID_PARAMETER`.

### 3.9 `GET /api/admin/notifications/failures` — read

- **Screen:** Failed Notifications (global).
- **Query params:** `page`, `size`, `gymId` UUID (optional), `since` ISO instant (optional, `createdAt >= since`).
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
- **Business rules:** only `FAILED` rows, newest first, each enriched with `gymName`. No type/date filter beyond `since`.
- **Errors:** `400 INVALID_PAGE` / `INVALID_PAGE_SIZE` / `INVALID_PARAMETER`.

### 3.10 `GET /api/admin/gyms/{gymId}/notifications` — read

- **Screen:** Gym Details → notification history; also Failed Notifications per-gym view.
- **Path:** `gymId` UUID. **Query params:** `page`, `size`, `status` enum `PENDING|SENT|DELIVERED|READ|FAILED` (optional).
- **200** `PageResponse<NotificationResponse>` (same shape as the gym-scoped `/api/notifications`)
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
- **Business rules:** strictly scoped to the supplied `gymId`.
- **Errors:** `404 GYM_NOT_FOUND`, `400 INVALID_PAGE` / `INVALID_PAGE_SIZE`.

### 3.11 `POST /api/admin/admins/{userId}/deactivate` — mutating

- **Screen:** Admin Account Management.
- **Path:** `userId` UUID. **Body:** none. **Success:** `204` (empty).
- **Audit:** `ADMIN_DEACTIVATED` (acting admin as `ADMIN`; target id + email in `details`).
- **Business rules:** self-deactivation → `409 SELF_DEACTIVATION_FORBIDDEN`; target must be an existing `SUPER_ADMIN`, else `404 ADMIN_NOT_FOUND` (OWNER/STAFF ids are not revealed). Deactivation disables the account, revokes all refresh tokens, and advances the access-token generation (old access tokens rejected immediately).
- **Errors:** `404 ADMIN_NOT_FOUND`, `409 SELF_DEACTIVATION_FORBIDDEN`.

---

## 4. Error code → UX handler (all admin endpoints)

| `code` | HTTP | Frontend behaviour |
|---|---|---|
| `UNAUTHENTICATED` | 401 | Silent refresh; if it fails, force re-login |
| `ACCOUNT_DISABLED` | 401 | Force re-login with "account disabled" message |
| `ACCOUNT_ROLE_CHANGED` | 401 | Force re-login; account is no longer admin |
| `TOKEN_REVOKED` | 401 | Force re-login |
| `AUTH_UNAVAILABLE` | 503 | Toast "temporarily unavailable, retry"; no logout |
| `FORBIDDEN` | 403 | "Not authorized" state; do not refresh-loop |
| `VALIDATION_FAILED` | 400 | Map `details[].field` → form inputs |
| `INVALID_PARAMETER` | 400 | Bad query value; reset the offending filter |
| `INVALID_PAGE` / `INVALID_PAGE_SIZE` | 400 | Clamp pagination and retry |
| `REASON_REQUIRED` | 400 | Highlight the suspend reason field |
| `INVALID_REASON` | 400 | Explain reason is only valid for SUSPENDED |
| `INVALID_GRACE_PERIOD` | 400 | Explain grace rules (only PAST_DUE, future, after trial) |
| `GYM_NOT_FOUND` | 404 | Empty "not found" state; return to list |
| `ADMIN_NOT_FOUND` | 404 | "No such administrator" |
| `ILLEGAL_SUBSCRIPTION_TRANSITION` | 409 | Explain the state blocks the action; refresh the gym |
| `SELF_DEACTIVATION_FORBIDDEN` | 409 | Should be prevented in UI; show blocking message |
| `CONCURRENT_UPDATE` | 409 | Toast "record changed, reloading"; refetch and retry |
| `METHOD_NOT_ALLOWED` | 405 | Programming error — surface in dev logs |

---

## 5. Endpoints intentionally NOT used

The following are **not** part of the admin console and must not be called from it: any `/api/...` gym-owner endpoint (a Super Admin token has no `gid` and is rejected), any `/api/internal/**` endpoint (API-key only), and any admin endpoint not listed in §1 above (none exist).
