# GymFlow Messaging, Wallet & WhatsApp Sender Architecture

**Status:** Design locked on 28 November 2026. **Implementation pending.**  
**Launch rule:** Paid WhatsApp messaging must remain disabled until this lifecycle is implemented and tested.  
**Kill switch:** `WHATSAPP_PAID_MESSAGING_ENABLED=false` by default. The current internal `record` endpoint returns `503 PAID_MESSAGING_DISABLED` while the switch is off.

---

## 1. Why the current flow is blocked

The MVP proved the membership/payment product, but the messaging flow is not safe to bill customers:

| Current behaviour | Problem |
|---|---|
| n8n sends the message, then calls the backend to record it and charge the wallet | A crash between Meta accepting the message and the backend recording it allows a duplicate send |
| Wallet is debited when the message is accepted | Failed/undelivered messages can be charged |
| No reservation/lease state | Multiple workflow runs can both send before either records |
| One global Meta sender/token in n8n | Gyms cannot send from their own WhatsApp number |
| No provider pricing/billable information | Customer charge cannot be reconciled to Meta cost |
| No tenant discovery endpoint | n8n would need a manually maintained list of gym IDs |
| No refund/reconciliation path | Billing disputes are handled manually with ad-hoc SQL |

This document replaces those assumptions.

---

## 2. Locked decisions

| Decision | Choice |
|---|---|
| **WhatsApp sender model** | **Each gym connects its own WhatsApp Business number/WABA** under GymFlow's Meta app, via Embedded Signup. Members receive messages from their own gym. |
| **Who calls Meta** | **Spring Boot**, not n8n. n8n only schedules and triggers. Per-gym tokens never leave the backend. |
| **Charge basis** | Reserve at dispatch; **capture only when Meta reports the message as delivered and billable**; release the hold on failure/expiry. |
| **Provider cost** | Store Meta pricing category/billable flag from the webhook and a provider-cost estimate from a rate card; reconcile against Meta's invoice/billing report later. |
| **Duplicate external send** | At-most-once. A notification is claimed before sending; retries never re-send an already claimed/SENT notification. |
| **Ambiguous crash** | Mark `UNKNOWN`, keep the wallet hold, do **not** auto-resend. Reconcile manually/automatically against Meta records. |
| **Tenant discovery** | Internal batch endpoint across active, WhatsApp-connected gyms with pagination. No manual gym IDs in n8n. |
| **GymFlow subscription billing** | Manual for the first 1–5 gyms: admin records payment period, renewal date and 15-day grace. Razorpay/Stripe later. |
| **Admin operations** | Minimal internal admin API first; a small UI later. Not a full admin platform in the MVP. |

---

## 3. Sender model: every gym sends from its own number

### 3.1 Target topology

```
Gym A ── Embedded Signup ──▶ GymFlow Meta App
                                │
                                ├── Gym A WABA + phone number (token encrypted)
                                ├── Gym B WABA + phone number (token encrypted)
                                └── ...

n8n ── internal API ──▶ GymFlow backend ── per-gym token ──▶ Meta Cloud API
Meta ── webhook (one callback) ──▶ GymFlow backend
                                      └── route by metadata.phone_number_id → gym
```

- One GymFlow Meta app owns the webhook and app secret.
- Each gym connects its own WABA/phone number through Embedded Signup.
- The backend stores `waba_id`, `phone_number_id`, display number, encrypted access token and token expiry per gym.
- One webhook callback serves all gyms. The payload's `metadata.phone_number_id` identifies the gym.
- n8n holds **no** Meta access token and **no** phone number ID. This removes secret sprawl and makes per-gym routing auditable.

### 3.2 Onboarding

1. Owner clicks **Connect WhatsApp** in GymFlow.
2. Meta Embedded Signup returns an authorization code and the selected WABA/phone number.
3. Backend exchanges the code for a business token, stores it encrypted, and marks the account `CONNECTED`.
4. Backend verifies the phone number and registers the templates in that WABA.
5. Manual fallback for the first gyms: an ops-only internal endpoint accepts `waba_id`, `phone_number_id` and token, encrypts the token at rest.

### 3.3 Credential storage

- Access tokens are encrypted with AES-GCM using `WHATSAPP_CREDENTIAL_KEY` (32-byte base64 secret, independent from `JWT_SECRET`).
- The database never stores plaintext tokens.
- API responses mask the token and expose only metadata.
- Token rotation is supported without changing notification history.
- A `DISCONNECTED`/`ERROR` sender blocks new dispatches with `409 WHATSAPP_NOT_CONNECTED`.

### 3.4 Pricing implication

