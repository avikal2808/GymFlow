# GymFlow API Reference

Base URL (local): `http://localhost:8080`

All request and response bodies are JSON unless stated otherwise. CSV endpoints produce/consume `text/csv`.

---

## Conventions

### Authentication

Send the access token as a Bearer token:

```
Authorization: Bearer <accessToken>
```

Access tokens live for 30 minutes by default. Refresh tokens live for 30 days and rotate on every use. The internal automation API uses a different header (`X-Internal-Api-Key`) and is documented separately.

### Tenant isolation

The authenticated token contains the gym id. **Never send a gym id in a request body or query string for owner endpoints.** Every query is scoped to the token's gym. Requesting another gym's member, plan, membership or payment returns `404` (the API does not reveal whether the record exists).

### Dates, times and money

- Calendar dates: `YYYY-MM-DD` (for example `2026-11-30`).
- Timestamps: ISO-8601 UTC (for example `2026-11-27T17:20:00Z`).
- Membership end dates are **inclusive**.
- Money is a JSON number with two decimals, in INR (for example `1500.00`).

### Pagination

List endpoints that paginate return:

```json
{
  "content": [],
  "page": 0,
  "size": 20,
  "totalElements": 0,
  "totalPages": 0,
  "first": true,
  "last": true
}
```

`page` is zero-based. Maximum `size` is 100 unless stated otherwise.

### Errors

Every failure uses the same envelope:

```json
{
  "timestamp": "2026-11-27T17:20:00Z",
  "status": 400,
  "code": "VALIDATION_FAILED",
  "message": "Validation failed",
  "path": "/api/members",
  "requestId": "5b0e6c3e-2f47-4e8b-9f0e-2b3a7a4c1234",
  "details": [
    { "field": "name", "message": "Member name is required" }
  ]
}
```

`requestId` is also returned in the `X-Request-Id` response header and is useful when reporting a problem.

### Common enums

| Enum | Values |
|---|---|
| `MemberStatus` | `ACTIVE`, `EXPIRING_SOON`, `EXPIRED`, `UPCOMING`, `NO_PLAN`, `ARCHIVED` |
| `PeriodStatus` | `ACTIVE`, `EXPIRING_SOON`, `UPCOMING`, `EXPIRED`, `CANCELLED` |
| `PaymentMethod` | `CASH`, `UPI`, `BANK_TRANSFER`, `CARD`, `OTHER` |
| `Gender` | `MALE`, `FEMALE`, `OTHER` |
| `GymTier` | `STARTER`, `PRO` |
| `SubscriptionStatus` | `TRIAL`, `ACTIVE`, `PAST_DUE`, `SUSPENDED`, `CANCELLED` |
| `NotificationType` | `EXPIRY_7D`, `EXPIRY_3D`, `EXPIRY_1D`, `PAYMENT_REMINDER`, `WELCOME`, `RENEWAL_CONFIRMATION`, `MANUAL` |
| `NotificationStatus` | `PENDING`, `SENT`, `DELIVERED`, `READ`, `FAILED` |

---

## Health

### `GET /api/health` (public)

```json
{
  "status": "UP",
  "service": "gymflow-backend",
  "time": "2026-11-27T17:20:00Z"
}
```

`GET /actuator/health` is also public and is used by container health checks.

---

## Authentication

### `POST /api/auth/login` (public)

```json
{
  "email": "owner@gymflow.app",
  "password": "Password123!"
}
```

`200 OK`

```json
{
  "accessToken": "eyJhbGciOiJIUzI1NiJ9...",
  "refreshToken": "8fH3...",
  "tokenType": "Bearer",
  "expiresIn": 1800,
  "user": {
    "id": "15884304-01e8-4dbf-b0fb-caa270b3bec5",
    "name": "Avikal Pandey",
    "email": "owner@gymflow.app",
    "role": "OWNER"
  },
  "gym": {
    "id": "35460522-c566-4f4a-b73d-be2e90558b4b",
    "name": "Iron Pulse Fitness",
    "tier": "PRO",
    "subscriptionStatus": "ACTIVE"
  }
}
```

