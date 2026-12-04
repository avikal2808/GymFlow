# GymFlow — Super Admin API Contract

**Audience:** the frontend developer building the Super Admin console.
**Source of truth:** `src/main/java/com/gymflow/backend/web/AdminController.java`, `web/dto/AdminDtos.java`, the admin services (`AdminGymService`, `AdminAuditQueryService`, `AdminNotificationQueryService`, `AdminAccountService`) and `common/GlobalExceptionHandler.java`.
**Scope:** backend contract only. No frontend code is delivered with this document.

> Every endpoint below is implemented and exercised by the Stage 5 integration
> tests. Anything not listed here does **not** exist — in particular there is
> **no** Super Admin registration / creation / promotion endpoint.

---

## 1. Base configuration

- **Base path:** `/api/admin/**`
- **Local backend default:** `http://localhost:8080`
- **Auth header:** `Authorization: Bearer <accessToken>`
- **Roles:** only `SUPER_ADMIN`. There is no per-endpoint role variation.
- **Date/time conventions:** `Instant` fields are ISO-8601 UTC strings
  (e.g. `"2026-12-04T09:15:30Z"`). Query params `from` / `to` on the audit
  endpoint are ISO-8601 **dates** (`"YYYY-MM-DD"`); the `since` param on the
  failures endpoint is an ISO-8601 **instant**.

## 2. Authentication & authorization

Every `/api/admin/**` request passes a dedicated security chain that requires:

