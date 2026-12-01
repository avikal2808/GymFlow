# GymFlow — Current Design, Delivery Status & Handover

**Document date:** 28 November 2026  
**Backend version:** `0.0.1-SNAPSHOT`  
**Stack:** Java 21, Spring Boot 4.2, Spring Security 7, Hibernate 7, PostgreSQL 18, Flyway, H2 (local/test only)

**Document role:** This is the authoritative current design and delivery-status document. The implemented REST contract is in [docs/API.md](docs/API.md); the implemented V1 data model is in [docs/DATA_MODEL.md](docs/DATA_MODEL.md); the locked target messaging/wallet design (V2, not implemented yet) is in [docs/MESSAGING_ARCHITECTURE.md](docs/MESSAGING_ARCHITECTURE.md). Earlier messaging assumptions — n8n sending, one global sender, charging when Meta accepts — are superseded.

**Current state:** Membership, payments, dashboard, CSV and back-office APIs are implemented and verified (68 tests). Paid WhatsApp messaging is **gated off by default** until the reservation/delivery lifecycle and per-gym sender are implemented. Frontend, production deployment, manual subscription operations and n8n workflows remain.

---

## 0. Current design at a glance

GymFlow is **one central, multi-tenant deployment**: one API and one PostgreSQL database serve every gym. Selling to another gym creates another tenant row, not another deployment.

| Area | Current design decision | Status |
|---|---|---|
| Tenancy | Shared database, `gym_id` on every tenant table, tenant derived from JWT | Implemented and tested |
| Authentication | JWT access tokens + rotating hashed refresh tokens + BCrypt | Implemented and tested |
| Memberships | Inclusive dates, exact calendar months, early renewal extension, overlap prevention | Implemented and tested |
| Payments | Immutable ledger, partial payments, outstanding balance | Implemented and tested |
| Dashboard / CSV | Owner dashboard, filtered CSV import/export | Implemented and tested |
| **Paid messaging lifecycle** | Reserve at dispatch → capture only on delivered + billable → release on failure; ambiguous sends become `UNKNOWN` and are never auto-retried | **Design locked; code pending** |
| **WhatsApp sender** | Each gym connects its own WABA/number via Embedded Signup under GymFlow's Meta app; backend sends; n8n holds no Meta tokens | **Design locked; code pending** |
| **Tenant discovery** | Paginated batch endpoint across active, WhatsApp-connected gyms; no manual gym-id lists | **Design locked; code pending** |
| **GymFlow subscription billing** | Manual for the first 1–5 gyms: period, renewal date, 15-day grace, suspend/reactivate; Razorpay/Stripe later | Partial: status/grace fields and internal update exist; period/admin operations pending |
| **Platform admin** | Minimal admin API/UI: search gyms, usage, wallet, suspend, top-up, reset owner password | Pending |
| **Security hardening** | JWT/tenant isolation/CORS present; rate limits, login throttling, audit log, token cleanup, tested restore pending | Partial |

### Launch gate

Paid WhatsApp messaging is disabled by default:

```properties
WHATSAPP_PAID_MESSAGING_ENABLED=false
```

The transitional `POST /api/internal/notifications` endpoint returns `503 PAID_MESSAGING_DISABLED` while the gate is off. Local/demo and test profiles enable it only for the seeded demo and automated tests.

Do **not** enable it for a paying gym until the acceptance criteria in [docs/MESSAGING_ARCHITECTURE.md](docs/MESSAGING_ARCHITECTURE.md) pass.

---

## 1. Executive summary

GymFlow is a **single central, multi-tenant application**. One API deployment and one PostgreSQL database serve every gym. Each gym is a tenant identified by `gym_id`; selling to another gym means **creating another tenant account**, not deploying another server or database.

At handover:

- The gym-facing membership, payment, dashboard, CSV and back-office APIs are implemented.
- The PostgreSQL schema, Flyway migration, tenant isolation and core business rules are implemented and tested.
- **68 automated tests pass** (`./mvnw test`).
- The application was run against **PostgreSQL 18**, with Flyway applying the schema and Hibernate validating it.
- A clean `package` build produces a runnable JAR.
- Docker, Compose, Nginx and backup assets are provided.
- A demo gym is seeded in the local profile for frontend integration.
- The React frontend, production infrastructure, platform admin console and n8n workflows are **not** built yet.
- Paid WhatsApp messaging is disabled by default. The current code is transitional; the target lifecycle and per-gym sender are specified but not yet implemented.

---

## 2. Repository contents

```
backend/
|-- pom.xml
|-- mvnw / mvnw.cmd
|-- Dockerfile
|-- docker-compose.yml
|-- .env.example
|-- .dockerignore
|-- README.md                  # setup, business rules, deployment
|-- HANDOVER.md                # this document
|-- docs/
|   |-- API.md                 # endpoint-by-endpoint contract
|   |-- DATA_MODEL.md          # ER diagram and table details
|   |-- MESSAGING_ARCHITECTURE.md # locked messaging/wallet design (V2 pending)
|   `-- GymFlow.postman_collection.json
|-- deploy/
|   |-- nginx.conf             # reverse proxy + TLS example
|   `-- backup.sh              # daily PostgreSQL backup
|-- src/main/java/com/gymflow/backend/
|   |-- config/                # properties, clock, request id, startup checks
|   |-- common/                # errors, pagination, money/phone helpers
|   |-- domain/                # JPA entities and enums
|   |-- repository/            # Spring Data repositories
|   |-- security/              # JWT, internal key, webhook HMAC, security chains
|   |-- service/               # business logic
|   |-- web/                   # REST controllers
|   |-- web/dto/               # request/response records
|   `-- seed/                  # demo data
|-- src/main/resources/
|   |-- application.yml
|   |-- application-local.yml
|   `-- db/migration/V1__init_schema.sql
`-- src/test/
    |-- service/               # unit tests
    `-- ...                    # HTTP integration tests
```

---

## 3. What has been created in the backend

### 3.1 Architecture

```
React frontend
     │  JWT Bearer
     ▼
Spring Security filter chain
     │  AuthPrincipal(userId, gymId, role)
     ▼
REST controllers
     ▼
Services (tenant scoping, business rules, transactions)
     ▼
Spring Data JPA / Hibernate
     ▼
PostgreSQL

n8n ── X-Internal-Api-Key ──▶ /api/internal/**
Meta ── signed webhook ─────▶ /api/webhooks/whatsapp
```

