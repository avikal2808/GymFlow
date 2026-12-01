# DECISION.md

**Scope:** Production-hardening fixes applied to the GymFlow backend before hosting.
**Date:** 2026-11-30
**Status:** Implemented and verified (74 tests, 0 failures).

This document records, for every change made in this hardening pass: **what was
changed**, **why it was needed**, and **what difference it makes** in production.

---

## Context: why these fixes

A review of the backend found it was functionally complete but **not safe to
expose to real users**. Four concrete risks could cause data corruption or
unauthorized actions once real traffic (especially the n8n automation) started
hitting it:

1. A payment overpayment race that could corrupt membership balances.
2. A membership overlap/capacity race on concurrent activate/renew calls.
3. No role enforcement — any authenticated user could perform owner-only
   destructive actions.
4. Known development secrets could silently ship to production.

The fixes below remove each of these risks. All are backward compatible with the
existing API and front-end; no request/response field was removed.

---

## 1. Idempotent payment sync (payment double-charge protection)

### What changed

- **New migration** `src/main/resources/db/migration/V2__payment_idempotency.sql`:
  adds a nullable `idempotency_key` column to `payments` plus a **partial unique
  index** `(gym_id, idempotency_key)` enforced only when the key is present.
- **`Payment`** domain entity: new `idempotencyKey` field (`length = 160`).
- **`PaymentRepository`**: new `findByGymIdAndIdempotencyKey(...)`.
- **`MemberDtos.PaymentSyncRequest`**: new optional `idempotencyKey` field
  (`@Size(max = 160)`).
- **`MemberPaymentSyncService.sync(...)`**: at the start, if a key is supplied it
  looks for an existing payment with that key; on a hit it returns the **original
  result** (`replay(...)`) instead of creating anything. The key is passed down
  into `PaymentService.record(...)` and stored.
- **`PaymentService.record(...)`**: new overload that accepts and persists the
  key; the old entry point delegates with `null` (manual payments unaffected).

### Why

The owner-confirmed payment flow is triggered by an inbound WhatsApp message that
is processed by **n8n**. Automation layers retry requests (timeouts, worker
restarts, at-least-once delivery). Without a key, a retried message recorded the
same payment twice, inflating "total paid" and wrongly reducing the outstanding
balance — corrupting the ledger with no error shown to anyone.

### Difference it creates

- A retried sync call with the same key is now a **no-op replay**: it returns the
  same `paymentId` and does **not** insert a second row. Verified by
  `PaymentSyncIT.replayingTheSameIdempotencyKeyDoesNotRecordASecondPayment`
  (asserts identical `paymentId` and exactly one payment row).
- The key is **scoped per gym**, so one gym's keys can never collide with
  another's.
- Manual (owner-UI) payments send no key and behave exactly as before — the
  feature is opt-in and additive.

---

## 2. Pessimistic locking on money and membership writes

### What changed

- **`MembershipRepository`**: new `findInGymForUpdate(...)` using
  `@Lock(PESSIMISTIC_WRITE)`.
- **`MemberRepository`**: new `findInGymForUpdate(...)` using
  `@Lock(PESSIMISTIC_WRITE)`.
- **`MembershipService`**: new `requireMembershipForUpdate(...)` and
  `requireMemberForUpdate(...)`; `activate(...)` and `renew(...)` now take a
  locked row.
- **`PaymentService.record(...)`**: now loads the membership via
  `requireMembershipForUpdate(...)` before checking outstanding balance and
  writing the payment.

### Why

Recording a payment is a **read-modify-write**: read the outstanding balance,
check the new amount fits, then write. Two concurrent payments for the same
membership could both read the same "amount left" and both pass the check,
producing an **overpayment** / corrupted balance. The same pattern existed for
creating or renewing a membership (overlap and capacity checks), where two
simultaneous requests for the same member could both pass.

Optimistic locking (`@Version`) alone only detects the conflict at flush time; it
does not stop the second transaction from *reading* stale data and making a wrong
decision. A pessimistic row lock forces the second transaction to wait until the
first commits, so it always sees fresh state.

### Difference it creates

- Concurrent payments against the same membership are now **serialized**: the
  second one sees the updated balance and is correctly rejected with
  `MEMBERSHIP_FULLY_PAID` (409) instead of overpaying.
- Concurrent activate/renew for the same member are serialized, so
  overlap/capacity rules hold even under a burst of requests.
- Under normal (non-concurrent) load, behavior is unchanged; the lock is short
  and scoped to the single row being modified. Verified by the existing
  `PaymentEngineIT` overpayment tests plus the new sync tests.

