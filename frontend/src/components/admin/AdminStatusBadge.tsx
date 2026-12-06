import type { GymTier, NotificationStatus, SubscriptionStatus } from '../../types/api';

export function SubscriptionStatusBadge({ status }: { status: SubscriptionStatus }) {
  const map: Record<SubscriptionStatus, { label: string; cls: string }> = {
    TRIAL: { label: 'TRIAL', cls: 'adm-badge-warning' },
    ACTIVE: { label: 'ACTIVE', cls: 'adm-badge-success' },
    PAST_DUE: { label: 'PAST DUE', cls: 'adm-badge-warning' },
    SUSPENDED: { label: 'SUSPENDED', cls: 'adm-badge-danger' },
    CANCELLED: { label: 'CANCELLED', cls: 'adm-badge-neutral' },
  };
  const cfg = map[status] ?? { label: status, cls: 'adm-badge-neutral' };
  return (
    <span className={`adm-badge ${cfg.cls}`}>
      <span className="adm-badge-dot" aria-hidden="true" />
      <span>{cfg.label}</span>
    </span>
  );
}

export function NotificationStatusBadge({ status }: { status: NotificationStatus }) {
  const map: Record<NotificationStatus, { label: string; cls: string }> = {
    PENDING: { label: 'PENDING', cls: 'adm-badge-neutral' },
    SENT: { label: 'SENT', cls: 'adm-badge-info' },
    DELIVERED: { label: 'DELIVERED', cls: 'adm-badge-info' },
    READ: { label: 'READ', cls: 'adm-badge-success' },
    FAILED: { label: 'FAILED', cls: 'adm-badge-danger' },
  };
  const cfg = map[status] ?? { label: status, cls: 'adm-badge-neutral' };
  return (
    <span className={`adm-badge ${cfg.cls}`}>
      <span className="adm-badge-dot" aria-hidden="true" />
      <span>{cfg.label}</span>
    </span>
  );
}

export function TierBadge({ tier }: { tier: GymTier }) {
  return (
    <span className={`adm-badge ${tier === 'PRO' ? 'adm-badge-info' : 'adm-badge-neutral'}`}>
      <span>{tier}</span>
    </span>
  );
}
