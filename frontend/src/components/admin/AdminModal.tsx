import React, { useEffect } from 'react';
import { X } from 'lucide-react';

interface AdminModalProps {
  open: boolean;
  title: string;
  subtitle?: string;
  onClose: () => void;
  children: React.ReactNode;
}

export function AdminModal({ open, title, subtitle, onClose, children }: AdminModalProps) {
  useEffect(() => {
    if (!open) return;
    const handleKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') onClose();
    };
    window.addEventListener('keydown', handleKey);
    return () => window.removeEventListener('keydown', handleKey);
  }, [open, onClose]);

  if (!open) return null;

  return (
    <div
      className="adm-modal-backdrop"
      role="dialog"
      aria-modal="true"
      aria-label={title}
      onClick={(e) => {
        if (e.target === e.currentTarget) onClose();
      }}
    >
      <div className="adm-modal-panel">
        <div style={{ display: 'flex', alignItems: 'flex-start', justifyContent: 'space-between', gap: 12 }}>
          <div>
            <h2 className="adm-section-title">{title}</h2>
            {subtitle && (
              <p className="adm-muted" style={{ margin: '4px 0 0', fontSize: 13 }}>
                {subtitle}
              </p>
            )}
          </div>
          <button
            type="button"
            aria-label={`Close ${title}`}
            className="adm-btn adm-btn-ghost adm-btn-sm"
            onClick={onClose}
          >
            <X size={18} aria-hidden="true" />
          </button>
        </div>
        {children}
      </div>
    </div>
  );
}

interface ConfirmDialogProps {
  open: boolean;
  title: string;
  message: string;
  confirmLabel?: string;
  pendingLabel?: string;
  variant?: 'primary' | 'danger';
  submitting?: boolean;
  onConfirm: () => void;
  onCancel: () => void;
}

export function ConfirmDialog({
  open,
  title,
  message,
  confirmLabel = 'Confirm',
  pendingLabel = 'Processing...',
  variant = 'primary',
  submitting = false,
  onConfirm,
  onCancel,
}: ConfirmDialogProps) {
  return (
    <AdminModal open={open} title={title} onClose={submitting ? () => {} : onCancel}>
      <p style={{ margin: 0, color: 'var(--adm-text-muted)', fontSize: 14, lineHeight: '22px' }}>
        {message}
      </p>
      <div style={{ display: 'flex', justifyContent: 'flex-end', gap: 10, marginTop: 4 }}>
        <button
          type="button"
          className="adm-btn adm-btn-ghost adm-btn-md"
          disabled={submitting}
          onClick={onCancel}
        >
          Cancel
        </button>
        <button
          type="button"
          className={`adm-btn adm-btn-md ${variant === 'danger' ? 'adm-btn-danger' : 'adm-btn-primary'}`}
          disabled={submitting}
          onClick={onConfirm}
        >
          {submitting ? pendingLabel : confirmLabel}
        </button>
      </div>
    </AdminModal>
  );
}
