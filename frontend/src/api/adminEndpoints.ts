import { apiRequest } from './client';
import { toQuery } from './endpoints';
import type { NotificationResponse, NotificationStatus, PageResponse, SubscriptionStatus, GymTier } from '../types/api';
import type {
  AdminAuditEntry,
  AdminDashboardResponse,
  AdminGymDetail,
  AdminGymSummary,
  AdminNotificationEntry,
  AdminUpdateSubscriptionRequest,
  SuspendGymRequest,
} from '../types/admin';

const base = '/api/admin';

export interface AdminGymsQuery {
  page?: number;
  size?: number;
  q?: string;
  status?: SubscriptionStatus | '';
  tier?: GymTier | '';
}

export interface AdminAuditQuery {
  page?: number;
  size?: number;
  gymId?: string;
  action?: string;
  from?: string;
  to?: string;
}

export interface AdminNotificationFailuresQuery {
  page?: number;
  size?: number;
  gymId?: string;
  since?: string;
}

export interface AdminGymNotificationsQuery {
  page?: number;
  size?: number;
  status?: NotificationStatus | '';
}

export const adminApi = {
  dashboard: () => apiRequest<AdminDashboardResponse>(`${base}/dashboard`),

  listGyms: (q: AdminGymsQuery = {}) =>
    apiRequest<PageResponse<AdminGymSummary>>(
      `${base}/gyms${toQuery({
        page: q.page,
        size: q.size,
        q: q.q?.trim() || undefined,
        status: q.status || undefined,
        tier: q.tier || undefined,
      })}`,
    ),

  gym: (gymId: string) => apiRequest<AdminGymDetail>(`${base}/gyms/${gymId}`),

  activate: (gymId: string) =>
    apiRequest<AdminGymDetail>(`${base}/gyms/${gymId}/activate`, { method: 'POST' }),

  suspend: (gymId: string, body: SuspendGymRequest) =>
    apiRequest<AdminGymDetail>(`${base}/gyms/${gymId}/suspend`, { method: 'POST', body }),

  reactivate: (gymId: string) =>
    apiRequest<AdminGymDetail>(`${base}/gyms/${gymId}/reactivate`, { method: 'POST' }),

  updateSubscription: (gymId: string, body: AdminUpdateSubscriptionRequest) =>
    apiRequest<AdminGymDetail>(`${base}/gyms/${gymId}/subscription`, { method: 'PATCH', body }),

  audit: (q: AdminAuditQuery = {}) =>
    apiRequest<PageResponse<AdminAuditEntry>>(
      `${base}/audit${toQuery({
        page: q.page,
        size: q.size,
        gymId: q.gymId || undefined,
        action: q.action?.trim() || undefined,
        from: q.from || undefined,
        to: q.to || undefined,
      })}`,
    ),

  notificationFailures: (q: AdminNotificationFailuresQuery = {}) =>
    apiRequest<PageResponse<AdminNotificationEntry>>(
      `${base}/notifications/failures${toQuery({
        page: q.page,
        size: q.size,
        gymId: q.gymId || undefined,
        since: q.since || undefined,
      })}`,
    ),

  gymNotifications: (gymId: string, q: AdminGymNotificationsQuery = {}) =>
    apiRequest<PageResponse<NotificationResponse>>(
      `${base}/gyms/${gymId}/notifications${toQuery({
        page: q.page,
        size: q.size,
        status: q.status || undefined,
      })}`,
    ),

  deactivateAdmin: (userId: string) =>
    apiRequest<void>(`${base}/admins/${userId}/deactivate`, { method: 'POST' }),
};
