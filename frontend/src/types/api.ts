export type UserRole = 'OWNER' | 'STAFF' | 'SUPER_ADMIN';
export type GymTier = 'STARTER' | 'PRO';
export type SubscriptionStatus = 'TRIAL' | 'ACTIVE' | 'PAST_DUE' | 'SUSPENDED' | 'CANCELLED';
export type Gender = 'MALE' | 'FEMALE' | 'OTHER';
export type MemberStatus =
  | 'ACTIVE'
  | 'EXPIRING_SOON'
  | 'EXPIRED'
  | 'UPCOMING'
  | 'NO_PLAN'
  | 'ARCHIVED';
export type PeriodStatus = 'ACTIVE' | 'EXPIRING_SOON' | 'UPCOMING' | 'EXPIRED' | 'CANCELLED';
export type PaymentMethod = 'CASH' | 'UPI' | 'BANK_TRANSFER' | 'CARD' | 'OTHER';
export type NotificationType =
  | 'EXPIRY_7D'
  | 'EXPIRY_3D'
  | 'EXPIRY_1D'
  | 'PAYMENT_REMINDER'
  | 'WELCOME'
  | 'RENEWAL_CONFIRMATION'
  | 'MANUAL';
export type NotificationStatus = 'PENDING' | 'SENT' | 'DELIVERED' | 'READ' | 'FAILED';
export type WalletTransactionType = 'TOP_UP' | 'DEDUCTION' | 'REFUND' | 'ADJUSTMENT';
export type CsvRowStatus = 'IMPORTED' | 'DUPLICATE' | 'INVALID' | 'LIMIT_REACHED';

export interface ApiFieldError {
  field: string;
  message: string;
}

export interface ApiErrorResponse {
  timestamp: string;
  status: number;
  code: string;
  message: string;
  path: string;
  requestId: string;
  details?: ApiFieldError[];
}

