# GymFlow Backend Audit Report

**Audit date:** 28 November 2026  
**Auditor role:** Senior Backend / PostgreSQL / WhatsApp Cloud API review  
**Scope:** Existing GymFlow backend and database only. No application code was changed during this audit.  
**Repository:** `C:\Users\avika\Downloads\backend\backend`  
**Database inspected:** PostgreSQL 18 scratch instance with `V1__init_schema.sql` applied  
**Test baseline:** 68 tests passing (`./mvnw test`)  
**Audit result:** The gym-operations REST backend is solid. The WhatsApp-first owner channel, AI command layer, per-gym sender model, owner reports and usage tracking are missing or only partially represented.

---

## 1. Executive summary

GymFlow currently has a working **multi-tenant gym management REST API**: authentication, members, membership plans, calendar-month memberships, renewals, payments, dashboard, CSV and back-office/internal endpoints.

What it does **not** yet have is the product described in the PRD:

- No central GymFlow WhatsApp number receiving owner commands.
- No owner identity mapping from WhatsApp phone number to user/gym.
- No inbound message storage or command processing.
- No AI natural-language parsing.
- No pending command / confirmation / cancellation flow.
- No central sender configuration.
- No gym-specific WABA/phone-number credentials or Meta sender.
- No backend message dispatch; the current reminder flow only records messages after an external sender (n8n) sends them, and is gated off.
- No daily owner reports.
- No per-gym usage/cost ledger for both channels.
- No audit-event table.
- No Render deployment blueprint.

The existing membership/payment services are reusable and should be called by the new command layer. They must not be duplicated.

**Critical constraint found:** the existing business services derive tenant context from `SecurityUtils.requireGymId()` / `requireUserId()` inside the JWT `SecurityContext`. A WhatsApp command runs without a JWT, so the command executor must establish a trusted, server-side tenant context before calling those services. It must never take a gym id from AI output.

**Wallet:** existing wallet tables and code are legacy/demo plumbing. The PRD explicitly says **do not implement wallet deductions**. New messaging flows must track usage only, not charge a wallet.

---

## 2. Method and evidence

Inspected:

- All **95 main Java source files** and **14 test source files**.
- All **13 REST controllers**.
- **21 domain/entity/enum files**.
- **10 repository interfaces**.
- Spring Boot, Security, JPA, Flyway and H2/PostgreSQL configuration.
- `V1__init_schema.sql` and the actual PostgreSQL schema created by it.
- Existing tests and their coverage.
- Docker/Compose/Nginx/backup assets and documentation.
- Existing WhatsApp webhook, notification and n8n-facing code.
- Search for AI, WABA, sender, owner-phone, inbound-message and daily-report implementations.

Commands/evidence used:

- `./mvnw test` → 68 tests, 0 failures, 0 errors.
- `./mvnw clean package` → build success.
- Scratch PostgreSQL 18: applied `V1__init_schema.sql`; inspected `\d users`, `\d notification_logs`, table/column metadata.
- Repository-wide grep for AI providers, `phoneNumberId`, `waba`, `accessToken`, `inbound`, `daily report`, owner phone and sender configuration.

---

## 3. Current architecture (as implemented)

```
React owner web app
        |
        | JWT Bearer
        v
Spring Security (JWT filter, internal API-key filter, webhook HMAC filter)
        |
        v
13 REST controllers
        |
        v
Services (tenant-scoped through SecurityContext)
        |
        v
Spring Data JPA / Hibernate
        |
        v
PostgreSQL (shared schema, gym_id discriminator)

Meta status webhook
        |
        v
WebhookSignatureFilter -> WhatsAppWebhookController -> WhatsAppWebhookService
        -> NotificationService.updateFromWebhook -> notification_logs

n8n (external)
        |
        +--> GET /api/internal/reminders/eligible?gymId=...
        +--> POST /api/internal/notifications (gated; records + legacy wallet debit)
        +--> POST /api/internal/gyms/{id}/wallet/top-ups
```