- Stateless API; no server-side HTTP session.
- All owner requests are scoped by the gym id inside the verified JWT.
- Internal automation uses a separate security chain and API key.
- Every request gets an `X-Request-Id`, also returned in error responses.

### 3.2 Tenancy

- `gyms` is the tenant root.
- `users`, `members`, `membership_plans`, `memberships`, `payments`, `message_wallets`, `wallet_transactions` and `notification_logs` are tenant-owned.
- Every tenant table has a `gym_id` foreign key and tenant-aware indexes.
- A request can never select another gym by sending `gymId`; that field is not part of owner DTOs. Cross-tenant ids return `404`.
- Tenant isolation is tested for members, plans, memberships, renewals, payments and dashboard.

### 3.3 Database schema (V1)

Ten application tables plus Flyway history:

| Table | Purpose |
|---|---|
| `gyms` | Gym profile, tier, subscription status, trial/grace, member limit, WhatsApp settings |
| `users` | Owner/staff login accounts, BCrypt password hash, role, active flag |
| `members` | Member contact and joining data, WhatsApp consent, soft archive |
| `membership_plans` | Plan name, duration in calendar months, price, archived flag |
| `memberships` | Concrete membership period, plan snapshot, fee, cancellation |
| `payments` | Immutable payment ledger entries linked to a membership |
| `refresh_tokens` | SHA-256 hashes of rotating refresh tokens |
| `message_wallets` | One prepaid WhatsApp wallet per gym |
| `wallet_transactions` | Top-up/deduction ledger with balance-after |
| `notification_logs` | WhatsApp send/delivery audit with idempotency key |

Important constraints:

- Partial unique index for active member phone numbers: `(gym_id, right(phone, 10)) where archived = false`.
- Partial unique index for active plan names per gym.
- Unique `(gym_id, idempotency_key)` on notification logs.
- Unique `provider_message_id` when present.
- Foreign keys and `ON DELETE` rules preserve ledger integrity.

Full ER diagram: [docs/DATA_MODEL.md](docs/DATA_MODEL.md).  
Migration: [V1__init_schema.sql](src/main/resources/db/migration/V1__init_schema.sql).

### 3.4 Authentication and security

Implemented:

- `POST /api/auth/login` with email/password and BCrypt.
- HS256 JWT access tokens, 30-minute default lifetime.
- Refresh tokens: 256-bit random, only SHA-256 hashes stored, rotated on every refresh.
- `POST /api/auth/logout` revokes the refresh token.
- `POST /api/auth/change-password` verifies the current password and revokes all sessions.
- `GET /api/auth/me`.
- Login is rejected for disabled accounts; responses do not reveal whether an email exists.
- Password validation and minimum length.
- Separate `/api/internal/**` chain with constant-time API-key comparison.
- Meta webhook HMAC validation over the raw body.
- CORS allow-list for the React dev origins.
- Structured error envelope; no stack traces or SQL details returned.
- Startup warnings when development secrets are still configured.
- `JWT_SECRET` is validated to be at least 32 bytes.

### 3.5 Gym and subscription management

Implemented:

- Read/update gym profile.
- Read usage: tier, member limit, used slots, remaining, subscription status, writes allowed.
- Tier limits: Starter 100 / Pro 200, enforced on create, restore and CSV import.
- Subscription states: `TRIAL`, `ACTIVE`, `PAST_DUE`, `SUSPENDED`, `CANCELLED`.
- Suspended/cancelled gyms can still log in, read data and export CSV, but mutations return `402 SUBSCRIPTION_SUSPENDED`.
- Grace-period check for `PAST_DUE` when `graceEndsAt` is set.
- Internal onboarding: create gym + owner + wallet in one call.
- Internal subscription update: tier, status, grace date.

### 3.6 Membership plans

Implemented:

- Create, read, update, archive and restore plans.
- Duration 1–36 calendar months; price validation.
- Per-gym unique active plan names.
- Archive instead of delete, preserving membership history.
- Historical memberships store a plan name and fee snapshot.

### 3.7 Members

Implemented:

- Create, edit, get, profile, archive, restore.
- Search by name, phone digits or email.
- Filter by status (`ACTIVE`, `EXPIRING_SOON`, `EXPIRED`, `UPCOMING`, `NO_PLAN`, `ARCHIVED`).
- Pagination and sorting.
- Duplicate-phone detection across `+91` and 10-digit forms.
- Member limit enforcement.
- Profile includes membership history, payments, recent notifications and balance summary.
- Status is derived from dates at read time, so it cannot drift.
- Soft archive preserves history and frees a member slot.

### 3.8 Membership and renewal engine

Implemented:

- Inclusive start and end dates.
- Exact calendar months, not 30-day approximations.
- Month-end clamping: `2026-01-31 + 1 month = 2026-02-28`.
- Early renewal starts the day after the latest expiry.
- Renewal after expiry starts today (no back-filling).
- Overlapping non-cancelled memberships are rejected (`409 MEMBERSHIP_OVERLAP`).
- Renewal quote includes the next start/end, fee and current outstanding balance.
- Cancellation is allowed only when the membership has no payments.
- Membership history is never deleted.

### 3.9 Payments and balances

Implemented:

- Record full or partial payments: `CASH`, `UPI`, `BANK_TRANSFER`, `CARD`, `OTHER`.
- Payment must belong to the path member and a non-cancelled membership.
- Payment cannot exceed the outstanding balance.
- Fully paid memberships reject further payments.
- Payment timestamps support back-dating.
- Immutable ledger: no update or delete endpoints.
- Per-membership balance: `total_fee − sum(payments)`.
- Member balance summary and gym-wide outstanding balance.
- Payment search by date range, method and member, with pagination.

### 3.10 Dashboard

Implemented:

- Total members, active, expiring within 7 days, expired, no-plan and archived counts.
- Today's collections (in `APP_TIMEZONE`).
- Total outstanding balance.
- Total collected.
- Recent payments.
- Recent notifications.
- Current plan usage and remaining member slots.
- Wallet balance and low-balance flag.
- Suspended-gym flag (`writesAllowed`).

### 3.11 CSV import/export

Implemented:

