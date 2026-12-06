import { ApiError } from './client';

export type AdminErrorAction =
  | 'relogin'
  | 'retry'
  | 'forbidden'
  | 'not_found'
  | 'refetch'
  | 'field_error'
  | 'clamp_page'
  | 'reset_filter'
  | 'toast';

export interface MappedAdminError {
  message: string;
  action: AdminErrorAction;
  code: string;
  fieldErrors: Record<string, string>;
}

const CODE_MESSAGES: Record<string, { message: string; action: AdminErrorAction }> = {
  UNAUTHENTICATED: { message: 'Your session has expired. Please sign in again.', action: 'relogin' },
  ACCOUNT_DISABLED: { message: 'This account has been disabled.', action: 'relogin' },
  ACCOUNT_ROLE_CHANGED: { message: 'Your account role has changed. Please sign in again.', action: 'relogin' },
  TOKEN_REVOKED: { message: 'Your session was revoked. Please sign in again.', action: 'relogin' },
  INVALID_CREDENTIALS: { message: 'Incorrect email or password.', action: 'toast' },
  INVALID_REFRESH_TOKEN: { message: 'Session expired. Please sign in again.', action: 'relogin' },
  REFRESH_TOKEN_EXPIRED: { message: 'Session expired. Please sign in again.', action: 'relogin' },
  AUTH_UNAVAILABLE: { message: 'Authentication service is temporarily unavailable. Please retry.', action: 'retry' },
  FORBIDDEN: { message: 'You are not authorized to perform this action.', action: 'forbidden' },
  VALIDATION_FAILED: { message: 'Please check the highlighted fields.', action: 'field_error' },
  INVALID_PARAMETER: { message: 'One of the filter parameters is invalid.', action: 'reset_filter' },
  INVALID_PAGE: { message: 'Requested page is out of range.', action: 'clamp_page' },
  INVALID_PAGE_SIZE: { message: 'Page size is out of range.', action: 'clamp_page' },
  REASON_REQUIRED: { message: 'A suspension reason is required.', action: 'field_error' },
  INVALID_REASON: { message: 'Reason is only valid when setting status to SUSPENDED.', action: 'field_error' },
  INVALID_GRACE_PERIOD: {
    message: 'Grace period is only valid for PAST_DUE status, must be in the future, and after trial end.',
    action: 'field_error',
  },
  GYM_NOT_FOUND: { message: 'Gym not found.', action: 'not_found' },
  ADMIN_NOT_FOUND: { message: 'No active Super Admin found with that ID.', action: 'toast' },
  ILLEGAL_SUBSCRIPTION_TRANSITION: {
    message: 'Current subscription state does not allow this transition.',
    action: 'refetch',
  },
  SELF_DEACTIVATION_FORBIDDEN: {
    message: 'You cannot deactivate your own administrator account.',
    action: 'toast',
  },
  CONCURRENT_UPDATE: {
    message: 'This record was updated by someone else. Reloading latest state.',
    action: 'refetch',
  },
  DATA_CONFLICT: { message: 'Request conflicted with current server state.', action: 'toast' },
  INTERNAL_ERROR: { message: 'Something went wrong on the server. Please retry.', action: 'retry' },
};

export function mapAdminError(err: unknown, fallback = 'Unable to complete request. Please try again.'): MappedAdminError {
  if (err instanceof ApiError) {
    const mapped = CODE_MESSAGES[err.code];
    const fieldErrors: Record<string, string> = {};
    if (err.details) {
      for (const detail of err.details) {
        if (detail.field && detail.message) {
          fieldErrors[detail.field] = detail.message;
        }
      }
    }
    if (err.code === 'REASON_REQUIRED' && !fieldErrors.reason) {
      fieldErrors.reason = mapped?.message ?? err.message;
    }
    if (err.code === 'INVALID_REASON' && !fieldErrors.reason) {
      fieldErrors.reason = mapped?.message ?? err.message;
    }
    if (err.code === 'INVALID_GRACE_PERIOD' && !fieldErrors.graceEndsAt) {
      fieldErrors.graceEndsAt = mapped?.message ?? err.message;
    }

    return {
      message: mapped?.message ?? err.message ?? fallback,
      action: mapped?.action ?? 'toast',
      code: err.code,
      fieldErrors,
    };
  }

  return {
    message: fallback,
    action: 'retry',
    code: 'NETWORK_ERROR',
    fieldErrors: {},
  };
}
