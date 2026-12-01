-- ============================================================================
-- GymFlow initial schema (V1)
--
-- Every tenant-owned table carries a NOT NULL gym_id. The application always
-- derives gym_id from the authenticated JWT and never from request payloads.
--
-- Money is stored as numeric(12,2) in INR. Dates are calendar dates
-- (a membership is inclusive of both start_date and end_date); timestamps are
-- stored in UTC as timestamptz.
-- ============================================================================

create table gyms (
    id                    uuid primary key,
    name                  varchar(120) not null,
    owner_name            varchar(120) not null,
    phone                 varchar(20),
    email                 varchar(160),
    address               varchar(500),
    city                  varchar(80),
    tier                  varchar(20)  not null,
    subscription_status   varchar(20)  not null,
    trial_ends_at         timestamptz,
    grace_ends_at         timestamptz,
    active_member_limit   integer      not null,
    whatsapp_number       varchar(20),
    whatsapp_connected    boolean      not null default false,
    version               bigint       not null default 0,
    created_at            timestamptz  not null,
    updated_at            timestamptz  not null,
    constraint chk_gyms_tier check (tier in ('STARTER', 'PRO')),
    constraint chk_gyms_subscription_status check (subscription_status in
        ('TRIAL', 'ACTIVE', 'PAST_DUE', 'SUSPENDED', 'CANCELLED')),
    constraint chk_gyms_member_limit check (active_member_limit > 0)
);

create table users (
    id             uuid primary key,
    gym_id         uuid         not null references gyms (id) on delete cascade,
    name           varchar(120) not null,
    email          varchar(160) not null,
    password_hash  varchar(100) not null,
    role           varchar(20)  not null,
    active         boolean      not null default true,
    last_login_at  timestamptz,
    version        bigint       not null default 0,
    created_at     timestamptz  not null,
    updated_at     timestamptz  not null,
    constraint ux_users_email unique (email),
    constraint chk_users_role check (role in ('OWNER', 'STAFF'))
);

create index ix_users_gym on users (gym_id);

create table members (
    id               uuid primary key,
    gym_id           uuid          not null references gyms (id) on delete cascade,
    name             varchar(120)  not null,
    phone            varchar(20)   not null,
    email            varchar(160),
    gender           varchar(20),
    date_of_birth    date,
    join_date        date          not null,
    address          varchar(500),
    notes            varchar(1000),
    whatsapp_opt_in  boolean       not null default true,
    archived         boolean       not null default false,
    archived_at      timestamptz,
    created_by       uuid          references users (id) on delete set null,
    version          bigint        not null default 0,
    created_at       timestamptz   not null,
    updated_at       timestamptz   not null,
    constraint chk_members_gender check (gender is null or gender in ('MALE', 'FEMALE', 'OTHER'))
);

create index ix_members_gym_archived on members (gym_id, archived);
create index ix_members_gym_phone on members (gym_id, phone);
create index ix_members_gym_name on members (gym_id, lower(name));
-- Phone numbers are unique per gym among non-archived members, comparing the
-- last ten digits so "+91 98765 43210" and "9876543210" cannot both exist.
-- Archived rows are excluded so a member can be archived and re-added later.
create unique index ux_members_gym_phone_active
    on members (gym_id, right(phone, 10)) where archived = false;

create table membership_plans (
    id               uuid primary key,
    gym_id           uuid          not null references gyms (id) on delete cascade,
    name             varchar(80)   not null,
    duration_months  integer       not null,
    price            numeric(12, 2) not null,
    description      varchar(500),
    archived         boolean       not null default false,
    version          bigint        not null default 0,
    created_at       timestamptz   not null,
    updated_at       timestamptz   not null,
    constraint chk_plans_duration check (duration_months between 1 and 36),
    constraint chk_plans_price check (price >= 0)
);

create index ix_plans_gym on membership_plans (gym_id, archived);
create unique index ux_plans_gym_name_active
    on membership_plans (gym_id, lower(name)) where archived = false;

create table memberships (
    id               uuid primary key,
    gym_id           uuid          not null references gyms (id) on delete cascade,
    member_id        uuid          not null references members (id) on delete cascade,
    plan_id          uuid          references membership_plans (id) on delete set null,
    plan_name        varchar(80)   not null,
    duration_months  integer       not null,
    start_date       date          not null,
    end_date         date          not null,
    total_fee        numeric(12, 2) not null,
    notes            varchar(1000),
    cancelled_at     timestamptz,
    cancelled_reason varchar(500),
    created_by       uuid          references users (id) on delete set null,
    version          bigint        not null default 0,
    created_at       timestamptz   not null,
    updated_at       timestamptz   not null,
    constraint chk_memberships_dates check (end_date >= start_date),
    constraint chk_memberships_fee check (total_fee >= 0)
);

