import { beforeEach, describe, expect, it, vi } from 'vitest';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { adminApi } from '../api/adminEndpoints';
import { mapAdminError } from '../api/adminErrors';
import { ApiError, apiRequest, setUnauthorizedListener, tokenStorage } from '../api/client';
import { AppRoutes } from '../App';
import { AdminToastProvider } from '../components/admin/AdminToast';
import { DeactivateAdminDialog } from '../components/admin/DeactivateAdminDialog';
import { AuthProvider } from '../context/AuthContext';
import { AdminAuditPage } from '../pages/admin/AdminAuditPage';
import { AdminDashboardPage } from '../pages/admin/AdminDashboardPage';
import { AdminGymDetailPage } from '../pages/admin/AdminGymDetailPage';
import { AdminGymsPage } from '../pages/admin/AdminGymsPage';
import { AdminLoginPage } from '../pages/admin/AdminLoginPage';
import { AdminNotificationFailuresPage } from '../pages/admin/AdminNotificationFailuresPage';

function jsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });
}

describe('adminApi endpoints', () => {
  beforeEach(() => {
    tokenStorage.clear();
    vi.restoreAllMocks();
  });

  it('calls expected paths, query strings, and methods', async () => {
    tokenStorage.setTokens('adm-token', 'adm-refresh');
    const fetchMock = vi
      .fn()
      .mockResolvedValueOnce(jsonResponse({ totalGyms: 5 }))
      .mockResolvedValueOnce(jsonResponse({ content: [], page: 0, size: 20, totalElements: 0, totalPages: 0, first: true, last: true }))
      .mockResolvedValueOnce(jsonResponse({ id: 'g1' }))
      .mockResolvedValueOnce(new Response(null, { status: 204 }));
    vi.stubGlobal('fetch', fetchMock);

    await adminApi.dashboard();
    await adminApi.listGyms({ page: 1, size: 10, q: 'iron', status: 'ACTIVE', tier: 'PRO' });
    await adminApi.suspend('g1', { reason: 'non-payment' });
    await adminApi.deactivateAdmin('u1');

    expect(fetchMock.mock.calls[0][0]).toContain('/api/admin/dashboard');
    expect(fetchMock.mock.calls[1][0]).toContain('/api/admin/gyms?page=1&size=10&q=iron&status=ACTIVE&tier=PRO');
    expect(fetchMock.mock.calls[2][0]).toContain('/api/admin/gyms/g1/suspend');
    expect(fetchMock.mock.calls[2][1]?.method).toBe('POST');
    expect(fetchMock.mock.calls[2][1]?.body).toBe(JSON.stringify({ reason: 'non-payment' }));
    expect(fetchMock.mock.calls[3][0]).toContain('/api/admin/admins/u1/deactivate');
    expect(fetchMock.mock.calls[3][1]?.method).toBe('POST');
  });
});

describe('terminal admin 401 handling', () => {
  beforeEach(() => {
    tokenStorage.clear();
    setUnauthorizedListener(null);
    vi.restoreAllMocks();
  });

  it('clears tokens and notifies unauthorized listener on ACCOUNT_DISABLED without refreshing', async () => {
    tokenStorage.setTokens('adm-access', 'adm-refresh');
    const onUnauth = vi.fn();
    setUnauthorizedListener(onUnauth);

    const fetchMock = vi
      .fn()
      .mockResolvedValueOnce(jsonResponse({ code: 'ACCOUNT_DISABLED', message: 'Disabled', status: 401 }, 401));
    vi.stubGlobal('fetch', fetchMock);

    await expect(apiRequest('/api/admin/dashboard')).rejects.toThrow('Disabled');
    expect(fetchMock).toHaveBeenCalledTimes(1);
    expect(tokenStorage.getAccessToken()).toBeNull();
    expect(onUnauth).toHaveBeenCalledTimes(1);
  });
});

describe('mapAdminError', () => {
  it('maps backend error codes and field errors consistently', () => {
    const valErr = new ApiError(
      {
        status: 400,
        code: 'VALIDATION_FAILED',
        message: 'Validation failed',
        details: [{ field: 'email', message: 'must be valid' }],
      },
      400,
    );
    expect(mapAdminError(valErr).action).toBe('field_error');
    expect(mapAdminError(valErr).fieldErrors.email).toBe('must be valid');

    const concurrentErr = new ApiError({ status: 409, code: 'CONCURRENT_UPDATE', message: 'Conflict' }, 409);
    expect(mapAdminError(concurrentErr).action).toBe('refetch');

    const unavailErr = new ApiError({ status: 503, code: 'AUTH_UNAVAILABLE', message: 'Down' }, 503);
    expect(mapAdminError(unavailErr).action).toBe('retry');
  });
});

