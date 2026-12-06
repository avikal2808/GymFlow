import { useState } from 'react';
import { NavLink, Outlet, useLocation, useNavigate } from 'react-router-dom';
import {
  BellOff,
  Building2,
  ClipboardList,
  LayoutDashboard,
  LogOut,
  Menu,
  ShieldAlert,
  X,
} from 'lucide-react';
import { useAuth } from '../../context/AuthContext';
import { DeactivateAdminDialog } from './DeactivateAdminDialog';

const ADMIN_NAV = [
  { to: '/admin', label: 'Dashboard', icon: LayoutDashboard, end: true },
  { to: '/admin/gyms', label: 'Gyms', icon: Building2, end: false },
  { to: '/admin/audit', label: 'Audit Logs', icon: ClipboardList, end: false },
  { to: '/admin/notifications/failures', label: 'Failed Notifications', icon: BellOff, end: false },
] as const;

function getPageTitle(pathname: string): string {
  if (pathname === '/admin' || pathname === '/admin/dashboard') return 'Dashboard';
  if (pathname === '/admin/gyms') return 'Gyms';
  if (pathname.startsWith('/admin/gyms/')) return 'Gym Details';
  if (pathname.startsWith('/admin/audit')) return 'Audit Logs';
  if (pathname.startsWith('/admin/notifications/failures')) return 'Failed Notifications';
  return 'Platform Admin';
}

export function AdminShell() {
  const { user, logout } = useAuth();
  const navigate = useNavigate();
  const location = useLocation();

  const [drawerOpen, setDrawerOpen] = useState(false);
  const [deactivateOpen, setDeactivateOpen] = useState(false);
  const [loggingOut, setLoggingOut] = useState(false);

  const handleLogout = async () => {
    setLoggingOut(true);
    try {
      await logout();
      navigate('/admin/login', { replace: true });
    } finally {
      setLoggingOut(false);
    }
  };

  return (
    <div className="admin-theme adm-shell">
      <div
        className={`adm-drawer-backdrop${drawerOpen ? ' is-open' : ''}`}
        onClick={() => setDrawerOpen(false)}
        aria-hidden="true"
      />

      <aside
        className={`adm-sidebar${drawerOpen ? ' is-open' : ''}`}
        aria-label="Super Admin navigation"
      >
        <div>
          <div className="adm-sidebar-brand">
            <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between' }}>
              <div style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
                <span
                  style={{
                    width: 8,
                    height: 8,
                    borderRadius: '9999px',
                    background: 'var(--adm-primary)',
                  }}
                />
                <span className="adm-stat-label" style={{ color: 'var(--adm-primary)' }}>
                  GymFlow
                </span>
              </div>
              <button
                type="button"
                aria-label="Close navigation menu"
                className="adm-btn adm-btn-ghost adm-btn-sm adm-mobile-menu-btn"
                onClick={() => setDrawerOpen(false)}
              >
                <X size={16} aria-hidden="true" />
              </button>
            </div>
            <div style={{ fontFamily: 'var(--font-display)', fontWeight: 700, fontSize: 17, marginTop: 6 }}>
              Platform Admin
            </div>
          </div>

          <nav>
            <ul className="adm-nav-list">
              {ADMIN_NAV.map((item) => {
                const Icon = item.icon;
                return (
                  <li key={item.to}>
                    <NavLink
                      to={item.to}
                      end={item.end}
                      onClick={() => setDrawerOpen(false)}
                      className={({ isActive }) => `adm-nav-link${isActive ? ' is-active' : ''}`}
                    >
                      <Icon size={17} strokeWidth={1.9} aria-hidden="true" />
                      <span>{item.label}</span>
                    </NavLink>
                  </li>
                );
              })}
            </ul>
          </nav>
        </div>

        <div style={{ display: 'flex', flexDirection: 'column', gap: 10, borderTop: '1px solid var(--adm-border)', paddingTop: 14 }}>
          {user && (
            <div style={{ padding: '0 6px' }}>
              <div style={{ fontWeight: 600, fontSize: 13.5, color: 'var(--adm-text)' }}>{user.name}</div>
              <div className="adm-muted" style={{ fontSize: 12, wordBreak: 'break-all' }}>
                {user.email}
              </div>
            </div>
          )}

          <button
            type="button"
            className="adm-btn adm-btn-ghost adm-btn-sm"
            style={{ justifyContent: 'flex-start', padding: '0 8px' }}
            onClick={() => {
              setDrawerOpen(false);
              setDeactivateOpen(true);
            }}
          >
            <ShieldAlert size={15} aria-hidden="true" />
            <span>Deactivate Admin</span>
          </button>

          <button
            type="button"
            className="adm-btn adm-btn-secondary adm-btn-md"
            style={{ width: '100%', justifyContent: 'flex-start' }}
            disabled={loggingOut}
            onClick={handleLogout}
          >
            <LogOut size={16} aria-hidden="true" />
            <span>{loggingOut ? 'Signing out...' : 'Sign Out'}</span>
          </button>
        </div>
      </aside>

      <div className="adm-viewport">
        <header className="adm-topbar">
          <div style={{ display: 'flex', alignItems: 'center', gap: 12 }}>
            <button
              type="button"
              aria-label="Open navigation menu"
              className="adm-btn adm-btn-secondary adm-btn-sm adm-mobile-menu-btn"
              onClick={() => setDrawerOpen(true)}
            >
              <Menu size={18} aria-hidden="true" />
            </button>
            <span style={{ fontFamily: 'var(--font-display)', fontWeight: 600, fontSize: 16 }}>
              {getPageTitle(location.pathname)}
            </span>
          </div>

          <span className="adm-badge adm-badge-neutral" style={{ fontSize: 11.5 }}>
            SUPER_ADMIN
          </span>
        </header>

        <main className="adm-main">
          <Outlet />
        </main>
      </div>

      <DeactivateAdminDialog open={deactivateOpen} onClose={() => setDeactivateOpen(false)} />
    </div>
  );
}
