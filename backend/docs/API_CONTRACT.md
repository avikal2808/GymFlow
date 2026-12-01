# GymFlow Backend — Verified Frontend API Contract

**Source of Truth:** Extracted directly from `src/main/java` and `src/main/resources` (`Spring Boot 4.2.0`, Java 21).  
**Last Verified:** 28 November 2026  

> **Rule:** Every endpoint, method, parameter, DTO field, validation rule, and error code below is verified against the actual Spring `@RestController`s, DTO records, `GlobalExceptionHandler`, `SecurityConfig`, and `application.yml`. Features not yet present in the backend are explicitly marked **`[NOT YET IMPLEMENTED IN BACKEND]`**.

---

## 1. Environment & Base Configuration

### 1.1 Base URL & Frontend Environment Variable
- **Frontend env var:** `VITE_API_BASE_URL`
- **Local backend default:** `http://localhost:8080` (`server.port: ${PORT:8080}`)
- **Staging placeholder (Render):** `https://<render-service>.onrender.com`
- **Health check endpoint:** `GET /api/health` (public) and `GET /actuator/health` (public, `show-details: never`)

### 1.2 Swagger / OpenAPI Status
- **Swagger / OpenAPI is NOT enabled.** There is no `springdoc-openapi` or `springfox` dependency in `pom.xml` and no OpenAPI configuration in `application.yml`. Use this document (`docs/API_CONTRACT.md`) and `docs/GymFlow.postman_collection.json` as the contract reference.

### 1.3 CORS Configuration (`SecurityConfig.corsConfigurationSource`)
- **Path pattern:** `/api/**` (disabled on `/api/internal/**`)
- **Allowed origins:** `${CORS_ORIGINS:http://localhost:5173,http://127.0.0.1:5173,http://localhost:3000}`
- **Allowed methods:** `GET`, `POST`, `PUT`, `PATCH`, `DELETE`, `OPTIONS`
- **Allowed headers:** `Authorization`, `Content-Type`, `X-Request-Id`, `X-Internal-Api-Key`
- **Exposed headers:** `X-Request-Id`
- **Allow credentials:** `true`
- **Max age:** `3600` seconds
- **Staging note:** Before deploying to Render, set `CORS_ORIGINS` to include the deployed frontend origin (comma-separated, no trailing slash).

### 1.4 Date, Time, and Currency Conventions
- **Business timezone:** `${APP_TIMEZONE:Asia/Kolkata}` (`TimeConfig.java` uses `ZoneId` & `Clock` for business dates like "today" and payment date-range filters).
- **Database / JPA timezone:** `UTC` (`spring.jpa.properties.hibernate.jdbc.time_zone: UTC`).
- **`LocalDate` fields:** ISO-8601 date strings (`"YYYY-MM-DD"`, e.g. `"2026-11-28"`). Used for `dateOfBirth`, `joinDate`, `startDate`, `endDate`, `membershipStart`, `membershipEnd`, and query params `from` / `to`.
- **`Instant` fields:** ISO-8601 UTC timestamps (e.g. `"2026-11-28T15:17:35Z"`). Used for `createdAt`, `updatedAt`, `paidAt`, `trialEndsAt`, `graceEndsAt`, `archivedAt`, `cancelledAt`, `sentAt`, `deliveredAt`, `readAt`.
- **Currency (`BigDecimal`):** INR, scaled to 2 decimal places (`RoundingMode.HALF_UP`). Serialized as JSON numbers (e.g., `1500.00`).
- **Multipart upload limit:** `5MB` max file size (`6MB` max request size) in `application.yml`.

---

## 2. Authentication & Tenant Isolation

- **Header format:** `Authorization: Bearer <accessToken>`
- **JWT claims:** `sub` (`userId`), `gid` (`gymId`), `role` (`OWNER` | `STAFF`), `email`, `name`, `iss` (`"gymflow"`).
- **Token TTLs (`application.yml`):**
  - Access token: `30m` (`${JWT_ACCESS_TTL:30m}`)
  - Refresh token: `30d` (`${JWT_REFRESH_TTL:30d}`) — opaque token rotated on every `/api/auth/refresh` call.
