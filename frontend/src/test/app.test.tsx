import { describe, expect, it, vi, beforeEach } from 'vitest';
import { render, screen } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { apiRequest, tokenStorage } from '../api/client';
import { AuthProvider } from '../context/AuthContext';
import { LoginPage } from '../pages/LoginPage';
import { formatDate, formatInr, formatPhone } from '../utils/format';

describe('format utilities', () => {
  it('formats INR with Indian grouping', () => {
    expect(formatInr(14500)).toBe('₹14,500');
    expect(formatInr(1500.0)).toBe('₹1,500');
  });

  it('formats ISO dates as DD MMM YYYY', () => {
    expect(formatDate('2026-12-05')).toBe('05 Dec 2026');
  });

  it('formats 10-digit Indian phone numbers', () => {
    expect(formatPhone('9876543210')).toBe('+91 98765 43210');
  });
});

describe('LoginPage', () => {
  it('renders email, password, and Sign In button', () => {
    render(
      <AuthProvider>
        <MemoryRouter>
          <LoginPage />
        </MemoryRouter>
      </AuthProvider>,
    );
    expect(screen.getByText('Owner Sign In')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Sign In' })).toBeInTheDocument();
  });
});

describe('apiRequest token refresh', () => {
  beforeEach(() => {
    tokenStorage.clear();
    vi.restoreAllMocks();
  });

  it('retries once after refreshing on 401 TOKEN_INVALID', async () => {
    tokenStorage.setTokens('expired-access', 'valid-refresh');

    const fetchMock = vi
      .fn()
      .mockResolvedValueOnce(
        new Response(JSON.stringify({ code: 'TOKEN_INVALID', message: 'Expired', status: 401 }), {
          status: 401,
          headers: { 'Content-Type': 'application/json' },
        }),
      )
      .mockResolvedValueOnce(
        new Response(
          JSON.stringify({
            accessToken: 'new-access',
            refreshToken: 'new-refresh',
            tokenType: 'Bearer',
            expiresIn: 1800,
          }),
          { status: 200, headers: { 'Content-Type': 'application/json' } },
        ),
      )
      .mockResolvedValueOnce(
        new Response(JSON.stringify({ status: 'UP' }), {
          status: 200,
          headers: { 'Content-Type': 'application/json' },
        }),
      );

    vi.stubGlobal('fetch', fetchMock);

    const data = await apiRequest<{ status: string }>('/api/health');
    expect(data.status).toBe('UP');
    expect(fetchMock).toHaveBeenCalledTimes(3);
    expect(tokenStorage.getAccessToken()).toBe('new-access');
    expect(tokenStorage.getRefreshToken()).toBe('new-refresh');
  });
});