- Downloadable import template.
- Import columns: name, phone, email, gender, date of birth, joining date, address, notes, WhatsApp consent, plan, plan start, total fee.
- Header aliases and case/space normalisation.
- Dates accept `YYYY-MM-DD` and `DD/MM/YYYY`.
- Per-row validation and per-row persistence.
- Duplicate detection within the file and against existing active members.
- Invalid plan, invalid phone, future joining date and limit overflow are reported per row.
- Valid rows import even when other rows fail.
- Maximum 5 MB and 2,000 rows.
- Filtered CSV export with member status, current plan and balance columns.

### 3.12 WhatsApp wallet and notifications

> **Demo-only, not launch-safe.** Production paid messaging is disabled by `WHATSAPP_PAID_MESSAGING_ENABLED=false`.

Implemented for the demo:

- Per-gym prepaid wallet, wallet read and internal top-up.
- Reminder eligibility for 7/3/1-day and payment reminders (one gym per request).
- Idempotency keys for notification records.
- `POST /api/internal/notifications` records a send and debits the wallet **at acceptance time**.
- Delivery-status webhook mapping and owner notification history.
- Notification statuses: `PENDING`, `SENT`, `DELIVERED`, `READ`, `FAILED`.

Known limitations that block paid launch:

- Charge is taken on acceptance, not on delivery.
- No wallet hold/reservation around the external Meta send.
- One global Meta sender model; no per-gym WhatsApp number.
- No provider pricing/cost reconciliation.
- n8n must know each gym id.
- No refund/adjustment path for failed or ambiguous sends.

Target design and V2 schema: [docs/MESSAGING_ARCHITECTURE.md](docs/MESSAGING_ARCHITECTURE.md).

### 3.13 Internal API for n8n / back office

All require `X-Internal-Api-Key`:

- Create gym and owner.
- Get gym details.
- Update subscription/tier/grace.
- Get wallet and top up.
- Fetch eligible reminders for one gym.
- Record a sent notification and debit the wallet (transitional; blocked in production by default).
- List gym notification history.

The transitional reminder/record endpoints will be joined by batch discovery, reservation, dispatch, cancel and reconcile endpoints described in the messaging architecture.

### 3.14 Demo data

The `local` profile seeds:

- One gym: Iron Pulse Fitness (Pro, 200-member limit).
- One owner: `owner@gymflow.app` / `Password123!`.
- Four plans: Monthly, Quarterly, Half-Yearly, Yearly.
- Ten members covering active, expiring-soon, expired, upcoming, no-plan and archived states.
- Partial payments, an outstanding balance, and two sent WhatsApp reminder logs.
- A prepaid wallet with real deductions.

### 3.15 Operations assets

- Multi-stage Dockerfile (non-root user, health check).
- Compose with PostgreSQL, API and optional n8n profile.
- `.env.example` with all required secrets.
- Nginx reverse-proxy/TLS example.
- Daily PostgreSQL backup script with retention.
- Local H2 profile for zero-dependency development.
- Test profile with H2 in PostgreSQL compatibility mode.

### 3.16 Automated tests (68 passing)

| Test class | Tests | Covers |
|---|---:|---|
| `MembershipDateCalculatorTest` | 14 | Calendar months, leap years, month-end clamping, renewal start |
| `AuthServiceTest` | 7 | Login, disabled account, refresh rotation/revocation (Mockito) |
| `AuthFlowIT` | 6 | Login, me, refresh reuse, logout, password change, 401s |
| `TenantIsolationIT` | 3 | Cross-tenant reads/writes, forged gym id, renewal isolation |
| `MembershipEngineIT` | 7 | Activation, early/late renewal, overlap, quote, cancellation |
| `PaymentEngineIT` | 6 | Partial/full payments, overpay, immutability, filters, cancellation |
| `MemberLimitIT` | 2 | Limit enforcement, archive/restore, archived filter |
| `CsvImportIT` | 6 | Mixed rows, duplicates, plan errors, export, template, limits |
| `DashboardIT` | 2 | Counts, collections, outstanding, tenant scoping |
| `NotificationWalletIT` | 6 | Eligibility, idempotency, wallet, 402, webhook, opt-out |
| `NotificationServiceTest` | 1 | Paid-messaging kill switch has no side effects |
| `ApiValidationIT` | 7 | Error envelope, malformed JSON, 405, suspension, profile |
| `BackendApplicationTests` | 1 | Full context boot |
| **Total** | **68** | |

Run with:

```bash
./mvnw test
```

---

## 4. Verification performed

- `./mvnw clean package` → build success, executable JAR.
- `./mvnw test` → **68 tests, 0 failures, 0 errors**.
- Paid-messaging kill switch tested: the transitional record endpoint returns `503 PAID_MESSAGING_DISABLED` with no wallet or tenant side effects.
- Application started against **PostgreSQL 18**:
  - Flyway applied `V1` successfully.
  - Hibernate `ddl-auto=validate` passed.
  - Demo data seeded.
  - Login, dashboard, member list, duplicate-phone conflict verified.
- Application started from the packaged JAR with the local profile: health and login verified.
- CORS preflight from `http://localhost:5173` verified.
- Webhook without a signature returns `401 INVALID_WEBHOOK_SIGNATURE`; valid signatures update delivery status.
- Month-end membership math verified through the API (`2026-01-31 → 2026-02-28`).

**Not verified here:**

- V2 messaging lifecycle, per-gym sender accounts, batch tenant discovery and provider-cost reconciliation — design only, not implemented.
- Docker image build — Docker is not installed on the development machine. The Compose YAML and configuration were validated, but `docker compose build` must be run on the deployment host.
- Real Meta WhatsApp send/template approval.
- Production TLS/domain setup.
- n8n workflows (not in this repository).

---

## 5. What is complete vs what remains

### 5.1 Complete

- [x] Multi-tenant schema and Flyway migration
- [x] JWT authentication with rotating refresh tokens
- [x] Tenant isolation and tests
- [x] Gym profile, usage and subscription states
- [x] Membership plan CRUD and archive
- [x] Member CRUD, search, profile, archive/restore
- [x] Member limit enforcement
- [x] Calendar-month membership engine and renewals
- [x] Overlap prevention and renewal quotes
- [x] Immutable payment ledger and outstanding balance
- [x] Dashboard summary
- [x] CSV import/export
- [x] Demo WhatsApp wallet/reminder plumbing (not launch-safe)
- [x] Transitional internal notification API
- [ ] Paid WhatsApp lifecycle: reservation, per-gym sender, delivery-based capture, reconciliation
- [x] Demo seed data
- [x] Global error handling and validation
- [x] Docker/Compose/Nginx/backup assets
- [x] API documentation and Postman collection
- [x] 68 automated tests