There is **no inbound message path**, **no central sender**, **no gym sender**, **no AI service** and **no outbound Meta API client**.

---

## 4. Code inventory

| Layer | Count / examples |
|---|---|
| Main Java files | 95 |
| Test Java files | 14 |
| Controllers | `AuthController`, `GymController`, `PlanController`, `MemberController`, `MembershipController`, `PaymentController`, `DashboardController`, `CsvController`, `WalletController`, `NotificationController`, `InternalController`, `WhatsAppWebhookController`, `HealthController` |
| Domain entities | `Gym`, `AppUser`, `Member`, `MembershipPlan`, `Membership`, `Payment`, `RefreshToken`, `MessageWallet`, `WalletTransaction`, `NotificationLog` |
| Repositories | 10 Spring Data interfaces |
| Security | `SecurityConfig`, `JwtAuthenticationFilter`, `InternalApiKeyFilter`, `WebhookSignatureFilter`, `JwtService`, `SecurityUtils` |
| Business services | `AuthService`, `GymService`, `PlanService`, `MemberService`, `MembershipService`, `PaymentService`, `DashboardService`, `MembershipInsightsService`, `MembershipMapper`, `CsvService`, `CsvRowImporter`, `NotificationService`, `WalletService`, `WhatsAppWebhookService` |
| Migrations | `V1__init_schema.sql` only |
| Tests | 68 tests across 14 files, H2 PostgreSQL mode, MockMvc + Mockito |

### 4.1 HTTP operations

49 owner/internal/webhook operations:

- Auth: 5 (`login`, `refresh`, `logout`, `me`, `change-password`).
- Gym: 3.
- Plans: 6.
- Members: 7.
- Memberships: 6.
- Payments: 4.
- Dashboard: 1.
- CSV: 3.
- Wallet: 2.
- Notifications: 1.
- Internal: 8.
- Webhook: 2.
- Health: 1.

None of them accepts an inbound owner WhatsApp command or configures a WhatsApp sender.

---

## 5. Database audit (actual PostgreSQL schema)

Applied `V1__init_schema.sql` to a scratch PostgreSQL 18 database. Ten application tables exist:

| Table | Purpose | Notable constraints |
|---|---|---|
| `gyms` | Tenant root, tier/subscription, display WhatsApp fields | tier/status/member-limit checks |
| `users` | Owner/staff login accounts | `ux_users_email` global unique; **one `gym_id` per user**; no phone |
| `members` | Member records and consent | unique partial index on `(gym_id, right(phone,10)) WHERE archived=false` |
| `membership_plans` | Reusable plans | unique active name per gym |
| `memberships` | Membership periods | date/fee checks; indexes by gym/member/end |
| `payments` | Immutable payment ledger | amount > 0; method check |
| `refresh_tokens` | Hashed refresh sessions | unique token hash |
| `message_wallets` | Legacy prepaid wallet | non-negative balance |
| `wallet_transactions` | Legacy wallet ledger | type/amount/balance checks |
| `notification_logs` | Outbound reminder audit | unique `(gym_id, idempotency_key)`; unique provider message id; status set `PENDING, SENT, DELIVERED, READ, FAILED` |

### 5.1 Database gaps

| Requirement | Existing | Gap |
|---|---|---|
| Central GymFlow sender | nothing | No WABA id, phone-number id, encrypted token, verification/status |
| Gym-specific sender | `gyms.whatsapp_number`, `gyms.whatsapp_connected` (display flags only) | No WABA id, phone-number id, token, status, uniqueness |
| Owner WhatsApp identity | `users.gym_id`, `users.email`; no phone | No `users.phone`, no verified WhatsApp identity mapping, no multi-gym mapping |
| Inbound owner messages | none | No table for provider message id, sender, text/payload, processing state, idempotency |
| AI pending commands | none | No command/confirmation/expiry table |
| Message transport/usage | `notification_logs` only for reminders; has `cost`, delivery timestamps | No direction, sender type/id, recipient, inbound/outbound, usage/pricing/reconciliation fields |
| Audit events | none | No administrative/command audit table |
| Per-gym subscription periods | `trial_ends_at`, `grace_ends_at` only | No subscription start/renewal/last-paid fields for manual billing |
| Render deployment | Docker/VPS assets only | No `render.yaml` / Render-specific env documentation |

