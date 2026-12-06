import type { GymTier, NotificationStatus, NotificationType, SubscriptionStatus } from './api';

export interface AdminDashboardResponse {
  totalGyms: number;
  trialGyms: number;
  activeGyms: number;
  pastDueGyms: number;
  suspendedGyms: number;
  cancelledGyms: number;
  totalMembers: number;
  totalUsers: number;
  totalNotifications: number;
  failedNotifications: number;
}

export interface AdminGymSummary {
  id: string;
  name: string;
  ownerName: string;
  city: string | null;
  tier: GymTier;
  activeMemberLimit: number;
  subscriptionStatus: SubscriptionStatus;
  trialEndsAt: string | null;
  graceEndsAt: string | null;
  suspensionReason: string | null;
  suspendedAt: string | null;
  createdAt: string;
}

export interface AdminGymOwner {
  id: string;
  name: string;
  email: string;
  role: string;
  active: boolean;
  lastLoginAt: string | null;
}

export interface AdminGymDetail {
  id: string;
  name: string;
  ownerName: string;
  phone: string | null;
  email: string | null;
  address: string | null;
  city: string | null;
  tier: GymTier;
  activeMemberLimit: number;
  activeMembers: number;
  remaining: number;
  subscriptionStatus: SubscriptionStatus;
  trialEndsAt: string | null;
  graceEndsAt: string | null;
  writesAllowed: boolean;
  suspensionReason: string | null;
  suspendedAt: string | null;
  whatsappNumber: string | null;
  whatsappConnected: boolean;
  createdAt: string;
  owners: AdminGymOwner[];
}

export interface SuspendGymRequest {
  reason: string;
}

export interface AdminUpdateSubscriptionRequest {
  status?: SubscriptionStatus;
  tier?: GymTier;
  graceEndsAt?: string | null;
  reason?: string | null;
}

export interface AdminAuditEntry {
  id: string;
  actorType: 'ADMIN' | 'SYSTEM';
  actorUserId: string | null;
  actorEmail: string | null;
  gymId: string | null;
  action: string;
  reason: string | null;
  details: string | null;
  createdAt: string;
}

export interface AdminNotificationEntry {
  id: string;
  gymId: string;
  gymName: string | null;
  memberId: string | null;
  type: NotificationType;
  status: NotificationStatus;
  errorMessage: string | null;
  cost: number | null;
  sentAt: string | null;
  createdAt: string;
}
