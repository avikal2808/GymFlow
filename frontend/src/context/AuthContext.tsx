import React, { createContext, useCallback, useContext, useEffect, useState } from 'react';
import { authApi, gymApi } from '../api/endpoints';
import { setUnauthorizedListener, tokenStorage } from '../api/client';
import type { AuthGym, AuthUser, GymUsageResponse, LoginRequest } from '../types/api';

interface AuthContextValue {
  user: AuthUser | null;
  gym: AuthGym | null;
  usage: GymUsageResponse | null;
  isAuthenticated: boolean;
  loading: boolean;
  login: (payload: LoginRequest) => Promise<import('../types/api').AuthResponse>;
  logout: () => Promise<void>;
  refreshSession: () => Promise<void>;
  refreshUsage: () => Promise<void>;
}

const AuthContext = createContext<AuthContextValue | null>(null);

export function AuthProvider({ children }: { children: React.ReactNode }) {
  const [user, setUser] = useState<AuthUser | null>(null);
  const [gym, setGym] = useState<AuthGym | null>(null);
  const [usage, setUsage] = useState<GymUsageResponse | null>(null);
  const [loading, setLoading] = useState(true);

  const clearSession = useCallback(() => {
    tokenStorage.clear();
    setUser(null);
    setGym(null);
    setUsage(null);
  }, []);

  const refreshUsage = useCallback(async () => {
    if (!tokenStorage.getAccessToken()) return;
    try {
      const nextUsage = await gymApi.usage();
      setUsage(nextUsage);
    } catch {
      // Usage fetch is supplementary; individual screens handle API errors directly.
    }
  }, []);

  const refreshSession = useCallback(async () => {
    if (!tokenStorage.getAccessToken()) {
      clearSession();
      setLoading(false);
      return;
    }
    try {
      const me = await authApi.me();
      setUser(me.user);
      setGym(me.gym);
      if (me.user.role !== 'SUPER_ADMIN') {
        try {
          const nextUsage = await gymApi.usage();
          setUsage(nextUsage);
        } catch {
          setUsage(null);
        }
      } else {
        setUsage(null);
      }
    } catch {
      clearSession();
    } finally {
      setLoading(false);
    }
  }, [clearSession]);

  useEffect(() => {
    setUnauthorizedListener(() => {
      clearSession();
    });
    void refreshSession();
    return () => setUnauthorizedListener(null);
  }, [clearSession, refreshSession]);

  const login = useCallback(async (payload: LoginRequest) => {
    const res = await authApi.login(payload);
    tokenStorage.setTokens(res.accessToken, res.refreshToken);
    setUser(res.user);
    setGym(res.gym);
    if (res.user.role !== 'SUPER_ADMIN') {
      try {
        const nextUsage = await gymApi.usage();
        setUsage(nextUsage);
      } catch {
        setUsage(null);
      }
    } else {
      setUsage(null);
    }
    return res;
  }, []);

  const logout = useCallback(async () => {
    const rt = tokenStorage.getRefreshToken();
    try {
      if (rt) {
        await authApi.logout(rt);
      }
    } catch {
      // Ignore logout network errors; always clear local tokens.
    } finally {
      clearSession();
    }
  }, [clearSession]);

  return (
    <AuthContext.Provider
      value={{
        user,
        gym,
        usage,
        isAuthenticated: Boolean(user),
        loading,
        login,
        logout,
        refreshSession,
        refreshUsage,
      }}
    >
      {children}
    </AuthContext.Provider>
  );
}

export function useAuth(): AuthContextValue {
  const ctx = useContext(AuthContext);
  if (!ctx) {
    throw new Error('useAuth must be used inside AuthProvider');
  }
  return ctx;
}
