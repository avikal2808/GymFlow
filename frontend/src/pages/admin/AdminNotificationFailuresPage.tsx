import { useCallback, useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { AlertCircle, BellOff, X } from 'lucide-react';
import { adminApi } from '../../api/adminEndpoints';
import { mapAdminError } from '../../api/adminErrors';
import { AdminPagination } from '../../components/admin/AdminPagination';
import { NotificationStatusBadge } from '../../components/admin/AdminStatusBadge';
import type { AdminGymSummary, AdminNotificationEntry } from '../../types/admin';
import type { PageResponse } from '../../types/api';
import { formatDateTime, formatInr } from '../../utils/format';

export function AdminNotificationFailuresPage() {
  const [gymId, setGymId] = useState('');
  const [sinceLocal, setSinceLocal] = useState('');
  const [page, setPage] = useState(0);
  const [size, setSize] = useState(20);

  const [gyms, setGyms] = useState<AdminGymSummary[]>([]);
  const [data, setData] = useState<PageResponse<AdminNotificationEntry> | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    void adminApi
      .listGyms({ page: 0, size: 100 })
      .then((res) => setGyms(res.content))
      .catch(() => {
        // Optional dropdown enrichment
      });
  }, []);

  const load = useCallback(async () => {
    setLoading(true);
    setError(null);

    let sinceIso: string | undefined;
    if (sinceLocal) {
      const parsed = new Date(sinceLocal);
      if (!Number.isNaN(parsed.getTime())) {
        sinceIso = parsed.toISOString();
      }
    }

    try {
      const res = await adminApi.notificationFailures({
        page,
        size,
        gymId: gymId || undefined,
        since: sinceIso,
      });
      setData(res);
    } catch (err) {
      const mapped = mapAdminError(err, 'Failed to load notification failures.');
      if (mapped.action === 'clamp_page') {
        setPage(0);
      } else if (mapped.action === 'reset_filter') {
        setGymId('');
        setSinceLocal('');
        setPage(0);
      }
      setError(mapped.message);
    } finally {
      setLoading(false);
    }
  }, [page, size, gymId, sinceLocal]);

  useEffect(() => {
    void load();
  }, [load]);

  const hasFilters = Boolean(gymId || sinceLocal);

  const clearFilters = () => {
    setGymId('');
    setSinceLocal('');
    setPage(0);
  };

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: 20 }}>
      <div>
        <h1 className="adm-page-title">Failed Notifications</h1>
        <p className="adm-muted" style={{ margin: '4px 0 0', fontSize: 13.5 }}>
          Cross-tenant feed of WhatsApp notification delivery failures.
        </p>
      </div>

      <div className="adm-filter-bar" role="search" aria-label="Filter failed notifications">
        <label className="adm-field" style={{ flex: '1 1 220px' }}>
          <span className="adm-field-label">Gym</span>
          <select
            className="adm-select"
            value={gymId}
            onChange={(e) => {
              setGymId(e.target.value);
              setPage(0);
            }}
          >
            <option value="">All gyms</option>
            {gyms.map((g) => (
              <option key={g.id} value={g.id}>
                {g.name}
              </option>
            ))}
          </select>
        </label>

        <label className="adm-field" style={{ minWidth: 220 }}>
          <span className="adm-field-label">Since</span>
          <input
            type="datetime-local"
            className="adm-input"
            value={sinceLocal}
            onChange={(e) => {
              setSinceLocal(e.target.value);
              setPage(0);
            }}
          />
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
        <div className="adm-table-wrap" aria-busy="true" aria-label="Loading failed notifications">
          <table className="adm-table">
            <thead>
              <tr>
                <th>Gym</th>
                <th>Type</th>
                <th>Status</th>
                <th>Error</th>
                <th style={{ textAlign: 'right' }}>Cost</th>
                <th>Created</th>
              </tr>
            </thead>
            <tbody>
              {Array.from({ length: 5 }).map((_, i) => (
                <tr key={i}>
                  {Array.from({ length: 6 }).map((__, j) => (
                    <td key={j}>
                      <div className="adm-skeleton" style={{ height: 14, width: j === 3 ? 180 : 90 }} />
                    </td>
                  ))}
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      ) : data && data.content.length === 0 ? (
        <div className="adm-empty">
          <BellOff size={28} className="adm-muted" aria-hidden="true" />
          <div style={{ fontWeight: 600, fontSize: 15 }}>No failed notifications</div>
          <p className="adm-muted" style={{ margin: 0, fontSize: 13 }}>
            {hasFilters ? 'No failures match your current filters.' : 'All monitored notifications succeeded.'}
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
                  <th scope="col">Type</th>
                  <th scope="col">Status</th>
                  <th scope="col">Error Message</th>
                  <th scope="col" style={{ textAlign: 'right' }}>
                    Cost
                  </th>
                  <th scope="col">Sent</th>
                  <th scope="col">Created</th>
                </tr>
              </thead>
              <tbody>
                {data.content.map((item) => (
                  <tr key={item.id}>
                    <td>
                      <Link
                        to={`/admin/gyms/${item.gymId}`}
                        style={{ color: 'var(--adm-primary)', fontWeight: 600 }}
                      >
                        {item.gymName || item.gymId}
                      </Link>
                    </td>
                    <td>{item.type}</td>
                    <td>
                      <NotificationStatusBadge status={item.status} />
                    </td>
                    <td style={{ color: 'var(--adm-danger)', maxWidth: 260 }}>
                      {item.errorMessage || '—'}
                    </td>
                    <td className="tabular-nums" style={{ textAlign: 'right' }}>
                      {item.cost !== null ? formatInr(item.cost) : '—'}
                    </td>
                    <td className="adm-muted tabular-nums">{formatDateTime(item.sentAt)}</td>
                    <td className="adm-muted tabular-nums">{formatDateTime(item.createdAt)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>

          <div className="adm-mobile-cards">
            {data.content.map((item) => (
              <div key={item.id} className="adm-card" style={{ display: 'flex', flexDirection: 'column', gap: 8 }}>
                <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 8 }}>
                  <Link
                    to={`/admin/gyms/${item.gymId}`}
                    style={{ color: 'var(--adm-primary)', fontWeight: 600 }}
                  >
                    {item.gymName || item.gymId}
                  </Link>
                  <NotificationStatusBadge status={item.status} />
                </div>
                <div style={{ fontSize: 13 }}>{item.type}</div>
                <div style={{ fontSize: 13, color: 'var(--adm-danger)' }}>
                  {item.errorMessage || 'Unknown failure'}
                </div>
                <div className="adm-muted tabular-nums" style={{ fontSize: 12 }}>
                  {formatDateTime(item.createdAt)}
                </div>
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