No existing data would need to be deleted to add these; all can be additive `V2` changes.

---

## 6. Feature audit matrix

Status definitions: **COMPLETE** = implemented and verified; **PARTIAL** = some implementation, important behavior missing; **MISSING** = no implementation; **NEEDS VERIFICATION** = code exists but external behavior cannot be proven.

| Requirement | Existing implementation | Status | Gap | Proposed action |
|---|---|---|---|---|
| Multi-tenancy | `gym_id` on tenant tables; JWT `gid`; `SecurityConfig`; `SecurityUtils`; tenant tests | **COMPLETE for REST** / **MISSING for WhatsApp** | WhatsApp owner context does not exist | Reuse tenant services; add verified owner→gym context |
| Owner identity mapping | `users` has email/gym/role, no phone; `gyms.phone` only | **MISSING** | No verified phone→user→gym mapping, no multi-gym support | Add `owner_whatsapp_identities` |
| Central WhatsApp webhook | `WebhookSignatureFilter`, `WhatsAppWebhookController`, `WhatsAppWebhookService` | **PARTIAL** | Handles delivery statuses only; no inbound messages, sender routing or processing | Extend webhook for inbound central messages and idempotent storage |
| AI command processing | No AI dependency/class/config | **MISSING** | No intent parsing, schema validation, pending commands or AI provider | Add provider-agnostic parser + validated command schema |
| Member creation from WhatsApp | Existing REST `MemberService.create`; `MembershipService.activate` | **COMPLETE via REST** / **MISSING via WhatsApp** | No inbound command executor | Reuse services under trusted synthetic tenant context |
| Payment recording | `PaymentService.record`, immutable ledger, immutability tests | **COMPLETE via REST** / **MISSING via WhatsApp** | No command/confirmation path | Reuse service after confirmation |
| Gym WhatsApp connection | `gyms.whatsapp_number`, `whatsapp_connected` | **MISSING** | Those are display flags, not credentials | Add `whatsapp_senders` and encrypted credentials |
| Member reminders | `NotificationService.eligible/record`; status webhook; gate | **PARTIAL / NEEDS VERIFICATION** | Gated off; no Meta sender; no per-gym credentials; charges legacy wallet | Reuse eligibility; add sender selection and usage-only tracking |
| Owner daily reports | `DashboardService.summary` only | **MISSING** | No report calculation/send/schedule | Reuse dashboard/report data; add internal trigger + central send |
| n8n integration | `InternalController` 8 endpoints, shared key | **PARTIAL** | Per-gym eligibility only; no batch discovery, report trigger or recovery | Add batch/report/recovery endpoints |
| Notification idempotency | Unique `(gym_id, idempotency_key)`; provider id unique | **PARTIAL** | Protects rows, not external send; no inbound dedupe; status can regress | Add inbound unique id, atomic claims and monotonic status |
| WhatsApp usage tracking | `notification_logs.cost`, delivery timestamps | **PARTIAL** | No direction, sender type/id, recipient, provider usage/category/reconciliation; no inbound | Add transport/usage ledger; no wallet deduction |
| Security and audit logs | JWT, refresh hashing, BCrypt, internal key, webhook HMAC, CORS | **PARTIAL** | No owner identity validation, audit table, rate limiting/login throttling, token cleanup | Add audit + hardening |
| Render deployment | Dockerfile, Compose, Nginx, backup | **MISSING for Render** | No `render.yaml` / Render env guide | Add Render blueprint and documentation |
| New-feature tests | 68 tests for existing REST/business flows | **PARTIAL** | No owner WhatsApp, AI, inbound webhook, sender routing, reports, usage tests | Add targeted tests |