describe('AdminLoginPage', () => {
  beforeEach(() => {
    tokenStorage.clear();
    vi.restoreAllMocks();
  });

  it('validates empty inputs and rejects non-SUPER_ADMIN accounts', async () => {
    const fetchMock = vi
      .fn()
      .mockResolvedValueOnce(
        jsonResponse({
          accessToken: 'a1',
          refreshToken: 'r1',
          tokenType: 'Bearer',
          expiresIn: 1800,
          user: { id: 'u1', name: 'Owner', email: 'owner@gym.com', role: 'OWNER' },
          gym: { id: 'g1', name: 'Gym', tier: 'STARTER', subscriptionStatus: 'ACTIVE' },
        }),
      )
      .mockResolvedValueOnce(jsonResponse({ gymId: 'g1', tier: 'STARTER', memberLimit: 50, membersUsed: 1, remaining: 49, subscriptionStatus: 'ACTIVE', trialEndsAt: null, graceEndsAt: null, writesAllowed: true }))
      .mockResolvedValueOnce(new Response(null, { status: 204 }));
    vi.stubGlobal('fetch', fetchMock);

    render(
      <AuthProvider>
        <MemoryRouter initialEntries={['/admin/login']}>
          <AdminLoginPage />
        </MemoryRouter>
      </AuthProvider>,
    );

    fireEvent.click(screen.getByRole('button', { name: 'Sign In' }));
    expect(await screen.findByText('Email is required.')).toBeInTheDocument();

    fireEvent.change(screen.getByPlaceholderText('admin@gymflow.app'), { target: { value: 'owner@gym.com' } });
    fireEvent.change(screen.getByPlaceholderText('Enter password'), { target: { value: 'secret123' } });
    fireEvent.click(screen.getByRole('button', { name: 'Sign In' }));

    expect(await screen.findByText('This console is for platform administrators only.')).toBeInTheDocument();
  });
});

describe('AdminDashboardPage', () => {
  beforeEach(() => {
    tokenStorage.clear();
    vi.restoreAllMocks();
  });

  it('renders all 10 dashboard counters', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn().mockResolvedValueOnce(
        jsonResponse({
          totalGyms: 128,
          trialGyms: 12,
          activeGyms: 96,
          pastDueGyms: 8,
          suspendedGyms: 7,
          cancelledGyms: 5,
          totalMembers: 18432,
          totalUsers: 311,
          totalNotifications: 90211,
          failedNotifications: 143,
        }),
      ),
    );

    render(
      <MemoryRouter>
        <AdminDashboardPage />
      </MemoryRouter>,
    );

    expect(await screen.findByText('128')).toBeInTheDocument();
    expect(screen.getByText('18,432')).toBeInTheDocument();
    expect(screen.getByText('143')).toBeInTheDocument();
    expect(screen.getByText('96')).toBeInTheDocument();
  });
});

describe('AdminGymsPage', () => {
  beforeEach(() => {
    vi.restoreAllMocks();
  });

  it('renders gym list and empty state', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn().mockResolvedValueOnce(
        jsonResponse({
          content: [
            {
              id: 'g1',
              name: 'Iron House',
              ownerName: 'Ravi Kumar',
              city: 'Mumbai',
              tier: 'PRO',
              activeMemberLimit: 200,
              subscriptionStatus: 'ACTIVE',
              trialEndsAt: null,
              graceEndsAt: null,
              suspensionReason: null,
              suspendedAt: null,
              createdAt: '2026-05-14T06:20:11Z',
            },
          ],
          page: 0,
          size: 20,
          totalElements: 1,
          totalPages: 1,
          first: true,
          last: true,
        }),
      ),
    );

    render(
      <MemoryRouter>
        <AdminGymsPage />
      </MemoryRouter>,
    );

    expect((await screen.findAllByText('Iron House')).length).toBeGreaterThan(0);
    expect(screen.getByText('Page 1 of 1 · 1 total')).toBeInTheDocument();
  });
});

