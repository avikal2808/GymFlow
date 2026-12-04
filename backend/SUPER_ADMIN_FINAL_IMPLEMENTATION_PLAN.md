# GymFlow — SUPER_ADMIN_FINAL_IMPLEMENTATION_PLAN.md

> **PHASE 1 — INVESTIGATION ONLY.** No source, schema, migration, config, test, or data was modified.
> Prepared for review. **Do not implement until explicit approval.**
> Findings use labels: **VERIFIED** · **NOT PRESENT** · **PARTIALLY IMPLEMENTED** · **NEEDS CHANGE** · **NEEDS CONFIRMATION**.
>
> **Revision 2 — pre-implementation corrections applied.** Incorporates the reviewer's final corrections: (1) bootstrap must run as a non-web one-off job; (2) no invented PostgreSQL version; (3) corrected pre-flight SQL + role NOT NULL / NULL-role CHECK semantics; (4) retry-safe emergency recovery (no false atomicity claim); (5) corrected rollback sequence including `chk_users_role_gym`; (6) verified existing suspension HTTP contract; (7) defined safe tier-downgrade behaviour. Still **planning only** — no Java code, migrations, records, config or deployment settings were changed.

---

## 1. Actual Repository Branch and HEAD

- **Branch:** `main` — **VERIFIED**
- **HEAD:** `f523478203bd2639a3b4a28998550125308c0772` — message: *"fix: skip demo WhatsApp notifications in seeder when paid messaging is disabled"* — **VERIFIED**
- **Remote:** `origin https://github.com/avikal2808/GymFlow.git` (fetch/push) — **VERIFIED**
- Recent history: `f523478` ← `7ea4751` ← `1fd4ac1` ← `9c6856e` (initial) — **VERIFIED**
- Git repo root is the **parent** of the module (`c:\Users\avika\Downloads\backend`); the code lives under `backend/`.

## 2. Working-Tree Status

- Tracked files: **clean** (no modifications) — **VERIFIED** (`git status --porcelain`).
- **Untracked (not committed):** `backend/Admin_Audit.md`, `backend/Audit_Report2.md` — **VERIFIED**. These are prior audit deliverables and were **not** modified.
- No staged changes, no uncommitted edits to existing files — **VERIFIED**.

## 3. Verified Existing Architecture

| Item | Finding | Label |
|---|---|---|
| Framework | Spring Boot **4.2.0**, Spring Framework 7.1.0, Hibernate ORM 7.1.0 (runtime logs) | VERIFIED |
| Java | **21** (`java.version`) | VERIFIED |
| Build | Maven, `spring-boot-maven-plugin`; surefire includes `*IT.java` | VERIFIED |
| JWT lib | `jjwt` 0.12.6 (api/impl/jackson) | VERIFIED |
| CSV | commons-csv 1.14.1 | VERIFIED |
| DB drivers | `postgresql` (runtime), `h2` (runtime) | VERIFIED |
| Flyway | `spring-boot-starter-flyway` + `flyway-database-postgresql`; `ddl-auto: validate`; `baseline-on-migrate: false` | VERIFIED |
| Testcontainers | **Not declared** in `pom.xml` | NOT PRESENT |
| Security chains | 2 chains: internal API key `@Order(1)` on `/api/internal/**`; owner JWT `@Order(2)` catch-all | VERIFIED |
| JWT auth | HS256; claims `sub`,`gid`,`role`,`email`,`name`; authority `ROLE_<role>` | VERIFIED |
| Roles | `OWNER`, `STAFF` only | VERIFIED |
| Auth endpoints | login, refresh, logout, me, change-password (`AuthController`) | VERIFIED |
| Refresh tokens | opaque, SHA-256 hashed, rotate on refresh, revoke on logout; `revokeAllForUser` exists | VERIFIED |

## 4. Verified Database Schema and Migration Findings

**Migrations present: only `V1__init_schema.sql`, `V2__payment_idempotency.sql` — VERIFIED.**

`users` (V1 L36-52) — **VERIFIED**:
- `gym_id uuid not null references gyms (id) on delete cascade`
- `constraint ux_users_email unique (email)`
- `constraint chk_users_role check (role in ('OWNER', 'STAFF'))`
- `create index ix_users_gym on users (gym_id)`

`gyms` (V1 L12-34) — **VERIFIED**: `tier`, `subscription_status`, `trial_ends_at`, `grace_ends_at`, `active_member_limit`, `whatsapp_number`, `whatsapp_connected`, `version`, timestamps; checks `chk_gyms_tier`, `chk_gyms_subscription_status`, `chk_gyms_member_limit`. **No suspension columns.** — **NEEDS CHANGE**

`refresh_tokens` (V1 L151-162), `notification_logs` (L189-218), `payments` (L128-145, member payments), `message_wallets`/`wallet_transactions` (L164-187) — all **VERIFIED**.

**Two critical findings:**

1. **The Flyway migrations are NOT exercised by the test suite.** `src/test/resources/application-test.yml` sets `spring.flyway.enabled: false` and `spring.jpa.hibernate.ddl-auto: create-drop` — **VERIFIED**. Tests therefore build the schema from **Hibernate entities**, not from V1/V2. → H2 tests are **not** proof that V3 is valid; **NEEDS CHANGE** (add real-Postgres Flyway tests, §17).
2. **Production runs `ddl-auto: validate`** — the entity model must match the migrated schema exactly, or startup fails — **VERIFIED**. Any V3 change must be mirrored in entity annotations (§7).

**FK constraint name:** `users.gym_id` FK is created inline, so Postgres auto-names it (`users_gym_id_fkey` by convention) — **NEEDS CONFIRMATION** against the hosted database.

## 5. PostgreSQL Compatibility Assessment

- Current automated tests run on **H2 `MODE=PostgreSQL`** with Hibernate-generated DDL — this is **not** proof of Postgres compatibility — **VERIFIED**.
- The proposed V3 DDL uses only portable constructs (`ALTER TABLE ... ALTER COLUMN ... DROP NOT NULL`, `CHECK`, `CREATE TABLE`, `CREATE INDEX`) — **safe on Postgres** by inspection; still must be proven on a real instance.

### 5.1 Production PostgreSQL major version — **UNRESOLVED (do not invent)**

The repository does **not** authoritatively state the production version, and its own sources **contradict each other**:

| Source | Says | Label |
|---|---|---|
| `docker-compose.yml#L5` | `image: postgres:17-alpine` | VERIFIED |
| `README.md#L350` | "`postgres` — PostgreSQL **17** with persistent `pgdata` volume" | VERIFIED |
| `README.md#L55`, `HANDOVER.md#L5/L54`, `docs/BACKEND_AUDIT.md#L7`, `docs/DATA_MODEL.md#L251` | "PostgreSQL **18**" (documentation claims) | VERIFIED (claim) |
| Render dashboard / live DB `server_version` | **Not available in the repo** | NEEDS CONFIRMATION |

- **Consequence:** the only *runnable, in-repo* version pin is **PostgreSQL 17** (`docker-compose.yml`); the "18" references are prose claims, not configuration. The **production (Render) major version is therefore UNRESOLVED** and **must be read from the live DB**:
  ```sql
  SHOW server_version;      -- or: SELECT version();
  ```
- **Rule for Testcontainers:** pin the image to the **confirmed production major version** (e.g. `postgres:<major>-alpine`). Until that is read, **do not hardcode a version** and **do not claim 18**. As a temporary local default only, mirror `docker-compose.yml` (`postgres:17-alpine`) and label it as an interim, not a production match. — **NEEDS CONFIRMATION**

### 5.2 Testcontainers

- **Testcontainers is feasible but not configured.** `pom.xml` has no `org.testcontainers` dependency — **NOT PRESENT**. Adding `org.testcontainers:postgresql` + `org.testcontainers:junit-jupiter` (test scope) is required.
- **Docker requirement (must be documented):** Testcontainers needs a running **Docker daemon**. **CI must provide Docker** (GitHub Actions: Docker is present on `ubuntu-latest`; a self-hosted/Windows runner must expose a working daemon). Docker availability here and on the build agent is **NEEDS CONFIRMATION**.
- **Cannot verify from here:** the live hosted schema, its `flyway_schema_history`, the exact FK name, the production `server_version`, and whether any drift exists — **NEEDS CONFIRMATION** (only the pre-flight queries in §16.1 can answer this).

## 6. Bootstrap and Recovery Design

**Normal bootstrap (recommended): a one-off, non-web job — never the web service.**

### 6.1 No HTTP server — required profile settings (**NEEDS CHANGE** — not present)

The `bootstrap` profile must explicitly configure:

```yaml
spring:
  main:
    web-application-type: none   # Tomcat/Netty is not started; no HTTP listener
gymflow:
  seed:
    enabled: false               # do NOT run the demo ApplicationRunner seeding
  admin:
    bootstrap:
      enabled: false             # opt-in only; must be explicitly set true to run
```

Verified against the actual codebase:

| Requirement (reviewer) | Verification | Label |
|---|---|---|
| Does not expose an HTTP listener | `web-application-type: none` stops the servlet container | NEEDS CHANGE |
| Exits after completing its operation | runner finishes → context closes → process ends | NEEDS CHANGE |
| **Non-zero process exit code on failure** | runner must fail the process (throw, or `SpringApplication.exit(ctx, () -> 1)`); orchestration (Render Job) reads the exit code | NEEDS CHANGE |
| Does not start unrelated scheduled jobs/services | **No `@Scheduled` beans exist** (`grep` found none — VERIFIED). The only `ApplicationRunner`s are `StartupSecurityCheck` (harmless check — keep) and `DemoDataSeeder` (**must be excluded** via `gymflow.seed.enabled=false`) | NEEDS CHANGE (pin seed off) |
| Does not expose bootstrap credentials through logs | log only `admin bootstrap: created|no-op <email>`; never password/hash | NEEDS CHANGE |

- Dedicated `bootstrap` Spring profile, disabled by default (`gymflow.admin.bootstrap.enabled=false`).
- Credentials via env: `GYMFLOW_ADMIN_EMAIL` + either `GYMFLOW_ADMIN_PASSWORD` (plaintext, validated) **or** `GYMFLOW_ADMIN_PASSWORD_HASH` (BCrypt — preferred, no plaintext in env).
- Strong-password rules when plaintext is supplied: ≥12 chars, upper+lower+digit+symbol, reject the known-placeholder set and equality with email.
- **Concurrency:** Postgres **transaction-scoped advisory lock** (`pg_advisory_xact_lock(<key>)`) around the create, plus the existing `ux_users_email` unique constraint as the final race guard. (Postgres-only; the job only ever runs against Postgres, so this is outside the H2 test path.)
- Run as a Render **Job** / `docker run` with `SPRING_PROFILES_ACTIVE=bootstrap,prod`; it never binds a port.
- Collision with `StartupSecurityCheck`: acceptable; the bootstrap job runs with real secrets set (it is `prod`-like).

### 6.2 Behaviour matrix (must NOT be a blind "any SUPER_ADMIN exists → no-op") — **NEEDS CHANGE**

| Situation | Expected behaviour |
|---|---|
| **Active SUPER_ADMIN exists** | **No-op** (log a warning) |
| **Configured email belongs to OWNER/STAFF** | **Fail loudly** — never change an existing account's role |
| **Configured email belongs to an inactive SUPER_ADMIN** | **Fail loudly**; direct operator to the recovery procedure (never silently reactivate) |
| **All SUPER_ADMIN accounts disabled** | **Fail loudly**; direct operator to the recovery procedure |
| **No SUPER_ADMIN exists** | **Create** the initial administrator |

**Hard prohibitions:** the bootstrap must never (a) change an existing account's role, (b) reactivate an account, or (c) reset an existing password.

### 6.3 Emergency recovery — retry-safe, audited (distinct from bootstrap) — **NEEDS CHANGE**

The earlier draft mixed ad-hoc SQL with a separate app command and implied cross-process atomicity. **There is no cross-process atomicity**, and this revision does **not** claim any. Instead, define a **single, idempotent, retry-safe** procedure gated behind a distinct flag `gymflow.admin.recovery.enabled` (separate from `gymflow.admin.bootstrap.*`), run by an operator with production credentials. Where it runs in a single JVM it uses **one application transaction**; the direct-SQL variant is a documented **operator runbook** for the "app cannot start" case.

1. **Identify the target admin explicitly by email** (no "first admin found"); resolve its `id`.
2. **Record previous state** — read and capture `active` and `role` before any change.
3. **Reactivate only that one row**, guarded by role so recovery can never promote an OWNER/STAFF account:
   ```sql
   UPDATE users SET active = true, version = version + 1
   WHERE id = :id AND role = 'SUPER_ADMIN';
   ```
4. **Revoke all refresh tokens** for that user (reuse `RefreshTokenRepository.revokeAllForUser` — **VERIFIED** it exists).
5. **Record attribution + timestamp + the result of each operation** in `admin_audit_log` with `actor_type=SYSTEM`, action `ADMIN_RECOVERY`, `details = {previousActive, newActive, tokensRevoked, step, result}`.
6. **Idempotent / retry-safe:** the guarded UPDATE and the revoke are individually idempotent, so a re-run after partial failure is safe and does not double-apply.
7. **No false success on partial failure:** if step 3 or step 4 fails, the run must end **non-zero** and record the failure — never a green "recovered" marker.

Effect: the admin can immediately log in **anew**; any **pre-existing, still-valid** admin access token is rejected by `AdminAccessGuard`'s per-request DB check (§8). This is **not** part of the normal bootstrap job.

## 7. Authentication Changes Required

| # | File / location | Change | Label |
|---|---|---|---|
| A1 | `JwtService.issueAccessToken` (`JwtService.java#L51`) | `.claim("gid", …)` NPEs when `gym == null` → **omit `gid`** for gym-less admins | NEEDS CHANGE |
| A2 | `JwtService.parse` (`JwtService.java#L74`) | `UUID.fromString(claims.get("gid"))` throws **NPE** when `gid` absent (NPE is **not** caught by `JwtAuthenticationFilter`, which catches only `JwtException | IllegalArgumentException` → would return 500). Make `gid` optional | NEEDS CHANGE |
| A3 | `AuthService.issue` (`AuthService.java#L139-L140`) | Builds `GymSummary` from `user.getGym()` → NPE for admins. Emit `null` gym | NEEDS CHANGE |
| A4 | `AuthService.me` (`AuthService.java#L110-L111`) | Same NPE | NEEDS CHANGE |
| A5 | `AppUserRepository.findWithGymById` (`AppUserRepository.java#L23`) | `join fetch u.gym` = **inner join** → returns empty for gym-less admin → `/me` 401. Use **left join fetch** | NEEDS CHANGE |
| A6 | `AppUser` entity (`AppUser.java#L30-L32`) | `@ManyToOne(optional=false)` + `@JoinColumn(nullable=false)` → must relax to optional/nullable, with a comment explaining the role-conditional DB CHECK | NEEDS CHANGE |
| A7 | `AuthDtos.GymSummary` usage | `AuthResponse.gym` / `MeResponse.gym` must be nullable | NEEDS CHANGE |
| A8 | `SecurityUtils.requireGymId` (`SecurityUtils.java#L28-L30`) | Currently returns `null` for admins (no guard). Make **fail-closed** → `ApiException.forbidden("TENANT_CONTEXT_REQUIRED", …)` | NEEDS CHANGE |
| A9 | `SecurityUtils` | Add `requireSuperAdmin()` helper | NEEDS CHANGE |
| A10 | `JwtAuthenticationFilter` | **No change needed** — authority mapping is generic (`ROLE_<role>`, `JwtAuthenticationFilter.java#L47`) | VERIFIED |

**Verified token paths (all re-checked):**
- Login — checks `active` (`AuthService#L55-L57`) — VERIFIED.
- Access-token issuance — `issue()` — VERIFIED (needs A1/A3).
- Refresh issuance + **rotation** — revokes the used token, issues a new one (`AuthService#L88-L90`) — VERIFIED.
- Refresh re-checks `active` (`AuthService#L84-L86`) — VERIFIED → a disabled admin **cannot refresh**.
- `/api/auth/me` — needs A4/A5 — VERIFIED.
- Password change — revokes all refresh tokens (`AuthService#L128`) — VERIFIED.
- Account deactivation — `active` flag exists (`AppUser#L47-L48`) — VERIFIED; no dedicated endpoint yet.
- Refresh revocation — `revokeAllForUser` (`RefreshTokenRepository#L17-L22`) — VERIFIED.

**Requirement "ensure no auth path assumes `getGym()` non-null":** the full codebase grep shows `getGym()` is referenced only at `AuthService#L110-111` and `#L139-140`, plus `JwtService#L51` — **VERIFIED** (no other occurrences in `src/main/java`).

## 8. Security-Chain Changes Required

**Current ordering (`SecurityConfig.java`) — VERIFIED:**
- `@Order(1)` `securityMatcher("/api/internal/**")` → `InternalApiKeyFilter` only → `anyRequest().authenticated()`.
- `@Order(2)` (catch-all) → `JwtAuthenticationFilter` → permitAll list + `anyRequest().authenticated()`. CORS registered for `/api/**` (covers `/api/admin/**`).

**Required changes — NEEDS CHANGE:**
- Insert `@Order(2)` chain `securityMatcher("/api/admin/**")`: `JwtAuthenticationFilter` → `AdminAccessGuard` → `.anyRequest().hasRole('SUPER_ADMIN')`.
- Re-number the existing owner chain to `@Order(3)` (must stay the catch-all last).
- `AdminAccessGuard` placement: **after** JWT authentication, **before** authorization; it resolves the admin by token subject and asserts `active == true` **and** `role == SUPER_ADMIN`.
- **Fail-closed:** DB lookup failure → **deny** (propose `503 AUTH_UNAVAILABLE` for transient DB outage, `401` for missing/inactive/role-mismatch). The request must never proceed on lookup failure.
- **Immediate revocation:** because the guard re-reads the DB every admin request, a disabled admin's **unexpired** access token is rejected at once — no reliance on TTL.
- **No extra DB cost for gym users:** the guard exists **only** on the admin chain; owner/STAFF requests keep the existing stateless path.

**Cross-chain isolation — VERIFIED:**
- An admin JWT **cannot** reach `/api/internal/**`: that chain ignores Bearer tokens and requires `X-Internal-Api-Key`; an admin token carries no key → `401 INTERNAL_API_KEY_INVALID`.
- An OWNER/STAFF token **cannot** reach `/api/admin/**`: `.hasRole('SUPER_ADMIN')` fails → `403 FORBIDDEN`.

## 9. Complete Tenant-Isolation Findings

**Gym-scoped controllers reachable with a JWT (all must reject a gym-less admin):** — **VERIFIED paths**

| Controller | Paths | Gym source |
|---|---|---|
| `MemberController` | `/api/members`, `/api/members/{id}`, `/api/members/payment-sync` | `requireGymId()` / writable gym |
| `CsvController` | `/api/members/import`, `/api/members/export`, `/api/members/import/template` | writable gym |
| `PlanController` | `/api/plans`, `/api/plans/{id}`, `…/{id}/restore` | `requireGymId()` |
| `MembershipController` | `/api/members/{id}/memberships`, `…/current`, `/api/members/{id}/renewal-quote`, `/api/memberships/{id}/cancel` | `requireGymId()` |
| `PaymentController` | `/api/payments`, `/api/payments/{id}`, `/api/members/{id}/payments` | `requireGymId()` |
| `WalletController` | `/api/wallet`, `/api/wallet/transactions` | `requireGymId()` |
| `DashboardController` | `/api/dashboard/summary` | `currentGym()` |
| `GymController` | `/api/gym`, `/api/gym/usage` | `currentGym()` |
| `NotificationController` | `/api/notifications` | `requireGymId()` |

**`requireGymId()` call sites — 16 (VERIFIED):** `GymService#L56`, `MemberService#L73/85/91/193/240`, `MembershipService#L61/79/174`, `PaymentService#L124/135/165`, `PlanService#L29/38` (private helper `#L108-110`), `WalletService#L51/57`, `NotificationService#L268`, `MemberController#L76`.
**`currentGym()` / writable-gym users — VERIFIED:** `DashboardService#L60`, `GymService#L83/105` (+ `#L88` via `requireCurrentWritableGym`), and the member/membership/payment/plan services.

**Findings:**
- With a `null` gym today these would raise `InvalidDataAccessApiUsageException`/NPE → **500**, not a clean rejection. The fail-closed guard (`A8`) converts this to **403 `TENANT_CONTEXT_REQUIRED`** — **NEEDS CHANGE**.
- **No JWT controller accepts a `gymId` parameter.** Explicit gym IDs appear only on the API-key chain (`InternalController#L59/65/71/82/88/95/109`) — **VERIFIED** → there is **no frontend-supplied-gymId trust path**.
- Repositories scope by the gym id argument derived from the principal — **VERIFIED**.
- **HTTP mapping:** `GlobalExceptionHandler` maps `ApiException` → its status (`GlobalExceptionHandler#L38-L41`); `ApiException.forbidden` → **403** (`ApiException#L53-L55`) — **VERIFIED**. So `requireGymId()` must throw `ApiException.forbidden("TENANT_CONTEXT_REQUIRED", …)`.
- `/api/auth/me` and `/api/auth/change-password` must remain usable by admins (account-level) — hence A4/A5 rather than blocking.
- **Admin services must use explicit, validated target gym ids** and never call `currentGym()`/`requireGymId()` — design requirement.

## 10. Subscription Lifecycle Refactoring Requirements

**Main-code mutation points — VERIFIED (only two):**
- `GymService.updateSubscription` (`GymService.java#L163-L188`) — sets `tier` (`applyTier`), `status`, clears `graceEndsAt` when `ACTIVE`, sets `graceEndsAt`. **No transition validation, no reason, no audit.**
- `GymService.createGym` (`GymService.java#L135-L137`) — initializes `applyTier`, `status=TRIAL`, `trialEndsAt=+14d` — **VERIFIED** (legitimate initial state).
- Tests set status directly (`IntegrationTestSupport#L114`, `ApiValidationIT#L86/107`) — fixtures only.

**Required — NEEDS CHANGE:**
- Introduce one **`SubscriptionLifecycleService`** owning every transition; both `/api/admin/**` and `/api/internal/**` (`GymService.updateSubscription`) delegate to it. **No other code mutates `subscription_status`.**

**Allowed transitions (from the approved spec) — VERIFIED as intended target:**

| From | Allowed destinations |
|---|---|
| `TRIAL` | `ACTIVE`, `SUSPENDED` |
| `ACTIVE` | `PAST_DUE`, `SUSPENDED`, `CANCELLED` |
| `PAST_DUE` | `ACTIVE`, `SUSPENDED`, `CANCELLED` |
| `SUSPENDED` | `ACTIVE`, `CANCELLED` |
| `CANCELLED` | none (terminal) |