Errors: `401 INVALID_CREDENTIALS`, `401 ACCOUNT_DISABLED`, `400 VALIDATION_FAILED`.

### `POST /api/auth/refresh` (public)

```json
{ "refreshToken": "8fH3..." }
```

Returns the same shape as login with a **new** access token and a **new** refresh token. The old refresh token is revoked. Reusing it returns `401 INVALID_REFRESH_TOKEN`; an expired token returns `401 REFRESH_TOKEN_EXPIRED`.

### `POST /api/auth/logout` (public)

```json
{ "refreshToken": "8fH3..." }
```

`204 No Content`. Revokes the refresh token if it exists. Idempotent.

### `GET /api/auth/me`

```json
{
  "user": {
    "id": "15884304-01e8-4dbf-b0fb-caa270b3bec5",
    "name": "Avikal Pandey",
    "email": "owner@gymflow.app",
    "role": "OWNER"
  },
  "gym": {
    "id": "35460522-c566-4f4a-b73d-be2e90558b4b",
    "name": "Iron Pulse Fitness",
    "tier": "PRO",
    "subscriptionStatus": "ACTIVE"
  }
}
```

### `POST /api/auth/change-password`

```json
{
  "currentPassword": "Password123!",
  "newPassword": "NewStrongPass456!"
}
```

`204 No Content`. Revokes all existing refresh tokens. Errors: `400 INVALID_CURRENT_PASSWORD`, `400 PASSWORD_UNCHANGED`.

---

## Gym profile

### `GET /api/gym`

```json
{
  "id": "35460522-c566-4f4a-b73d-be2e90558b4b",
  "name": "Iron Pulse Fitness",
  "ownerName": "Avikal Pandey",
  "phone": "9876543210",
  "email": "owner@gymflow.app",
  "address": "12 MG Road",
  "city": "Indore",
  "tier": "PRO",
  "activeMemberLimit": 200,
  "subscriptionStatus": "ACTIVE",
  "trialEndsAt": null,
  "graceEndsAt": null,
  "whatsappNumber": "9876543210",
  "whatsappConnected": true,
  "createdAt": "2026-11-20T10:00:00Z"
}
```

### `PUT /api/gym`

```json
{
  "name": "Iron Pulse Fitness",
  "ownerName": "Avikal Pandey",
  "phone": "9876543210",
  "email": "owner@gymflow.app",
  "address": "12 MG Road",
  "city": "Indore",
  "whatsappNumber": "9876543210",
  "whatsappConnected": true
}
```

Tier, subscription status and member limit are **not** owner-editable.

### `GET /api/gym/usage`

```json
{
  "gymId": "35460522-c566-4f4a-b73d-be2e90558b4b",
  "tier": "PRO",
  "memberLimit": 200,
  "membersUsed": 9,
  "remaining": 191,
  "subscriptionStatus": "ACTIVE",
  "trialEndsAt": null,
  "graceEndsAt": null,
  "writesAllowed": true
}
```

---

## Membership plans

### `GET /api/plans?includeArchived=false`

Returns an array (not paginated).

```json
[
  {
    "id": "5ddbe3d6-1392-4908-8327-88c09279a2c7",
    "name": "Monthly",
    "durationMonths": 1,
    "price": 1500.00,
    "description": "1 month membership",
    "archived": false,
    "createdAt": "2026-11-20T10:00:00Z"
  }
]
```

### `POST /api/plans`

```json
{
  "name": "Quarterly",
  "durationMonths": 3,
  "price": 4000.00,
  "description": "3 month membership"
}
```

`201 Created`. `durationMonths` must be 1–36. Names are unique per gym among non-archived plans (`409 PLAN_NAME_TAKEN`).

### `GET /api/plans/{planId}`

Returns one plan.

### `PUT /api/plans/{planId}`

Same body as create. Existing memberships keep their name and fee snapshot.

### `DELETE /api/plans/{planId}`

Archives the plan (soft delete) and returns the updated plan. Archived plans cannot be assigned to new memberships. History keeps working.