1. a cryptographically valid access token (otherwise `401`),
2. an **active** `SUPER_ADMIN` account (`AdminAccessGuard` reloads the account
   per request — a disabled admin's still-valid token is rejected immediately),
3. a **matching token generation** (`atv` claim) — the value is advanced on
   recovery / deactivation, which permanently invalidates older admin tokens,
4. `ROLE_SUPER_ADMIN` (OWNER/STAFF tokens get `403 FORBIDDEN`).

**Tenant rule for consumers:** the target gym is always the **explicit path
variable** (`{gymId}`). The admin API never reads an implicit tenant, so a
console must pass the exact gym id it is acting on. A `SUPER_ADMIN` token has no
gym claim and therefore cannot call the ordinary gym-scoped (`/api/...`) API.

**No admin self-service.** There is no endpoint to create, promote or register an
administrator. Accounts are provisioned out-of-band. The only account mutation is
deactivation (endpoint 11).

## 3. Error format

All failures use the shared envelope (`ApiErrorResponse`):

```json
{
  "timestamp": "2026-12-04T09:15:30.123Z",
  "status": 400,
  "code": "REASON_REQUIRED",
  "message": "A suspension reason is required when suspending a gym",
  "path": "/api/admin/gyms/1f2e.../suspend",
  "requestId": "a1b2c3d4-5e6f-...",
  "details": []
}
```

`details` is an array of `{ "field": "...", "message": "..." }` for validation
errors, otherwise `[]`.

**Common codes**

| HTTP | `code` | Meaning |
|---|---|---|
| 401 | `UNAUTHENTICATED` | Missing/invalid token, or admin account deleted |
| 401 | `ACCOUNT_DISABLED` | Admin account is inactive |
| 401 | `ACCOUNT_ROLE_CHANGED` | Account no longer `SUPER_ADMIN` |
| 401 | `TOKEN_REVOKED` | Token generation no longer matches (`atv` advanced) |
| 403 | `FORBIDDEN` | Valid non-admin token (OWNER/STAFF) |
| 400 | `VALIDATION_FAILED` | Bean Validation on the request body |
| 400 | `INVALID_PARAMETER` | Bad/typoed query or path parameter value |
| 400 | `INVALID_PAGE` / `INVALID_PAGE_SIZE` | Pagination bounds (`page >= 0`, `1 <= size <= 100`) |
| 400 | `REASON_REQUIRED` | Suspension attempted without a reason |
| 400 | `INVALID_REASON` | A reason was supplied for a non-suspension change |
| 400 | `INVALID_GRACE_PERIOD` | Grace period not allowed in the requested state |
| 404 | `GYM_NOT_FOUND` | Unknown `gymId` |
| 404 | `ADMIN_NOT_FOUND` | Deactivation target is not an existing `SUPER_ADMIN` |
| 409 | `ILLEGAL_SUBSCRIPTION_TRANSITION` | Transition not allowed by the lifecycle |
| 409 | `SELF_DEACTIVATION_FORBIDDEN` | Admin tried to deactivate their own account |
| 409 | `CONCURRENT_UPDATE` | Optimistic-lock conflict; reload and retry |
| 405 | `METHOD_NOT_ALLOWED` | Wrong HTTP verb (e.g. `DELETE /api/admin/audit`) |

## 4. Pagination envelope

All list endpoints return the shared `PageResponse<T>`:

```json
{
  "content": [ ... ],
  "page": 0,
  "size": 20,
  "totalElements": 42,
  "totalPages": 3,
  "first": true,
  "last": false
}
```

- Query params: `page` (default `0`, zero-based) and `size` (default `20`, max `100`).
- Lists are sorted newest-first (`createdAt desc`) unless stated otherwise.

---

## 5. Endpoints

### 1) `GET /api/admin/dashboard`

**Purpose:** platform-wide counters for the console landing view.
**Auth/role:** `SUPER_ADMIN`. **Query/body:** none. **Audit entry:** no.

**200 response**

```json
{
  "totalGyms": 128,
  "trialGyms": 12,
  "activeGyms": 96,
  "pastDueGyms": 8,
  "suspendedGyms": 7,
  "cancelledGyms": 5,
  "totalMembers": 18432,
  "totalUsers": 311,
  "totalNotifications": 90211,
  "failedNotifications": 143
}
```

**Business rules:** aggregates only — no tenant-scoped data is returned.
`totalMembers` counts non-archived members; `failedNotifications` counts
notification logs whose status is `FAILED`. `totalUsers` counts **every** user
account (`userRepository.count()`), **including SUPER_ADMIN accounts** — it is
not limited to gym OWNER/STAFF rows.

---

### 2) `GET /api/admin/gyms`

**Purpose:** paginated, searchable gym directory.
**Auth/role:** `SUPER_ADMIN`. **Audit entry:** no.

**Query parameters**

| Name | Type | Required | Notes |
|---|---|---|---|
| `page` | int | no | default `0` |
| `size` | int | no | default `20`, max `100` |
| `q` | string | no | case-insensitive substring match over gym **name**, **owner name**, **city**, **email** (truncated to 120 chars) |
| `status` | enum | no | `TRIAL` \| `ACTIVE` \| `PAST_DUE` \| `SUSPENDED` \| `CANCELLED` |
| `tier` | enum | no | `STARTER` \| `PRO` |

**200 response** — `PageResponse<AdminGymSummary>`:

```json
{
  "content": [
    {
      "id": "1f2e3d4c-...",
      "name": "Iron House",
      "ownerName": "Ravi Kumar",
      "city": "Mumbai",
      "tier": "PRO",
      "activeMemberLimit": 200,
      "subscriptionStatus": "ACTIVE",
      "trialEndsAt": "2026-11-01T00:00:00Z",
      "graceEndsAt": null,
      "suspensionReason": null,
      "suspendedAt": null,
      "createdAt": "2026-05-14T06:20:11Z"
    }
  ],
  "page": 0, "size": 20, "totalElements": 1, "totalPages": 1, "first": true, "last": true
}
```

**Errors:** `400 INVALID_PAGE` / `INVALID_PAGE_SIZE` / `INVALID_PARAMETER`.

---

### 3) `GET /api/admin/gyms/{gymId}`

**Purpose:** full gym detail (profile, subscription state, capacity usage, accounts).
**Auth/role:** `SUPER_ADMIN`. **Path param:** `gymId` (UUID). **Audit entry:** no.

**200 response** — `AdminGymDetail`:

```json
{
  "id": "1f2e3d4c-...",
  "name": "Iron House",
  "ownerName": "Ravi Kumar",
  "phone": "9876543210",
  "email": "owner@ironhouse.example",
  "address": "12 Marine Drive",
  "city": "Mumbai",
  "tier": "PRO",
  "activeMemberLimit": 200,
  "activeMembers": 154,
  "remaining": 46,
  "subscriptionStatus": "ACTIVE",
  "trialEndsAt": "2026-11-01T00:00:00Z",
  "graceEndsAt": null,
  "writesAllowed": true,
  "suspensionReason": null,
  "suspendedAt": null,
  "whatsappNumber": "919876543210",
  "whatsappConnected": true,
  "createdAt": "2026-05-14T06:20:11Z",
  "owners": [
    { "id": "a1b2...", "name": "Ravi Kumar", "email": "owner@ironhouse.example",
      "role": "OWNER", "active": true, "lastLoginAt": "2026-12-03T18:02:00Z" }
  ]
}
```

**Business rules:** `remaining = max(0, activeMemberLimit - activeMembers)`;
`writesAllowed` mirrors the subscription gate (false when suspended or the grace
period has elapsed). `owners` lists the gym's OWNER/STAFF accounts sorted by name.
**Errors:** `404 GYM_NOT_FOUND`.

---

### 4) `POST /api/admin/gyms/{gymId}/activate`

**Purpose:** transition a gym's subscription to `ACTIVE`.
**Auth/role:** `SUPER_ADMIN`. **Body:** none. **Audit entry:** yes
(`SUBSCRIPTION_STATUS_CHANGED`) when the status actually changes.

**200 response:** `AdminGymDetail` (as above) with `subscriptionStatus = "ACTIVE"`.

**Business rules:** delegates to the authoritative lifecycle. Only legal
transitions apply (`TRIAL → ACTIVE`, `PAST_DUE → ACTIVE`, `SUSPENDED → ACTIVE`);
entering `ACTIVE` clears `suspensionReason`, `suspendedAt` and `graceEndsAt`.
**Errors:** `404 GYM_NOT_FOUND`, `409 ILLEGAL_SUBSCRIPTION_TRANSITION`,
`409 CONCURRENT_UPDATE`.

---

### 5) `POST /api/admin/gyms/{gymId}/suspend`

**Purpose:** suspend a gym's subscription.
**Auth/role:** `SUPER_ADMIN`. **Audit entry:** yes (`SUBSCRIPTION_STATUS_CHANGED`).

**Request body**

```json
{ "reason": "non-payment" }
```

| Field | Type | Required | Validation |
|---|---|---|---|
| `reason` | string | **yes** (blank/absent → `400 REASON_REQUIRED`) | max 500 chars |

**200 response:** `AdminGymDetail` with `subscriptionStatus = "SUSPENDED"`,
`suspensionReason` and `suspendedAt` populated.

**Errors:** `400 REASON_REQUIRED`, `400 VALIDATION_FAILED` (>500 chars),
`404 GYM_NOT_FOUND`, `409 ILLEGAL_SUBSCRIPTION_TRANSITION` (e.g. from
`CANCELLED`), `409 CONCURRENT_UPDATE`.

---

### 6) `POST /api/admin/gyms/{gymId}/reactivate`

**Purpose:** reactivate a suspended gym (equivalent to `SUSPENDED → ACTIVE`).
**Auth/role:** `SUPER_ADMIN`. **Body:** none. **Audit entry:** yes
(`SUBSCRIPTION_STATUS_CHANGED`) when the status changes.

**200 response:** `AdminGymDetail` with `subscriptionStatus = "ACTIVE"` and
suspension metadata cleared.

**Errors:** `404 GYM_NOT_FOUND`, `409 ILLEGAL_SUBSCRIPTION_TRANSITION`,
`409 CONCURRENT_UPDATE`.

---

### 7) `PATCH /api/admin/gyms/{gymId}/subscription`

**Purpose:** change subscription status, tier and/or grace end date in one call.
**Auth/role:** `SUPER_ADMIN`. **Audit entry:** yes — `SUBSCRIPTION_STATUS_CHANGED`
(status and/or grace changed) and/or `SUBSCRIPTION_TIER_CHANGED`.

**Request body** (all fields optional)

```json
{ "status": "PAST_DUE", "tier": "STARTER", "graceEndsAt": "2026-12-20T00:00:00Z", "reason": null }
```

| Field | Type | Required | Notes |
|---|---|---|---|
| `status` | enum | no | `TRIAL` \| `ACTIVE` \| `PAST_DUE` \| `SUSPENDED` \| `CANCELLED` |
| `tier` | enum | no | `STARTER` \| `PRO` |
| `graceEndsAt` | Instant | no | only valid while `PAST_DUE`; must be in the future and after `trialEndsAt` |
| `reason` | string | required **iff** `status = SUSPENDED` | max 500 chars |

**200 response:** `AdminGymDetail` reflecting the new state.

**Business rules**

- Transition table: `TRIAL → {ACTIVE, SUSPENDED}`;
  `ACTIVE → {PAST_DUE, SUSPENDED, CANCELLED}`;
  `PAST_DUE → {ACTIVE, SUSPENDED, CANCELLED}`;
  `SUSPENDED → {ACTIVE, CANCELLED}`; `CANCELLED` is terminal.
- A `reason` supplied for a non-`SUSPENDED` target is rejected (`INVALID_REASON`).
- A tier change only updates `activeMemberLimit`; existing members/records are
  never touched, and downgrades that exceed the new limit keep reads working.

**Errors:** `400 REASON_REQUIRED` / `INVALID_REASON` / `INVALID_GRACE_PERIOD` /
`VALIDATION_FAILED`, `404 GYM_NOT_FOUND`, `409 ILLEGAL_SUBSCRIPTION_TRANSITION` /
`CONCURRENT_UPDATE`.

---

### 8) `GET /api/admin/audit`

**Purpose:** read-only, paginated administrative action history.
**Auth/role:** `SUPER_ADMIN`. **Audit entry:** no (this is the reader).

**Query parameters**

| Name | Type | Required | Notes |
|---|---|---|---|
| `page` | int | no | default `0` |
| `size` | int | no | default `20`, max `100` |
| `gymId` | UUID | no | filter by target gym |
| `action` | string | no | exact action code (e.g. `SUBSCRIPTION_STATUS_CHANGED`) |
| `from` | date | no | inclusive, interpreted at start of day in `APP_TIMEZONE` |
| `to` | date | no | inclusive (whole day) |

**200 response** — `PageResponse<AdminAuditEntry>`:

```json
{
  "content": [
    {
      "id": "9c8b7a6d-...",
      "actorType": "ADMIN",
      "actorUserId": "a1b2c3d4-...",
      "actorEmail": "root@example.com",
      "gymId": "1f2e3d4c-...",
      "action": "SUBSCRIPTION_STATUS_CHANGED",
      "reason": "non-payment",
      "details": "{\"previousStatus\":\"ACTIVE\",\"newStatus\":\"SUSPENDED\",\"suspensionReason\":\"non-payment\"}",
      "createdAt": "2026-12-04T09:15:30Z"
    }
  ],
  "page": 0, "size": 20, "totalElements": 1, "totalPages": 1, "first": true, "last": true
}
```

**Business rules**

- `actorType` is `ADMIN` (with `actorUserId` + `actorEmail`) or `SYSTEM`
  (both null). `gymId` may be `null` for platform-level actions
  (e.g. `ADMIN_DEACTIVATED`).
- `details` is a JSON object **serialized as a string**; parse it client-side if
  you need structured fields. Only a safe whitelist of scalar keys is ever
  stored (no secrets, tokens, credentials or API keys).
- The history is strictly append-only: there is **no** update/delete endpoint.
  `PATCH`/`DELETE` return `405 METHOD_NOT_ALLOWED`.

**Errors:** `400 INVALID_PAGE` / `INVALID_PAGE_SIZE` / `INVALID_PARAMETER`.

---

### 9) `GET /api/admin/notifications/failures`

**Purpose:** platform-wide feed of failed notifications.
**Auth/role:** `SUPER_ADMIN`. **Audit entry:** no.

**Query parameters**

| Name | Type | Required | Notes |
|---|---|---|---|
| `page` | int | no | default `0` |
| `size` | int | no | default `20`, max `100` |
| `gymId` | UUID | no | restrict to one gym |
| `since` | Instant | no | only failures created at/after this instant |

**200 response** — `PageResponse<AdminNotificationEntry>`:

```json
{
  "content": [
    {
      "id": "3d4e5f6a-...",
      "gymId": "1f2e3d4c-...",
      "gymName": "Iron House",
      "memberId": "77aa...",
      "type": "EXPIRY_7D",
      "status": "FAILED",
      "errorMessage": "recipient not on WhatsApp",
      "cost": 0.00,
      "sentAt": null,
      "createdAt": "2026-12-04T08:00:00Z"
    }
  ],
  "page": 0, "size": 20, "totalElements": 1, "totalPages": 1, "first": true, "last": true
}
```

**Business rules:** only rows whose status is `FAILED` are returned, newest first,
each enriched with `gymName`.
**Errors:** `400 INVALID_PAGE` / `INVALID_PAGE_SIZE` / `INVALID_PARAMETER`.

---

### 10) `GET /api/admin/gyms/{gymId}/notifications`

**Purpose:** a single gym's notification history.
**Auth/role:** `SUPER_ADMIN`. **Path param:** `gymId` (UUID). **Audit entry:** no.

**Query parameters**

| Name | Type | Required | Notes |
|---|---|---|---|
| `page` | int | no | default `0` |
| `size` | int | no | default `20`, max `100` |
| `status` | enum | no | `PENDING` \| `SENT` \| `DELIVERED` \| `READ` \| `FAILED` |

**200 response** — `PageResponse<NotificationResponse>` (the same shape the
gym-scoped `/api/notifications` endpoint returns):

```json
{
  "content": [
    {
      "id": "3d4e5f6a-...",
      "memberId": "77aa...",
      "membershipId": "88bb...",
      "type": "PAYMENT_REMINDER",
      "templateName": "payment_due",
      "status": "SENT",
      "providerMessageId": "wamid.HBg...",
      "errorMessage": null,
      "cost": 0.85,
      "sentAt": "2026-12-04T08:00:00Z",
      "deliveredAt": "2026-12-04T08:00:05Z",
      "readAt": null,
      "createdAt": "2026-12-04T08:00:00Z"
    }
  ],
  "page": 0, "size": 20, "totalElements": 1, "totalPages": 1, "first": true, "last": true
}
```

**Business rules:** results are strictly scoped to the supplied `gymId`; no other
tenant's rows are ever returned.
**Errors:** `404 GYM_NOT_FOUND`, `400 INVALID_PAGE` / `INVALID_PAGE_SIZE`.

---

### 11) `POST /api/admin/admins/{userId}/deactivate`

**Purpose:** disable another administrator account and immediately revoke its
tokens. **Auth/role:** `SUPER_ADMIN`. **Path param:** `userId` (UUID).
**Body:** none. **Audit entry:** yes (`ADMIN_DEACTIVATED`).

**204 response:** empty body.

**Business rules**

- The caller cannot deactivate their own account (`409 SELF_DEACTIVATION_FORBIDDEN`).
- The target must be an existing `SUPER_ADMIN`; any other id (including an
  OWNER/STAFF id) or an unknown id returns `404 ADMIN_NOT_FOUND` so ordinary
  accounts are not revealed.
- Deactivation sets the account inactive, revokes all refresh tokens **and**
  advances the access-token generation, so every token issued before the call is
  rejected on the next request (the account is disabled, so it also cannot log in).
- The audit row records the acting admin (as `ADMIN`) and the target id + email.

**Errors:** `404 ADMIN_NOT_FOUND`, `409 SELF_DEACTIVATION_FORBIDDEN`.

---

## 6. Quick reference

| # | Method & path | Body / query | Success | Audit |
|---|---|---|---|---|
| 1 | `GET /api/admin/dashboard` | — | 200 | no |
| 2 | `GET /api/admin/gyms` | `page,size,q,status,tier` | 200 | no |
| 3 | `GET /api/admin/gyms/{gymId}` | — | 200 | no |
| 4 | `POST /api/admin/gyms/{gymId}/activate` | — | 200 | yes |
| 5 | `POST /api/admin/gyms/{gymId}/suspend` | `{reason}` (required) | 200 | yes |
| 6 | `POST /api/admin/gyms/{gymId}/reactivate` | — | 200 | yes |
| 7 | `PATCH /api/admin/gyms/{gymId}/subscription` | `{status?,tier?,graceEndsAt?,reason?}` | 200 | yes |
| 8 | `GET /api/admin/audit` | `page,size,gymId,action,from,to` | 200 | no |
| 9 | `GET /api/admin/notifications/failures` | `page,size,gymId,since` | 200 | no |
| 10 | `GET /api/admin/gyms/{gymId}/notifications` | `page,size,status` | 200 | no |
| 11 | `POST /api/admin/admins/{userId}/deactivate` | — | 204 | yes |

## 7. Not implemented (do not build against these)

- Super Admin registration / creation / promotion endpoints.
- GymFlow subscription **payment collection / billing ledger** (only member dues
  exist under `/api/...`, and those are a different concern).
- Any update or delete operation on the audit trail.
- Any tenant-scoped admin endpoint that infers the gym implicitly — the gym id is
  always supplied explicitly.
