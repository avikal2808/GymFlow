# GymFlow Backend — Codebase Audit Report

**Audit Date:** 28 November 2026  
**Repository:** `c:\Users\avika\Downloads\backend\backend`  
**Stack:** Java 21, Spring Boot 4.2.0, Spring Security, Spring Data JPA, Flyway, PostgreSQL / H2 (tests & local)  
**Scope:** Full static codebase audit of configuration, security, domain/schema, services, controllers, deployment assets, and test setup.  
**Verification Note:** Automated test execution (`./mvnw.cmd test`) could not be run in this sandboxed environment because Maven's `.m2/repository/.locks` path is outside the workspace and blocked by the file sandbox. All findings below are derived directly from source inspection.

---

## 1. Executive Summary

The GymFlow backend is a well-structured, multi-tenant Spring Boot REST API with clean layering, strong tenant isolation on JWT-authenticated endpoints (`gym_id` derived from verified JWT claims rather than request payloads), consistent error envelopes (`GlobalExceptionHandler`), and solid calendar-month membership/payment modeling.

However, the audit identified **1 Critical**, **5 High**, **6 Medium**, and **2 Low** severity issues across concurrency control, authorization, scalability, CSV export security, webhook handling, and test fidelity:

- **Concurrency gaps** allow race conditions on payment recording (overpayment), member capacity limits, and overlapping memberships.
- **Role-based access control (RBAC)** is modeled (`OWNER` vs `STAFF`) but never enforced anywhere in Spring Security or services.
- **Scalability bottlenecks** load entire gym member lists and snapshots into Java memory for paginated search and per-row CSV duplicate checks.
- **CSV Formula Injection** is possible on member export.
- **Test suite fidelity** is limited by running exclusively on H2 with Flyway disabled (`flyway.enabled: false`), leaving PostgreSQL partial indexes and `V1__init_schema.sql` untested by CI.

---

## 2. Severity Summary

| Severity | Count | Key Areas |
|---|---|---|
| **Critical** | 1 | Payment overpayment race condition |
| **High** | 5 | Missing RBAC (`OWNER`/`STAFF`), capacity/overlap races, in-memory pagination, O(N²) CSV phone scan, H2-only tests |
| **Medium** | 6 | `StartupSecurityCheck` secret mismatch, unbounded webhook body read, CSV formula injection, non-monotonic webhook status, misleading cancel error, Nginx `/api/internal` exposure |
| **Low** | 2 | Non-constant-time webhook verify token check, `nginx.conf` / `docker-compose.yml` defaults |

---

## 3. Detailed Findings

### [CRITICAL-01] Race Condition Allows Overpayment on Memberships
- **Location:** `src/main/java/com/gymflow/backend/service/PaymentService.java` (lines 60–103)
- **Observation:** `PaymentService.record(...)` computes `alreadyPaid = paymentRepository.sumByMembershipId(membership.getId())` and checks `amount.compareTo(outstanding) > 0` without acquiring a pessimistic lock (`SELECT ... FOR UPDATE`) on the `Membership` row.
- **Impact:** Two concurrent `POST /api/members/{id}/payments` requests for the same membership can both read the same `alreadyPaid` sum, pass validation, and persist payments whose total exceeds `membership.total_fee`.
- **Recommendation:** Lock the parent `Membership` row (`@Lock(LockModeType.PESSIMISTIC_WRITE)`) before summing existing payments and inserting the new `Payment`.

---

### [HIGH-01] `Role` (`OWNER` vs `STAFF`) Is Never Enforced
- **Location:** `src/main/java/com/gymflow/backend/security/SecurityConfig.java`, `JwtAuthenticationFilter.java` (line 47), all controllers/services
- **Observation:** `JwtAuthenticationFilter` populates `ROLE_OWNER` or `ROLE_STAFF` in the `SecurityContext`, but `SecurityConfig` does not enable `@EnableMethodSecurity` and no endpoint or service checks the caller's role.
- **Impact:** A `STAFF` user has full `OWNER` privileges, including updating gym profile/WhatsApp settings (`GymController`), cancelling memberships (`MembershipController`), exporting all member/financial data (`CsvController`), and viewing financial summaries (`DashboardController`).
- **Recommendation:** Enable `@EnableMethodSecurity` and annotate owner-only endpoints (or enforce role checks in services) for sensitive operations such as gym settings, CSV export, membership cancellation, and financial reporting.

---

### [HIGH-02] Race Conditions on Member Capacity Limit & Membership Overlap Checks
- **Locations:**
  - `src/main/java/com/gymflow/backend/service/MemberService.java` (`create` lines 99–127, `restore` lines 175–189)
  - `src/main/java/com/gymflow/backend/service/CsvRowImporter.java` (`importRow` lines 71–100)
  - `src/main/java/com/gymflow/backend/service/MembershipService.java` (`activate` lines 90–117, `renew` lines 120–148)
- **Observation:**
  - `MemberService.assertCapacity` counts active members (`countByGymIdAndArchivedFalse`) without locking the `Gym` row. Concurrent member creations/restores can exceed `gyms.active_member_limit`.
  - `MembershipService.assertNoOverlap` queries overlapping periods without locking the `Member` row. Concurrent `activate` or `renew` requests for the same member can create overlapping memberships.
