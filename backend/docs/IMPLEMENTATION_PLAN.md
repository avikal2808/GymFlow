# GymFlow Gap Analysis & Implementation Plan

**Based on:** [BACKEND_AUDIT.md](BACKEND_AUDIT.md)  
**Date:** 28 November 2026  
**Rule:** Preserve working REST/business functionality; add only the missing WhatsApp-first layer. Do not implement wallet deductions.

---

## 1. Gap summary

| Priority | Gap | Action |
|---|---|---|
| P0 | No owner WhatsApp identity mapping | Add verified phone→user→gym mapping |
| P0 | No central/gym sender configuration | Add `whatsapp_senders`, encrypted tokens, admin endpoints |
| P0 | No inbound owner messages | Extend webhook, store inbound idempotently, async process |
| P0 | No outbound Meta client | Add backend sender with central/gym selection |
| P0 | No AI command layer | Add provider-agnostic parser, strict schema, fallback |
| P1 | No confirmation/cancellation flow | Add pending `ai_commands`, expiry, execution guard |
| P1 | No WhatsApp member/payment/renewal commands | Reuse `MemberService`, `MembershipService`, `PaymentService` |
| P2 | No daily owner reports | Reuse dashboard data; send via central sender |
| P2 | No batch discovery/recovery | Add batch eligibility and report catch-up endpoints |
| P2 | No usage tracking for both channels | Add `whatsapp_messages` transport/usage ledger; no wallet |
| P3 | No audit/rate limiting/Render | Add audit events, hardening, `render.yaml` |

---

## 2. Target component layout

```
com.gymflow.backend
├── domain/
│   ├── WhatsAppSender, SenderType, SenderStatus
│   ├── OwnerWhatsAppIdentity
│   ├── WhatsAppInboundMessage, InboundProcessingStatus
│   ├── AiCommand, AiCommandStatus, CommandIntent
│   ├── WhatsAppMessage, MessageDirection, MessageKind, MessageStatus
│   └── AuditEvent
├── repository/
│   ├── WhatsAppSenderRepository
│   ├── OwnerWhatsAppIdentityRepository
│   ├── WhatsAppInboundMessageRepository
│   ├── AiCommandRepository
│   ├── WhatsAppMessageRepository
│   └── AuditEventRepository
├── whatsapp/
│   ├── WhatsAppCredentialCipher
│   ├── WhatsAppSenderService
│   ├── MetaWhatsAppClient
│   ├── WhatsAppMessageService
│   ├── WhatsAppInboundService
│   ├── WhatsAppWebhookRouter
│   └── OwnerIdentityService
├── ai/
│   ├── AiProperties
│   ├── AiCommandParser (interface)
│   ├── OpenAiCommandParser
│   ├── RuleBasedCommandParser
│   ├── ParsedCommand
│   └── AiCommandValidator
├── command/
│   ├── OwnerCommandService
│   ├── OwnerCommandExecutor
│   ├── PendingCommandService
│   └── TenantExecutionContext
├── report/
│   └── OwnerReportService
├── web/
│   ├── InternalWhatsAppController
│   ├── InternalReportController
│   └── (extend) WhatsAppWebhookController
├── web/dto/
│   ├── WhatsAppDtos
│   ├── AiCommandDtos
│   └── ReportDtos
└── config/
    ├── AiConfig / AsyncConfig
```

Existing controllers/services remain; new endpoints are additive.

---

## 3. Database migration `V2`

Additive only. No edits to `V1`.

### 3.1 `whatsapp_senders`

- `id`, `sender_type` (`CENTRAL`/`GYM`), `gym_id` nullable.
- `waba_id`, `phone_number_id` (unique), `display_phone_number`, `verified_name`.
- `access_token_encrypted`, `token_expires_at`.
- `status`, `last_error`, `last_verified_at`.
- `version`, timestamps.
- Check: CENTRAL has null gym; GYM has non-null gym.
- Partial unique index for one CENTRAL sender.
- Index `(gym_id, status)`.

### 3.2 `owner_whatsapp_identities`

- `id`, `user_id`, `gym_id`, `phone_number`, `role`.
- `verified`, `active`, `verified_at`, timestamps.
- Unique `(phone_number, gym_id)`; index `(phone_number)`.

### 3.3 `whatsapp_inbound_messages`

- `id`, `provider_message_id` unique, `sender_phone_number`, `recipient_phone_number_id`, `message_type`, `text_body`, `raw_payload`.
- `received_at`, `processing_status`, `owner_identity_id`, `gym_id`, `error_message`, timestamps.
- Indexes on sender/created and status/created.

### 3.4 `ai_commands`