- Illegal transition → **`409 ILLEGAL_SUBSCRIPTION_TRANSITION`**.
- Suspension requires a **non-blank reason ≤ 500 chars** (enforced in the lifecycle service, so it cannot be bypassed by the generic `PATCH` either).
- Suspension sets `suspension_reason` + `suspended_at`; reactivation (`SUSPENDED → ACTIVE`) clears both.
- Optimistic-lock conflicts → **`409 CONCURRENT_UPDATE`** (already produced by `GlobalExceptionHandler#L111-L116` from `OptimisticLockingFailureException`; `Gym` has `@Version` `Gym.java#L61-L62`) — **VERIFIED**.
- Every successful transition writes one audit row in the **same transaction**.

**Tier and grace-period validation (NOT covered by status validation) — NEEDS CHANGE:**
- **Tier:** `applyTier` accepts any `GymTier` and silently changes `activeMemberLimit` (`Gym.java#L64-L67`). Define explicit tier-change rules (allowed set; whether a downgrade below current active-member count is rejected).
- **Grace period:** currently `graceEndsAt` is set with **no validation** (`GymService#L177-L178`) and cleared only when status becomes `ACTIVE` (`#L173-L175`). Define: grace is only meaningful for `PAST_DUE`; `graceEndsAt` must be `> now` and `> trialEndsAt` if applicable; setting grace on a non-`PAST_DUE` status should be rejected or ignored. A generic `PATCH` must not bypass these rules.

### 10.1 Existing suspension HTTP contract — **VERIFIED (must be preserved)**

Inspected the actual code — the current, live behaviour for blocked writes is:

- `GymService.assertWritable(Gym)` throws `ApiException.paymentRequired("SUBSCRIPTION_SUSPENDED", …)` when `status == SUSPENDED` **or** `CANCELLED` (`GymService.java#L67-L73`), and `ApiException.paymentRequired("SUBSCRIPTION_GRACE_EXPIRED", …)` when `PAST_DUE` past `graceEndsAt` (`#L74-L78`).
- `ApiException.paymentRequired` maps to `HttpStatus.PAYMENT_REQUIRED` (`ApiException.java#L65-L67`) → `GlobalExceptionHandler` returns **HTTP 402**, body code **`SUBSCRIPTION_SUSPENDED`** / **`SUBSCRIPTION_GRACE_EXPIRED`**.

**Conclusion:** the existing application **already returns `402 SUBSCRIPTION_SUSPENDED`** — so the plan's assumption is correct and **the existing frontend contract is preserved unchanged**. Any new admin suspend/reactivate flow must reuse `assertWritable`'s exact status + code + message; **do not** introduce a new status code or error code for suspension. — **VERIFIED, no change to existing behaviour.**

### 10.2 Safe tier-downgrade behaviour — **NEEDS CHANGE (define + enforce)**

Facts (VERIFIED): `Gym.applyTier` only sets `tier` and `activeMemberLimit = tier.memberLimit()` (`Gym.java#L64-L67`); limits are **STARTER 100 / PRO 200** (`GymTier.java`). Capacity is enforced on **add/restore** by `MemberService.assertCapacity` (`MemberService.java#L255-L262`).

Required behaviour for a downgrade (e.g. PRO→STARTER) — **NEEDS CHANGE**:
- **Never automatically deactivate or delete members.** `applyTier` changes only the limit; existing members/records are untouched. (VERIFIED that no delete/deactivate exists today.)
- **When active-member count exceeds the new limit:**
  - **Preserve existing members and records** (no cascade, no archiving).
  - **Block additional active-member additions** — reuse the existing `assertCapacity` guard so `POST /api/members` (and restore) return **`409 MEMBER_LIMIT_REACHED`** (`MemberService.java#L258-L260`) — exactly the current code + message.
  - **Clear capacity error:** keep the current message, which already states the tier, the limit and the remedy ("…Archive a member or upgrade your plan to add more.").
  - **Upgrade recommendation:** the same message already recommends an upgrade — keep it; the admin dashboard/usage payload surfaces `activeMemberLimit` vs `used` (`GymService.usage()#L103-L117`).
- **Reads/exports remain available** even while over-limit (only writes that add active members are blocked).
- The downgrade itself is a **subscription-lifecycle transition** (§10) and **must be audited**; a tier change must not be a silent side effect of a generic `PATCH`.

## 11. Audit Design and Transaction Requirements

Proposed table `admin_audit_log` with columns: `id`, `actor_user_id` (FK users, `on delete set null`), `actor_email`, `actor_type` (`ADMIN`|`SYSTEM`), `gym_id` (FK gyms, `on delete set null`), `action`, `reason`, `details`, `created_at`; indexes on `created_at`, `(gym_id, created_at)`, `(actor_user_id, created_at)` — **NEEDS CHANGE (new)**.

Requirements — **NEEDS CHANGE**:
- The admin service method is `@Transactional`; audit uses **REQUIRED** propagation — **never** `REQUIRES_NEW` — so a rolled-back mutation leaves **no** audit row.
- `record(...)` is the **last** statement, after the state change succeeds.
- Actor identity captured from `SecurityUtils.requirePrincipal()`; internal transitions use `actor_type=SYSTEM`.
- `details` is an **explicit whitelist** of safe scalars (`previousStatus`, `newStatus`, `tier`, `graceEndsAt`, …). **Never** record passwords, password hashes, JWTs, refresh tokens, `X-Internal-Api-Key`, or WhatsApp secrets.
- **No** update/delete endpoints or repository methods; the audit resource is **GET-only**.
- **Terminology (important):** this is **application-level append-only protection, not database-level immutability.** A Postgres-only permission/trigger for true immutability is a **later, optional, non-blocking** enhancement — and it must **not** be added as a PL/pgSQL trigger in the shared migration path, because tests run on H2 (see §17) and would break.
- **Audit listing must be paginated with bounded `size`** and optional indexed filters (`gymId`, `action`, `from`/`to`) to prevent expensive scans.

## 12. Admin Deactivation and Revocation Design

| Requirement | Mechanism | Label |
|---|---|---|
| Deactivation is audited | `AdminAuditService` writes `ADMIN_DEACTIVATED` in the same tx | NEEDS CHANGE |
| All refresh tokens revoked | reuse `RefreshTokenRepository.revokeAllForUser` | VERIFIED (method exists) |
| Deactivation + audit transactional | single `@Transactional` method | NEEDS CHANGE |
| Disabled admin cannot refresh | `AuthService#L84-L86` re-checks `active` | VERIFIED |
| Disabled admin cannot use a still-valid access token on `/api/admin/**` | `AdminAccessGuard` DB re-check per request | NEEDS CHANGE |
| Admin cannot deactivate **themselves** | guard → `409 SELF_DEACTIVATION_FORBIDDEN` | NEEDS CHANGE |

- The existing `active` flag + `revokeAllForUser` are **sufficient**; **do not** introduce a second account-status mechanism — **VERIFIED as sufficient.**

## 13. Final API Specifications

All `/api/admin/**`: JWT + `ROLE_SUPER_ADMIN` + `AdminAccessGuard`. Gym id always from the **path variable**, validated. Mutations funnel through `SubscriptionLifecycleService` + `AdminAuditService` (same tx). Pagination mirrors existing `page`/`size` conventions.

| # | Method & path | Purpose | Body / Query | Errors |
|---|---|---|---|---|
| 1 | `GET /api/admin/dashboard` | Platform overview | — | 401/403 |
| 2 | `GET /api/admin/gyms` | Paged list + search | `page,size,q,status,tier` | 400 |
| 3 | `GET /api/admin/gyms/{gymId}` | Gym + owners + usage | — | 404 |
| 4 | `POST /api/admin/gyms/{gymId}/activate` | → ACTIVE | — | 404, 409 ILLEGAL |
| 5 | `POST /api/admin/gyms/{gymId}/suspend` | → SUSPENDED | `{reason}` **required** | 400 REASON_REQUIRED, 409 |
| 6 | `POST /api/admin/gyms/{gymId}/reactivate` | SUSPENDED → ACTIVE (clears reason) | — | 404, 409 |
| 7 | `PATCH /api/admin/gyms/{gymId}/subscription` | status/tier/grace | `{status?,tier?,graceEndsAt?,reason?}` — reason required iff `status=SUSPENDED` | 400, 404, 409 |
| 8 | `GET /api/admin/audit` | Paged action history | `page,size,gymId,action,from,to` | 400 |
| 9 | `GET /api/admin/notifications/failures` | Failed notifications | `page,size,gymId,since` | 400 |
| 10 | `GET /api/admin/gyms/{gymId}/notifications` | Per-gym notifications | `page,size,status` | 404 |
| 11 | `POST /api/admin/admins/{userId}/deactivate` | Disable + revoke | — | 404, 409 SELF |

**Conventions — VERIFIED:** DTO records in `web/dto`, Bean Validation on request records, `ApiException` + `GlobalExceptionHandler` for errors, `page`/`size` params with defaults, `@ResponseStatus(CREATED)` for creates.

**Two explicit cautions:**
- **Dashboard/list/audit queries must be platform-scoped, not tenant-scoped.** `GymRepository` is currently bare (`GymRepository.java#L8`) — new admin queries must **not** route through `SecurityUtils`.
- **Do not conflate member payments with GymFlow subscription payments.** The `payments` table is **member** dues (`V1 L128-145`); a **GymFlow subscription-payment ledger does not exist** — **NOT PRESENT**. This phase excludes subscription payment collection.

## 14. Exact Files to Modify

- `src/main/java/com/gymflow/backend/domain/Role.java` — add `SUPER_ADMIN`
- `src/main/java/com/gymflow/backend/domain/AppUser.java` — optional/nullable gym
- `src/main/java/com/gymflow/backend/domain/Gym.java` — `suspensionReason`, `suspendedAt`
- `src/main/java/com/gymflow/backend/security/JwtService.java` — optional `gid` issue+parse
- `src/main/java/com/gymflow/backend/security/SecurityUtils.java` — fail-closed `requireGymId()`, `requireSuperAdmin()`
- `src/main/java/com/gymflow/backend/security/SecurityConfig.java` — admin chain + reorder
- `src/main/java/com/gymflow/backend/service/AuthService.java` — null-gym `issue()`/`me()`
- `src/main/java/com/gymflow/backend/repository/AppUserRepository.java` — left-join fetch
- `src/main/java/com/gymflow/backend/service/GymService.java` — delegate `updateSubscription`
- `src/main/java/com/gymflow/backend/repository/GymRepository.java` — list/search/count queries
- `src/main/java/com/gymflow/backend/web/dto/AuthDtos.java` — nullable `gym`
- `src/main/java/com/gymflow/backend/config/GymFlowProperties.java` — new `admin` config records
- `src/main/resources/application.yml` — `gymflow.admin.*` (disabled by default)
- `pom.xml` — Testcontainers (test scope)

## 15. Exact Files to Create

- `src/main/resources/db/migration/V3__platform_admin.sql`
- `src/main/java/com/gymflow/backend/domain/AdminAuditLog.java`
- `src/main/java/com/gymflow/backend/repository/AdminAuditLogRepository.java`
- `src/main/java/com/gymflow/backend/service/AdminAuditService.java`
- `src/main/java/com/gymflow/backend/service/SubscriptionLifecycleService.java`
- `src/main/java/com/gymflow/backend/service/AdminGymService.java`
- `src/main/java/com/gymflow/backend/web/AdminController.java`
- `src/main/java/com/gymflow/backend/web/dto/AdminDtos.java`
- `src/main/java/com/gymflow/backend/security/AdminAccessGuard.java`
- `src/main/java/com/gymflow/backend/config/PlatformAdminBootstrap.java`
- `src/main/resources/application-bootstrap.yml` (non-web profile: `web-application-type: none`, `seed.enabled=false`)
- Tests: `AdminAuthIT`, `AdminGymIT`, `AdminAuditIT`, `AdminBootstrapIT`, `SubscriptionLifecycleIT`, `PgMigrationIT` (Testcontainers)

## 16. Migration SQL Proposal (NOT executed)

### 16.1 Pre-flight (inspection only — run before any migration)

Use the reviewer-approved queries. Freeze the migration if **either** count is non-zero:

```sql
select count(*) from users where gym_id is null;                    -- expect 0

select count(*) from users
where role is null or role not in ('OWNER', 'STAFF');               -- expect 0

select version, description, success
from flyway_schema_history order by installed_rank;                 -- expect V1, V2
```

**Two things to verify explicitly (both confirmed against V1 — VERIFIED):**

1. **`users.role` is NOT NULL in the existing schema.** `V1__init_schema.sql#L42`: `role varchar(20) not null` — **VERIFIED**. So the second query's `role is null` branch can only match if the column was altered outside Flyway; if it returns >0, investigate before proceeding.
2. **The proposed role-gym CHECK must not permit a NULL role.** SQL `CHECK` constraints are satisfied when the expression is **TRUE *or* NULL (unknown)**. Written as
   `(role='SUPER_ADMIN' and gym_id is null) or (role in ('OWNER','STAFF') and gym_id is not null)`,
   a NULL `role` makes the expression **NULL → passes**, and the existing `chk_users_role` (`role in ('OWNER','STAFF')`) is **also NULL → passes**. Neither check alone rejects a NULL role; today the only real guard is the **column NOT NULL**. **Correction:** make the invariant **self-sufficient** by adding an explicit `role is not null` conjunct to `chk_users_role_gym` (see §16.2 step 3), so the check is correct even if `NOT NULL` is ever dropped.

**Do not apply the migration if any existing record violates the intended invariant** (either query above returns non-zero).

### 16.2 `V3__platform_admin.sql`

```sql
-- 1. Relax NOT NULL (role-conditional invariant replaces it)
alter table users alter column gym_id drop not null;

-- 2. Widen role domain (verified name: chk_users_role)
alter table users drop constraint chk_users_role;
alter table users add constraint chk_users_role
    check (role in ('OWNER', 'STAFF', 'SUPER_ADMIN'));

-- 3. Role <-> gym invariant (self-sufficient: also rejects a NULL role,
--    because a CHECK passes on TRUE *or* NULL — see §16.1)
alter table users add constraint chk_users_role_gym check (
    role is not null and (
        (role = 'SUPER_ADMIN' and gym_id is null)
        or (role in ('OWNER', 'STAFF') and gym_id is not null)
    )
);

-- 4. Suspension metadata
alter table gyms add column suspension_reason varchar(500);
alter table gyms add column suspended_at      timestamptz;

-- 5. Append-only administrative audit trail
create table admin_audit_log (
    id             uuid         primary key,
    actor_user_id  uuid         references users (id) on delete set null,
    actor_email    varchar(160),
    actor_type     varchar(16)  not null,
    gym_id         uuid         references gyms (id) on delete set null,
    action         varchar(60)  not null,
    reason         varchar(500),
    details        text,
    created_at     timestamptz  not null
);
create index ix_admin_audit_created_at on admin_audit_log (created_at desc);
create index ix_admin_audit_gym        on admin_audit_log (gym_id, created_at desc);
create index ix_admin_audit_actor      on admin_audit_log (actor_user_id, created_at desc);

-- 6. Listing filters
create index ix_gyms_subscription_status on gyms (subscription_status);
create index ix_gyms_tier                on gyms (tier);
```

**Why existing data is unaffected:** dropping `NOT NULL` rewrites no rows; widening a CHECK only permits more values; the new role↔gym CHECK is satisfied by every existing row (§16.1 must return 0/0); new columns are nullable; the new table starts empty. V1/V2 are untouched.

## 17. PostgreSQL Integration Test Plan (Testcontainers)

**Add to `pom.xml` (test scope):** `org.testcontainers:postgresql`, `org.testcontainers:junit-jupiter`. Requires a Docker daemon (**VERIFIED available in Stage 1** — Docker Engine 29.10.1). These are **H2-independent** tests that run Flyway against real Postgres, with `spring.flyway.enabled=true` and `ddl-auto=validate`. **Pin the image to the confirmed production major version** (`postgres:<major>-alpine`, §5.1) — do not hardcode a version until the live `server_version` is read; as an interim local default only, mirror `docker-compose.yml` (`postgres:17-alpine`) and label it interim.

> **Correction (Stage 1):** under Spring Boot **4.2.0** the BOM (`testcontainers-bom 2.0.5`) manages the **renamed** artifacts `org.testcontainers:testcontainers-postgresql` / `:testcontainers-junit-jupiter`, and `PostgreSQLContainer` moved to the **non-generic** `org.testcontainers.postgresql.PostgreSQLContainer`. The original coordinates above no longer resolve. See §23.

| # | Test | Asserts |
|---|---|---|
| P1 | Fresh migrate **V1 → V2 → V3** | all succeed; `flyway_schema_history` has 3 rows |
| P2 | Upgrade on a DB seeded with realistic rows (gyms, OWNER/STAFF users) | V3 applies; row counts unchanged |
| P3 | Insert valid OWNER (gym set) and valid STAFF (gym set) | succeed |
| P4 | Insert valid **SUPER_ADMIN with `gym_id = NULL`** | succeed |
| P5 | Insert **OWNER with `gym_id = NULL`** | **rejected** by `chk_users_role_gym` |
| P6 | Insert **SUPER_ADMIN with non-NULL gym** | **rejected** by `chk_users_role_gym` |
| P7 | Invalid role value | rejected by `chk_users_role` |
| P8 | **Concurrent bootstrap** (two threads/transactions) | exactly one admin created (advisory lock + unique email) |
| P9 | Flyway `validate` after V3 on a fresh DB | no checksum/pending errors |
| P10 | Hibernate `ddl-auto=validate` against migrated schema | application context starts |

## 18. Regression Test Plan for Existing Gym Users

| # | Test | Asserts |
|---|---|---|
| R1 | OWNER login → access + refresh token | 200; `gym` present |
| R2 | Refresh rotation | old token invalidated; new token works |
| R3 | OWNER normal gym operations (members, plans, memberships, payments, wallet, dashboard, gym, notifications) | unchanged 200s |
| R4 | STAFF login and permitted operations | unchanged |
| R5 | `TenantIsolationIT` suite | still green |
| R6 | OWNER/STAFF → `/api/admin/**` | 403 FORBIDDEN |
| R7 | **Admin token → every gym-scoped controller (§9)** | **403 `TENANT_CONTEXT_REQUIRED`** |
| R8 | Suspension blocks writes; reads/export still work | `402 SUBSCRIPTION_SUSPENDED` on writes |
| R9 | Internal API key flows unchanged | 401 without key; success with key |
| R10 | Existing `@Version` optimistic-lock → 409 | unchanged |

## 19. Implementation Sequence

1. **V3 migration** + entity updates (`Role`, `AppUser`, `Gym`) — run **PgMigrationIT** (Stage 1).
2. **Auth/security:** `JwtService`, `AuthService`, `AppUserRepository`, `SecurityUtils`, `SecurityConfig`, `AdminAccessGuard` — preserve owner/staff paths (Stage 2).
3. **Bootstrap** (`PlatformAdminBootstrap` + `bootstrap` profile) + recovery docs (Stage 3).
4. **Lifecycle + audit:** `SubscriptionLifecycleService`, refactor `GymService.updateSubscription`, `AdminAuditService` + tests (Stage 4).
5. **Admin services/APIs:** `AdminGymService`, `AdminController`, DTOs, repo queries (Stage 5).
6. **Regression + staging Flyway dry-run**, then docs (`API.md`, `DECISION.md`) (Stage 6).

## 20. Rollback and Recovery Strategy

- **Code rollback:** revert the feature commits. The schema is **additive**, so the previous app version keeps working against the V3 schema (OWNER/STAFF unaffected) — no DB rollback needed for a code-only revert.
- **Schema rollback (only if strictly necessary) — ordered, and it must drop `chk_users_role_gym` too:**
  1. **Drop the role-gym invariant first:** `alter table users drop constraint chk_users_role_gym;`
  2. Drop `admin_audit_log` (and its indexes `ix_admin_audit_*`), plus `ix_gyms_subscription_status` / `ix_gyms_tier`.
  3. Drop `gyms.suspension_reason`, `gyms.suspended_at`.
  4. Restore the role domain: `alter table users drop constraint chk_users_role;` then `add constraint chk_users_role check (role in ('OWNER','STAFF'));` — **this fails if any `SUPER_ADMIN` rows still exist**, so delete/admin rows **and their `admin_audit_log` references first**.
  5. **Only then** re-apply `NOT NULL` on `users.gym_id` — **this fails while any `SUPER_ADMIN` row has `gym_id IS NULL`**, so it must follow step 4 and explicit deletion of the admin rows (or reassignment to a gym). Recreate `ix_users_gym` if it was dropped.
- **`flyway repair` is NOT a rollback mechanism.** It only realigns `flyway_schema_history` checksums/state; it never reverts schema or data. Use it only to fix a genuinely inconsistent migration history, and never in place of the ordered steps above.
- **Rollback requires explicit operator approval AND a verified backup** — no rollback is attempted without both.
- **Pre-migration backup:** mandatory, verified snapshot of the hosted Postgres before V3 (free Render DBs have a 90-day limit — keep an external dump via `deploy/backup.sh`, and **verify the restore** before relying on it).
- **Emergency admin recovery:** the §6.3 retry-safe runbook (guarded re-activate + `revokeAllForUser`), distinct from the normal bootstrap.

## 21. Remaining Risks and Unresolved Questions

**Cannot verify from here — NEEDS CONFIRMATION (do not assume):**
1. The **live hosted schema**, its `flyway_schema_history` contents, and any schema drift.
2. The **exact FK constraint name** on the hosted DB (`users_gym_id_fkey` assumed).
3. **Docker availability** for Testcontainers on the dev machine (**VERIFIED** in Stage 1 — Engine 29.10.1) and CI (still unverified).
4. Whether the hosting platform supports a **one-off Job** for the bootstrap profile.

**Risks:**
- **H2 ≠ Postgres.** Current tests bypass Flyway entirely (`flyway.enabled=false`, `ddl-auto=create-drop`) — **RESOLVED in Stage 1**: `PgMigrationIT` + `PgHibernateValidationIT` run the real Flyway chain and `ddl-auto=validate` on PostgreSQL (§23). **(closed)**
- **`ddl-auto: validate` is unforgiving:** any entity/migration mismatch fails prod startup. Entity and V3 must be committed together. **(high)**
- **`.claim("gid")` / `UUID.fromString(gid)` NPE** on gym-less tokens (uncaught `NullPointerException` → 500) if A1/A2 are missed. **(high)**
- **`AdminAccessGuard` adds a DB read per admin request** — acceptable (low traffic) but must fail closed. **(medium)**
- **Missing tier/grace validation** beyond status transitions (§10). **(medium)**
- **Audit is app-level only**, not DB-immutable — must be described accurately. **(low)**