create index ix_memberships_gym_member on memberships (gym_id, member_id, start_date desc);
create index ix_memberships_gym_end on memberships (gym_id, end_date);
create index ix_memberships_member_dates on memberships (member_id, start_date, end_date);

create table payments (
    id             uuid primary key,
    gym_id         uuid          not null references gyms (id) on delete cascade,
    member_id      uuid          not null references members (id) on delete cascade,
    membership_id  uuid          not null references memberships (id) on delete restrict,
    amount         numeric(12, 2) not null,
    method         varchar(20)   not null,
    reference      varchar(120),
    notes          varchar(500),
    paid_at        timestamptz   not null,
    recorded_by    uuid          references users (id) on delete set null,
    version        bigint        not null default 0,
    created_at     timestamptz   not null,
    updated_at     timestamptz   not null,
    constraint chk_payments_amount check (amount > 0),
    constraint chk_payments_method check (method in
        ('CASH', 'UPI', 'BANK_TRANSFER', 'CARD', 'OTHER'))
);

create index ix_payments_gym_paid_at on payments (gym_id, paid_at desc);
create index ix_payments_membership on payments (membership_id);
create index ix_payments_member on payments (member_id, paid_at desc);

create table refresh_tokens (
    id          uuid primary key,
    user_id     uuid        not null references users (id) on delete cascade,
    token_hash  varchar(64) not null,
    expires_at  timestamptz not null,
    revoked_at  timestamptz,
    created_at  timestamptz not null,
    updated_at  timestamptz not null,
    constraint ux_refresh_tokens_hash unique (token_hash)
);

create index ix_refresh_tokens_user on refresh_tokens (user_id);

create table message_wallets (
    gym_id      uuid primary key references gyms (id) on delete cascade,
    balance     numeric(12, 2) not null default 0,
    updated_at  timestamptz    not null,
    constraint chk_wallets_balance check (balance >= 0)
);

create table wallet_transactions (
    id             uuid primary key,
    gym_id         uuid          not null references gyms (id) on delete cascade,
    type           varchar(20)   not null,
    amount         numeric(12, 2) not null,
    balance_after  numeric(12, 2) not null,
    description    varchar(255),
    reference      varchar(120),
    created_by     uuid          references users (id) on delete set null,
    created_at     timestamptz   not null,
    constraint chk_wallet_tx_type check (type in
        ('TOP_UP', 'DEDUCTION', 'REFUND', 'ADJUSTMENT')),
    constraint chk_wallet_tx_amount check (amount <> 0),
    constraint chk_wallet_tx_balance check (balance_after >= 0)
);

create index ix_wallet_tx_gym_created on wallet_transactions (gym_id, created_at desc);

create table notification_logs (
    id                   uuid primary key,
    gym_id               uuid          not null references gyms (id) on delete cascade,
    member_id            uuid          references members (id) on delete set null,
    membership_id        uuid          references memberships (id) on delete set null,
    type                 varchar(30)   not null,
    channel              varchar(20)   not null,
    template_name        varchar(100),
    status               varchar(20)   not null,
    provider_message_id  varchar(100),
    idempotency_key      varchar(160)  not null,
    error_message        varchar(500),
    cost                 numeric(12, 2),
    sent_at              timestamptz,
    delivered_at         timestamptz,
    read_at              timestamptz,
    created_at           timestamptz   not null,
    updated_at           timestamptz   not null,
    constraint ux_notifications_gym_idempotency unique (gym_id, idempotency_key),
    constraint chk_notifications_type check (type in
        ('EXPIRY_7D', 'EXPIRY_3D', 'EXPIRY_1D', 'PAYMENT_REMINDER', 'WELCOME',
         'RENEWAL_CONFIRMATION', 'MANUAL')),
    constraint chk_notifications_status check (status in
        ('PENDING', 'SENT', 'DELIVERED', 'READ', 'FAILED'))
);

create index ix_notifications_gym_created on notification_logs (gym_id, created_at desc);
create index ix_notifications_member on notification_logs (member_id, created_at desc);
create unique index ux_notifications_provider_message
    on notification_logs (provider_message_id) where provider_message_id is not null;