### 5.2 Backend work remaining

#### Priority 0 — before the first paying gym

| Item | Why it is needed | Notes |
|---|---|---|
| **Messaging lifecycle + wallet holds (critical)** | Current flow charges on acceptance and can double-send. | Reserve → dispatch → capture on delivered/billable → release on failure. See [docs/MESSAGING_ARCHITECTURE.md](docs/MESSAGING_ARCHITECTURE.md). |
| **Per-gym WhatsApp accounts + backend sender (critical)** | Gyms must send from their own number; n8n cannot hold per-gym Meta tokens. | `gym_whatsapp_accounts`, encrypted tokens, Embedded Signup, webhook routing by `phone_number_id`, backend Meta sender. |
| **Batch tenant discovery (critical)** | n8n cannot maintain a manual list of gym ids. | Paginated `/api/internal/reminders/eligible/batch` across active, connected gyms. |
| **Provider cost + reconciliation (critical)** | Customers must not be billed for failed messages; margin must be visible. | Store Meta `billable`/pricing category, rate-card provider cost, unresolved queue and manual reconcile. |
| **Manual subscription operations** | First 1–5 gyms pay manually; Razorpay is premature. | Record subscription period, renewal date, last paid date, 15-day grace, suspend/reactivate. Defer gateway. |
| **Platform admin API/UI** | Onboarding and support cannot depend on raw curl. | List/search gyms, create, usage, wallet, suspend, top-up, reset owner password, unresolved notifications. |
| **Production infrastructure** | The app currently runs locally. | Managed PostgreSQL, domain, TLS, firewall, backups + tested restore, monitoring, log aggregation. |
| **Meta WhatsApp onboarding** | Sending requires WABAs, phone numbers and approved templates. | Start business verification and template approval early. |
| **Secret rotation** | Development defaults are in repo configuration. | Real `JWT_SECRET`, `INTERNAL_API_KEY`, `WHATSAPP_APP_SECRET`, `WHATSAPP_CREDENTIAL_KEY`; restrict CORS; disable seed. |
| **Password reset / owner invite** | A new owner needs a safe first login. | Email delivery or one-time invite link. |
| **Production runbook** | Deploy, rollback and restore must be reproducible. | Document deploy, migration, rollback, restore, key rotation and incidents. |

#### Priority 1 — shortly after launch

- Per-gym and per-IP rate limiting; login throttling/lockout.
- Audit log (`audit_events`) for administrative changes.
- Per-gym timezone if you expand beyond India (`gyms.timezone`; currently one global `APP_TIMEZONE`).
- PostgreSQL Row-Level Security as defence in depth.
- Scheduled cleanup of expired/revoked refresh tokens.
- Automated subscription billing (Razorpay/Stripe), once manual billing is validated.
- Provider invoice import and reconciliation report.
- Payment/collection reports beyond the dashboard.
- OpenAPI 3 specification generated from the controllers.
- Data retention/deletion policy and a per-gym data export package.
- Structured metrics tagged by gym id (Micrometer/Prometheus).
- More granular roles (staff accounts with limited permissions).

#### Priority 2 — roadmap, not MVP

- QR attendance/check-in and attendance history.
- Trainer and staff management.
- Online payment gateway for gym members.
- Multi-branch gyms.
- Advanced reports and business insights.
- Member-facing portal/app.
- Workout/diet plans.

---

## 6. Frontend setup requirements

### 6.1 Stack and environment

Recommended: **Vite + React + TypeScript**, mobile-first.

```bash
# .env.local
VITE_API_BASE_URL=http://localhost:8080
```

The backend already allows these origins by default:

```
http://localhost:5173
http://127.0.0.1:5173
http://localhost:3000
```

Add the production frontend origin through `CORS_ORIGINS` on the backend.

### 6.2 Authentication flow

Endpoints:

- `POST /api/auth/login` → access token + refresh token.
- `POST /api/auth/refresh` → new pair; old refresh token is revoked.
- `POST /api/auth/logout`.
- `GET /api/auth/me`.
- `POST /api/auth/change-password`.

Frontend requirements:

1. Login screen stores the token pair after a successful response.
2. Attach `Authorization: Bearer <accessToken>` to every owner request.
3. On `401 TOKEN_INVALID`, call refresh **once**, then retry the original request.
4. If refresh fails (`401`), clear tokens and redirect to login.
5. Queue concurrent 401s behind a single refresh request to avoid a refresh storm.
6. On logout, call the logout endpoint, then clear local state.
7. Store `gym` and `user` from the login/me response for display and permissions.

Token storage note: the API returns refresh tokens in JSON. For an internal MVP, storing tokens in `localStorage` is workable; for public production, prefer an httpOnly refresh cookie via a BFF, or at minimum keep tokens in memory plus `sessionStorage` and strictly sanitise rendered content. This is a frontend/security decision to document.

### 6.3 Tenant rules for the frontend

- Never send a `gymId` in owner requests.
- The gym is inferred from the token.
- Do not build a gym switcher unless the user has multiple accounts; each login is one gym.
- All ids are UUID strings.
- Dates are `YYYY-MM-DD`; do not apply timezone conversion to membership dates.
- Money is a JSON number in INR; format with `Intl.NumberFormat('en-IN', { style: 'currency', currency: 'INR' })`.
- Enums are uppercase strings. Send and compare exactly.

### 6.4 API client conventions

- Base URL from `VITE_API_BASE_URL`.
- JSON content type for normal requests.
- Multipart for CSV import (`file` field).
- CSV export: request as `blob`, then trigger a download.
- Pagination: `page` (zero-based) and `size` (max 100).
- Search: `q`.
- Member status: `status`.
- Error shape: `{ status, code, message, details[] }`.
- Show `details[].message` next to form fields when present.

### 6.5 Screens and API mapping

> **Wallet and automation screens:** the current `GET /api/wallet` is demo plumbing. The target response adds `availableBalance`, `heldBalance` and `totalBalance` (see [docs/MESSAGING_ARCHITECTURE.md](docs/MESSAGING_ARCHITECTURE.md)). Do not expose send controls or enable paid reminders while the launch gate is off; build the UI against the V2 contract when it ships.

