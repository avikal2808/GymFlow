import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import {
  Bot,
  CheckCircle2,
  ChevronRight,
  CreditCard,
  Info,
  Plus,
  Search,
  Send,
  TrendingUp,
} from 'lucide-react';
import { dashboardApi } from '../api/endpoints';
import { ApiError } from '../api/client';
import { BottomSheet } from '../components/BottomSheet';
import { useAuth } from '../context/AuthContext';
import { centralAssistantMock } from '../mocks/whatsappMock';
import type { DashboardSummaryResponse } from '../types/api';
import { formatDate, formatDateTime, formatInr } from '../utils/format';

export function DashboardPage() {
  const { usage } = useAuth();
  const [summary, setSummary] = useState<DashboardSummaryResponse | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [quickRecordOpen, setQuickRecordOpen] = useState(false);

  useEffect(() => {
    let active = true;
    (async () => {
      try {
        const data = await dashboardApi.summary();
        if (active) setSummary(data);
      } catch (err) {
        if (active) {
          setError(err instanceof ApiError ? err.message : 'Failed to load dashboard summary.');
        }
      } finally {
        if (active) setLoading(false);
      }
    })();
    return () => {
      active = false;
    };
  }, []);

  const used = summary?.membershipLimit.used ?? usage?.membersUsed ?? 0;
  const limit = summary?.membershipLimit.limit ?? usage?.memberLimit ?? 100;
  const pct = limit > 0 ? Math.min(100, Math.round((used / limit) * 100)) : 0;
  const todayIso = new Date().toISOString().slice(0, 10);

  return (
    <>
      <header className="page-header">
        <div className="page-header-row">
          <div style={{ minWidth: 0 }}>
            <div style={{ display: 'flex', alignItems: 'center', gap: 4 }}>
              <span
                style={{
                  width: 8,
                  height: 8,
                  borderRadius: '9999px',
                  background: 'var(--color-emerald)',
                  flexShrink: 0,
                }}
              />
              <span
                className="t-label-sm"
                style={{ color: 'var(--color-on-surface-variant)', textTransform: 'uppercase' }}
              >
                GymFlow
              </span>
            </div>
            <h1
              className="t-title-lg"
              style={{
                margin: 0,
                overflow: 'hidden',
                textOverflow: 'ellipsis',
                whiteSpace: 'nowrap',
              }}
            >
              {summary?.gymName || 'Loading Gym...'}
            </h1>
          </div>

          <span className="badge badge-success tabular-nums" role="status">
            {used} / {limit} Active
          </span>
        </div>

        {summary && (
          <div className="banner-warning">
            <div style={{ display: 'flex', alignItems: 'center', gap: 6, minWidth: 0 }}>
              <Info size={16} style={{ flexShrink: 0 }} aria-hidden="true" />
              <p className="t-body-sm" style={{ margin: 0 }}>
                {summary.membershipLimit.tier} Plan • {summary.membershipLimit.remaining} slots left
              </p>
            </div>
            <Link to="/settings" className="t-label-sm" style={{ textDecoration: 'underline', flexShrink: 0 }}>
              Upgrade
            </Link>
          </div>
        )}
      </header>

      <main className="page-main">
        {error && (
          <div className="banner-error" role="alert">
            <span className="t-body-sm">{error}</span>
          </div>
        )}

        {loading && !summary ? (
          <div className="card">
            <p className="t-body-md" style={{ margin: 0, color: 'var(--color-on-surface-variant)' }}>
              Loading dashboard metrics...
            </p>
          </div>
        ) : summary ? (
          <>
            {/* Key Metrics */}
            <section aria-label="Key metrics" style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
              <article className="hero-card" style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
                <div className="hero-card-glow" />
                <div
                  style={{
                    display: 'flex',
                    alignItems: 'center',
                    justifyContent: 'space-between',
                    gap: 8,
                    position: 'relative',
                    zIndex: 1,
                  }}
                >
                  <span className="t-label-md" style={{ color: 'var(--color-slate-subtle)' }}>
                    Today&apos;s Collections
                  </span>
                  <span
                    className="badge tabular-nums"
                    style={{
                      background: 'rgba(5, 150, 105, 0.22)',
                      color: 'var(--color-primary-container)',
                    }}
                  >
                    <TrendingUp size={13} aria-hidden="true" />
                    <span>{summary.recentPayments.length} recent</span>
                  </span>
                </div>

                <div
                  style={{
                    display: 'flex',
                    alignItems: 'baseline',
                    justifyContent: 'space-between',
                    gap: 8,
                    position: 'relative',
                    zIndex: 1,
                  }}
                >
                  <p className="t-display-mobile tabular-nums" style={{ margin: 0 }}>
                    {formatInr(summary.todayCollections)}
                  </p>
                  <span className="t-body-sm tabular-nums" style={{ color: 'var(--color-slate-subtle)' }}>
                    {formatDate(todayIso)}
                  </span>
                </div>
              </article>

              <div style={{ display: 'grid', gridTemplateColumns: 'repeat(3, 1fr)', gap: 8 }}>
                <article
                  className="card"
                  style={{
                    padding: 12,
                    display: 'flex',
                    flexDirection: 'column',
                    justifyContent: 'space-between',
                    gap: 8,
                  }}
                >
                  <span className="t-label-sm" style={{ color: 'var(--color-on-surface-variant)' }}>
                    Dues
                  </span>
                  <div>
                    <p
                      className="t-title-lg tabular-nums"
                      style={{ margin: 0, color: 'var(--color-amber-ink)' }}
                    >
                      {formatInr(summary.totalOutstanding)}
                    </p>
                    <p
                      className="t-body-sm tabular-nums"
                      style={{ margin: '2px 0 0', color: 'var(--color-on-surface-variant)' }}
                    >
                      Pending
                    </p>
                  </div>
                </article>

                <article
                  className="card"
                  style={{
                    padding: 12,
                    display: 'flex',
                    flexDirection: 'column',
                    justifyContent: 'space-between',
                    gap: 8,
                  }}
                >
                  <span className="t-label-sm" style={{ color: 'var(--color-on-surface-variant)' }}>
                    Active
                  </span>
                  <div style={{ display: 'flex', flexDirection: 'column', gap: 6 }}>
                    <p className="t-title-lg tabular-nums" style={{ margin: 0 }}>
                      {summary.activeMembers}
                      <span
                        className="t-body-sm"
                        style={{ color: 'var(--color-on-surface-variant)', fontWeight: 400 }}
                      >
                        /{limit}
                      </span>
                    </p>
                    <div
                      style={{
                        width: '100%',
                        height: 6,
                        borderRadius: '9999px',
                        background: 'var(--color-surface-low)',
                        overflow: 'hidden',
                      }}
                    >
                      <div
                        style={{
                          width: `${pct}%`,
                          height: '100%',
                          background: 'var(--color-emerald)',
                          borderRadius: '9999px',
                        }}
                      />
                    </div>
                  </div>
                </article>

                <Link
                  to="/members?status=EXPIRING_SOON"
                  className="card card-interactive"
                  style={{
                    padding: 12,
                    display: 'flex',
                    flexDirection: 'column',
                    justifyContent: 'space-between',
                    gap: 8,
                  }}
                >
                  <span className="t-label-sm" style={{ color: 'var(--color-on-surface-variant)' }}>
                    Expiring
                  </span>
                  <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: 4 }}>
                    <p className="t-title-lg tabular-nums" style={{ margin: 0 }}>
                      {summary.expiringSoonMembers}
                    </p>
                    <span className="badge badge-warning">7d</span>
                  </div>
                </Link>
              </div>
            </section>

            {/* Dual WhatsApp Channels Strip */}
            <section aria-label="WhatsApp channels" style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
              <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between' }}>
                <h2 className="t-title-md" style={{ margin: 0 }}>
                  WhatsApp Channels
                </h2>
                <Link to="/whatsapp" className="t-label-md" style={{ color: 'var(--color-tertiary)' }}>
                  Manage
                </Link>
              </div>

              <div style={{ display: 'flex', flexDirection: 'column', gap: 8 }}>
                <Link
                  to="/whatsapp"
                  className="card card-interactive"
                  style={{ display: 'flex', alignItems: 'flex-start', gap: 12 }}
                >
                  <div
                    className="badge-whatsapp"
                    style={{
                      width: 40,
                      height: 40,
                      borderRadius: '9999px',
                      display: 'flex',
                      alignItems: 'center',
                      justifyContent: 'center',
                      flexShrink: 0,
                    }}
                  >
                    <Bot size={20} aria-hidden="true" />
                  </div>
                  <div style={{ flex: 1, minWidth: 0, display: 'flex', flexDirection: 'column', gap: 4 }}>
                    <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: 8 }}>
                      <h3 className="t-title-md" style={{ margin: 0 }}>
                        Central GymFlow Assistant
                      </h3>
                      <span className="badge badge-success">
                        {centralAssistantMock.connected ? 'Preview' : 'Offline'}
                      </span>
                    </div>
                    <p
                      className="t-body-sm tabular-nums"
                      style={{ margin: 0, color: 'var(--color-on-surface-variant)' }}
                    >
                      {centralAssistantMock.phoneNumber} • Send commands via WhatsApp to add members or payments
                    </p>
                  </div>
                </Link>

                <Link
                  to="/whatsapp"
                  className="card card-interactive"
                  style={{ display: 'flex', alignItems: 'flex-start', gap: 12 }}
                >
                  <div
                    className="badge-success"
                    style={{
                      width: 40,
                      height: 40,
                      borderRadius: '9999px',
                      display: 'flex',
                      alignItems: 'center',
                      justifyContent: 'center',
                      flexShrink: 0,
                      border: 'none',
                    }}
                  >
                    <Send size={18} aria-hidden="true" />
                  </div>
                  <div style={{ flex: 1, minWidth: 0, display: 'flex', flexDirection: 'column', gap: 4 }}>
                    <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: 8 }}>
                      <h3 className="t-title-md" style={{ margin: 0 }}>
                        Gym Business Sender
                      </h3>
                      <span className="badge badge-success">
                        {summary.recentNotifications.length} logs
                      </span>
                    </div>
                    <p className="t-body-sm" style={{ margin: 0, color: 'var(--color-on-surface-variant)' }}>
                      Auto-sending 7d/3d/1d member expiry &amp; payment reminders
                    </p>
                  </div>
                </Link>
              </div>
            </section>

            {/* Recent Activity Feed */}
            <section aria-label="Recent activity" style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
              <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between' }}>
                <h2 className="t-title-md" style={{ margin: 0 }}>
                  Recent Payments
                </h2>
                <Link to="/payments" className="t-label-md" style={{ color: 'var(--color-primary)' }}>
                  View Ledger
                </Link>
              </div>

              {summary.recentPayments.length === 0 ? (
                <div className="card">
                  <p className="t-body-sm" style={{ margin: 0, color: 'var(--color-on-surface-variant)' }}>
                    No recent payments recorded yet.
                  </p>
                </div>
              ) : (
                <div style={{ display: 'flex', flexDirection: 'column', gap: 8 }}>
                  {summary.recentPayments.map((payment) => (
                    <Link
                      key={payment.id}
                      to={`/members/${payment.memberId}`}
                      className="card card-interactive"
                      style={{ display: 'flex', alignItems: 'center', gap: 12 }}
                    >
                      <div
                        className="badge-success"
                        style={{
                          width: 40,
                          height: 40,
                          borderRadius: '9999px',
                          display: 'flex',
                          alignItems: 'center',
                          justifyContent: 'center',
                          flexShrink: 0,
                          border: 'none',
                        }}
                      >
                        <CheckCircle2 size={20} aria-hidden="true" />
                      </div>
                      <div style={{ flex: 1, minWidth: 0 }}>
                        <p className="t-body-md" style={{ margin: 0 }}>
                          <strong>{payment.memberName}</strong> paid{' '}
                          <strong className="tabular-nums" style={{ color: 'var(--color-emerald-ink)' }}>
                            {formatInr(payment.amount)}
                          </strong>{' '}
                          via {payment.method}
                        </p>
                        <p
                          className="t-body-sm tabular-nums"
                          style={{ margin: '2px 0 0', color: 'var(--color-on-surface-variant)' }}
                        >
                          {payment.planName} • {formatDateTime(payment.paidAt)}
                        </p>
                      </div>
                    </Link>
                  ))}
                </div>
              )}
            </section>
          </>
        ) : null}
      </main>

      {/* Floating Action Button */}
      <div className="fab-wrap">
        <button
          type="button"
          className="btn btn-secondary btn-pill"
          style={{ boxShadow: 'var(--shadow-hero)' }}
          onClick={() => setQuickRecordOpen(true)}
        >
          <Plus size={18} aria-hidden="true" />
          <span className="t-label-lg">Quick Record</span>
        </button>
      </div>

      {/* Quick Record Bottom Sheet */}
      <BottomSheet open={quickRecordOpen} title="Quick Record" onClose={() => setQuickRecordOpen(false)}>
        <div style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
          <Link
            to="/payments"
            onClick={() => setQuickRecordOpen(false)}
            className="card card-interactive"
            style={{
              background: 'var(--color-surface)',
              display: 'flex',
              alignItems: 'center',
              justifyContent: 'space-between',
            }}
          >
            <div style={{ display: 'flex', alignItems: 'center', gap: 12 }}>
              <CreditCard size={20} style={{ color: 'var(--color-emerald-ink)' }} />
              <div>
                <div className="t-title-md">Payment Ledger</div>
                <div className="t-body-sm" style={{ color: 'var(--color-on-surface-variant)' }}>
                  View all collections or filter by mode
                </div>
              </div>
            </div>
            <ChevronRight size={18} style={{ color: 'var(--color-on-surface-variant)' }} />
          </Link>

          <Link
            to="/members"
            onClick={() => setQuickRecordOpen(false)}
            className="card card-interactive"
            style={{
              background: 'var(--color-surface)',
              display: 'flex',
              alignItems: 'center',
              justifyContent: 'space-between',
            }}
          >
            <div style={{ display: 'flex', alignItems: 'center', gap: 12 }}>
              <Search size={20} style={{ color: 'var(--color-emerald-ink)' }} />
              <div>
                <div className="t-title-md">Find Member</div>
                <div className="t-body-sm" style={{ color: 'var(--color-on-surface-variant)' }}>
                  Search by name or 10-digit phone to record payment
                </div>
              </div>
            </div>
            <ChevronRight size={18} style={{ color: 'var(--color-on-surface-variant)' }} />
          </Link>
        </div>
      </BottomSheet>
    </>
  );
}