- **Tenant isolation:** `gym_id` is **never** accepted from request bodies, query params, or path variables on frontend endpoints. It is always extracted server-side from the verified JWT `gid` claim (`SecurityUtils.requireGymId()`).
- **Roles:** `OWNER`, `STAFF`. *(Note: `SecurityConfig` currently permits any authenticated user with a valid JWT to access all non-internal `/api/**` routes; role-specific restrictions are not yet enforced on endpoints.)*

---

## 3. Standard Error Envelope & HTTP Status Codes

Every failed request returns `ApiErrorResponse` from `GlobalExceptionHandler` (or `SecurityErrorWriter` for filter-level `401`/`403`):

```json
{
  "timestamp": "2026-11-28T15:17:35.123Z",
  "status": 400,
  "code": "VALIDATION_FAILED",
  "message": "Validation failed",
  "path": "/api/members",
  "requestId": "a1b2c3d4-...",
  "details": [
    {
      "field": "phone",
      "message": "Phone number is required"
    }
  ]
}
```

| HTTP Status | `code` Values | When Returned |
|---|---|---|
| `400 Bad Request` | `VALIDATION_FAILED`, `MALFORMED_REQUEST`, `INVALID_PARAMETER`, `INVALID_PHONE`, `INVALID_JOIN_DATE`, `INVALID_PAGE`, `INVALID_PAGE_SIZE`, `INVALID_CURRENT_PASSWORD`, `PASSWORD_UNCHANGED`, `MEMBERSHIP_MEMBER_MISMATCH`, `PAYMENT_EXCEEDS_OUTSTANDING`, `EMPTY_FILE`, `UNREADABLE_FILE`, `INVALID_CSV_HEADER`, `TOO_MANY_ROWS`, `INVALID_CSV` | Bean validation (`@Valid`), invalid query/path params, malformed JSON, business rule validation failures |
| `401 Unauthorized` | `UNAUTHENTICATED`, `TOKEN_INVALID`, `INVALID_CREDENTIALS`, `ACCOUNT_DISABLED`, `INVALID_REFRESH_TOKEN`, `REFRESH_TOKEN_EXPIRED` | Missing/invalid/expired JWT or refresh token, bad login credentials, disabled user |
| `402 Payment Required` | `SUBSCRIPTION_SUSPENDED`, `SUBSCRIPTION_GRACE_EXPIRED` | Gym subscription is `SUSPENDED`, `CANCELLED`, or `PAST_DUE` past `graceEndsAt` (blocks all write operations) |
| `403 Forbidden` | `FORBIDDEN` | Access denied |
| `404 Not Found` | `NOT_FOUND`, `GYM_NOT_FOUND`, `MEMBER_NOT_FOUND`, `PLAN_NOT_FOUND`, `MEMBERSHIP_NOT_FOUND`, `NO_ACTIVE_MEMBERSHIP`, `PAYMENT_NOT_FOUND` | Unknown route or resource outside the caller's `gym_id` |
| `405 Method Not Allowed` | `METHOD_NOT_ALLOWED` | Unsupported HTTP verb |
| `409 Conflict` | `DUPLICATE_PHONE`, `MEMBER_LIMIT_REACHED`, `PLAN_NAME_TAKEN`, `PLAN_ARCHIVED`, `MEMBER_ARCHIVED`, `MEMBERSHIP_OVERLAP`, `MEMBERSHIP_HAS_PAYMENTS`, `MEMBERSHIP_CANCELLED`, `MEMBERSHIP_FULLY_PAID`, `DATA_CONFLICT`, `CONCURRENT_UPDATE` | Uniqueness conflicts, plan tier member limit reached, overlapping/cancelled/paid membership conflicts, optimistic lock failure |
| `413 Payload Too Large` | `FILE_TOO_LARGE` | Uploaded file exceeds 5 MB |
| `500 Internal Server Error` | `INTERNAL_ERROR` | Unhandled server exception |

---

## 4. Shared Pagination Envelope (`PageResponse<T>`)

Used by `GET /api/members`, `GET /api/payments`, `GET /api/notifications`, `GET /api/wallet/transactions`:

```json
{
  "content": [],
  "page": 0,
  "size": 20,
  "totalElements": 42,
  "totalPages": 3,
  "first": true,
  "last": false
}
```
*(Page size must be between `1` and `100`; `page` must be `>= 0`.)*