| Screen / flow | Backend endpoint(s) |
|---|---|
| Owner login | `POST /api/auth/login` |
| App boot / session restore | `GET /api/auth/me` |
| Dashboard | `GET /api/dashboard/summary` |
| Member list + search + status tabs | `GET /api/members?q=&status=&archived=&page=&size=&sort=&direction=` |
| Add member | `POST /api/members` |
| Edit member | `PUT /api/members/{id}` |
| Member profile | `GET /api/members/{id}/profile` |
| Archive / restore member | `POST /api/members/{id}/archive`, `POST /api/members/{id}/restore` |
| Plans list | `GET /api/plans` |
| Create/edit plan | `POST /api/plans`, `PUT /api/plans/{id}` |
| Archive/restore plan | `DELETE /api/plans/{id}`, `POST /api/plans/{id}/restore` |
| Assign membership | `POST /api/members/{id}/memberships` |
| Renewal quote | `GET /api/members/{id}/renewal-quote?planId=` |
| Renew membership | `POST /api/members/{id}/memberships/renew` |
| Membership history/current | `GET /api/members/{id}/memberships`, `.../current` |
| Cancel membership | `POST /api/memberships/{id}/cancel` |
| Record payment | `POST /api/members/{id}/payments` |
| Payment history | `GET /api/members/{id}/payments`, `GET /api/payments?...` |
| CSV import | `GET /api/members/import/template`, `POST /api/members/import` |
| CSV export | `GET /api/members/export?q=&status=&archived=` |
| WhatsApp wallet | `GET /api/wallet`, `GET /api/wallet/transactions` |
| Delivery logs | `GET /api/notifications?memberId=&type=&status=` |
| Gym settings | `GET /api/gym`, `PUT /api/gym`, `GET /api/gym/usage` |
| Change password | `POST /api/auth/change-password` |

### 6.6 UI behaviour rules

- **Expiry labels:** show "Expiring soon" for 0-7 days; "Expired" for any past end date.
- **Inclusive dates:** a membership ending 30 November should display as valid through 30 November.
- **Member limit:** show a banner when `membershipLimit.remaining` is 0; prompt upgrade/archive on `409 MEMBER_LIMIT_REACHED`.
- **Suspended gym:** `402 SUBSCRIPTION_SUSPENDED` should show a persistent read-only banner; reads and CSV export still work.
- **Duplicate phone:** map `DUPLICATE_PHONE` to the phone field.
- **Payment modal:** never allow an amount above the membership’s `outstandingBalance`.
- **Renewal:** always fetch the renewal quote before confirming, and show the computed next period.
- **Archive:** confirm explicitly; archived members disappear from the default list.
- **CSV import:** show a preview/result table with row statuses (`IMPORTED`, `DUPLICATE`, `INVALID`, `LIMIT_REACHED`), not just a success toast.
- **Offline/empty states:** handle zero members, zero plans and zero payments gracefully.
- **Mobile:** bottom navigation, large touch targets, forms usable one-handed.

### 6.7 Suggested TypeScript types

```ts
export type MemberStatus =
  | 'ACTIVE' | 'EXPIRING_SOON' | 'EXPIRED'
  | 'UPCOMING' | 'NO_PLAN' | 'ARCHIVED';

export type PaymentMethod =
  | 'CASH' | 'UPI' | 'BANK_TRANSFER' | 'CARD' | 'OTHER';

export type Gender = 'MALE' | 'FEMALE' | 'OTHER';

export interface PageResponse<T> {
  content: T[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
  first: boolean;
  last: boolean;
}

export interface ApiError {
  timestamp: string;
  status: number;
  code: string;
  message: string;
  path: string;
  requestId: string;
  details: { field: string; message: string }[];
}
```

### 6.8 Frontend testing / QA checklist

- Login success, wrong password, expired token, refresh failure.
- Token refresh on a 401 and retry of the original request.
- Logout clears tokens and returns to login.
- Dashboard counts match the member list.
- Create/edit/archive/restore member.
- Duplicate phone error renders on the phone field.
- Membership activation, early renewal, expired renewal and overlap error.
- Partial payment, full payment and overpayment block.
- CSV template download, import with mixed rows, export download.
- Mobile viewport testing at 360×640, 390×844 and tablet width.
- Empty states and slow-network loading states.
- Suspended-gym read-only banner.
- No `gymId` is ever sent in owner requests.

---

## 7. Automation setup (n8n + Meta WhatsApp)

> **BLOCKED for paid messaging** until [docs/MESSAGING_ARCHITECTURE.md](docs/MESSAGING_ARCHITECTURE.md) is implemented and accepted. Do not launch the workflows below against paying gyms using the current `record` flow.

### 7.1 Locked architecture

- **Per-gym sender:** each gym connects its own WhatsApp Business number/WABA under GymFlow's Meta app (Embedded Signup).
- **Backend sends:** Spring Boot holds encrypted per-gym tokens and calls Meta. n8n holds no Meta access token, phone number id or WABA id.
- **Reservation before send:** n8n asks the backend to reserve a notification, then asks the backend to dispatch it. The backend performs the Meta call.
- **Charge on delivery:** the customer wallet is held at reservation, captured on delivered + billable, and released on failure/expiry.
- **Batch discovery:** n8n fetches eligible reminders across all gyms; it never maintains a list of gym ids.

```
n8n cron
  → GET /api/internal/reminders/eligible/batch?type=EXPIRY_7D&page=0&size=50
  → POST /api/internal/notifications/reserve   (hold wallet)
  → POST /api/internal/notifications/{id}/dispatch  (backend calls Meta)
Meta
  → POST /api/webhooks/whatsapp  (route by phone_number_id, capture/release)
```

### 7.2 Prerequisites

- Meta Business verification.
- GymFlow Meta app with Embedded Signup configured.
- Each gym's WABA and phone number connected; templates approved in that WABA.
- `WHATSAPP_CREDENTIAL_KEY` configured for token encryption.
- n8n instance and backend HTTPS URL.
- `INTERNAL_API_KEY` known only to n8n and ops.
- `WHATSAPP_APP_SECRET` / `WHATSAPP_VERIFY_TOKEN` configured.
- `WHATSAPP_PAID_MESSAGING_ENABLED=false` until acceptance criteria pass.

