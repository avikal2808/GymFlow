import { useCallback, useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import {
  AlertCircle,
  ArrowRight,
  Bell,
  BellOff,
  Building2,
  ClipboardList,
  RefreshCw,
  UserCheck,
  Users,
} from 'lucide-react';
import { adminApi } from '../../api/adminEndpoints';
import { mapAdminError } from '../../api/adminErrors';
import type { AdminDashboardResponse } from '../../types/admin';

interface StatCardItem {
  label: string;
  value: number;
  icon: typeof Building2;
  tone?: 'default' | 'success' | 'warning' | 'danger';
  hint?: string;
}

export function AdminDashboardPage() {
  const [data, setData] = useState<AdminDashboardResponse | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const load = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const res = await adminApi.dashboard();
      setData(res);
    } catch (err) {
      setError(mapAdminError(err, 'Failed to load dashboard metrics.').message);
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void load();
  }, [load]);

  const primaryStats: StatCardItem[] = data
    ? [
        { label: 'Total Gyms', value: data.totalGyms, icon: Building2 },
        {
          label: 'Total Members',
          value: data.totalMembers,
          icon: Users,
          hint: 'Non-archived members',
        },
        {
          label: 'Total Users',
          value: data.totalUsers,
          icon: UserCheck,
          hint: 'Includes Super Admins',
        },
        {
          label: 'Total Notifications',
          value: data.totalNotifications,
          icon: Bell,
        },
      ]
    : [];

  const subscriptionBreakdown: Array<{ label: string; value: number; badgeClass: string }> = data
    ? [
        { label: 'Active', value: data.activeGyms, badgeClass: 'adm-badge-success' },
        { label: 'Trial', value: data.trialGyms, badgeClass: 'adm-badge-warning' },
        { label: 'Past Due', value: data.pastDueGyms, badgeClass: 'adm-badge-warning' },
        { label: 'Suspended', value: data.suspendedGyms, badgeClass: 'adm-badge-danger' },
        { label: 'Cancelled', value: data.cancelledGyms, badgeClass: 'adm-badge-neutral' },
      ]
    : [];

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: 24 }}>
      <div
        style={{
          display: 'flex',
          flexWrap: 'wrap',
          alignItems: 'center',
          justifyContent: 'space-between',
          gap: 12,
        }}
      >
        <div>
          <h1 className="adm-page-title">Platform Dashboard</h1>
          <p className="adm-muted" style={{ margin: '4px 0 0', fontSize: 13.5 }}>
            Live tenant, subscription, and notification totals across GymFlow.
          </p>
        </div>

        <button
          type="button"
          className="adm-btn adm-btn-secondary adm-btn-md"
          disabled={loading}
          onClick={() => void load()}
        >
          <RefreshCw size={15} aria-hidden="true" />
          <span>Refresh</span>
        </button>
      </div>

      {error && (
        <div className="adm-banner-error" role="alert" style={{ justifyContent: 'space-between', alignItems: 'center' }}>
          <div style={{ display: 'flex', alignItems: 'center', gap: 10 }}>
            <AlertCircle size={18} aria-hidden="true" />
            <span>{error}</span>
          </div>
          <button type="button" className="adm-btn adm-btn-secondary adm-btn-sm" onClick={() => void load()}>
            Retry
          </button>
        </div>
      )}

      {loading ? (
        <div className="adm-stat-grid" aria-busy="true" aria-label="Loading dashboard metrics">
          {Array.from({ length: 4 }).map((_, idx) => (
            <div key={idx} className="adm-card" style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
              <div className="adm-skeleton" style={{ width: 96, height: 14 }} />
              <div className="adm-skeleton" style={{ width: 72, height: 34 }} />
            </div>
          ))}
        </div>
      ) : data ? (
        <>
          <section aria-label="Platform totals" className="adm-stat-grid">
            {primaryStats.map((stat) => {
              const Icon = stat.icon;
              return (
                <div key={stat.label} className="adm-card" style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
                  <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between' }}>
                    <span className="adm-stat-label">{stat.label}</span>
                    <Icon size={17} className="adm-muted" aria-hidden="true" />
                  </div>
                  <div className="adm-stat-value">{stat.value.toLocaleString('en-IN')}</div>
                  {stat.hint && (
                    <span className="adm-faint" style={{ fontSize: 12 }}>
                      {stat.hint}
                    </span>
                  )}
                </div>
              );
            })}
          </section>

          <section className="adm-detail-grid">
            <div className="adm-card" style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
              <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: 8 }}>
                <h2 className="adm-section-title">Gyms by Subscription Status</h2>
                <Link to="/admin/gyms" className="adm-btn adm-btn-ghost adm-btn-sm">
                  <span>Browse Gyms</span>
                  <ArrowRight size={14} aria-hidden="true" />
                </Link>
              </div>

              <div
                style={{
                  display: 'grid',
                  gridTemplateColumns: 'repeat(auto-fit, minmax(120px, 1fr))',
                  gap: 12,
                }}
              >
                {subscriptionBreakdown.map((item) => (
                  <div
                    key={item.label}
                    style={{
                      background: 'var(--adm-surface-2)',
                      border: '1px solid var(--adm-border)',
                      borderRadius: 'var(--radius-default)',
                      padding: '12px 14px',
                      display: 'flex',
                      flexDirection: 'column',
                      gap: 8,
                    }}
                  >
                    <span className={`adm-badge ${item.badgeClass}`} style={{ alignSelf: 'flex-start' }}>
                      <span className="adm-badge-dot" aria-hidden="true" />
                      <span>{item.label}</span>
                    </span>
                    <span className="adm-stat-value" style={{ fontSize: 24, lineHeight: '30px' }}>
                      {item.value.toLocaleString('en-IN')}
                    </span>
                  </div>
                ))}
              </div>
            </div>

            <div className="adm-card" style={{ display: 'flex', flexDirection: 'column', justifyContent: 'space-between', gap: 16 }}>
              <div style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
                <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between' }}>
                  <span className="adm-stat-label">Failed Notifications</span>
                  <BellOff
                    size={18}
                    style={{ color: data.failedNotifications > 0 ? 'var(--adm-danger)' : 'var(--adm-text-muted)' }}
                    aria-hidden="true"
                  />
                </div>
                <div
                  className="adm-stat-value"
                  style={{ color: data.failedNotifications > 0 ? 'var(--adm-danger)' : 'var(--adm-text)' }}
                >
                  {data.failedNotifications.toLocaleString('en-IN')}
                </div>
                <p className="adm-muted" style={{ margin: 0, fontSize: 13 }}>
                  Delivery logs with status <span className="adm-mono">FAILED</span> across all tenants.
                </p>
              </div>

              <div style={{ display: 'flex', flexWrap: 'wrap', gap: 10 }}>
                <Link to="/admin/notifications/failures" className="adm-btn adm-btn-secondary adm-btn-md">
                  <BellOff size={15} aria-hidden="true" />
                  <span>View Failed Notifications</span>
                </Link>
                <Link to="/admin/audit" className="adm-btn adm-btn-ghost adm-btn-md">
                  <ClipboardList size={15} aria-hidden="true" />
                  <span>Audit Logs</span>
                </Link>
              </div>
            </div>
          </section>
        </>
      ) : null}
    </div>
  );
}
