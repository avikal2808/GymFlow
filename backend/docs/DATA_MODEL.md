# GymFlow Data Model

## Entity relationship diagram

```mermaid
erDiagram
    GYMS ||--o{ USERS : "has accounts"
    GYMS ||--o{ MEMBERS : "owns"
    GYMS ||--o{ MEMBERSHIP_PLANS : "defines"
    GYMS ||--o{ MEMBERSHIPS : "owns"
    GYMS ||--o{ PAYMENTS : "records"
    GYMS ||--|| MESSAGE_WALLETS : "prepaid wallet"
    GYMS ||--o{ WALLET_TRANSACTIONS : "wallet ledger"
    GYMS ||--o{ NOTIFICATION_LOGS : "message log"
    MEMBERS ||--o{ MEMBERSHIPS : "holds"
    MEMBERSHIP_PLANS ||--o{ MEMBERSHIPS : "priced by"
    MEMBERSHIPS ||--o{ PAYMENTS : "paid by"
    USERS ||--o{ REFRESH_TOKENS : "sessions"

    GYMS {
        uuid id PK
        varchar name
        varchar owner_name
        varchar tier
        varchar subscription_status
        int active_member_limit
        timestamptz trial_ends_at
        timestamptz grace_ends_at
        varchar whatsapp_number
        boolean whatsapp_connected
    }

    USERS {
        uuid id PK
        uuid gym_id FK
        varchar name
        varchar email UK
        varchar password_hash
        varchar role
        boolean active
        timestamptz last_login_at
    }

    MEMBERS {
        uuid id PK
        uuid gym_id FK
        varchar name
        varchar phone
        varchar email
        varchar gender
        date date_of_birth
        date join_date
        boolean whatsapp_opt_in
        boolean archived
        timestamptz archived_at
    }

    MEMBERSHIP_PLANS {
        uuid id PK
        uuid gym_id FK
        varchar name
        int duration_months
        numeric price
        boolean archived
    }

    MEMBERSHIPS {
        uuid id PK
        uuid gym_id FK
        uuid member_id FK
        uuid plan_id FK
        varchar plan_name
        int duration_months
        date start_date
        date end_date
        numeric total_fee
        timestamptz cancelled_at
    }

    PAYMENTS {
        uuid id PK
        uuid gym_id FK
        uuid member_id FK
        uuid membership_id FK
        numeric amount
        varchar method
        timestamptz paid_at
    }

    REFRESH_TOKENS {
        uuid id PK
        uuid user_id FK
        varchar token_hash UK
        timestamptz expires_at
        timestamptz revoked_at
    }

    MESSAGE_WALLETS {
        uuid gym_id PK
        numeric balance
        timestamptz updated_at
    }

    WALLET_TRANSACTIONS {
        uuid id PK
        uuid gym_id FK
        varchar type
        numeric amount
        numeric balance_after
    }

    NOTIFICATION_LOGS {
        uuid id PK
        uuid gym_id FK
        uuid member_id FK
        uuid membership_id FK
        varchar type
        varchar status
        varchar provider_message_id
        varchar idempotency_key
        numeric cost
    }
```

## Tables

### `gyms`

The tenant root. Every other tenant-owned table carries `gym_id` with a foreign key to this table and `ON DELETE CASCADE`.

- `tier`: `STARTER` (limit 100) or `PRO` (limit 200). `active_member_limit` is materialised so a gym can be given a custom limit operationally.
- `subscription_status`: `TRIAL`, `ACTIVE`, `PAST_DUE`, `SUSPENDED`, `CANCELLED`. Writes are blocked when suspended/cancelled or when a past-due grace date has passed.
- `whatsapp_number` / `whatsapp_connected` are display and policy fields; the actual Meta credentials live in environment configuration, not the database.
- `version` supports optimistic locking on profile updates.

### `users`

Owner/staff login accounts. Email is unique platform-wide because login is not gym-scoped. The MVP creates only `OWNER` users; `STAFF` exists for future staff logins. Passwords are BCrypt hashes.

### `members`

Member records, soft-archived rather than deleted.

- `phone` stores digits (10–15). Duplicate detection compares the last ten digits so `+91 98765 43210` and `9876543210` collide.
- `archived = true` keeps all history and frees a plan slot. A partial unique index enforces phone uniqueness only among non-archived members.
- `whatsapp_opt_in` gates reminder eligibility.
- Status is derived from memberships at read time; it is not stored.

### `membership_plans`

