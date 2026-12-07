-- ============================================================================
-- Performance indexes (V5)
--
-- Additive only: two indexes, no table or column changes. V1–V4 are untouched.
--
-- 1. ix_gyms_created_at
--    The Super Admin gym directory (AdminGymService.listGyms) pages the whole
--    gym table sorted by created_at descending, with no tenant predicate. This
--    index matches that ORDER BY so listing does not sort the full table.
--
-- 2. ix_notifications_failed_created
--    The cross-tenant failure feed (AdminNotificationQueryService.failures)
--    filters status = 'FAILED' and orders by created_at descending. A partial
--    index keeps the structure limited to failing rows and matches the sort
--    order exactly.
--
-- No duplication: V1 indexes notification_logs by (gym_id, created_at desc) and
-- (member_id, created_at desc); V3 indexes gyms by (subscription_status) and
-- (tier). Neither covers these two access paths.
-- ============================================================================

-- 1. Gym directory listing: order by created_at desc ------------------------
create index ix_gyms_created_at on gyms (created_at desc);

-- 2. Notification failure feed: status = 'FAILED', order by created_at desc --
create index ix_notifications_failed_created
    on notification_logs (created_at desc)
    where status = 'FAILED';
