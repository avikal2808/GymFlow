import { useCallback, useEffect, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { AlertCircle, ArrowLeft, Bell, Building2, RefreshCw } from 'lucide-react';
import { adminApi } from '../../api/adminEndpoints';
import { mapAdminError } from '../../api/adminErrors';
import { AdminPagination } from '../../components/admin/AdminPagination';
import {
  NotificationStatusBadge,
  SubscriptionStatusBadge,
  TierBadge,
} from '../../components/admin/AdminStatusBadge';
import {
  ActivateReactivateDialog,
  SuspendGymDialog,
  UpdateSubscriptionDialog,
} from '../../components/admin/SubscriptionActionDialogs';
import type { AdminGymDetail } from '../../types/admin';
import type { NotificationResponse, NotificationStatus, PageResponse } from '../../types/api';
import { formatDate, formatDateTime, formatInr, formatPhone } from '../../utils/format';

const NOTIFICATION_STATUSES: NotificationStatus[] = ['PENDING', 'SENT', 'DELIVERED', 'READ', 'FAILED'];

function DetailRow({ label, value, mono = false }: { label: string; value: string; mono?: boolean }) {
  return (
    <div
      style={{
        display: 'flex',
        justifyContent: 'space-between',
        gap: 12,
        padding: '8px 0',
        borderBottom: '1px solid var(--adm-border)',
      }}
    >
      <span className="adm-muted" style={{ fontSize: 13 }}>
        {label}
      </span>
      <span
        className={mono ? 'adm-mono' : undefined}
        style={{ fontSize: 13.5, textAlign: 'right', wordBreak: 'break-word' }}
      >
        {value}
      </span>
    </div>
  );
}

export function AdminGymDetailPage() {
  const { gymId = '' } = useParams<{ gymId: string }>();

  const [gym, setGym] = useState<AdminGymDetail | null>(null);
  const [loading, setLoading] = useState(true);
  const [notFound, setNotFound] = useState(false);
  const [error, setError] = useState<string | null>(null);

  // Notification history panel state (Screen 8)
  const [notifStatus, setNotifStatus] = useState<NotificationStatus | ''>('');
  const [notifPage, setNotifPage] = useState(0);
  const [notifSize, setNotifSize] = useState(10);
  const [notifs, setNotifs] = useState<PageResponse<NotificationResponse> | null>(null);
  const [notifsLoading, setNotifsLoading] = useState(true);
  const [notifsError, setNotifsError] = useState<string | null>(null);

  // Action dialogs (Screen 5)
  const [activeDialog, setActiveDialog] = useState<null | 'activate' | 'reactivate' | 'suspend' | 'update'>(null);

  const loadGym = useCallback(async () => {
    if (!gymId) return;
    setLoading(true);
    setError(null);
    setNotFound(false);
    try {
      const res = await adminApi.gym(gymId);
      setGym(res);
    } catch (err) {
      const mapped = mapAdminError(err, 'Failed to load gym details.');
      if (mapped.action === 'not_found') {
        setNotFound(true);
      } else {
        setError(mapped.message);
      }
    } finally {
      setLoading(false);
    }
  }, [gymId]);

  const loadNotifications = useCallback(async () => {
    if (!gymId) return;
    setNotifsLoading(true);
    setNotifsError(null);
    try {
      const res = await adminApi.gymNotifications(gymId, {
        page: notifPage,
        size: notifSize,
        status: notifStatus,
      });
      setNotifs(res);
    } catch (err) {
      const mapped = mapAdminError(err, 'Failed to load notification history.');
      setNotifsError(mapped.message);
    } finally {
      setNotifsLoading(false);
    }
  }, [gymId, notifPage, notifSize, notifStatus]);

  useEffect(() => {
    void loadGym();
  }, [loadGym]);

  useEffect(() => {
    void loadNotifications();
  }, [loadNotifications]);

  if (loading) {
    return (
      <div style={{ display: 'flex', flexDirection: 'column', gap: 20 }} aria-busy="true">
        <div className="adm-skeleton" style={{ width: 220, height: 28 }} />
        <div className="adm-detail-grid">
          <div className="adm-card" style={{ height: 220 }}>
            <div className="adm-skeleton" style={{ width: '60%', height: 18 }} />
          </div>
          <div className="adm-card" style={{ height: 220 }}>
            <div className="adm-skeleton" style={{ width: '60%', height: 18 }} />
          </div>
        </div>
      </div>
    );
  }

  if (notFound) {
    return (
      <div className="adm-empty">
        <Building2 size={30} className="adm-muted" aria-hidden="true" />
        <h1 className="adm-section-title">Gym not found</h1>
        <p className="adm-muted" style={{ margin: 0, fontSize: 13.5 }}>
          No gym exists with ID <span className="adm-mono">{gymId}</span>.
        </p>
        <Link to="/admin/gyms" className="adm-btn adm-btn-secondary adm-btn-md">
          <ArrowLeft size={15} aria-hidden="true" />
          <span>Back to Gyms</span>
        </Link>
      </div>
    );
  }

  if (error || !gym) {
    return (
      <div style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
        <Link to="/admin/gyms" className="adm-btn adm-btn-ghost adm-btn-sm" style={{ alignSelf: 'flex-start' }}>
          <ArrowLeft size={15} aria-hidden="true" />
          <span>Back to Gyms</span>
        </Link>
        <div className="adm-banner-error" role="alert" style={{ justifyContent: 'space-between', alignItems: 'center' }}>
          <div style={{ display: 'flex', alignItems: 'center', gap: 10 }}>
            <AlertCircle size={18} aria-hidden="true" />
            <span>{error || 'Unable to load gym.'}</span>
          </div>
          <button type="button" className="adm-btn adm-btn-secondary adm-btn-sm" onClick={() => void loadGym()}>
            Retry
          </button>
        </div>
      </div>
    );
  }

  const canActivate = gym.subscriptionStatus === 'TRIAL' || gym.subscriptionStatus === 'PAST_DUE';
  const canReactivate = gym.subscriptionStatus === 'SUSPENDED';
  const canSuspend =
    gym.subscriptionStatus === 'TRIAL' ||
    gym.subscriptionStatus === 'ACTIVE' ||
    gym.subscriptionStatus === 'PAST_DUE';
  const canUpdate = gym.subscriptionStatus !== 'CANCELLED';

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: 24 }}>
      <div style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
        <Link to="/admin/gyms" className="adm-btn adm-btn-ghost adm-btn-sm" style={{ alignSelf: 'flex-start', paddingLeft: 4 }}>
          <ArrowLeft size={15} aria-hidden="true" />
          <span>Back to Gyms</span>
        </Link>

        <div
          style={{
            display: 'flex',
            flexWrap: 'wrap',
            alignItems: 'center',
            justifyContent: 'space-between',
            gap: 14,
          }}
        >
          <div style={{ display: 'flex', flexWrap: 'wrap', alignItems: 'center', gap: 12 }}>
            <h1 className="adm-page-title">{gym.name}</h1>
            <SubscriptionStatusBadge status={gym.subscriptionStatus} />
            <TierBadge tier={gym.tier} />
          </div>

          <div style={{ display: 'flex', flexWrap: 'wrap', gap: 8 }}>
            {canActivate && (
              <button
                type="button"
                className="adm-btn adm-btn-primary adm-btn-md"
                onClick={() => setActiveDialog('activate')}
              >
                Activate
              </button>
            )}
            {canReactivate && (
              <button
                type="button"
                className="adm-btn adm-btn-primary adm-btn-md"
                onClick={() => setActiveDialog('reactivate')}
              >
                Reactivate
              </button>
            )}
            {canUpdate && (
              <button
                type="button"
                className="adm-btn adm-btn-secondary adm-btn-md"
                onClick={() => setActiveDialog('update')}
              >
                Update Subscription
              </button>
            )}
            {canSuspend && (
              <button
                type="button"
                className="adm-btn adm-btn-danger adm-btn-md"
                onClick={() => setActiveDialog('suspend')}
              >
                Suspend
              </button>
            )}
          </div>
        </div>
      </div>

      <div className="adm-detail-grid">
        <section className="adm-card" aria-label="Gym profile">
          <h2 className="adm-section-title" style={{ marginBottom: 12 }}>
            Profile
          </h2>
          <DetailRow label="Gym ID" value={gym.id} mono />
          <DetailRow label="Primary Owner" value={gym.ownerName} />
          <DetailRow label="Email" value={gym.email || '—'} />
          <DetailRow label="Phone" value={formatPhone(gym.phone)} />
          <DetailRow label="City" value={gym.city || '—'} />
          <DetailRow label="Address" value={gym.address || '—'} />
          <DetailRow label="WhatsApp Number" value={formatPhone(gym.whatsappNumber)} />
          <DetailRow label="WhatsApp Connected" value={gym.whatsappConnected ? 'Yes' : 'No'} />
          <DetailRow label="Created" value={formatDateTime(gym.createdAt)} />
        </section>

        <section className="adm-card" aria-label="Subscription and capacity">
          <h2 className="adm-section-title" style={{ marginBottom: 12 }}>
            Subscription &amp; Capacity
          </h2>
          <DetailRow label="Status" value={gym.subscriptionStatus} />
          <DetailRow label="Tier" value={gym.tier} />
          <DetailRow label="Writes Allowed" value={gym.writesAllowed ? 'Yes' : 'No (Read-Only)'} />
          <DetailRow label="Active Members" value={String(gym.activeMembers)} />
          <DetailRow label="Active Member Limit" value={String(gym.activeMemberLimit)} />
          <DetailRow label="Remaining Capacity" value={String(gym.remaining)} />
          <DetailRow label="Trial Ends" value={formatDateTime(gym.trialEndsAt)} />
          <DetailRow label="Grace Ends" value={formatDateTime(gym.graceEndsAt)} />
          <DetailRow label="Suspended At" value={formatDateTime(gym.suspendedAt)} />
          <DetailRow label="Suspension Reason" value={gym.suspensionReason || '—'} />
        </section>
      </div>

      <section className="adm-card" aria-label="Gym owners and staff">
        <h2 className="adm-section-title" style={{ marginBottom: 14 }}>
          Owners &amp; Staff ({gym.owners.length})
        </h2>

        {gym.owners.length === 0 ? (
          <p className="adm-muted" style={{ margin: 0, fontSize: 13.5 }}>
            No owner or staff accounts associated with this gym.
          </p>
        ) : (
          <div className="adm-table-wrap">
            <table className="adm-table">
              <thead>
                <tr>
                  <th scope="col">Name</th>
                  <th scope="col">Email</th>
                  <th scope="col">Role</th>
                  <th scope="col">Active</th>
                  <th scope="col">Last Login</th>
                </tr>
              </thead>
              <tbody>
                {gym.owners.map((owner) => (
                  <tr key={owner.id}>
                    <td style={{ fontWeight: 600 }}>{owner.name}</td>
                    <td>{owner.email}</td>
                    <td>
                      <span className="adm-badge adm-badge-neutral">{owner.role}</span>
                    </td>
                    <td>
                      <span className={`adm-badge ${owner.active ? 'adm-badge-success' : 'adm-badge-danger'}`}>
                        {owner.active ? 'Active' : 'Inactive'}
                      </span>
                    </td>
                    <td className="adm-muted tabular-nums">{formatDateTime(owner.lastLoginAt)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>

      <section className="adm-card" aria-label="Gym notification history" style={{ display: 'flex', flexDirection: 'column', gap: 16 }}>
        <div
          style={{
            display: 'flex',
            flexWrap: 'wrap',
            alignItems: 'center',
            justifyContent: 'space-between',
            gap: 12,
          }}
        >
          <div style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
            <Bell size={18} className="adm-muted" aria-hidden="true" />
            <h2 className="adm-section-title">Notification History</h2>
          </div>

          <div style={{ display: 'flex', alignItems: 'center', gap: 10 }}>
            <select
              aria-label="Filter notifications by status"
              className="adm-select"
              style={{ width: 170, height: 34 }}
              value={notifStatus}
              onChange={(e) => {
                setNotifStatus(e.target.value as NotificationStatus | '');
                setNotifPage(0);
              }}
            >
              <option value="">All statuses</option>
              {NOTIFICATION_STATUSES.map((s) => (
                <option key={s} value={s}>
                  {s}
                </option>
              ))}
            </select>

            <button
              type="button"
              className="adm-btn adm-btn-secondary adm-btn-sm"
              disabled={notifsLoading}
              onClick={() => void loadNotifications()}
            >
              <RefreshCw size={14} aria-hidden="true" />
              <span>Refresh</span>
            </button>
          </div>
        </div>

        {notifsError && (
          <div className="adm-banner-error" role="alert">
            <AlertCircle size={18} aria-hidden="true" />
            <span>{notifsError}</span>
          </div>
        )}

        {notifsLoading ? (
          <div className="adm-skeleton" style={{ height: 140, width: '100%' }} aria-busy="true" />
        ) : notifs && notifs.content.length === 0 ? (
          <div className="adm-empty" style={{ padding: '24px 16px' }}>
            <div style={{ fontWeight: 600 }}>No notifications for this gym</div>
            <p className="adm-muted" style={{ margin: 0, fontSize: 13 }}>
              {notifStatus ? `No notifications with status ${notifStatus}.` : 'No notification records found.'}
            </p>
          </div>
        ) : notifs ? (
          <>
            <div className="adm-table-wrap">
              <table className="adm-table">
                <thead>
                  <tr>
                    <th scope="col">Type</th>
                    <th scope="col">Template</th>
                    <th scope="col">Status</th>
                    <th scope="col" style={{ textAlign: 'right' }}>
                      Cost
                    </th>
                    <th scope="col">Sent</th>
                    <th scope="col">Delivered</th>
                    <th scope="col">Error</th>
                    <th scope="col">Created</th>
                  </tr>
                </thead>
                <tbody>
                  {notifs.content.map((n) => (
                    <tr key={n.id}>
                      <td style={{ fontWeight: 500 }}>{n.type}</td>
                      <td className="adm-mono">{n.templateName}</td>
                      <td>
                        <NotificationStatusBadge status={n.status} />
                      </td>
                      <td className="tabular-nums" style={{ textAlign: 'right' }}>
                        {n.cost !== null ? formatInr(n.cost) : '—'}
                      </td>
                      <td className="adm-muted tabular-nums">{formatDateTime(n.sentAt)}</td>
                      <td className="adm-muted tabular-nums">{formatDateTime(n.deliveredAt)}</td>
                      <td style={{ color: n.errorMessage ? 'var(--adm-danger)' : 'var(--adm-text-muted)', maxWidth: 220 }}>
                        {n.errorMessage || '—'}
                      </td>
                      <td className="adm-muted tabular-nums">{formatDate(n.createdAt)}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>

            <AdminPagination
              page={notifs.page}
              size={notifs.size}
              totalElements={notifs.totalElements}
              totalPages={notifs.totalPages}
              first={notifs.first}
              last={notifs.last}
              onPageChange={setNotifPage}
              onSizeChange={(nextSize) => {
                setNotifSize(nextSize);
                setNotifPage(0);
              }}
            />
          </>
        ) : null}
      </section>

      <ActivateReactivateDialog
        open={activeDialog === 'activate' || activeDialog === 'reactivate'}
        mode={activeDialog === 'reactivate' ? 'reactivate' : 'activate'}
        gym={gym}
        onSuccess={setGym}
        onRefetch={() => void loadGym()}
        onClose={() => setActiveDialog(null)}
      />

      <SuspendGymDialog
        open={activeDialog === 'suspend'}
        gym={gym}
        onSuccess={setGym}
        onRefetch={() => void loadGym()}
        onClose={() => setActiveDialog(null)}
      />

      <UpdateSubscriptionDialog
        open={activeDialog === 'update'}
        gym={gym}
        onSuccess={setGym}
        onRefetch={() => void loadGym()}
        onClose={() => setActiveDialog(null)}
      />
    </div>
  );
}
