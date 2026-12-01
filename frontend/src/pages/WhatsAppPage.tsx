import { useCallback, useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { Bot, CheckCircle2, Send } from 'lucide-react';
import { ApiError } from '../api/client';
import { gymApi, notificationsApi } from '../api/endpoints';
import { BottomSheet } from '../components/BottomSheet';
import {
  centralAssistantMock,
  ownerCommandLogsMock,
  wabaSetupMock,
} from '../mocks/whatsappMock';
import type { GymResponse, NotificationResponse } from '../types/api';
import {
  formatDateTime,
  formatPhone,
  getNotificationStatusTone,
  getNotificationTypeLabel,
} from '../utils/format';

export function WhatsAppPage() {
  const [activeTab, setActiveTab] = useState<'reminders' | 'commands'>('reminders');
  const [gym, setGym] = useState<GymResponse | null>(null);
  const [notifications, setNotifications] = useState<NotificationResponse[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const [assistantModalOpen, setAssistantModalOpen] = useState(false);
  const [wabaModalOpen, setWabaModalOpen] = useState(false);

  const loadData = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const [gymRes, notifRes] = await Promise.all([
        gymApi.get(),
        notificationsApi.list({ page: 0, size: 20 }),
      ]);
      setGym(gymRes);
      setNotifications(notifRes.content);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Failed to load WhatsApp activity.');
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void loadData();
  }, [loadData]);

  return (
    <>
      <header className="page-header" style={{ padding: '16px' }}>
        <div className="page-header-row">
          <div>
            <h1 className="t-headline-md" style={{ margin: 0 }}>
              WhatsApp Automation
            </h1>
            <p className="t-body-sm" style={{ margin: 0, color: 'var(--color-on-surface-variant)' }}>
              Dual-channel bot &amp; reminder delivery
            </p>
          </div>
          <span className="badge badge-success">
            <span
              style={{
                width: 8,
                height: 8,
                borderRadius: '9999px',
                background: 'var(--color-emerald)',
              }}
            />
            <span>Live</span>
          </span>
        </div>
      </header>

      <main className="page-main">
        {error && (
          <div className="banner-error" role="alert">
            <span className="t-body-sm">{error}</span>
          </div>
        )}

        {/* Dual WhatsApp Channels */}
        <section aria-label="WhatsApp channels" style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
          {/* Channel 1: Central GymFlow AI Assistant (Mocked) */}
          <article className="card" style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
            <header style={{ display: 'flex', alignItems: 'flex-start', justifyContent: 'space-between', gap: 8 }}>
              <div style={{ display: 'flex', alignItems: 'center', gap: 12, minWidth: 0 }}>
                <div
                  className="badge-whatsapp"
                  style={{
                    width: 40,
                    height: 40,
                    borderRadius: '9999px',
                    display: 'flex',
                    alignItems: 'center',
                    justifyContent: 'center',
                    flexShrink: 0,
                  }}
                >
                  <Bot size={20} />
                </div>
                <div style={{ minWidth: 0 }}>
                  <h2 className="t-title-md" style={{ margin: 0 }}>
                    Central GymFlow AI Assistant
                  </h2>
                  <p
                    className="t-body-sm tabular-nums"
                    style={{ margin: 0, color: 'var(--color-on-surface-variant)' }}
                  >
                    {centralAssistantMock.phoneNumber} • Owner Channel
                  </p>
                </div>
              </div>
              <span className="badge badge-neutral">PREVIEW</span>
            </header>

            <p className="t-body-sm" style={{ margin: 0, color: 'var(--color-on-surface-variant)' }}>
              Message commands like <strong>&quot;Add Rahul, 3 months, fee 2500&quot;</strong> or{' '}
              <strong>&quot;Rahul 1500 UPI&quot;</strong> from your phone.
            </p>

            <footer
              style={{
                paddingTop: 8,
                borderTop: '1px solid var(--color-hairline)',
                display: 'flex',
                alignItems: 'center',
                justifyContent: 'space-between',
                gap: 8,
              }}
            >
              <span
                className="t-body-sm tabular-nums"
                style={{ color: 'var(--color-on-surface-variant)' }}
              >
                {centralAssistantMock.commandsToday} commands today (mocked)
              </span>
              <button
                type="button"
                className="btn btn-subtle"
                style={{ color: 'var(--color-tertiary)' }}
                onClick={() => setAssistantModalOpen(true)}
              >
                Configure
              </button>
            </footer>
          </article>

          {/* Channel 2: Gym Business Number (WABA) */}
          <article className="card" style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
            <header style={{ display: 'flex', alignItems: 'flex-start', justifyContent: 'space-between', gap: 8 }}>
              <div style={{ display: 'flex', alignItems: 'center', gap: 12, minWidth: 0 }}>
                <div
                  className="badge-success"
                  style={{
                    width: 40,
                    height: 40,
                    borderRadius: '9999px',
                    display: 'flex',
                    alignItems: 'center',
                    justifyContent: 'center',
                    flexShrink: 0,
                    border: 'none',
                  }}
                >
                  <Send size={18} />
                </div>
                <div style={{ minWidth: 0 }}>
                  <h2 className="t-title-md" style={{ margin: 0 }}>
                    Gym Business Number (WABA)
                  </h2>
                  <p
                    className="t-body-sm tabular-nums"
                    style={{ margin: 0, color: 'var(--color-on-surface-variant)' }}
                  >
                    {gym?.whatsappNumber ? formatPhone(gym.whatsappNumber) : 'No number set'}
                  </p>
                </div>
              </div>
              <span className={`badge ${gym?.whatsappConnected ? 'badge-success' : 'badge-warning'}`}>
                {gym?.whatsappConnected ? 'CONNECTED' : 'NOT CONNECTED'}
              </span>
            </header>

            <p className="t-body-sm" style={{ margin: 0, color: 'var(--color-on-surface-variant)' }}>
              Auto-sending 7-day, 3-day, and 1-day expiry alerts plus payment due reminders to members.
            </p>

            <footer
              style={{
                paddingTop: 8,
                borderTop: '1px solid var(--color-hairline)',
                display: 'flex',
                alignItems: 'center',
                justifyContent: 'space-between',
                gap: 8,
              }}
            >
              <span
                className="t-body-sm tabular-nums"
                style={{ color: 'var(--color-on-surface-variant)' }}
              >
                {wabaSetupMock.deliveryRatePercent}% delivery rate
              </span>
              <button
                type="button"
                className="btn btn-subtle"
                style={{ color: 'var(--color-emerald-ink)' }}
                onClick={() => setWabaModalOpen(true)}
              >
                WABA Setup
              </button>
            </footer>
          </article>
        </section>

        {/* Activity Logs */}
        <section aria-label="WhatsApp logs" style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
          <h2 className="t-title-md" style={{ margin: 0 }}>
            Activity Logs
          </h2>

          <div className="segmented" style={{ gridTemplateColumns: '1fr 1fr' }} role="tablist">
            <button
              type="button"
              role="tab"
              aria-selected={activeTab === 'reminders'}
              className={`segmented-btn${activeTab === 'reminders' ? ' is-active' : ''}`}
              onClick={() => setActiveTab('reminders')}
            >
              Member Reminders
            </button>
            <button
              type="button"
              role="tab"
              aria-selected={activeTab === 'commands'}
              className={`segmented-btn${activeTab === 'commands' ? ' is-active' : ''}`}
              onClick={() => setActiveTab('commands')}
            >
              Owner Commands
            </button>
          </div>

          {activeTab === 'reminders' ? (
            loading ? (
              <div className="card">
                <p className="t-body-md" style={{ margin: 0, color: 'var(--color-on-surface-variant)' }}>
                  Loading reminder logs...
                </p>
              </div>
            ) : notifications.length === 0 ? (
              <div className="card">
                <p className="t-body-md" style={{ margin: 0, color: 'var(--color-on-surface-variant)' }}>
                  No outbound reminder notifications recorded yet.
                </p>
              </div>
            ) : (
              <div style={{ display: 'flex', flexDirection: 'column', gap: 8 }}>
                {notifications.map((n) => (
                  <Link
                    key={n.id}
                    to={`/members/${n.memberId}`}
                    className="card card-interactive"
                    style={{ display: 'flex', flexDirection: 'column', gap: 8 }}
                  >
                    <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: 8 }}>
                      <span
                        className={`badge ${
                          n.type === 'PAYMENT_REMINDER' ? 'badge-warning' : 'badge-neutral'
                        }`}
                      >
                        {getNotificationTypeLabel(n.type)}
                      </span>
                      <span className={`badge ${getNotificationStatusTone(n.status)}`}>{n.status}</span>
                    </div>
                    <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: 8 }}>
                      <p className="t-body-md" style={{ margin: 0 }}>
                        Template: <strong>{n.templateName}</strong>
                        {n.errorMessage ? ` • ${n.errorMessage}` : ''}
                      </p>
                      <span
                        className="t-body-sm tabular-nums"
                        style={{ color: 'var(--color-on-surface-variant)', flexShrink: 0 }}
                      >
                        {formatDateTime(n.sentAt || n.createdAt)}
                      </span>
                    </div>
                  </Link>
                ))}
              </div>
            )
          ) : (
            <div style={{ display: 'flex', flexDirection: 'column', gap: 8 }}>
              <div className="banner-warning">
                <span className="t-body-sm">
                  Preview data — inbound WhatsApp AI commands are not yet connected in the backend.
                </span>
              </div>
              {ownerCommandLogsMock.map((cmd) => (
                <article key={cmd.id} className="card" style={{ display: 'flex', flexDirection: 'column', gap: 4 }}>
                  <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: 8 }}>
                    <span className="t-title-md">{cmd.commandText}</span>
                    <span className="badge badge-success">{cmd.status}</span>
                  </div>
                  <p
                    className="t-body-sm tabular-nums"
                    style={{ margin: 0, color: 'var(--color-on-surface-variant)' }}
                  >
                    {cmd.outcomeText}
                  </p>
                </article>
              ))}
            </div>
          )}
        </section>
      </main>

      {/* Central Assistant Config Sheet (Mocked) */}
      <BottomSheet
        open={assistantModalOpen}
        title="Central GymFlow Assistant"
        subtitle="Preview — Backend integration pending"
        onClose={() => setAssistantModalOpen(false)}
      >
        <p className="t-body-md" style={{ margin: 0, color: 'var(--color-on-surface-variant)' }}>
          Send WhatsApp messages to <strong>{centralAssistantMock.phoneNumber}</strong> to add members or log
          payments hands-free. Daily summary report scheduled for{' '}
          <strong>{centralAssistantMock.dailyReportTime}</strong>.
        </p>
        <button type="button" className="btn btn-primary" onClick={() => setAssistantModalOpen(false)}>
          Done
        </button>
      </BottomSheet>

      {/* WABA Setup Wizard Sheet (Mocked) */}
      <BottomSheet
        open={wabaModalOpen}
        title="WABA Connection Wizard"
        subtitle="Preview — Embedded Signup pending"
        onClose={() => setWabaModalOpen(false)}
      >
        <div style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
          {wabaSetupMock.steps.map((step) => (
            <div
              key={step.id}
              className="card"
              style={{
                background: 'var(--color-surface)',
                display: 'flex',
                alignItems: 'center',
                gap: 10,
                padding: 12,
              }}
            >
              <CheckCircle2 size={18} style={{ color: 'var(--color-emerald-ink)', flexShrink: 0 }} />
              <span className="t-body-md">{step.title}</span>
            </div>
          ))}
        </div>
        <button type="button" className="btn btn-primary" onClick={() => setWabaModalOpen(false)}>
          Close
        </button>
      </BottomSheet>
    </>
  );
}