### `POST /api/plans/{planId}/restore`

Restores an archived plan. Returns `409 PLAN_NAME_TAKEN` if another active plan already uses the name.

---

## Members

### `GET /api/members`

Query parameters:

| Parameter | Default | Notes |
|---|---|---|
| `q` | — | Matches name, phone digits or email |
| `status` | — | One of `MemberStatus`. `ARCHIVED` automatically searches archived members |
| `archived` | `false` | `true` returns archived members; omit/false returns active members |
| `page` | `0` | Zero-based |
| `size` | `20` | 1–100 |
| `sort` | `name` | `name`, `joinDate`, `createdAt`, `status`, `outstanding`, `expiry` |
| `direction` | `asc` | `asc` or `desc` |

Example:

```
GET /api/members?q=priya&status=EXPIRING_SOON&page=0&size=20
```

```json
{
  "content": [
    {
      "id": "8762d91b-ba05-4162-8511-23aea883ec20",
      "name": "Priya Verma",
      "phone": "9000000002",
      "email": "priya@example.com",
      "gender": "FEMALE",
      "dateOfBirth": null,
      "joinDate": "2026-10-31",
      "address": null,
      "notes": null,
      "whatsappOptIn": true,
      "archived": false,
      "archivedAt": null,
      "status": "EXPIRING_SOON",
      "currentPlanName": "Monthly",
      "membershipStart": "2026-11-01",
      "membershipEnd": "2026-11-30",
      "daysUntilExpiry": 3,
      "totalBilled": 1500.00,
      "totalPaid": 1500.00,
      "outstandingBalance": 0.00,
      "createdAt": "2026-10-31T10:00:00Z",
      "updatedAt": "2026-10-31T10:00:00Z"
    }
  ],
  "page": 0,
  "size": 20,
  "totalElements": 1,
  "totalPages": 1,
  "first": true,
  "last": true
}
```

`daysUntilExpiry` is negative for expired memberships and can be `null` when the member has no plan.

### `POST /api/members`

```json
{
  "name": "Rahul Sharma",
  "phone": "+91 98765 43210",
  "email": "rahul@example.com",
  "gender": "MALE",
  "dateOfBirth": "1995-04-12",
  "joinDate": "2026-11-27",
  "address": "12 MG Road, Indore",
  "notes": "Morning batch",
  "whatsappOptIn": true
}
```

`201 Created` with the member response. `phone` is normalised to digits. Duplicate phone → `409 DUPLICATE_PHONE`. Limit reached → `409 MEMBER_LIMIT_REACHED`.

Only `name` and `phone` are required. `joinDate` defaults to today and cannot be in the future.

### `GET /api/members/{memberId}`

Returns one member.

### `GET /api/members/{memberId}/profile`

```json
{
  "member": { "...": "same as member response" },
  "memberships": [
    {
      "id": "85e4d8ba-6662-4306-8ff7-2b5c141a848b",
      "memberId": "8762d91b-ba05-4162-8511-23aea883ec20",
      "planId": "5ddbe3d6-1392-4908-8327-88c09279a2c7",
      "planName": "Monthly",
      "durationMonths": 1,
      "startDate": "2026-11-01",
      "endDate": "2026-11-30",
      "totalFee": 1500.00,
      "paidAmount": 1500.00,
      "outstandingBalance": 0.00,
      "status": "EXPIRING_SOON",
      "daysRemaining": 3,
      "cancelled": false,
      "cancelledAt": null,
      "cancelledReason": null,
      "createdAt": "2026-10-31T10:00:00Z"
    }
  ],
  "payments": ["...payment responses..."],
  "notifications": ["...latest 20 notification responses..."],
  "balance": {
    "memberId": "8762d91b-ba05-4162-8511-23aea883ec20",
    "totalBilled": 1500.00,
    "totalPaid": 1500.00,
    "outstandingBalance": 0.00,
    "membershipCount": 1
  }
}
```

### `PUT /api/members/{memberId}`

Same body as create. `whatsappOptIn` is only changed when supplied. Archive state is not changed here.