---

## 5. Complete Verified Endpoint Inventory

> **Excluded / Non-Frontend Routes:**
> - `/api/internal/**` (8 endpoints: gym onboarding, subscription updates, wallet top-up, reminder eligibility/recording) — **n8n / back-office only** (`X-Internal-Api-Key`). Do NOT call from React.
> - `/api/webhooks/whatsapp` (`GET` & `POST`) — **Meta Cloud API webhook only**.

### 5.1 Health

#### `GET /api/health` (Public)
- **Response (`200 OK`):**
```json
{
  "status": "UP",
  "service": "gymflow-backend",
  "time": "2026-11-28T15:17:35.123Z"
}
```

---

### 5.2 Auth (`AuthController` — `/api/auth`)

#### 1. `POST /api/auth/login` (Public)
- **Request JSON:**
```json
{
  "email": "owner@gymflow.app",
  "password": "Password123!"
}
```
  - `email`: `@NotBlank`, `@Email`
  - `password`: `@NotBlank`
- **Response (`200 OK`):**
```json
{
  "accessToken": "eyJhbGciOiJIUzI1NiJ9...",
  "refreshToken": "dGhpcyBpcyBhIHNhbXBsZS...",
  "tokenType": "Bearer",
  "expiresIn": 1800,
  "user": {
    "id": "11111111-1111-1111-1111-111111111111",
    "name": "Avikal Pandey",
    "email": "owner@gymflow.app",
    "role": "OWNER"
  },
  "gym": {
    "id": "22222222-2222-2222-2222-222222222222",
    "name": "Iron Pulse Fitness",
    "tier": "PRO",
    "subscriptionStatus": "TRIAL"
  }
}
```

#### 2. `POST /api/auth/refresh` (Public)
- **Request JSON:**
```json
{
  "refreshToken": "dGhpcyBpcyBhIHNhbXBsZS..."
}
```
  - `refreshToken`: `@NotBlank`
- **Response (`200 OK`):** Same `AuthResponse` structure as `/api/auth/login` (with a newly rotated `refreshToken`).

#### 3. `POST /api/auth/logout` (Public)
- **Request JSON:**
```json
{
  "refreshToken": "dGhpcyBpcyBhIHNhbXBsZS..."
}
```
  - `refreshToken`: `@NotBlank`
- **Response:** `204 No Content` (empty body).

#### 4. `GET /api/auth/me` (Authenticated)
- **Response (`200 OK`):**
```json
{
  "user": {
    "id": "11111111-1111-1111-1111-111111111111",
    "name": "Avikal Pandey",
    "email": "owner@gymflow.app",
    "role": "OWNER"
  },
  "gym": {
    "id": "22222222-2222-2222-2222-222222222222",
    "name": "Iron Pulse Fitness",
    "tier": "PRO",
    "subscriptionStatus": "TRIAL"
  }
}
```

#### 5. `POST /api/auth/change-password` (Authenticated)
- **Request JSON:**
```json
{
  "currentPassword": "Password123!",
  "newPassword": "NewPassword456!"
}
```
  - `currentPassword`: `@NotBlank`
  - `newPassword`: `@NotBlank`, `@Size(min = 8, max = 100)`
- **Response:** `204 No Content` (revokes all existing refresh tokens for the user).

---

### 5.3 Gym & Settings (`GymController` — `/api/gym`)

#### 6. `GET /api/gym` (Authenticated)
- **Response (`200 OK`):**
```json
{
  "id": "22222222-2222-2222-2222-222222222222",
  "name": "Iron Pulse Fitness",
  "ownerName": "Avikal Pandey",
  "phone": "9876543210",
  "email": "owner@gymflow.app",
  "address": "12 MG Road",
  "city": "Indore",
  "tier": "PRO",
  "activeMemberLimit": 200,
  "subscriptionStatus": "TRIAL",
  "trialEndsAt": "2026-12-12T10:00:00Z",
  "graceEndsAt": null,
  "whatsappNumber": null,
  "whatsappConnected": false,
  "createdAt": "2026-11-28T10:00:00Z"
}
```