- `id`, `gym_id`, `owner_user_id`, `inbound_message_id` unique, `intent`, `extracted_data` text/JSON, `summary_text`.
- `status`, `confirmation_expires_at`, `confirmation_provider_message_id`, `execution_result`, `error_message`, timestamps.
- Index `(gym_id,status,expires)`, `(owner_user_id,created_at)`.

### 3.5 `whatsapp_messages`

Transport/usage ledger for both channels.

- `id`, `gym_id` nullable, `direction`, `sender_type`.
- `sender_phone_number_id`, `recipient_phone_number`, `provider_message_id` unique.
- `notification_log_id` nullable, `ai_command_id` nullable, `message_kind`, `template_name`.
- `status`, `error_message`, `provider_billable`, `pricing_category`, `provider_cost`, `cost_source`.
- `sent_at`, `delivered_at`, `read_at`, `failed_at`, `reconciliation_status`, timestamps.
- Indexes `(gym_id,created_at)`, `(provider_message_id)` unique, `(ai_command_id)`.

### 3.6 `audit_events`

- `id`, `gym_id` nullable, `actor_type`, `actor_id`, `action`, `entity_type`, `entity_id`, `details`, `request_id`, `created_at`.

### 3.7 Optional

- `notification_logs.whatsapp_message_id` nullable FK.
- `gyms.subscription_*` for manual GymFlow billing (separate from member payments).

### 3.8 Migration safety

- PostgreSQL and H2 compatible (avoid PostgreSQL-only expressions in new tables).
- All new columns nullable/defaulted.
- No destructive operations.
- Validate with Flyway on scratch PostgreSQL and Hibernate `ddl-auto=validate`.
- Tests use H2 `create-drop` from entities; add entities with matching constraints.

---

## 4. Sender model

### 4.1 Two channels, one table, strict separation

- `CENTRAL`: exactly one active row; used for owner replies, confirmations, reports, alerts.
- `GYM`: one per gym; used for member reminders only.
- A gym member reminder **must** use the member's gym sender.
- If a gym sender is missing/disconnected, return `409 WHATSAPP_NOT_CONNECTED`; never fall back to central.
- Credentials encrypted with AES-GCM using `WHATSAPP_CREDENTIAL_KEY`; never logged or returned.

### 4.2 Meta client

- `MetaWhatsAppClient` posts to `/{phone-number-id}/messages`.
- Supports text and template messages.
- Captures provider message id.
- Maps 4xx to a provider rejection, timeouts to `UNKNOWN`/retryable error.
- Does not charge a wallet.
- Reads sender credentials only server-side.

### 4.3 Admin endpoints

| Method | Path | Purpose |
|---|---|---|
| GET | `/api/internal/whatsapp/senders` | List sender metadata (tokens masked) |
| PUT | `/api/internal/whatsapp/senders/central` | Configure/replace central sender |
| PUT | `/api/internal/whatsapp/senders/gyms/{gymId}` | Configure gym sender |
| DELETE | `/api/internal/whatsapp/senders/gyms/{gymId}` | Disconnect gym sender |
| POST | `/api/internal/whatsapp/owner-identities` | Map/verify owner phone |
| GET | `/api/internal/whatsapp/owner-identities?gymId=` | List mappings |
| POST | `/api/internal/whatsapp/owner-identities/{id}/revoke` | Revoke mapping |

All require `X-Internal-Api-Key`.

---

## 5. Inbound webhook flow

1. Existing `WebhookSignatureFilter` verifies HMAC.
2. `WhatsAppWebhookService` reads `metadata.phone_number_id`.
3. Resolve sender:
   - `CENTRAL` → inbound owner message.
   - `GYM` → member-facing statuses (and later inbound member replies, if enabled).
4. For central inbound:
   - Extract `messages[]`; ignore unsupported types with a safe reply/status.
   - Store `whatsapp_inbound_messages` by unique `provider_message_id`.
   - Return `200 EVENT_RECEIVED` immediately.
   - Process asynchronously (configurable; synchronous in tests) to avoid webhook timeouts.
5. Owner resolution:
   - Normalize `from`.
   - Find verified, active `owner_whatsapp_identities`.
   - No identity → store `IGNORED`/`REJECTED`; no command execution.
   - Multiple gyms → ask for explicit gym selection; do not guess.
6. Pending confirmation:
   - If owner has a non-expired `AWAITING_CONFIRMATION` command, interpret yes/no/cancel before parsing a new command.
   - Expired → mark `EXPIRED`; never execute.
7. Otherwise parse command.
8. Store `ai_commands` with summary; send summary via central sender.
9. Owner confirms; execute exactly once; send result.
10. All steps write audit/transport records.

### 5.1 Status monotonicity

