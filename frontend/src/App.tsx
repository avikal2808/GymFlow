import React from 'react';
import { BrowserRouter, Navigate, Route, Routes, useLocation } from 'react-router-dom';
import { AppShell } from './components/AppShell';
import { AdminShell } from './components/admin/AdminShell';
import { AdminToastProvider } from './components/admin/AdminToast';
import { AuthProvider, useAuth } from './context/AuthContext';
import { DashboardPage } from './pages/DashboardPage';
import { LoginPage } from './pages/LoginPage';
import { MemberProfilePage } from './pages/MemberProfilePage';
import { MembersPage } from './pages/MembersPage';
import { PaymentsPage } from './pages/PaymentsPage';
import { SettingsPage } from './pages/SettingsPage';
import { WhatsAppPage } from './pages/WhatsAppPage';
import { AdminAuditPage } from './pages/admin/AdminAuditPage';
import { AdminDashboardPage } from './pages/admin/AdminDashboardPage';
import { AdminGymDetailPage } from './pages/admin/AdminGymDetailPage';
import { AdminGymsPage } from './pages/admin/AdminGymsPage';
import { AdminLoginPage } from './pages/admin/AdminLoginPage';
import { AdminNotificationFailuresPage } from './pages/admin/AdminNotificationFailuresPage';

function RequireAuth({ children }: { children: React.ReactNode }) {
  const { isAuthenticated, user, loading } = useAuth();

  if (loading) {
    return (
      <div
        style={{
          minHeight: '100vh',
          display: 'flex',
          alignItems: 'center',
          justifyContent: 'center',
          background: 'var(--color-surface)',
        }}
      >
        <p className="t-body-md" style={{ color: 'var(--color-on-surface-variant)' }}>
          Loading GymFlow...
        </p>
      </div>
    );
  }

  if (!isAuthenticated) {
    return <Navigate to="/login" replace />;
  }

  if (user?.role === 'SUPER_ADMIN') {
    return <Navigate to="/admin" replace />;
  }

  return <>{children}</>;
}

function RequireAdminAuth({ children }: { children: React.ReactNode }) {
  const { isAuthenticated, user, loading } = useAuth();
  const location = useLocation();

  if (loading) {
    return (
      <div
        className="admin-theme"
        style={{
          minHeight: '100vh',
          display: 'flex',
          alignItems: 'center',
          justifyContent: 'center',
        }}
      >
        <p className="adm-muted" style={{ margin: 0 }}>
          Loading Platform Admin...
        </p>
      </div>
    );
  }

  if (!isAuthenticated) {
    const returnTo = encodeURIComponent(`${location.pathname}${location.search}`);
    return <Navigate to={`/admin/login?returnTo=${returnTo}`} replace />;
  }

  if (user?.role !== 'SUPER_ADMIN') {
    return <Navigate to="/" replace />;
  }

  return <>{children}</>;
}

export function AppRoutes() {
  return (
    <AdminToastProvider>
      <Routes>
        <Route path="/login" element={<LoginPage />} />
        <Route
          element={
            <RequireAuth>
              <AppShell />
            </RequireAuth>
          }
        >
          <Route path="/" element={<DashboardPage />} />
          <Route path="/members" element={<MembersPage />} />
          <Route path="/members/:memberId" element={<MemberProfilePage />} />
          <Route path="/payments" element={<PaymentsPage />} />
          <Route path="/whatsapp" element={<WhatsAppPage />} />
          <Route path="/settings" element={<SettingsPage />} />
        </Route>

        <Route path="/admin/login" element={<AdminLoginPage />} />
        <Route
          path="/admin"
          element={
            <RequireAdminAuth>
              <AdminShell />
            </RequireAdminAuth>
          }
        >
          <Route index element={<AdminDashboardPage />} />
          <Route path="dashboard" element={<AdminDashboardPage />} />
          <Route path="gyms" element={<AdminGymsPage />} />
          <Route path="gyms/:gymId" element={<AdminGymDetailPage />} />
          <Route path="gyms/:gymId/notifications" element={<AdminGymDetailPage />} />
          <Route path="audit" element={<AdminAuditPage />} />
          <Route path="notifications/failures" element={<AdminNotificationFailuresPage />} />
          <Route path="*" element={<Navigate to="/admin" replace />} />
        </Route>

        <Route path="*" element={<Navigate to="/" replace />} />
      </Routes>
    </AdminToastProvider>
  );
}

export function App() {
  return (
    <AuthProvider>
      <BrowserRouter>
        <AppRoutes />
      </BrowserRouter>
    </AuthProvider>
  );
}

export default App;
