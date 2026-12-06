import React, { useEffect, useState } from 'react';
import { adminApi } from '../../api/adminEndpoints';
import { mapAdminError } from '../../api/adminErrors';
import type { AdminGymDetail, AdminUpdateSubscriptionRequest } from '../../types/admin';
import type { GymTier, SubscriptionStatus } from '../../types/api';
import { AdminModal, ConfirmDialog } from './AdminModal';
import { useAdminToast } from './AdminToast';

export const LEGAL_TRANSITIONS: Record<SubscriptionStatus, SubscriptionStatus[]> = {
  TRIAL: ['ACTIVE', 'SUSPENDED'],
  ACTIVE: ['PAST_DUE', 'SUSPENDED', 'CANCELLED'],
  PAST_DUE: ['ACTIVE', 'SUSPENDED', 'CANCELLED'],
  SUSPENDED: ['ACTIVE', 'CANCELLED'],
  CANCELLED: [],
};

interface ActivateReactivateProps {
  open: boolean;
  mode: 'activate' | 'reactivate';
  gym: AdminGymDetail;
  onSuccess: (updated: AdminGymDetail) => void;
  onRefetch: () => void;
  onClose: () => void;
}

export function ActivateReactivateDialog({
  open,
  mode,
  gym,
  onSuccess,
  onRefetch,
  onClose,
}: ActivateReactivateProps) {
  const { showToast } = useAdminToast();
  const [submitting, setSubmitting] = useState(false);

  const isReactivate = mode === 'reactivate';

  const handleConfirm = async () => {
    setSubmitting(true);
    try {
      const updated = isReactivate
        ? await adminApi.reactivate(gym.id)
        : await adminApi.activate(gym.id);
      showToast(
        isReactivate ? `${gym.name} reactivated.` : `${gym.name} activated.`,
        'success',
      );
      onSuccess(updated);
      onClose();
    } catch (err) {
      const mapped = mapAdminError(err);
      showToast(mapped.message, 'error');
      if (mapped.action === 'refetch') {
        onRefetch();
        onClose();
      }
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <ConfirmDialog
      open={open}
      title={isReactivate ? 'Reactivate Gym Subscription' : 'Activate Gym Subscription'}
      message={
        isReactivate
          ? `Reactivate ${gym.name} and restore ACTIVE status? Suspension metadata will be cleared.`
          : `Activate ${gym.name} and move its subscription status to ACTIVE?`
      }
      confirmLabel={isReactivate ? 'Reactivate' : 'Activate'}
      pendingLabel={isReactivate ? 'Reactivating...' : 'Activating...'}
      variant="primary"
      submitting={submitting}
      onConfirm={() => void handleConfirm()}
      onCancel={onClose}
    />
  );
}

interface SuspendDialogProps {
  open: boolean;
  gym: AdminGymDetail;
  onSuccess: (updated: AdminGymDetail) => void;
  onRefetch: () => void;
  onClose: () => void;
}

export function SuspendGymDialog({
  open,
  gym,
  onSuccess,
  onRefetch,
  onClose,
}: SuspendDialogProps) {
  const { showToast } = useAdminToast();
  const [reason, setReason] = useState('');
  const [fieldError, setFieldError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  useEffect(() => {
    if (open) {
      setReason('');
      setFieldError(null);
      setSubmitting(false);
    }
  }, [open]);

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    const trimmed = reason.trim();
    if (!trimmed) {
      setFieldError('A suspension reason is required.');
      return;
    }
    if (trimmed.length > 500) {
      setFieldError('Reason must be 500 characters or fewer.');
      return;
    }

    setFieldError(null);
    setSubmitting(true);
    try {
      const updated = await adminApi.suspend(gym.id, { reason: trimmed });
      showToast(`${gym.name} suspended.`, 'success');
      onSuccess(updated);
      onClose();
    } catch (err) {
      const mapped = mapAdminError(err);
      if (mapped.fieldErrors.reason) {
        setFieldError(mapped.fieldErrors.reason);
      } else {
        showToast(mapped.message, 'error');
      }
      if (mapped.action === 'refetch') {
        onRefetch();
        onClose();
      }
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <AdminModal
      open={open}
      title="Suspend Gym"
      subtitle={`Suspending ${gym.name} disables writes for all gym owners and staff.`}
      onClose={submitting ? () => {} : onClose}
    >
      <form onSubmit={handleSubmit} style={{ display: 'flex', flexDirection: 'column', gap: 14 }}>
        <label className="adm-field">
          <span className="adm-field-label">Suspension Reason (required, max 500 chars)</span>
          <textarea
            className="adm-textarea"
            placeholder="e.g. Non-payment after grace period"
            value={reason}
            maxLength={500}
            onChange={(e) => setReason(e.target.value)}
            aria-invalid={Boolean(fieldError)}
            disabled={submitting}
          />
          {fieldError && <span className="adm-field-error">{fieldError}</span>}
        </label>

        <div style={{ display: 'flex', justifyContent: 'flex-end', gap: 10 }}>
          <button
            type="button"
            className="adm-btn adm-btn-ghost adm-btn-md"
            disabled={submitting}
            onClick={onClose}
          >
            Cancel
          </button>
          <button type="submit" className="adm-btn adm-btn-danger adm-btn-md" disabled={submitting}>
            {submitting ? 'Suspending...' : 'Suspend Gym'}
          </button>
        </div>
      </form>
    </AdminModal>
  );
}

interface UpdateSubscriptionDialogProps {
  open: boolean;
  gym: AdminGymDetail;
  onSuccess: (updated: AdminGymDetail) => void;
  onRefetch: () => void;
  onClose: () => void;
}

function toDatetimeLocalValue(iso: string | null): string {
  if (!iso) return '';
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return '';
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}T${pad(d.getHours())}:${pad(d.getMinutes())}`;
}

export function UpdateSubscriptionDialog({
  open,
  gym,
  onSuccess,
  onRefetch,
  onClose,
}: UpdateSubscriptionDialogProps) {
  const { showToast } = useAdminToast();

  const [status, setStatus] = useState<SubscriptionStatus>(gym.subscriptionStatus);
  const [tier, setTier] = useState<GymTier>(gym.tier);
  const [graceLocal, setGraceLocal] = useState('');
  const [reason, setReason] = useState('');
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});
  const [formError, setFormError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  useEffect(() => {
    if (open) {
      setStatus(gym.subscriptionStatus);
      setTier(gym.tier);
      setGraceLocal(toDatetimeLocalValue(gym.graceEndsAt));
      setReason('');
      setFieldErrors({});
      setFormError(null);
      setSubmitting(false);
    }
  }, [open, gym]);

  const allowedStatuses: SubscriptionStatus[] = [
    gym.subscriptionStatus,
    ...LEGAL_TRANSITIONS[gym.subscriptionStatus],
  ];

  const isPastDue = status === 'PAST_DUE';
  const isSuspended = status === 'SUSPENDED';

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setFieldErrors({});
    setFormError(null);

    const nextFieldErrors: Record<string, string> = {};
    if (isSuspended && !reason.trim()) {
      nextFieldErrors.reason = 'Reason is required when setting status to SUSPENDED.';
    }
    if (reason.trim().length > 500) {
      nextFieldErrors.reason = 'Reason must be 500 characters or fewer.';
    }

    let graceEndsAt: string | undefined;
    if (isPastDue && graceLocal) {
      const parsed = new Date(graceLocal);
      if (Number.isNaN(parsed.getTime()) || parsed.getTime() <= Date.now()) {
        nextFieldErrors.graceEndsAt = 'Grace period end must be a valid future date/time.';
      } else {
        graceEndsAt = parsed.toISOString();
      }
    }

    if (Object.keys(nextFieldErrors).length > 0) {
      setFieldErrors(nextFieldErrors);
      return;
    }

    const body: AdminUpdateSubscriptionRequest = {};
    if (status !== gym.subscriptionStatus) {
      body.status = status;
    }
    if (tier !== gym.tier) {
      body.tier = tier;
    }
    if (isPastDue && graceEndsAt) {
      body.graceEndsAt = graceEndsAt;
    }
    if (isSuspended) {
      body.reason = reason.trim();
    }

    if (Object.keys(body).length === 0) {
      setFormError('No changes selected.');
      return;
    }

    setSubmitting(true);
    try {
      const updated = await adminApi.updateSubscription(gym.id, body);
      showToast(`Subscription updated for ${gym.name}.`, 'success');
      onSuccess(updated);
      onClose();
    } catch (err) {
      const mapped = mapAdminError(err);
      setFieldErrors(mapped.fieldErrors);
      if (Object.keys(mapped.fieldErrors).length === 0) {
        setFormError(mapped.message);
      }
      if (mapped.action === 'refetch') {
        showToast(mapped.message, 'error');
        onRefetch();
        onClose();
      }
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <AdminModal
      open={open}
      title="Update Subscription"
      subtitle={`Modify tier or subscription lifecycle for ${gym.name}.`}
      onClose={submitting ? () => {} : onClose}
    >
      <form onSubmit={handleSubmit} style={{ display: 'flex', flexDirection: 'column', gap: 14 }}>
        {formError && (
          <div className="adm-banner-error" role="alert">
            <span style={{ fontSize: 13 }}>{formError}</span>
          </div>
        )}

        <label className="adm-field">
          <span className="adm-field-label">Subscription Status</span>
          <select
            className="adm-select"
            value={status}
            onChange={(e) => {
              const next = e.target.value as SubscriptionStatus;
              setStatus(next);
              if (next !== 'PAST_DUE') setGraceLocal('');
              if (next !== 'SUSPENDED') setReason('');
            }}
            disabled={submitting}
          >
            {allowedStatuses.map((opt) => (
              <option key={opt} value={opt}>
                {opt}
                {opt === gym.subscriptionStatus ? ' (current)' : ''}
              </option>
            ))}
          </select>
        </label>

        <label className="adm-field">
          <span className="adm-field-label">Plan Tier</span>
          <select
            className="adm-select"
            value={tier}
            onChange={(e) => setTier(e.target.value as GymTier)}
            disabled={submitting}
          >
            <option value="STARTER">STARTER</option>
            <option value="PRO">PRO</option>
          </select>
        </label>

        <label className="adm-field">
          <span className="adm-field-label">Grace Period Ends (only for PAST_DUE)</span>
          <input
            type="datetime-local"
            className="adm-input"
            value={graceLocal}
            onChange={(e) => setGraceLocal(e.target.value)}
            disabled={submitting || !isPastDue}
            aria-invalid={Boolean(fieldErrors.graceEndsAt)}
          />
          {fieldErrors.graceEndsAt && (
            <span className="adm-field-error">{fieldErrors.graceEndsAt}</span>
          )}
        </label>

        {isSuspended && (
          <label className="adm-field">
            <span className="adm-field-label">Suspension Reason (required for SUSPENDED)</span>
            <textarea
              className="adm-textarea"
              placeholder="Explain why the gym is being suspended"
              value={reason}
              maxLength={500}
              onChange={(e) => setReason(e.target.value)}
              disabled={submitting}
              aria-invalid={Boolean(fieldErrors.reason)}
            />
            {fieldErrors.reason && <span className="adm-field-error">{fieldErrors.reason}</span>}
          </label>
        )}

        <div style={{ display: 'flex', justifyContent: 'flex-end', gap: 10, marginTop: 4 }}>
          <button
            type="button"
            className="adm-btn adm-btn-ghost adm-btn-md"
            disabled={submitting}
            onClick={onClose}
          >
            Cancel
          </button>
          <button
            type="submit"
            className={`adm-btn adm-btn-md ${isSuspended ? 'adm-btn-danger' : 'adm-btn-primary'}`}
            disabled={submitting}
          >
            {submitting ? 'Saving...' : 'Save Changes'}
          </button>
        </div>
      </form>
    </AdminModal>
  );
}
