import React, { useCallback, useEffect, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import {
  ChevronRight,
  Download,
  Lock,
  LogOut,
  Plus,
  RotateCcw,
  Trash2,
  Upload,
  Zap,
} from 'lucide-react';
import { ApiError } from '../api/client';
import { authApi, gymApi, membersApi, plansApi } from '../api/endpoints';
import { BottomSheet } from '../components/BottomSheet';
import { useAuth } from '../context/AuthContext';
import type { CsvImportResponse, GymResponse, PlanResponse } from '../types/api';
import { formatDate, formatInr } from '../utils/format';

export function SettingsPage() {
  const { user, usage, logout, refreshSession } = useAuth();
  const navigate = useNavigate();
  const writesAllowed = usage ? usage.writesAllowed : true;

  const [gym, setGym] = useState<GymResponse | null>(null);
  const [plans, setPlans] = useState<PlanResponse[]>([]);
  const [loading, setLoading] = useState(true);
  const [bannerMsg, setBannerMsg] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  // Gym profile form
  const [name, setName] = useState('');
  const [ownerName, setOwnerName] = useState('');
  const [city, setCity] = useState('');
  const [address, setAddress] = useState('');
  const [email, setEmail] = useState('');
  const [phone, setPhone] = useState('');
  const [whatsappNumber, setWhatsappNumber] = useState('');
  const [savingGym, setSavingGym] = useState(false);

  // Reminder toggles (UI state)
  const [rem7d, setRem7d] = useState(true);
  const [rem3d, setRem3d] = useState(true);
  const [rem1d, setRem1d] = useState(true);

  // Add Plan Sheet
  const [planOpen, setPlanOpen] = useState(false);
  const [planName, setPlanName] = useState('');
  const [planMonths, setPlanMonths] = useState('1');
  const [planPrice, setPlanPrice] = useState('');
  const [planError, setPlanError] = useState<string | null>(null);
  const [planSaving, setPlanSaving] = useState(false);

  // CSV Import Sheet
  const [importOpen, setImportOpen] = useState(false);
  const [csvFile, setCsvFile] = useState<File | null>(null);
  const [importing, setImporting] = useState(false);
  const [importResult, setImportResult] = useState<CsvImportResponse | null>(null);
  const [importError, setImportError] = useState<string | null>(null);

  // Change Password Sheet
  const [pwOpen, setPwOpen] = useState(false);
  const [currentPassword, setCurrentPassword] = useState('');
  const [newPassword, setNewPassword] = useState('');
  const [pwError, setPwError] = useState<string | null>(null);
  const [pwSaving, setPwSaving] = useState(false);

  const loadSettings = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const [g, p] = await Promise.all([gymApi.get(), plansApi.list(true)]);
      setGym(g);
      setPlans(p);
      setName(g.name);
      setOwnerName(g.ownerName);
      setCity(g.city || '');
      setAddress(g.address || '');
      setEmail(g.email || '');
      setPhone(g.phone || '');
      setWhatsappNumber(g.whatsappNumber || '');
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Failed to load settings.');
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void loadSettings();
  }, [loadSettings]);

  const handleSaveGym = async (e: React.FormEvent) => {
    e.preventDefault();
    setBannerMsg(null);
    setError(null);
    setSavingGym(true);
    try {
      const updated = await gymApi.update({
        name: name.trim(),
        ownerName: ownerName.trim(),
        city: city.trim() || undefined,
        address: address.trim() || undefined,
        email: email.trim() || undefined,
        phone: phone.trim() || undefined,
        whatsappNumber: whatsappNumber.trim() || undefined,
      });
      setGym(updated);
      setBannerMsg('Gym profile updated.');
      await refreshSession();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Could not update gym profile.');
    } finally {
      setSavingGym(false);
    }
  };

  const handleCreatePlan = async (e: React.FormEvent) => {
    e.preventDefault();
    setPlanError(null);
    setPlanSaving(true);
    try {
      await plansApi.create({
        name: planName.trim(),
        durationMonths: Number(planMonths),
        price: Number(planPrice),
      });
      setPlanOpen(false);
      setPlanName('');
      setPlanMonths('1');
      setPlanPrice('');
      await loadSettings();
    } catch (err) {
      setPlanError(err instanceof ApiError ? err.message : 'Could not create plan.');
    } finally {
      setPlanSaving(false);
    }
  };

  const handleTogglePlanArchive = async (plan: PlanResponse) => {
    try {
      if (plan.archived) {
        await plansApi.restore(plan.id);
      } else {
        await plansApi.archive(plan.id);
      }
      await loadSettings();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Failed to update plan.');
    }
  };

  const handleCsvImport = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!csvFile) return;
    setImportError(null);
    setImporting(true);
    try {
      const result = await membersApi.importCsv(csvFile);
      setImportResult(result);
      await refreshSession();
    } catch (err) {
      setImportError(err instanceof ApiError ? err.message : 'CSV import failed.');
    } finally {
      setImporting(false);
    }
  };

  const handleExportCsv = async () => {
    try {
      await membersApi.exportCsv();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'CSV export failed.');
    }
  };

  const handleChangePassword = async (e: React.FormEvent) => {
    e.preventDefault();
    setPwError(null);
    setPwSaving(true);
    try {
      await authApi.changePassword({ currentPassword, newPassword });
      setPwOpen(false);
      setCurrentPassword('');
      setNewPassword('');
      setBannerMsg('Password changed successfully.');
    } catch (err) {
      setPwError(err instanceof ApiError ? err.message : 'Failed to change password.');
    } finally {
      setPwSaving(false);
    }
  };

  const handleLogout = async () => {
    await logout();
    navigate('/login', { replace: true });
  };

  const used = usage?.membersUsed ?? 0;
  const limit = usage?.memberLimit ?? gym?.activeMemberLimit ?? 100;
  const pct = limit > 0 ? Math.min(100, Math.round((used / limit) * 100)) : 0;

  return (
    <>
      <header className="page-header" style={{ padding: '16px' }}>
        <div className="page-header-row">
          <div>
            <h1 className="t-headline-md" style={{ margin: 0 }}>
              Settings &amp; Operations
            </h1>
            <p className="t-body-sm" style={{ margin: 0, color: 'var(--color-on-surface-variant)' }}>
              {gym?.name || 'Gym'}
              {gym?.city ? `, ${gym.city}` : ''}
            </p>
          </div>
          <span className="badge badge-success">{user?.role || 'OWNER'}</span>
        </div>
      </header>

      <main className="page-main">
        {bannerMsg && (
          <div className="banner-warning" role="status">
            <span className="t-body-sm">{bannerMsg}</span>
          </div>
        )}
        {error && (
          <div className="banner-error" role="alert">
            <span className="t-body-sm">{error}</span>
          </div>
        )}

        {loading && !gym ? (
          <div className="card">
            <p className="t-body-md" style={{ margin: 0, color: 'var(--color-on-surface-variant)' }}>
              Loading gym settings...
            </p>
          </div>
        ) : (
          <>
            {/* 1. Gym Profile */}
            <section aria-label="Gym profile" style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
              <h2 className="t-title-md" style={{ margin: 0 }}>
                Gym Profile
              </h2>
              <form className="card" onSubmit={handleSaveGym} style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
                <label className="field">
                  <span className="t-label-sm" style={{ color: 'var(--color-on-surface-variant)' }}>
                    Gym Name
                  </span>
                  <input
                    type="text"
                    required
                    value={name}
                    onChange={(e) => setName(e.target.value)}
                    className="input"
                  />
                </label>

                <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: 8 }}>
                  <label className="field">
                    <span className="t-label-sm" style={{ color: 'var(--color-on-surface-variant)' }}>
                      City
                    </span>
                    <input
                      type="text"
                      value={city}
                      onChange={(e) => setCity(e.target.value)}
                      className="input"
                    />
                  </label>
                  <label className="field">
                    <span className="t-label-sm" style={{ color: 'var(--color-on-surface-variant)' }}>
                      Address
                    </span>
                    <input
                      type="text"
                      value={address}
                      onChange={(e) => setAddress(e.target.value)}
                      className="input"
                    />
                  </label>
                </div>

                <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: 8 }}>
                  <label className="field">
                    <span className="t-label-sm" style={{ color: 'var(--color-on-surface-variant)' }}>
                      Owner Name
                    </span>
                    <input
                      type="text"
                      required
                      value={ownerName}
                      onChange={(e) => setOwnerName(e.target.value)}
                      className="input"
                    />
                  </label>
                  <label className="field">
                    <span className="t-label-sm" style={{ color: 'var(--color-on-surface-variant)' }}>
                      Contact Email
                    </span>
                    <input
                      type="email"
                      value={email}
                      onChange={(e) => setEmail(e.target.value)}
                      className="input"
                    />
                  </label>
                </div>

                <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: 8 }}>
                  <label className="field">
                    <span className="t-label-sm" style={{ color: 'var(--color-on-surface-variant)' }}>
                      Gym Phone
                    </span>
                    <input
                      type="tel"
                      value={phone}
                      onChange={(e) => setPhone(e.target.value)}
                      className="input tabular-nums"
                    />
                  </label>
                  <label className="field">
                    <span className="t-label-sm" style={{ color: 'var(--color-on-surface-variant)' }}>
                      WABA Number
                    </span>
                    <input
                      type="tel"
                      placeholder="+919876543210"
                      value={whatsappNumber}
                      onChange={(e) => setWhatsappNumber(e.target.value)}
                      className="input tabular-nums"
                    />
                  </label>
                </div>

                <div style={{ display: 'flex', justifyContent: 'flex-end', paddingTop: 4 }}>
                  <button type="submit" className="btn btn-primary" disabled={!writesAllowed || savingGym}>
                    {savingGym ? 'Saving...' : 'Save Changes'}
                  </button>
                </div>
              </form>
            </section>

            {/* 2. Subscription & Member Capacity */}
            <section
              aria-label="Subscription and member capacity"
              style={{ display: 'flex', flexDirection: 'column', gap: 12 }}
            >
              <h2 className="t-title-md" style={{ margin: 0 }}>
                Subscription &amp; Capacity
              </h2>
              <article className="card" style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
                <div style={{ display: 'flex', alignItems: 'flex-start', justifyContent: 'space-between', gap: 8 }}>
                  <div style={{ display: 'flex', flexDirection: 'column', gap: 4 }}>
                    <span className="badge badge-success tabular-nums" style={{ alignSelf: 'flex-start' }}>
                      {usage?.tier || gym?.tier} • {usage?.tier === 'PRO' ? '₹599/mo' : '₹399/mo'}
                    </span>
                    {usage?.trialEndsAt && (
                      <p
                        className="t-body-sm tabular-nums"
                        style={{ margin: 0, color: 'var(--color-on-surface-variant)' }}
                      >
                        Trial ends {formatDate(usage.trialEndsAt)}
                      </p>
                    )}
                  </div>
                  <span className="t-label-md" style={{ color: 'var(--color-emerald-ink)' }}>
                    {usage?.subscriptionStatus || gym?.subscriptionStatus}
                  </span>
                </div>

                <div style={{ display: 'flex', flexDirection: 'column', gap: 6 }}>
                  <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: 8 }}>
                    <span className="t-body-sm" style={{ color: 'var(--color-on-surface-variant)' }}>
                      Member Capacity
                    </span>
                    <span className="t-label-md tabular-nums">
                      {used} / {limit} Active
                    </span>
                  </div>
                  <div
                    style={{
                      width: '100%',
                      height: 8,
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

                {usage?.tier !== 'PRO' && (
                  <button
                    type="button"
                    className="btn btn-secondary"
                    onClick={() =>
                      setBannerMsg('Contact GymFlow support on WhatsApp to upgrade to Pro (200 Members • ₹599/mo).')
                    }
                  >
                    <Zap size={16} style={{ color: 'var(--color-primary-container)' }} />
                    <span className="tabular-nums">Upgrade to Pro (200 Members • ₹599/mo)</span>
                  </button>
                )}
              </article>
            </section>

            {/* 3. Membership Plans */}
            <section aria-label="Membership plans" style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
              <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between' }}>
                <h2 className="t-title-md" style={{ margin: 0 }}>
                  Membership Plans
                </h2>
                <button
                  type="button"
                  className="btn btn-subtle"
                  disabled={!writesAllowed}
                  onClick={() => {
                    setPlanError(null);
                    setPlanOpen(true);
                  }}
                >
                  <Plus size={16} />
                  <span>Add Plan</span>
                </button>
              </div>

              <div className="card" style={{ padding: 0, overflow: 'hidden' }}>
                {plans.map((p, idx) => (
                  <div
                    key={p.id}
                    style={{
                      padding: 16,
                      display: 'flex',
                      alignItems: 'center',
                      justifyContent: 'space-between',
                      gap: 12,
                      borderTop: idx > 0 ? '1px solid var(--color-hairline)' : undefined,
                    }}
                  >
                    <div>
                      <div className="t-title-md">
                        {p.name} {p.archived ? '(Archived)' : ''}
                      </div>
                      <div
                        className="t-body-sm tabular-nums"
                        style={{ color: 'var(--color-on-surface-variant)' }}
                      >
                        {p.durationMonths} {p.durationMonths === 1 ? 'Month' : 'Months'} • {formatInr(p.price)}
                      </div>
                    </div>
                    <button
                      type="button"
                      className="btn-icon"
                      aria-label={p.archived ? `Restore ${p.name}` : `Archive ${p.name}`}
                      disabled={!writesAllowed}
                      style={{ background: 'var(--color-surface-low)', color: 'var(--color-on-surface-variant)' }}
                      onClick={() => handleTogglePlanArchive(p)}
                    >
                      {p.archived ? <RotateCcw size={16} /> : <Trash2 size={16} />}
                    </button>
                  </div>
                ))}
              </div>
            </section>

            {/* 4. WhatsApp & Reminders */}
            <section aria-label="WhatsApp and reminders" style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
              <h2 className="t-title-md" style={{ margin: 0 }}>
                WhatsApp &amp; Reminders
              </h2>
              <div className="card" style={{ padding: 0, overflow: 'hidden' }}>
                {[
                  { label: '7-Day Expiry Reminder', value: rem7d, toggle: () => setRem7d((v) => !v) },
                  { label: '3-Day Expiry Reminder', value: rem3d, toggle: () => setRem3d((v) => !v) },
                  { label: '1-Day Expiry Reminder', value: rem1d, toggle: () => setRem1d((v) => !v) },
                ].map((item, idx) => (
                  <div
                    key={item.label}
                    style={{
                      padding: 16,
                      display: 'flex',
                      alignItems: 'center',
                      justifyContent: 'space-between',
                      gap: 12,
                      borderTop: idx > 0 ? '1px solid var(--color-hairline)' : undefined,
                    }}
                  >
                    <span className="t-body-md">{item.label}</span>
                    <button
                      type="button"
                      role="switch"
                      aria-checked={item.value}
                      className={`switch${item.value ? ' is-on' : ''}`}
                      onClick={item.toggle}
                    >
                      <span className="switch-thumb" />
                    </button>
                  </div>
                ))}
              </div>
            </section>

            {/* 5. Member Data & Account */}
            <section aria-label="Member data and account" style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
              <h2 className="t-title-md" style={{ margin: 0 }}>
                Member Data &amp; Account
              </h2>
              <div className="card" style={{ padding: 0, overflow: 'hidden' }}>
                <button
                  type="button"
                  disabled={!writesAllowed}
                  onClick={() => {
                    setImportResult(null);
                    setImportError(null);
                    setCsvFile(null);
                    setImportOpen(true);
                  }}
                  style={{
                    width: '100%',
                    minHeight: 52,
                    padding: '12px 16px',
                    background: 'transparent',
                    border: 'none',
                    display: 'flex',
                    alignItems: 'center',
                    justifyContent: 'space-between',
                  }}
                >
                  <span style={{ display: 'flex', alignItems: 'center', gap: 12 }}>
                    <Upload size={18} style={{ color: 'var(--color-emerald-ink)' }} />
                    <span className="t-title-md">Import Members via CSV</span>
                  </span>
                  <ChevronRight size={18} style={{ color: 'var(--color-on-surface-variant)' }} />
                </button>

                <button
                  type="button"
                  onClick={handleExportCsv}
                  style={{
                    width: '100%',
                    minHeight: 52,
                    padding: '12px 16px',
                    background: 'transparent',
                    border: 'none',
                    borderTop: '1px solid var(--color-hairline)',
                    display: 'flex',
                    alignItems: 'center',
                    justifyContent: 'space-between',
                  }}
                >
                  <span style={{ display: 'flex', alignItems: 'center', gap: 12 }}>
                    <Download size={18} />
                    <span className="t-title-md">Export All Members (CSV)</span>
                  </span>
                  <ChevronRight size={18} style={{ color: 'var(--color-on-surface-variant)' }} />
                </button>

                <button
                  type="button"
                  onClick={() => {
                    setPwError(null);
                    setPwOpen(true);
                  }}
                  style={{
                    width: '100%',
                    minHeight: 52,
                    padding: '12px 16px',
                    background: 'transparent',
                    border: 'none',
                    borderTop: '1px solid var(--color-hairline)',
                    display: 'flex',
                    alignItems: 'center',
                    justifyContent: 'space-between',
                  }}
                >
                  <span style={{ display: 'flex', alignItems: 'center', gap: 12 }}>
                    <Lock size={18} />
                    <span className="t-title-md">Change Password</span>
                  </span>
                  <ChevronRight size={18} style={{ color: 'var(--color-on-surface-variant)' }} />
                </button>
              </div>

              <button type="button" className="btn btn-danger" onClick={handleLogout}>
                <LogOut size={16} />
                <span>Log Out</span>
              </button>
            </section>
          </>
        )}
      </main>

      {/* Add Plan Sheet */}
      <BottomSheet open={planOpen} title="Add Membership Plan" onClose={() => setPlanOpen(false)}>
        <form onSubmit={handleCreatePlan} style={{ display: 'flex', flexDirection: 'column', gap: 14 }}>
          {planError && (
            <div className="banner-error" role="alert">
              <span className="t-body-sm">{planError}</span>
            </div>
          )}
          <label className="field">
            <span className="t-label-md">Plan Name *</span>
            <input
              type="text"
              required
              maxLength={80}
              placeholder="Quarterly"
              value={planName}
              onChange={(e) => setPlanName(e.target.value)}
              className="input"
            />
          </label>
          <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: 10 }}>
            <label className="field">
              <span className="t-label-md">Duration (Months) *</span>
              <input
                type="number"
                required
                min={1}
                max={36}
                value={planMonths}
                onChange={(e) => setPlanMonths(e.target.value)}
                className="input tabular-nums"
              />
            </label>
            <label className="field">
              <span className="t-label-md">Price (₹) *</span>
              <input
                type="number"
                required
                min={0}
                step="0.01"
                value={planPrice}
                onChange={(e) => setPlanPrice(e.target.value)}
                className="input tabular-nums"
              />
            </label>
          </div>
          <button type="submit" className="btn btn-primary" disabled={planSaving}>
            {planSaving ? 'Creating...' : 'Create Plan'}
          </button>
        </form>
      </BottomSheet>

      {/* CSV Import Sheet */}
      <BottomSheet
        open={importOpen}
        title="Import Members via CSV"
        subtitle="Max 5 MB • Max 2,000 rows"
        onClose={() => setImportOpen(false)}
      >
        <div style={{ display: 'flex', flexDirection: 'column', gap: 14 }}>
          <button
            type="button"
            className="btn btn-outline"
            onClick={() => void membersApi.downloadImportTemplate()}
          >
            <Download size={16} />
            <span>Download CSV Template</span>
          </button>

          <form onSubmit={handleCsvImport} style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
            {importError && (
              <div className="banner-error" role="alert">
                <span className="t-body-sm">{importError}</span>
              </div>
            )}

            <input
              type="file"
              accept=".csv,text/csv"
              onChange={(e) => setCsvFile(e.target.files?.[0] || null)}
              className="input"
            />

            <button type="submit" className="btn btn-primary" disabled={!csvFile || importing}>
              {importing ? 'Importing...' : 'Upload & Import'}
            </button>
          </form>

          {importResult && (
            <div className="card" style={{ background: 'var(--color-surface)' }}>
              <div className="t-label-lg tabular-nums">
                Imported {importResult.imported} • Skipped {importResult.skipped} • Failed {importResult.failed}
              </div>
              {importResult.rows.slice(0, 5).map((r) => (
                <div key={r.rowNumber} className="t-body-sm tabular-nums" style={{ marginTop: 4 }}>
                  Row {r.rowNumber} ({r.name}): <strong>{r.status}</strong> — {r.message}
                </div>
              ))}
            </div>
          )}
        </div>
      </BottomSheet>

      {/* Change Password Sheet */}
      <BottomSheet open={pwOpen} title="Change Password" onClose={() => setPwOpen(false)}>
        <form onSubmit={handleChangePassword} style={{ display: 'flex', flexDirection: 'column', gap: 14 }}>
          {pwError && (
            <div className="banner-error" role="alert">
              <span className="t-body-sm">{pwError}</span>
            </div>
          )}
          <label className="field">
            <span className="t-label-md">Current Password</span>
            <input
              type="password"
              required
              value={currentPassword}
              onChange={(e) => setCurrentPassword(e.target.value)}
              className="input"
            />
          </label>
          <label className="field">
            <span className="t-label-md">New Password (min 8 chars)</span>
            <input
              type="password"
              required
              minLength={8}
              maxLength={100}
              value={newPassword}
              onChange={(e) => setNewPassword(e.target.value)}
              className="input"
            />
          </label>
          <button type="submit" className="btn btn-primary" disabled={pwSaving}>
            {pwSaving ? 'Updating...' : 'Update Password'}
          </button>
        </form>
      </BottomSheet>
    </>
  );
}