- **Recommendation:** Acquire a pessimistic write lock on the `Gym` row before capacity checks and on the `Member` row before overlap checks.

---

### [HIGH-03] In-Memory Filtering, Sorting, and Pagination in `MemberService.search`
- **Location:** `src/main/java/com/gymflow/backend/service/MemberService.java` (lines 70–80, 274–299)
- **Observation:** `MemberService.search(...)` calls `filtered(...)`, which loads **all** members for the gym (`loadMembers`) and **all** membership/payment snapshots (`insightsService.snapshotsForGym`), filters and sorts them in Java memory, and slices `filtered.subList(from, to)`.
- **Impact:** Every paginated `GET /api/members` request scales linearly $O(N)$ in memory and CPU with total gym size, degrading latency and heap usage as gyms grow.
- **Recommendation:** Push search/filter/archive predicates and pagination (`Pageable`) into PostgreSQL queries or a materialized/indexed view, and compute snapshots only for the current page's member IDs.

---

### [HIGH-04] Full-Table Phone Scan in Java (O(N²) During CSV Import)
- **Locations:**
  - `src/main/java/com/gymflow/backend/service/MemberService.java` (lines 268–272)
  - `src/main/java/com/gymflow/backend/service/CsvRowImporter.java` (lines 65–66)
- **Observation:** `phoneExists` loads all non-archived members of the gym (`findByGymIdAndArchivedFalseOrderByNameAsc(gymId)`) and streams them in Java to compare `PhoneNumbers.key(...)`. `CsvRowImporter.importRow` executes this full-gym query **once per CSV row** (up to 2,000 rows per import).
- **Impact:** A 2,000-row CSV import into a gym with 1,000 members loads and scans ~2,000,000 member rows across 2,000 transactions.
- **Recommendation:** Add a dedicated indexed repository query matching `right(phone, 10)` (matching `ux_members_gym_phone_active` in `V1__init_schema.sql`), or store a normalized `phone_key` column.

---

### [HIGH-05] Automated Tests Bypass Flyway and PostgreSQL-Specific Constraints
- **Location:** `src/test/resources/application-test.yml` (lines 1–16)
- **Observation:** All 14 test classes run against H2 in PostgreSQL compatibility mode with `spring.flyway.enabled: false` and `hibernate.ddl-auto: create-drop`.
- **Impact:** `V1__init_schema.sql`, PostgreSQL partial unique indexes (`ux_members_gym_phone_active` with `right(phone, 10) where archived = false`, `ux_plans_gym_name_active`, `ux_notifications_provider_message`), and `CHECK` constraints are never verified by the test suite.
- **Recommendation:** Add a Testcontainers PostgreSQL integration profile (or CI step) with `flyway.enabled: true` and `ddl-auto: validate` to verify migrations and DB-level constraints.

---

### [MEDIUM-01] `StartupSecurityCheck` Misses Default `JWT_SECRET`
- **Locations:**
  - `src/main/resources/application.yml` (line 65): `secret: ${JWT_SECRET:gymflow-development-secret-key-change-me}`
  - `src/main/java/com/gymflow/backend/config/StartupSecurityCheck.java` (line 28)
- **Observation:** `StartupSecurityCheck` checks `jwtSecret.startsWith("change-me")`, which does **not** match `gymflow-development-secret-key-change-me` (it ends with `-change-me`). While `JwtService` logs a warning for `gymflow-development`, `StartupSecurityCheck` silently passes the JWT check.
- **Recommendation:** Check `jwtSecret.contains("change-me") || jwtSecret.startsWith("gymflow-development")` in `StartupSecurityCheck` (and consider failing fast in non-`local` profiles if placeholder secrets are active).

---

### [MEDIUM-02] Unbounded Request Body Read in `WebhookSignatureFilter`
- **Location:** `src/main/java/com/gymflow/backend/security/WebhookSignatureFilter.java` (line 46)
- **Observation:** `byte[] body = request.getInputStream().readAllBytes();` reads the entire HTTP request body into a byte array on the public `POST /api/webhooks/whatsapp` endpoint before verifying the HMAC signature.
- **Impact:** Without a strict reverse-proxy limit (e.g., if deployed directly or behind a misconfigured proxy), an unauthenticated caller can send large payloads to exhaust JVM heap.
- **Recommendation:** Enforce a maximum payload size (e.g., 256 KB–1 MB) while reading the stream in `WebhookSignatureFilter` and return `413 Payload Too Large` if exceeded.

---

### [MEDIUM-03] CSV Formula Injection in Member Export
- **Location:** `src/main/java/com/gymflow/backend/service/CsvService.java` (lines 182–212)
- **Observation:** `CsvService.export(...)` writes `member.name()`, `member.address()`, `member.notes()`, `member.currentPlanName()`, etc. directly into CSV cells without escaping leading formula characters (`=`, `+`, `-`, `@`, `\t`, `\r`).
- **Impact:** Malicious or accidental cell values starting with `=` or `+` can execute formulas/commands when opened in Excel or Google Sheets.
- **Recommendation:** Prefix any cell value starting with `=`, `+`, `-`, `@`, `\t`, or `\r` with a single quote (`'`) or tab before printing.