---

## 7. Traced execution paths

### 7.1 Owner REST member creation (working)

```
POST /api/members
 -> JwtAuthenticationFilter -> SecurityContext AuthPrincipal
 -> MemberController.create
 -> MemberService.create
 -> GymService.requireCurrentWritableGym (SecurityUtils.requireGymId)
 -> MemberRepository.save
 -> members table
```

Evidence: `MemberController.java`, `MemberService.java` lines 98–127, `GymService.java`, `SecurityUtils.java`. Tested by `MemberLimitIT`, `TenantIsolationIT`, `MemberService` paths.

### 7.2 Payment recording (working)

```
POST /api/members/{id}/payments
 -> PaymentController.record
 -> PaymentService.record
 -> MembershipService.requireMembership
 -> balance validation (total fee - sum payments)
 -> PaymentRepository.save
 -> payments table
```

Evidence: `PaymentService.java` lines 59–103; `PaymentEngineIT`. The ledger is immutable through the API.

### 7.3 Meta webhook (partial)

```
POST /api/webhooks/whatsapp
 -> WebhookSignatureFilter (HMAC)
 -> WhatsAppWebhookController.receive
 -> WhatsAppWebhookService.handlePayload
 -> iterates entry[].changes[].value.statuses[]
 -> NotificationService.updateFromWebhook(providerId, status)
 -> notification_logs
```

Evidence: `WhatsAppWebhookService.java` lines 54–80; `NotificationService.updateFromWebhook` lines 220–262.

Gaps:

- No `messages[]` handling.
- No `metadata.phone_number_id` routing.
- No inbound message persistence.
- `updateFromWebhook` does not enforce monotonic status; a duplicate/out-of-order `delivered` after `read` can downgrade the record.
- Unknown statuses are ignored (good) but no event-level dedupe table.

### 7.4 Reminder record (gated, non-functional for delivery)

```
GET /api/internal/reminders/eligible?gymId=...
 -> NotificationService.eligible
 -> membership + member + consent checks
 -> returns list

POST /api/internal/notifications
 -> NotificationService.record
 -> paidMessagingEnabled check (503 by default)
 -> optional legacy wallet charge
 -> notification_logs
```

Evidence: `InternalController.java` lines 77–89; `NotificationService.java` lines 150–218. No Meta API call exists. n8n would have to send externally, but there is no per-gym token or sender configuration. Status: **PARTIAL / NEEDS VERIFICATION**.

### 7.5 Central owner channel (missing)

There is no path:

```
Central Meta number -> inbound webhook -> owner identity -> gym/tenant context
 -> AI parser -> pending command -> confirmation -> existing service
 -> central reply
```

No controller, service, table or test exists.

---

## 8. Detailed gap analysis

### G1. No owner WhatsApp identity mapping

`users` has `gym_id`, `email`, `role`, `active`; it has no phone number. `gyms.phone` is a business contact field, not a verified owner identity. Owner identification from WhatsApp `from` is impossible today.

Required: verified mapping of phone number → user → gym, with role, active/verified flags, and multi-gym selection semantics.

### G2. Central and gym sender configurations do not exist

`gyms.whatsapp_number` and `whatsapp_connected` are display fields. No WABA id, phone-number id, encrypted token, token expiry, verification status or sender type exists. The webhook is a single status receiver with a global app secret.

Required: a sender model with `CENTRAL` and `GYM` types, unique provider phone-number ids, encrypted credentials, status, and strict separation.

### G3. No Meta outbound client

No code calls `graph.facebook.com`. Reminder delivery currently depends on an external sender and `POST /api/internal/notifications` only records the send. There is no direct send, template payload builder, timeout handling, provider message id capture or error mapping.

### G4. No inbound webhook message handling

