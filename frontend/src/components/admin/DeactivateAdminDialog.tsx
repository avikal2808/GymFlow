import React, { useEffect, useState } from 'react';
import { AlertTriangle } from 'lucide-react';
import { adminApi } from '../../api/adminEndpoints';
import { mapAdminError } from '../../api/adminErrors';
import { useAuth } from '../../context/AuthContext';
import { AdminModal } from './AdminModal';
import { useAdminToast } from './AdminToast';

interface DeactivateAdminDialogProps {
  open: boolean;
  initialUserId?: string;
  onClose: () => void;
}

const UUID_REGEX = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

export function DeactivateAdminDialog({
  open,
  initialUserId = '',
  onClose,
}: DeactivateAdminDialogProps) {
  const { user } = useAuth();
  const { showToast } = useAdminToast();

  const [userId, setUserId] = useState(initialUserId);
  const [confirmStep, setConfirmStep] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (open) {
      setUserId(initialUserId);
      setConfirmStep(false);
      setError(null);
      setSubmitting(false);
    }
  }, [open, initialUserId]);

  const trimmedId = userId.trim();

  const handleNext = (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);

    if (!trimmedId) {
      setError('Administrator user ID is required.');
      return;
    }
    if (!UUID_REGEX.test(trimmedId)) {
      setError('Enter a valid UUID for the administrator user ID.');
      return;
    }
    if (user && trimmedId.toLowerCase() === user.id.toLowerCase()) {
      setError('You cannot deactivate your own administrator account.');
      return;
    }
    setConfirmStep(true);
  };

  const handleDeactivate = async () => {
    setError(null);
    setSubmitting(true);
    try {
      await adminApi.deactivateAdmin(trimmedId);
      showToast('Administrator account deactivated.', 'success');
      onClose();
    } catch (err) {
      const mapped = mapAdminError(err);
      setError(mapped.message);
      setConfirmStep(false);
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <AdminModal
      open={open}
      title="Deactivate Administrator"
      subtitle="Permanently disable a Super Admin account."
      onClose={submitting ? () => {} : onClose}
    >
      <div className="adm-banner-error" role="note">
        <AlertTriangle size={18} style={{ flexShrink: 0, marginTop: 2 }} aria-hidden="true" />
        <div style={{ fontSize: 13, lineHeight: '19px' }}>
          <strong>Irreversible via API:</strong> Deactivating an administrator disables the account,
          revokes all refresh tokens, and invalidates existing access tokens immediately. Recovery
          requires out-of-band database/operator intervention.
        </div>
      </div>

      {error && (
        <div className="adm-banner-error" role="alert">
          <span style={{ fontSize: 13 }}>{error}</span>
        </div>
      )}

      {!confirmStep ? (
        <form onSubmit={handleNext} style={{ display: 'flex', flexDirection: 'column', gap: 14 }}>
          <label className="adm-field">
            <span className="adm-field-label">Target Super Admin User ID (UUID)</span>
            <input
              type="text"
              className="adm-input adm-mono"
              placeholder="e.g. a1b2c3d4-0000-0000-0000-000000000000"
              value={userId}
              onChange={(e) => setUserId(e.target.value)}
              aria-invalid={Boolean(error)}
              disabled={submitting}
            />
          </label>
          <div style={{ display: 'flex', justifyContent: 'flex-end', gap: 10 }}>
            <button type="button" className="adm-btn adm-btn-ghost adm-btn-md" onClick={onClose}>
              Cancel
            </button>
            <button type="submit" className="adm-btn adm-btn-danger adm-btn-md">
              Continue
            </button>
          </div>
        </form>
      ) : (
        <div style={{ display: 'flex', flexDirection: 'column', gap: 14 }}>
          <p style={{ margin: 0, fontSize: 14, color: 'var(--adm-text-muted)', lineHeight: '22px' }}>
            Confirm deactivation for administrator{' '}
            <span className="adm-mono" style={{ color: 'var(--adm-text)' }}>
              {trimmedId}
            </span>
            . This action cannot be undone from the console.
          </p>
          <div style={{ display: 'flex', justifyContent: 'flex-end', gap: 10 }}>
            <button
              type="button"
              className="adm-btn adm-btn-ghost adm-btn-md"
              disabled={submitting}
              onClick={() => setConfirmStep(false)}
            >
              Back
            </button>
            <button
              type="button"
              className="adm-btn adm-btn-danger adm-btn-md"
              disabled={submitting}
              onClick={handleDeactivate}
            >
              {submitting ? 'Deactivating...' : 'Deactivate Admin'}
            </button>
          </div>
        </div>
      )}
    </AdminModal>
  );
}