Meta bills each gym's WABA under that gym's business account. GymFlow's prepaid wallet is a **separate customer charge**, not Meta's invoice. Reconciliation therefore has two layers:

1. GymFlow wallet: what the gym paid GymFlow for messaging.
2. Meta invoice: what Meta charged the WABA.

The provider-cost field stores the estimated/actual Meta cost for margin analysis and refunds. A later billing integration can import Meta invoices per WABA.

---

## 4. Notification lifecycle

### 4.1 Status state machine

```
                    reserve()
                        │
                        ▼
                    PENDING ───── cancel/expire ─────▶ CANCELLED / EXPIRED
                        │                                  (hold released)
                   dispatch()
                        │
                        ▼
                    SENDING ───── Meta 4xx ─────────────▶ FAILED
                        │                                  (hold released)
          ┌─────────────┴─────────────┐
          │ Meta accepted             │ timeout / 5xx / crash
          ▼                           ▼
         SENT                       UNKNOWN
          │                       (hold retained,
          │                        no auto-retry)
    ┌─────┴──────┐
    ▼            ▼
DELIVERED      FAILED
    │        (hold released,
    │         or refunded if already captured)
    ▼
  READ
```

### 4.2 Status meanings

| Status | Meaning | Wallet |
|---|---|---|
| `PENDING` | Reservation created, not yet sent | Hold placed |
| `SENDING` | Worker claimed the send with a lease | Hold retained |
| `SENT` | Meta accepted the request and returned a message id | Hold retained |
| `DELIVERED` | Meta delivery webhook received | **Captured** if billable |
| `READ` | Read receipt received | Captured (or already captured) |
| `FAILED` | Meta rejected the send, delivery failed, or sender unavailable | Released/refunded |
| `CANCELLED` | Reservation cancelled before send | Released |
| `EXPIRED` | Reservation expired before send | Released |
| `UNKNOWN` | Ambiguous: claim/send started but outcome is unknown | Hold retained; manual/automated reconciliation |

### 4.3 Charge state

Separate from delivery status:

`NONE → RESERVED → CAPTURED | RELEASED | REFUNDED | ADJUSTED`

- One notification has at most one active charge state.
- Capture/release/refund operations are idempotent.
- Every operation writes a wallet transaction with the resulting available/held balance.
- `DUPLICATE` webhooks never change the charge state.

---

## 5. Wallet: available vs held

### 5.1 Model

`message_wallets` gains `held_balance`:

```
available_balance = wallet.balance
held_balance      = wallet.held_balance
total_balance     = available + held
```

Only `available` can be reserved. Neither balance can go negative.

### 5.2 Operations

| Operation | Available | Held | When |
|---|---|---|---|
| `RESERVE` | −amount | +amount | Reservation created |
| `CAPTURE` | unchanged | −amount | Delivered and billable |
| `RELEASE` | +amount | −amount | Failed, cancelled, expired, not billable |
| `REFUND` | +amount | unchanged | Post-capture failure/adjustment |
| `TOP_UP` | +amount | unchanged | Wallet funding |
| `ADJUSTMENT` | ±amount | ± | Manual ops correction with reason |

Example (charge ₹0.85, wallet available ₹100):

```
reserve  → available 99.15, held 0.85
delivered→ available 99.15, held 0.00   (captured)
failed   → available 100.00, held 0.00  (released)
```

### 5.3 UI

The owner wallet response should expose:

```json
{
  "availableBalance": 99.15,
  "heldBalance": 0.85,
  "totalBalance": 100.00,
  "lowBalanceThreshold": 50.00,
  "lowBalance": false
}
```

`balance` may remain as an alias for available during the frontend transition.

---

## 6. Reservation and dispatch protocol

### 6.1 Endpoints (draft contract)

#### `GET /api/internal/reminders/eligible/batch`

No `gymId`. Scans active gyms with a connected WhatsApp account.

```
?type=EXPIRY_7D&page=0&size=50
```

```json
{
  "items": [
    {
      "gymId": "...",
      "memberId": "...",
      "membershipId": "...",
      "type": "EXPIRY_7D",
      "phone": "919000000005",
      "idempotencyKey": "EXPIRY_7D:<membershipId>:2026-12-04",
      "templateParameters": ["Gym name", "Member name", "Quarterly", "2026-12-04", "3000.00"],
      "walletAvailable": 99.15,
      "senderReady": true
    }
  ],
  "page": 0,
  "size": 50,
  "totalGyms": 12,
  "hasNext": false
}
```

The per-gym endpoint can remain for debugging/back-office, but n8n uses the batch endpoint.

#### `POST /api/internal/notifications/reserve`

