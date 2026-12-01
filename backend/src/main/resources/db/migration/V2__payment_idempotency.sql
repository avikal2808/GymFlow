-- ============================================================================
-- Payment idempotency (V2)
--
-- The owner-confirmed payment sync (called by n8n after an inbound WhatsApp
-- message) may be retried by the automation layer. A nullable idempotency key
-- lets the backend recognise a replay and return the original result instead of
-- recording the payment twice.
--
-- The key is scoped per gym and only enforced when present, so existing rows and
-- manual payments (which never send a key) are unaffected.
-- ============================================================================

alter table payments add column idempotency_key varchar(160);

create unique index ux_payments_gym_idempotency
    on payments (gym_id, idempotency_key) where idempotency_key is not null;