---

### [MEDIUM-04] Non-Monotonic Delivery Status Updates in `NotificationService`
- **Location:** `src/main/java/com/gymflow/backend/service/NotificationService.java` (lines 220–262)
- **Observation:** `updateFromWebhook(...)` overwrites `notification.setStatus(...)` unconditionally based on the incoming Meta status string.
- **Impact:** Out-of-order or duplicate Meta webhook deliveries (e.g., `delivered` arriving after `read`) regress `status` from `READ` back to `DELIVERED`.
- **Recommendation:** Enforce monotonic transitions (`PENDING -> SENT -> DELIVERED -> READ`, with `FAILED` only from non-terminal states or logged separately).

---

### [MEDIUM-05] Misleading Error Message in `MembershipService.cancel`
- **Location:** `src/main/java/com/gymflow/backend/service/MembershipService.java` (lines 191–194)
- **Observation:** When a membership has payments, `cancel(...)` throws `409 Conflict` with `"This membership already has payments recorded. Reverse the payments before cancelling."` However, the payment ledger is intentionally immutable and no payment reversal endpoint exists.
- **Recommendation:** Update the error message to accurately reflect immutability (e.g., `"Memberships with recorded payments cannot be cancelled."`).

---

### [MEDIUM-06] Reverse Proxy Exposes `/api/internal/**` Without Network Restriction
- **Location:** `deploy/nginx.conf` (lines 46–57)
- **Observation:** `location /` proxies all paths—including `/api/internal/**`—to `gymflow_api`. While protected by `X-Internal-Api-Key`, exposing internal admin/automation endpoints (`POST /api/internal/gyms`, `PATCH /api/internal/gyms/{id}/subscription`, wallet top-ups) on the public internet increases attack surface.
- **Recommendation:** Restrict `/api/internal/` in Nginx to internal/VPN IPs or separate internal traffic onto a private listener.

---

### [LOW-01] Non-Constant-Time Comparison for Webhook Verify Token
- **Location:** `src/main/java/com/gymflow/backend/web/WhatsAppWebhookController.java` (line 44)
- **Observation:** `expected.equals(token)` uses standard string equality rather than `MessageDigest.isEqual(...)` (unlike `InternalApiKeyFilter` and `WhatsAppWebhookService.verifySignature`, which correctly use constant-time comparison).

---

### [LOW-02] Deployment Config & Missing Auth Hardening
- **Locations:** `deploy/nginx.conf` (line 8), `docker-compose.yml` (lines 34–35), `AuthController.java`, `RefreshTokenRepository.java`
- **Observation:**
  - `deploy/nginx.conf` points upstream to `api:8080` (Docker network alias) even though its header comments describe host-level `/etc/nginx/sites-available/gymflow` installation.
  - `docker-compose.yml` defaults `WHATSAPP_VERIFY_TOKEN` and `WHATSAPP_APP_SECRET` to `change-me-*` instead of requiring them like `JWT_SECRET` and `INTERNAL_API_KEY`.
  - No login rate limiting/throttling and no scheduled cleanup of expired/revoked `refresh_tokens`.

---

## 4. Architecture & Product Notes

- **Multi-tenancy:** Well implemented for REST. Every tenant-scoped repository query (`findInGym`, `findByGymId...`) filters by `gymId` from `SecurityUtils.requireGymId()`.
- **WhatsApp & Messaging State:** `WhatsAppWebhookService` currently handles delivery `statuses[]` only (no inbound `messages[]` processing, no Meta outbound HTTP client, and `paidMessagingEnabled` defaults to `false`). See [docs/BACKEND_AUDIT.md](file:///c:/Users/avika/Downloads/backend/backend/docs/BACKEND_AUDIT.md) for the full WhatsApp-channel/PRD gap analysis.

---

## 5. Prioritized Remediation Roadmap

1. **Immediate (Before Production Traffic):**
   - Add pessimistic locking (`FOR UPDATE`) in `PaymentService.record`, `MemberService.create/restore`, `CsvRowImporter.importRow`, and `MembershipService.activate/renew`.
   - Enforce `ROLE_OWNER` vs `ROLE_STAFF` authorization via `@EnableMethodSecurity`.
   - Escape CSV formula characters in `CsvService.export`.
   - Fix `StartupSecurityCheck` secret detection and cap body size in `WebhookSignatureFilter`.
2. **Short-Term (Performance & Reliability):**
   - Replace `MemberService.phoneExists` and `CsvRowImporter` full-gym scans with a `right(phone, 10)` DB query.
   - Move `MemberService.search` filtering/sorting/pagination into the database.
   - Enforce monotonic status transitions in `NotificationService.updateFromWebhook`.
   - Restrict `/api/internal/**` in `deploy/nginx.conf` and add a scheduled cleanup job for expired `refresh_tokens`.
3. **CI / Testing:**
   - Add a PostgreSQL Testcontainers suite running Flyway `V1__init_schema.sql` and concurrency tests for payment/capacity/overlap locking.