```json
{
  "gymId": "...",
  "memberId": "...",
  "membershipId": "...",
  "type": "EXPIRY_7D",
  "idempotencyKey": "EXPIRY_7D:<membershipId>:2026-12-04",
  "customerCharge": 0.85,
  "pricingCategory": "UTILITY"
}
```

Response:

```json
{
  "notificationId": "...",
  "status": "PENDING",
  "chargeStatus": "RESERVED",
  "reservedAmount": 0.85,
  "walletAvailable": 99.15,
  "walletHeld": 0.85,
  "reservationExpiresAt": "2026-11-28T10:05:00Z",
  "duplicate": false
}
```

- Repeated key → existing notification, `duplicate: true`, no new hold.
- Insufficient wallet → `402 WALLET_INSUFFICIENT_BALANCE`, no row.
- Archived/opted-out member, inactive gym, missing sender → 4xx, no hold.

#### `POST /api/internal/notifications/{id}/dispatch`

```json
{
  "templateName": "gymflow_expiry_7d",
  "languageCode": "en",
  "parameters": ["...", "..."]
}
```

- Atomically claims `PENDING → SENDING` with a lease token.
- Calls Meta with the **gym's own** sender credentials.
- Meta accepts → `SENT` + provider message id; hold stays.
- Meta rejects (4xx) → `FAILED`; hold released.
- Timeout/connection reset/5xx → `UNKNOWN`; hold retained, no retry.
- If already `SENDING`/`SENT`/`DELIVERED`/`READ`/`UNKNOWN`, returns the current state and **does not send again**.

#### `POST /api/internal/notifications/{id}/cancel`

Only allowed while `PENDING`. Releases the hold and sets `CANCELLED`.

#### `POST /api/internal/notifications/{id}/reconcile` (ops/admin)

```json
{
  "outcome": "DELIVERED",
  "providerMessageId": "wamid...",
  "providerCost": 0.70,
  "pricingCategory": "UTILITY",
  "note": "Recovered from Meta logs"
}
```

Used for `UNKNOWN`/stale `SENT` cases. Captures or releases the hold explicitly and records the provider cost.

#### `GET /api/internal/notifications/unresolved`

Lists `UNKNOWN`, stale `SENDING`, stale `PENDING` and `SENT` older than the delivery window for reconciliation.

### 6.2 Crash scenarios

| Crash point | State left behind | Recovery |
|---|---|---|
| Before dispatch | `PENDING` | Reservation expires → `EXPIRED`, hold released |
| After claim, before Meta call | `SENDING` | Lease expires → `UNKNOWN`, hold retained; no auto-resend |
| After Meta accepts, before provider id saved | `SENDING` | Lease expires → `UNKNOWN`; reconcile against Meta; no auto-resend |
| After provider id saved, before webhook | `SENT` | Webhook eventually arrives; reconciliation after window |
| After webhook, before capture commit | `SENT`/`DELIVERED` inconsistent | Webhook is retried by Meta; capture is idempotent |
| Duplicate workflow run | Already `SENDING`/`SENT` | Dispatch returns existing state; no second send |

**Policy:** At-most-once delivery is preferred over duplicate customer messages. An ambiguous message is never automatically retried; it is surfaced for reconciliation.

### 6.3 Why not rely only on the database idempotency key?

The key prevents a second **row**, but the external Meta call is a separate side effect. The reservation + lease + at-most-once dispatch is what protects the external send. The key protects the record; the lease protects the action.

---

## 7. Duplicate and out-of-order webhooks

- Provider message id is unique.
- Webhook handler loads the notification by provider id and verifies the gym from `metadata.phone_number_id`.
- Status transitions are monotonic:

```
PENDING < SENDING < SENT < DELIVERED < READ
FAILED is terminal once delivery has failed
UNKNOWN requires explicit reconciliation
```

- Repeating the same status is a no-op.
- An older status (e.g. `sent` after `delivered`) is ignored.
- A `failed` after `delivered` triggers a refund/adjustment path and an alert.
- Unknown provider ids are logged and acknowledged (`200` to Meta) without creating rows.

---

## 8. Provider cost and reconciliation

### 8.1 What Meta provides

Meta delivery webhooks can include a `pricing` object when available:

- `billable` — whether the message is billable
- `pricing_model`
- `category` — e.g. marketing/utility/authentication

The webhook does **not** reliably include the final invoice amount. Therefore:

1. Store `provider_billable`, `pricing_category` and `pricing_model` from the webhook.
2. Store an estimated `provider_cost` from a configured rate card (country/category).
3. Reconcile against Meta's billing/invoice report periodically; update `provider_cost` and mark `cost_source` (`ESTIMATED`/`INVOICE`).
4. Never compute customer refunds solely from a guessed provider cost.