### 7.3 n8n credentials

n8n needs only:

```
GYMFLOW_BASE_URL=https://api.yourdomain.com
GYMFLOW_INTERNAL_API_KEY=<same as backend INTERNAL_API_KEY>
```

It must **not** have `META_ACCESS_TOKEN`, `META_PHONE_NUMBER_ID` or `META_WABA_ID`. Those belong to the backend and to each gym's connection.

### 7.4 Workflows required

| # | Workflow | Trigger | Core calls |
|---|---|---|---|
| 1 | Daily expiry batch | Cron daily, e.g. 09:00 IST | `GET /api/internal/reminders/eligible/batch?type=EXPIRY_7D&page=0&size=50` (repeat pages) |
| 2 | 7-day reminders | Daily | Reserve → dispatch each eligible item |
| 3 | 3-day reminders | Daily | Same with `EXPIRY_3D` |
| 4 | 1-day reminders | Daily | Same with `EXPIRY_1D` |
| 5 | Payment reminders | Daily/weekly | Same with `PAYMENT_REMINDER` |
| 6 | Failure handling | Per execution | Retry only API/network failures; never auto-retry `SENDING`/`UNKNOWN`/`SENT` |
| 7 | Wallet guard | Per execution | `402 WALLET_INSUFFICIENT_BALANCE` pauses that gym/batch and alerts the owner |

### 7.5 Workflow sequence

```
1. page = 0
2. loop:
     response = GET /api/internal/reminders/eligible/batch?type=EXPIRY_7D&page=page&size=50
     for each item:
       reservation = POST /api/internal/notifications/reserve {
         gymId, memberId, membershipId, type, idempotencyKey,
         customerCharge, pricingCategory
       }
       if reservation.duplicate -> skip (already handled)
       dispatch = POST /api/internal/notifications/{id}/dispatch {
         templateName, languageCode, parameters
       }
       switch dispatch.status:
         SENT/DELIVERED/READ -> success
         SENDING -> do not call dispatch again; monitor
         UNKNOWN -> alert for reconciliation; do not resend
         FAILED -> log; hold already released
       if 402 WALLET_INSUFFICIENT_BALANCE -> stop this gym/batch and alert
     page += 1
3. write execution summary
```

### 7.6 Idempotency and at-most-once rules

- Use the `idempotencyKey` returned by eligibility.
- `reserve` with the same key returns the existing notification and never creates a second hold.
- `dispatch` claims the notification once; repeated calls return the current state without calling Meta again.
- A crash after Meta accepts but before the backend stores the result leaves `SENDING`, then `UNKNOWN`. It must be reconciled manually; it must **not** be retried automatically.
- Duplicate Meta webhooks are ignored by provider message id and monotonic status.
- The backend is the source of truth for delivery and wallet state.

### 7.7 Error handling

| Response | Action |
|---|---|
| `401 INTERNAL_API_KEY_INVALID` | Stop; fix the credential |
| `402 WALLET_INSUFFICIENT_BALANCE` | Pause that gym/batch; alert owner; top up |
| `402 SUBSCRIPTION_SUSPENDED` | Skip the gym until active |
| `409 WHATSAPP_NOT_CONNECTED` | Skip the gym; ask owner to reconnect |
| `409` duplicate | Treat as already handled; do not send |
| `5xx` / network error on **reserve** | Safe to retry; no external send yet |
| `5xx` / network error on **dispatch** | Do not retry blindly; query the notification state and reconcile |
| Meta 4xx | `FAILED`; hold released |
| Meta timeout/5xx | `UNKNOWN`; hold retained; reconcile |

### 7.8 Meta webhook setup

- Callback URL: `https://api.yourdomain.com/api/webhooks/whatsapp`
- Verify token: `WHATSAPP_VERIFY_TOKEN`
- Subscribe to `messages`.
- One webhook serves all gyms; routing uses `metadata.phone_number_id`.
- Signature: `X-Hub-Signature-256` with the GymFlow app secret.
- Unknown phone number ids are logged and acknowledged, never assigned to a guess.

### 7.9 Dry-run acceptance checklist

- [ ] Two test gyms connected with different WhatsApp numbers.
- [ ] Batch eligibility returns both gyms without manual ids.
- [ ] Reserve holds wallet funds; duplicate reserve returns the same notification.
- [ ] Dispatch sends from the correct gym's number.
- [ ] A second dispatch does not send twice.
- [ ] Delivered webhook captures exactly once.
- [ ] Failed webhook releases exactly once.
- [ ] A killed workflow after Meta accepts leaves `UNKNOWN`, not a duplicate.
- [ ] Wallet available + held reconcile to total.
- [ ] Reconciliation resolves an `UNKNOWN` notification.
- [ ] No Meta token appears in n8n.

## 8. Selling to multiple gyms — operating model

This is the most important commercial/technical point:

> **You deploy once. You create gym accounts many times.**

For each new gym:

1. Close the sale and choose Starter/Pro.
2. Call `POST /api/internal/gyms` (or later, use the admin console).
3. The system creates a gym row, an owner login and a wallet.
4. Send the owner the platform URL and temporary password.
5. They create plans, import members and start recording payments.

No new VPS, database, domain or deployment is required. A code change or Flyway migration is deployed **once** and applies to all gyms. Separate deployments are only justified for enterprise contracts that require dedicated infrastructure.

What to add before scaling past a handful of gyms:

- A platform admin console (list/create/suspend/top-up/reset owner).
- Manual subscription period tracking first; automated billing later.
- Proper monitoring and backups.
- Support runbook and per-gym data export.

---

## 9. Deployment checklist

### Environment

- [ ] Domain and DNS configured.
- [ ] VPS or managed container platform provisioned.
- [ ] PostgreSQL provisioned (managed recommended).
- [ ] `.env` created from `.env.example`; all `change-me` values replaced.
- [ ] `JWT_SECRET` at least 32 random characters.
- [ ] `INTERNAL_API_KEY` random and stored in a password manager.
- [ ] `CORS_ORIGINS` set to the production frontend domain only.
- [ ] `SEED_ENABLED=false`.
- [ ] `APP_TIMEZONE=Asia/Kolkata` (or the operating timezone).
- [ ] `WHATSAPP_PAID_MESSAGING_ENABLED=false` until the V2 lifecycle is deployed.
- [ ] `WHATSAPP_APP_SECRET` and `WHATSAPP_VERIFY_TOKEN` configured.
- [ ] `WHATSAPP_CREDENTIAL_KEY` configured when the per-gym sender ships (V2).

