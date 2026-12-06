import React, { createContext, useCallback, useContext, useState } from 'react';
import { AlertCircle, CheckCircle2, Info, X } from 'lucide-react';

export type AdminToastTone = 'success' | 'error' | 'info';

export interface AdminToastItem {
  id: number;
  tone: AdminToastTone;
  message: string;
}

interface AdminToastContextValue {
  showToast: (message: string, tone?: AdminToastTone) => void;
}

const AdminToastContext = createContext<AdminToastContextValue | null>(null);

let nextToastId = 1;

export function AdminToastProvider({ children }: { children: React.ReactNode }) {
  const [toasts, setToasts] = useState<AdminToastItem[]>([]);

  const dismiss = useCallback((id: number) => {
    setToasts((prev) => prev.filter((t) => t.id !== id));
  }, []);

  const showToast = useCallback(
    (message: string, tone: AdminToastTone = 'info') => {
      const id = nextToastId++;
      setToasts((prev) => [...prev.slice(-2), { id, tone, message }]);
      window.setTimeout(() => dismiss(id), 4000);
    },
    [dismiss],
  );

  return (
    <AdminToastContext.Provider value={{ showToast }}>
      {children}
      <div className="adm-toast-stack" aria-live="polite" aria-atomic="true">
        {toasts.map((toast) => {
          const Icon =
            toast.tone === 'success' ? CheckCircle2 : toast.tone === 'error' ? AlertCircle : Info;
          const color =
            toast.tone === 'success'
              ? 'var(--adm-success)'
              : toast.tone === 'error'
                ? 'var(--adm-danger)'
                : 'var(--adm-info)';
          return (
            <div key={toast.id} className={`adm-toast adm-toast-${toast.tone}`} role="status">
              <Icon size={18} style={{ color, flexShrink: 0, marginTop: 2 }} aria-hidden="true" />
              <span style={{ flex: 1, fontSize: 13.5, lineHeight: '20px' }}>{toast.message}</span>
              <button
                type="button"
                aria-label="Dismiss notification"
                className="adm-btn adm-btn-ghost adm-btn-sm"
                style={{ padding: '0 4px', height: 24 }}
                onClick={() => dismiss(toast.id)}
              >
                <X size={14} aria-hidden="true" />
              </button>
            </div>
          );
        })}
      </div>
    </AdminToastContext.Provider>
  );
}

export function useAdminToast(): AdminToastContextValue {
  const ctx = useContext(AdminToastContext);
  if (!ctx) {
    throw new Error('useAdminToast must be used inside AdminToastProvider');
  }
  return ctx;
}