#### 7. `PUT /api/gym` (Authenticated)
- **Request JSON:**
```json
{
  "name": "Iron Pulse Fitness",
  "ownerName": "Avikal Pandey",
  "phone": "9876543210",
  "email": "owner@gymflow.app",
  "address": "12 MG Road",
  "city": "Indore",
  "whatsappNumber": "+919876543210",
  "whatsappConnected": false
}
```
  - `name`: `@NotBlank`, `@Size(max = 120)`
  - `ownerName`: `@NotBlank`, `@Size(max = 120)`
  - `phone`: optional, `@Size(max = 20)`
  - `email`: optional, `@Email`, `@Size(max = 160)`
  - `address`: optional, `@Size(max = 500)`
  - `city`: optional, `@Size(max = 80)`
  - `whatsappNumber`: optional, `@Size(max = 20)`
  - `whatsappConnected`: optional `Boolean`
- **Response (`200 OK`):** `GymResponse` (same as `GET /api/gym`).

#### 8. `GET /api/gym/usage` (Authenticated)
- **Response (`200 OK`):**
```json
{
  "gymId": "22222222-2222-2222-2222-222222222222",
  "tier": "PRO",
  "memberLimit": 200,
  "membersUsed": 9,
  "remaining": 191,
  "subscriptionStatus": "TRIAL",
  "trialEndsAt": "2026-12-12T10:00:00Z",
  "graceEndsAt": null,
  "writesAllowed": true
}
```

---

### 5.4 Dashboard (`DashboardController` — `/api/dashboard`)

#### 9. `GET /api/dashboard/summary` (Authenticated)
- **Response (`200 OK`):**
```json
{
  "gymId": "22222222-2222-2222-2222-222222222222",
  "gymName": "Iron Pulse Fitness",
  "totalMembers": 9,
  "activeMembers": 6,
  "expiringSoonMembers": 2,
  "expiredMembers": 2,
  "noPlanMembers": 1,
  "archivedMembers": 1,
  "todayCollections": 3000.00,
  "totalOutstanding": 12500.00,
  "totalCollected": 21000.00,
  "membershipLimit": {
    "tier": "PRO",
    "limit": 200,
    "used": 9,
    "remaining": 191,
    "writesAllowed": true
  },
  "wallet": {
    "balance": 500.00,
    "lowBalance": false,
    "lowBalanceThreshold": 50.00
  },
  "recentPayments": [
    {
      "id": "33333333-3333-3333-3333-333333333333",
      "memberId": "44444444-4444-4444-4444-444444444444",
      "memberName": "Pooja Nair",
      "planName": "Monthly",
      "amount": 1500.00,
      "method": "CARD",
      "paidAt": "2026-11-28T14:00:00Z"
    }
  ],
  "recentNotifications": [
    {
      "id": "55555555-5555-5555-5555-555555555555",
      "memberId": "66666666-6666-6666-6666-666666666666",
      "membershipId": "77777777-7777-7777-7777-777777777777",
      "type": "EXPIRY_3D",
      "templateName": "gymflow_expiry_3d",
      "status": "SENT",
      "providerMessageId": "wamid.demo.001",
      "errorMessage": null,
      "cost": 0.85,
      "sentAt": "2026-11-28T09:00:00Z",
      "deliveredAt": null,
      "readAt": null,
      "createdAt": "2026-11-28T09:00:00Z"
    }
  ]
}
```

---

### 5.5 Members (`MemberController` — `/api/members`)

**Enums:**
- `Gender`: `MALE`, `FEMALE`, `OTHER`
- `MemberStatus`: `ACTIVE`, `EXPIRING_SOON`, `EXPIRED`, `UPCOMING`, `NO_PLAN`, `ARCHIVED`

#### 10. `GET /api/members` (Authenticated)
- **Query Parameters:**
  - `q` (`String`, optional): matches name, email, or phone digits
  - `status` (`MemberStatus`, optional): `ACTIVE | EXPIRING_SOON | EXPIRED | UPCOMING | NO_PLAN | ARCHIVED`
  - `archived` (`Boolean`, optional, default `"false"`)
  - `page` (`int`, optional, default `0`)
  - `size` (`int`, optional, default `20`, max `100`)
  - `sort` (`String`, optional, default `"name"`): `"name" | "joinDate" | "createdAt" | "status" | "outstanding" | "expiry"`
  - `direction` (`String`, optional, default `"asc"`): `"asc" | "desc"`