**Contradictions vs the proposed architecture (smallest safe correction noted):**
- The plan assumes internal + admin both delegate to the lifecycle service; today `GymService.updateSubscription` mutates directly → **extract `SubscriptionLifecycleService` and have `updateSubscription` delegate.**
- The plan assumes a Postgres-immutable audit log; the shared migration path must stay H2-compatible → **enforce append-only at the app layer; defer any Postgres-only trigger/privilege to a later vendor-guarded migration.**

## 22. Final Corrections — Consolidated Lists

### 22.1 Verified items (facts read from source/config)

1. Repo: branch `main`, HEAD `f523478`, remote `origin → github.com/avikal2808/GymFlow`. — VERIFIED
2. Only two migrations exist: `V1__init_schema.sql`, `V2__payment_idempotency.sql`. — VERIFIED
3. `users.role` is `varchar(20) not null`; role check is named `chk_users_role` (`V1#L42`,`#L49`). — VERIFIED
4. `users.gym_id` is `not null references gyms` (inline FK); `ux_users_email` unique; `ix_users_gym` index. — VERIFIED
5. Automated tests **bypass Flyway** (`flyway.enabled:false`, `ddl-auto:create-drop`) on H2 PostgreSQL mode. — VERIFIED
6. Production profile uses `ddl-auto: validate` (entity ⇄ schema must match exactly). — VERIFIED
7. **Existing suspension contract = `402` with code `SUBSCRIPTION_SUSPENDED`** (also `SUBSCRIPTION_GRACE_EXPIRED`) via `GymService.assertWritable` + `ApiException.paymentRequired`. — VERIFIED
8. `requireGymId()` has **16 call sites**; **no JWT controller accepts a `gymId` parameter** (no frontend gym-id trust path). — VERIFIED
9. Only **two** code paths mutate subscription status/tier (`GymService.createGym`, `GymService.updateSubscription`). — VERIFIED
10. `AuthService.refresh` re-checks `active`; `RefreshTokenRepository.revokeAllForUser` exists; password-change revokes all refresh tokens. — VERIFIED
11. **No `@Scheduled` beans** exist; `ApplicationRunner`s are `StartupSecurityCheck` and `DemoDataSeeder` (latter gated by `gymflow.seed.enabled`). — VERIFIED
12. `docker-compose.yml` pins **`postgres:17-alpine`** (the only in-repo version pin). — VERIFIED
13. Capacity: tiers STARTER 100 / PRO 200; over-limit add/restore → **`409 MEMBER_LIMIT_REACHED`**, message already recommends an upgrade. — VERIFIED
14. `Gym` has `@Version` → optimistic-lock conflicts → `409 CONCURRENT_UPDATE` via `GlobalExceptionHandler`. — VERIFIED

### 22.2 Unresolved items (must be answered before/at implementation)

1. **Production PostgreSQL major version** — read `SHOW server_version;` from the live DB; repo is contradictory (compose=17, docs claim 18). **(blocker for pinning Testcontainers)**
2. **Live schema drift** — actual `flyway_schema_history` contents and whether the hosted schema matches V1/V2.
3. **Exact FK constraint name** on the hosted DB (`users_gym_id_fkey` assumed).
4. **Docker availability** for Testcontainers on the dev machine (**VERIFIED** in Stage 1 — Engine 29.10.1) **and** CI (still unverified).
5. **Host support for a one-off Job** (Render Job / `docker run`) for the non-web bootstrap.
6. Whether `/api/internal/**` subscription updates remain a required integration path (affects lifecycle delegation).

### 22.3 Deployment prerequisites

1. Provide the **bootstrap** as a one-off job (`SPRING_PROFILES_ACTIVE=bootstrap,prod`, `spring.main.web-application-type: none`), with `GYMFLOW_ADMIN_EMAIL` + `GYMFLOW_ADMIN_PASSWORD_HASH` (preferred) — job exits 0 on success, non-zero on failure.
2. Configure the Render **Health Check Path** = `/actuator/health`.
3. Confirm `CORS_ORIGINS` includes the frontend origin (Vercel).
4. Ensure production secrets are real (not placeholders) so `StartupSecurityCheck` passes under `prod`.
5. Take and **verify** a database backup before applying V3.
6. Do **not** run the bootstrap job with `SEED_ENABLED=true`.

### 22.4 Database migration prerequisites

1. Pre-flight (§16.1) must return **0** for both counts (NULL `gym_id`; NULL-or-non-OWNER/STAFF role).
2. Record `server_version` and pin Testcontainers to that major version (§5.1).
3. Entity changes (`Role`, `AppUser`, `Gym`) committed **together with** V3 so `ddl-auto: validate` passes.
4. Migration must remain H2-compatible (no PL/pgSQL triggers in the shared path).
5. Dry-run Flyway **V1→V2→V3** on staging against the confirmed Postgres major version; then also test upgrade-on-existing-data.
6. Verified backup + explicit operator approval immediately before production apply.

### 22.5 Remaining implementation risks

| Risk | Severity | Mitigation |
|---|---|---|
| H2 ≠ Postgres; V3 unproven until `PgMigrationIT` runs | ~~high~~ **closed** | Testcontainers suite (§17) **executed in Stage 1** — all green (§23) |
| `ddl-auto: validate` startup failure on entity/schema mismatch | high | commit entity + migration together; validate on staging |
| Gym-less token NPE (`JwtService` issue/parse, `AuthService.issue/me`) | high | §7 A1–A5 |
| `AdminAccessGuard` adds a DB read per admin request; must fail closed | medium | deny on lookup failure; admin chain only |
| Tier/grace validation gaps beyond status transitions | medium | §10.2 + lifecycle rules |
| Audit is **app-level append-only**, not DB-immutable | low | describe accurately; defer DB-enforced immutability |
| Schema rollback requires deleting `SUPER_ADMIN` rows first | medium | ordered rollback (§20) + backup |

---

## 23. Stage 1 Implementation Report — Actual Results

> **Executed.** Scope per §19 item 1 only (V3 migration + entity updates + PostgreSQL migration tests).
> No V1/V2, application config, deployment settings or production data were touched; the hosted
> production database was **not** contacted and no bootstrap/migration was run against it.

### 23.1 Environment actually used

| Item | Value |
|---|---|
| OS / shell | Windows, PowerShell 5 |
| JDK | **21.0.2** |
| Spring Boot | **4.2.0** (Java 21, Hibernate ORM 7, Flyway + `flyway-database-postgresql`) |
| Docker Engine (server) | **29.10.1** — available (Docker Desktop) |
| Test PostgreSQL image | **`postgres:17-alpine`** → server reports **PostgreSQL 17.12** |
| Testcontainers | **2.0.5** (BOM-managed by Spring Boot 4.2.0) |

The image is a **TEMPORARY LOCAL STAND-IN, not a confirmed production version** (§5.1 stays **UNRESOLVED**).
It mirrors the only in-repo pin (`docker-compose.yml`) and is overridable: `-Dpg.image=postgres:<major>-alpine`.

### 23.2 Files created

1. `src/main/resources/db/migration/V3__platform_admin.sql` — the approved additive migration (§16.2).
2. `src/test/java/com/gymflow/backend/PgMigrationIT.java` — Testcontainers migration suite (P1–P7, P9).
3. `src/test/java/com/gymflow/backend/PgHibernateValidationIT.java` — boots the real context on migrated PG (P10).

### 23.3 Files modified

1. `src/main/java/com/gymflow/backend/domain/Role.java` — added `SUPER_ADMIN`.
2. `src/main/java/com/gymflow/backend/domain/AppUser.java` — `gym` association made optional/nullable.
3. `src/main/java/com/gymflow/backend/domain/Gym.java` — added `suspensionReason`, `suspendedAt`.
4. `pom.xml` — added Testcontainers test-scope dependencies (no explicit version; BOM-managed).

**Not modified:** `V1__init_schema.sql`, `V2__payment_idempotency.sql`, `application.yml`, any deployment
file, any DB record.

### 23.4 Exact migration SQL applied in the test environment

Flyway applied, in order, on a real PostgreSQL container:
`V1__init_schema.sql` → `V2__payment_idempotency.sql` → **`V3__platform_admin.sql`** (verbatim §16.2):
`alter column users.gym_id drop not null`; drop+recreate `chk_users_role` including `SUPER_ADMIN`;
add `chk_users_role_gym` (`role is not null` + role↔gym rule); add `gyms.suspension_reason`,
`gyms.suspended_at`; create `admin_audit_log` (+3 indexes); add `ix_gyms_subscription_status`,
`ix_gyms_tier`.

### 23.5 Test results (actual)

- **`.\mvnw.cmd clean test` → BUILD SUCCESS — Tests run: 82, Failures: 0, Errors: 0, Skipped: 0.**
- `PgMigrationIT`: **7/7 pass** — P1 (fresh V1→V2→V3; history = 3 rows; nullable `gym_id`; `chk_users_role_gym`;
  suspension columns; audit table), P2 (upgrade on seeded OWNER+STAFF preserves rows and the invariant),
  P3/P4 (valid tenant + valid `SUPER_ADMIN` with NULL gym accepted), P5 (`OWNER` without gym rejected by
  `chk_users_role_gym`), P6 (`SUPER_ADMIN` with gym rejected), P7 (unknown role rejected by `chk_users_role`),
  P9 (`flyway.validate()` clean after migrate).
- **Hibernate `ddl-auto: validate` — PASSED.** `PgHibernateValidationIT` booted the full Spring context against
  the migrated PG schema (`flyway.enabled=true`, `ddl-auto=validate`); `Initialized JPA EntityManagerFactory`
  confirms every entity matches the V1→V2→V3 schema.
- **Regression:** all pre-existing suites still green (`AuthFlowIT`, `TenantIsolationIT`, `ApiValidationIT`,
  `MembershipEngineIT`, `PaymentEngineIT`, `PaymentSyncIT`, `NotificationWalletIT`, `CsvImportIT`,
  `DashboardIT`, `MemberLimitIT`, `AuthServiceTest`, `NotificationServiceTest`,
  `MembershipDateCalculatorTest`, `BackendApplicationTests`).

### 23.6 Deviations from the approved plan

1. **Testcontainers coordinates corrected.** §17 listed `org.testcontainers:postgresql` /
   `org.testcontainers:junit-jupiter` with "versions from the BOM". Under Spring Boot **4.2.0** the BOM
   (`testcontainers-bom 2.0.5`) manages the **renamed** artifacts `testcontainers-postgresql` /
   `testcontainers-junit-jupiter`, and `PostgreSQLContainer` **moved** to the non-generic
   `org.testcontainers.postgresql.PostgreSQLContainer`. The implementation uses the 2.x coordinates/API.
   No version is hardcoded in `pom.xml`.
2. **PostgreSQL major version still unconfirmed** — tests ran on a labelled local stand-in (17.12), not the
   production major (§5.1 remains UNRESOLVED).

### 23.7 Pre-existing issue observed (not introduced, not fixed)

`src/test/java/com/gymflow/backend/service/MembershipDateCalculatorTest.java` (tracked, unmodified) declares
`package com.gymflow.backend;` while living in the `service/` directory. `javac`/Maven tolerates this (the
class compiles and its 14 tests pass), but the IDE's Eclipse/JDT compiler rejects it, and a stale IDE-compiled
class in `target/test-classes` produced 14 spurious "Unresolved compilation problem" errors in one **non-clean**
`mvn test` run. `mvn clean test` resolves it. A one-line package alignment would fix the IDE view; deliberately
**not** changed (out of Stage 1 scope).

### 23.8 Stage 1 not covered (still per §17)

- **P8** concurrent bootstrap — needs the bootstrap code (Stage 3).
- Admin/tenant-isolation regression rows **R6/R7/R8** — need the admin security chain (Stage 2+).

**Stage 1 status: complete and verified. STOP — awaiting explicit approval before Stage 2.**

---

## 24. Stage 2 Implementation Report — Authentication and Security

> **Executed.** Scope per §19 item 2 only: `JwtService`, `AuthService`, `AppUserRepository`,
> `SecurityUtils`, `SecurityConfig`, `AdminAccessGuard`. Stage 1 changes were preserved; no V1/V2/V3
> migration, application config, deployment file or production data was touched. **Admin business
> services, bootstrap, recovery, subscription-lifecycle and audit were NOT implemented.**

### 24.1 Files modified

| File | Change | Plan ref |
|---|---|---|
| `src/main/java/com/gymflow/backend/security/JwtService.java` | Omit `gid` when the user has no gym; parse an optional/malformed `gid` safely | A1, A2 |
| `src/main/java/com/gymflow/backend/service/AuthService.java` | Emit a `null` gym summary for gym-less users in `login`/`refresh` (`issue`) and `me` | A3, A4 |
| `src/main/java/com/gymflow/backend/repository/AppUserRepository.java` | `findWithGymById` now uses `left join fetch u.gym` | A5 |
| `src/main/java/com/gymflow/backend/security/SecurityUtils.java` | `requireGymId()` fails closed; added `requireSuperAdmin()` | A8, A9 |
| `src/main/java/com/gymflow/backend/security/SecurityConfig.java` | Added the `@Order(2)` `/api/admin/**` chain; renumbered the owner chain to `@Order(3)` | §8 |
| `src/test/java/com/gymflow/backend/IntegrationTestSupport.java` | Added `createStaff(...)` + `createSuperAdmin(...)` fixtures | — |

### 24.2 Files created

1. `src/main/java/com/gymflow/backend/security/AdminAccessGuard.java` — per-request admin freshness check.
2. `src/test/java/com/gymflow/backend/SuperAdminSecurityIT.java` — 15 integration tests.
3. `src/test/java/com/gymflow/backend/security/AdminAccessGuardTest.java` — 7 failure-handling unit tests.

### 24.3 Actual implementation details

**JWT claim behaviour (`JwtService`).**
- Access-token claims: `sub`, `role`, `email`, `name`, `iss`, `iat`, `exp`, `jti`, and **`gid` only when the
  user has a gym**. A gym-less SUPER_ADMIN token therefore carries **no `gid` claim at all** (not a null one).
- `parse` reads `gid` as optional and total: `null`/blank/non-UUID → `gymId = null` (malformed value logged at
  `WARN`). This removes the previous NPE that `JwtAuthenticationFilter` could not catch (it catches only
  `JwtException | IllegalArgumentException`) and would have surfaced as a **500**. Malformed `sub`/`role`
  still raise `IllegalArgumentException`, which the filter maps to **401 `TOKEN_INVALID`**.

**`AuthService`.** New private `gymSummary(AppUser)` returns `null` when `user.getGym() == null`; used by
`issue(...)` (login + refresh) and `me()`. Everything else is unchanged: login re-checks `active`, refresh
rotates (revokes the used token) and re-checks `active`, `changePassword` revokes all refresh tokens.

**`AppUserRepository`.** `findWithGymById` changed from `join fetch` (inner) to **`left join fetch`**, so a
gym-less administrator is returned rather than an empty result (which previously made `/api/auth/me` 401).

**`SecurityUtils`.** `requireGymId()` now fails closed — a null gym throws
`ApiException.forbidden("TENANT_CONTEXT_REQUIRED", …)` → **403** instead of the old null return (which caused
NPE/`InvalidDataAccessApiUsageException` → 500 downstream). Added `requireSuperAdmin()`.

**`AdminAccessGuard`.** Runs on the admin chain after JWT authentication. For a **SUPER_ADMIN** token it
reloads the account by the token subject and denies unless the account exists, is `active`, and still holds
`SUPER_ADMIN`. Non-admin tokens and unauthenticated requests pass through untouched so the authorization
layer emits the correct status (OWNER/STAFF → **403**). It fails closed:

| Condition | HTTP | code |
|---|---|---|
| DB lookup throws `DataAccessException` | **503** | `AUTH_UNAVAILABLE` |
| Account no longer exists | **401** | `UNAUTHENTICATED` |
| Account disabled (even with an unexpired token) | **401** | `ACCOUNT_DISABLED` |
| Role no longer SUPER_ADMIN | **401** | `ACCOUNT_ROLE_CHANGED` |
| Any denial | chain is **not** continued; context cleared; error envelope written | — |

### 24.4 Security-chain ordering (after Stage 2)

| Order | `securityMatcher` | Filters | Authorization | Entry point / denied |
|---|---|---|---|---|
| 1 | `/api/internal/**` | `InternalApiKeyFilter` **only** | `anyRequest().authenticated()` | 401 `INTERNAL_API_KEY_INVALID` / 403 `FORBIDDEN` |
| 2 | `/api/admin/**` | `JwtAuthenticationFilter` → `AdminAccessGuard` | `anyRequest().hasRole("SUPER_ADMIN")` | 401 `UNAUTHENTICATED` / 403 `FORBIDDEN` |
| 3 | catch-all (last) | `JwtAuthenticationFilter` | permitAll list (`/api/auth/login`,`/api/auth/refresh`,`/api/auth/logout`,`/api/webhooks/whatsapp`,`/api/health`,`/actuator/health/**`,`/error`) + `authenticated()` | 401 `UNAUTHENTICATED` / 403 `FORBIDDEN` |

`OPTIONS /**` is permitted on both JWT chains; CORS is registered for `/api/**` (covers `/api/admin/**`).
The internal chain keeps its own API-key filter and ignores Bearer tokens unchanged.

### 24.5 Test results (actual)

- **`.\mvnw.cmd clean test` → BUILD SUCCESS — Tests run: 104, Failures: 0, Errors: 0, Skipped: 0.**
  (Stage 1 baseline 82 + **SuperAdminSecurityIT 15** + **AdminAccessGuardTest 7** = 104.)
- **`SuperAdminSecurityIT` — 15/15 pass:**
  - login succeeds for SUPER_ADMIN; response `gym` is `null`; decoded token payload contains **no `gid`**;
    `/api/auth/me` returns `gym: null` and role `SUPER_ADMIN`.
  - refresh succeeds, returns a **rotated** refresh token (and a gym-less access token); the **previous**
    refresh token now returns 401 `INVALID_REFRESH_TOKEN`.
  - password change returns 204, the old password stops working, the new one works, and pre-change refresh
    tokens are rejected.
  - **disabled SUPER_ADMIN cannot refresh** → 401 `ACCOUNT_DISABLED`.
  - **disabled SUPER_ADMIN's unexpired access token is rejected on `/api/admin/**`** → 401 `ACCOUNT_DISABLED`.
  - an **active** SUPER_ADMIN clears the admin chain (no controller exists yet → 404 `NOT_FOUND`, i.e. not 401/403).
  - `/api/admin/**` with no token → 401 `UNAUTHENTICATED`.
  - gym-less admin token on `/api/members` → 403 `TENANT_CONTEXT_REQUIRED`; a **malformed `gid`** claim
    (`"not-a-uuid"`, correctly signed) also → 403 `TENANT_CONTEXT_REQUIRED` (never 500).
  - **OWNER and STAFF → `/api/admin/**` = 403 `FORBIDDEN`.**
  - STAFF login / `/me` (correct gym + role) / refresh rotation unchanged; OWNER `GET /api/members` = 200.
  - **SUPER_ADMIN → 403 `TENANT_CONTEXT_REQUIRED` on every gym-scoped controller** swept in §9:
    `/api/members`, `/api/members/export`, `/api/members/{id}/memberships`, `/api/plans`, `/api/payments`,
    `/api/wallet`, `/api/wallet/transactions`, `/api/dashboard/summary`, `/api/gym`, `/api/notifications`.
  - internal API: an **admin JWT alone** (no key) → 401 `INTERNAL_API_KEY_INVALID`; missing key and wrong key
    both → 401 `INTERNAL_API_KEY_INVALID` (correct-key integrations still covered by `NotificationWalletIT`).
- **`AdminAccessGuardTest` — 7/7 pass:** DB outage → 503 `AUTH_UNAVAILABLE` (chain not continued); missing
  account → 401 `UNAUTHENTICATED`; disabled → 401 `ACCOUNT_DISABLED`; DB role revoked → 401
  `ACCOUNT_ROLE_CHANGED`; active SUPER_ADMIN passes; non-admin token and no-auth both pass through **without
  any DB lookup**.
- **Regression:** all pre-existing suites remain green — `AuthFlowIT`, `TenantIsolationIT`, `ApiValidationIT`,
  `MembershipEngineIT`, `PaymentEngineIT`, `PaymentSyncIT`, `NotificationWalletIT`, `CsvImportIT`,
  `DashboardIT`, `MemberLimitIT`, `AuthServiceTest`, `NotificationServiceTest`, `MembershipDateCalculatorTest`,
  `BackendApplicationTests`, `PgMigrationIT` (7), `PgHibernateValidationIT`.

### 24.6 Requirement verification

| Mandatory requirement | Verified by | Result |
|---|---|---|
| OWNER/STAFF never access `/api/admin/**` | `ownerAndStaffAreForbiddenOnAdminApi` | 403 `FORBIDDEN` |
| SUPER_ADMIN never accesses gym-scoped APIs without a gym | `superAdminGetsTenantContextRequiredOnEveryGymScopedController`, `gymLessAdminTokenIsRejectedOnGymScopedApi` | 403 `TENANT_CONTEXT_REQUIRED` |
| SUPER_ADMIN cannot reach `/api/internal/**` with an ordinary JWT | `adminJwtAloneCannotReachInternalApi` | 401 `INTERNAL_API_KEY_INVALID` |
| Internal API-key flow unchanged | `internalApiStillRequiresTheCorrectApiKey`, `NotificationWalletIT` | unchanged |
| Internal chain still first | `SecurityConfig` order + internal tests | unchanged |
| No frontend-supplied gym id determines tenant | existing `TenantIsolationIT.clientSuppliedGymIdIsIgnored` | still green |
| No admin business services added | scope discipline (§24.7) | none added |
| No public SUPER_ADMIN registration endpoint | none added; only login/refresh/logout/me/change-password | unchanged |
| Existing auth not weakened | full regression | green |

### 24.7 Deviations and notes

1. **Guard filter wiring.** The admin chain uses `addFilterAfter(new AdminAccessGuard(...),
   JwtAuthenticationFilter.class)`, which relies on Spring Security registering the custom filter's order
   from the preceding `addFilterBefore`. Verified working (all admin tests pass).
2. **403 vs 401 for non-admin tokens.** A token whose *claim* is not SUPER_ADMIN is passed through the guard
   so the authorization rule emits **403 `FORBIDDEN`** (as required). The guard returns **401**
   `ACCOUNT_ROLE_CHANGED` only when the claim **is** SUPER_ADMIN but the DB role has changed — both deny.
   (The plan §8 text listed 401 for a generic role mismatch.)
