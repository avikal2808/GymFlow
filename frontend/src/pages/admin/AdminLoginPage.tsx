import React, { useEffect, useState } from 'react';
import { useNavigate, useSearchParams } from 'react-router-dom';
import { AlertCircle, Eye, EyeOff, Lock, Mail, ShieldCheck } from 'lucide-react';
import { mapAdminError } from '../../api/adminErrors';
import { useAuth } from '../../context/AuthContext';

export function AdminLoginPage() {
  const { login, logout, isAuthenticated, user, loading } = useAuth();
  const navigate = useNavigate();
  const [searchParams] = useSearchParams();

  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [showPassword, setShowPassword] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});

  const returnTo = searchParams.get('returnTo');
  const safeTarget =
    returnTo && returnTo.startsWith('/admin') && !returnTo.startsWith('/admin/login')
      ? returnTo
      : '/admin';

  useEffect(() => {
    if (!loading && isAuthenticated && user?.role === 'SUPER_ADMIN') {
      navigate(safeTarget, { replace: true });
    }
  }, [loading, isAuthenticated, user, navigate, safeTarget]);

  const validateClient = (): boolean => {
    const nextErrors: Record<string, string> = {};
    const trimmedEmail = email.trim();
    if (!trimmedEmail) {
      nextErrors.email = 'Email is required.';
    } else if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(trimmedEmail)) {
      nextErrors.email = 'Enter a valid email address.';
    }
    if (!password) {
      nextErrors.password = 'Password is required.';
    }
    setFieldErrors(nextErrors);
    return Object.keys(nextErrors).length === 0;
  };

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);
    if (!validateClient()) return;

    setSubmitting(true);
    try {
      const auth = await login({ email: email.trim(), password });
      if (auth.user.role !== 'SUPER_ADMIN') {
        await logout();
        setError('This console is for platform administrators only.');
        return;
      }
      navigate(safeTarget, { replace: true });
    } catch (err) {
      const mapped = mapAdminError(err, 'Unable to sign in. Check your connection and try again.');
      setFieldErrors(mapped.fieldErrors);
      setError(mapped.message);
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <div
      className="admin-theme"
      style={{
        minHeight: '100vh',
        display: 'flex',
        alignItems: 'center',
        justifyContent: 'center',
        padding: '24px 16px',
      }}
    >
      <div style={{ width: '100%', maxWidth: 400, display: 'flex', flexDirection: 'column', gap: 20 }}>
        <div style={{ display: 'flex', flexDirection: 'column', gap: 6 }}>
          <div style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
            <ShieldCheck size={16} style={{ color: 'var(--adm-primary)' }} aria-hidden="true" />
            <span className="adm-stat-label" style={{ color: 'var(--adm-primary)' }}>
              GymFlow — Platform Administration
            </span>
          </div>
          <h1 className="adm-page-title">Super Admin Sign In</h1>
          <p className="adm-muted" style={{ margin: 0, fontSize: 13.5 }}>
            Monitor tenants, manage subscriptions, and inspect platform audit logs.
          </p>
        </div>

        <form
          className="adm-card"
          onSubmit={handleSubmit}
          noValidate
          style={{ display: 'flex', flexDirection: 'column', gap: 16 }}
        >
          {error && (
            <div className="adm-banner-error" role="alert">
              <AlertCircle size={18} style={{ flexShrink: 0, marginTop: 1 }} aria-hidden="true" />
              <span style={{ fontSize: 13 }}>{error}</span>
            </div>
          )}

          <label className="adm-field">
            <span className="adm-field-label">Email</span>
            <div style={{ position: 'relative', display: 'flex', alignItems: 'center' }}>
              <Mail
                size={16}
                style={{
                  position: 'absolute',
                  left: 12,
                  color: 'var(--adm-text-muted)',
                  pointerEvents: 'none',
                }}
                aria-hidden="true"
              />
              <input
                type="email"
                autoComplete="email"
                placeholder="admin@gymflow.app"
                value={email}
                onChange={(e) => setEmail(e.target.value)}
                className="adm-input"
                style={{ paddingLeft: 38 }}
                aria-invalid={Boolean(fieldErrors.email)}
                aria-describedby={fieldErrors.email ? 'admin-email-err' : undefined}
                disabled={submitting}
              />
            </div>
            {fieldErrors.email && (
              <span id="admin-email-err" className="adm-field-error">
                {fieldErrors.email}
              </span>
            )}
          </label>

          <label className="adm-field">
            <span className="adm-field-label">Password</span>
            <div style={{ position: 'relative', display: 'flex', alignItems: 'center' }}>
              <Lock
                size={16}
                style={{
                  position: 'absolute',
                  left: 12,
                  color: 'var(--adm-text-muted)',
                  pointerEvents: 'none',
                }}
                aria-hidden="true"
              />
              <input
                type={showPassword ? 'text' : 'password'}
                autoComplete="current-password"
                placeholder="Enter password"
                value={password}
                onChange={(e) => setPassword(e.target.value)}
                className="adm-input"
                style={{ paddingLeft: 38, paddingRight: 40 }}
                aria-invalid={Boolean(fieldErrors.password)}
                aria-describedby={fieldErrors.password ? 'admin-password-err' : undefined}
                disabled={submitting}
              />
              <button
                type="button"
                aria-label={showPassword ? 'Hide password' : 'Show password'}
                onClick={() => setShowPassword((prev) => !prev)}
                className="adm-btn adm-btn-ghost adm-btn-sm"
                style={{ position: 'absolute', right: 4, padding: '0 8px' }}
              >
                {showPassword ? <EyeOff size={15} aria-hidden="true" /> : <Eye size={15} aria-hidden="true" />}
              </button>
            </div>
            {fieldErrors.password && (
              <span id="admin-password-err" className="adm-field-error">
                {fieldErrors.password}
              </span>
            )}
          </label>

          <button
            type="submit"
            className="adm-btn adm-btn-primary adm-btn-lg"
            disabled={submitting}
            style={{ width: '100%', marginTop: 4 }}
          >
            {submitting ? 'Signing In...' : 'Sign In'}
          </button>
        </form>
      </div>
    </div>
  );
}