### Application

- [ ] `docker compose up -d --build` starts PostgreSQL and API.
- [ ] `/actuator/health` is healthy.
- [ ] Flyway applied the current migration (`V1` today; `V2` messaging migration when it ships).
- [ ] Create the first real gym through the internal API.
- [ ] Owner can log in.
- [ ] CSV import and export work.
- [ ] Member/membership/payment flows verified with a real gym.

### Reverse proxy and security

- [ ] Nginx/TLS configured.
- [ ] HSTS, security headers, request size limit.
- [ ] Firewall exposes only 80/443; PostgreSQL not publicly reachable.
- [ ] Backups scheduled and **restore tested**.
- [ ] Logs and uptime alerts configured.
- [ ] Secrets rotated from any development value.
- [ ] Default demo credentials are not present in production.

### Launch

- [ ] First gym onboarded.
- [ ] Existing member CSV imported and balances verified.
- [ ] Plans configured with real prices.
- [ ] Opening wallet balance loaded.
- [ ] V2 messaging lifecycle deployed; per-gym WhatsApp account connected.
- [ ] Templates approved in that gym's WABA.
- [ ] One test reminder captured only on delivery, not on acceptance.
- [ ] Failed-message and ambiguous (`UNKNOWN`) paths verified.
- [ ] `WHATSAPP_PAID_MESSAGING_ENABLED` remains false until the acceptance criteria pass; enable only for the pilot after sign-off.
- [ ] Owner trained on dashboard, members, payments and CSV.
- [ ] Support contact shared.

---

## 10. Open decisions / assumptions

| Decision | Current assumption | Needs confirmation |
|---|---|---|
| WhatsApp sender model | **Decided: per-gym WABA/number under GymFlow's Meta app** | Confirm Embedded Signup ownership and who handles Meta business verification per gym |
| WhatsApp billing policy | Capture on delivered + billable; release on failure | Confirm no charge for undelivered messages |
| Ambiguous sends | At-most-once; `UNKNOWN`, hold retained, manual reconcile | Confirm 72-hour escalation/refund policy |
| Public self-signup | Not implemented; onboarding is internal/manual | Self-serve signup or sales-led onboarding? |
| Trial duration | 14 days in internal onboarding | Product decision |
| GymFlow subscription billing | Manual for first 1–5 gyms; fields/ops to be added | Razorpay/Stripe timing after validation |
| Wallet funding | Internal top-up; no payment gateway | Who funds messages and how |
| Phone country code | 10-digit Indian numbers; `+91` accepted | Expand outside India? |
| Timezone | One global `APP_TIMEZONE` | Per-gym timezone if multi-region |
| Data retention | No deletion policy yet | How long after cancellation? |
| Member self-service | Not built | Member portal planned? |
| Attendance | Not built | Pro-tier roadmap |
| Staff logins | `STAFF` role exists but no UI/API to create staff | Needed for larger gyms |
| Admin authentication | Shared internal key for now | Human admin accounts + audit before scale |

## 11. Ownership and handover

Suggested ownership from the GymFlow execution plan:

- **Avikal (Backend/Infrastructure):** backend code, database, security, WhatsApp/Meta integration support, n8n API contract, deployment, backups, monitoring.
- **Sumit (Frontend):** React/TypeScript app, mobile-first UI, API integration, CSV UI, loading/error states, frontend tests.
- **Joint:** n8n workflows, end-to-end staging verification, first-gym onboarding, production smoke test.

Handover assets:

- Repository and this document.
- API reference: [docs/API.md](docs/API.md).
- Data model: [docs/DATA_MODEL.md](docs/DATA_MODEL.md).
- Postman collection: [docs/GymFlow.postman_collection.json](docs/GymFlow.postman_collection.json).
- Demo credentials and seed data.
- Environment variable list and `.env.example`.
- Nginx and backup examples.
- Deployment and rollback runbook (to be written before production).

---

## 12. Definition of done for the MVP launch

The MVP is ready to onboard the first paying gym when:

- [ ] Backend deployed on production HTTPS with managed PostgreSQL.
- [ ] Real secrets configured and dev defaults removed.
- [ ] Frontend login, dashboard, members, plans, renewal, payments, CSV and wallet screens complete.
- [ ] Current backend tests pass; new messaging lifecycle tests pass; frontend tests pass.
- [ ] Per-gym WhatsApp accounts connected; templates approved.
- [ ] Reservation/dispatch lifecycle implemented; wallet captured only on delivered + billable.
- [ ] Failed messages release the hold; ambiguous sends are `UNKNOWN` and reconciled.
- [ ] Batch tenant discovery works across all gyms without manual ids.
- [ ] Meta sandbox end-to-end test passes with two different gym numbers.
- [ ] `WHATSAPP_PAID_MESSAGING_ENABLED` is enabled only after the acceptance criteria pass.
- [ ] Backup and restore verified.
- [ ] First gym's members and balances imported and reconciled.
- [ ] Owner can operate the dashboard without developer assistance.
- [ ] Monitoring/alerts and a support channel are in place.

## 13. Quick reference

**Demo login (local profile only):**

```
owner@gymflow.app / Password123!
```

**Local run:**

```powershell
$env:SPRING_PROFILES_ACTIVE="local"
.\mvnw.cmd spring-boot:run
```

**PostgreSQL run:**

```bash
export DB_URL="jdbc:postgresql://localhost:5432/gymflow"
export DB_USER=gymflow DB_PASSWORD=gymflow
export JWT_SECRET="<32+ random characters>"
export INTERNAL_API_KEY="<random internal key>"
./mvnw spring-boot:run
```

**Build and test:**

```bash
./mvnw clean package
./mvnw test
```

**Health:**

```bash
curl http://localhost:8080/api/health
```

**Paid messaging:** disabled by default (`WHATSAPP_PAID_MESSAGING_ENABLED=false`). See [docs/MESSAGING_ARCHITECTURE.md](docs/MESSAGING_ARCHITECTURE.md); do not enable it for a paying gym until the V2 lifecycle acceptance criteria pass.

**Onboard a gym:**

