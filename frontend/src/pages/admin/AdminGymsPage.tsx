import { useCallback, useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { AlertCircle, Building2, Search, X } from 'lucide-react';
import { adminApi } from '../../api/adminEndpoints';
import { mapAdminError } from '../../api/adminErrors';
import { AdminPagination } from '../../components/admin/AdminPagination';
import { SubscriptionStatusBadge, TierBadge } from '../../components/admin/AdminStatusBadge';
import type { AdminGymSummary } from '../../types/admin';
import type { GymTier, PageResponse, SubscriptionStatus } from '../../types/api';
import { formatDate } from '../../utils/format';

const STATUS_OPTIONS: SubscriptionStatus[] = ['TRIAL', 'ACTIVE', 'PAST_DUE', 'SUSPENDED', 'CANCELLED'];
const TIER_OPTIONS: GymTier[] = ['STARTER', 'PRO'];

export function AdminGymsPage() {
  const [searchInput, setSearchInput] = useState('');
  const [debouncedQ, setDebouncedQ] = useState('');
  const [status, setStatus] = useState<SubscriptionStatus | ''>('');
  const [tier, setTier] = useState<GymTier | ''>('');
  const [page, setPage] = useState(0);
  const [size, setSize] = useState(20);

  const [data, setData] = useState<PageResponse<AdminGymSummary> | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    const timer = window.setTimeout(() => {
      setDebouncedQ(searchInput);
      setPage(0);
    }, 300);
    return () => window.clearTimeout(timer);
  }, [searchInput]);

  const load = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const res = await adminApi.listGyms({ page, size, q: debouncedQ, status, tier });
      setData(res);
    } catch (err) {
      const mapped = mapAdminError(err, 'Failed to load gyms.');
      if (mapped.action === 'clamp_page') {
        setPage(0);
        setSize((prev) => Math.min(100, Math.max(10, prev)));
      } else if (mapped.action === 'reset_filter') {
        setStatus('');
        setTier('');
        setPage(0);
      }
      setError(mapped.message);
    } finally {
      setLoading(false);
    }
  }, [page, size, debouncedQ, status, tier]);

  useEffect(() => {
    void load();
  }, [load]);

  const hasFilters = Boolean(searchInput || status || tier);

  const clearFilters = () => {
    setSearchInput('');
    setDebouncedQ('');
    setStatus('');
    setTier('');
    setPage(0);
  };

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: 20 }}>
      <div>
        <h1 className="adm-page-title">Gyms</h1>
        <p className="adm-muted" style={{ margin: '4px 0 0', fontSize: 13.5 }}>
          Search and filter tenant gyms, inspect capacity, and manage subscriptions.
        </p>
      </div>

      <div className="adm-filter-bar" role="search" aria-label="Filter gyms">
        <label className="adm-field" style={{ flex: '1 1 240px' }}>
          <span className="adm-field-label">Search</span>
          <div style={{ position: 'relative', display: 'flex', alignItems: 'center' }}>
            <Search
              size={15}
              style={{ position: 'absolute', left: 12, color: 'var(--adm-text-muted)', pointerEvents: 'none' }}
              aria-hidden="true"
            />
            <input
              type="search"
              className="adm-input"
              style={{ paddingLeft: 36 }}
              placeholder="Name, owner, city, or email..."
              value={searchInput}
              onChange={(e) => setSearchInput(e.target.value)}
            />
          </div>
        </label>

        <label className="adm-field" style={{ minWidth: 160 }}>
          <span className="adm-field-label">Status</span>
          <select
            className="adm-select"
            value={status}
            onChange={(e) => {
              setStatus(e.target.value as SubscriptionStatus | '');
              setPage(0);
            }}
          >
            <option value="">All statuses</option>
            {STATUS_OPTIONS.map((opt) => (
              <option key={opt} value={opt}>
                {opt}
              </option>
            ))}
          </select>
        </label>

        <label className="adm-field" style={{ minWidth: 140 }}>
          <span className="adm-field-label">Tier</span>
          <select
            className="adm-select"
            value={tier}
            onChange={(e) => {
              setTier(e.target.value as GymTier | '');
              setPage(0);
            }}
          >
            <option value="">All tiers</option>
            {TIER_OPTIONS.map((opt) => (
              <option key={opt} value={opt}>
                {opt}
              </option>
            ))}
          </select>
        </label>

        {hasFilters && (
          <button type="button" className="adm-btn adm-btn-ghost adm-btn-md" onClick={clearFilters}>
            <X size={15} aria-hidden="true" />
            <span>Clear filters</span>
          </button>
        )}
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
        <div className="adm-table-wrap" aria-busy="true" aria-label="Loading gyms">
          <table className="adm-table">
            <thead>
              <tr>
                <th>Gym</th>
                <th>Owner</th>
                <th>City</th>
                <th>Tier</th>
                <th>Status</th>
                <th style={{ textAlign: 'right' }}>Member Limit</th>
                <th>Created</th>
                <th />
              </tr>
            </thead>
            <tbody>
              {Array.from({ length: 5 }).map((_, i) => (
                <tr key={i}>
                  {Array.from({ length: 8 }).map((__, j) => (
                    <td key={j}>
                      <div className="adm-skeleton" style={{ height: 14, width: j === 0 ? 140 : 80 }} />
                    </td>
                  ))}
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      ) : data && data.content.length === 0 ? (
        <div className="adm-empty">
          <Building2 size={28} className="adm-muted" aria-hidden="true" />
          <div style={{ fontWeight: 600, fontSize: 15 }}>No gyms match your filters</div>
          <p className="adm-muted" style={{ margin: 0, fontSize: 13 }}>
            Try adjusting your search query, status, or tier filter.
          </p>
          {hasFilters && (
            <button type="button" className="adm-btn adm-btn-secondary adm-btn-md" onClick={clearFilters}>
              Clear filters
            </button>
          )}
        </div>
      ) : data ? (
        <>
          <div className="adm-table-wrap adm-responsive-table">
            <table className="adm-table">
              <thead>
                <tr>
                  <th scope="col">Gym</th>
                  <th scope="col">Owner</th>
                  <th scope="col">City</th>
                  <th scope="col">Tier</th>
                  <th scope="col">Status</th>
                  <th scope="col" style={{ textAlign: 'right' }}>
                    Limit
                  </th>
                  <th scope="col">Created</th>
                  <th scope="col" style={{ textAlign: 'right' }}>
                    Action
                  </th>
                </tr>
              </thead>
              <tbody>
                {data.content.map((gym) => (
                  <tr key={gym.id}>
                    <td>
                      <div style={{ fontWeight: 600 }}>{gym.name}</div>
                    </td>
                    <td>{gym.ownerName}</td>
                    <td className="adm-muted">{gym.city || '—'}</td>
                    <td>
                      <TierBadge tier={gym.tier} />
                    </td>
                    <td>
                      <SubscriptionStatusBadge status={gym.subscriptionStatus} />
                    </td>
                    <td className="tabular-nums" style={{ textAlign: 'right' }}>
                      {gym.activeMemberLimit}
                    </td>
                    <td className="adm-muted tabular-nums">{formatDate(gym.createdAt)}</td>
                    <td style={{ textAlign: 'right' }}>
                      <Link to={`/admin/gyms/${gym.id}`} className="adm-btn adm-btn-secondary adm-btn-sm">
                        Open
                      </Link>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>

          <div className="adm-mobile-cards">
            {data.content.map((gym) => (
              <div key={gym.id} className="adm-card" style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
                <div style={{ display: 'flex', alignItems: 'flex-start', justifyContent: 'space-between', gap: 8 }}>
                  <div>
                    <div style={{ fontWeight: 600, fontSize: 15 }}>{gym.name}</div>
                    <div className="adm-muted" style={{ fontSize: 13 }}>
                      {gym.ownerName} {gym.city ? `· ${gym.city}` : ''}
                    </div>
                  </div>
                  <SubscriptionStatusBadge status={gym.subscriptionStatus} />
                </div>

                <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', fontSize: 13 }}>
                  <div style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
                    <TierBadge tier={gym.tier} />
                    <span className="adm-muted tabular-nums">Limit: {gym.activeMemberLimit}</span>
                  </div>
                  <span className="adm-muted tabular-nums">{formatDate(gym.createdAt)}</span>
                </div>

                <Link
                  to={`/admin/gyms/${gym.id}`}
                  className="adm-btn adm-btn-secondary adm-btn-md"
                  style={{ width: '100%' }}
                >
                  Open Gym Details
                </Link>
              </div>
            ))}
          </div>

          <AdminPagination
            page={data.page}
            size={data.size}
            totalElements={data.totalElements}
            totalPages={data.totalPages}
            first={data.first}
            last={data.last}
            onPageChange={setPage}
            onSizeChange={(nextSize) => {
              setSize(nextSize);
              setPage(0);
            }}
          />
        </>
      ) : null}
    </div>
  );
}