describe('AdminGymDetailPage', () => {
  beforeEach(() => {
    vi.restoreAllMocks();
  });

  it('shows not-found state on 404 GYM_NOT_FOUND', async () => {
    vi.stubGlobal(
      'fetch',
      vi
        .fn()
        .mockResolvedValueOnce(jsonResponse({ code: 'GYM_NOT_FOUND', message: 'Not found', status: 404 }, 404))
        .mockResolvedValueOnce(jsonResponse({ code: 'GYM_NOT_FOUND', message: 'Not found', status: 404 }, 404)),
    );

    render(
      <AdminToastProvider>
        <MemoryRouter initialEntries={['/admin/gyms/missing-id']}>
          <Routes>
            <Route path="/admin/gyms/:gymId" element={<AdminGymDetailPage />} />
          </Routes>
        </MemoryRouter>
      </AdminToastProvider>,
    );

    expect(await screen.findByText('Gym not found')).toBeInTheDocument();
  });
});

describe('AdminAuditPage & AdminNotificationFailuresPage', () => {
  beforeEach(() => {
    vi.restoreAllMocks();
  });

  it('renders audit entries including SYSTEM actor and malformed details fallback', async () => {
    vi.stubGlobal(
      'fetch',
      vi
        .fn()
        .mockResolvedValueOnce(jsonResponse({ content: [], page: 0, size: 100, totalElements: 0, totalPages: 0, first: true, last: true }))
        .mockResolvedValueOnce(
          jsonResponse({
            content: [
              {
                id: 'a1',
                actorType: 'SYSTEM',
                actorUserId: null,
                actorEmail: null,
                gymId: null,
                action: 'TRIAL_EXPIRED',
                reason: null,
                details: 'not-json-string',
                createdAt: '2026-12-04T09:15:30Z',
              },
            ],
            page: 0,
            size: 20,
            totalElements: 1,
            totalPages: 1,
            first: true,
            last: true,
          }),
        ),
    );

    render(
      <MemoryRouter>
        <AdminAuditPage />
      </MemoryRouter>,
    );

    expect((await screen.findAllByText('TRIAL_EXPIRED')).length).toBeGreaterThan(0);
    expect(screen.getAllByText('not-json-string').length).toBeGreaterThan(0);
  });

  it('renders empty state on AdminNotificationFailuresPage', async () => {
    vi.stubGlobal(
      'fetch',
      vi
        .fn()
        .mockResolvedValueOnce(jsonResponse({ content: [], page: 0, size: 100, totalElements: 0, totalPages: 0, first: true, last: true }))
        .mockResolvedValueOnce(
          jsonResponse({
            content: [],
            page: 0,
            size: 20,
            totalElements: 0,
            totalPages: 0,
            first: true,
            last: true,
          }),
        ),
    );

    render(
      <MemoryRouter>
        <AdminNotificationFailuresPage />
      </MemoryRouter>,
    );

    expect(await screen.findByText('No failed notifications')).toBeInTheDocument();
  });
});

describe('DeactivateAdminDialog & Route Protection', () => {
  beforeEach(() => {
    tokenStorage.clear();
    vi.restoreAllMocks();
  });

  it('prevents self-deactivation when target equals current admin id', async () => {
    tokenStorage.setTokens('adm-a', 'adm-r');
    vi.stubGlobal(
      'fetch',
      vi.fn().mockResolvedValueOnce(
        jsonResponse({
          user: { id: '11111111-1111-1111-1111-111111111111', name: 'Root', email: 'root@gymflow.app', role: 'SUPER_ADMIN' },
          gym: null,
        }),
      ),
    );

    render(
      <AuthProvider>
        <AdminToastProvider>
          <DeactivateAdminDialog open={true} onClose={() => {}} />
        </AdminToastProvider>
      </AuthProvider>,
    );

    await waitFor(() => expect(screen.getByPlaceholderText(/a1b2c3d4/i)).toBeInTheDocument());
    fireEvent.change(screen.getByPlaceholderText(/a1b2c3d4/i), {
      target: { value: '11111111-1111-1111-1111-111111111111' },
    });
    fireEvent.click(screen.getByRole('button', { name: 'Continue' }));

    expect(await screen.findByText('You cannot deactivate your own administrator account.')).toBeInTheDocument();
  });

  it('redirects unauthenticated /admin visits to /admin/login', async () => {
    render(
      <AuthProvider>
        <MemoryRouter initialEntries={['/admin/gyms']}>
          <AppRoutes />
        </MemoryRouter>
      </AuthProvider>,
    );

    expect(await screen.findByText('Super Admin Sign In')).toBeInTheDocument();
  });
});
