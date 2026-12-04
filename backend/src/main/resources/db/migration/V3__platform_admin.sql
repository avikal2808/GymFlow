-- ============================================================================
-- Platform (SUPER_ADMIN) accounts (V3)
--
-- Adds platform-level administrators who are NOT bound to a single gym, widens
-- the role domain, records gym suspension metadata, and adds an append-only
-- administrative audit trail.
--
-- Changes are additive and safe for existing data:
--   * dropping NOT NULL rewrites no rows;
--   * widening the role CHECK only permits more values;
--   * the new role<->gym CHECK is satisfied by every existing row
--     (pre-flight in the implementation plan requires 0 NULL gym_id and
--      0 non-OWNER/STAFF roles before applying);
--   * the new gym columns are nullable; the audit table starts empty.
-- V1 and V2 are untouched.
-- ============================================================================

-- 1. Relax NOT NULL (a role-conditional invariant replaces it) -------------
alter table users alter column gym_id drop not null;

-- 2. Widen the role domain (existing constraint name: chk_users_role) -------
alter table users drop constraint chk_users_role;
alter table users add constraint chk_users_role
    check (role in ('OWNER', 'STAFF', 'SUPER_ADMIN'));

-- 3. Role <-> gym invariant -------------------------------------------------
-- Written to be self-sufficient: a CHECK is satisfied when it evaluates to
-- TRUE *or* NULL, so the explicit `role is not null` conjunct is required to
-- reject a NULL role even if the column's NOT NULL were ever dropped.
--   SUPER_ADMIN  => gym_id must be NULL   (platform account)
--   OWNER/STAFF  => gym_id must be NOT NULL (tenant account)
alter table users add constraint chk_users_role_gym check (
    role is not null and (
        (role = 'SUPER_ADMIN' and gym_id is null)
        or (role in ('OWNER', 'STAFF') and gym_id is not null)
    )
);

-- 4. Gym suspension metadata ------------------------------------------------
alter table gyms add column suspension_reason varchar(500);
alter table gyms add column suspended_at      timestamptz;

-- 5. Append-only administrative audit trail ---------------------------------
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

-- 6. Listing/filter indexes -------------------------------------------------
create index ix_gyms_subscription_status on gyms (subscription_status);
create index ix_gyms_tier                on gyms (tier);
