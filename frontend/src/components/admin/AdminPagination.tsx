import { ChevronLeft, ChevronRight } from 'lucide-react';

interface AdminPaginationProps {
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
  first: boolean;
  last: boolean;
  onPageChange: (nextPage: number) => void;
  onSizeChange?: (nextSize: number) => void;
}

const PAGE_SIZES = [10, 20, 50, 100];

export function AdminPagination({
  page,
  size,
  totalElements,
  totalPages,
  first,
  last,
  onPageChange,
  onSizeChange,
}: AdminPaginationProps) {
  return (
    <div
      style={{
        display: 'flex',
        flexWrap: 'wrap',
        alignItems: 'center',
        justifyContent: 'space-between',
        gap: 12,
        padding: '12px 16px',
        background: 'var(--adm-surface)',
        border: '1px solid var(--adm-border)',
        borderRadius: 'var(--radius-md)',
      }}
    >
      <div className="adm-muted tabular-nums" style={{ fontSize: 13 }}>
        {totalElements === 0
          ? '0 results'
          : `Page ${page + 1} of ${Math.max(1, totalPages)} · ${totalElements} total`}
      </div>

      <div style={{ display: 'flex', alignItems: 'center', gap: 10 }}>
        {onSizeChange && (
          <label style={{ display: 'flex', alignItems: 'center', gap: 6, fontSize: 13 }} className="adm-muted">
            <span>Rows</span>
            <select
              aria-label="Rows per page"
              className="adm-select"
              style={{ width: 76, height: 30, padding: '0 8px' }}
              value={size}
              onChange={(e) => onSizeChange(Math.min(100, Number(e.target.value)))}
            >
              {PAGE_SIZES.map((s) => (
                <option key={s} value={s}>
                  {s}
                </option>
              ))}
            </select>
          </label>
        )}

        <div style={{ display: 'flex', alignItems: 'center', gap: 6 }}>
          <button
            type="button"
            className="adm-btn adm-btn-secondary adm-btn-sm"
            disabled={first}
            onClick={() => onPageChange(Math.max(0, page - 1))}
            aria-label="Previous page"
          >
            <ChevronLeft size={14} aria-hidden="true" />
            <span>Prev</span>
          </button>
          <button
            type="button"
            className="adm-btn adm-btn-secondary adm-btn-sm"
            disabled={last}
            onClick={() => onPageChange(page + 1)}
            aria-label="Next page"
          >
            <span>Next</span>
            <ChevronRight size={14} aria-hidden="true" />
          </button>
        </div>
      </div>
    </div>
  );
}