The webhook filter verifies signatures and the service handles statuses only. It ignores `value.messages[]`, sender `from`, message text, message types, metadata phone-number id and contact profile.

Required: idempotent inbound storage before AI processing, sender routing, unsupported-message handling and asynchronous processing.

### G5. No AI command layer

No AI dependency, client, configuration, prompt/schema, parser, validator or command model exists.

Required: provider-agnostic AI interface with strict structured output, server-side validation, a deterministic fallback for tests/development, and no AI-generated SQL or direct database access.

### G6. No pending command/confirmation flow

No table or service exists for pending commands, confirmation expiry, cancellation or execution results. There is no safe way to handle “Should I save this member?”.

### G7. Business services depend on JWT SecurityContext

`MemberService`, `MembershipService`, `PaymentService`, `PlanService` and `DashboardService` call `SecurityUtils.requireGymId()` / `requireUserId()`. An owner WhatsApp command has no JWT.

Required: a server-side execution context that sets an `AuthPrincipal` from a **verified owner mapping**, not from AI output, around the existing service calls. This preserves the existing tenant enforcement and avoids duplicating business logic.

### G8. No daily reports

`DashboardService.summary()` returns JSON for the web dashboard. There is no report formatter, recipient selection, central WhatsApp send, per-gym/day idempotency, or scheduled trigger for owners.

### G9. n8n integration is per-gym and has no recovery

`InternalController` requires `gymId` for eligibility. There is no batch discovery endpoint, no daily-report trigger, no job-run table, no catch-up/recovery endpoint, and no monitoring endpoint. n8n would need a manually maintained gym list.

### G10. Idempotency and status handling are incomplete

- `notification_logs` protects reminder rows by `(gym_id, idempotency_key)`.
- Provider message id is unique.
- But external sends are not claimed/leased, and inbound webhook dedupe does not exist.
- `updateFromWebhook` can regress `READ` → `DELIVERED` → `SENT` on duplicate/out-of-order events.
- No inbound `wamid` uniqueness.

### G11. Usage/cost tracking is incomplete

`notification_logs.cost` is a single nullable amount. There is no direction, sender type, sender id, recipient, provider message category, billable flag, provider cost, cost source or reconciliation state. Inbound messages are not tracked at all.

The PRD says do **not** implement wallet deductions; usage tracking must be independent of any future billing model.

### G12. No audit trail

Notification logs are not an administrative audit trail. There is no record of owner mapping changes, sender configuration, command execution, subscription changes or wallet/admin operations.

### G13. Security hardening gaps

- No login rate limiting/throttling.
- No per-gym or per-IP rate limits.
- No audit table.
- No automatic cleanup of expired refresh tokens.
- No owner identity verification/revocation workflow.
- Internal API uses one shared key; acceptable for n8n only, not a human admin console.
- No Render-specific secrets/environment documentation.

### G14. Deployment target mismatch

The repository documents Docker/Compose/Nginx/VPS, but the PRD specifies **Render**. There is no `render.yaml`, Render start command, Render PostgreSQL binding guidance or health-check configuration.

---

## 9. Proposed database changes (for `V2`, additive only)

Existing tables remain. No destructive changes, no column renames, no data reset.

### 9.1 `whatsapp_senders`

One table for both sender types, with strict scope rules.

| Column | Notes |
|---|---|
| `id` uuid PK | |
| `sender_type` varchar(20) | `CENTRAL` / `GYM` |
| `gym_id` uuid nullable FK | Must be null for CENTRAL, non-null for GYM |
| `waba_id` varchar(64) | Meta WABA |
| `phone_number_id` varchar(64) unique | Webhook routing key |
| `display_phone_number` varchar(20) | |
| `verified_name` varchar(120) | |
| `access_token_encrypted` text | AES-GCM ciphertext |
| `token_expires_at` timestamptz | |
| `status` varchar(20) | `CONNECTED`, `PENDING`, `DISCONNECTED`, `ERROR` |
| `last_error` varchar(500) | |
| `last_verified_at` timestamptz | |
| `version`, `created_at`, `updated_at` | |

