import { createContext, useCallback, useContext, useMemo, useState, type ReactNode } from 'react';
import { ApiError, basicToken, fetchJson, setToken } from '../api/client';
import type { Me } from '../api/types';

/** Credentials live in sessionStorage: they survive a refresh, and closing the tab logs out. */
const STORAGE_KEY = 'billing.auth';

interface Stored {
  token: string;
  user: Me;
}

export interface Auth {
  user: Me | null;
  isAdmin: boolean;
  login(username: string, password: string): Promise<void>;
  logout(): void;
}

const AuthContext = createContext<Auth | null>(null);

function restore(): Me | null {
  const raw = sessionStorage.getItem(STORAGE_KEY);
  if (!raw) return null;
  try {
    const stored = JSON.parse(raw) as Stored;
    setToken(stored.token);
    return stored.user;
  } catch {
    sessionStorage.removeItem(STORAGE_KEY);
    return null;
  }
}

export function AuthProvider({ children }: { children: ReactNode }) {
  const [user, setUser] = useState<Me | null>(restore);

  const login = useCallback(async (username: string, password: string) => {
    const token = basicToken(username, password);
    setToken(token);
    try {
      const me = await fetchJson<Me>('/v1/me');
      sessionStorage.setItem(STORAGE_KEY, JSON.stringify({ token, user: me } satisfies Stored));
      setUser(me);
    } catch (error) {
      setToken(null);
      if (error instanceof ApiError && error.status === 401) throw new Error('Wrong username or password');
      throw error;
    }
  }, []);

  const logout = useCallback(() => {
    sessionStorage.removeItem(STORAGE_KEY);
    setToken(null);
    setUser(null);
  }, []);

  const value = useMemo<Auth>(
    () => ({ user, isAdmin: user?.role === 'ADMIN', login, logout }),
    [user, login, logout],
  );
  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export function useAuth(): Auth {
  const auth = useContext(AuthContext);
  if (!auth) throw new Error('useAuth must be used inside <AuthProvider>');
  return auth;
}
