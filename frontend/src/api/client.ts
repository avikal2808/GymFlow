import type { ApiErrorResponse, AuthResponse } from '../types/api';

const BASE_URL = (import.meta.env.VITE_API_BASE_URL || 'http://localhost:8080').replace(/\/$/, '');

const ACCESS_TOKEN_KEY = 'gymflow_access_token';
const REFRESH_TOKEN_KEY = 'gymflow_refresh_token';

export class ApiError extends Error {
  readonly status: number;
  readonly code: string;
  readonly details?: ApiErrorResponse['details'];

  constructor(payload: Partial<ApiErrorResponse>, fallbackStatus: number) {
    super(payload.message || 'Request failed');
    this.name = 'ApiError';
    this.status = payload.status ?? fallbackStatus;
    this.code = payload.code || 'INTERNAL_ERROR';
    this.details = payload.details;
  }
}

export const tokenStorage = {
  getAccessToken(): string | null {
    return localStorage.getItem(ACCESS_TOKEN_KEY);
  },
  getRefreshToken(): string | null {
    return localStorage.getItem(REFRESH_TOKEN_KEY);
  },
  setTokens(accessToken: string, refreshToken: string): void {
    localStorage.setItem(ACCESS_TOKEN_KEY, accessToken);
    localStorage.setItem(REFRESH_TOKEN_KEY, refreshToken);
  },
  clear(): void {
    localStorage.removeItem(ACCESS_TOKEN_KEY);
    localStorage.removeItem(REFRESH_TOKEN_KEY);
  },
};

type UnauthorizedListener = () => void;
let onUnauthorized: UnauthorizedListener | null = null;

export function setUnauthorizedListener(listener: UnauthorizedListener | null): void {
  onUnauthorized = listener;
}

let refreshPromise: Promise<string | null> | null = null;

async function refreshAccessToken(): Promise<string | null> {
  if (refreshPromise) return refreshPromise;

  const refreshToken = tokenStorage.getRefreshToken();
  if (!refreshToken) {
    tokenStorage.clear();
    onUnauthorized?.();
    return null;
  }

  refreshPromise = (async () => {
    try {
      const res = await fetch(`${BASE_URL}/api/auth/refresh`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ refreshToken }),
      });

      if (!res.ok) {
        tokenStorage.clear();
        onUnauthorized?.();
        return null;
      }

      const data = (await res.json()) as AuthResponse;
      tokenStorage.setTokens(data.accessToken, data.refreshToken);
      return data.accessToken;
    } catch {
      return null;
    } finally {
      refreshPromise = null;
    }
  })();

  return refreshPromise;
}

export interface RequestOptions extends Omit<RequestInit, 'body'> {
  body?: unknown;
  skipAuth?: boolean;
  isMultipart?: boolean;
}

async function parseError(res: Response): Promise<ApiError> {
  try {
    const json = (await res.json()) as ApiErrorResponse;
    return new ApiError(json, res.status);
  } catch {
    return new ApiError({ message: res.statusText || 'Request failed' }, res.status);
  }
}

export async function apiRequest<T>(path: string, options: RequestOptions = {}): Promise<T> {
  const { body, skipAuth = false, isMultipart = false, headers: customHeaders, ...rest } = options;

  const buildHeaders = (token: string | null): HeadersInit => {
    const headers: Record<string, string> = {};
    if (!isMultipart && body !== undefined) {
      headers['Content-Type'] = 'application/json';
    }
    if (!skipAuth && token) {
      headers['Authorization'] = `Bearer ${token}`;
    }
    return { ...headers, ...(customHeaders as Record<string, string> | undefined) };
  };

  const execute = (token: string | null) =>
    fetch(`${BASE_URL}${path}`, {
      ...rest,
      headers: buildHeaders(token),
      body: isMultipart
        ? (body as BodyInit)
        : body !== undefined
          ? JSON.stringify(body)
          : undefined,
    });

  let res = await execute(tokenStorage.getAccessToken());

const TERMINAL_AUTH_CODES = new Set([
  'ACCOUNT_DISABLED',
  'ACCOUNT_ROLE_CHANGED',
  'TOKEN_REVOKED',
  'INVALID_REFRESH_TOKEN',
  'REFRESH_TOKEN_EXPIRED',
]);

  if (res.status === 401 && !skipAuth) {
    const err = await parseError(res);
    if (TERMINAL_AUTH_CODES.has(err.code)) {
      tokenStorage.clear();
      onUnauthorized?.();
      throw err;
    }
    if (err.code === 'TOKEN_INVALID' || err.code === 'UNAUTHENTICATED') {
      const nextToken = await refreshAccessToken();
      if (nextToken) {
        res = await execute(nextToken);
      } else {
        throw err;
      }
    } else {
      throw err;
    }
  }

  if (!res.ok) {
    throw await parseError(res);
  }

  if (res.status === 204) {
    return undefined as T;
  }

  return (await res.json()) as T;
}

export async function apiDownloadCsv(path: string, filename: string): Promise<void> {
  const token = tokenStorage.getAccessToken();
  let res = await fetch(`${BASE_URL}${path}`, {
    headers: token ? { Authorization: `Bearer ${token}` } : {},
  });

  if (res.status === 401) {
    const nextToken = await refreshAccessToken();
    if (nextToken) {
      res = await fetch(`${BASE_URL}${path}`, {
        headers: { Authorization: `Bearer ${nextToken}` },
      });
    }
  }

  if (!res.ok) {
    throw await parseError(res);
  }

  const blob = await res.blob();
  const url = URL.createObjectURL(blob);
  const link = document.createElement('a');
  link.href = url;
  link.download = filename;
  document.body.appendChild(link);
  link.click();
  link.remove();
  URL.revokeObjectURL(url);
}