### `POST /api/members/{memberId}/archive`

Returns the member with `archived: true` and `status: "ARCHIVED"`. History is preserved. Frees a plan slot.

### `POST /api/members/{memberId}/restore`

Returns the restored member. `409 MEMBER_LIMIT_REACHED` if the gym is full; `409 DUPLICATE_PHONE` if the phone is now used by another active member.

---

## Memberships

### `GET /api/members/{memberId}/memberships`

Returns every membership (including cancelled), newest start first.

### `GET /api/members/{memberId}/memberships/current`

Returns the membership covering today. `404 NO_ACTIVE_MEMBERSHIP` if there is none.

### `GET /api/members/{memberId}/renewal-quote?planId={planId}`

```json
{
  "memberId": "8762d91b-ba05-4162-8511-23aea883ec20",
  "planId": "5ddbe3d6-1392-4908-8327-88c09279a2c7",
  "planName": "Monthly",
  "durationMonths": 1,
  "fee": 1500.00,
  "startDate": "2026-12-01",
  "endDate": "2026-12-31",
  "currentOutstanding": 0.00,
  "totalPayableAfterRenewal": 1500.00
}
```

### `POST /api/members/{memberId}/memberships`

Assigns a new membership.

```json
{
  "planId": "5ddbe3d6-1392-4908-8327-88c09279a2c7",
  "startDate": "2026-11-27",
  "totalFee": 1500.00,
  "notes": "Paid in cash"
}
```

`startDate` and `totalFee` are optional (defaults: today and the plan price). Returns `201` with the membership response. Overlaps → `409 MEMBERSHIP_OVERLAP`; archived plan → `409 PLAN_ARCHIVED`; archived member → `409 MEMBER_ARCHIVED`.

### `POST /api/members/{memberId}/memberships/renew`

```json
{
  "planId": "5ddbe3d6-1392-4908-8327-88c09279a2c7",
  "totalFee": 1500.00,
  "notes": "Early renewal"
}
```

Starts the day after the latest expiry for early renewals, or today when expired. Returns `201`.

### `POST /api/memberships/{membershipId}/cancel`

```json
{ "reason": "Created by mistake" }
```

Cancels a membership that has **no payments**. `409 MEMBERSHIP_HAS_PAYMENTS` otherwise.

---

## Payments

### `POST /api/members/{memberId}/payments`

```json
{
  "membershipId": "85e4d8ba-6662-4306-8ff7-2b5c141a848b",
  "amount": 500.00,
  "method": "UPI",
  "reference": "UPI-4471",
  "notes": "Part payment",
  "paidAt": "2026-11-27T17:00:00Z"
}
```

`201 Created`:

```json
{
  "id": "f1a3b030-60d3-48e8-8411-70e576c92c12",
  "memberId": "8762d91b-ba05-4162-8511-23aea883ec20",
  "memberName": "Priya Verma",
  "membershipId": "85e4d8ba-6662-4306-8ff7-2b5c141a848b",
  "planName": "Monthly",
  "amount": 500.00,
  "method": "UPI",
  "reference": "UPI-4471",
  "notes": "Part payment",
  "paidAt": "2026-11-27T17:00:00Z",
  "createdAt": "2026-11-27T17:00:01Z"
}
```

Rules:

- `amount` must be positive and cannot exceed the membership's outstanding balance (`400 PAYMENT_EXCEEDS_OUTSTANDING`).
- A fully paid membership rejects further payments (`409 MEMBERSHIP_FULLY_PAID`).
- A cancelled membership rejects payments (`409 MEMBERSHIP_CANCELLED`).
- `paidAt` defaults to now and supports back-dating.
- **There is no update or delete endpoint.** The ledger is immutable.

### `GET /api/members/{memberId}/payments`

Returns all payments for a member, newest first.

### `GET /api/payments`

Query parameters: `from` (date), `to` (date, inclusive), `method`, `memberId`, `page`, `size`.

```
GET /api/payments?from=2026-11-01&to=2026-11-30&method=UPI&page=0&size=20
```

Returns a paginated payment response.

