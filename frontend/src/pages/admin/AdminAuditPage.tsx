import { useCallback, useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { AlertCircle, ClipboardList, X } from 'lucide-react';
import { adminApi } from '../../api/adminEndpoints';
import { mapAdminError } from '../../api/adminErrors';
import { AdminPagination } from '../../components/admin/AdminPagination';
import type { AdminAuditEntry, AdminGymSummary } from '../../types/admin';
import type { PageResponse } from '../../types/api';
import { formatDateTime } from '../../utils/format';

function AuditDetailsCell({ details }: { details: string | null }) {
  if (!details) return <span className="adm-muted">—</span>;

  try {
    const parsed = JSON.parse(details) as unknown;
    if (parsed && typeof parsed === 'object' && !Array.isArray(parsed)) {
      const entries = Object.entries(parsed as Record<string, unknown>);
      if (entries.length === 0) return <span className="adm-muted">—</span>;
      return (
        <div style={{ display: 'flex', flexDirection: 'column', gap: 2, fontSize: 12 }}>
          {entries.map(([k, v]) => (
            <div key={k}>
              <span className="adm-muted">{k}: </span>
              <span className="adm-mono">{typeof v === 'string' ? v : JSON.stringify(v)}</span>
            </div>
          ))}
        </div>
      );
    }
  } catch {
    // Fall back to raw string when details is not valid JSON
  }

  return (
    <span className="adm-mono" style={{ wordBreak: 'break-word' }}>
      {details}
    </span>
  );
}

export function AdminAuditPage() {
  const [gymId, setGymId] = useState('');
  const [action, setAction] = useState('');
  const [from, setFrom] = useState('');
  const [to, setTo] = useState('');
  const [dateError, setDateError] = useState<string | null>(null);

  const [page, setPage] = useState(0);
  const [size, setSize] = useState(20);

  const [gyms, setGyms] = useState<AdminGymSummary[]>([]);
  const [data, setData] = useState<PageResponse<AdminAuditEntry> | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    void adminApi
      .listGyms({ page: 0, size: 100 })
      .then((res) => setGyms(res.content))
      .catch(() => {
        // Optional enrichment for gym names
      });
  }, []);

  const gymNameMap = new Map(gyms.map((g) => [g.id, g.name]));

  const load = useCallback(async () => {
    if (from && to && from > to) {
      setDateError('Start date ("From") must be on or before end date ("To").');
      return;
    }
    setDateError(null);
    setLoading(true);
    setError(null);
    try {
      const res = await adminApi.audit({
        page,
        size,
        gymId: gymId || undefined,
        action: action || undefined,
        from: from || undefined,
        to: to || undefined,
      });
      setData(res);
    } catch (err) {
      const mapped = mapAdminError(err, 'Failed to load audit logs.');
      if (mapped.action === 'clamp_page') {
        setPage(0);
      } else if (mapped.action === 'reset_filter') {
        setGymId('');
        setAction('');
        setFrom('');
        setTo('');
        setPage(0);
      }
      setError(mapped.message);
    } finally {
      setLoading(false);
    }
  }, [page, size, gymId, action, from, to]);

  useEffect(() => {
    void load();
  }, [load]);

  const hasFilters = Boolean(gymId || action || from || to);

  const clearFilters = () => {
    setGymId('');
    setAction('');
    setFrom('');
    setTo('');
    setDateError(null);
    setPage(0);
  };

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: 20 }}>
      <div>
        <h1 className="adm-page-title">Audit Logs</h1>
        <p className="adm-muted" style={{ margin: '4px 0 0', fontSize: 13.5 }}>
          Read-only administrative and system audit trail.
        </p>
      </div>

      <div className="adm-filter-bar" role="search" aria-label="Filter audit logs">
        <label className="adm-field" style={{ flex: '1 1 200px' }}>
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

        <label className="adm-field" style={{ flex: '1 1 200px' }}>
          <span className="adm-field-label">Action Code</span>
          <input
            type="text"
            className="adm-input adm-mono"
            placeholder="e.g. SUBSCRIPTION_STATUS_CHANGED"
            value={action}
            onChange={(e) => {
              setAction(e.target.value);
              setPage(0);
            }}
          />
        </label>

        <label className="adm-field" style={{ minWidth: 150 }}>
          <span className="adm-field-label">From</span>
          <input
            type="date"
            className="adm-input"
            value={from}
            onChange={(e) => {
              setFrom(e.target.value);
              setPage(0);
            }}
          />
        </label>

        <label className="adm-field" style={{ minWidth: 150 }}>
          <span className="adm-field-label">To</span>
          <input
            type="date"
            className="adm-input"
            value={to}
            onChange={(e) => {
              setTo(e.target.value);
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

      {dateError && (
        <div className="adm-banner-error" role="alert">
          <AlertCircle size={18} aria-hidden="true" />
          <span>{dateError}</span>
        </div>
      )}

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
        <div className="adm-table-wrap" aria-busy="true" aria-label="Loading audit logs">
          <table className="adm-table">
            <thead>
              <tr>
                <th>Timestamp</th>
                <th>Actor</th>
                <th>Action</th>
                <th>Gym</th>
                <th>Reason</th>
                <th>Details</th>
              </tr>
            </thead>
            <tbody>
              {Array.from({ length: 5 }).map((_, i) => (
                <tr key={i}>
                  {Array.from({ length: 6 }).map((__, j) => (
                    <td key={j}>
                      <div className="adm-skeleton" style={{ height: 14, width: j === 5 ? 160 : 90 }} />
                    </td>
                  ))}
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      ) : data && data.content.length === 0 ? (
        <div className="adm-empty">
          <ClipboardList size={28} className="adm-muted" aria-hidden="true" />
          <div style={{ fontWeight: 600, fontSize: 15 }}>No audit entries for these filters</div>
          <p className="adm-muted" style={{ margin: 0, fontSize: 13 }}>
            Try widening your date range or clearing the action/gym filter.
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
                  <th scope="col">Timestamp</th>
                  <th scope="col">Actor</th>
                  <th scope="col">Action</th>
                  <th scope="col">Gym</th>
                  <th scope="col">Reason</th>
                  <th scope="col">Details</th>
                </tr>
              </thead>
              <tbody>
                {data.content.map((entry) => {
                  const gymLabel = entry.gymId ? gymNameMap.get(entry.gymId) || entry.gymId : null;
                  return (
                    <tr key={entry.id}>
                      <td className="adm-muted tabular-nums" style={{ whiteSpace: 'nowrap' }}>
                        {formatDateTime(entry.createdAt)}
                      </td>
                      <td>
                        <div style={{ display: 'flex', flexDirection: 'column', gap: 2 }}>
                          <span
                            className={`adm-badge ${
                              entry.actorType === 'ADMIN' ? 'adm-badge-info' : 'adm-badge-neutral'
                            }`}
                            style={{ alignSelf: 'flex-start' }}
                          >
                            {entry.actorType}
                          </span>
                          {entry.actorType === 'ADMIN' && entry.actorEmail && (
                            <span className="adm-muted" style={{ fontSize: 12 }}>
                              {entry.actorEmail}
                            </span>
                          )}
                        </div>
                      </td>
                      <td className="adm-mono">{entry.action}</td>
                      <td>
                        {entry.gymId ? (
                          <Link
                            to={`/admin/gyms/${entry.gymId}`}
                            style={{ color: 'var(--adm-primary)', fontWeight: 500 }}
                          >
                            {gymLabel}
                          </Link>
                        ) : (
                          <span className="adm-muted">Platform</span>
                        )}
                      </td>
                      <td style={{ maxWidth: 200 }}>{entry.reason || '—'}</td>
                      <td style={{ maxWidth: 280 }}>
                        <AuditDetailsCell details={entry.details} />
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>

          <div className="adm-mobile-cards">
            {data.content.map((entry) => (
              <div key={entry.id} className="adm-card" style={{ display: 'flex', flexDirection: 'column', gap: 8 }}>
                <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 8 }}>
                  <span className="adm-badge adm-badge-neutral">{entry.actorType}</span>
                  <span className="adm-muted tabular-nums" style={{ fontSize: 12 }}>
                    {formatDateTime(entry.createdAt)}
                  </span>
                </div>
                <div className="adm-mono" style={{ fontWeight: 600 }}>
                  {entry.action}
                </div>
                {entry.actorEmail && (
                  <div className="adm-muted" style={{ fontSize: 12.5 }}>
                    Actor: {entry.actorEmail}
                  </div>
                )}
                {entry.gymId && (
                  <Link
                    to={`/admin/gyms/${entry.gymId}`}
                    style={{ color: 'var(--adm-primary)', fontSize: 13, fontWeight: 500 }}
                  >
                    Gym: {gymNameMap.get(entry.gymId) || entry.gymId}
                  </Link>
                )}
                {entry.reason && <div style={{ fontSize: 13 }}>Reason: {entry.reason}</div>}
                <AuditDetailsCell details={entry.details} />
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