```bash
curl -X POST https://api.yourdomain.com/api/internal/gyms \
  -H "X-Internal-Api-Key: $INTERNAL_API_KEY" \
  -H "Content-Type: application/json" \
  -d '{
    "gymName": "Second Gym",
    "ownerName": "Owner Name",
    "email": "owner@secondgym.example",
    "password": "TemporaryPassword123!",
    "phone": "9876500000",
    "city": "Bhopal",
    "tier": "STARTER",
    "walletBalance": 250.00
  }'
```


---

## Appendix A — Target V2 messaging design (locked, pending implementation)

This appendix keeps the current handover self-contained. Full detail, rationale and acceptance criteria are in [docs/MESSAGING_ARCHITECTURE.md](docs/MESSAGING_ARCHITECTURE.md). Everything in this appendix is **target design** and is not implemented in the current backend.

### A.1 Notification states

```
reserve() -> PENDING -> dispatch() -> SENDING -> SENT -> DELIVERED -> READ
                |                       |          |
                |                       |          +-> FAILED
                |                       +-> FAILED (Meta 4xx)
                +-> CANCELLED / EXPIRED (no send)

SENDING + timeout/crash -> UNKNOWN (hold retained, no auto-retry)
```

| State | Meaning | Wallet |
|---|---|---|
| `PENDING` | Reservation created | Hold |
| `SENDING` | Worker claimed the send with a lease | Hold |
| `SENT` | Meta accepted, provider id known | Hold |
| `DELIVERED` | Delivery webhook received | Capture if billable |
| `READ` | Read receipt | Captured |
| `FAILED` | Rejected or delivery failed | Release/refund |
| `CANCELLED` / `EXPIRED` | Cancelled or reservation expired before send | Release |
| `UNKNOWN` | Ambiguous external outcome | Hold retained, manual reconcile |

### A.2 Wallet model

```
available = message_wallets.balance
held      = message_wallets.held_balance
total     = available + held
```

Operations:

- `RESERVE`: available -> held.
- `CAPTURE`: held decreases; customer charged on delivered + billable.
- `RELEASE`: held -> available on failure/expiry/not billable.
- `REFUND`: available increases after a captured message is later reversed.
- `TOP_UP` / `ADJUSTMENT`: funding and manual correction.

Every operation writes a `wallet_transactions` row with `balance_after` and `held_after`.

### A.3 Target API sequence

These endpoints do not exist yet:

```
GET  /api/internal/reminders/eligible/batch?type=...&page=...&size=...
POST /api/internal/notifications/reserve
POST /api/internal/notifications/{id}/dispatch
POST /api/internal/notifications/{id}/cancel
POST /api/internal/notifications/{id}/reconcile
GET  /api/internal/notifications/unresolved
PUT  /api/internal/gyms/{gymId}/whatsapp-account
GET  /api/internal/gyms/{gymId}/whatsapp-account
```

Flow:

1. n8n fetches eligible reminders across all gyms.
2. n8n calls `reserve` with the idempotency key.
3. Backend creates `PENDING`, holds wallet funds, returns the notification id.
4. n8n calls `dispatch`; backend claims `SENDING` once and calls Meta using that gym's credentials.
5. Backend stores `SENT` + provider message id.
6. Meta webhook sets `DELIVERED`/`FAILED`; backend captures or releases.
7. Unresolved/ambiguous entries are reconciled by ops.

### A.4 Crash and ambiguity policy

| Crash point | Result | Recovery |
|---|---|---|
| Before dispatch | `PENDING` | Expire and release hold |
| Claimed, before Meta call | `SENDING` | Lease expires -> `UNKNOWN`, hold retained |
| Meta accepted, before provider id saved | `SENDING` | `UNKNOWN`, reconcile against Meta, no auto-resend |
| Provider id saved, webhook delayed | `SENT` | Webhook or reconciliation |
| Duplicate workflow run | Already `SENDING`/`SENT` | Dispatch returns current state; no second send |

At-most-once delivery is preferred over duplicate customer messages.

### A.5 Per-gym sender

- Each gym connects its own WABA and phone number under GymFlow's Meta app via Embedded Signup.
- Backend stores `waba_id`, `phone_number_id`, display number, encrypted access token and token expiry.
- Webhook routing uses `metadata.phone_number_id` to resolve the gym.
- n8n holds no Meta token, phone number id or WABA id.
- Tokens are encrypted with `WHATSAPP_CREDENTIAL_KEY` (AES-GCM); responses only expose masked metadata.

### A.6 V2 schema additions (draft)

- `gym_whatsapp_accounts`: gym id, WABA id, phone number id, encrypted token, status, token expiry, timestamps/version.
- `message_wallets.held_balance`.
- `wallet_transactions.held_after`, `notification_id`, plus reserve/capture/release types.
- `notification_logs`: `charge_status`, `reserved_amount`, `charged_amount`, `provider_cost`, `cost_source`, `pricing_category`, `pricing_model`, `provider_billable`, `reservation_expires_at`, `lease_token`, `claimed_at`, `attempt_count`, `failed_at`, `reconciled_at`, `reconciliation_note`.
- New notification statuses: `SENDING`, `CANCELLED`, `EXPIRED`, `UNKNOWN`.
- `gyms`: subscription period/renewal/last-paid dates and billing notes.

### A.7 Target n8n flow

```
GET /api/internal/reminders/eligible/batch
  -> POST /api/internal/notifications/reserve
  -> POST /api/internal/notifications/{id}/dispatch
  -> backend calls Meta with the gym's own number
  -> Meta webhook -> capture/release
```

n8n retries API/network failures only when the reservation has not been claimed. It never re-sends `SENDING`, `SENT` or `UNKNOWN`.

### A.8 Acceptance criteria

- Per-gym account connect/disconnect and encrypted token storage.
- Reserve holds funds; duplicate reserve returns the same notification.
- Dispatch claims once; second dispatch never calls Meta.
- Delivered + billable captures once; failed releases once.
- `billable=false` releases.
- Duplicate/out-of-order webhooks ignored safely.
- Ambiguous send remains `UNKNOWN`, hold retained, no auto-retry.
- Reconciliation resolves `UNKNOWN` and adjusts the wallet.
- Batch discovery covers all active/connected gyms with no manual ids.
- Webhook routes by `phone_number_id` and cannot update another gym's notification.
- Concurrency tests: double dispatch, double webhook, double reserve.
- Pilot with one gym for one full week before enabling the gate.