### 8.2 Capture policy

- Delivered + `billable=true` → capture the reserved customer charge.
- Delivered + `billable=false` → release the hold.
- Delivered with no pricing object → capture (Meta delivered billable traffic by default) and flag for invoice reconciliation.
- Failed → release.
- Unknown → retain until reconciliation.

### 8.3 Reconciliation process

Daily/admin job:

1. Find `PENDING` past reservation expiry → `EXPIRED`, release.
2. Find `SENDING` past lease → `UNKNOWN`, alert.
3. Find `SENT` older than 24h without delivery → alert; at 72h, reconcile against Meta logs/invoice:
   - confirmed delivered/billable → capture;
   - confirmed failed/not billable → release;
   - unconfirmable → keep `UNKNOWN` and surface to support (do not silently overcharge).
4. Compare captured customer charges with Meta invoice totals per gym; record adjustments.
5. Produce a reconciliation report (charges, releases, refunds, unmatched messages).

---

## 9. Tenant discovery for automation

`GET /api/internal/reminders/eligible/batch` solves the “which gyms?” problem:

- The backend selects gyms that are `TRIAL`, `ACTIVE`, or `PAST_DUE` within grace.
- `SUSPENDED`/`CANCELLED` gyms are skipped.
- Gyms without a connected WhatsApp account are skipped and counted.
- Results are paginated by page/size, ordered by gym id for stable runs.
- Each item includes `gymId`; the notification endpoints are tenant-explicit because the internal API is trusted.
- n8n never maintains a list of gym IDs.

A companion `GET /api/internal/gyms?status=...` can exist for admin/ops, but automation uses the batch endpoint.

---

## 10. GymFlow subscription billing (separate from member payments)

For the first 1–5 gyms:

- Collect ₹399/₹599 manually (UPI/bank transfer).
- Admin records payment and subscription period.
- Set `subscription_status=ACTIVE`, `subscription_started_at`, `subscription_renews_at`, `last_subscription_paid_at`.
- On renewal due date, if unpaid → `PAST_DUE` with a 15-day `grace_ends_at`.
- After grace → `SUSPENDED`; data and CSV export remain.
- On payment → `ACTIVE`, clear grace, extend renewal date.
- Notification/wallet operations should be paused for suspended gyms.

Additional fields/table:

```
gyms.subscription_started_at
gyms.subscription_renews_at
gyms.last_subscription_paid_at
gyms.billing_notes
```

Razorpay/Stripe and `subscription_invoices` come after product validation; do not rush them into the 10-day MVP.

---

## 11. Minimal platform admin

Needed before operating 15 gyms:

- Search/list gyms (name, owner email, status, tier, renewal date).
- View gym detail, member usage, wallet available/held.
- Create gym + owner.
- Suspend/reactivate with reason.
- Modify subscription dates/grace.
- Top up wallet.
- Reset owner password / resend invite.
- View unresolved notifications and reconcile them.
- View basic audit events.

Implementation order: internal API endpoints → small internal UI. Shared API key is acceptable only behind VPN/allow-list for the first customers; human admin accounts and audit logs follow.

---

## 12. Schema changes required (V2 draft)

### `gym_whatsapp_accounts`

| Column | Type | Notes |
|---|---|---|
| `id` | uuid | PK |
| `gym_id` | uuid | unique, FK gyms |
| `waba_id` | varchar(64) | |
| `phone_number_id` | varchar(64) | unique; webhook routing key |
| `display_phone_number` | varchar(20) | |
| `verified_name` | varchar(120) | |
| `access_token_encrypted` | text | AES-GCM |
| `token_expires_at` | timestamptz | |
| `status` | varchar(20) | `CONNECTED`, `PENDING`, `DISCONNECTED`, `ERROR` |
| `last_error` | varchar(500) | |
| `connected_at` | timestamptz | |
| `version`, `created_at`, `updated_at` | | |

### `message_wallets`

- add `held_balance numeric(12,2) not null default 0`.
- check `held_balance >= 0`.

### `wallet_transactions`

- add `held_after numeric(12,2)`.
- extend `type` to `RESERVE`, `CAPTURE`, `RELEASE`, `REFUND`, `TOP_UP`, `ADJUSTMENT`.
- add `notification_id uuid` for traceability.

### `notification_logs`