- **Response (`200 OK`):** `PageResponse<MemberResponse>` (see `GET /api/members/{memberId}` for item shape).

#### 11. `GET /api/members/{memberId}` (Authenticated)
- **Path Variable:** `memberId` (`UUID`, required)
- **Response (`200 OK`):**
```json
{
  "id": "44444444-4444-4444-4444-444444444444",
  "name": "Rahul Sharma",
  "phone": "9000000001",
  "email": "rahul@example.com",
  "gender": "MALE",
  "dateOfBirth": "1995-04-12",
  "joinDate": "2026-11-18",
  "address": "12 MG Road, Indore",
  "notes": "Morning batch",
  "whatsappOptIn": true,
  "archived": false,
  "archivedAt": null,
  "status": "ACTIVE",
  "currentPlanName": "Monthly",
  "membershipStart": "2026-11-18",
  "membershipEnd": "2026-12-17",
  "daysUntilExpiry": 19,
  "totalBilled": 1500.00,
  "totalPaid": 1500.00,
  "outstandingBalance": 0.00,
  "createdAt": "2026-11-18T10:00:00Z",
  "updatedAt": "2026-11-18T10:00:00Z"
}
```

#### 12. `GET /api/members/{memberId}/profile` (Authenticated)
- **Path Variable:** `memberId` (`UUID`, required)
- **Response (`200 OK`):**
```json
{
  "member": { "...MemberResponse..." },
  "memberships": [ "...MembershipResponse[]" ],
  "payments": [ "...PaymentResponse[]" ],
  "notifications": [ "...NotificationResponse[] (top 20)" ],
  "balance": {
    "memberId": "44444444-4444-4444-4444-444444444444",
    "totalBilled": 1500.00,
    "totalPaid": 1500.00,
    "outstandingBalance": 0.00,
    "membershipCount": 1
  }
}
```

#### 13. `POST /api/members` (Authenticated)
- **Request JSON:**
```json
{
  "name": "Rahul Sharma",
  "phone": "9876543210",
  "email": "rahul@example.com",
  "gender": "MALE",
  "dateOfBirth": "1995-04-12",
  "joinDate": "2026-11-28",
  "address": "12 MG Road, Indore",
  "notes": "Morning batch",
  "whatsappOptIn": true
}
```
  - `name`: `@NotBlank`, `@Size(max = 120)`
  - `phone`: `@NotBlank`, `@Size(max = 20)` (normalized to 10–15 digits; last 10 digits unique per gym among non-archived members)
  - `email`: optional, `@Email`, `@Size(max = 160)`
  - `gender`: optional (`MALE | FEMALE | OTHER`)
  - `dateOfBirth`: optional, `@Past` (`YYYY-MM-DD`)
  - `joinDate`: optional, defaults to today (`YYYY-MM-DD`, cannot be in the future)
  - `address`: optional, `@Size(max = 500)`
  - `notes`: optional, `@Size(max = 1000)`
  - `whatsappOptIn`: optional `Boolean`, defaults to `true`
- **Response (`201 Created`):** `MemberResponse`

#### 14. `PUT /api/members/{memberId}` (Authenticated)
- **Path Variable:** `memberId` (`UUID`, required)
- **Request JSON:** Same fields & validation as `POST /api/members` (`UpdateMemberRequest`).
- **Response (`200 OK`):** `MemberResponse`

#### 15. `POST /api/members/{memberId}/archive` (Authenticated)
- **Path Variable:** `memberId` (`UUID`, required)
- **Request Body:** None
- **Response (`200 OK`):** `MemberResponse` (`archived: true`, `status: "ARCHIVED"`)

#### 16. `POST /api/members/{memberId}/restore` (Authenticated)
- **Path Variable:** `memberId` (`UUID`, required)
- **Request Body:** None
- **Response (`200 OK`):** `MemberResponse` (checks active member limit & phone uniqueness; returns `409` if blocked).

---

### 5.6 Plans & Memberships

#### Plans (`PlanController` — `/api/plans`)