---

## 3. Role-based access control (RBAC) on sensitive writes

### What changed

- **`SecurityConfig`**: added `@EnableMethodSecurity` so `@PreAuthorize` is
  enforced.
- **`@PreAuthorize("hasRole('OWNER')")`** added to owner-only writes:
  - `GymController` — update gym (`PUT /api/gym`)
  - `PlanController` — create / update / archive / restore
  - `MemberController` — archive / restore (`/{memberId}/archive`, `/{memberId}/restore`)
  - `MembershipController` — cancel (`/api/memberships/{membershipId}/cancel`)
  - `CsvController` — bulk import (`/api/members/import`)

### Why

Any account that could log in had the **same power as the owner**. A staff
account (or a leaked staff token) could archive members, delete/restore plans,
change gym settings, or wipe data via CSV import. That is unacceptable once more
than one person has a login.

### Difference it creates

- `STAFF` accounts can still do their day-to-day job: create/edit members,
  record payments, activate/renew memberships, export data, send notifications.
- `STAFF` accounts are now **rejected with 403** on destructive or
  configuration-changing endpoints; only `OWNER` can perform them.
- Verified by `PaymentSyncIT.staffCannotArchiveMembersButOwnerCan` (403 then 200)
  and `PaymentSyncIT.staffCanStillRecordAPayment` (staff still works normally).

**Deliberately left open to staff** (so the product stays usable, by design):
member create/update, membership activate/renew, payment recording, CSV export
and template download, notifications.

---

## 4. Fail-fast on placeholder secrets in production

### What changed

- **`StartupSecurityCheck`** (rewritten): on startup it inspects the JWT secret,
  internal API key, WhatsApp app secret and verify token. Each placeholder
  (`gymflow-development-secret-key`, `dev-internal-key`, `gymflow-dev`,
  `change-me*`, blank) is collected. Outside production it logs warnings;
  **under the `prod` / `production` profile it throws `IllegalStateException`
  and the application refuses to start.**

### Why

The app shipped with well-known development defaults for its JWT signing key and
the internal API key that n8n uses. If those defaults went live, anyone who read
the source could **forge owner JWTs** (full account takeover) or **call the
internal API** (record arbitrary payments). A silent misconfiguration is a
breach; a loud startup failure is not.

### Difference it creates

- Deploying to `prod` **without** setting the real secrets now fails immediately
  with a clear, actionable message listing every missing value. Verified by a
  smoke run that produced:
  `IllegalStateException: Refusing to start with placeholder secrets while the 'prod' profile is active: ...`
- Local/dev and test profiles are unaffected — they start normally with a
  warning, so developer friction is unchanged.

---

## Verification performed

- `.\mvnw.cmd -q -DskipTests clean compile` → exit 0.
- `.\mvnw.cmd -q clean test` → **74 tests, 0 failures, 0 errors** (was 68 in the
  prior suite; +6 new).
- `PaymentSyncIT` → 6/6 pass (renewal, new-member creation, phone/name mismatch
  → 409 `DUPLICATE_PHONE`, idempotent replay, staff-403/owner-200 archive,
  staff-can-pay).
- Prod fail-fast smoke test on port 8090 reproduced the exact intended
  `IllegalStateException`.

---

## Net effect on production readiness

| Risk (before) | After |
|---|---|
| Retried n8n payment recorded twice | Replay returns original result (idempotent) |
| Concurrent payments overpay a membership | Row lock serializes writes; overpay rejected |
| Concurrent activate/renew break overlap/capacity | Row lock serializes; rules hold |
| Any logged-in user could do owner actions | 403 for STAFF on destructive/config writes |
| Dev secrets could ship live | Startup aborts under `prod` profile |

These were the top blockers. The remaining items from the audit (e.g. broader
load/observability hardening) are enhancements, not correctness or security
defects, and do not block a first controlled deployment.

---

## Deployment checklist (required for these fixes to matter)

1. Run DB migrations — `V2__payment_idempotency.sql` applies automatically via
   Flyway on startup against the real database.
2. Set real environment variables before starting with the `prod` profile:
   `JWT_SECRET` (32+ random chars), `INTERNAL_API_KEY`, `WHATSAPP_APP_SECRET`,
   `WHATSAPP_VERIFY_TOKEN`. Startup will refuse to run until these are set.
3. n8n: send a stable `idempotencyKey` (e.g. the WhatsApp message id) on the
   payment-sync call to get retry protection.
