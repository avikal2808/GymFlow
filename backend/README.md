# GymFlow Backend

Production-oriented Spring Boot API for **GymFlow**, a multi-tenant SaaS that helps independent gyms manage members, memberships, payments, outstanding balances and WhatsApp renewal reminders.

Built for the GymFlow MVP: React frontend, Spring Boot API, PostgreSQL, and n8n automation. The backend is the single source of truth for membership dates and money.

**Status:** Membership/payment backend complete. 68 automated tests. Flyway migration and the full application verified against PostgreSQL 18.

> **Paid WhatsApp messaging is disabled by default.** The current demo flow debits the wallet when Meta accepts a message. The corrected design — reserve at dispatch, capture only on delivered + billable, release on failure, per-gym WhatsApp numbers — is locked in [docs/MESSAGING_ARCHITECTURE.md](docs/MESSAGING_ARCHITECTURE.md) but not implemented yet. Keep `WHATSAPP_PAID_MESSAGING_ENABLED=false` and do not launch paid messaging until that lifecycle is shipped.

---

## Table of contents

- [What is implemented](#what-is-implemented)
- [Tech stack](#tech-stack)
- [Quick start with the demo database](#quick-start-with-the-demo-database)
- [Running against PostgreSQL](#running-against-postgresql)
- [Configuration](#configuration)
- [Business rules](#business-rules)
- [API overview](#api-overview)
- [Project structure](#project-structure)
- [Testing](#testing)
- [Docker deployment](#docker-deployment)
- [Security model](#security-model)
- [n8n integration](#n8n-integration)
- [Deliberate MVP scope](#deliberate-mvp-scope)
- [Documentation](#documentation)

---

## What is implemented

| Area | Delivered |
|---|---|
| Multi-tenancy | `gym_id` on every tenant table; tenant is derived from the verified JWT claim, never from request bodies or query strings |
| Authentication | Email/password login, BCrypt, HS256 access tokens, rotating refresh tokens (hashed at rest), logout, change password |
| Gym profile | Read/update profile, usage endpoint, plans (Starter 100 / Pro 200), subscription status and grace handling |
| Membership plans | CRUD plus archive/restore (soft delete preserves history), custom names, durations 1–36 months, prices |
| Members | Create, edit, search, filter by status, paginated list, profile with full history, archive/restore, duplicate phone detection |
| Membership engine | Calendar-month periods with inclusive end dates and month-end clamping, early-renewal extension, overlap prevention, renewal quotes, cancellation guard |
| Payments | Immutable ledger (no update/delete), full/partial payments, Cash/UPI/Bank/Card/Other, overpayment rejection, automatic outstanding balance |
| Dashboard | Total/active/expiring/expired/no-plan/archived counts, today's collections, total outstanding, total collected, recent payments, recent notifications, wallet status |
| CSV | Template download, row-by-row import with per-row transactions, duplicate and invalid row reporting, member limit handling, filtered CSV export |
| WhatsApp / wallet | Demo plumbing: reminder eligibility, prepaid wallet, idempotency and delivery webhook. **Paid launch gated** pending the reservation/delivery lifecycle and per-gym senders. |
| Operations | Flyway migration, H2 local/test profiles, Dockerfile, Compose with PostgreSQL and optional n8n, Nginx example, backup script |
| Quality | 68 JUnit 5 / Mockito / MockMvc tests covering auth, tenant isolation, membership math, payments, limits, CSV, dashboard, wallet, webhook and validation |

---

## Tech stack

- **Java 21**
- **Spring Boot 4.2** (Spring Framework 7, Spring Security 7, Hibernate 7)
- **PostgreSQL 18** with **Flyway** migrations
- **H2** only for the `local` and `test` profiles
- **JJWT 0.12** for tokens, **Apache Commons CSV** for imports/exports
- **Lombok**, **JUnit 5**, **AssertJ**, **MockMvc**
- **Docker** / **Docker Compose** / **Nginx**

---

## Quick start with the demo database

This runs with an in-memory H2 database and seeds a realistic demo gym. No Docker or PostgreSQL needed.

### Windows (PowerShell)

```powershell
$env:SPRING_PROFILES_ACTIVE="local"
.\mvnw.cmd spring-boot:run
```

### macOS / Linux

```bash
SPRING_PROFILES_ACTIVE=local ./mvnw spring-boot:run
```

The API starts on **http://localhost:8080**.

### Demo credentials

```
Email:    owner@gymflow.app
Password: Password123!
```

The demo gym ("Iron Pulse Fitness") includes active, expiring, expired, upcoming, no-plan and archived members, partial payments, a wallet balance, and two sent WhatsApp reminder logs.

```bash
curl http://localhost:8080/api/health

curl -X POST http://localhost:8080/api/auth/login \
  -H "Content-Type: application/json" \
  -d '{"email":"owner@gymflow.app","password":"Password123!"}'
```

Demo data is recreated on every start because the local profile uses an in-memory database.

---

## Running against PostgreSQL

### Option A — Docker Compose (recommended)

```bash
cp .env.example .env
# Edit .env: set DB_PASSWORD, JWT_SECRET and INTERNAL_API_KEY.
docker compose up -d --build
```

This starts PostgreSQL (with a health check) and the API on port `8080`. Flyway applies `V1__init_schema.sql` automatically on first start.

### Option B — existing PostgreSQL server

Create a database and user:

```sql
CREATE USER gymflow WITH PASSWORD 'gymflow';
CREATE DATABASE gymflow OWNER gymflow;
```

Then:

```bash
export DB_URL="jdbc:postgresql://localhost:5432/gymflow"
export DB_USER="gymflow"
export DB_PASSWORD="gymflow"
export JWT_SECRET="replace-with-at-least-32-random-characters"
export INTERNAL_API_KEY="replace-with-a-long-random-internal-key"
./mvnw spring-boot:run
```

Flyway runs on startup and Hibernate validates the schema (`ddl-auto=validate`). The application will not start if the migration and entities disagree.

To create the first gym and owner in a non-demo environment, use the internal onboarding endpoint:

```bash
curl -X POST http://localhost:8080/api/internal/gyms \
  -H "X-Internal-Api-Key: $INTERNAL_API_KEY" \
  -H "Content-Type: application/json" \
  -d '{
    "gymName": "Downtown Fitness",
    "ownerName": "Gym Owner",
    "email": "owner@downtown.example",
    "password": "StrongPass123!",
    "phone": "9876500000",
    "city": "Indore",
    "tier": "STARTER",
    "walletBalance": 250.00
  }'
```

---

## Configuration

All settings have environment-variable overrides.

| Variable | Default | Purpose |
|---|---|---|
| `DB_URL` | `jdbc:postgresql://localhost:5432/gymflow` | JDBC URL |
| `DB_USER` | `gymflow` | Database user |
| `DB_PASSWORD` | `gymflow` | Database password |
| `DB_POOL_SIZE` | `10` | Hikari maximum pool size |
| `PORT` | `8080` | HTTP port |
| `JWT_SECRET` | development value | HS256 key, **minimum 32 bytes**; override in production |
| `JWT_ACCESS_TTL` | `30m` | Access token lifetime |
| `JWT_REFRESH_TTL` | `30d` | Refresh token lifetime |
| `INTERNAL_API_KEY` | development value | Shared secret for `/api/internal/**` (n8n) |
| `WHATSAPP_VERIFY_TOKEN` | development value | Meta webhook verification token |
| `WHATSAPP_APP_SECRET` | development value | Meta app secret used for HMAC verification |
| `WHATSAPP_MESSAGE_COST` | `0.85` | Wallet amount reserved per message, in INR |
| `WHATSAPP_PAID_MESSAGING_ENABLED` | `false` | Kill switch for paid messaging; keep off until the corrected lifecycle ships |
| `WHATSAPP_LOW_BALANCE` | `50.00` | Low-wallet warning threshold |
| `CORS_ORIGINS` | `http://localhost:5173,...` | Comma-separated frontend origins |
| `APP_TIMEZONE` | `Asia/Kolkata` | Timezone used for "today", collections and reports |
| `SEED_ENABLED` | `false` | Seed the demo gym (local profile forces `true`) |

> **Production checklist:** set a strong `JWT_SECRET`, a strong `INTERNAL_API_KEY`, a real Meta app secret, restrictive `CORS_ORIGINS`, TLS behind Nginx, and `SEED_ENABLED=false`.

---

## Business rules

These are the rules the frontend and n8n can rely on. They are enforced in the service layer and covered by tests.

### Membership periods

- A membership covers `start_date` **through** `end_date` inclusive. A period ending on 30 November is valid until 23:59 on 30 November.
- Durations use **exact calendar months**, not 30-day approximations.
- Month-end dates are clamped. If the start day does not exist in the target month, the period ends on that month's last day:

  | Start | Duration | End (inclusive) |
  |---|---|---|
  | 2026-01-01 | 1 month | 2026-01-31 |
  | 2026-01-31 | 1 month | 2026-02-28 |
  | 2026-01-28 | 1 month | 2026-02-27 |
  | 2026-11-30 | 3 months | 2027-02-28 |
  | 2028-02-29 | 12 months | 2029-02-28 |

### Renewals

- **Early renewal** starts the day after the latest existing expiry, preserving the renewal date with no gap and no overlap. A membership ending 19 December renews from 20 December.
- **Renewal after expiry** starts today. Missed days are never back-filled.
- A member can never have two overlapping non-cancelled memberships. The API returns `409 MEMBERSHIP_OVERLAP`.
- A renewal quote is available before committing, including the current outstanding balance.

### Members and limits

- Members are never hard-deleted. Archiving keeps all history and frees a slot in the plan limit.
- The Starter plan allows 100 non-archived members; Pro allows 200. The limit is checked on create, restore and CSV import, and returns `409 MEMBER_LIMIT_REACHED`.
- Phone numbers are normalised to digits. The last ten digits are the uniqueness key, so `+91 98765 43210`, `098765 43210` and `9876543210` are the same member.
- Member status is derived, never stored: `ACTIVE`, `EXPIRING_SOON` (0–7 days), `EXPIRED`, `UPCOMING` (future renewal), `NO_PLAN`, `ARCHIVED`.

### Payments and balances

- A payment belongs to a membership and is **immutable** through the API. Payments cannot be updated or deleted.
- `outstanding_balance = total_fee − sum(payments)` per membership.
- Partial payments are supported. Overpayment is rejected with `400 PAYMENT_EXCEEDS_OUTSTANDING`; once fully paid, further payments return `409 MEMBERSHIP_FULLY_PAID`.
- A membership can only be cancelled while it has no recorded payments (`409 MEMBERSHIP_HAS_PAYMENTS`). This keeps the ledger consistent.

### Subscription and suspension

- Each gym has a subscription status: `TRIAL`, `ACTIVE`, `PAST_DUE`, `SUSPENDED`, `CANCELLED`.
- A suspended or cancelled gym can still log in, read data, and export CSV, but mutations return `402 SUBSCRIPTION_SUSPENDED`.
- `PAST_DUE` is allowed until `graceEndsAt`; after that, writes are blocked. Suspension never deletes data.

### WhatsApp reminders and wallet

> **Not launch-ready.** The current implementation is demo plumbing and is disabled in production by `WHATSAPP_PAID_MESSAGING_ENABLED=false`.

Target model (design locked, implementation pending):

- Each gym connects its **own WhatsApp Business number/WABA**.
- The backend sends via that gym's credentials; n8n only schedules and triggers.
- A wallet amount is **reserved** when a message is queued, **captured** only when Meta reports it delivered and billable, and **released** on failure.
- Ambiguous sends become `UNKNOWN` and are never auto-retried, preventing duplicates.
- n8n discovers gyms through a paginated batch endpoint, not a manual gym-id list.

See [docs/MESSAGING_ARCHITECTURE.md](docs/MESSAGING_ARCHITECTURE.md) for the full state machine, schema V2 and acceptance criteria.

### CSV import

- Required columns: `name`, `phone`.
- Optional: `email`, `gender`, `date_of_birth`, `join_date`, `address`, `notes`, `whatsapp_opt_in`, `plan`, `plan_start`, `total_fee`.
- Dates accept `YYYY-MM-DD` or `DD/MM/YYYY`.
- Valid rows are committed independently. Invalid rows, duplicates (in the file or the database), and rows beyond the plan limit are reported without rolling back the good rows.
- Maximum 2,000 rows per import; maximum file size 5 MB.

---

## API overview

Full request/response contracts with examples are in **[docs/API.md](docs/API.md)**. A Postman collection is in **[docs/GymFlow.postman_collection.json](docs/GymFlow.postman_collection.json)**.

| Group | Base path |
|---|---|
| Authentication | `/api/auth` |
| Gym profile & limits | `/api/gym` |
| Membership plans | `/api/plans` |
| Members, profile, archive | `/api/members` |
| Memberships & renewals | `/api/members/{id}/memberships`, `/api/memberships` |
| Payments | `/api/members/{id}/payments`, `/api/payments` |
| Dashboard | `/api/dashboard/summary` |
| CSV | `/api/members/import`, `/api/members/export` |
| Wallet | `/api/wallet` |
| Notification history | `/api/notifications` |
| n8n / back-office | `/api/internal/**` (API key) |
| Meta webhook | `/api/webhooks/whatsapp` |
| Health | `/api/health`, `/actuator/health` |

All errors use one envelope:

```json
{
  "timestamp": "2026-11-27T17:20:00Z",
  "status": 409,
  "code": "MEMBER_LIMIT_REACHED",
  "message": "Your STARTER plan allows 100 active members...",
  "path": "/api/members",
  "requestId": "5b0e...",
  "details": []
}
```

---

## Project structure

```
src/main/java/com/gymflow/backend/
  config/          typed properties, clock/timezone, request-id filter
  common/          API exceptions, error envelope, page envelope, money/phone helpers
  domain/          JPA entities and enums
  repository/      Spring Data repositories and balance projections
  security/        JWT filter, internal API-key filter, webhook HMAC filter, security config
  service/         auth, gym, plan, member, membership, payment, dashboard, CSV, wallet, notifications
  web/             REST controllers
  web/dto/         request/response records
  seed/            demo data seeder
src/main/resources/
  application.yml
  application-local.yml
  db/migration/V1__init_schema.sql
src/test/
  ...              unit + HTTP integration tests
docs/              API reference, data model, Postman collection
deploy/            Nginx and backup examples
```

---

## Testing

```bash
./mvnw test
```

Tests use H2 in PostgreSQL compatibility mode, so no Docker is required.

Coverage highlights:

- Calendar-month arithmetic including leap years and month-end clamping.
- Early renewal extension, post-expiry renewal, overlap rejection.
- Partial/full payments, overpayment rejection, immutable ledger.
- Tenant isolation across members, dashboards, renewals and payments.
- JWT login, refresh rotation, logout, password change invalidation.
- Member limit enforcement and archive/restore.
- CSV mixed-row import, duplicates, invalid plans, limit handling, export.
- Dashboard counts, today's collections and outstanding balances.
- Wallet charging, idempotency, insufficient balance, top-up.
- Webhook HMAC rejection/acceptance, delivery status, challenge handshake.
- Validation errors, suspended-gym read/write behaviour, health endpoint.

---

## Docker deployment

```bash
cp .env.example .env
# edit secrets
docker compose up -d --build
docker compose logs -f api
```

Services:

- `postgres` — PostgreSQL 17 with persistent `pgdata` volume.
- `api` — multi-stage build, non-root user, health check on `/actuator/health`.
- `n8n` (optional profile) — `docker compose --profile automation up -d`.

For production:

1. Put Nginx/TLS in front using [deploy/nginx.conf](deploy/nginx.conf).
2. Set `CORS_ORIGINS` to the real frontend origin.
3. Schedule [deploy/backup.sh](deploy/backup.sh) daily and test a restore.
4. Set strong `JWT_SECRET` and `INTERNAL_API_KEY`; never commit `.env`.
5. Keep `SEED_ENABLED=false`.

---

## Security model

- **Tenant isolation:** JWT claims contain `sub` (user) and `gid` (gym). Services scope every query by the principal's gym. Client-supplied `gymId` fields are ignored. Cross-tenant IDs return `404` rather than leaking existence.
- **Passwords:** BCrypt (strength 10). Login failures return one generic `INVALID_CREDENTIALS` response.
- **Refresh tokens:** 256-bit random values, only SHA-256 hashes stored, rotated on use, revoked on logout and password change.
- **Internal API:** `/api/internal/**` uses a separate security chain with constant-time API-key comparison.
- **Webhook:** `/api/webhooks/whatsapp` verifies Meta's HMAC over the raw body before parsing; invalid signatures get `401`.
- **Validation:** Bean Validation on all request DTOs; malformed JSON and type errors return structured `400`s.
- **Errors:** No stack traces or SQL details are exposed; correlation id is returned in `X-Request-Id`.
- **CORS:** explicit origin allow-list, credentials enabled, only required headers.

Not included in the MVP: login rate limiting, 2FA, password-reset email, platform-admin UI, audit trail beyond notification logs. These are good production hardening follow-ups.

---

## n8n integration

Recommended flow (one workflow per reminder type):

1. Cron triggers the workflow.
2. `GET /api/internal/reminders/eligible?gymId=...&type=EXPIRY_7D` with `X-Internal-Api-Key`.
3. For each item, send the approved Meta template using `templateParameters`:
   `[gymName, memberName, planName, expiryDate, outstandingBalance]`.
4. Immediately call `POST /api/internal/notifications` with the returned `idempotencyKey` and Meta's `providerMessageId`.
5. If the call returns `402 WALLET_INSUFFICIENT_BALANCE`, stop the workflow and alert the owner.
6. Meta calls `POST /api/webhooks/whatsapp`; the backend updates the log.
7. Owners see delivery state in `GET /api/notifications` and on the dashboard.

Payment reminders use `type=PAYMENT_REMINDER`; their idempotency key is per membership per day.

---

## Deliberate MVP scope

Not built yet (planned Pro/roadmap items):

- QR attendance/check-in and attendance history.
- Trainer and staff accounts (the `STAFF` role exists for future use).
- Online payment gateway integration.
- Automated GymFlow subscription billing (status/grace fields exist; status changes are made through the internal API).
- Multi-branch gyms.
- Member-facing app.
- Advanced reports/analytics.

Attendance endpoints are intentionally absent rather than stubbed, so the frontend can depend on a stable MVP contract.

---

## Documentation

- [Current design, delivery status and handover](HANDOVER.md)
- [Messaging, wallet and per-gym sender design](docs/MESSAGING_ARCHITECTURE.md)
- [API reference](docs/API.md)
- [Data model and ER diagram](docs/DATA_MODEL.md)
- [Postman collection](docs/GymFlow.postman_collection.json)
- [Nginx example](deploy/nginx.conf)
- [Backup script](deploy/backup.sh)