`whatsapp_messages` status only moves forward:
`PENDING < SENT < DELIVERED < READ`; `FAILED` terminal; unknown ids ignored. Duplicate/out-of-order events are no-ops. Existing `notification_logs` status handler should also be made monotonic or left as legacy (new usage ledger is authoritative for new messages).

---

## 6. AI command layer

### 6.1 Provider strategy

- `AiCommandParser` interface.
- `OpenAiCommandParser`: OpenAI-compatible `/chat/completions`, JSON response format, strict system prompt.
- `RuleBasedCommandParser`: deterministic fallback for known patterns, used when AI is disabled/unavailable and in tests.
- No AI framework dependency; use Spring `RestClient`.
- Config:
  - `AI_ENABLED`
  - `AI_BASE_URL`
  - `AI_API_KEY`
  - `AI_MODEL`
  - `AI_TIMEOUT`
- Live AI is **NEEDS VERIFICATION** without a real key.

### 6.2 Validated schema

```json
{
  "intent": "CREATE_MEMBER",
  "confidence": 0.92,
  "fields": {
    "name": "Rahul Sharma",
    "phone": "9876543210",
    "plan": "Monthly",
    "fee": 1000,
    "paid": 700,
    "paymentMode": "CASH"
  },
  "missingFields": [],
  "clarification": null
}
```

Allowed intents:

- `CREATE_MEMBER`
- `RECORD_PAYMENT`
- `RENEW_MEMBERSHIP`
- `GET_DAILY_COLLECTION`
- `GET_OUTSTANDING_PAYMENTS`
- `CANCEL`
- `UNKNOWN`

Server-side validation:

- Intent must be one of the allowed values.
- Gym comes only from verified identity/session, never from AI.
- Plan must exist and be active in that gym.
- Amounts must be positive; payment ≤ outstanding.
- Phone normalized; duplicate checks via existing service.
- Missing fields → focused clarification, no execution.
- AI output cannot contain SQL/ids used directly.

### 6.3 Confirmation

Summary example:

```
I understood:
Name: Rahul Sharma
Phone: 9876543210
Plan: Monthly
Fee: INR 1,000
Paid: INR 700
Outstanding: INR 300

Should I save this member? Reply YES to confirm or NO to cancel.
```

Rules:

- Pending command stores `gym_id`, owner, inbound message, intent, extracted data, summary, expiry.
- Only explicit confirm/cancel accepted.
- Expired command cannot execute.
- Executing/completed command cannot execute again.
- Duplicate inbound webhook does not create a second command.
- Execution uses a single transaction and existing services.
- Result/audit recorded; central reply sent.

### 6.4 Command execution

`TenantExecutionContext` sets a synthetic `AuthPrincipal(userId, gymId, role)` derived from the verified identity, then calls existing services. It clears the context in `finally`.

| Intent | Reused services |
|---|---|
| CREATE_MEMBER | `MemberService.create`, `MembershipService.activate`, `PaymentService.record` |
| RECORD_PAYMENT | `MemberRepository` lookup + `PaymentService.record` |
| RENEW_MEMBERSHIP | `MembershipService.renew` |
| GET_DAILY_COLLECTION | `DashboardService`/report service |
| GET_OUTSTANDING_PAYMENTS | `MembershipInsightsService`/repositories |

No duplicate membership/payment rules.

---

## 7. Daily owner reports

### 7.1 Data

Reuse `DashboardService` and add:

- New members today.
- Payments recorded today (count).
- Expiring soon/expired.
- Collections/outstanding.
- Per-gym only.

### 7.2 Endpoints

| Method | Path | Purpose |
|---|---|---|
| POST | `/api/internal/reports/daily` | Send today's or a specified date's report |
| GET | `/api/internal/reports/daily/preview?gymId=&date=` | Return report JSON without sending |
| GET | `/api/internal/gyms/discover?status=&page=&size=` | Paginated active gyms for n8n |
| GET | `/api/internal/reminders/eligible/batch` | Cross-gym eligible reminders |

- `POST /reports/daily` with no `gymId` processes all active gyms in pages.
- Idempotency key: `DAILY_REPORT:{gymId}:{date}:{userId}`; duplicate send is skipped.
- Send via central sender only.
- Missing central sender → `409 CENTRAL_SENDER_NOT_CONFIGURED`; report remains retryable.
- n8n downtime recovery: endpoint accepts a past `date` and skips already-sent reports.

### 7.3 n8n workflow

- Cron calls report endpoint.
- Cron calls batch eligibility, then new reminder dispatch endpoint (P2).
- n8n holds only the internal API key; no Meta credentials.
- All business calculations remain in Spring Boot.

---

## 8. Reminder dispatch (P2)

Add a new endpoint rather than changing the legacy gated `record` flow:

| Method | Path | Purpose |
|---|---|---|
| POST | `/api/internal/reminders/dispatch` | Calculate eligible reminders and send them via each gym's sender |

