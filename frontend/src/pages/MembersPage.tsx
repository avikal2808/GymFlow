import React, { useCallback, useEffect, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { MessageCircle, Phone, Search, UserPlus } from 'lucide-react';
import { ApiError } from '../api/client';
import { membersApi } from '../api/endpoints';
import { BottomSheet } from '../components/BottomSheet';
import { UpgradeLimitModal } from '../components/UpgradeLimitModal';
import { useAuth } from '../context/AuthContext';
import type { CreateMemberRequest, Gender, MemberResponse, MemberStatus } from '../types/api';
import { formatDate, formatInr, formatPhone, getInitials, getMemberStatusBadge } from '../utils/format';

type FilterChip = 'ALL' | 'ACTIVE' | 'EXPIRING_SOON' | 'EXPIRED' | 'NO_PLAN' | 'ARCHIVED';

const FILTER_CHIPS: Array<{ key: FilterChip; label: string }> = [
  { key: 'ALL', label: 'All' },
  { key: 'ACTIVE', label: 'Active' },
  { key: 'EXPIRING_SOON', label: 'Expiring Soon' },
  { key: 'EXPIRED', label: 'Expired' },
  { key: 'NO_PLAN', label: 'No Plan' },
  { key: 'ARCHIVED', label: 'Archived' },
];

export function MembersPage() {
  const { gym, usage, refreshUsage } = useAuth();
  const [searchParams, setSearchParams] = useSearchParams();
  const initialFilter = (searchParams.get('status') as FilterChip) || 'ALL';

  const [filter, setFilter] = useState<FilterChip>(
    FILTER_CHIPS.some((c) => c.key === initialFilter) ? initialFilter : 'ALL',
  );
  const [searchInput, setSearchInput] = useState('');
  const [debouncedQuery, setDebouncedQuery] = useState('');
  const [page, setPage] = useState(0);

  const [members, setMembers] = useState<MemberResponse[]>([]);
  const [totalElements, setTotalElements] = useState(0);
  const [totalPages, setTotalPages] = useState(0);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const [addOpen, setAddOpen] = useState(false);
  const [limitModalOpen, setLimitModalOpen] = useState(false);
  const [limitMessage, setLimitMessage] = useState<string | undefined>();

  const [form, setForm] = useState<CreateMemberRequest>({
    name: '',
    phone: '',
    email: '',
    gender: undefined,
    notes: '',
    whatsappOptIn: true,
  });
  const [formError, setFormError] = useState<string | null>(null);
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});
  const [saving, setSaving] = useState(false);

  const writesAllowed = usage ? usage.writesAllowed : true;

  useEffect(() => {
    const timer = window.setTimeout(() => {
      setDebouncedQuery(searchInput.trim());
      setPage(0);
    }, 300);
    return () => window.clearTimeout(timer);
  }, [searchInput]);

  const fetchMembers = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const archived = filter === 'ARCHIVED';
      const status: MemberStatus | undefined =
        filter === 'ALL' || filter === 'ARCHIVED' ? undefined : filter;

      const res = await membersApi.list({
        q: debouncedQuery || undefined,
        status,
        archived,
        page,
        size: 20,
        sort: 'name',
        direction: 'asc',
      });
      setMembers(res.content);
      setTotalElements(res.totalElements);
      setTotalPages(res.totalPages);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Failed to load members.');
    } finally {
      setLoading(false);
    }
  }, [debouncedQuery, filter, page]);

  useEffect(() => {
    void fetchMembers();
  }, [fetchMembers]);

  const handleSelectFilter = (next: FilterChip) => {
    setFilter(next);
    setPage(0);
    if (next === 'ALL') {
      searchParams.delete('status');
    } else {
      searchParams.set('status', next);
    }
    setSearchParams(searchParams, { replace: true });
  };

  const handleCreateMember = async (e: React.FormEvent) => {
    e.preventDefault();
    setFormError(null);
    setFieldErrors({});
    setSaving(true);
    try {
      await membersApi.create({
        name: form.name.trim(),
        phone: form.phone.trim(),
        email: form.email?.trim() || undefined,
        gender: form.gender,
        notes: form.notes?.trim() || undefined,
        whatsappOptIn: form.whatsappOptIn,
      });
      setAddOpen(false);
      setForm({ name: '', phone: '', email: '', gender: undefined, notes: '', whatsappOptIn: true });
      await Promise.all([fetchMembers(), refreshUsage()]);
    } catch (err) {
      if (err instanceof ApiError) {
        if (err.code === 'MEMBER_LIMIT_REACHED') {
          setAddOpen(false);
          setLimitMessage(err.message);
          setLimitModalOpen(true);
        } else {
          setFormError(err.message);
          if (err.details) {
            const nextFields: Record<string, string> = {};
            err.details.forEach((d) => {
              nextFields[d.field] = d.message;
            });
            setFieldErrors(nextFields);
          }
        }
      } else {
        setFormError('Could not add member.');
      }
    } finally {
      setSaving(false);
    }
  };

  return (
    <>
      <header className="page-header" style={{ gap: 12, paddingTop: 16 }}>
        <div className="page-header-row">
          <div>
            <h1 className="t-headline-md" style={{ margin: 0 }}>
              Members
            </h1>
            <p
              className="t-body-sm tabular-nums"
              style={{ margin: 0, color: 'var(--color-on-surface-variant)' }}
            >
              {gym?.name || 'Gym'} • {totalElements} matching
            </p>
          </div>
          <button
            type="button"
            className="btn btn-primary btn-pill"
            disabled={!writesAllowed}
            onClick={() => {
              setFormError(null);
              setFieldErrors({});
              setAddOpen(true);
            }}
          >
            <UserPlus size={16} aria-hidden="true" />
            <span className="t-label-md">Add Member</span>
          </button>
        </div>

        <label style={{ position: 'relative', display: 'flex', alignItems: 'center', width: '100%' }}>
          <span style={{ position: 'absolute', left: 14, color: 'var(--color-on-surface-variant)', pointerEvents: 'none' }}>
            <Search size={16} aria-hidden="true" />
          </span>
          <input
            type="search"
            aria-label="Search members"
            placeholder="Search by name or 10-digit phone..."
            value={searchInput}
            onChange={(e) => setSearchInput(e.target.value)}
            className="input input-pill tabular-nums"
          />
        </label>

        <div
          role="tablist"
          aria-label="Member status filters"
          style={{ display: 'flex', alignItems: 'center', gap: 8, overflowX: 'auto', paddingBottom: 4 }}
        >
          {FILTER_CHIPS.map((chip) => {
            const active = filter === chip.key;
            return (
              <button
                key={chip.key}
                type="button"
                role="tab"
                aria-selected={active}
                className={active ? 'btn btn-secondary btn-pill' : 'btn btn-outline btn-pill'}
                style={{ padding: '0 16px', flexShrink: 0 }}
                onClick={() => handleSelectFilter(chip.key)}
              >
                <span className="t-label-md">{chip.label}</span>
              </button>
            );
          })}
        </div>
      </header>

      <main className="page-main" style={{ gap: 12 }}>
        {error && (
          <div className="banner-error" role="alert">
            <span className="t-body-sm">{error}</span>
          </div>
        )}

        {loading ? (
          <div className="card">
            <p className="t-body-md" style={{ margin: 0, color: 'var(--color-on-surface-variant)' }}>
              Loading members...
            </p>
          </div>
        ) : members.length === 0 ? (
          <div className="card">
            <p className="t-body-md" style={{ margin: 0, color: 'var(--color-on-surface-variant)' }}>
              No members match the current filter.
            </p>
          </div>
        ) : (
          members.map((member) => {
            const statusBadge = getMemberStatusBadge(member.status);
            const avatarTone =
              member.status === 'ACTIVE'
                ? 'badge-success'
                : member.status === 'EXPIRING_SOON'
                  ? 'badge-warning'
                  : member.status === 'EXPIRED'
                    ? 'badge-error'
                    : 'badge-neutral';
            const cleanDigits = member.phone.replace(/\D/g, '').slice(-10);

            return (
              <article key={member.id} className="card" style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
                <div style={{ display: 'flex', alignItems: 'flex-start', justifyContent: 'space-between', gap: 8 }}>
                  <Link
                    to={`/members/${member.id}`}
                    style={{ display: 'flex', alignItems: 'center', gap: 12, minWidth: 0, flex: 1 }}
                  >
                    <div
                      className={avatarTone}
                      style={{
                        width: 44,
                        height: 44,
                        borderRadius: '9999px',
                        display: 'flex',
                        alignItems: 'center',
                        justifyContent: 'center',
                        flexShrink: 0,
                      }}
                    >
                      <span className="t-label-lg">{getInitials(member.name)}</span>
                    </div>
                    <div style={{ minWidth: 0 }}>
                      <h2
                        className="t-title-md"
                        style={{
                          margin: 0,
                          overflow: 'hidden',
                          textOverflow: 'ellipsis',
                          whiteSpace: 'nowrap',
                        }}
                      >
                        {member.name}
                      </h2>
                      <p
                        className="t-body-sm tabular-nums"
                        style={{ margin: 0, color: 'var(--color-on-surface-variant)' }}
                      >
                        {formatPhone(member.phone)}
                      </p>
                    </div>
                  </Link>

                  <div style={{ display: 'flex', alignItems: 'center', gap: 6, flexShrink: 0 }}>
                    <a
                      href={`tel:+91${cleanDigits}`}
                      aria-label={`Call ${member.name}`}
                      className="btn-icon"
                      style={{ background: 'var(--color-surface-low)', color: 'var(--color-on-surface-variant)' }}
                    >
                      <Phone size={16} aria-hidden="true" />
                    </a>
                    <a
                      href={`https://wa.me/91${cleanDigits}`}
                      target="_blank"
                      rel="noreferrer"
                      aria-label={`WhatsApp ${member.name}`}
                      className="btn-icon badge-whatsapp"
                    >
                      <MessageCircle size={16} aria-hidden="true" />
                    </a>
                  </div>
                </div>

                <Link
                  to={`/members/${member.id}`}
                  style={{
                    paddingTop: 8,
                    borderTop: '1px solid var(--color-hairline)',
                    display: 'flex',
                    alignItems: 'center',
                    justifyContent: 'space-between',
                    gap: 8,
                  }}
                >
                  <p
                    className="t-body-sm tabular-nums"
                    style={{ margin: 0, color: 'var(--color-on-surface-variant)' }}
                  >
                    {member.currentPlanName
                      ? `${member.currentPlanName} • Ends ${formatDate(member.membershipEnd)}`
                      : 'No active membership'}
                  </p>
                  <div style={{ display: 'flex', alignItems: 'center', gap: 6, flexShrink: 0 }}>
                    {member.outstandingBalance > 0 ? (
                      <span className="badge badge-warning tabular-nums">
                        {formatInr(member.outstandingBalance)} Due
                      </span>
                    ) : member.currentPlanName ? (
                      <span className="badge badge-success">Paid</span>
                    ) : null}
                    <span className={`badge ${statusBadge.tone}`}>{statusBadge.label}</span>
                  </div>
                </Link>
              </article>
            );
          })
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

      {/* Add Member Bottom Sheet */}
      <BottomSheet
        open={addOpen}
        title="Add Member"
        subtitle={usage ? `${usage.remaining} active slots remaining` : undefined}
        onClose={() => setAddOpen(false)}
      >
        <form onSubmit={handleCreateMember} style={{ display: 'flex', flexDirection: 'column', gap: 14 }}>
          {formError && (
            <div className="banner-error" role="alert">
              <span className="t-body-sm">{formError}</span>
            </div>
          )}

          <label className="field">
            <span className="t-label-md">Full Name *</span>
            <input
              type="text"
              required
              maxLength={120}
              placeholder="Rahul Sharma"
              value={form.name}
              onChange={(e) => setForm((f) => ({ ...f, name: e.target.value }))}
              className={`input${fieldErrors.name ? ' input-error' : ''}`}
            />
            {fieldErrors.name && (
              <span className="t-body-sm" style={{ color: 'var(--color-error-ink)' }}>
                {fieldErrors.name}
              </span>
            )}
          </label>

          <label className="field">
            <span className="t-label-md">10-Digit Mobile Number *</span>
            <input
              type="tel"
              required
              placeholder="9876543210"
              value={form.phone}
              onChange={(e) => setForm((f) => ({ ...f, phone: e.target.value }))}
              className={`input tabular-nums${fieldErrors.phone ? ' input-error' : ''}`}
            />
            {fieldErrors.phone && (
              <span className="t-body-sm" style={{ color: 'var(--color-error-ink)' }}>
                {fieldErrors.phone}
              </span>
            )}
          </label>

          <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: 10 }}>
            <label className="field">
              <span className="t-label-md">Gender</span>
              <select
                value={form.gender || ''}
                onChange={(e) =>
                  setForm((f) => ({
                    ...f,
                    gender: (e.target.value || undefined) as Gender | undefined,
                  }))
                }
                className="input"
              >
                <option value="">Select</option>
                <option value="MALE">Male</option>
                <option value="FEMALE">Female</option>
                <option value="OTHER">Other</option>
              </select>
            </label>

            <label className="field">
              <span className="t-label-md">Email</span>
              <input
                type="email"
                placeholder="optional@email.com"
                value={form.email || ''}
                onChange={(e) => setForm((f) => ({ ...f, email: e.target.value }))}
                className="input"
              />
            </label>
          </div>

          <label className="field">
            <span className="t-label-md">Notes</span>
            <input
              type="text"
              maxLength={1000}
              placeholder="e.g. Morning batch"
              value={form.notes || ''}
              onChange={(e) => setForm((f) => ({ ...f, notes: e.target.value }))}
              className="input"
            />
          </label>

          <button type="submit" className="btn btn-primary" disabled={saving}>
            {saving ? 'Adding Member...' : 'Save Member'}
          </button>
        </form>
      </BottomSheet>

      <UpgradeLimitModal
        open={limitModalOpen}
        message={limitMessage}
        onClose={() => setLimitModalOpen(false)}
      />
    </>
  );
}
