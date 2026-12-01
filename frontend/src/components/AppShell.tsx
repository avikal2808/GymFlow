import { NavLink, Outlet } from 'react-router-dom';
import {
  AlertTriangle,
  CreditCard,
  LayoutGrid,
  MessageCircle,
  Settings,
  Users,
} from 'lucide-react';
import { useAuth } from '../context/AuthContext';

const NAV_ITEMS = [
  { to: '/', label: 'Dashboard', icon: LayoutGrid, end: true },
  { to: '/members', label: 'Members', icon: Users, end: false },
  { to: '/payments', label: 'Payments', icon: CreditCard, end: false },
  { to: '/whatsapp', label: 'WhatsApp', icon: MessageCircle, end: false },
  { to: '/settings', label: 'Settings', icon: Settings, end: false },
] as const;

export function AppShell() {
  const { gym, usage } = useAuth();
  const writesBlocked = usage !== null && !usage.writesAllowed;

  return (
    <div className="app-shell">
      {/* Desktop Left Sidebar (>= 768px) */}
      <aside className="app-sidebar" aria-label="Primary sidebar navigation">
        <div>
          <div className="sidebar-brand">
            <div style={{ display: 'flex', alignItems: 'center', gap: 6, marginBottom: 4 }}>
              <span
                style={{
                  width: 8,
                  height: 8,
                  borderRadius: '9999px',
                  background: 'var(--color-emerald)',
                }}
              />
              <span className="t-label-sm" style={{ color: 'var(--color-on-surface-variant)', textTransform: 'uppercase' }}>
                GymFlow
              </span>
            </div>
            <div className="t-title-lg" style={{ color: 'var(--color-on-surface)' }}>
              {gym?.name || 'GymFlow'}
            </div>
          </div>

          <ul className="sidebar-nav">
            {NAV_ITEMS.map((item) => {
              const Icon = item.icon;
              return (
                <li key={item.to}>
                  <NavLink
                    to={item.to}
                    end={item.end}
                    className={({ isActive }) => `sidebar-link${isActive ? ' is-active' : ''}`}
                  >
                    <Icon size={18} strokeWidth={1.85} aria-hidden="true" />
                    <span>{item.label}</span>
                  </NavLink>
                </li>
              );
            })}
          </ul>
        </div>

        {usage && (
          <div className="card" style={{ padding: '12px', background: 'var(--color-surface)' }}>
            <div className="t-label-sm" style={{ color: 'var(--color-on-surface-variant)' }}>
              {usage.tier} PLAN
            </div>
            <div className="t-title-md tabular-nums" style={{ marginTop: 4 }}>
              {usage.membersUsed} / {usage.memberLimit} Active
            </div>
          </div>
        )}
      </aside>

      {/* Main Responsive Viewport */}
      <div className="app-viewport">
        {writesBlocked && (
          <div style={{ padding: '12px 16px 0' }}>
            <div className="banner-error" role="alert">
              <AlertTriangle size={18} style={{ flexShrink: 0, marginTop: 2 }} aria-hidden="true" />
              <div>
                <div className="t-label-lg">Subscription Suspended — Read-Only Mode</div>
                <div className="t-body-sm">
                  Creating members, recording payments, and edits are disabled until your{' '}
                  {usage.subscriptionStatus} subscription is renewed. CSV export remains available.
                </div>
              </div>
            </div>
          </div>
        )}

        <Outlet />
      </div>

      {/* Mobile Frosted-Glass 5-Tab Bottom Navigation (< 768px) */}
      <nav className="bottom-nav" aria-label="Primary navigation">
        <ul className="bottom-nav-list">
          {NAV_ITEMS.map((item) => {
            const Icon = item.icon;
            return (
              <li key={item.to}>
                <NavLink
                  to={item.to}
                  end={item.end}
                  className={({ isActive }) => `bottom-nav-link${isActive ? ' is-active' : ''}`}
                >
                  <span className="bottom-nav-pill">
                    <Icon size={20} strokeWidth={1.85} aria-hidden="true" />
                  </span>
                  <span className="t-label-sm">{item.label}</span>
                </NavLink>
              </li>
            );
          })}
        </ul>
      </nav>
    </div>
  );
}