Constraints:

- `check ((sender_type='CENTRAL' and gym_id is null) or (sender_type='GYM' and gym_id is not null))`.
- Unique `phone_number_id`.
- Partial unique index on `sender_type='CENTRAL'` so only one central sender exists.

Why not reuse `gyms.whatsapp_number`? It has no credentials, provider id, token, status or central-sender capability.

### 9.2 `owner_whatsapp_identities`

| Column | Notes |
|---|---|
| `id` uuid PK | |
| `user_id` uuid FK users | Existing account |
| `gym_id` uuid FK gyms | Tenant |
| `phone_number` varchar(20) | Normalized digits |
| `role` varchar(20) | OWNER/STAFF |
| `verified` boolean | Must be true to process commands |
| `active` boolean | Revocation without deleting audit |
| `verified_at`, `created_at`, `updated_at` | |

Constraints/indexes:

- unique `(phone_number, gym_id)`.
- index `(phone_number)` for lookup.
- index `(gym_id, active, verified)`.
- A phone may map to multiple gyms; the command layer asks for an explicit gym selection.

Why not add `phone` to `users`? A single owner phone may manage multiple gyms, and identities need verification/revocation/audit independent of login credentials. A mapping table is safer.

### 9.3 `whatsapp_inbound_messages`

| Column | Notes |
|---|---|
| `id` uuid PK | |
| `provider_message_id` varchar(100) unique | Idempotency key from Meta |
| `sender_phone_number` varchar(20) | `from` |
| `recipient_phone_number_id` varchar(64) | Central sender phone-number id |
| `message_type` varchar(30) | text, image, audio, etc. |
| `text_body` text | Inbound text |
| `raw_payload` text | Redacted/raw JSON for audit |
| `received_at` timestamptz | Meta timestamp |
| `processing_status` varchar(20) | `RECEIVED`, `PROCESSING`, `PROCESSED`, `IGNORED`, `FAILED` |
| `owner_identity_id` uuid nullable FK | Resolved identity |
| `gym_id` uuid nullable FK | Resolved tenant |
| `ai_command_id` uuid nullable FK | Command created from message |
| `error_message` varchar(500) | |
| `created_at`, `updated_at` | |

Indexes: `(sender_phone_number, created_at desc)`, `(processing_status, created_at)`.

### 9.4 `ai_commands`

| Column | Notes |
|---|---|
| `id` uuid PK | |
| `gym_id` uuid FK | Verified tenant |
| `owner_user_id` uuid FK users | Verified user |
| `inbound_message_id` uuid FK unique | One command per inbound message |
| `intent` varchar(40) | CREATE_MEMBER, RECORD_PAYMENT, RENEW_MEMBERSHIP, GET_DAILY_COLLECTION, GET_OUTSTANDING_PAYMENTS, etc. |
| `extracted_data` text | Validated JSON |
| `summary_text` text | Confirmation summary sent to owner |
| `status` varchar(30) | `AWAITING_CONFIRMATION`, `CONFIRMED`, `EXECUTING`, `COMPLETED`, `FAILED`, `CANCELLED`, `EXPIRED` |
| `confirmation_expires_at` timestamptz | |
| `confirmation_provider_message_id` varchar(100) | |
| `execution_result` text | |
| `error_message` varchar(500) | |
| `created_at`, `updated_at` | |

Indexes: `(gym_id, status, confirmation_expires_at)`, `(owner_user_id, created_at desc)`.

### 9.5 `whatsapp_messages` (transport and usage ledger)

This is distinct from `notification_logs`:

- `notification_logs` = reminder/business idempotency/audit.
- `whatsapp_messages` = every inbound/outbound transport attempt and usage state for both central and gym senders.