Reusable plans. Plans are archived, not deleted, so memberships keep a valid FK and the name/fee snapshot stays meaningful.

- `duration_months` is 1–36. Standard plans are 1, 3, 6 and 12.
- `price` is `numeric(12,2)`.
- A partial unique index on `(gym_id, lower(name))` prevents duplicate active plan names.

### `memberships`

One concrete period for a member.

- `start_date` and `end_date` are both inclusive.
- `plan_name`, `duration_months` and `total_fee` are snapshots: editing or archiving a plan never rewrites history.
- `cancelled_at` soft-cancels a mistakenly created period. Cancellation is refused if payments exist.
- `version` supports optimistic locking.
- Overlap prevention is enforced in the service inside a transaction; there is no overlapping-period constraint because cancelled rows may share dates.

### `payments`

Immutable ledger entries.

- Every payment belongs to one membership (`membership_id` is required).
- `amount` must be positive and no greater than the membership's outstanding balance at insertion time.
- There are no update/delete API endpoints. The FK is `ON DELETE RESTRICT` to prevent deleting a membership that has payments.
- `paid_at` can be back-dated; dashboard "today" filtering uses it.

### `refresh_tokens`

Hashed refresh tokens. Only a SHA-256 hash is stored. Tokens rotate on refresh, are revoked on logout and on password change, and expire after `JWT_REFRESH_TTL` (30 days by default).

### `message_wallets`

One prepaid wallet per gym. Row-level pessimistic locking (`SELECT ... FOR UPDATE`) makes message charging safe under concurrent n8n executions. Balance cannot go negative.

### `wallet_transactions`

Append-only ledger of `TOP_UP`, `DEDUCTION`, `REFUND` and `ADJUSTMENT` entries, with the resulting balance for reconciliation.

### `notification_logs`

Audit trail for WhatsApp messages.

- `(gym_id, idempotency_key)` is unique: a reminder occurrence can only be recorded once.
- `provider_message_id` is unique when present, so Meta status webhooks map to exactly one row.
- Status lifecycle: `PENDING → SENT → DELIVERED → READ`, or `FAILED`.
- `cost` records the wallet amount charged.

## Derived member status

```
archived                                 -> ARCHIVED
current membership covering today:
  end_date <= today + 7 days             -> EXPIRING_SOON
  otherwise                              -> ACTIVE
no current, future membership exists     -> UPCOMING
no current, latest membership ended      -> EXPIRED
no memberships at all                    -> NO_PLAN
```

"Today" is `LocalDate.now(clock)` in `APP_TIMEZONE` (default `Asia/Kolkata`).

## Money and dates

- Money is `numeric(12,2)` in INR, rounded HALF_UP at write time.
- Dates use SQL `date`; calendar arithmetic is done in Java with `LocalDate`.
- Timestamps are UTC `timestamptz`; the JDBC timezone is pinned to UTC.
- A membership end date is inclusive. The calculator clamps month-end starts:
  `2026-01-31 + 1 month = 2026-02-28`.

## Indexes

| Index | Purpose |
|---|---|
| `ux_users_email` | Global login lookup |
| `ix_users_gym` | Accounts per gym |
| `ix_members_gym_archived` | Member list per tenant |
| `ux_members_gym_phone_active` | Partial unique phone key `(gym_id, right(phone, 10)) where archived = false` |
| `ix_members_gym_name` | Name search (`lower(name)`) |
| `ux_plans_gym_name_active` | Active plan name uniqueness per gym |
| `ix_memberships_gym_member` | Member history |
| `ix_memberships_gym_end` | Expiry and dashboard queries |
| `ix_payments_gym_paid_at` | Daily collections and ledger pages |
| `ux_refresh_tokens_hash` | Refresh token lookup |
| `ix_wallet_tx_gym_created` | Wallet history |
| `ux_notifications_gym_idempotency` | Exactly-once reminders |
| `ux_notifications_provider_message` | Webhook status mapping |

## Migration workflow

Flyway owns the production schema. The single current migration is:

```
src/main/resources/db/migration/V1__init_schema.sql
```

To change the schema:

1. Add `V2__description.sql` (never edit an applied migration).
2. Update the matching JPA entity.
3. Run `./mvnw test` (H2 generates the schema from entities) and start against PostgreSQL, where Hibernate `ddl-auto=validate` confirms the migration and entities agree.

`V1` is designed for PostgreSQL 14+ and was verified on PostgreSQL 18. The automated tests use H2 in PostgreSQL compatibility mode and do not run Flyway.
