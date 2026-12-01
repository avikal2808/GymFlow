import React, { useCallback, useEffect, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import {
  Archive,
  ArrowLeft,
  CheckCircle2,
  CreditCard,
  Edit3,
  RefreshCw,
  RotateCcw,
} from 'lucide-react';
import { ApiError } from '../api/client';
import { membersApi, membershipsApi, paymentsApi, plansApi } from '../api/endpoints';
import { BottomSheet } from '../components/BottomSheet';
import { UpgradeLimitModal } from '../components/UpgradeLimitModal';
import { useAuth } from '../context/AuthContext';
import type {
  MemberProfileResponse,
  PaymentMethod,
  PlanResponse,
  RenewalQuoteResponse,
  UpdateMemberRequest,
} from '../types/api';
import {
  formatDate,
  formatDateTime,
  formatInr,
  formatPhone,
  getInitials,
  getMemberStatusBadge,
  getPeriodStatusBadge,
} from '../utils/format';

const PAYMENT_MODES: Array<{ value: PaymentMethod; label: string }> = [
  { value: 'UPI', label: 'UPI' },
  { value: 'CASH', label: 'Cash' },
  { value: 'BANK_TRANSFER', label: 'Bank' },
];

export function MemberProfilePage() {
  const { memberId } = useParams<{ memberId: string }>();
  const { usage, refreshUsage } = useAuth();
  const writesAllowed = usage ? usage.writesAllowed : true;

  const [profile, setProfile] = useState<MemberProfileResponse | null>(null);
  const [plans, setPlans] = useState<PlanResponse[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  // Record Payment Sheet
  const [payOpen, setPayOpen] = useState(false);
  const [payMembershipId, setPayMembershipId] = useState('');
  const [payAmount, setPayAmount] = useState('');
  const [payMethod, setPayMethod] = useState<PaymentMethod>('UPI');
  const [payReference, setPayReference] = useState('');
  const [payError, setPayError] = useState<string | null>(null);
  const [paySaving, setPaySaving] = useState(false);

  // Renew / Assign Plan Sheet
  const [renewOpen, setRenewOpen] = useState(false);
  const [selectedPlanId, setSelectedPlanId] = useState('');
  const [quote, setQuote] = useState<RenewalQuoteResponse | null>(null);
  const [customFee, setCustomFee] = useState('');
  const [renewNotes, setRenewNotes] = useState('');
  const [renewError, setRenewError] = useState<string | null>(null);
  const [renewSaving, setRenewSaving] = useState(false);

  // Edit Member Sheet
  const [editOpen, setEditOpen] = useState(false);
  const [editForm, setEditForm] = useState<UpdateMemberRequest>({ name: '', phone: '' });
  const [editError, setEditError] = useState<string | null>(null);
  const [editSaving, setEditSaving] = useState(false);

  // Upgrade Limit Modal
  const [limitOpen, setLimitOpen] = useState(false);
  const [limitMsg, setLimitMsg] = useState<string | undefined>();

  const loadProfile = useCallback(async () => {
    if (!memberId) return;
    setLoading(true);
    setError(null);
    try {
      const [prof, planList] = await Promise.all([
        membersApi.profile(memberId),
        plansApi.list(false),
      ]);
      setProfile(prof);
      setPlans(planList);

      const unpaid = prof.memberships.find((m) => !m.cancelled && m.outstandingBalance > 0);
      if (unpaid) {
        setPayMembershipId(unpaid.id);
        setPayAmount(String(unpaid.outstandingBalance));
      }
      if (planList.length > 0 && !selectedPlanId) {
        setSelectedPlanId(planList[0].id);
        setCustomFee(String(planList[0].price));
      }
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Failed to load member profile.');
    } finally {
      setLoading(false);
    }
  }, [memberId, selectedPlanId]);

  useEffect(() => {
    void loadProfile();
  }, [loadProfile]);

  useEffect(() => {
    if (!renewOpen || !memberId || !selectedPlanId) return;
    let active = true;
    (async () => {
      try {
        const q = await membershipsApi.renewalQuote(memberId, selectedPlanId);
        if (active) {
          setQuote(q);
          setCustomFee(String(q.fee));
        }
      } catch {
        if (active) setQuote(null);
      }
    })();
    return () => {
      active = false;
    };
  }, [renewOpen, memberId, selectedPlanId]);

  const handleRecordPayment = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!memberId || !profile) return;
    setPayError(null);
    const target = profile.memberships.find((m) => m.id === payMembershipId);
    const num = Number(payAmount);
    if (!target) {
      setPayError('Select a membership with an outstanding balance.');
      return;
    }
    if (!Number.isFinite(num) || num <= 0) {
      setPayError('Enter a valid amount greater than ₹0.');
      return;
    }
    if (num > target.outstandingBalance) {
      setPayError(`Amount cannot exceed remaining balance (${formatInr(target.outstandingBalance)}).`);
      return;
    }

    setPaySaving(true);
    try {
      await paymentsApi.record(memberId, {
        membershipId: payMembershipId,
        amount: num,
        method: payMethod,
        reference: payReference.trim() || undefined,
      });
      setPayOpen(false);
      setPayReference('');
      await loadProfile();
    } catch (err) {
      setPayError(err instanceof ApiError ? err.message : 'Failed to record payment.');
    } finally {
      setPaySaving(false);
    }
  };

  const handleRenewOrAssign = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!memberId || !profile || !selectedPlanId) return;
    setRenewError(null);
    setRenewSaving(true);
    const feeValue = customFee ? Number(customFee) : undefined;
    try {
      if (profile.memberships.length === 0) {
        await membershipsApi.assign(memberId, {
          planId: selectedPlanId,
          totalFee: feeValue,
          notes: renewNotes.trim() || undefined,
        });
      } else {
        await membershipsApi.renew(memberId, {
          planId: selectedPlanId,
          totalFee: feeValue,
          notes: renewNotes.trim() || undefined,
        });
      }
      setRenewOpen(false);
      setRenewNotes('');
      await loadProfile();
    } catch (err) {
      setRenewError(err instanceof ApiError ? err.message : 'Could not update membership.');
    } finally {
      setRenewSaving(false);
    }
  };

  const handleArchiveToggle = async () => {
    if (!memberId || !profile) return;
    try {
      if (profile.member.archived) {
        await membersApi.restore(memberId);
      } else {
        await membersApi.archive(memberId);
      }
      await Promise.all([loadProfile(), refreshUsage()]);
    } catch (err) {
      if (err instanceof ApiError && err.code === 'MEMBER_LIMIT_REACHED') {
        setLimitMsg(err.message);
        setLimitOpen(true);
      } else {
        setError(err instanceof ApiError ? err.message : 'Action failed.');
      }
    }
  };

  const handleEditSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!memberId) return;
    setEditError(null);
    setEditSaving(true);
    try {
      await membersApi.update(memberId, {
        name: editForm.name.trim(),
        phone: editForm.phone.trim(),
        email: editForm.email?.trim() || undefined,
        notes: editForm.notes?.trim() || undefined,
      });
      setEditOpen(false);
      await loadProfile();
    } catch (err) {
      setEditError(err instanceof ApiError ? err.message : 'Failed to update member.');
    } finally {
      setEditSaving(false);
    }
  };

  const handleCancelMembership = async (membershipId: string) => {
    const reason = window.prompt('Reason for cancelling this membership?');
    if (!reason || !reason.trim()) return;
    try {
      await membershipsApi.cancel(membershipId, { reason: reason.trim() });
      await loadProfile();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Cannot cancel membership.');
    }
  };

  const unpaidMemberships = profile?.memberships.filter((m) => !m.cancelled && m.outstandingBalance > 0) ?? [];
  const selectedPayTarget = unpaidMemberships.find((m) => m.id === payMembershipId) ?? unpaidMemberships[0];

  return (
    <>
      <header className="page-header" style={{ padding: '8px 16px' }}>
        <div className="page-header-row">
          <div style={{ display: 'flex', alignItems: 'center', gap: 8, minWidth: 0 }}>
            <Link
              to="/members"
              aria-label="Back to Members"
              className="btn-icon"
              style={{ background: 'var(--color-surface-low)', color: 'var(--color-on-surface)' }}
            >
              <ArrowLeft size={20} />
            </Link>
            <h1 className="t-title-lg" style={{ margin: 0 }}>
              Member Profile
            </h1>
          </div>

          {profile && (
            <button
              type="button"
              aria-label="Edit member"
              className="btn-icon"
              disabled={!writesAllowed}
              style={{ background: 'var(--color-surface-low)', color: 'var(--color-on-surface-variant)' }}
              onClick={() => {
                setEditForm({
                  name: profile.member.name,
                  phone: profile.member.phone,
                  email: profile.member.email || '',
                  notes: profile.member.notes || '',
                });
                setEditError(null);
                setEditOpen(true);
              }}
            >
              <Edit3 size={16} />
            </button>
          )}
        </div>
      </header>

      <main className="page-main">
        {error && (
          <div className="banner-error" role="alert">
            <span className="t-body-sm">{error}</span>
          </div>
        )}

        {loading && !profile ? (
          <div className="card">
            <p className="t-body-md" style={{ margin: 0, color: 'var(--color-on-surface-variant)' }}>
              Loading member profile...
            </p>
          </div>
        ) : profile ? (
          <>
            {/* Profile Header Card */}
            <section className="card" style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
              <div style={{ display: 'flex', alignItems: 'flex-start', justifyContent: 'space-between', gap: 12 }}>
                <div style={{ display: 'flex', alignItems: 'center', gap: 12, minWidth: 0 }}>
                  <div
                    className={getMemberStatusBadge(profile.member.status).tone}
                    style={{
                      width: 48,
                      height: 48,
                      borderRadius: '9999px',
                      display: 'flex',
                      alignItems: 'center',
                      justifyContent: 'center',
                      flexShrink: 0,
                    }}
                  >
                    <span className="t-title-lg">{getInitials(profile.member.name)}</span>
                  </div>
                  <div style={{ minWidth: 0 }}>
                    <h2 className="t-headline-md" style={{ margin: 0 }}>
                      {profile.member.name}
                    </h2>
                    <p
                      className="t-body-sm tabular-nums"
                      style={{ margin: '2px 0 0', color: 'var(--color-on-surface-variant)' }}
                    >
                      {formatPhone(profile.member.phone)}
                    </p>
                    <p
                      className="t-body-sm tabular-nums"
                      style={{ margin: '2px 0 0', color: 'var(--color-on-surface-variant)' }}
                    >
                      Joined {formatDate(profile.member.joinDate)}
                    </p>
                  </div>
                </div>
                <span className={`badge ${getMemberStatusBadge(profile.member.status).tone}`}>
                  {getMemberStatusBadge(profile.member.status).label}
                </span>
              </div>

              <div style={{ display: 'grid', gridTemplateColumns: 'repeat(3, 1fr)', gap: 8 }}>
                <button
                  type="button"
                  className="btn btn-primary"
                  disabled={!writesAllowed || unpaidMemberships.length === 0}
                  onClick={() => {
                    if (unpaidMemberships.length > 0) {
                      setPayMembershipId(unpaidMemberships[0].id);
                      setPayAmount(String(unpaidMemberships[0].outstandingBalance));
                    }
                    setPayError(null);
                    setPayOpen(true);
                  }}
                >
                  <CreditCard size={16} />
                  <span>Record</span>
                </button>

                <button
                  type="button"
                  className="btn btn-subtle"
                  disabled={!writesAllowed || profile.member.archived || plans.length === 0}
                  onClick={() => {
                    setRenewError(null);
                    setRenewOpen(true);
                  }}
                >
                  <RefreshCw size={16} />
                  <span>{profile.memberships.length === 0 ? 'Assign' : 'Renew'}</span>
                </button>

                <button
                  type="button"
                  className="btn btn-outline"
                  disabled={!writesAllowed}
                  onClick={handleArchiveToggle}
                >
                  {profile.member.archived ? <RotateCcw size={16} /> : <Archive size={16} />}
                  <span>{profile.member.archived ? 'Restore' : 'Archive'}</span>
                </button>
              </div>
            </section>

            {/* Financial Summary Strip */}
            <section aria-label="Financial summary" style={{ display: 'grid', gridTemplateColumns: 'repeat(3, 1fr)', gap: 8 }}>
              <article className="card" style={{ padding: 12 }}>
                <span className="t-label-sm" style={{ color: 'var(--color-on-surface-variant)' }}>
                  Agreed Fee
                </span>
                <div className="t-title-lg tabular-nums" style={{ marginTop: 4 }}>
                  {formatInr(profile.balance.totalBilled)}
                </div>
              </article>
              <article className="card" style={{ padding: 12 }}>
                <span className="t-label-sm" style={{ color: 'var(--color-on-surface-variant)' }}>
                  Paid
                </span>
                <div
                  className="t-title-lg tabular-nums"
                  style={{ marginTop: 4, color: 'var(--color-emerald-ink)' }}
                >
                  {formatInr(profile.balance.totalPaid)}
                </div>
              </article>
              <article
                className="card"
                style={{
                  padding: 12,
                  background: profile.balance.outstandingBalance > 0 ? 'var(--color-amber-tint)' : 'var(--color-surface-lowest)',
                  borderColor:
                    profile.balance.outstandingBalance > 0 ? 'rgba(217, 119, 6, 0.25)' : 'var(--color-hairline)',
                }}
              >
                <span
                  className="t-label-sm"
                  style={{
                    color:
                      profile.balance.outstandingBalance > 0
                        ? 'var(--color-amber-ink)'
                        : 'var(--color-on-surface-variant)',
                  }}
                >
                  Balance Due
                </span>
                <div
                  className="t-title-lg tabular-nums"
                  style={{
                    marginTop: 4,
                    color:
                      profile.balance.outstandingBalance > 0
                        ? 'var(--color-amber-ink)'
                        : 'var(--color-on-surface)',
                  }}
                >
                  {formatInr(profile.balance.outstandingBalance)}
                </div>
              </article>
            </section>

            {/* Membership History */}
            <section aria-label="Membership history" style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
              <h2 className="t-title-md" style={{ margin: 0 }}>
                Membership History
              </h2>
              {profile.memberships.length === 0 ? (
                <div className="card">
                  <p className="t-body-sm" style={{ margin: 0, color: 'var(--color-on-surface-variant)' }}>
                    No memberships assigned yet.
                  </p>
                </div>
              ) : (
                <div style={{ display: 'flex', flexDirection: 'column', gap: 8 }}>
                  {profile.memberships.map((m) => {
                    const badge = getPeriodStatusBadge(m.status);
                    return (
                      <article
                        key={m.id}
                        className="card"
                        style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: 12 }}
                      >
                        <div>
                          <h3 className="t-title-md tabular-nums" style={{ margin: 0 }}>
                            {m.planName} ({m.durationMonths}m) • {formatInr(m.totalFee)}
                          </h3>
                          <p
                            className="t-body-sm tabular-nums"
                            style={{ margin: '2px 0 0', color: 'var(--color-on-surface-variant)' }}
                          >
                            {formatDate(m.startDate)} – {formatDate(m.endDate)}
                          </p>
                        </div>
                        <div style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
                          {!m.cancelled && m.paidAmount === 0 && writesAllowed && (
                            <button
                              type="button"
                              className="btn btn-outline"
                              style={{ minHeight: 32, padding: '4px 10px', fontSize: 12 }}
                              onClick={() => handleCancelMembership(m.id)}
                            >
                              Cancel
                            </button>
                          )}
                          <span className={`badge ${badge.tone}`}>{badge.label}</span>
                        </div>
                      </article>
                    );
                  })}
                </div>
              )}
            </section>

            {/* Immutable Payment Ledger (Strictly no edit/delete buttons) */}
            <section aria-label="Payment ledger" style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
              <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between' }}>
                <h2 className="t-title-md" style={{ margin: 0 }}>
                  Payment Ledger
                </h2>
                <span className="t-label-sm" style={{ color: 'var(--color-on-surface-variant)' }}>
                  Append-only
                </span>
              </div>

              {profile.payments.length === 0 ? (
                <div className="card">
                  <p className="t-body-sm" style={{ margin: 0, color: 'var(--color-on-surface-variant)' }}>
                    No payments recorded yet.
                  </p>
                </div>
              ) : (
                <div style={{ display: 'flex', flexDirection: 'column', gap: 8 }}>
                  {profile.payments.map((p) => (
                    <article key={p.id} className="card">
                      <div style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
                        <span className="t-title-lg tabular-nums" style={{ color: 'var(--color-emerald-ink)' }}>
                          {formatInr(p.amount)}
                        </span>
                        <span className={`badge ${p.method === 'UPI' ? 'badge-success' : 'badge-neutral'}`}>
                          {p.method}
                        </span>
                      </div>
                      <p
                        className="t-body-sm tabular-nums"
                        style={{ margin: '4px 0 0', color: 'var(--color-on-surface-variant)' }}
                      >
                        {p.reference ? `Ref: ${p.reference} • ` : ''}
                        {formatDateTime(p.paidAt)}
                      </p>
                    </article>
                  ))}
                </div>
              )}
            </section>
          </>
        ) : null}
      </main>

      {/* Record Payment Bottom Sheet */}
      <BottomSheet
        open={payOpen}
        title="Record Payment"
        subtitle={
          profile && selectedPayTarget
            ? `${profile.member.name} • Remaining due ${formatInr(selectedPayTarget.outstandingBalance)}`
            : undefined
        }
        onClose={() => setPayOpen(false)}
      >
        <form onSubmit={handleRecordPayment} style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
          {payError && (
            <div className="banner-error" role="alert">
              <span className="t-body-sm">{payError}</span>
            </div>
          )}

          {unpaidMemberships.length > 1 && (
            <label className="field">
              <span className="t-label-md">Membership</span>
              <select
                value={payMembershipId}
                onChange={(e) => {
                  const nextId = e.target.value;
                  setPayMembershipId(nextId);
                  const found = unpaidMemberships.find((m) => m.id === nextId);
                  if (found) setPayAmount(String(found.outstandingBalance));
                }}
                className="input"
              >
                {unpaidMemberships.map((m) => (
                  <option key={m.id} value={m.id}>
                    {m.planName} (Due {formatInr(m.outstandingBalance)})
                  </option>
                ))}
              </select>
            </label>
          )}

          <label className="field">
            <span className="t-label-md">Amount Received (₹)</span>
            <div style={{ position: 'relative', display: 'flex', alignItems: 'center' }}>
              <span
                className="t-headline-lg"
                style={{
                  position: 'absolute',
                  left: 16,
                  color: 'var(--color-on-surface-variant)',
                  pointerEvents: 'none',
                }}
              >
                ₹
              </span>
              <input
                type="number"
                inputMode="decimal"
                step="0.01"
                min="0.01"
                max={selectedPayTarget?.outstandingBalance}
                required
                value={payAmount}
                onChange={(e) => setPayAmount(e.target.value)}
                className="input t-headline-lg tabular-nums"
                style={{ paddingLeft: 40 }}
              />
            </div>
          </label>

          <div className="field">
            <span className="t-label-md">Payment Mode</span>
            <div className="segmented" style={{ gridTemplateColumns: 'repeat(3, 1fr)' }}>
              {PAYMENT_MODES.map((m) => (
                <button
                  key={m.value}
                  type="button"
                  className={`segmented-btn${payMethod === m.value ? ' is-active' : ''}`}
                  onClick={() => setPayMethod(m.value)}
                >
                  {m.label}
                </button>
              ))}
            </div>
          </div>

          <label className="field">
            <span className="t-label-md">Reference ID (Optional)</span>
            <input
              type="text"
              maxLength={120}
              placeholder="e.g. UPI-6332901844"
              value={payReference}
              onChange={(e) => setPayReference(e.target.value)}
              className="input tabular-nums"
            />
          </label>

          <button type="submit" className="btn btn-primary" disabled={paySaving}>
            <CheckCircle2 size={16} />
            <span>{paySaving ? 'Recording...' : 'Confirm Payment'}</span>
          </button>
        </form>
      </BottomSheet>

      {/* Renew / Assign Membership Sheet */}
      <BottomSheet
        open={renewOpen}
        title={profile?.memberships.length === 0 ? 'Assign Plan' : 'Renew Plan'}
        subtitle={profile?.member.name}
        onClose={() => setRenewOpen(false)}
      >
        <form onSubmit={handleRenewOrAssign} style={{ display: 'flex', flexDirection: 'column', gap: 14 }}>
          {renewError && (
            <div className="banner-error" role="alert">
              <span className="t-body-sm">{renewError}</span>
            </div>
          )}

          <label className="field">
            <span className="t-label-md">Plan</span>
            <select
              value={selectedPlanId}
              onChange={(e) => setSelectedPlanId(e.target.value)}
              className="input"
            >
              {plans.map((p) => (
                <option key={p.id} value={p.id}>
                  {p.name} ({p.durationMonths}m • {formatInr(p.price)})
                </option>
              ))}
            </select>
          </label>

          {quote && (
            <div className="banner-warning" style={{ flexDirection: 'column', alignItems: 'flex-start', gap: 4 }}>
              <div className="t-label-md tabular-nums">
                Period: {formatDate(quote.startDate)} – {formatDate(quote.endDate)}
              </div>
              <div className="t-body-sm tabular-nums">
                Total payable after renewal: {formatInr(quote.totalPayableAfterRenewal)}
              </div>
            </div>
          )}

          <label className="field">
            <span className="t-label-md">Agreed Fee (₹)</span>
            <input
              type="number"
              min="0"
              step="0.01"
              value={customFee}
              onChange={(e) => setCustomFee(e.target.value)}
              className="input tabular-nums"
            />
          </label>

          <label className="field">
            <span className="t-label-md">Notes (Optional)</span>
            <input
              type="text"
              maxLength={1000}
              placeholder="e.g. Renewed early"
              value={renewNotes}
              onChange={(e) => setRenewNotes(e.target.value)}
              className="input"
            />
          </label>

          <button type="submit" className="btn btn-primary" disabled={renewSaving}>
            {renewSaving ? 'Saving...' : 'Confirm Renewal'}
          </button>
        </form>
      </BottomSheet>

      {/* Edit Member Sheet */}
      <BottomSheet open={editOpen} title="Edit Member" onClose={() => setEditOpen(false)}>
        <form onSubmit={handleEditSubmit} style={{ display: 'flex', flexDirection: 'column', gap: 14 }}>
          {editError && (
            <div className="banner-error" role="alert">
              <span className="t-body-sm">{editError}</span>
            </div>
          )}

          <label className="field">
            <span className="t-label-md">Full Name *</span>
            <input
              type="text"
              required
              value={editForm.name}
              onChange={(e) => setEditForm((f) => ({ ...f, name: e.target.value }))}
              className="input"
            />
          </label>

          <label className="field">
            <span className="t-label-md">Phone *</span>
            <input
              type="tel"
              required
              value={editForm.phone}
              onChange={(e) => setEditForm((f) => ({ ...f, phone: e.target.value }))}
              className="input tabular-nums"
            />
          </label>

          <label className="field">
            <span className="t-label-md">Email</span>
            <input
              type="email"
              value={editForm.email || ''}
              onChange={(e) => setEditForm((f) => ({ ...f, email: e.target.value }))}
              className="input"
            />
          </label>

          <label className="field">
            <span className="t-label-md">Notes</span>
            <input
              type="text"
              value={editForm.notes || ''}
              onChange={(e) => setEditForm((f) => ({ ...f, notes: e.target.value }))}
              className="input"
            />
          </label>

          <button type="submit" className="btn btn-primary" disabled={editSaving}>
            {editSaving ? 'Saving...' : 'Save Changes'}
          </button>
        </form>
      </BottomSheet>

      <UpgradeLimitModal
        open={limitOpen}
        message={limitMsg}
        onClose={() => setLimitOpen(false)}
      />
    </>
  );
}