| Column | Notes |
|---|---|
| `id` uuid PK | |
| `gym_id` uuid nullable FK | Null for central messages not tied to a gym |
| `direction` varchar(10) | `INBOUND` / `OUTBOUND` |
| `sender_type` varchar(20) | `CENTRAL` / `GYM` |
| `sender_phone_number_id` varchar(64) | |
| `recipient_phone_number` varchar(20) | |
| `provider_message_id` varchar(100) unique nullable | |
| `notification_log_id` uuid nullable FK | Link for reminder messages |
| `ai_command_id` uuid nullable FK | Link for command replies |
| `message_kind` varchar(30) | TEMPLATE, TEXT, REPORT, COMMAND_REPLY, etc. |
| `template_name` varchar(100) | |
| `status` varchar(20) | PENDING, SENT, DELIVERED, READ, FAILED |
| `error_message` varchar(500) | |
| `provider_billable` boolean | From Meta when available |
| `pricing_category` varchar(30) | From Meta when available |
| `provider_cost` numeric(12,2) | Estimated/actual, not a wallet charge |
| `cost_source` varchar(20) | ESTIMATED, INVOICE, MANUAL |
| `sent_at`, `delivered_at`, `read_at`, `failed_at` | |
| `reconciliation_status` varchar(20) | PENDING, RECONCILED, NOT_BILLABLE, UNKNOWN |
| `created_at`, `updated_at` | |

Why not use `notification_logs` alone? It is reminder/member-specific, requires a non-null gym and has no owner/channel/direction/usage fields. Adding all of those would blur two different concepts.

### 9.6 `audit_events`

Generic admin/command audit:

| Column | Notes |
|---|---|
| `id` uuid PK | |
| `gym_id` uuid nullable FK | |
| `actor_type` varchar(20) | OWNER, ADMIN, SYSTEM, N8N |
| `actor_id` varchar(100) | |
| `action` varchar(80) | |
| `entity_type` varchar(50) | |
| `entity_id` varchar(100) | |
| `details` text | JSON |
| `request_id` varchar(80) | |
| `created_at` timestamptz | |

### 9.7 Optional additive fields

- `notification_logs.whatsapp_message_id` nullable FK — link reminder business record to transport record.
- `gyms.subscription_started_at`, `subscription_renews_at`, `last_subscription_paid_at`, `billing_notes` — manual GymFlow billing (separate from member payments).

### 9.8 Explicit non-changes

- Do not delete `message_wallets` or `wallet_transactions`; they are legacy/demo and must not be used by new messaging flows.
- Do not alter existing tenant columns destructively.
- Do not add wallet charges or balance deductions for messaging.
- Do not edit `V1`; create `V2`.

---

## 10. Existing functionality to reuse

| Need | Reuse | Do not duplicate |
|---|---|---|
| Create member | `MemberService.create` | Member validation/phone/limit logic |
| Assign/renew membership | `MembershipService.activate/renew`, `MembershipDateCalculator` | Calendar-month math and overlap rules |
| Record payment | `PaymentService.record` | Ledger/overpayment/outstanding logic |
| Dashboard/report figures | `DashboardService`, `MembershipInsightsService` | Counts, collections, outstanding calculations |
| Tenant enforcement | `SecurityUtils` + `AuthPrincipal` | A second tenant filter |
| Webhook signature | `WebhookSignatureFilter` | A second HMAC implementation |
| Reminder eligibility | `NotificationService.eligible` | Expiry/payment reminder eligibility rules |
| Internal auth | `InternalApiKeyFilter` | A second internal key scheme |
| Auth/refresh | `AuthService`, `JwtService`, `RefreshTokenRepository` | Login/token logic |
| CSV | `CsvService` | Import/export parsing |

---

## 11. Test audit

**Current result:** 68 tests passing; clean package successful.