3. **Malformed `gid` handling.** Treated as "no tenant" → 403 `TENANT_CONTEXT_REQUIRED` rather than 401.
   Both are fail-closed and non-500; chosen so `parse` never throws for the gid claim. Documented in
   `JwtService.parseGymId`.
4. **"Admin passes the chain" assertion.** No `/api/admin/**` controller exists until Stage 3, so the
   positive case asserts **404 `NOT_FOUND`** (the request cleared security and reached the dispatcher) rather
   than a 200.

### 24.8 Carried forward / unresolved

- Stages 3–6 (bootstrap, recovery, `SubscriptionLifecycleService`, audit, admin APIs) are **not implemented** —
  they require explicit approval. `requireSuperAdmin()` is available but not yet used by any controller.
- The §23.7 pre-existing `MembershipDateCalculatorTest` package mismatch is untouched.
- Production PostgreSQL major version and hosted-schema verification remain open (§21).
- `AUTH_UNAVAILABLE` (503) is a **new** error code introduced by the guard; confirm it is acceptable to the API
  contract owners before Stage 3.

**Stage 2 status: complete and verified. STOP — awaiting explicit approval before Stage 3.**

---

## 25. Stage 3 Implementation Report — Bootstrap and Recovery

> **Executed.** Scope per §19 item 3 only: `PlatformAdminBootstrap` + the dedicated `bootstrap`
> profile, bootstrap configuration properties, non-web execution, a separate emergency recovery
> procedure, bootstrap/recovery tests, and operational documentation. Stage 1 and Stage 2 changes
> were preserved. **V1/V2/V3 were not modified; no production database was touched; no admin
> business API, subscription-lifecycle service, audit-listing API or frontend change was made.**

### 25.1 Files created

| File | Purpose |
|---|---|
| `src/main/java/com/gymflow/backend/config/PlatformAdminBootstrap.java` | First `SUPER_ADMIN` creation job (opt-in twice: `bootstrap` profile **and** `gymflow.admin.bootstrap.enabled`). |
| `src/main/java/com/gymflow/backend/config/PlatformAdminRecovery.java` | Emergency reactivation of one explicitly identified `SUPER_ADMIN` (separate flag `gymflow.admin.recovery.enabled`). |
| `src/main/java/com/gymflow/backend/domain/AdminAuditLog.java` | Append-only audit entity for `admin_audit_log`. |
| `src/main/java/com/gymflow/backend/repository/AdminAuditLogRepository.java` | Read-only repository (no update/delete). |
| `src/main/resources/application-bootstrap.yml` | Non-web profile: `web-application-type: none`, `seed.enabled: false`, admin flags from env. |
| `docs/PLATFORM_ADMIN_OPERATIONS.md` | Operational runbook for both procedures. |
| `src/test/java/com/gymflow/backend/PlatformAdminBootstrapIT.java` | Bootstrap behaviour on PostgreSQL (12 tests). |
| `src/test/java/com/gymflow/backend/PlatformAdminRecoveryIT.java` | Recovery behaviour on PostgreSQL (10 tests). |
| `src/test/java/com/gymflow/backend/PlatformAdminBootstrapStartupIT.java` | Real startup with the `bootstrap` profile (3 tests). |
| `src/test/java/com/gymflow/backend/PlatformAdminProfileGatingIT.java` | Profile/flag gating on H2 (3 tests). |

### 25.2 Files modified

| File | Change |
|---|---|
| `src/main/java/com/gymflow/backend/config/GymFlowProperties.java` | New `admin` section: `Admin(Bootstrap, Recovery)` records, defaulted to **disabled** in the compact constructor. |
| `src/main/java/com/gymflow/backend/repository/AppUserRepository.java` | Added `existsByRole`, `existsByRoleAndActiveTrue`, and the **role-guarded** `reactivate(id, role)` update. |
| `src/main/java/com/gymflow/backend/BackendApplication.java` | `main` now wraps `SpringApplication.run` and calls `System.exit(1)` on failure. |
| `src/test/java/com/gymflow/backend/service/AuthServiceTest.java`, `NotificationServiceTest.java` | Updated the `GymFlowProperties` constructor call sites for the new `Admin` component. |

### 25.3 Bootstrap — execution command and environment

```bash
SPRING_PROFILES_ACTIVE=bootstrap,prod \
GYMFLOW_ADMIN_BOOTSTRAP_ENABLED=true \
GYMFLOW_ADMIN_EMAIL=admin@example.com \
GYMFLOW_ADMIN_PASSWORD_HASH='$2y$10$...................................' \   # preferred
DB_URL=... DB_USER=... DB_PASSWORD=... \
java -jar target/gymflow-backend-0.0.1-SNAPSHOT.jar
```

- `GYMFLOW_ADMIN_PASSWORD` (plaintext, validated + hashed at runtime) is the fallback when no hash is
  supplied; `GYMFLOW_ADMIN_PASSWORD_HASH` takes precedence when both are present.
- Password policy (plaintext form): ≥ 12 chars, upper + lower + digit + symbol, not equal to the
  email, not a known placeholder.
- Concurrency is serialised by `pg_advisory_xact_lock(7917314159265358331)` inside the transaction,
  with the `ux_users_email` unique constraint as the final race guard.

### 25.4 Recovery — execution command and environment

```bash
SPRING_PROFILES_ACTIVE=bootstrap,prod \
GYMFLOW_ADMIN_RECOVERY_ENABLED=true \
GYMFLOW_ADMIN_EMAIL=admin@example.com \
DB_URL=... DB_USER=... DB_PASSWORD=... \
java -jar target/gymflow-backend-0.0.1-SNAPSHOT.jar
```

No password is required. The runbook (including the "enable exactly one job at a time" warning and
the log/exit-code reading guide) is in `docs/PLATFORM_ADMIN_OPERATIONS.md`.

### 25.5 Actual process exit behaviour

- The two jobs are `ApplicationRunner`s. A failure throws (`BootstrapException` / `RecoveryException`),
  which propagates out of `SpringApplication.run`; `BackendApplication.main` catches `Throwable`, logs
  `GymFlow startup failed; exiting with code 1`, and calls `System.exit(1)`.
- Therefore: **success → `0`; failure/refusal → `1`.**
- Verified at the runner boundary by `PlatformAdminRecoveryIT.runnerPropagatesFailuresSoTheProcessExitsNonZero`
  (a refused target throws; a valid target does not). An end-to-end forked-JVM OS exit-code
  assertion was **not** added (see §25.9, deviation 4).

### 25.6 Test results (actual)

- **`.\mvnw.cmd clean test` → BUILD SUCCESS — Tests run: 132, Failures: 0, Errors: 0, Skipped: 0.**
- Stage 3 adds **28** tests:

| Suite | Backend | Result |
|---|---|---|
| `PlatformAdminBootstrapIT` | PostgreSQL Testcontainers | **12/12 pass** |
| `PlatformAdminRecoveryIT` | PostgreSQL Testcontainers | **10/10 pass** |
| `PlatformAdminBootstrapStartupIT` | PostgreSQL Testcontainers (real startup) | **3/3 pass** |
| `PlatformAdminProfileGatingIT` | H2 (in PostgreSQL mode) | **3/3 pass** |

- PostgreSQL Testcontainers image: **`postgres:17-alpine`** (the existing override, `-Dpg.image=…`,
  still applies). Each test class provisions its own database on the shared container.

### 25.7 Requirement verification

**Bootstrap** — `PlatformAdminBootstrapIT` (+ `PlatformAdminBootstrapStartupIT`):

| Required test | Test method | Result |
|---|---|---|
| No administrator → creates `SUPER_ADMIN` | `createsTheInitialSuperAdminWhenNoneExists` | pass |
| Active `SUPER_ADMIN` exists → no-op | `isANoOpWhenAnActiveSuperAdminAlreadyExists` | pass |
| OWNER email collision → fails, OWNER unchanged | `refusesAnOwnerEmailCollisionWithoutChangingTheOwner` | pass |
| STAFF email collision → fails, STAFF unchanged | `refusesAStaffEmailCollisionWithoutChangingTheStaff` | pass |
| Inactive `SUPER_ADMIN` → fails, not reactivated | `refusesWhenTheConfiguredEmailIsAnInactiveSuperAdmin` | pass |
| All `SUPER_ADMIN` inactive → fails | `refusesWhenEverySuperAdminIsInactive` | pass |
| Missing/invalid credentials → fails | `rejectsMissingOrInvalidCredentials` | pass |
| Disabled → creates no administrator | `PlatformAdminProfileGatingIT.neitherJobRunsWhenItsFlagIsNotEnabled` | pass |
| Does not start an HTTP server | `PlatformAdminBootstrapStartupIT.doesNotStartAnHttpServer` | pass |
| Demo seeding remains disabled | `PlatformAdminBootstrapStartupIT.keepsDemoSeedingDisabled`, `PlatformAdminProfileGatingIT.demoSeedingStaysDisabled`, `PlatformAdminBootstrapIT.demoSeedingIsNotEnabledInTheDefaultProfile` | pass |
| Password stored as BCrypt | `PlatformAdminBootstrapStartupIT.createsTheFirstAdministratorOnStartupWithABcryptHash` | pass |
| Password/hash never in logs | `PlatformAdminBootstrapIT.neverLogsThePasswordOrItsHash` | pass |
| Concurrent attempts → exactly one admin | `PlatformAdminBootstrapIT.concurrentAttemptsCreateExactlyOneAdministrator` | pass |

**Recovery** — `PlatformAdminRecoveryIT`:

| Required test | Test method | Result |
|---|---|---|
| Inactive `SUPER_ADMIN` reactivated (+ audited) | `reactivatesTheExplicitlySelectedInactiveSuperAdminAndAuditsIt` | pass |
| OWNER cannot be recovered/promoted | `refusesToPromoteOrRecoverAnOwner` | pass |
| STAFF cannot be recovered/promoted | `refusesToPromoteOrRecoverStaff` | pass |
| Refresh tokens revoked | `revokesAllRefreshTokensForTheRecoveredAdministrator` | pass |
| Existing access tokens judged by `AdminAccessGuard` | `existingAccessTokensRemainGovernedByTheAdminAccessGuard` | pass |
| Success is audited (`SYSTEM`/`ADMIN_RECOVERY`) | `reactivatesTheExplicitlySelectedInactiveSuperAdminAndAuditsIt` | pass |
| Repeated recovery is safe | `recoveryIsRepeatableAndIdempotent` | pass |
| Invalid target email fails | `failsWhenTheTargetEmailDoesNotExist`, `failsForAnInvalidOrMissingTargetEmail` | pass |
| Failure → no false success / no success audit | `failsWhenTheTargetEmailDoesNotExist`, `refusesToPromoteOrRecoverAnOwner` | pass |
| Disabled unless explicitly enabled | `PlatformAdminProfileGatingIT.neitherJobRunsWhenItsFlagIsNotEnabled` | pass |

### 25.8 Stage-3 confirmations

- **No HTTP server during bootstrap/recovery:** `application-bootstrap.yml` sets
  `spring.main.web-application-type: none`; `PlatformAdminBootstrapStartupIT` asserts the startup
  context is **not** a `WebApplicationContext`, and `PlatformAdminProfileGatingIT` asserts the same
  for the `bootstrap` profile.
- **Demo seeding disabled:** hard-set to `false` in `application-bootstrap.yml` and asserted by three
  tests (see §25.7).
- **Transaction/audit:** the recovery success-audit row is written inside the **same** transaction as
  the reactivation (`reactivatesTheExplicitlySelectedInactiveSuperAdminAndAuditsIt`); a failed run
  leaves no audit row and no false success.
- **No second account-status mechanism:** recovery reuses the existing `active` column and the
  role-guarded `reactivate` update; `AdminAccessGuard`'s per-request check is unchanged.

### 25.9 Deviations and notes

1. **`application.yml` not given an `admin` section** (plan §14 listed it). Defaults live in the
   `GymFlowProperties.Admin` compact constructor (**disabled**) and are only overridden by
   `application-bootstrap.yml`, so `gymflow.admin.*` never appears in the normal web profile. Same
   net effect, and the admin keys stay out of the ordinary configuration surface.
2. **Recovery step order.** Implemented as *revoke refresh tokens → reactivate*; §6.3's numbered list
   orders reactivate before revoke. Both steps run in one transaction and are idempotent, so the
   outcome is equivalent; the chosen order lets the audit row record the exact number of tokens
   revoked and lets an already-active target still have its tokens revoked.
3. **Failure-path record.** Per the Stage 3 instructions, a failed recovery cannot persist a
   success-audit row written inside the rolled-back transaction, so the failure is recorded by the
   operational log (`Admin recovery attempt FAILED for <email>: <reason>`) and the non-zero exit code
   — no DB row is written.
4. **Process-exit verification is at the runner boundary, not a forked JVM.** Tests assert the
   exception propagates out of `run(...)`; the conversion to an OS exit code is `BackendApplication.main`'s
   `System.exit(1)`. A test that forks a JVM and reads the real exit code was not added.

### 25.10 Carried forward / unresolved

- `StartupSecurityCheck` still runs inside a `bootstrap,prod` job and is **fatal** on placeholder
  JWT/internal secrets; supply real secrets for the job environment or omit `prod` (§25 runbook).
- `AUTH_UNAVAILABLE` (503) introduced in Stage 2 remains to be confirmed with the API-contract owners
  (carried from §24.8).
- Production PostgreSQL major version and hosted-schema verification remain open (§21).
- The §23.7 pre-existing `MembershipDateCalculatorTest` package mismatch is untouched.

**Stage 3 status: complete and verified, then corrected (§26). STOP — awaiting explicit approval
before Stage 4 (subscription lifecycle + audit).**

---

## 26. Stage 3 Security Correction — Recovery Access-Token Revocation

### 26.1 Reported issue

The Stage 3 recovery revoked every **refresh** token but, because access JWTs are **stateless**, a
SUPER_ADMIN access token issued *before* deactivation could still pass `AdminAccessGuard` after
recovery reactivated the account — the account is active again and still holds the SUPER_ADMIN role,
so all three of the guard's original checks (exists / active / SUPER_ADMIN) pass.

Reproduction sequence (as reported):

1. SUPER_ADMIN logs in → receives access JWT **A**.
2. The account is deactivated (refresh token revoked / account disabled).
3. `AdminAccessGuard` rejects **A** while the account is inactive (`ACCOUNT_DISABLED`).
4. Emergency recovery reactivates the account.
5. **A** is still cryptographically valid and unexpired → it passes `AdminAccessGuard` again.

### 26.2 Investigation (files inspected first)

| File | Finding |
|---|---|
| `config/PlatformAdminRecovery.java` | Revoked refresh tokens via `RefreshTokenRepository.revokeAllForUser(...)` then role-guarded `reactivate(...)`. It did **not** touch anything an access token depends on. |
| `security/AdminAccessGuard.java` | Per-request DB reload of the SUPER_ADMIN; re-checked only *exists*, *active*, *role == SUPER_ADMIN*. No binding between a token and any server-side generation/state. |
| `security/JwtService.java` | Issued a purely stateless HS256 token (`sub`, `role`, `email`, `name`, `gid`, `jti`, exp). Verification needed only the signing key and issuer — nothing revocable. |
| `service/AuthService.java` | `login`/`refresh` issue access tokens via `jwtService.issueAccessToken(user)`; logout/password-change revoke refresh tokens only. |
| `domain/AppUser.java` | No revocation field of any kind. |
| `PlatformAdminRecoveryIT.java` | The old test `existingAccessTokensRemainGovernedByTheAdminAccessGuard` only asserted the *deactivated* account was rejected — it never tested the token **after** reactivation, so the gap was untested. |
| `security/AdminAccessGuardTest.java` | Covered 503 / not-found / disabled / role-changed only. |

### 26.3 Confirmation of the vulnerability — **CONFIRMED**

By inspection, nothing in the verified token path depends on revocable server state: `JwtService.parse`
reconstructs the principal solely from the signed claims, and `AdminAccessGuard` re-checks only
account state, never token issuance time or generation. Therefore an access token issued before
deactivation **was** reusable after recovery, exactly as reported. Refresh-token revocation does **not**
invalidate access tokens. Regression test `recoveryRevokesAdminAccessTokensIssuedBeforeItAndOnlyAFreshLoginWorks`
now pins this closed.

### 26.4 Alternative approaches considered (simpler-equally-secure check)

- **Global signing-key rotation** — invalidates *every* user's token (OWNER/STAFF included); not
  simpler and not scoped to the admin problem.
- **Delete-and-recreate the admin row** — changes the account identity (`id`) and breaks the audit
  trail; not equivalent.
- **Short TTL / wait for expiry** — non-deterministic; a token could still be reused after recovery.
- **Access-token denylist (`jti`) store** — needs a new store and a lookup on every admin request and
  an expiry-sweep job; strictly more moving parts than a version counter.

**Chosen (and implemented): a per-administrator access-token generation.** It is the minimal change
that is scoped to admin tokens, needs no new table, adds **no** extra lookup for ordinary gym users
(the guard returns before any repository call for non-admin principals), and matches the task's
suggested approach. No simpler equally-secure option was found.

### 26.5 Correction implemented

