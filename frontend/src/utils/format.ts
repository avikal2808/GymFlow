import type { MemberStatus, NotificationStatus, NotificationType, PeriodStatus } from '../types/api';

const inrFormatter = new Intl.NumberFormat('en-IN', {
  maximumFractionDigits: 0,
});

const MONTHS = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];

export function formatInr(amount: number): string {
  return `₹${inrFormatter.format(Math.round(amount))}`;
}

export function formatDate(isoDateOrInstant: string | null | undefined): string {
  if (!isoDateOrInstant) return '—';
  const d = new Date(isoDateOrInstant.length === 10 ? `${isoDateOrInstant}T00:00:00` : isoDateOrInstant);
  if (Number.isNaN(d.getTime())) return isoDateOrInstant;
  const day = String(d.getDate()).padStart(2, '0');
  const mon = MONTHS[d.getMonth()];
  const year = d.getFullYear();
  return `${day} ${mon} ${year}`;
}

export function formatDateTime(isoInstant: string | null | undefined): string {
  if (!isoInstant) return '—';
  const d = new Date(isoInstant);
  if (Number.isNaN(d.getTime())) return isoInstant;
  const time = d.toLocaleTimeString('en-IN', { hour: '2-digit', minute: '2-digit', hour12: true });
  return `${formatDate(isoInstant)}, ${time.toUpperCase()}`;
}

export function formatPhone(phone: string | null | undefined): string {
  if (!phone) return '—';
  const digits = phone.replace(/\D/g, '').slice(-10);
  if (digits.length === 10) {
    return `+91 ${digits.slice(0, 5)} ${digits.slice(5)}`;
  }
  return phone;
}

export function getInitials(name: string): string {
  const parts = name.trim().split(/\s+/).filter(Boolean);
  if (parts.length === 0) return 'GF';
  if (parts.length === 1) return parts[0].slice(0, 2).toUpperCase();
  return `${parts[0][0]}${parts[parts.length - 1][0]}`.toUpperCase();
}

export function getMemberStatusBadge(status: MemberStatus): { label: string; tone: string } {
  switch (status) {
    case 'ACTIVE':
      return { label: 'ACTIVE', tone: 'badge-success' };
    case 'EXPIRING_SOON':
      return { label: 'EXPIRING SOON', tone: 'badge-warning' };
    case 'EXPIRED':
      return { label: 'EXPIRED', tone: 'badge-error' };
    case 'UPCOMING':
      return { label: 'UPCOMING', tone: 'badge-neutral' };
    case 'ARCHIVED':
      return { label: 'ARCHIVED', tone: 'badge-neutral' };
    case 'NO_PLAN':
    default:
      return { label: 'NO PLAN', tone: 'badge-neutral' };
  }
}

export function getPeriodStatusBadge(status: PeriodStatus): { label: string; tone: string } {
  switch (status) {
    case 'ACTIVE':
      return { label: 'ACTIVE', tone: 'badge-success' };
    case 'EXPIRING_SOON':
      return { label: 'EXPIRING SOON', tone: 'badge-warning' };
    case 'EXPIRED':
      return { label: 'EXPIRED', tone: 'badge-error' };
    case 'CANCELLED':
      return { label: 'CANCELLED', tone: 'badge-error' };
    case 'UPCOMING':
    default:
      return { label: 'UPCOMING', tone: 'badge-neutral' };
  }
}

export function getNotificationTypeLabel(type: NotificationType): string {
  switch (type) {
    case 'EXPIRY_7D':
      return '7-Day Expiry';
    case 'EXPIRY_3D':
      return '3-Day Expiry';
    case 'EXPIRY_1D':
      return '1-Day Expiry';
    case 'PAYMENT_REMINDER':
      return 'Payment Due';
    case 'WELCOME':
      return 'Welcome';
    case 'RENEWAL_CONFIRMATION':
      return 'Renewal';
    case 'MANUAL':
      return 'Manual';
  }
}

export function getNotificationStatusTone(status: NotificationStatus): string {
  switch (status) {
    case 'READ':
    case 'DELIVERED':
      return 'badge-success';
    case 'FAILED':
      return 'badge-error';
    case 'PENDING':
    case 'SENT':
    default:
      return 'badge-neutral';
  }
}