### `GET /api/payments/{paymentId}`

Returns one payment.

---

## Dashboard

### `GET /api/dashboard/summary`

```json
{
  "gymId": "35460522-c566-4f4a-b73d-be2e90558b4b",
  "gymName": "Iron Pulse Fitness",
  "totalMembers": 9,
  "activeMembers": 6,
  "expiringSoonMembers": 2,
  "expiredMembers": 1,
  "noPlanMembers": 1,
  "archivedMembers": 1,
  "todayCollections": 4500.00,
  "totalOutstanding": 14000.00,
  "totalCollected": 23500.00,
  "membershipLimit": {
    "tier": "PRO",
    "limit": 200,
    "used": 9,
    "remaining": 191,
    "writesAllowed": true
  },
  "wallet": {
    "balance": 498.30,
    "lowBalance": false,
    "lowBalanceThreshold": 50.00
  },
  "recentPayments": [
    {
      "id": "1c66d686-7725-43be-b47e-9ba2ce3351a7",
      "memberId": "9b32a794-bade-4647-9e6d-2f26363cd09b",
      "memberName": "Pooja Nair",
      "planName": "Monthly",
      "amount": 1500.00,
      "method": "CARD",
      "paidAt": "2026-11-27T16:12:58Z"
    }
  ],
  "recentNotifications": ["...latest 10 notification responses..."]
}
```

`activeMembers` includes members who are `EXPIRING_SOON`. "Today" is evaluated in `APP_TIMEZONE`.

---

## CSV

### `GET /api/members/import/template`

Downloads a CSV template with the supported header and a sample row.

### `POST /api/members/import`

`multipart/form-data`, field name `file`.

```bash
curl -X POST http://localhost:8080/api/members/import \
  -H "Authorization: Bearer $TOKEN" \
  -F "file=@members.csv;type=text/csv"
```

Supported columns (case-insensitive, spaces/underscores normalised):

| Column | Required | Notes |
|---|---|---|
| `name` | yes | Member name |
| `phone` | yes | 10–15 digits; `+91` accepted |
| `email` | no | Validated format |
| `gender` | no | `MALE`, `FEMALE`, `OTHER` |
| `date_of_birth` | no | `YYYY-MM-DD` or `DD/MM/YYYY` |
| `join_date` | no | Defaults to today; cannot be future |
| `address` | no | |
| `notes` | no | |
| `whatsapp_opt_in` | no | `true/false`, `yes/no`, `1/0`; default `true` |
| `plan` | no | Must match an active plan name |
| `plan_start` | no | Defaults to join date |
| `total_fee` | no | Defaults to plan price |

Response:

```json
{
  "totalRows": 5,
  "imported": 2,
  "skipped": 1,
  "failed": 2,
  "rows": [
    { "rowNumber": 2, "name": "CSV Alpha", "phone": "9333333333", "status": "IMPORTED", "message": "Member imported" },
    { "rowNumber": 3, "name": "CSV Beta", "phone": "919333333333", "status": "DUPLICATE", "message": "Duplicate phone number within this file" },
    { "rowNumber": 4, "name": "CSV Bad", "phone": "12", "status": "INVALID", "message": "Enter a valid phone number with 10 to 15 digits" },
    { "rowNumber": 5, "name": "CSV Gamma", "phone": "9444444444", "status": "IMPORTED", "message": "Member imported" },
    { "rowNumber": 6, "name": "CSV Delta", "phone": "9555555555", "status": "INVALID", "message": "Plan 'Nonexistent' does not exist" }
  ]
}
```

Row statuses: `IMPORTED`, `DUPLICATE`, `INVALID`, `LIMIT_REACHED`.

Limits: 5 MB file, 2,000 data rows.

### `GET /api/members/export`

Query parameters: `q`, `status`, `archived` (default `false`).

Returns `text/csv` with:

```
Name,Phone,Email,Gender,DateOfBirth,JoinDate,Address,Notes,WhatsAppOptIn,Status,CurrentPlan,MembershipStart,MembershipEnd,TotalBilled,TotalPaid,OutstandingBalance,Archived
```