| Area | Existing coverage | Gap |
|---|---|---|
| Auth/JWT/refresh | `AuthFlowIT`, `AuthServiceTest` | No WhatsApp identity |
| Tenant isolation | `TenantIsolationIT` | No central-owner tenant context |
| Members/limits | `MemberLimitIT`, REST tests | No command-created members |
| Membership math | `MembershipDateCalculatorTest`, `MembershipEngineIT` | No WhatsApp renewal |
| Payments | `PaymentEngineIT` | No WhatsApp payment confirmation |
| CSV | `CsvImportIT` | None |
| Dashboard | `DashboardIT` | No daily report sending |
| Notification/wallet | `NotificationWalletIT`, `NotificationServiceTest` | No sender routing, inbound dedupe, usage ledger |
| Webhook | `NotificationWalletIT` signed status test | No inbound message, no duplicate/out-of-order matrix |
| Security | `ApiValidationIT`, 401 tests | No rate limit/audit/owner identity tests |

New tests required are listed in the implementation plan.

---

## 12. Risks and external dependencies

| Risk/dependency | Impact | Mitigation |
|---|---|---|
| Meta app/WABA/Embedded Signup approval not verified | Cannot connect real gym numbers or send templates | Mark NEEDS VERIFICATION; build against configurable sender records and a fake sender in tests |
| Central GymFlow WhatsApp number credentials unavailable | Cannot test live owner channel | Use webhook payload fixtures + fake sender; document env |
| AI provider/key/model not supplied | Cannot test live extraction | Provider-agnostic interface + deterministic fallback parser; live AI marked NEEDS VERIFICATION |
| Meta billing/payer arrangement unverified | Cannot treat cost as final | Store usage only; no wallet deductions; reconciliation status separate |
| Render account not inspected | Deployment config may differ | Add `render.yaml` and document env |
| Existing services require SecurityContext | Command execution could bypass tenant security | Trusted synthetic context built from verified mapping only |
| Status webhook can regress | Incorrect delivery state | Add monotonic transition rules |
| No live PostgreSQL credentials for the user environment | Migration must be validated separately | Run V2 against scratch PG and H2 tests; Flyway validate |

---

## 13. Recommended implementation order

### P0 — WhatsApp foundation

1. Add `V2` migration and entities for senders, owner identities, inbound messages, commands, transport/usage, audit.
2. Add AES-GCM credential encryption and sender configuration internal endpoints.
3. Add verified owner identity mapping internal endpoints.
4. Add `WhatsAppSender` for Meta Cloud API with central/gym selection; no wallet.
5. Extend webhook for inbound messages, idempotent storage, async processing and monotonic status.
6. Add trusted tenant execution context for command execution.

### P1 — Owner WhatsApp commands

7. Add AI parser interface + OpenAI-compatible provider + deterministic fallback.
8. Add pending command/confirmation/cancellation/expiry.
9. Implement CREATE_MEMBER, RECORD_PAYMENT, RENEW_MEMBERSHIP, GET_DAILY_COLLECTION, GET_OUTSTANDING_PAYMENTS by reusing existing services.
10. Add central replies and command audit.

### P2 — Reports and reminders

11. Add per-gym daily report calculation and central send.
12. Add batch reminder eligibility and gym-specific sender selection.
13. Add n8n report/catch-up endpoints and usage tracking.

### P3 — Hardening and deployment

14. Rate limiting/login throttling, audit endpoints, token cleanup.
15. Render blueprint and env documentation.
16. Full regression + new integration tests.
17. Update API, data model, handover and messaging docs.

---

## 14. Audit conclusion

The existing backend should be extended, not rebuilt. Its tenancy, membership, payment and dashboard services are reusable and tested. The missing product surface is a separate WhatsApp command/transport layer:

- Central owner identity and webhook.
- AI parsing and confirmation.
- Separate central/gym sender configurations.
- Meta outbound client.
- Inbound/outbound usage tracking.
- Daily reports and n8n discovery/recovery.
- Audit and production hardening.

The current wallet flow must not be used for messaging charges. All new messaging state must be additive, tenant-scoped, idempotent and testable without live Meta/AI credentials.

**No application code was modified during this audit.**