- extend status: `SENDING`, `CANCELLED`, `EXPIRED`, `UNKNOWN`.
- add:
  - `charge_status`
  - `reserved_amount`
  - `charged_amount`
  - `provider_cost`
  - `cost_source`
  - `pricing_category`
  - `pricing_model`
  - `provider_billable`
  - `reservation_expires_at`
  - `lease_token`
  - `claimed_at`
  - `attempt_count`
  - `failed_at`
  - `reconciled_at`
  - `reconciliation_note`
- keep `(gym_id, idempotency_key)` unique and `provider_message_id` unique.

### `gyms`

- add `subscription_started_at`, `subscription_renews_at`, `last_subscription_paid_at`, `billing_notes`.

### Later

- `subscription_invoices`
- `audit_events`
- `platform_admins`
- `gym_whatsapp_templates` if template names/languages differ per gym.

---

## 13. Revised n8n workflow

n8n no longer holds Meta credentials and no longer sends directly.

```
1. Cron: GET /api/internal/reminders/eligible/batch?type=EXPIRY_7D&page=0&size=50
2. For each item:
   a. POST /api/internal/notifications/reserve
      { gymId, memberId, membershipId, type, idempotencyKey, customerCharge }
   b. POST /api/internal/notifications/{id}/dispatch
      { templateName, languageCode, parameters }
   c. Interpret response:
      SENT / DELIVERED / READ -> done
      SENDING -> poll or stop; never call dispatch again immediately
      UNKNOWN -> stop and flag for reconciliation
      402 -> pause gym/batch and alert
3. Record workflow execution summary.
```

Backend responsibilities: per-gym sender, Meta call, provider id, wallet hold/capture/release, webhook routing, reconciliation.

n8n responsibilities: scheduling, batching, invoking the API, retry of *API* failures (not resend of ambiguous messages), alerting, execution logs.

---

## 14. Acceptance criteria

Before enabling paid messaging:

- [ ] Per-gym account connect/disconnect + encrypted token storage.
- [ ] Backend sender uses the correct gym's number.
- [ ] Reservation creates a hold; duplicate reserve returns the same notification.
- [ ] Dispatch claims once; a second dispatch never sends again.
- [ ] Delivered billable captures exactly once.
- [ ] Failed releases exactly once.
- [ ] `billable=false` releases.
- [ ] Duplicate/out-of-order webhooks are ignored safely.
- [ ] Unknown/timeout retains the hold and never auto-retries.
- [ ] Reconciliation can resolve `UNKNOWN` and adjust wallet.
- [ ] Wallet ledger reconciles: available + held + captured + refunds.
- [ ] Batch endpoint covers all active/connected gyms without manual IDs.
- [ ] Webhook routes by `phone_number_id` to the correct gym.
- [ ] Cross-gym webhook cannot update another gym's notification.
- [ ] Concurrency tests: two dispatch calls, two webhook deliveries, two reservations.
- [ ] Load test: 50 gyms × 150 members in one batch.
- [ ] Meta sandbox end-to-end test with a real phone.
- [ ] Kill switch remains off until all of the above pass.

---

## 15. Rollout order

1. **Phase 0 (this document):** lock decisions and disable paid messaging. ✅
2. **Phase 1:** V2 schema, wallet holds, notification lifecycle, reserve/dispatch/cancel, no real Meta send (fake sender) + tests.
3. **Phase 2:** per-gym WhatsApp account storage, encrypted tokens, Meta sender, webhook routing, reconciliation.
4. **Phase 3:** batch tenant discovery, revised n8n workflows, staging dry run.
5. **Phase 4:** admin API/UI, manual subscription billing fields and operations.
6. **Phase 5:** security hardening (rate limits, login throttling, audit, token cleanup, backups verified).
7. **Phase 6:** enable `WHATSAPP_PAID_MESSAGING_ENABLED` for one pilot gym, reconcile one full week, then roll out.

---

## 16. Open decisions requiring product sign-off

1. **Failed messages:** confirm no customer charge for messages that never deliver. (Recommended.)
2. **Stale `SENT` policy:** after 72 hours without a delivery webhook, release the hold or keep it pending manual reconciliation? (Recommended: release only after confirming with Meta; otherwise keep hold and alert.)
3. **Meta billing ownership:** does GymFlow resell messaging at a fixed wallet rate, or pass through cost plus margin? This affects provider-cost reconciliation and refund policy.
4. **Template ownership:** are templates created in each gym's WABA with standard names, or custom per gym?
5. **Country code:** default `91` for 10-digit numbers; confirm if GymFlow will serve gyms outside India.
6. **Wallet funding:** manual top-ups only for MVP, or gateway top-ups later?
7. **Pause policy:** should suspended gyms also stop messaging immediately? (Recommended: yes.)
