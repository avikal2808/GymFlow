import React, { useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { AlertCircle, Lock, Mail } from 'lucide-react';
import { ApiError } from '../api/client';
import { useAuth } from '../context/AuthContext';

export function LoginPage() {
  const { login } = useAuth();
  const navigate = useNavigate();

  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);
    setSubmitting(true);
    try {
      await login({ email: email.trim(), password });
      navigate('/', { replace: true });
    } catch (err) {
      if (err instanceof ApiError) {
        setError(err.message);
      } else {
        setError('Unable to sign in. Check your connection and try again.');
      }
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <div
      style={{
        minHeight: '100vh',
        display: 'flex',
        alignItems: 'center',
        justifyContent: 'center',
        padding: '24px 16px',
        background: 'var(--color-surface)',
      }}
    >
      <div style={{ width: '100%', maxWidth: '390px', display: 'flex', flexDirection: 'column', gap: 20 }}>
        <div style={{ display: 'flex', flexDirection: 'column', gap: 6 }}>
          <div style={{ display: 'flex', alignItems: 'center', gap: 6 }}>
            <span
              style={{
                width: 8,
                height: 8,
                borderRadius: '9999px',
                background: 'var(--color-emerald)',
              }}
            />
            <span
              className="t-label-sm"
              style={{ color: 'var(--color-on-surface-variant)', textTransform: 'uppercase' }}
            >
              GymFlow
            </span>
          </div>
          <h1 className="t-headline-lg" style={{ margin: 0 }}>
            Owner Sign In
          </h1>
          <p className="t-body-md" style={{ margin: 0, color: 'var(--color-on-surface-variant)' }}>
            Manage memberships, collections, and WhatsApp reminders.
          </p>
        </div>

        <form className="card" onSubmit={handleSubmit} style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
          {error && (
            <div className="banner-error" role="alert">
              <AlertCircle size={18} style={{ flexShrink: 0, marginTop: 1 }} aria-hidden="true" />
              <span className="t-body-sm">{error}</span>
            </div>
          )}

          <label className="field">
            <span className="t-label-md">Email</span>
            <div style={{ position: 'relative', display: 'flex', alignItems: 'center' }}>
              <Mail
                size={16}
                style={{
                  position: 'absolute',
                  left: 14,
                  color: 'var(--color-on-surface-variant)',
                  pointerEvents: 'none',
                }}
              />
              <input
                type="email"
                required
                autoComplete="email"
                placeholder="owner@gymflow.app"
                value={email}
                onChange={(e) => setEmail(e.target.value)}
                className="input"
                style={{ paddingLeft: 40 }}
              />
            </div>
          </label>

          <label className="field">
            <span className="t-label-md">Password</span>
            <div style={{ position: 'relative', display: 'flex', alignItems: 'center' }}>
              <Lock
                size={16}
                style={{
                  position: 'absolute',
                  left: 14,
                  color: 'var(--color-on-surface-variant)',
                  pointerEvents: 'none',
                }}
              />
              <input
                type="password"
                required
                autoComplete="current-password"
                placeholder="Enter password"
                value={password}
                onChange={(e) => setPassword(e.target.value)}
                className="input"
                style={{ paddingLeft: 40 }}
              />
            </div>
          </label>

          <button type="submit" className="btn btn-primary" disabled={submitting} style={{ width: '100%' }}>
            {submitting ? 'Signing In...' : 'Sign In'}
          </button>
        </form>
      </div>
    </div>
  );
}