---

## Wallet

### `GET /api/wallet`

```json
{
  "gymId": "35460522-c566-4f4a-b73d-be2e90558b4b",
  "balance": 498.30,
  "lowBalanceThreshold": 50.00,
  "lowBalance": false,
  "recentTransactions": [
    {
      "id": "0f35f4e6-0b2e-4bb8-b6ff-9abbda666977",
      "type": "DEDUCTION",
      "amount": 0.85,
      "balanceAfter": 498.30,
      "description": "WhatsApp EXPIRY_7D",
      "reference": "EXPIRY_7D:17f4e114-...:2026-12-04",
      "createdAt": "2026-11-27T17:16:01Z"
    }
  ]
}
```

### `GET /api/wallet/transactions?page=0&size=20`

Paginated wallet ledger.

---

## Notification history

### `GET /api/notifications`

Query parameters: `memberId`, `type`, `status`, `page`, `size`.

```json
{
  "id": "9776a5fa-1949-4270-8a8d-5a87cfac4ce0",
  "memberId": "b350a922-c14e-498f-a293-99d6fc5b3d38",
  "membershipId": "17f4e114-eb00-4d4e-840b-a16f807cc77b",
  "type": "EXPIRY_7D",
  "templateName": "gymflow_expiry_7d",
  "status": "DELIVERED",
  "providerMessageId": "wamid.test.100",
  "errorMessage": null,
  "cost": 0.85,
  "sentAt": "2026-11-27T17:16:30Z",
  "deliveredAt": "2026-11-27T17:16:40Z",
  "readAt": null,
  "createdAt": "2026-11-27T17:16:30Z"
}
```

---

## Internal automation API (n8n)

Every endpoint requires:

```
X-Internal-Api-Key: <INTERNAL_API_KEY>
```

These endpoints are for trusted platform automation. Unlike owner endpoints, they take an explicit `gymId` because the caller is a service, not a gym user.

### `POST /api/internal/gyms`

Creates a gym and its owner account (onboarding).

```json
{
  "gymName": "Downtown Fitness",
  "ownerName": "Gym Owner",
  "email": "owner@downtown.example",
  "password": "StrongPass123!",
  "phone": "9876500000",
  "city": "Indore",
  "tier": "STARTER",
  "walletBalance": 250.00
}
```

`201 Created`:

```json
{
  "gymId": "...",
  "userId": "...",
  "email": "owner@downtown.example",
  "tier": "STARTER",
  "memberLimit": 100,
  "subscriptionStatus": "TRIAL"
}
```

The gym starts on a 14-day trial. `EMAIL_ALREADY_REGISTERED` (409) if the email already has an account.

### `GET /api/internal/gyms/{gymId}`

Returns gym, tier, subscription state, limit and wallet balance.

### `PATCH /api/internal/gyms/{gymId}/subscription`

```json
{
  "status": "PAST_DUE",
  "tier": "PRO",
  "graceEndsAt": "2026-12-12T00:00:00Z"
}
```

Any field can be omitted. Setting `ACTIVE` clears the grace date.

### `GET /api/internal/gyms/{gymId}/wallet`

Returns the same wallet shape as `GET /api/wallet`.

### `POST /api/internal/gyms/{gymId}/wallet/top-ups`

```json
{
  "amount": 500.00,
  "description": "Monthly top-up",
  "reference": "PAY-1234"
}
```

Returns the updated wallet. Amount must be at least `1.00`.

### `GET /api/internal/reminders/eligible`

Query parameters: `gymId` (required), `type` (default `EXPIRY_7D`), `limit` (default 50, max 200).

`type` may be `EXPIRY_7D`, `EXPIRY_3D`, `EXPIRY_1D` or `PAYMENT_REMINDER`.