| File | Change |
|---|---|
| `db/migration/V4__admin_token_version.sql` | **New.** `alter table users add column admin_token_version bigint not null default 0;` — additive, constant default (no table rewrite on PG11+). **V1/V2/V3 untouched.** |
| `domain/AppUser.java` | Added `@Column(nullable = false) private long adminTokenVersion;`. |
| `security/AuthPrincipal.java` | Record now carries `long adminTokenVersion` (the token's generation). |
| `security/JwtService.java` | `issueAccessToken` adds an `atv` claim **only** for `SUPER_ADMIN`; `parse` extracts it (missing/non-numeric → `0`, matching the column default). OWNER/STAFF payloads are unchanged. |
| `security/AdminAccessGuard.java` | After the role check, rejects when `admin.getAdminTokenVersion() != principal.adminTokenVersion()` with `401 TOKEN_REVOKED`. Still returns before any lookup for non-admin principals. |
| `repository/AppUserRepository.java` | Added role-guarded `revokeAdminAccessTokens(id, role)` (`adminTokenVersion = adminTokenVersion + 1 where id = :id and role = :role`). |
| `config/PlatformAdminRecovery.java` | On **every** recovery execution (including the already-active repeat) it advances the generation; `!= 1` rows updated throws `RecoveryException` (fail-loud → non-zero exit). Runs inside the same recovery transaction. Audit `details` now records `"adminAccessTokensRevoked":true`. |

`AuthService` was **not** modified: `issueAccessToken` reads `user.getAdminTokenVersion()` from the
loaded entity, so login/refresh automatically embed the current generation.

### 26.6 Mandatory regression tests — mapping to implemented tests

| # | Required regression | Test |
|---|---|---|
| 1 | Admin login → token **A** issued | `PlatformAdminRecoveryIT.recoveryRevokesAdminAccessTokensIssuedBeforeItAndOnlyAFreshLoginWorks` |
| 2 | Deactivate → token **A** rejected | same (`ACCOUNT_DISABLED`) |
| 3 | Recover → token **A** **still** rejected | same (`TOKEN_REVOKED`) |
| 4 | Fresh login → token **B** issued | same (`tokenB != tokenA`) |
| 5 | Token **B** works | same (clears the chain → `404`, not `401`) |
| 6 | Old refresh token remains invalid | same (`INVALID_REFRESH_TOKEN`) |
| 7 | Repeated recovery does not restore old tokens | `PlatformAdminRecoveryIT.repeatedRecoveryNeverRestoresPreRecoveryAdminAccessTokens` |
| 8 | OWNER/STAFF auth unchanged | `SuperAdminSecurityIT.staffLoginMeAndRefreshAreUnchanged` / `ownerGymScopedOperationStillWorks` / `ownerAndStaffAreForbiddenOnAdminApi` (now also assert the `atv` claim is **absent** from OWNER/STAFF tokens and **present** on admin tokens); `AdminAccessGuardTest.skipsDatabaseLookupForNonAdminToken` |

Guard-level unit coverage added to `AdminAccessGuardTest`:
`deniesWhenTheAdminTokenGenerationWasAdvancedByRecovery` (expects `TOKEN_REVOKED`) and
`allowsActiveSuperAdminWhoseGenerationMatchesAnAdvancedToken`. Migration coverage: `PgMigrationIT`
now expects **4** migrations and asserts `users.admin_token_version` exists; `PgHibernateValidationIT`
validates the V4 schema against real PostgreSQL.

### 26.7 Additional verifications required by the task

- **Recovery success + audit remain transactional.** The generation increment, the reactivation and the
  success-audit row all run inside the single `TransactionTemplate` transaction; a failure rolls the
  whole thing back (no false "recovered" marker, no audit row). **PASS.**
- **Recovery failures return non-zero exit.** The runner still throws `RecoveryException` (including the
  new `generationsAdvanced != 1` guard); `BackendApplication.main` converts any `Throwable` into
  `System.exit(1)`. Covered by `PlatformAdminRecoveryIT.runnerPropagatesFailuresSoTheProcessExitsNonZero`.
  **PASS.**
- **`System.exit(1)` cannot affect normal web-service startup.** `System.exit(1)` is reachable only from
  `BackendApplication.main`'s `catch (Throwable)` after `SpringApplication.run` has already thrown; a
  successful start returns normally and never exits. Tests drive the context via `SpringBootContextLoader`
  (they never call `main`), and the recovery/bootstrap runners exist only in the non-web `bootstrap`
  profile — `PlatformAdminRecoveryIT.isNeverRegisteredInAnOrdinaryWebContext` and
  `PlatformAdminProfileGatingIT` prove the ordinary web context never registers them, so a recovery
  failure can never occur during normal web startup. **PASS.**

### 26.8 Actual test results

**`.\mvnw.cmd clean test` → BUILD SUCCESS — Tests run: 135, Failures: 0, Errors: 0, Skipped: 0.**
(Stage 3 was 132; the correction adds a net **+3** tests: `PlatformAdminRecoveryIT` 10 → 11,
`AdminAccessGuardTest` 7 → 9; `SuperAdminSecurityIT` stayed at 15 with two new assertions.)

| Suite | Backend | Result |
|---|---|---|
| `PlatformAdminRecoveryIT` | PostgreSQL Testcontainers | **11/11 pass** |
| `AdminAccessGuardTest` | unit | **9/9 pass** |
| `SuperAdminSecurityIT` | H2 | **15/15 pass** |
| `PgMigrationIT` | PostgreSQL Testcontainers | **7/7 pass** |
| `PgHibernateValidationIT` | PostgreSQL Testcontainers | **1/1 pass** |
| `PlatformAdminBootstrapIT` | PostgreSQL Testcontainers | **12/12 pass** |
| `PlatformAdminBootstrapStartupIT` | PostgreSQL Testcontainers | **3/3 pass** |
| `PlatformAdminProfileGatingIT` | H2 | **3/3 pass** |
| *(all other suites)* | H2 / unit | pass |

Docker/Testcontainers was available in this environment (the `docker` CLI is not on `PATH`, but the
daemon is reachable — all PostgreSQL suites ran, not skipped).

### 26.9 Boundaries respected

- Stage 1/2/3 implementation preserved; **V1, V2, V3 untouched** (only a new `V4` added).
- No production database or deployment setting changed; no Stage 4 work; no unrelated refactoring.
- OWNER/STAFF authentication path unchanged (no claim added, no extra DB lookup).

---

## 27. Stage 4 Implementation Report — Subscription Lifecycle and Audit

> **Executed.** Scope per §19 item 4 only: centralise every subscription status/tier/grace mutation in
> a single `SubscriptionLifecycleService`, refactor the existing `/api/internal/**` flow to delegate,
> and append a transactional audit row for every successful mutation via `AdminAuditService`. Stages
> 1/2/3 (incl. the Stage 3 correction and V4) are preserved unchanged.

### 27.1 Files created

1. `src/main/java/com/gymflow/backend/service/SubscriptionLifecycleService.java` — the single
   authoritative lifecycle service (transition table, suspension/grace/tier validation, audit).
2. `src/main/java/com/gymflow/backend/service/AdminAuditService.java` — append-only audit writer over
   the existing Stage 3 `AdminAuditLog` entity / `admin_audit_log` table (REQUIRED propagation,
   whitelisted safe details, hand-built JSON — **no Jackson dependency**).
3. `src/test/java/com/gymflow/backend/SubscriptionLifecycleIT.java` — 29 mandatory tests (§7).

### 27.2 Files modified

1. `src/main/java/com/gymflow/backend/service/GymService.java` — added the
   `SubscriptionLifecycleService` dependency; `updateSubscription(...)` now **delegates** to
   `applySystemChange(...)` and no longer mutates any subscription field.
2. `src/main/java/com/gymflow/backend/web/dto/InternalDtos.java` — added an optional
   `reason` (`@Size(max = 500)`) to `UpdateSubscriptionRequest`.
3. `src/main/java/com/gymflow/backend/repository/AdminAuditLogRepository.java` — added
   `findByGymIdOrderByCreatedAtDesc(UUID)` (read-only; still no update/delete methods).

### 27.3 Existing functionality reused (not recreated)

- **`AdminAuditLog` entity + `admin_audit_log` table** (V3) and `AdminAuditLogRepository` — reused
  verbatim; the entity/table were **not** recreated.
- **`Gym.@Version` optimistic locking** and `GlobalExceptionHandler` → `409 CONCURRENT_UPDATE`.
- **`GymService.assertWritable`** → unchanged `402 SUBSCRIPTION_SUSPENDED` / `402
  SUBSCRIPTION_GRACE_EXPIRED` contract (frontend contract preserved).
- **`MemberService.assertCapacity`** — capacity for both new additions (`create`) and restorations
  (`restore`) is reused; **no capacity logic was duplicated**. `Gym.applyTier` remains the single
  place that derives `activeMemberLimit` from the tier.
- **`PlatformAdminRecovery`** already used the same audit table (SYSTEM attribution) — untouched.
- **`Clock` (`appClock`)**, `SecurityUtils.requireSuperAdmin()`, `ApiException` + `GlobalExceptionHandler`.

### 27.4 All subscription mutation points discovered

`grep` over `src/main/java` for `setSubscriptionStatus|applyTier|setTier|setGraceEndsAt|
setSuspensionReason|setSuspendedAt|setActiveMemberLimit` returns writes in **exactly two** places:

| Location | Writes | Verdict |
|---|---|---|
| `SubscriptionLifecycleService` (L150–166) | `applyTier`, `subscriptionStatus`, `graceEndsAt`, `suspensionReason`, `suspendedAt` | the authoritative path |
| `GymService.createGym` (L138–140) | `applyTier`, `subscriptionStatus=TRIAL`, `trialEndsAt=+14d` | legitimate **initial** state only |

No other production code path mutates subscription state. Tests set fields directly, but only as
fixtures.

### 27.5 How lifecycle centralisation was enforced

`GymService.updateSubscription(...)` no longer touches any field; it calls
`subscriptionLifecycleService.applySystemChange(gymId, new Change(...))`. The lifecycle service is the
only component allowed to call `Gym.applyTier` / `setSubscriptionStatus` / `setGraceEndsAt` /
`setSuspensionReason` / `setSuspendedAt` (besides the initial-state creation). Because the validation
now runs **inside** the shared service, the internal `PATCH` that previously accepted a blind status
change now rejects an illegal transition — proven by
`internalFlowDelegatesToTheAuthoritativeLifecycleValidation` (CANCELLED → ACTIVE ⇒ `409
ILLEGAL_SUBSCRIPTION_TRANSITION`).

### 27.6 Transition and validation rules implemented

- **Allowed transitions** (map in `SubscriptionLifecycleService`): `TRIAL→{ACTIVE,SUSPENDED}`,
  `ACTIVE→{PAST_DUE,SUSPENDED,CANCELLED}`, `PAST_DUE→{ACTIVE,SUSPENDED,CANCELLED}`,
  `SUSPENDED→{ACTIVE,CANCELLED}`, `CANCELLED→{}` (terminal). Anything else ⇒
  `409 ILLEGAL_SUBSCRIPTION_TRANSITION`. No path back to `TRIAL`.
- **Suspension** requires a non-blank reason (⇒ `400 REASON_REQUIRED`), ≤ 500 chars (⇒ `400
  INVALID_REASON`), records `suspension_reason` + `suspended_at`; a reason on a non-`SUSPENDED` target
  is rejected. **Reactivation** (`→ACTIVE`) clears `suspension_reason`, `suspended_at` and
  `grace_ends_at`.
- **Tier** changes are validated and audited; a downgrade only lowers `active_member_limit` via
  `Gym.applyTier` and never deletes/deactivates/archives members/memberships/payments. Over-limit gyms
  keep reads/exports and block new additions/restorations through the existing
  `MemberService.assertCapacity` (`409 MEMBER_LIMIT_REACHED`, unchanged message inc. the upgrade
  hint).
- **Grace** is valid only while the effective status is `PAST_DUE`, must end **after now** and **after
  `trialEndsAt`**; otherwise `400 INVALID_GRACE_PERIOD`. Entering `ACTIVE` clears grace.
- **Optimistic lock** conflicts still surface as `409 CONCURRENT_UPDATE` (the service flushes
  explicitly via `saveAndFlush` so the `@Version` check raises `OptimisticLockingFailureException`).

### 27.7 Audit transaction behaviour

`AdminAuditService.record(...)` is `@Transactional(propagation = REQUIRED)` and is the **last**
statement of the mutating method — it joins the caller's transaction and never opens a new one, so a
rolled-back mutation leaves **no** audit row. Details are filtered against an explicit whitelist
(`previousStatus, newStatus, previousTier, newTier, graceEndsAt, suspensionReason, activeMemberLimit,
activeMembers`); credentials/password hashes/JWTs/refresh tokens/internal API keys/WhatsApp secrets can
never be persisted even if a caller passes them. There are no update/delete operations and the audit
resource is GET-only (application-level append-only, **not** DB-level immutability). Attribution:
`applyAdminChange(...)` takes the actor from `SecurityUtils.requireSuperAdmin()` (`actor_type=ADMIN`,
actor id + email — never from the request DTO); `applySystemChange(...)` uses `actor_type=SYSTEM` with
no invented identity.

### 27.8 Actual test results

**`.\mvnw.cmd clean test` → BUILD SUCCESS — Tests run: 164, Failures: 0, Errors: 0, Skipped: 0.**
(Stage 3 correction was 135; Stage 4 adds the new `SubscriptionLifecycleIT` with **29** tests:
135 → 164.)

| Suite | Backend | Result |
|---|---|---|
| `SubscriptionLifecycleIT` (new) | H2 | **29/29 pass** |
| `MemberLimitIT` (existing, unchanged) | H2 | **2/2 pass** |
| `PlatformAdminRecoveryIT` | PostgreSQL Testcontainers | 11/11 pass |
| `PgMigrationIT` (V1→V4) | PostgreSQL Testcontainers | 7/7 pass |
| `PgHibernateValidationIT` | PostgreSQL Testcontainers | 1/1 pass |
| `PlatformAdminBootstrapIT` | PostgreSQL Testcontainers | 12/12 pass |
| all other suites | H2 / unit | pass |

`SubscriptionLifecycleIT` covers: every allowed transition; every disallowed transition ⇒ `409
ILLEGAL_SUBSCRIPTION_TRANSITION`; CANCELLED terminal; suspension reason required / too long / invalid
target; suspension metadata recorded and cleared on reactivation; STARTER↔PRO; downgrade preserves
members/memberships/payments; over-limit add+restore blocked with `409 MEMBER_LIMIT_REACHED` (contract
+ upgrade message) while reads/exports work; valid future grace on `PAST_DUE` succeeds and `ACTIVE`
clears it; expired/conflicting/non-`PAST_DUE` grace rejected; SYSTEM vs ADMIN audit attribution; failed
mutation writes no success audit row; sensitive values never persisted; no update/delete audit
operations; internal flow still works and delegates; suspension keeps the `402 SUBSCRIPTION_SUSPENDED`
contract with reads available; optimistic-lock conflict surfaces.

### 27.9 Deviations and unresolved risks

1. **No `AdminAuditLog` recreation.** Correct per the brief — the Stage 3 entity/table/repository were
   reused; only a read query was added.
2. **`reason` added to the internal DTO.** Required so the internal/system path can supply a suspension
   reason (the schema/entity already had the column). It is optional except when `status=SUSPENDED`.
3. **No Jackson used** for audit JSON. Jackson is not on the compile classpath, so `details` is
   hand-built with escaping (mirrors `PlatformAdminRecovery`).
4. **Optimistic-lock test is deterministic but direct.** A true concurrent-update race is inherently
   non-deterministic over HTTP; the test advances the row `version` via `JdbcTemplate` behind the
   managed entity and asserts the lifecycle flush raises `OptimisticLockingFailureException` (which
   `GlobalExceptionHandler` maps to `409 CONCURRENT_UPDATE`). No production endpoint required changing.
5. **Over-limit capacity is simulated** with a small `active_member_limit` (as `MemberLimitIT` already
   does) instead of creating 100+ members; the real limits remain STARTER 100 / PRO 200.
6. **Admin path exercised via the service directly** (`applyAdminChange`) because the `/api/admin/**`
   controllers/APIs are Stage 5 and were **not** implemented.
7. **No DB-level immutability** for the audit table (application-level append-only only) — consistent
   with §11 and H2 tests.

---

## 28. Stage 4 Independent Review (Review-Only Verification)

> **Review only.** No production code, migration, configuration, test or database record was modified
> while producing this section. Every verdict below cites the concrete implementation location or test
> name that evidences it. Baseline run referenced: `.\mvnw.cmd clean test` → **BUILD SUCCESS, 164/164,
> 0 failures** (29 of those are the new `SubscriptionLifecycleIT`).

### 28.1 Verdict summary

| # | Check | Verdict |
|---|---|---|
| 1 | Subscription mutations centralised (except initial creation) | **PASS** |
| 2 | Allowed/disallowed transitions behave correctly | **NEEDS ATTENTION** |
| 3 | Downgrade preserves members, memberships, payments | **PASS** |
| 4 | Capacity covers additions **and** restorations | **PASS** |
| 5 | Reads/exports available after downgrade | **PASS** |
| 6 | Grace validation and clearing | **PASS** |
| 7 | Audit previous/new values + actor attribution | **NEEDS ATTENTION** |
| 8 | Safe serialization incl. JSON escaping | **PASS** |
| 9 | No credentials/tokens/keys/secrets in audit | **PASS** |
| 10 | Audit + mutation share one transaction | **PASS** |
| 11 | Failed mutation / failed audit write consistency | **PASS** |
| 12 | No application-level audit update/delete | **NEEDS ATTENTION** |
| 13 | Internal updates delegate to the lifecycle service | **PASS** |
| 14 | 402 suspension/grace-expiry + 409 optimistic-lock unchanged | **NEEDS ATTENTION** |
| 15 | PostgreSQL Testcontainers genuinely execute | **PASS** |

No **FAIL** findings. Four **NEEDS ATTENTION** findings are described with the exact correction required;
none were implemented (review-only).

### 28.2 Finding detail

**1. Subscription-mutation centralisation — PASS.**
`grep` over `src/main` for `setSubscriptionStatus|setGraceEndsAt|setSuspensionReason|setSuspendedAt|setTrialEndsAt|applyTier|setActiveMemberLimit` returns writes in exactly two places:
`SubscriptionLifecycleService.apply` (`SubscriptionLifecycleService.java` L150–167, the authoritative
path) and the intentional initial state in `GymService.createGym` (`GymService.java` L138–140 —
`applyTier`, `subscription_status=TRIAL`, `trial_ends_at=+14d`). `Gym` exposes only `applyTier(...)`
(`Gym.java` L69), which sets `tier` **and** `active_member_limit` together — there is no independent
`setTier`/`setActiveMemberLimit`. No other production path (incl. `PlatformAdminRecovery`) touches these
fields.

**2. Transition correctness — NEEDS ATTENTION.**
*Implementation is correct:* `ALLOWED_TRANSITIONS` (`SubscriptionLifecycleService.java` L57–64) matches
the spec table exactly (including `CANCELLED → Set.of()`), and `assertTransitionAllowed` (L184–190)
throws `409 ILLEGAL_SUBSCRIPTION_TRANSITION`. Disallowed paths are covered by
`noTransitionBackToTrial`, `trialCannotSkipStraightToPastDue`, `suspendedCannotMoveToPastDue`,
`cancelledIsTerminal` (which also proves CANCELLED is terminal). **Gap:** §7 mandates "Every allowed
transition succeeds", but four of the ten allowed transitions have no test — `TRIAL→SUSPENDED`,
`PAST_DUE→SUSPENDED`, `PAST_DUE→CANCELLED`, `SUSPENDED→CANCELLED` (covered edges are `TRIAL→ACTIVE`,
`ACTIVE→PAST_DUE`, `PAST_DUE→ACTIVE`, `ACTIVE→SUSPENDED`, `SUSPENDED→ACTIVE`, `ACTIVE→CANCELLED`).
*Correction required:* add one test (e.g. `everyAllowedTransitionSucceeds`) that, from a fresh tenant per
edge, drives each of the ten allowed transitions and asserts `200` plus the resulting `subscriptionStatus`.

**3. Downgrade preservation — PASS.**
The tier branch of `apply` only calls `gym.applyTier(targetTier)` (`SubscriptionLifecycleService.java`
L149–151); no member/membership/payment is deleted, archived or otherwise mutated. Test
`downgradePreservesMembersMembershipsAndPayments` (PRO→STARTER) asserts all three members remain
present, `memberRepository.countByGymIdAndArchivedFalse == 3`, `membershipRepository.count() == 1` and
`paymentRepository.count() == 1`.

**4. Capacity on add and restore — PASS.**
Capacity is enforced by the existing `MemberService.assertCapacity(...)`, called from both
`MemberService.create` (`MemberService.java` L101) and `MemberService.restore` (L178); no capacity logic
was duplicated in the lifecycle service. Tests: `overLimitGymBlocksAddAndRestoreButKeepsReadsAndExports`
(add ⇒ `409 MEMBER_LIMIT_REACHED`; restore ⇒ `409 MEMBER_LIMIT_REACHED`) and
`MemberLimitIT.starterLimitBlocksNewAndRestoredMembers`.

**5. Reads/exports after downgrade — PASS.**
Only writes are gated by `GymService.assertWritable` (`GymService.java` L70–82); reads/export resolve the
gym via `SecurityUtils.requireGymId()` without a writable check. Tests:
`overLimitGymBlocksAddAndRestoreButKeepsReadsAndExports` (`GET /api/members` and `GET /api/members/export`
both `200` while over limit) and `ApiValidationIT.suspendedGymKeepsReadsAndExportButBlocksWrites`.

**6. Grace validation and clearing — PASS.**
`assertGraceAllowed` (`SubscriptionLifecycleService.java` L192–206) rejects any grace unless the effective
status is `PAST_DUE`, unless `grace.isAfter(now)`, and unless `grace.isAfter(trialEndsAt)`. Entering
`ACTIVE` clears `grace_ends_at` (and suspension metadata) at L159–163. Tests:
`validFutureGraceOnPastDueSucceedsThenActiveClearsIt`, `expiredGraceIsRejected`,
`graceOnANonPastDueStatusIsRejected`, `graceBeforeTheTrialEndDateIsRejected`.

**7. Audit previous/new values and actor attribution — NEEDS ATTENTION.**
*Correct for status/tier/suspension:* `statusDetails`/`tierDetails`
(`SubscriptionLifecycleService.java` L208–224) emit `previousStatus/newStatus/graceEndsAt/suspensionReason`
and `previousTier/newTier/activeMemberLimit/activeMembers`; `applySystemChange` uses
`Actor.system()`, `applyAdminChange` derives the actor from `SecurityUtils.requireSuperAdmin()` (never the
payload). Tests: `internalMutationIsAttributedToSystem`, `adminMutationIsAttributedToTheAuthenticatedSuperAdmin`,
`tierChangesAreAuditedAndNeverSilent`, `suspensionRecordsMetadataAndAudit`. **Defect:** a *grace-only*
change on a gym already `PAST_DUE` (e.g. `{"graceEndsAt":"…"}` with `status` omitted, or `status:"PAST_DUE"`)
updates `grace_ends_at` but writes **no** audit row, because audit emission is gated on `statusChanged ||
suspending` (L173) and `tierChanged` (L177). This contradicts §5 "Record every successful administrative
subscription mutation" and §7 "Every successful mutation creates the correct audit record". *Correction
required:* compute `graceChanged = targetGrace != null && !Objects.equals(targetGrace, previousGrace)` and
emit the status/grace audit row when `statusChanged || suspending || graceChanged`.

**8. Safe serialization incl. JSON escaping — PASS.**
`AdminAuditService.escape` (`AdminAuditService.java` L144–164) escapes `"`, `\`, `\n`, `\r`, `\t` and
`\uXXXX` for other control characters; `whitelistedDetails` (L114–142) emits `Number` values unquoted and
everything else quoted+escaped. *Minor note (not a defect):* no test asserts escaping of special
characters — only whitelist behaviour is tested (`sensitiveValuesAreNeverPersistedInAuditDetails`).

**9. No secrets in audit — PASS.**
Only keys in `SAFE_DETAIL_KEYS` (`AdminAuditService.java` L45–49) are written; any other key (or a null
value) is dropped at L123. Test `sensitiveValuesAreNeverPersistedInAuditDetails` submits `password`,
`passwordHash`, `jwt`, `refreshToken`, `internalApiKey`, `whatsappSecret` and asserts the stored `details`
contains none of them or their values.

**10. Audit and mutation share one transaction — PASS.**
`AdminAuditService.record` is `@Transactional(propagation = REQUIRED)` (`AdminAuditService.java` L92) and
is invoked **last** in `SubscriptionLifecycleService.apply` (L172–180). The surrounding
`applySystemChange`/`applyAdminChange` (L92/L102) and `GymService.updateSubscription` (L172) are all
`@Transactional`, so there is no `REQUIRES_NEW` boundary and no separate commit.

**11. Failed mutation / failed audit write consistency — PASS.**
Because the audit write is `REQUIRED` within the same transaction, an audit failure rolls back the
mutation and vice-versa. Test `failedMutationWritesNoSuccessAuditEntry` drives an illegal transition
(⇒ `409`) and asserts `auditLogRepository.findByGymIdOrderByCreatedAtDesc(...)` is empty and the status is
unchanged. *Minor note (not a defect):* no test forces an audit-write failure.

**12. No application-level audit update/delete — NEEDS ATTENTION.**
`AdminAuditLogRepository` declares only finders (`AdminAuditLogRepository.java` L15–19) and
`AdminAuditService` exposes only `record`; there is no controller. **Weakness:** the repository extends
`JpaRepository`, so it *inherits* `deleteById`, `delete`, `deleteAll` and `save` (update), and the test
`auditTrailExposesNoUpdateOrDeleteOperations` inspects only `getDeclaredMethods()` — it would still pass
while inherited mutators exist on the interface (no production code currently calls them). *Correction
required:* either narrow the repository to `Repository<AdminAuditLog, UUID>` declaring only the finders
plus `save`, or extend the guard test to prove no production source references the inherited delete/update
methods and explicitly document the inherited framework API.

**13. Internal delegation — PASS.**
`InternalController.updateSubscription` (`InternalController.java` L63–68) → `GymService.updateSubscription`
(`GymService.java` L172–186) → `subscriptionLifecycleService.applySystemChange(...)`; no direct field
writes remain in `GymService`. Tests: `internalSubscriptionUpdateStillWorksAndReturnsTheGymPayload` and
`internalFlowDelegatesToTheAuthoritativeLifecycleValidation` (CANCELLED→ACTIVE now ⇒ `409
ILLEGAL_SUBSCRIPTION_TRANSITION`, status unchanged — proving the internal path is validated centrally).

**14. 402 suspension/grace-expiry and 409 optimistic-lock — NEEDS ATTENTION.**
`GymService.assertWritable` (`GymService.java` L70–82) is unchanged and still returns `402
SUBSCRIPTION_SUSPENDED` / `402 SUBSCRIPTION_GRACE_EXPIRED`. Suspension 402 is covered by
`suspensionBlocksOwnerWritesWith402WhileReadsRemainAvailable` and
`ApiValidationIT.suspendedGymKeepsReadsAndExportButBlocksWrites`. `GlobalExceptionHandler.handleOptimisticLock`
(`GlobalExceptionHandler.java` L111–115) still maps `OptimisticLockingFailureException` → `409
CONCURRENT_UPDATE`; `optimisticLockConflictsArePreserved` asserts the lifecycle `saveAndFlush` raises
`OptimisticLockingFailureException` (the exception, not the HTTP 409 itself). **Gap:** a `grep` of
`src/test` finds **no** occurrence of `SUBSCRIPTION_GRACE_EXPIRED`, so the grace-expiry 402 path has no
test evidence — the requirement to confirm it is unchanged relies on unchanged code only. *Correction
required:* add a test that sets a `PAST_DUE` gym with a past `graceEndsAt` and asserts a write returns
`402 SUBSCRIPTION_GRACE_EXPIRED` (and that reads/exports remain `200`).

**15. PostgreSQL Testcontainers — PASS.**
`PgMigrationIT` (7 tests) applies V1→V4 on real PostgreSQL and asserts `admin_audit_log` exists plus
`gyms.suspension_reason` / `gyms.suspended_at` columns (`PgMigrationIT.java` L72–74);
`PgHibernateValidationIT` boots the full context with `spring.flyway.enabled=true` +
`ddl-auto=validate` against the migrated schema, which validates the `AdminAuditLog` entity mapping;
`PlatformAdminRecoveryIT` and `PlatformAdminBootstrapIT` also run on real PostgreSQL. All executed with
no skips in the referenced `clean test` run. *Scope note:* runtime lifecycle/audit behaviour is exercised
on H2; PostgreSQL covers schema/migration/entity-validation concerns.

### 28.3 Conclusions

- Requirement coverage is strong and evidence-backed; **no FAIL** findings.
- Two behavioural gaps require a correction before Stage 5: the **grace-only audit omission** (Finding 7)
  and the **missing grace-expiry 402 test** (Finding 14).
- Two hardening gaps: **incomplete allowed-transition test coverage** (Finding 2) and the **audit
  repository's inherited CRUD mutators / weak guard test** (Finding 12).
- No production code, migrations, configuration, tests or data were changed during this review. Stage 5
  has not been started.

---

## 29. Stage 4 Remediation (Four Review Findings)

> **Scope.** Implements corrections for exactly the four **NEEDS ATTENTION** findings in §28 (no FAIL
> findings). Stage 5 is **not** started. Boundaries respected: Stages 1–3 and the Stage 3 security
> correction untouched; the completed Stage 4 architecture preserved; V1–V4 migrations unchanged; no
> admin controllers or frontend; no payment collection; no unrelated refactoring; existing security,
> tenant isolation, validation and audit requirements not weakened.
>
> **Result of `.\mvnw.cmd clean test`:** **BUILD SUCCESS — Tests run: 172, Failures: 0, Errors: 0,
> Skipped: 0.** PostgreSQL Testcontainers genuinely executed (`postgres:17-alpine`, database version
> 17.12). `SubscriptionLifecycleIT` grew from 29 to **37** tests.

### 29.1 Finding 1 — Grace-only subscription changes must be audited

- **Original issue (§28 Finding 7).** A *grace-only* change on a gym already `PAST_DUE` (change carrying
  `graceEndsAt` but no status change and no tier change) mutated `grace_ends_at` yet wrote **no** audit
  row, because audit emission was gated only on `statusChanged || suspending` and `tierChanged`. This
  contradicted the requirement that every successful administrative subscription mutation be recorded.
- **Exact correction.**
  - Capture the previous value: `Instant previousGrace = gym.getGraceEndsAt();` before any mutation.
  - Compute `boolean graceChanged = targetGrace != null && !Objects.equals(targetGrace, previousGrace);`
    (value comparison, not presence) — so a re-send of the identical value produces **no** redundant row.
  - Widen the status/grace audit condition to `if (statusChanged || suspending || graceChanged) { … }`.
  - `statusDetails(...)` now takes the previous grace and records both `previousGraceEndsAt` and the new
    `graceEndsAt` (both via `Gym`), alongside the existing `previousStatus/newStatus/suspensionReason`.
  - `AdminAuditService.SAFE_DETAIL_KEYS` gained `"previousGraceEndsAt"`, so the value passes the explicit
    safe-details whitelist (no change to `record`, escape, or truncation behaviour).
  - Audit is still written **last**, in the **same** transaction (Propagation.REQUIRED) via
    `AdminAuditService.record` — rollback semantics unchanged.
- **Files / methods changed.**
  - [SubscriptionLifecycleService.java](file:///c:/Users/avika/Downloads/backend/backend/src/main/java/com/gymflow/backend/service/SubscriptionLifecycleService.java) — `apply(...)` (previous-grace capture, `graceChanged`, audit condition L178) and `statusDetails(...)` (L213–222); added `import java.util.Objects;`.
  - [AdminAuditService.java](file:///c:/Users/avika/Downloads/backend/backend/src/main/java/com/gymflow/backend/service/AdminAuditService.java) — `SAFE_DETAIL_KEYS` (L45–49).
- **Tests added/updated** ([SubscriptionLifecycleIT.java](file:///c:/Users/avika/Downloads/backend/backend/src/test/java/com/gymflow/backend/SubscriptionLifecycleIT.java)):
  - `graceOnlyChangeOnPastDueIsAuditedWithPreviousAndNewGrace` — two sequential `PAST_DUE` grace updates;
    asserts two audit rows and that the latest details contain `previousGraceEndsAt` (first value) and
    `graceEndsAt` (second value) with `previousStatus`/`newStatus` both `PAST_DUE`.
  - `unchangedGraceValueCreatesNoAdditionalAuditRow` — re-sending the same grace value leaves exactly
    one audit row.
  - `graceChangeRollsBackWithItsAuditRow` — opts out of the shared test transaction
    (`@Transactional(propagation = NOT_SUPPORTED)`), commits a baseline gym, runs the mutation in a
    `TransactionTemplate`, forces `setRollbackOnly()`, then asserts via `JdbcTemplate` that the audit row
    did **not** survive and the original `grace_ends_at` is unchanged.
- **Actual test result.** `SubscriptionLifecycleIT`: 37 tests, 0 failures, 0 errors.

### 29.2 Finding 2 — Strengthen application-level audit append-only protection

- **Original issue (§28 Finding 12).** `AdminAuditLogRepository` extended `JpaRepository`, so the Spring
  Data proxy exposed inherited `save`(update), `delete`, `deleteById`, `deleteAll` etc., even though
  finders were the only declared methods. The guard test inspected `getDeclaredMethods()` only, so it
  would keep passing while inherited mutators remained reachable.
- **Exact correction.**
  - Narrowed the interface to the minimal Spring Data marker `Repository<AdminAuditLog, UUID>`
    (removed the `JpaRepository` import). No entity or table change; V3 untouched.
  - Declared only the required persistence and read methods explicitly: `<S extends AdminAuditLog> S
    save(S entity)` and the three existing finders (`findByActionOrderByCreatedAtDesc`,
    `findByActionAndActorEmailIgnoreCase`, `findByGymIdOrderByCreatedAtDesc`). No `delete*`/`update*`
    methods exist on the type at all.
  - Audit-writing behaviour (`AdminAuditService.record`) and the existing history read queries are
    unchanged and still compile/run against `save` + the three finders.
  - Documented explicitly in Javadoc that protection is **application-level append-only**, and that there
    is **no** database-level immutability (no trigger/permission) — no such claim is made anywhere.
- **Production caller survey.** `grep` over `src/main` for `AdminAuditLog` / `admin_audit_log` /
  `auditLogRepository.(delete|deleteAll|update)` finds callers only in `AdminAuditService` (insert via
  `save`) and `PlatformAdminRecovery` (insert via `save`, L190). **No** production update/delete path
  exists; the narrowing compiles cleanly, which independently proves no production caller used an
  inherited mutator.
- **Files / methods changed.**
  - [AdminAuditLogRepository.java](file:///c:/Users/avika/Downloads/backend/backend/src/main/java/com/gymflow/backend/repository/AdminAuditLogRepository.java) — interface now `extends Repository<AdminAuditLog, UUID>` with only `save` + three finders.
- **Tests added/updated.** `auditTrailExposesNoUpdateOrDeleteOperations` strengthened to assert:
  `JpaRepository.class.isAssignableFrom(AdminAuditLogRepository.class) == false`,
  `CrudRepository.class.isAssignableFrom(AdminAuditLogRepository.class) == false`, the repository
  declares no method whose name starts with `delete`/`update`, and `AdminAuditService` declares no
  mutating method.
- **Actual test result.** `SubscriptionLifecycleIT`: 37 tests, 0 failures, 0 errors.

### 29.3 Finding 3 — Complete allowed-transition test coverage

- **Original issue (§28 Finding 2).** Four of the ten allowed transitions had no test:
  `TRIAL→SUSPENDED`, `PAST_DUE→SUSPENDED`, `PAST_DUE→CANCELLED`, `SUSPENDED→CANCELLED`.
- **Exact correction.** No transition-rule change was required (the `ALLOWED_TRANSITIONS` table was
  already correct and unchanged). Added explicit tests so all ten allowed transitions are covered.
- **Files / methods changed.** Tests only — no production change.
- **Tests added** (each seeds the source status, PATCHes the target status, asserts `200` and the
  resulting `$.subscriptionStatus`): `trialToSuspendedSucceeds`, `pastDueToSuspendedSucceeds`,
  `pastDueToCancelledSucceeds`, `suspendedToCancelledSucceeds`. Together with the pre-existing
  `TRIAL→ACTIVE`, `ACTIVE→PAST_DUE`, `PAST_DUE→ACTIVE`, `ACTIVE→SUSPENDED`, `SUSPENDED→ACTIVE`,
  `ACTIVE→CANCELLED` tests this covers **all ten** allowed transitions.
- **Actual test result.** `SubscriptionLifecycleIT`: 37 tests, 0 failures, 0 errors.

### 29.4 Finding 4 — Verify grace-expiry HTTP 402 behaviour

- **Original issue (§28 Finding 14).** The grace-expiry `402 SUBSCRIPTION_GRACE_EXPIRED` path had no
  test evidence (`grep` of `src/test` found no occurrence of the code), and the optimistic-lock test
  asserted only the underlying `OptimisticLockingFailureException`, not the HTTP status.
- **Exact correction.** No production change (the contract was already correct in
  `GymService.assertWritable` and `GlobalExceptionHandler`). Added HTTP-level integration tests.
- **Files / methods changed.** Tests only — no production change.
- **Tests added/updated:**
  - `graceExpiryBlocksWritesWith402WhileSuspensionKeepsItsOwnCode` — creates a `PAST_DUE` gym with
    `graceEndsAt` in the **past**, performs a write (`POST /api/members`) and asserts HTTP **402** with
    code `SUBSCRIPTION_GRACE_EXPIRED`; then a `SUSPENDED` gym write asserts HTTP **402** with
    `SUBSCRIPTION_SUSPENDED`.
  - `optimisticLockConflictsSurfaceAsHttp409ConcurrentUpdate` — advances the gym's `version` behind the
    managed entity via `JdbcTemplate`, then PATCHes and asserts the actual HTTP **409** response with
    code `CONCURRENT_UPDATE` (rather than only the exception).
- **Actual test result.** `SubscriptionLifecycleIT`: 37 tests, 0 failures, 0 errors.

### 29.5 Verification

- Command run: `.\mvnw.cmd clean test`.
- **Totals:** **Tests run: 172, Failures: 0, Errors: 0, Skipped: 0 — BUILD SUCCESS.** (One transient
  nanosecond-vs-microsecond precision assertion in the new rollback test surfaced on a first full run and
  was fixed by truncating the test instant to `ChronoUnit.MICROS` to match H2's microsecond column
  precision; the corrected run is fully green.)
- Per-class counts (all zero failures/errors/skips): ApiValidationIT 7, AuthFlowIT 6,
  BackendApplicationTests 1, CsvImportIT 6, DashboardIT 2, MemberLimitIT 2, MembershipDateCalculatorTest
  14, MembershipEngineIT 7, NotificationWalletIT 6, PaymentEngineIT 6, PaymentSyncIT 6,
  PgHibernateValidationIT 1, PgMigrationIT 7, PlatformAdminBootstrapIT 12, PlatformAdminBootstrapStartupIT
  3, PlatformAdminProfileGatingIT 3, PlatformAdminRecoveryIT 11, AdminAccessGuardTest 9, AuthServiceTest
  7, NotificationServiceTest 1, **SubscriptionLifecycleIT 37**, SuperAdminSecurityIT 15, TenantIsolationIT 3.
- **PostgreSQL Testcontainers genuinely execute:** the log shows `tc.postgres:17-alpine : Creating
  container for image: postgres:17-alpine` and `Container postgres:17-alpine started` plus
  `Database version: 17.12` for `PgHibernateValidationIT`, `PgMigrationIT`, `PlatformAdminBootstrapIT`,
  `PlatformAdminBootstrapStartupIT` and `PlatformAdminRecoveryIT` — no skips. Runtime lifecycle/audit
  behaviour continues to be exercised on H2; PostgreSQL covers migration/schema/entity-validation.

### 29.6 Remaining limitations / unresolved risks

- Audit protection remains **application-level** append-only (no DB trigger/permission); a direct DB
  client could still mutate rows. This is the intended, documented boundary — no DB-level claim is made.
- Runtime subscription/audit behaviour is tested on H2; only schema/migration/entity-mapping concerns are
  validated against PostgreSQL.
- The optimistic-lock test is deterministic by advancing `version` directly behind the managed entity
  (a true concurrent race over HTTP is inherently non-deterministic); it now asserts the real HTTP 409.
- No `delete`/`update` audit path exists in production callers, but the type no longer exposes one,
  so this is enforced at compile/lookup time rather than by convention.

---

## 30. Stage 4 Audit Safety Check (Two Remaining Details)

> **Scope.** Investigates the two remaining implementation details raised before Stage 5 approval and
> applies only the corrections justified by genuine defects. Stage 5 not started. Boundaries respected:
> V1–V4 untouched; no production DB access; subscription transition rules unchanged; no unrelated
> refactoring. `InternalDtos.UpdateSubscriptionRequest` was **not** changed.
>
> **Result of `.\mvnw.cmd clean test`:** **BUILD SUCCESS — Tests run: 173, Failures: 0, Errors: 0,
> Skipped: 0.** PostgreSQL Testcontainers genuinely executed (`postgres:17-alpine`, database version
> 17.12). `SubscriptionLifecycleIT` grew from 37 to **38** tests.

### 30.1 Check 1 — Grace-period clearing audit coverage

- **Question.** Does `SubscriptionLifecycleService.apply()` distinguish (a) grace omitted, (b) grace
  explicitly `null`, (c) grace changed to another date?
- **Findings (inspected, not assumed).**
  - At the API boundary, `InternalDtos.UpdateSubscriptionRequest.graceEndsAt` is a plain
    `java.time.Instant` ([InternalDtos.java](file:///c:/Users/avika/Downloads/backend/backend/src/main/java/com/gymflow/backend/web/dto/InternalDtos.java) L66–74). Jackson deserialises **both** an
    omitted field and an explicit `"graceEndsAt": null` to `null` — the layers do **not** and cannot
    distinguish (a) from (b). `null` means "not provided".
  - In `apply()`, `targetGrace = change.graceEndsAt()`
    ([SubscriptionLifecycleService.java](file:///c:/Users/avika/Downloads/backend/backend/src/main/java/com/gymflow/backend/service/SubscriptionLifecycleService.java) L143). Validation runs only when
    `targetGrace != null` (L144–146); a `null` is a no-op (grace untouched, no audit). A **changed**
    date satisfies `graceChanged = targetGrace != null && !Objects.equals(targetGrace, previousGrace)`
    (L149) and is audited with `previousGraceEndsAt` + new `graceEndsAt` (§29 Finding 1).
  - **Explicit clearing while staying `PAST_DUE` is not a supported operation.** There is no tri-state
    or "clear" flag, so an explicit `null` is treated exactly as "not provided" (grace preserved).
    Introducing distinct clear semantics would be an unnecessary API-contract change, so none was added.
  - **Transitioning to `ACTIVE` clears grace and is audited.** When the target status is `ACTIVE`,
    `statusChanged` is true, `gym.setGraceEndsAt(null)` runs (L164–169), and the audit row records
    `previousStatus`, `newStatus=ACTIVE` and `previousGraceEndsAt` (the prior value); the cleared value
    is represented by `newStatus=ACTIVE` (a null `graceEndsAt` is intentionally dropped by the
    whitelist).
- **Verdict: no production defect; no code change.** The omitted/`null`/changed behaviours are correct
  and safe.
- **Files / methods changed.** None (production).
- **Tests updated/added** ([SubscriptionLifecycleIT.java](file:///c:/Users/avika/Downloads/backend/backend/src/test/java/com/gymflow/backend/SubscriptionLifecycleIT.java)):
  - `validFutureGraceOnPastDueSucceedsThenActiveClearsIt` — now also asserts the `ACTIVE` audit row
    contains `previousStatus=PAST_DUE`, `newStatus=ACTIVE` and `previousGraceEndsAt=<prior grace>`.
  - `explicitNullOrOmittedGraceIsTreatedAsNotProvidedAndPreservesExistingGrace` (new) — with an existing
    grace, both `"graceEndsAt": null` and an omitted grace leave the stored grace unchanged and write no
    extra audit row (exactly one row total).
- **Actual test result.** `SubscriptionLifecycleIT`: 38 tests, 0 failures, 0 errors.

### 30.2 Check 2 — Audit repository insert-only behaviour

- **Question.** Can any application caller update an existing audit record through `save()`?
- **Finding: yes — genuine (latent) defect.** `AdminAuditLog` has an assigned identifier — `@Id` with
  **no** `@GeneratedValue`, id set to `UUID.randomUUID()` by the writers
  ([AdminAuditLog.java](file:///c:/Users/avika/Downloads/backend/backend/src/main/java/com/gymflow/backend/domain/AdminAuditLog.java) L37–39). Spring Data's `SimpleJpaRepository.save` routes a
  **non-new** entity (non-null id) to `EntityManager.merge()`, which can **update** an existing row.
  No current caller reuses an id, but the previous `save` signature left an update path reachable.
- **Exact correction (smallest appropriate).**
  - [AdminAuditLogRepository.java](file:///c:/Users/avika/Downloads/backend/backend/src/main/java/com/gymflow/backend/repository/AdminAuditLogRepository.java) is now **read-only**: the `save` method was
    removed; only the `Repository<AdminAuditLog, UUID>` marker and the three existing finders
    (`findByActionOrderByCreatedAtDesc`, `findByActionAndActorEmailIgnoreCase`,
    `findByGymIdOrderByCreatedAtDesc`) remain. There is now no write method to call at all.
  - [AdminAuditService.java](file:///c:/Users/avika/Downloads/backend/backend/src/main/java/com/gymflow/backend/service/AdminAuditService.java) — `record(...)` inserts with
    `entityManager.persist(entry)` instead of `auditLogRepository.save(entry)`; the constructor injects
    `EntityManager` (shared proxy) instead of the repository. `record` remains
    `@Transactional(propagation = REQUIRED)`, so the insert still joins the caller's transaction.
  - [PlatformAdminRecovery.java](file:///c:/Users/avika/Downloads/backend/backend/src/main/java/com/gymflow/backend/config/PlatformAdminRecovery.java) — `audit(...)` inserts with
    `entityManager.persist(entry)`; the constructor field/parameter changed from
    `AdminAuditLogRepository` to `EntityManager`. The audit row is still written inside the recovery's
    `TransactionTemplate`.
  - [PlatformAdminRecoveryIT.java](file:///c:/Users/avika/Downloads/backend/backend/src/test/java/com/gymflow/backend/PlatformAdminRecoveryIT.java) — the manual constructor call now passes the autowired
    `EntityManager`; assertions unchanged.
- **Why `persist` guarantees insert-only.** `persist` on an entity whose id already exists fails
  (`EntityExistsException` / constraint violation) instead of coalescing into an update, so no
  application path can mutate existing audit history. Same-transaction behaviour is preserved.
- **Production caller survey.** `grep` over `src/main` finds audit writes only in `AdminAuditService`
  and `PlatformAdminRecovery`, both now via `persist`; and no `save`/`delete`/`update` method exists on
  `AdminAuditLogRepository`.
- **Tests updated.** `auditTrailExposesNoUpdateOrDeleteOperations` now also rejects any `save*` method on
  the repository (in addition to `delete*`/`update*`, the `JpaRepository`/`CrudRepository` checks, and
  the `AdminAuditService` mutating-method check).
- **Not claimed.** This is **application-level** append-only protection. No database-level immutability
  (trigger/permission) is installed or claimed.
- **Actual test result.** `SubscriptionLifecycleIT`: 38 tests, 0 failures, 0 errors;
  `PlatformAdminRecoveryIT`: 11 tests, 0 failures, 0 errors.

### 30.3 Verification

- Command run: `.\mvnw.cmd clean test`.
- **Totals:** **Tests run: 173, Failures: 0, Errors: 0, Skipped: 0 — BUILD SUCCESS.**
- Per-class counts (all zero failures/errors/skips): ApiValidationIT 7, AuthFlowIT 6,
  BackendApplicationTests 1, CsvImportIT 6, DashboardIT 2, MemberLimitIT 2, MembershipDateCalculatorTest
  14, MembershipEngineIT 7, NotificationWalletIT 6, PaymentEngineIT 6, PaymentSyncIT 6,
  PgHibernateValidationIT 1, PgMigrationIT 7, PlatformAdminBootstrapIT 12, PlatformAdminBootstrapStartupIT
  3, PlatformAdminProfileGatingIT 3, PlatformAdminRecoveryIT 11, AdminAccessGuardTest 9, AuthServiceTest
  7, NotificationServiceTest 1, **SubscriptionLifecycleIT 38**, SuperAdminSecurityIT 15, TenantIsolationIT 3.
- **PostgreSQL Testcontainers genuinely execute:** log shows `Container postgres:17-alpine started` and
  `Database version: 17.12` for `PgHibernateValidationIT`, `PgMigrationIT`, `PlatformAdminBootstrapIT`,
  `PlatformAdminBootstrapStartupIT` and `PlatformAdminRecoveryIT` — no skips. Runtime lifecycle/audit
  behaviour is exercised on H2; PostgreSQL covers migration/schema/entity-mapping (including the
  `admin_audit_log` write via `persist`).

### 30.4 Boundaries / limitations

- Audit protection remains **application-level** append-only; a direct DB client could still mutate
  rows. No DB-level immutability is claimed.
- Explicit grace **clearing** while staying `PAST_DUE` is intentionally unsupported; clearing is
  expressed by transitioning to a status with no grace period (`ACTIVE`/`SUSPENDED`/`CANCELLED`), which
  is audited. No API contract change was introduced.
- No existing audit tests were weakened; the guard test was strengthened.

---

## 31. Stage 4 Final Audit Detail Verification (PAST_DUE → ACTIVE)

> **Read-only review.** No production code, test, migration, configuration or database record was
> modified; only this documentation section was added. Do not fix any gap here (per instructions).

**Result: NEEDS ATTENTION.** The subscription mutation correctly clears the grace period and the audit
row correctly records `previousStatus`, `newStatus` and `previousGraceEndsAt`, but the **expected
explicit-null new grace value (`newGraceEndsAt`) is neither persisted nor asserted**.

### 31.1 Exact code path (PAST_DUE → ACTIVE with a non-null previous grace)

[SubscriptionLifecycleService.apply()](file:///c:/Users/avika/Downloads/backend/backend/src/main/java/com/gymflow/backend/service/SubscriptionLifecycleService.java#L142-L186) — for a `PAST_DUE` gym whose `graceEndsAt` is non-null, a
request `{"status":"ACTIVE"}`:

- L142 `effectiveStatus = ACTIVE`; L143 `targetGrace = null` (no grace in the request → no validation).
- L158–160 sets status `ACTIVE`; L164–168 (branch `targetStatus == ACTIVE`) clears
  `suspensionReason`, `suspendedAt` and **`gym.setGraceEndsAt(null)`** — the grace date is cleared on
  the entity.
- L175 `gymRepository.saveAndFlush(gym)` (so the `@Version` optimistic-lock check surfaces).
- L178 `statusChanged` is true → L179–180
  `adminAuditService.record(actor, gym, ACTION_STATUS_CHANGED, reason, statusDetails(PAST_DUE, ACTIVE, previousGrace, gym))`.

### 31.2 What the persisted audit row actually contains

[statusDetails()](file:///c:/Users/avika/Downloads/backend/backend/src/main/java/com/gymflow/backend/service/SubscriptionLifecycleService.java#L213-L222) builds a `LinkedHashMap`:

- `previousStatus` = `"PAST_DUE"` (L216)
- `newStatus` = `"ACTIVE"` (L217)
- `previousGraceEndsAt` = `previousGrace.toString()` = the actual previous grace date (L218)
- `graceEndsAt` = `gym.getGraceEndsAt() == null ? null : …` = **null** (L219) — note the key is
  `graceEndsAt`, **not** `newGraceEndsAt`
- `suspensionReason` = null (L220)

[AdminAuditService.record()](file:///c:/Users/avika/Downloads/backend/backend/src/main/java/com/gymflow/backend/service/AdminAuditService.java#L92-L107) then calls
[whitelistedDetails()](file:///c:/Users/avika/Downloads/backend/backend/src/main/java/com/gymflow/backend/service/AdminAuditService.java#L116-L144):

- The whitelist `SAFE_DETAIL_KEYS` (L45–49) contains `previousGraceEndsAt` and `graceEndsAt`; there is
  **no `newGraceEndsAt` key**.
- L125 `if (!SAFE_DETAIL_KEYS.contains(key) || value == null) continue;` — **null values are silently
  dropped** (the field is omitted, not written as `null`).

So the persisted `details` string for this transition is:
`{"previousStatus":"PAST_DUE","newStatus":"ACTIVE","previousGraceEndsAt":"<previous grace>"}` — it
contains **no** `newGraceEndsAt` and **no** `"graceEndsAt":null`.

### 31.3 Required-value check

| Audit detail | Expected | Persisted? |
|---|---|---|
| `previousStatus` | `PAST_DUE` | **Yes** (statusDetails L216) |
| `newStatus` | `ACTIVE` | **Yes** (statusDetails L217) |
| `previousGraceEndsAt` | actual previous grace date | **Yes** (statusDetails L218, whitelisted) |
| `newGraceEndsAt` | explicit `null` | **No** — key is `graceEndsAt` (not `newGraceEndsAt`) and nulls are dropped (whitelistedDetails L125) |

### 31.4 Secondary checks

1. **Grace cleared on the entity — PASS.** `gym.setGraceEndsAt(null)`
   ([SubscriptionLifecycleService.java](file:///c:/Users/avika/Downloads/backend/backend/src/main/java/com/gymflow/backend/service/SubscriptionLifecycleService.java#L168) L168); asserted by the test at
   [SubscriptionLifecycleIT.java](file:///c:/Users/avika/Downloads/backend/backend/src/test/java/com/gymflow/backend/SubscriptionLifecycleIT.java#L382) L382 (`getGraceEndsAt()` is null).
2. **Same transaction — PASS.** `record(...)` is `@Transactional(propagation = REQUIRED)`
   ([AdminAuditService.java](file:///c:/Users/avika/Downloads/backend/backend/src/main/java/com/gymflow/backend/service/AdminAuditService.java#L92) L92) and is the last statement of the mutating method; the row is
   inserted with `entityManager.persist(...)` (L106), joining the caller's transaction (no
   `REQUIRES_NEW`).
3. **Serializer preserves an explicit null — FAIL.** `whitelistedDetails` (L125) drops any entry whose
   value is `null`, so no `null` field is ever serialized. The key is also `graceEndsAt`, not
   `newGraceEndsAt`.
4. **Test checks the persisted record — PARTIALLY PASS.** `validFutureGraceOnPastDueSucceedsThenActiveClearsIt`
   ([SubscriptionLifecycleIT.java](file:///c:/Users/avika/Downloads/backend/backend/src/test/java/com/gymflow/backend/SubscriptionLifecycleIT.java#L368-L392) L368–392) reads via the repository query
   `auditLogRepository.findByGymIdOrderByCreatedAtDesc(...)` (L386–387). That is a persistence-layer
   read (Hibernate auto-flushes the pending insert before the select), so `getDetails()` reflects the
   persisted `details` column — but the test does **not** assert the new-grace/null value.
5. **No sensitive information — PASS.** `details` is restricted to `SAFE_DETAIL_KEYS`
   (status/grace/tier/counts only, [AdminAuditService.java](file:///c:/Users/avika/Downloads/backend/backend/src/main/java/com/gymflow/backend/service/AdminAuditService.java#L45-L49) L45–49); actor attribution stores only
   `actor_email` and an internal `actor_user_id`. No credentials, tokens, API keys or password material
   are introduced.

### 31.5 Classification: NEEDS ATTENTION

The implementation is behaviourally correct (grace is cleared in the same transaction and the previous
grace date plus the new status are persisted), but the required **`newGraceEndsAt` explicit `null`** is
missing from the persisted record and unverified by the test — i.e. "the implementation appears correct,
but persisted audit evidence or an assertion is missing."

**Exact missing assertion** (the test does not prove all four expected audit values):

```java
assertThat(active.getDetails()).contains("\"newGraceEndsAt\":null");
```

This assertion **cannot pass as-is** today, because (a) the new-grace key is named `graceEndsAt` rather
than `newGraceEndsAt`, and (b) `whitelistedDetails` (L125) drops null values so no `null` field is
emitted. Reconciling this would require either renaming the key to `newGraceEndsAt` and allowing an
explicit `null`, or accepting `newStatus=ACTIVE` as the (implicit) record of clearing. Not changed in
this read-only review.

**Test names / methods inspected.** `validFutureGraceOnPastDueSucceedsThenActiveClearsIt` (test);
`SubscriptionLifecycleService.apply`, `SubscriptionLifecycleService.statusDetails`,
`AdminAuditService.record`, `AdminAuditService.whitelistedDetails` (production methods);
`AdminAuditLog`, `AdminAuditLogRepository` (types). No code was modified. Last verified full run:
173 tests / 0 failures / 0 errors / 0 skipped (BUILD SUCCESS), PostgreSQL Testcontainers executed.
→ Corrected in §32.

---

## 32. Stage 4 Audit Correction — Explicit Grace Clearing (PAST_DUE → ACTIVE)

> Implements exactly the single audit defect from §31. No API-contract change, no tri-state request
> field, no V1–V4 change, no Stage 5, no unrelated refactoring. All prior stages and existing tests
> preserved.

**Result: PASS** — the persisted audit JSON now explicitly records `newGraceEndsAt: null` for a
`PAST_DUE → ACTIVE` transition (with the previous grace date), verified against the persisted column.

### 32.1 Changes

1. **Audit key corrected** — [SubscriptionLifecycleService.statusDetails()](file:///c:/Users/avika/Downloads/backend/backend/src/main/java/com/gymflow/backend/service/SubscriptionLifecycleService.java#L213-L222)
   (L219): `details.put("graceEndsAt", …)` → `details.put("newGraceEndsAt", …)`. The subscription audit
   row now carries `previousGraceEndsAt` and **`newGraceEndsAt`** (not `graceEndsAt`).

2. **Explicit-null preservation (whitelist kept)** — [AdminAuditService.java](file:///c:/Users/avika/Downloads/backend/backend/src/main/java/com/gymflow/backend/service/AdminAuditService.java):
   - `SAFE_DETAIL_KEYS` (L45–49): `"graceEndsAt"` → `"newGraceEndsAt"`. The whitelist is unchanged in
     size/shape and no sensitive key was added.
   - New `NULLABLE_DETAIL_KEYS = Set.of("previousGraceEndsAt", "newGraceEndsAt")` (L51–59): the only
     approved keys allowed to record a JSON `null`.
   - `whitelistedDetails()` (L132–156): the guard is split so that (a) any key **not** in
     `SAFE_DETAIL_KEYS` is still dropped, and (b) a `null` value is dropped **unless** the key is in
     `NULLABLE_DETAIL_KEYS`. A `null` is emitted as the JSON literal `null` (not the string `"null"`);
     non-null values keep the existing Number/string + `escape(...)` handling, so escaping is unchanged.
   This distinguishes an intentionally recorded null (key present, value null, key approved) from an
   absent/unapproved field, and never pads unrelated records with incidental nulls.

### 32.2 Resulting behaviour

For a `PAST_DUE → ACTIVE` transition with `graceEndsAt = G`, the persisted `details` column is now:

```json
{"previousStatus":"PAST_DUE","newStatus":"ACTIVE","previousGraceEndsAt":"<G>","newGraceEndsAt":null}
```

Unrelated audit records are unchanged: `suspensionReason` and other non-nullable approved keys still
drop null values, and all non-approved keys (including any secret keys) are still discarded.

### 32.3 Tests added / updated

- **`validFutureGraceOnPastDueSucceedsThenActiveClearsIt`**
  ([SubscriptionLifecycleIT.java](file:///c:/Users/avika/Downloads/backend/backend/src/test/java/com/gymflow/backend/SubscriptionLifecycleIT.java#L368-L404)) — extended to assert:
  - `gymRepository.findById(...).getGraceEndsAt()` is `null` (grace cleared on the entity);
  - the repository-read record `active.getDetails()` contains all four values:
    `"previousStatus":"PAST_DUE"`, `"newStatus":"ACTIVE"`, `"previousGraceEndsAt":"<G>"`,
    `"newGraceEndsAt":null`;
  - the **raw persisted column** read via `JdbcTemplate`
    (`select details from admin_audit_log where gym_id = ? and details like '%"newStatus":"ACTIVE"%'`)
    contains `"previousGraceEndsAt":"<G>"` and `"newGraceEndsAt":null` — i.e. the check is on persisted
    JSON, not only an in-memory map.
- **`graceOnlyChangeOnPastDueIsAuditedWithPreviousAndNewGrace`** — assertion key updated from
  `graceEndsAt` to `newGraceEndsAt` (the value assertion itself is unchanged).
- No test was deleted or weakened; `sensitiveValuesAreNeverPersistedInAuditDetails` still passes,
  confirming no sensitive field is introduced.

### 32.4 Verification

- Command run: `.\mvnw.cmd clean test`.
- **Tests run: 173, Failures: 0, Errors: 0, Skipped: 0 — BUILD SUCCESS.**
- `SubscriptionLifecycleIT` 38, `PlatformAdminRecoveryIT` 11 (all green).
- PostgreSQL Testcontainers genuinely executed: `postgres:17-alpine` containers started,
  `Database version: 17.12` (e.g. `PgMigrationIT`, `PgHibernateValidationIT`, `PlatformAdminBootstrapIT`,
  `PlatformAdminBootstrapStartupIT`, `PlatformAdminRecoveryIT`); no skips.

### 32.5 Limitations

- Protection remains application-level append-only; no database-level immutability is claimed.
- The explicit-null behaviour is limited to the two approved grace keys (`NULLABLE_DETAIL_KEYS`);
  extending it to other keys requires adding them to that set deliberately.

---

## 33. Stage 5 Implementation Report — Super Admin Backend and Database

> **Scope:** backend + database **only**. No React/TypeScript/CSS, no dashboard pages, no frontend
> routing or API integration, no frontend build config, no Stage 6, no V1–V4 change, no production
> database or deployment change. Frontend is out of scope; the Super Admin frontend is to be built
> separately against the delivered APIs (see §33.10).

**Result: PASS** — all eleven approved Stage 5 admin endpoints are implemented, secured by the
existing `SUPER_ADMIN` chain + `AdminAccessGuard`, delegate subscription mutations to the existing
`SubscriptionLifecycleService`, and audit every successful mutation via `AdminAuditService`.
**No database migration was required** (V3 already provides everything). Full suite green.

### 33.1 Inspection outcome, before changes (§2)

Reviewed the plan's §13 endpoint table, §14/§15 file lists and §19 step 5, then the existing admin
security infrastructure (`SecurityConfig` admin chain, `AdminAccessGuard`, `AuthService`,
`JwtService`), `SubscriptionLifecycleService`, `AdminAuditService`, `AdminAuditLog` + repository,
the Gym/User/Membership/Notification/Wallet entities and their repositories, existing controllers
and DTO conventions (`web/dto` records, Bean Validation, `ApiException` + `GlobalExceptionHandler`,
`PageResponse`), the V1–V4 migrations, and the existing `docs/API_CONTRACT.md` conventions.

**Already present and reused (not recreated):**

| Capability | Existing artifact |
|---|---|
| Admin security chain (`/api/admin/**`, `hasRole("SUPER_ADMIN")`) | `security/SecurityConfig.java` (chain `@Order(2)`) |
| Active-admin / role / token-version (fail-closed) guard | `security/AdminAccessGuard.java` |
| Token version revocation on recovery/deactivation | `AppUser.adminTokenVersion`, `AppUserRepository.revokeAdminAccessTokens`, `JwtService` `atv` claim |
| Central subscription transitions + all validations | `service/SubscriptionLifecycleService.java` (`applyAdminChange`) |
| Audit write (whitelist, escaping, explicit-null grace keys) | `service/AdminAuditService.java` |
| Audit entity + repository + table | `domain/AdminAuditLog.java`, `repository/AdminAuditLogRepository.java`, `V3` |
| Suspension fields | `Gym.suspensionReason`, `Gym.suspendedAt` |
| Refresh-token revoke-all | `RefreshTokenRepository.revokeAllForUser` |
| Per-gym notification listing | `NotificationService.listForGym` |
| Paged envelope / error envelope | `web/dto/PageResponse`, `GlobalExceptionHandler` |

**Missing → implemented in Stage 5:** the eleven `AdminController` endpoints, the `AdminDtos`
request/response records, and the four admin backend services (read + mutation).

**Endpoints deliberately NOT added:** `GET /api/admin/ping` remains **unmapped (404)** so the
existing `SuperAdminSecurityIT` assertions stay valid.

### 33.2 Files created

| File | Purpose |
|---|---|
| [web/AdminController.java](file:///c:/Users/avika/Downloads/backend/backend/src/main/java/com/gymflow/backend/web/AdminController.java) | Maps exactly the 11 approved `/api/admin/**` endpoints |
| [web/dto/AdminDtos.java](file:///c:/Users/avika/Downloads/backend/backend/src/main/java/com/gymflow/backend/web/dto/AdminDtos.java) | Admin request/response records (Bean Validation) |
| [service/AdminPagination.java](file:///c:/Users/avika/Downloads/backend/backend/src/main/java/com/gymflow/backend/service/AdminPagination.java) | Shared page/size guard (`400 INVALID_PAGE`/`INVALID_PAGE_SIZE`) |
| [service/AdminGymService.java](file:///c:/Users/avika/Downloads/backend/backend/src/main/java/com/gymflow/backend/service/AdminGymService.java) | Dashboard, gym list/detail, activate/suspend/reactivate/updateSubscription (platform-scoped) |
| [service/AdminAuditQueryService.java](file:///c:/Users/avika/Downloads/backend/backend/src/main/java/com/gymflow/backend/service/AdminAuditQueryService.java) | Read-only paged audit history |
| [service/AdminNotificationQueryService.java](file:///c:/Users/avika/Downloads/backend/backend/src/main/java/com/gymflow/backend/service/AdminNotificationQueryService.java) | Notification failure feed + per-gym history |
| [service/AdminAccountService.java](file:///c:/Users/avika/Downloads/backend/backend/src/main/java/com/gymflow/backend/service/AdminAccountService.java) | Admin deactivation (disable + revoke + audit) |
| [AdminAuthorizationIT.java](file:///c:/Users/avika/Downloads/backend/backend/src/test/java/com/gymflow/backend/AdminAuthorizationIT.java) | §8 authorization + deactivation tests (8) |
| [AdminGymIT.java](file:///c:/Users/avika/Downloads/backend/backend/src/test/java/com/gymflow/backend/AdminGymIT.java) | §8 dashboard/list/detail/subscription tests (12) |
| [AdminAuditIT.java](file:///c:/Users/avika/Downloads/backend/backend/src/test/java/com/gymflow/backend/AdminAuditIT.java) | §8 audit history + read-only tests (3) |
| [AdminNotificationIT.java](file:///c:/Users/avika/Downloads/backend/backend/src/test/java/com/gymflow/backend/AdminNotificationIT.java) | §8 notification failure/history tests (4) |
| [SUPER_ADMIN_API_CONTRACT.md](file:///c:/Users/avika/Downloads/backend/backend/SUPER_ADMIN_API_CONTRACT.md) | Frontend handover contract (§7) |

### 33.3 Files modified

| File | Change |
|---|---|
| [repository/GymRepository.java](file:///c:/Users/avika/Downloads/backend/backend/src/main/java/com/gymflow/backend/repository/GymRepository.java) | `extends JpaRepository<Gym, UUID>, JpaSpecificationExecutor<Gym>`; `countBySubscriptionStatus(...)` |
| [repository/MemberRepository.java](file:///c:/Users/avika/Downloads/backend/backend/src/main/java/com/gymflow/backend/repository/MemberRepository.java) | `countByArchivedFalse()` |
| [repository/NotificationLogRepository.java](file:///c:/Users/avika/Downloads/backend/backend/src/main/java/com/gymflow/backend/repository/NotificationLogRepository.java) | `countByStatus(...)` |
| [repository/AppUserRepository.java](file:///c:/Users/avika/Downloads/backend/backend/src/main/java/com/gymflow/backend/repository/AppUserRepository.java) | `findByGymIdOrderByNameAsc(UUID)` |
| [repository/AdminAuditLogRepository.java](file:///c:/Users/avika/Downloads/backend/backend/src/main/java/com/gymflow/backend/repository/AdminAuditLogRepository.java) | Hand-written paged `search(...)` `@Query` (repository stays a bare `Repository` marker — append-only surface preserved) |
| [service/AdminAuditService.java](file:///c:/Users/avika/Downloads/backend/backend/src/main/java/com/gymflow/backend/service/AdminAuditService.java) | `SAFE_DETAIL_KEYS` extended with `"targetUserId"`, `"targetEmail"` |

No entity, DTO, controller or endpoint was duplicated, and `AdminAuditLog`/its table were **not**
recreated. `AdminAuditLogRepository` deliberately does **not** extend `JpaSpecificationExecutor`
(Spring Data 3.x would add `delete(Specification)`), so the append-only reflection test stays green.

### 33.4 APIs implemented (all 11 from §13)

| # | Method & path | Delegation / behaviour |
|---|---|---|
| 1 | `GET /api/admin/dashboard` | Platform counts (gyms by status/tier, members, failed notifications) |
| 2 | `GET /api/admin/gyms` | Paged + `q`/`status`/`tier` filters (`Specification`), sort `createdAt desc` |
| 3 | `GET /api/admin/gyms/{gymId}` | Gym + owners + usage; `404 GYM_NOT_FOUND` |
| 4 | `POST /api/admin/gyms/{gymId}/activate` | `SubscriptionLifecycleService.applyAdminChange` → ACTIVE + audit |
| 5 | `POST /api/admin/gyms/{gymId}/suspend` | Requires `reason` (`400 REASON_REQUIRED`) → SUSPENDED + audit |
| 6 | `POST /api/admin/gyms/{gymId}/reactivate` | SUSPENDED → ACTIVE (clears reason) + audit |
| 7 | `PATCH /api/admin/gyms/{gymId}/subscription` | status/tier/grace via lifecycle service; illegal transition → `409` |
| 8 | `GET /api/admin/audit` | Read-only paged history; `gymId`,`action`,`from`,`to` |
| 9 | `GET /api/admin/notifications/failures` | Paged FAILED feed; `gymId`,`since`; gym-name enrichment |
| 10 | `GET /api/admin/gyms/{gymId}/notifications` | Per-gym history via `NotificationService.listForGym`; `status` filter |
| 11 | `POST /api/admin/admins/{userId}/deactivate` | `204`; disable + revoke tokens + audit; self-deactivation → `409 SELF_DEACTIVATION_FORBIDDEN` |

Each mutation writes through `AdminAuditService` in the same transaction; failed operations produce
no success audit row.

### 33.5 Database migrations added

**None.** The current schema (V1–V4) already provides every column/table the approved Stage 5
functionality requires (`gyms.suspension_reason`/`suspended_at`, `users.admin_token_version`,
`admin_audit_log`). V1–V4 are untouched; no duplicate columns/tables introduced; Hibernate
`ddl-auto: validate` continues to pass (`PgHibernateValidationIT`).

### 33.6 Security and tenant-isolation results

- Every `/api/admin/**` request requires an authenticated `SUPER_ADMIN` **and** passes
  `AdminAccessGuard` (active account, role unchanged, valid `atv` token version).
- Admin operations use **explicit path-variable gym IDs**; no admin path calls `SecurityUtils`
  `currentGym()`/`requireGymId()` (platform-scoped queries only).
- OWNER/STAFF are rejected (`403 FORBIDDEN`); unauthenticated requests rejected (`401 UNAUTHENTICATED`).
- Inactive admins rejected (`ACCOUNT_DISABLED`); a recovered administrator's pre-existing access token
  is rejected (`ACCOUNT_DISABLED`), refresh rejected, re-login rejected while inactive; fresh login
  after recovery works.
- No public Super Admin registration was introduced; existing OWNER/STAFF authentication and
  `/api/internal/**` API-key security are unchanged.
- Tests: `AdminAuthorizationIT` (8), plus existing `SuperAdminSecurityIT`, `PlatformAdminRecoveryIT`
  — all green.

### 33.7 Audit integration results

- Successful admin mutations create audit rows with correct ADMIN attribution (administrator id +
  email); SYSTEM attribution for system-driven operations is preserved.
- Failed mutations create no success audit entry (e.g. illegal subscription transition).
- Audit history is read-only: `PATCH`/`DELETE /api/admin/audit` → `405 METHOD_NOT_ALLOWED`; the
  repository exposes no update/delete/save methods.
- No secrets/credentials/JWTs/refresh tokens/WhatsApp keys are persisted (`SAFE_DETAIL_KEYS`
  whitelist unchanged in spirit; only `targetUserId`/`targetEmail` added).
- Tests: `AdminAuditIT` (3) + existing `SubscriptionLifecycleIT` audit assertions — all green.

### 33.8 PostgreSQL Testcontainers execution

`postgres:17-alpine` containers genuinely started and Flyway ran against real PostgreSQL 17.12
(`PgMigrationIT`, `PgHibernateValidationIT`, `PlatformAdminBootstrapIT`,
`PlatformAdminBootstrapStartupIT`, `PlatformAdminRecoveryIT`); no skips. Evidence in the run log:
`Container postgres:17-alpine started`, `Database version: 17.12`,
`Database: jdbc:postgresql://localhost:.../gymflow_...  (PostgreSQL 17.12)`.

### 33.9 Final verification

- Command run: `.\mvnw.cmd clean test`.
- **Tests run: 200, Failures: 0, Errors: 0, Skipped: 0 — BUILD SUCCESS.**
- Stage 5 additions: `AdminAuthorizationIT` 8, `AdminGymIT` 12, `AdminAuditIT` 3,
  `AdminNotificationIT` 4 = **27 new tests**, all green.
- Baseline before Stage 5: 173 tests (§32). No existing test was weakened, removed or skipped.

### 33.10 Frontend integration handover

- Location: [SUPER_ADMIN_API_CONTRACT.md](file:///c:/Users/avika/Downloads/backend/backend/SUPER_ADMIN_API_CONTRACT.md)
- Contents: base config; auth/authz chain (incl. `atv` token version, no self-service); error
  envelope + code table; `PageResponse` shape; and all 11 endpoints with method, purpose, auth,
  roles, path/query params, request/response JSON examples, pagination, validation rules, possible
  HTTP status codes, error format, audit flag and business rules. Unimplemented endpoints are
  explicitly listed as **not available**.

### 33.11 Known limitations and unresolved risks

- Audit immutability is **application-level** append-only; no database-level immutability is claimed.
- Subscription-tier changes record the change but GymFlow **subscription payment collection** is
  **not** implemented (no subscription-payment ledger exists) — out of scope per §9; member dues
  (`payments`) are deliberately not conflated with GymFlow subscriptions.
- Dashboard counters use `countBy*` aggregate queries (no caching); accuracy is verified for the test
  dataset, platform-scale performance was not benchmarked.
- Admin security depends on `AdminAccessGuard` evaluating `adminTokenVersion`; a role/version change
  invalidates outstanding tokens by design.

---

## 34. Stage 5 Independent Review (Review-Only Verification)

> **Review only.** No production code, migration, configuration, test or database record was modified
> while producing this section. Every verdict below cites the concrete implementation location or test
> name that evidences it. Baseline run referenced: `.\mvnw.cmd clean test` → **BUILD SUCCESS, 200/200,
> 0 failures, 0 errors, 0 skipped**; PostgreSQL `postgres:17-alpine` Testcontainers genuinely executed
> (`Database version: 17.12`).

### 34.1 Verdict summary

| # | Check | Verdict |
|---|---|---|
| 1 | All 11 planned endpoints exist and match the documented contract | **PASS** |
| 2 | Request and response DTOs match the implementation | **PASS** |
| 3 | Pagination, sorting, search and filters behave correctly | **PASS** |
| 4 | Dashboard aggregate counts accurate and not double-counted | **PASS** (one doc-clarity note) |
| 5 | Gym detail and notification queries scoped to the requested gym | **PASS** |
| 6 | Audit search/filters cannot expose unauthorized information | **PASS** |
| 7 | Every admin endpoint requires an active SUPER_ADMIN with a valid token version | **PASS** |
| 8 | OWNER, STAFF and unauthenticated users cannot reach admin functionality | **PASS** |
| 9 | Deactivation blocks self, revokes refresh, blocks live access tokens | **PASS** |
| 10 | All subscription changes delegate to `SubscriptionLifecycleService` | **PASS** |
| 11 | Successful mutations audited with correct actor attribution | **PASS** |
| 12 | Failed operations leave no success audit record | **PASS** |
| 13 | Audit exposes no application-level update/delete operation | **PASS** |
| 14 | `/api/internal/**`, OWNER and STAFF behaviour unchanged | **PASS** |
| 15 | Flyway + Hibernate validation compatible with the existing V1–V4 schema | **PASS** |
| 16 | API contract contains no hypothetical/outdated/unimplemented endpoints | **NEEDS ATTENTION** |

No **FAIL** findings. Three **NEEDS ATTENTION** findings are documentation-only (two contract typos and
one stale code comment, plus a minor contract-clarity gap); none were implemented (review-only).

### 34.2 Finding detail

**1. Endpoints match the contract — PASS.**
[AdminController.java](file:///c:/Users/avika/Downloads/backend/backend/src/main/java/com/gymflow/backend/web/AdminController.java)
maps exactly the eleven §13 endpoints, one method each: `dashboard` (L64–67), `listGyms` (L71–79),
`gym` (L83–86), `activate` (L90–93), `suspend` (L95–99), `reactivate` (L101–104),
`updateSubscription` (L106–110), `audit` (L114–125), `notificationFailures` (L129–136),
`gymNotifications` (L138–145), `deactivateAdmin` (L149–153). Verbs, paths, query params and the
`204` on deactivation (`@ResponseStatus(HttpStatus.NO_CONTENT)`) match
[SUPER_ADMIN_API_CONTRACT.md](file:///c:/Users/avika/Downloads/backend/backend/SUPER_ADMIN_API_CONTRACT.md)
§6 quick reference line-for-line. `GET /api/admin/ping` stays unmapped, preserving
`SuperAdminSecurityIT`.

**2. DTOs match — PASS.**
[AdminDtos.java](file:///c:/Users/avika/Downloads/backend/backend/src/main/java/com/gymflow/backend/web/dto/AdminDtos.java)
defines `AdminDashboardResponse` (10 counters), `AdminGymSummary`, `AdminGymOwner`, `AdminGymDetail`,
`SuspendGymRequest` (`@Size(max = 500)`), `AdminUpdateSubscriptionRequest` (`status`/`tier`/
`graceEndsAt`/`reason`), `AdminAuditEntry` and `AdminNotificationEntry`. Field names/types match the
contract JSON examples (§5.1–§5.11). `gymNotifications` reuses the existing
`NotificationDtos.NotificationResponse`, whose fields match contract §5.10.
`PageResponse` exposes exactly `content/page/size/totalElements/totalPages/first/last`.

**3. Pagination / sorting / search / filters — PASS.**
[AdminPagination.java](file:///c:/Users/avika/Downloads/backend/backend/src/main/java/com/gymflow/backend/service/AdminPagination.java)
enforces `page >= 0` and `1 <= size <= 100` (`INVALID_PAGE`/`INVALID_PAGE_SIZE`), matching the gym-side
convention. All list endpoints sort `createdAt desc`
([AdminGymService.java](file:///c:/Users/avika/Downloads/backend/backend/src/main/java/com/gymflow/backend/service/AdminGymService.java#L88) L88,
[AdminAuditQueryService.java](file:///c:/Users/avika/Downloads/backend/backend/src/main/java/com/gymflow/backend/service/AdminAuditQueryService.java#L39) L39,
[AdminNotificationQueryService.java](file:///c:/Users/avika/Downloads/backend/backend/src/main/java/com/gymflow/backend/service/AdminNotificationQueryService.java#L55) L55).
The gym-list `Specification` (L90–107) applies a case-insensitive `LIKE` over name/ownerName/city/email
(term truncated to 120) plus optional `status`/`tier` equality filters; the audit search applies
`gymId`/`action`/`from`/`to`; the failures feed applies `status=FAILED` + optional `gymId`/`since`.
Evidence: `AdminGymIT.gymListSearchFilterAndPaginationWork`, `AdminGymIT.invalidPaginationIsRejectedWith400`,
`AdminAuditIT.auditCanBeFilteredByGymActionAndDate`, `AdminNotificationIT.failureFeedFiltersByGymAndSince`.

**4. Dashboard aggregates — PASS (one documentation note).**
[AdminGymService.dashboard()](file:///c:/Users/avika/Downloads/backend/backend/src/main/java/com/gymflow/backend/service/AdminGymService.java#L68-L81)
uses independent `count()`/`countBySubscriptionStatus(...)`/`countByArchivedFalse()`/`countByStatus(...)`
aggregates over mutually-exclusive predicates, so no double-counting is possible; `totalMembers` counts
non-archived members only. Evidence: `AdminGymIT.dashboardAggregatesAreAccurate` (2 gyms ⇒
totalGyms=2, active=1, trial=1; 2 members; 3 users; 2 notifications; 1 failed).
*Documentation note (Finding 16a):* `totalUsers` is `userRepository.count()` — i.e. **every** account,
**including SUPER_ADMIN accounts**. The contract's business rules (§5.1, L130–132) explain
`totalMembers` and `failedNotifications` but do not state that administrators are counted in
`totalUsers`. See Finding 16a.

**5. Tenant scoping of detail / notification queries — PASS.**
`gymDetail` resolves only the explicitly supplied id (`requireGym` → `findById`, `GYM_NOT_FOUND`), and
`detail(...)` counts members via `countByGymIdAndArchivedFalse(gym.getId())` and lists accounts via
`findByGymIdOrderByNameAsc(gym.getId())` — both gym-scoped. `gymNotifications` verifies
`gymRepository.existsById(gymId)` (⇒ `404 GYM_NOT_FOUND`) then delegates to the gym-scoped
`NotificationService.listForGym(gymId, …)` (whose `Specification` pins `gymId` equality). Evidence:
`AdminGymIT.gymDetailReportsUsageAndOwnersTenantSafely` (a second gym's member is not counted),
`AdminNotificationIT.gymNotificationsAreScopedToTheGymAndFilterableByStatus`,
`AdminNotificationIT.gymNotificationsForAnUnknownGymIsNotFound`.

**6. Audit search exposes nothing unauthorized — PASS.**
The reader
([AdminAuditQueryService](file:///c:/Users/avika/Downloads/backend/backend/src/main/java/com/gymflow/backend/service/AdminAuditQueryService.java))
is `@Transactional(readOnly = true)`, SUPER_ADMIN-only (security chain), and its projection
`AdminAuditEntry.from` emits only whitelisted fields; `details` is filtered by the
`SAFE_DETAIL_KEYS` whitelist in `AdminAuditService` (secrets/tokens/keys can never be stored). No
tenant-restricted data leaks because audit access is itself a SUPER_ADMIN-only capability. Evidence:
`AdminAuditIT.auditHistoryListsMutationsWithAdminAttribution`.

**7. Active SUPER_ADMIN + valid token version on every endpoint — PASS.**
[SecurityConfig.adminApiFilterChain](file:///c:/Users/avika/Downloads/backend/backend/src/main/java/com/gymflow/backend/security/SecurityConfig.java#L65-L93)
(`@Order(2)`, `securityMatcher("/api/admin/**")`) requires `hasRole("SUPER_ADMIN")`, installs
`JwtAuthenticationFilter` and then
[AdminAccessGuard](file:///c:/Users/avika/Downloads/backend/backend/src/main/java/com/gymflow/backend/security/AdminAccessGuard.java),
which reloads the account per request and fails closed on **missing account** (`UNAUTHENTICATED`),
**inactive** (`ACCOUNT_DISABLED`), **role changed** (`ACCOUNT_ROLE_CHANGED`) and **token generation
mismatch** (`TOKEN_REVOKED`, `getAdminTokenVersion() != principal.adminTokenVersion()`). Evidence:
`AdminAuthorizationIT.superAdminCanReachTheDashboard`,
`AdminAuthorizationIT.inactiveAdministratorIsRejectedOnEveryAdminEndpoint`.

**8. OWNER / STAFF / anonymous cannot reach admin — PASS.**
A valid non-admin token is left untouched by the guard and rejected by `hasRole("SUPER_ADMIN")` ⇒ `403
FORBIDDEN`; no token ⇒ `401 UNAUTHENTICATED`. Evidence:
`AdminAuthorizationIT.ownerAndStaffAreForbidden`,
`AdminAuthorizationIT.unauthenticatedRequestsAreRejectedWith401`.

**9. Deactivation semantics — PASS.**
[AdminAccountService.deactivate](file:///c:/Users/avika/Downloads/backend/backend/src/main/java/com/gymflow/backend/service/AdminAccountService.java#L59-L84)
throws `409 SELF_DEACTIVATION_FORBIDDEN` for self (L62–65), restricts the target to an existing
`SUPER_ADMIN` (else `404 ADMIN_NOT_FOUND`, L67–69), then `setActive(false)` + `saveAndFlush`,
`refreshTokenRepository.revokeAllForUser(...)`, and
`userRepository.revokeAdminAccessTokens(userId, SUPER_ADMIN)` (advancing `atv`), and finally records an
`ADMIN_DEACTIVATED` audit row with the acting admin. Evidence:
`AdminAuthorizationIT.administratorCannotDeactivateThemselves`,
`AdminAuthorizationIT.deactivatingAGymUserIsNotFoundRatherThanRevealed`,
`AdminAuthorizationIT.deactivationDisablesTheAccountRevokesTokensAndIsAudited` (live access token ⇒
`401 ACCOUNT_DISABLED`, refresh ⇒ `401`, re-login ⇒ `401`, audit actor = acting admin, gym = null).

**10. Delegation to the lifecycle service — PASS.**
Every subscription verb in `AdminGymService`
([activate L121–126](file:///c:/Users/avika/Downloads/backend/backend/src/main/java/com/gymflow/backend/service/AdminGymService.java#L121-L126),
`suspend` L128–133, `reactivate` L135–140, `updateSubscription` L142–147) calls
`lifecycleService.applyAdminChange(...)`; the controller never writes subscription fields. The
`SubscriptionLifecycleService` remains the sole writer of `subscription_status`/`tier`/`grace_ends_at`/
`suspension_*` and enforces `ALLOWED_TRANSITIONS`. Evidence:
`AdminGymIT.subscriptionPatchDelegatesToLifecycleAndRejectsIllegalTransition` (CANCELLED→ACTIVE ⇒ `409
ILLEGAL_SUBSCRIPTION_TRANSITION`, status unchanged), `AdminGymIT.lifecycleVerbOnAnUnknownGymIsNotFound`.

**11. Successful mutations audited with correct actor — PASS.**
`applyAdminChange` derives the actor from `SecurityUtils.requireSuperAdmin()` (never the payload) and
records `ADMIN` with the operator id/email; SYSTEM attribution is preserved for
`applySystemChange`. Evidence: `AdminGymIT.activateMovesTrialToActiveAndAuditsAsAdmin`,
`AdminGymIT.subscriptionPatchChangesTierAndAuditsIt`,
`AdminAuditIT.auditHistoryListsMutationsWithAdminAttribution`.

**12. Failed operations leave no success audit — PASS.**
Audit is written last in the lifecycle transaction (`AdminAuditService.record` is
`@Transactional(REQUIRED)` + `EntityManager.persist`), so a rejected transition never reaches the audit
statement. Evidence:
`AdminGymIT.subscriptionPatchDelegatesToLifecycleAndRejectsIllegalTransition` asserts
`auditLogRepository.findByGymIdOrderByCreatedAtDesc(...)` is empty after the `409`.

**13. No application-level audit update/delete — PASS.**
[AdminAuditLogRepository](file:///c:/Users/avika/Downloads/backend/backend/src/main/java/com/gymflow/backend/repository/AdminAuditLogRepository.java)
extends the bare `Repository<AdminAuditLog, UUID>` marker (no `JpaRepository`/`CrudRepository`/
`JpaSpecificationExecutor`) and declares only finders plus the read-only `@Query search(...)`; rows are
inserted only via `EntityManager.persist`. Evidence:
`SubscriptionLifecycleIT.auditTrailExposesNoUpdateOrDeleteOperations` (rejects
`JpaRepository`/`CrudRepository` assignability and any `delete*`/`update*`/`save*` method — checked over
`getMethods()`, i.e. inherited members included) and `AdminAuditIT.auditHistoryIsReadOnly`
(`PATCH`/`DELETE /api/admin/audit` ⇒ `405 METHOD_NOT_ALLOWED`).

**14. Existing internal / OWNER / STAFF behaviour unchanged — PASS.**
The internal chain (`@Order(1)`, `/api/internal/**`, `InternalApiKeyFilter`) and the catch-all gym chain
(`@Order(3)`) are byte-for-byte unchanged and unaffected: the new admin chain is `@Order(2)` scoped to
`/api/admin/**` only, so it matches no other path. The full 200-test suite (including the pre-existing
`AuthFlowIT`, `CsvImportIT`, `MemberLimitIT`, `PaymentSyncIT`, `ApiValidationIT`,
`SubscriptionLifecycleIT`, `SuperAdminSecurityIT`) passes with no skips.

**15. Flyway + Hibernate validation vs V1–V4 — PASS.**
No schema change was made (V1–V4 untouched; Stage 5 added **no** migration), and
`PgMigrationIT` (7 tests) + `PgHibernateValidationIT` run against real PostgreSQL 17.12 with
`ddl-auto=validate`, confirming the mapping still matches the migrated schema. No duplicate columns or
tables; no destructive change.

**16. Contract contains no hypothetical/outdated endpoints — NEEDS ATTENTION (documentation only).**
The contract correctly documents all eleven endpoints and explicitly lists unimplemented areas in §7
(no registration/promotion, no subscription billing ledger, no audit write verbs, no implicit-tenant
admin endpoints). However three documentation defects remain:
- **16a (contract clarity):** §5.1 does not state whether `totalUsers` includes SUPER_ADMIN accounts
  (it does — `userRepository.count()`). *Correction required:* add one sentence to §5.1 business rules
  clarifying that `totalUsers` counts every account, including platform administrators.
- **16b (contract typo):** [SUPER_ADMIN_API_CONTRACT.md](file:///c:/Users/avika/Downloads/backend/backend/SUPER_ADMIN_API_CONTRACT.md#L254) L254
  reads `SUSPENSIONReason`; the field is `suspensionReason`. *Correction required:* fix the casing.
- **16c (stale code comment):** [AdminAccountService.java](file:///c:/Users/avika/Downloads/backend/backend/src/main/java/com/gymflow/backend/service/AdminAccountService.java#L25) L25
  Javadoc still says `409 SELF_DEACTIVATION_NOT_ALLOWED`, but the code (L63) and the contract use
  `SELF_DEACTIVATION_FORBIDDEN`. *Correction required:* update the Javadoc to the actual code.

These are cosmetic/clarity only — the implemented behaviour is correct and matches the tests.

### 34.3 Conclusions

- All sixteen checks verified; **no FAIL** findings. Every one of the eleven endpoints, the DTO set, the
  paging/search/filter behaviour, tenant scoping, the admin security chain, deactivation and the
  read-only audit surface are evidenced by named tests that pass in the referenced `clean test` run.
- The only **NEEDS ATTENTION** items are three **documentation-only** defects (contract `totalUsers`
  clarity, a `SUSPENSIONReason` typo, and a stale `AdminAccountService` Javadoc code name). None affect
  runtime behaviour; no correction was implemented (review-only).
- No production code, migrations, configuration, tests or data were changed during this review.
  Stage 6 and all frontend work remain untouched.

---

## Approval Summary

- **Is the design safe to implement?** **Yes with corrections.** It is additive, preserves OWNER/STAFF, and the tenant-isolation and token paths are well understood. It should **not** ship until the corrections below land, because the current test suite does not exercise Flyway and prod uses `ddl-auto: validate`.
- **What must be corrected first?**
  1. Prove V3 on **real PostgreSQL** (Testcontainers) — H2 is not sufficient.
  2. Fix the three gym-less-token hazards: `JwtService` issue+parse, `AuthService.issue/me`, `AppUserRepository` left join.
  3. Make `requireGymId()` **fail closed** and add the `AdminAccessGuard`.
  4. Centralise subscription transitions and add tier/grace validation.
  5. Bootstrap must fail loudly on OWNER/STAFF email collisions and never mutate existing accounts; recovery runbook documented separately.
- **What could break existing gym-owner functionality?** Relaxing `users.gym_id` NOT NULL (mitigated by the role↔gym CHECK and the fail-closed guard); entity annotations must keep matching the migrated schema under `ddl-auto: validate`; any admin query leaking into tenant-scoped code paths.
- **Unresolved blockers?** Production **PostgreSQL major version** (read from live `server_version`), hosted DB schema/`flyway_history` verification, exact FK name, ~~Docker availability for Testcontainers~~ (**resolved** — Docker Engine 29.10.1, Stage 1), and one-off Job support on the host.
- **Recommended sequence:** §19 Stages 1 → 6, with Stage 1 gated by the PostgreSQL migration tests (§17) and Stage 6 requiring a **staging** Flyway dry-run before production.

**Stage 1 complete (§23). Stage 2 complete (§24). Stage 3 complete (§25) and security-corrected
(§26 — recovery revokes previously issued admin access tokens). Stage 4 complete (§27 — subscription
lifecycle centralised in `SubscriptionLifecycleService` and every successful mutation audited via
`AdminAuditService`). Stage 4 review complete (§28). Stage 4 remediation complete (§29 — grace-only
changes now audited, audit repository narrowed to application-level append-only, all ten allowed
transitions and the grace-expiry 402 / optimistic-lock 409 HTTP contracts tested). Stage 4 audit safety
check complete (§30 — grace clearing/omission semantics verified with no API change, and the audit
repository made read-only with insertion via `EntityManager.persist` so no caller can update/delete
audit history). Stage 4 final audit-detail verification complete (§31 — PAST_DUE → ACTIVE: classified
**NEEDS ATTENTION** because the expected explicit `newGraceEndsAt: null` was not persisted). Stage 4
audit correction complete (§32 — subscription audit now records `previousGraceEndsAt` + explicit
`newGraceEndsAt: null` using the correct key; `AdminAuditService` preserves explicit nulls for the
approved grace keys only; verified against the persisted column). Stage 5 complete (§33 — all eleven
approved Super Admin backend endpoints implemented on the existing security chain + `AdminAccessGuard`,
subscription mutations delegated to `SubscriptionLifecycleService`, every successful mutation audited
via `AdminAuditService`; no schema change required and V1–V4 untouched; frontend handover in
`SUPER_ADMIN_API_CONTRACT.md`). Stage 5 independent review complete (§34 — all sixteen checks verified,
no FAIL; three documentation-only NEEDS ATTENTION items: contract `totalUsers` clarity,
`SUSPENSIONReason` typo, and a stale `AdminAccountService` Javadoc code name; no code changed). Last
verified full run: **200/200 tests pass (0 failures, 0 errors, 0 skipped), BUILD SUCCESS**, including
genuine PostgreSQL 17.12 Testcontainers execution. STOP — backend and database work is complete and
independently reviewed. Awaiting your explicit approval before frontend or Stage 6.**
