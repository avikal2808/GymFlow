import { apiDownloadCsv, apiRequest } from './client';
import type {
  AuthResponse,
  CancelMembershipRequest,
  ChangePasswordRequest,
  CreateMemberRequest,
  CreateMembershipRequest,
  CreatePlanRequest,
  CsvImportResponse,
  DashboardSummaryResponse,
  GymResponse,
  GymUsageResponse,
  LoginRequest,
  MemberProfileResponse,
  MemberResponse,
  MemberStatus,
  MembershipResponse,
  MeResponse,
  NotificationResponse,
  NotificationStatus,
  NotificationType,
  PageResponse,
  PaymentMethod,
  PaymentResponse,
  PlanResponse,
  RecordPaymentRequest,
  RenewalQuoteResponse,
  RenewMembershipRequest,
  UpdateGymRequest,
  UpdateMemberRequest,
  UpdatePlanRequest,
  WalletResponse,
  WalletTransactionResponse,
} from '../types/api';

export function toQuery(params: Record<string, string | number | boolean | undefined>): string {
  const sp = new URLSearchParams();
  Object.entries(params).forEach(([k, v]) => {
    if (v !== undefined && v !== '') {
      sp.set(k, String(v));
    }
  });
  const s = sp.toString();
  return s ? `?${s}` : '';
}

export const authApi = {
  login: (payload: LoginRequest) =>
    apiRequest<AuthResponse>('/api/auth/login', { method: 'POST', body: payload, skipAuth: true }),
  refresh: (refreshToken: string) =>
    apiRequest<AuthResponse>('/api/auth/refresh', {
      method: 'POST',
      body: { refreshToken },
      skipAuth: true,
    }),
  logout: (refreshToken: string) =>
    apiRequest<void>('/api/auth/logout', {
      method: 'POST',
      body: { refreshToken },
      skipAuth: true,
    }),
  me: () => apiRequest<MeResponse>('/api/auth/me'),
  changePassword: (payload: ChangePasswordRequest) =>
    apiRequest<void>('/api/auth/change-password', { method: 'POST', body: payload }),
};

export const gymApi = {
  get: () => apiRequest<GymResponse>('/api/gym'),
  update: (payload: UpdateGymRequest) =>
    apiRequest<GymResponse>('/api/gym', { method: 'PUT', body: payload }),
  usage: () => apiRequest<GymUsageResponse>('/api/gym/usage'),
};

export const dashboardApi = {
  summary: () => apiRequest<DashboardSummaryResponse>('/api/dashboard/summary'),
};

export interface MemberListParams {
  q?: string;
  status?: MemberStatus;
  archived?: boolean;
  page?: number;
  size?: number;
  sort?: 'name' | 'joinDate' | 'createdAt' | 'status' | 'outstanding' | 'expiry';
  direction?: 'asc' | 'desc';
}

export const membersApi = {
  list: (params: MemberListParams = {}) =>
    apiRequest<PageResponse<MemberResponse>>(`/api/members${toQuery({ ...params })}`),
  get: (memberId: string) => apiRequest<MemberResponse>(`/api/members/${memberId}`),
  profile: (memberId: string) =>
    apiRequest<MemberProfileResponse>(`/api/members/${memberId}/profile`),
  create: (payload: CreateMemberRequest) =>
    apiRequest<MemberResponse>('/api/members', { method: 'POST', body: payload }),
  update: (memberId: string, payload: UpdateMemberRequest) =>
    apiRequest<MemberResponse>(`/api/members/${memberId}`, { method: 'PUT', body: payload }),
  archive: (memberId: string) =>
    apiRequest<MemberResponse>(`/api/members/${memberId}/archive`, { method: 'POST' }),
  restore: (memberId: string) =>
    apiRequest<MemberResponse>(`/api/members/${memberId}/restore`, { method: 'POST' }),
  downloadImportTemplate: () =>
    apiDownloadCsv('/api/members/import/template', 'gymflow-member-import-template.csv'),
  importCsv: (file: File) => {
    const form = new FormData();
    form.append('file', file);
    return apiRequest<CsvImportResponse>('/api/members/import', {
      method: 'POST',
      body: form,
      isMultipart: true,
    });
  },
  exportCsv: (params: { q?: string; status?: MemberStatus; archived?: boolean } = {}) => {
    const today = new Date().toISOString().slice(0, 10);
    return apiDownloadCsv(
      `/api/members/export${toQuery({ ...params })}`,
      `gymflow-members-${today}.csv`,
    );
  },
};

export const plansApi = {
  list: (includeArchived = false) =>
    apiRequest<PlanResponse[]>(`/api/plans${toQuery({ includeArchived })}`),
  create: (payload: CreatePlanRequest) =>
    apiRequest<PlanResponse>('/api/plans', { method: 'POST', body: payload }),
  update: (planId: string, payload: UpdatePlanRequest) =>
    apiRequest<PlanResponse>(`/api/plans/${planId}`, { method: 'PUT', body: payload }),
  archive: (planId: string) =>
    apiRequest<PlanResponse>(`/api/plans/${planId}`, { method: 'DELETE' }),
  restore: (planId: string) =>
    apiRequest<PlanResponse>(`/api/plans/${planId}/restore`, { method: 'POST' }),
};

export const membershipsApi = {
  listForMember: (memberId: string) =>
    apiRequest<MembershipResponse[]>(`/api/members/${memberId}/memberships`),
  renewalQuote: (memberId: string, planId: string) =>
    apiRequest<RenewalQuoteResponse>(
      `/api/members/${memberId}/renewal-quote${toQuery({ planId })}`,
    ),
  assign: (memberId: string, payload: CreateMembershipRequest) =>
    apiRequest<MembershipResponse>(`/api/members/${memberId}/memberships`, {
      method: 'POST',
      body: payload,
    }),
  renew: (memberId: string, payload: RenewMembershipRequest) =>
    apiRequest<MembershipResponse>(`/api/members/${memberId}/memberships/renew`, {
      method: 'POST',
      body: payload,
    }),
  cancel: (membershipId: string, payload: CancelMembershipRequest) =>
    apiRequest<MembershipResponse>(`/api/memberships/${membershipId}/cancel`, {
      method: 'POST',
      body: payload,
    }),
};

export interface PaymentListParams {
  from?: string;
  to?: string;
  method?: PaymentMethod;
  memberId?: string;
  page?: number;
  size?: number;
}

export const paymentsApi = {
  list: (params: PaymentListParams = {}) =>
    apiRequest<PageResponse<PaymentResponse>>(`/api/payments${toQuery({ ...params })}`),
  listForMember: (memberId: string) =>
    apiRequest<PaymentResponse[]>(`/api/members/${memberId}/payments`),
  record: (memberId: string, payload: RecordPaymentRequest) =>
    apiRequest<PaymentResponse>(`/api/members/${memberId}/payments`, {
      method: 'POST',
      body: payload,
    }),
};

export interface NotificationListParams {
  page?: number;
  size?: number;
  memberId?: string;
  type?: NotificationType;
  status?: NotificationStatus;
}

export const notificationsApi = {
  list: (params: NotificationListParams = {}) =>
    apiRequest<PageResponse<NotificationResponse>>(`/api/notifications${toQuery({ ...params })}`),
};

export const walletApi = {
  get: () => apiRequest<WalletResponse>('/api/wallet'),
  transactions: (page = 0, size = 20) =>
    apiRequest<PageResponse<WalletTransactionResponse>>(
      `/api/wallet/transactions${toQuery({ page, size })}`,
    ),
};