export interface PageResponse<T> {
  content: T[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
  first: boolean;
  last: boolean;
}

export interface AuthUser {
  id: string;
  name: string;
  email: string;
  role: UserRole;
}

export interface AuthGym {
  id: string;
  name: string;
  tier: GymTier;
  subscriptionStatus: SubscriptionStatus;
}

export interface LoginRequest {
  email: string;
  password: string;
}

export interface AuthResponse {
  accessToken: string;
  refreshToken: string;
  tokenType: string;
  expiresIn: number;
  user: AuthUser;
  gym: AuthGym | null;
}

export interface MeResponse {
  user: AuthUser;
  gym: AuthGym | null;
}

export interface ChangePasswordRequest {
  currentPassword: string;
  newPassword: string;
}

export interface GymResponse {
  id: string;
  name: string;
  ownerName: string;
  phone: string | null;
  email: string | null;
  address: string | null;
  city: string | null;
  tier: GymTier;
  activeMemberLimit: number;
  subscriptionStatus: SubscriptionStatus;
  trialEndsAt: string | null;
  graceEndsAt: string | null;
  whatsappNumber: string | null;
  whatsappConnected: boolean;
  createdAt: string;
}

export interface UpdateGymRequest {
  name: string;
  ownerName: string;
  phone?: string;
  email?: string;
  address?: string;
  city?: string;
  whatsappNumber?: string;
  whatsappConnected?: boolean;
}

export interface GymUsageResponse {
  gymId: string;
  tier: GymTier;
  memberLimit: number;
  membersUsed: number;
  remaining: number;
  subscriptionStatus: SubscriptionStatus;
  trialEndsAt: string | null;
  graceEndsAt: string | null;
  writesAllowed: boolean;
}

export interface RecentPaymentItem {
  id: string;
  memberId: string;
  memberName: string;
  planName: string;
  amount: number;
  method: PaymentMethod;
  paidAt: string;
}

export interface NotificationResponse {
  id: string;
  memberId: string;
  membershipId: string | null;
  type: NotificationType;
  templateName: string;
  status: NotificationStatus;
  providerMessageId: string | null;
  errorMessage: string | null;
  cost: number | null;
  sentAt: string | null;
  deliveredAt: string | null;
  readAt: string | null;
  createdAt: string;
}

export interface DashboardSummaryResponse {
  gymId: string;
  gymName: string;
  totalMembers: number;
  activeMembers: number;
  expiringSoonMembers: number;
  expiredMembers: number;
  noPlanMembers: number;
  archivedMembers: number;
  todayCollections: number;
  totalOutstanding: number;
  totalCollected: number;
  membershipLimit: {
    tier: GymTier;
    limit: number;
    used: number;
    remaining: number;
    writesAllowed: boolean;
  };
  wallet: {
    balance: number;
    lowBalance: boolean;
    lowBalanceThreshold: number;
  };
  recentPayments: RecentPaymentItem[];
  recentNotifications: NotificationResponse[];
}

export interface MemberResponse {
  id: string;
  name: string;
  phone: string;
  email: string | null;
  gender: Gender | null;
  dateOfBirth: string | null;
  joinDate: string;
  address: string | null;
  notes: string | null;
  whatsappOptIn: boolean;
  archived: boolean;
  archivedAt: string | null;
  status: MemberStatus;
  currentPlanName: string | null;
  membershipStart: string | null;
  membershipEnd: string | null;
  daysUntilExpiry: number | null;
  totalBilled: number;
  totalPaid: number;
  outstandingBalance: number;
  createdAt: string;
  updatedAt: string;
}

export interface MembershipResponse {
  id: string;
  memberId: string;
  planId: string;
  planName: string;
  durationMonths: number;
  startDate: string;
  endDate: string;
  totalFee: number;
  paidAmount: number;
  outstandingBalance: number;
  status: PeriodStatus;
  daysRemaining: number | null;
  cancelled: boolean;
  cancelledAt: string | null;
  cancelledReason: string | null;
  createdAt: string;
}

export interface PaymentResponse {
  id: string;
  memberId: string;
  memberName: string;
  membershipId: string;
  planName: string;
  amount: number;
  method: PaymentMethod;
  reference: string | null;
  notes: string | null;
  paidAt: string;
  createdAt: string;
}

export interface MemberBalanceSummary {
  memberId: string;
  totalBilled: number;
  totalPaid: number;
  outstandingBalance: number;
  membershipCount: number;
}

export interface MemberProfileResponse {
  member: MemberResponse;
  memberships: MembershipResponse[];
  payments: PaymentResponse[];
  notifications: NotificationResponse[];
  balance: MemberBalanceSummary;
}

export interface CreateMemberRequest {
  name: string;
  phone: string;
  email?: string;
  gender?: Gender;
  dateOfBirth?: string;
  joinDate?: string;
  address?: string;
  notes?: string;
  whatsappOptIn?: boolean;
}

export type UpdateMemberRequest = CreateMemberRequest;

export interface PlanResponse {
  id: string;
  name: string;
  durationMonths: number;
  price: number;
  description: string | null;
  archived: boolean;
  createdAt: string;
}

export interface CreatePlanRequest {
  name: string;
  durationMonths: number;
  price: number;
  description?: string;
}

export type UpdatePlanRequest = CreatePlanRequest;

export interface RenewalQuoteResponse {
  memberId: string;
  planId: string;
  planName: string;
  durationMonths: number;
  fee: number;
  startDate: string;
  endDate: string;
  currentOutstanding: number;
  totalPayableAfterRenewal: number;
}

export interface CreateMembershipRequest {
  planId: string;
  startDate?: string;
  totalFee?: number;
  notes?: string;
}

export interface RenewMembershipRequest {
  planId: string;
  totalFee?: number;
  notes?: string;
}

export interface CancelMembershipRequest {
  reason: string;
}

export interface RecordPaymentRequest {
  membershipId: string;
  amount: number;
  method: PaymentMethod;
  reference?: string;
  notes?: string;
  paidAt?: string;
}

export interface CsvImportRowResult {
  rowNumber: number;
  name: string;
  phone: string;
  status: CsvRowStatus;
  message: string;
}

export interface CsvImportResponse {
  totalRows: number;
  imported: number;
  skipped: number;
  failed: number;
  rows: CsvImportRowResult[];
}

export interface WalletTransactionResponse {
  id: string;
  type: WalletTransactionType;
  amount: number;
  balanceAfter: number;
  description: string;
  reference: string | null;
  createdAt: string;
}

export interface WalletResponse {
  gymId: string;
  balance: number;
  lowBalanceThreshold: number;
  lowBalance: boolean;
  recentTransactions: WalletTransactionResponse[];
}