##### 17. `GET /api/plans` (Authenticated)
- **Query Parameters:** `includeArchived` (`boolean`, optional, default `false`)
- **Response (`200 OK`):** Array of `PlanResponse`:
```json
[
  {
    "id": "88888888-8888-8888-8888-888888888888",
    "name": "Monthly",
    "durationMonths": 1,
    "price": 1500.00,
    "description": "1 month membership",
    "archived": false,
    "createdAt": "2026-11-01T10:00:00Z"
  }
]
```

##### 18. `GET /api/plans/{planId}` (Authenticated)
- **Response (`200 OK`):** `PlanResponse`

##### 19. `POST /api/plans` (Authenticated)
- **Request JSON:**
```json
{
  "name": "Quarterly",
  "durationMonths": 3,
  "price": 4000.00,
  "description": "3 month membership"
}
```
  - `name`: `@NotBlank`, `@Size(max = 80)`
  - `durationMonths`: `@Min(1)`, `@Max(36)`
  - `price`: `@NotNull`, `@DecimalMin("0.00")`, `@Digits(integer = 10, fraction = 2)`
  - `description`: optional, `@Size(max = 500)`
- **Response (`201 Created`):** `PlanResponse`

##### 20. `PUT /api/plans/{planId}` (Authenticated)
- **Request JSON:** Same as `POST /api/plans`.
- **Response (`200 OK`):** `PlanResponse`

##### 21. `DELETE /api/plans/{planId}` (Authenticated)
- Soft-archives the plan (`archived: true`).
- **Response (`200 OK`):** `PlanResponse`

##### 22. `POST /api/plans/{planId}/restore` (Authenticated)
- **Response (`200 OK`):** `PlanResponse` (`409 PLAN_NAME_TAKEN` if an active plan already has the same name).

#### Memberships (`MembershipController`)

**Enum `PeriodStatus`:** `ACTIVE`, `EXPIRING_SOON`, `UPCOMING`, `EXPIRED`, `CANCELLED`

##### 23. `GET /api/members/{memberId}/memberships` (Authenticated)
- **Response (`200 OK`):** Array of `MembershipResponse`:
```json
[
  {
    "id": "77777777-7777-7777-7777-777777777777",
    "memberId": "44444444-4444-4444-4444-444444444444",
    "planId": "88888888-8888-8888-8888-888888888888",
    "planName": "Monthly",
    "durationMonths": 1,
    "startDate": "2026-11-18",
    "endDate": "2026-12-17",
    "totalFee": 1500.00,
    "paidAmount": 1500.00,
    "outstandingBalance": 0.00,
    "status": "ACTIVE",
    "daysRemaining": 19,
    "cancelled": false,
    "cancelledAt": null,
    "cancelledReason": null,
    "createdAt": "2026-11-18T10:00:00Z"
  }
]
```

##### 24. `GET /api/members/{memberId}/memberships/current` (Authenticated)
- **Response (`200 OK`):** `MembershipResponse` (or `404 NO_ACTIVE_MEMBERSHIP`).

##### 25. `GET /api/members/{memberId}/renewal-quote` (Authenticated)
- **Query Parameters:** `planId` (`UUID`, required)
- **Response (`200 OK`):**
```json
{
  "memberId": "44444444-4444-4444-4444-444444444444",
  "planId": "88888888-8888-8888-8888-888888888888",
  "planName": "Monthly",
  "durationMonths": 1,
  "fee": 1500.00,
  "startDate": "2026-12-18",
  "endDate": "2027-01-17",
  "currentOutstanding": 0.00,
  "totalPayableAfterRenewal": 1500.00
}
```

##### 26. `POST /api/members/{memberId}/memberships` (Authenticated)
- **Request JSON:**
```json
{
  "planId": "88888888-8888-8888-8888-888888888888",
  "startDate": "2026-11-28",
  "totalFee": 1400.00,
  "notes": "Opening discount"
}
```
  - `planId`: `@NotNull` (`UUID`)
  - `startDate`: optional `LocalDate` (defaults to today)
  - `totalFee`: optional `BigDecimal` (`@DecimalMin("0.00")`, `@Digits(integer = 10, fraction = 2)`); defaults to plan price
  - `notes`: optional, `@Size(max = 1000)`
- **Response (`201 Created`):** `MembershipResponse`