- Selects sender by `membership.gymId`.
- Uses approved template name/language.
- Creates `whatsapp_messages` + `notification_logs` linkage.
- Idempotency key prevents duplicate sends.
- No wallet charge.
- Missing gym sender → skip/`409`, never central fallback.
- Existing `POST /api/internal/notifications` remains gated/legacy and is not used by new n8n flows.

---

## 9. Usage tracking, not billing

`whatsapp_messages` stores:

- Direction, sender type/id, recipient, provider id.
- Delivery status and timestamps.
- `provider_billable`, `pricing_category`, `provider_cost`, `cost_source`, `reconciliation_status`.
- No wallet balance, holds, deductions or customer charges.

Existing wallet tables/code remain untouched and are not used by new messaging flows. The gate remains off.

---

## 10. Security controls

- Verified owner identity required; unknown senders rejected.
- AI output never supplies gym/user identity.
- Synthetic context only from verified mapping; cleared after execution.
- Central vs gym sender enforced by type; gym reminders never use central.
- Tokens encrypted at rest; never in logs/frontend/API responses.
- Webhook HMAC retained.
- Inbound message idempotency by provider message id.
- Monotonic status updates.
- Confirmation expiry and replay prevention.
- Audit events for mappings, sender changes, command execution and reports.
- Rate limiting/login throttling remains P3.
- Add Render secrets/env documentation.

---

## 11. API additions summary

### Internal

- Sender config CRUD.
- Owner identity mapping/revoke.
- Batch gym discovery.
- Batch reminder eligibility.
- Reminder dispatch.
- Daily report preview/send.
- Command/notification status inspection.

### Webhook

- Extend existing `/api/webhooks/whatsapp` for central inbound messages and sender routing.

### No new public owner endpoints

The React frontend continues using existing JWT endpoints. WhatsApp command execution is internal to the backend.

---

## 12. Test plan

| Category | Tests |
|---|---|
| Existing regression | Full current suite must remain green |
| Owner identity | Valid mapping accepted; unknown phone rejected; inactive/revoked rejected; multiple gyms require selection |
| Webhook | Invalid signature; duplicate inbound message; unsupported type; sender routing; async/synchronous processing |
| AI parser | Each intent; missing fields; malicious prompt; invalid JSON; fallback parser |
| Confirmation | Confirm once; duplicate confirm; expiry; cancel; no execution before confirm |
| Commands | Create member+membership+partial payment; duplicate member; payment full/partial/overpay; renewal; report/outstanding |
| Sender routing | Central replies use central; reminders use gym; missing gym sender blocks; cross-gym token isolation |
| Reports | Per-gym scoping; correct counts/collections; duplicate report skipped; past-date recovery |
| Usage | Inbound/outbound records; provider ids; status monotonic; billable/category; no wallet movement |
| Security | Cross-tenant access; credential masking; audit records; no tokens in responses/logs |

Tests use a fake `MetaWhatsAppClient`/sender bean and the deterministic parser; live Meta/AI remain NEEDS VERIFICATION.

---

## 13. Delivery phases

| Phase | Deliverable | Acceptance |
|---|---|---|
| P0.1 | V2 migration + entities/repos | Flyway on PG; H2 tests boot |
| P0.2 | Credential cipher + sender admin | Tokens encrypted/masked; central/gym uniqueness |
| P0.3 | Owner identity + admin | Verified mapping; unknown rejected |
| P0.4 | Meta client + transport ledger | Fake sender tests; central/gym selection |
| P0.5 | Inbound webhook/store/idempotency | Duplicate safe; async processing |
| P1.1 | AI parser + validator | Fallback + provider; schema only |
| P1.2 | Pending commands/confirmation | No duplicate/expired execution |
| P1.3 | Command executor | Reuses services; tenant context verified |
| P2.1 | Daily reports | Per-gym, central only, idempotent |
| P2.2 | Reminder dispatch/batch | Gym sender only; no wallet |
| P2.3 | n8n recovery | Past-date reports; batch pagination |
| P3 | Audit/hardening/Render/docs | Security checks; deployment blueprint |

---

## 14. External dependencies / blockers

- Meta app, WABA approval, central number credentials, per-gym Embedded Signup.
- AI provider API key/model selection.
- Render account/DB.
- Live Meta billing arrangement and template approval.

These are marked **NEEDS VERIFICATION** and are not fabricated. Code will be built against interfaces and fakes so it is testable without them.

---

## 15. Explicit non-goals for this implementation

- No wallet deductions or customer message charges.
- No AI-generated SQL or direct AI database access.
- No rebuild of existing member/membership/payment logic.
- No central sender fallback for gym reminders.
- No deletion of existing data or V1 edits.