```json
[
  {
    "gymId": "...",
    "memberId": "b350a922-c14e-498f-a293-99d6fc5b3d38",
    "memberName": "Vikram Singh",
    "phone": "9000000005",
    "membershipId": "17f4e114-eb00-4d4e-840b-a16f807cc77b",
    "planName": "Quarterly",
    "startDate": "2026-09-05",
    "endDate": "2026-12-04",
    "daysUntilExpiry": 7,
    "outstandingBalance": 3000.00,
    "type": "EXPIRY_7D",
    "idempotencyKey": "EXPIRY_7D:17f4e114-eb00-4d4e-840b-a16f807cc77b:2026-12-04",
    "templateParameters": [
      "Iron Pulse Fitness",
      "Vikram Singh",
      "Quarterly",
      "2026-12-04",
      "3000.00"
    ]
  }
]
```

Members who opted out of WhatsApp and archived members are excluded. Occurrences that already have a notification log are excluded.

`templateParameters` order: `[gymName, memberName, planName, expiryDate, outstandingBalance]`.

### `POST /api/internal/notifications`

> **Transitional endpoint, disabled by default.** It charges the wallet when Meta accepts a message, which is not the final billing model. Keep `WHATSAPP_PAID_MESSAGING_ENABLED=false` in production; the endpoint returns `503 PAID_MESSAGING_DISABLED`. The replacement reserve/dispatch lifecycle and per-gym sender are specified in [MESSAGING_ARCHITECTURE.md](MESSAGING_ARCHITECTURE.md).

Records a message after n8n has handed it to Meta, charges the wallet, and enforces idempotency.

```json
{
  "gymId": "...",
  "memberId": "b350a922-c14e-498f-a293-99d6fc5b3d38",
  "membershipId": "17f4e114-eb00-4d4e-840b-a16f807cc77b",
  "type": "EXPIRY_7D",
  "templateName": "gymflow_expiry_7d",
  "providerMessageId": "wamid.HBgM...",
  "idempotencyKey": "EXPIRY_7D:17f4e114-...:2026-12-04",
  "cost": 0.85,
  "variables": { "member_name": "Vikram Singh" }
}
```

Response:

```json
{
  "id": "9776a5fa-1949-4270-8a8d-5a87cfac4ce0",
  "status": "SENT",
  "duplicate": false,
  "charged": 0.85,
  "walletBalance": 497.45
}
```

- Duplicate idempotency key → same response with `duplicate: true`, `charged: 0.00`.
- Insufficient wallet → `402 WALLET_INSUFFICIENT_BALANCE`; no log is written.
- Missing `providerMessageId` → status `PENDING`; with it → `SENT`.

### `GET /api/internal/gyms/{gymId}/notifications`

Paginated notification history for a gym (`page`, `size`, `memberId`, `type`, `status`).

---

## WhatsApp webhook

### `GET /api/webhooks/whatsapp` (public)

Meta subscription handshake. Query parameters: `hub.mode`, `hub.verify_token`, `hub.challenge`.

Returns the challenge as `text/plain` when `hub.mode=subscribe` and the verify token matches; otherwise `403`.

### `POST /api/webhooks/whatsapp` (public, HMAC-protected)

Meta sends delivery statuses here. The request must include:

```
X-Hub-Signature-256: sha256=<hex hmac of the raw body using WHATSAPP_APP_SECRET>
```

Invalid or missing signature → `401 INVALID_WEBHOOK_SIGNATURE`.

Example payload:

```json
{
  "object": "whatsapp_business_account",
  "entry": [
    {
      "id": "1",
      "changes": [
        {
          "field": "messages",
          "value": {
            "statuses": [
              {
                "id": "wamid.test.100",
                "status": "delivered",
                "timestamp": "1790000000",
                "recipient_id": "919000000005"
              }
            ]
          }
        }
      ]
    }
  ]
}
```

The backend always replies `200 EVENT_RECEIVED` to valid signed requests so Meta does not retry indefinitely. `sent`, `delivered`, `read` and `failed` are mapped to the log; `failed` stores Meta's error title.

---

## Error codes

