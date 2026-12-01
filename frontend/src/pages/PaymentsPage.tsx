import { useCallback, useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { ApiError } from '../api/client';
import { paymentsApi } from '../api/endpoints';
import type { PaymentMethod, PaymentResponse } from '../types/api';
import { formatDateTime, formatInr } from '../utils/format';

const METHOD_FILTERS: Array<{ key: 'ALL' | PaymentMethod; label: string }> = [
  { key: 'ALL', label: 'All Modes' },
  { key: 'UPI', label: 'UPI' },
  { key: 'CASH', label: 'Cash' },
  { key: 'BANK_TRANSFER', label: 'Bank' },
  { key: 'CARD', label: 'Card' },
];

export function PaymentsPage() {
  const [method, setMethod] = useState<'ALL' | PaymentMethod>('ALL');
  const [from, setFrom] = useState('');
  const [to, setTo] = useState('');
  const [page, setPage] = useState(0);

  const [payments, setPayments] = useState<PaymentResponse[]>([]);
  const [totalElements, setTotalElements] = useState(0);
  const [totalPages, setTotalPages] = useState(0);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const loadPayments = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const res = await paymentsApi.list({
        method: method === 'ALL' ? undefined : method,
        from: from || undefined,
        to: to || undefined,
        page,
        size: 20,
      });
      setPayments(res.content);
      setTotalElements(res.totalElements);
      setTotalPages(res.totalPages);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Failed to load payment ledger.');
    } finally {
      setLoading(false);
    }
  }, [method, from, to, page]);

  useEffect(() => {
    void loadPayments();
  }, [loadPayments]);

  return (
    <>
      <header className="page-header" style={{ gap: 12, paddingTop: 16 }}>
        <div className="page-header-row">
          <div>
            <h1 className="t-headline-md" style={{ margin: 0 }}>
              Payment Ledger
            </h1>
            <p
              className="t-body-sm tabular-nums"
              style={{ margin: 0, color: 'var(--color-on-surface-variant)' }}
            >
              Append-only • {totalElements} records
            </p>
          </div>
          <Link to="/members" className="btn btn-primary btn-pill">
            <span className="t-label-md">Record via Member</span>
          </Link>
        </div>

        <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: 8 }}>
          <label className="field">
            <span className="t-label-sm" style={{ color: 'var(--color-on-surface-variant)' }}>
              From
            </span>
            <input
              type="date"
              value={from}
              onChange={(e) => {
                setFrom(e.target.value);
                setPage(0);
              }}
              className="input tabular-nums"
            />
          </label>
          <label className="field">
            <span className="t-label-sm" style={{ color: 'var(--color-on-surface-variant)' }}>
              To
            </span>
            <input
              type="date"
              value={to}
              onChange={(e) => {
                setTo(e.target.value);
                setPage(0);
              }}
              className="input tabular-nums"
            />
          </label>
        </div>

        <div style={{ display: 'flex', alignItems: 'center', gap: 8, overflowX: 'auto', paddingBottom: 4 }}>
          {METHOD_FILTERS.map((m) => {
            const active = method === m.key;
            return (
              <button
                key={m.key}
                type="button"
                className={active ? 'btn btn-secondary btn-pill' : 'btn btn-outline btn-pill'}
                style={{ padding: '0 16px', flexShrink: 0 }}
                onClick={() => {
                  setMethod(m.key);
                  setPage(0);
                }}
              >
                <span className="t-label-md">{m.label}</span>
              </button>
            );
          })}
        </div>
      </header>

      <main className="page-main" style={{ gap: 10 }}>
        {error && (
          <div className="banner-error" role="alert">
            <span className="t-body-sm">{error}</span>
          </div>
        )}

        {loading ? (
          <div className="card">
            <p className="t-body-md" style={{ margin: 0, color: 'var(--color-on-surface-variant)' }}>
              Loading payments...
            </p>
          </div>
        ) : payments.length === 0 ? (
          <div className="card">
            <p className="t-body-md" style={{ margin: 0, color: 'var(--color-on-surface-variant)' }}>
              No payments found for the selected filters.
            </p>
          </div>
        ) : (
          payments.map((p) => (
            <Link
              key={p.id}
              to={`/members/${p.memberId}`}
              className="card card-interactive"
              style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: 12 }}
            >
              <div style={{ minWidth: 0 }}>
                <div style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
                  <span className="t-title-md">{p.memberName}</span>
                  <span className={`badge ${p.method === 'UPI' ? 'badge-success' : 'badge-neutral'}`}>
                    {p.method}
                  </span>
                </div>
                <p
                  className="t-body-sm tabular-nums"
                  style={{ margin: '4px 0 0', color: 'var(--color-on-surface-variant)' }}
                >
                  {p.planName}
                  {p.reference ? ` • Ref: ${p.reference}` : ''} • {formatDateTime(p.paidAt)}
                </p>
              </div>
              <span className="t-title-lg tabular-nums" style={{ color: 'var(--color-emerald-ink)', flexShrink: 0 }}>
                {formatInr(p.amount)}
              </span>
            </Link>
          ))
        )}

        {totalPages > 1 && (
          <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', paddingTop: 8 }}>
            <button
              type="button"
              className="btn btn-outline"
              disabled={page <= 0}
              onClick={() => setPage((p) => Math.max(0, p - 1))}
            >
              Previous
            </button>
            <span className="t-body-sm tabular-nums" style={{ color: 'var(--color-on-surface-variant)' }}>
              Page {page + 1} of {totalPages}
            </span>
            <button
              type="button"
              className="btn btn-outline"
              disabled={page + 1 >= totalPages}
              onClick={() => setPage((p) => p + 1)}
            >
              Next
            </button>
          </div>
        )}
      </main>
    </>
  );
}