##### 27. `POST /api/members/{memberId}/memberships/renew` (Authenticated)
- **Request JSON:**
```json
{
  "planId": "88888888-8888-8888-8888-888888888888",
  "totalFee": 1500.00,
  "notes": "Renewed early"
}
```
  - `planId`: `@NotNull` (`UUID`)
  - `totalFee`: optional `BigDecimal` (`@DecimalMin("0.00")`, `@Digits(integer = 10, fraction = 2)`)
  - `notes`: optional, `@Size(max = 1000)`
- **Response (`201 Created`):** `MembershipResponse`

##### 28. `POST /api/memberships/{membershipId}/cancel` (Authenticated)
- **Request JSON:**
```json
{
  "reason": "Assigned wrong plan"
}
```
  - `reason`: `@NotBlank`, `@Size(max = 500)`
- **Response (`200 OK`):** `MembershipResponse` (`409 MEMBERSHIP_HAS_PAYMENTS` if any payment has been recorded against it).

---

### 5.7 Payments & Balances (`PaymentController`)

**Enum `PaymentMethod`:** `CASH`, `UPI`, `BANK_TRANSFER`, `CARD`, `OTHER`

*(Note: A standalone `GET /api/members/{memberId}/balance` endpoint does **not** exist in any controller; member balance is returned in `GET /api/members/{memberId}/profile` under `balance`.)*

#### 29. `GET /api/members/{memberId}/payments` (Authenticated)
- **Response (`200 OK`):** Array of `PaymentResponse`:
```json
[
  {
    "id": "33333333-3333-3333-3333-333333333333",
    "memberId": "44444444-4444-4444-4444-444444444444",
    "memberName": "Rahul Sharma",
    "membershipId": "77777777-7777-7777-7777-777777777777",
    "planName": "Monthly",
    "amount": 1500.00,
    "method": "UPI",
    "reference": "UPI-4471",
    "notes": null,
    "paidAt": "2026-11-28T12:00:00Z",
    "createdAt": "2026-11-28T12:00:00Z"
  }
]
```

#### 30. `POST /api/members/{memberId}/payments` (Authenticated)
- **Request JSON:**
```json
{
  "membershipId": "77777777-7777-7777-7777-777777777777",
  "amount": 1500.00,
  "method": "UPI",
  "reference": "UPI-4471",
  "notes": "Paid at desk",
  "paidAt": "2026-11-28T12:00:00Z"
}
```
  - `membershipId`: `@NotNull` (`UUID`)
  - `amount`: `@NotNull`, `@DecimalMin("0.01")`, `@Digits(integer = 10, fraction = 2)`
  - `method`: `@NotNull` (`CASH | UPI | BANK_TRANSFER | CARD | OTHER`)
  - `reference`: optional, `@Size(max = 120)`
  - `notes`: optional, `@Size(max = 500)`
  - `paidAt`: optional `Instant` (defaults to `now`)
- **Response (`201 Created`):** `PaymentResponse`

#### 31. `GET /api/payments` (Authenticated)
- **Query Parameters:**
  - `from` (`LocalDate` ISO `YYYY-MM-DD`, optional)
  - `to` (`LocalDate` ISO `YYYY-MM-DD`, optional)
  - `method` (`PaymentMethod`, optional)
  - `memberId` (`UUID`, optional)
  - `page` (`int`, optional, default `0`)
  - `size` (`int`, optional, default `20`, max `100`)
- **Response (`200 OK`):** `PageResponse<PaymentResponse>`

#### 32. `GET /api/payments/{paymentId}` (Authenticated)
- **Response (`200 OK`):** `PaymentResponse`

---

### 5.8 CSV Import & Export (`CsvController` — `/api/members`)

#### 33. `GET /api/members/import/template` (Authenticated)
- **Response (`200 OK`, `Content-Type: text/csv`):** Downloadable template (`gymflow-member-import-template.csv`) with headers:  
  `name,phone,email,gender,date_of_birth,join_date,address,notes,whatsapp_opt_in,plan,plan_start,total_fee`