| Code | HTTP | Meaning |
|---|---|---|
| `VALIDATION_FAILED` | 400 | Bean Validation failed; see `details` |
| `MALFORMED_REQUEST` | 400 | Missing or invalid JSON |
| `INVALID_PARAMETER` | 400 | Missing/invalid query or path parameter |
| `INVALID_PHONE` | 400 | Phone is not 10–15 digits |
| `INVALID_JOIN_DATE` | 400 | Joining date is in the future |
| `INVALID_PAGE` / `INVALID_PAGE_SIZE` | 400 | Invalid pagination |
| `PAYMENT_EXCEEDS_OUTSTANDING` | 400 | Payment is larger than the balance |
| `MEMBERSHIP_MEMBER_MISMATCH` | 400 | Membership does not belong to the member |
| `INVALID_CURRENT_PASSWORD` | 400 | Wrong current password |
| `PASSWORD_UNCHANGED` | 400 | New password equals current password |
| `INVALID_TOP_UP_AMOUNT` | 400 | Top-up amount is not positive |
| `EMPTY_FILE` | 400 | CSV upload is empty |
| `INVALID_CSV_HEADER` | 400 | CSV is missing `name`/`phone` |
| `INVALID_CSV` | 400 | File is not readable CSV |
| `TOO_MANY_ROWS` | 400 | More than 2,000 rows |
| `UNSUPPORTED_REMINDER_TYPE` | 400 | Reminder type cannot be fetched |
| `UNAUTHENTICATED` | 401 | No valid bearer token |
| `TOKEN_INVALID` | 401 | Access token invalid/expired |
| `INVALID_CREDENTIALS` | 401 | Wrong email or password |
| `REFRESH_TOKEN_EXPIRED` | 401 | Refresh token expired |
| `INVALID_REFRESH_TOKEN` | 401 | Refresh token unknown/revoked/reused |
| `ACCOUNT_DISABLED` | 401 | Account disabled |
| `INTERNAL_API_KEY_INVALID` | 401 | Missing/incorrect internal API key |
| `INVALID_WEBHOOK_SIGNATURE` | 401 | Meta HMAC missing or invalid |
| `FORBIDDEN` | 403 | Authenticated but not allowed |
| `MEMBER_NOT_FOUND` | 404 | Member not in this gym |
| `PLAN_NOT_FOUND` | 404 | Plan not in this gym |
| `MEMBERSHIP_NOT_FOUND` | 404 | Membership not in this gym |
| `PAYMENT_NOT_FOUND` | 404 | Payment not in this gym |
| `GYM_NOT_FOUND` | 404 | Gym does not exist |
| `NO_ACTIVE_MEMBERSHIP` | 404 | Member has no current membership |
| `METHOD_NOT_ALLOWED` | 405 | Wrong HTTP method |
| `DUPLICATE_PHONE` | 409 | Active member with the same phone |
| `PLAN_NAME_TAKEN` | 409 | Active plan with the same name |
| `MEMBER_LIMIT_REACHED` | 409 | Plan member limit reached |
| `MEMBERSHIP_OVERLAP` | 409 | Membership period overlaps an existing one |
| `MEMBERSHIP_HAS_PAYMENTS` | 409 | Cannot cancel a paid membership |
| `MEMBERSHIP_CANCELLED` | 409 | Cannot pay a cancelled membership |
| `MEMBERSHIP_FULLY_PAID` | 409 | No outstanding balance remains |
| `PLAN_ARCHIVED` | 409 | Plan is archived |
| `MEMBER_ARCHIVED` | 409 | Member is archived |
| `DATA_CONFLICT` | 409 | Database constraint conflict |
| `CONCURRENT_UPDATE` | 409 | Record changed concurrently |
| `EMAIL_ALREADY_REGISTERED` | 409 | Owner email already exists |
| `SUBSCRIPTION_SUSPENDED` | 402 | Gym subscription blocks writes |
| `SUBSCRIPTION_GRACE_EXPIRED` | 402 | Past-due grace period ended |
| `WALLET_INSUFFICIENT_BALANCE` | 402 | WhatsApp wallet cannot afford the message |
| `FILE_TOO_LARGE` | 413 | Upload exceeds 5 MB |
| `INTERNAL_ERROR` | 500 | Unexpected server error |