#### 34. `POST /api/members/import` (Authenticated)
- **Content-Type:** `multipart/form-data`
- **Form part:** `file` (`MultipartFile`, max 5 MB, max 2000 rows; must include `name` and `phone` columns)
- **Response (`200 OK`):**
```json
{
  "totalRows": 2,
  "imported": 1,
  "skipped": 1,
  "failed": 0,
  "rows": [
    {
      "rowNumber": 2,
      "name": "Rahul Sharma",
      "phone": "9876543210",
      "status": "IMPORTED",
      "message": "Member imported"
    },
    {
      "rowNumber": 3,
      "name": "Existing Member",
      "phone": "9000000001",
      "status": "DUPLICATE",
      "message": "An active member with this phone number already exists"
    }
  ]
}
```
  - `RowStatus` enum: `IMPORTED`, `DUPLICATE`, `INVALID`, `LIMIT_REACHED`

#### 35. `GET /api/members/export` (Authenticated)
- **Query Parameters:** `q` (`String`, optional), `status` (`MemberStatus`, optional), `archived` (`Boolean`, optional, default `"false"`)
- **Response (`200 OK`, `Content-Type: text/csv`):** Downloadable CSV (`gymflow-members-YYYY-MM-DD.csv`).

---

### 5.9 WhatsApp, Notifications & Wallet

#### Notifications (`NotificationController` — `/api/notifications`)

**Enums:**
- `NotificationType`: `EXPIRY_7D`, `EXPIRY_3D`, `EXPIRY_1D`, `PAYMENT_REMINDER`, `WELCOME`, `RENEWAL_CONFIRMATION`, `MANUAL`
- `NotificationStatus`: `PENDING`, `SENT`, `DELIVERED`, `READ`, `FAILED`

##### 36. `GET /api/notifications` (Authenticated)
- **Query Parameters:**
  - `page` (`Integer`, optional, default `0`)
  - `size` (`Integer`, optional, default `20`, max `100`)
  - `memberId` (`UUID`, optional)
  - `type` (`NotificationType`, optional)
  - `status` (`NotificationStatus`, optional)
- **Response (`200 OK`):** `PageResponse<NotificationResponse>`

#### Wallet (`WalletController` — `/api/wallet`)
*(Legacy/prepaid messaging wallet; read-only from frontend.)*

##### 37. `GET /api/wallet` (Authenticated)
- **Response (`200 OK`):**
```json
{
  "gymId": "22222222-2222-2222-2222-222222222222",
  "balance": 500.00,
  "lowBalanceThreshold": 50.00,
  "lowBalance": false,
  "recentTransactions": [
    {
      "id": "99999999-9999-9999-9999-999999999999",
      "type": "TOP_UP",
      "amount": 500.00,
      "balanceAfter": 500.00,
      "description": "Opening wallet balance",
      "reference": "ONBOARDING",
      "createdAt": "2026-11-28T10:00:00Z"
    }
  ]
}
```
  - `WalletTransactionType` enum: `TOP_UP`, `DEDUCTION`, `REFUND`, `ADJUSTMENT`

##### 38. `GET /api/wallet/transactions` (Authenticated)
- **Query Parameters:** `page` (`int`, default `0`), `size` (`int`, default `20`, max `100`)
- **Response (`200 OK`):** `PageResponse<WalletTransactionResponse>`

---

### 5.10 Unbuilt / Pending Features (`[NOT YET IMPLEMENTED IN BACKEND]`)

Use mock data in the frontend for the following planned modules until backend endpoints are shipped:
- `[NOT YET IMPLEMENTED IN BACKEND]` **Inbound WhatsApp Owner Commands & AI Command History/Confirmation** (no controller, DTO, or table exists).
- `[NOT YET IMPLEMENTED IN BACKEND]` **Central GymFlow Assistant Sender Status / Configuration** (no endpoint exists).
- `[NOT YET IMPLEMENTED IN BACKEND]` **Per-Gym WhatsApp Business (WABA / Embedded Signup / Phone Number ID) Connection Flow** (`GET /api/gym` and `PUT /api/gym` only store display fields `whatsappNumber` and `whatsappConnected`).
- `[NOT YET IMPLEMENTED IN BACKEND]` **Owner Daily WhatsApp Reports** (preview, schedule, or send history).
- `[NOT YET IMPLEMENTED IN BACKEND]` **Direct Outbound WhatsApp Send / Test Message from Web UI** (only read-only `GET /api/notifications` exists).
- `[NOT YET IMPLEMENTED IN BACKEND]` **Standalone `GET /api/members/{memberId}/balance` endpoint** (read `balance` from `GET /api/members/{memberId}/profile` instead).

