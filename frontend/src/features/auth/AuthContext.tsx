import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useMemo,
  useState,
  type ReactNode,
} from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { refreshAccessToken, tokenStore } from '@/api/client';
import { authApi } from '@/api/endpoints/auth';
import type { CurrentUser, LoginRequest, RegisterRequest } from '@/api/types';

interface AuthContextValue {
  user: CurrentUser | null;
  isLoading: boolean;
  sessionNotice: 'expired' | 'reuse' | null;
  clearSessionNotice: () => void;
  login: (payload: LoginRequest) => Promise<CurrentUser>;
  register: (payload: RegisterRequest) => Promise<{ message: string }>;
  logout: () => Promise<void>;
  hasRole: (role: string) => boolean;
}

const AuthContext = createContext<AuthContextValue | null>(null);

export function AuthProvider({ children }: { children: ReactNode }) {
  const queryClient = useQueryClient();
  const [user, setUser] = useState<CurrentUser | null>(null);
  const [isLoading, setIsLoading] = useState(true);
  const [sessionNotice, setSessionNotice] = useState<'expired' | 'reuse' | null>(null);

  useEffect(() => {
    tokenStore.setOnSessionExpired((reason) => {
      setUser(null);
      setSessionNotice(reason ?? 'expired');
      queryClient.clear();
    });
    return () => tokenStore.setOnSessionExpired(null);
  }, [queryClient]);

  useEffect(() => {
    let active = true;
    async function bootstrap() {
      const hasRefresh = Boolean(tokenStore.getRefreshToken());
      if (!hasRefresh) {
        if (active) setIsLoading(false);
        return;
      }
      const token = await refreshAccessToken();
      if (!token) {
        if (active) setIsLoading(false);
        return;
      }
      try {
        const me = await authApi.me();
        if (active) setUser(me);
      } catch {
        tokenStore.clear();
        if (active) setUser(null);
      } finally {
        if (active) setIsLoading(false);
      }
    }
    void bootstrap();
    return () => {
      active = false;
    };
  }, []);

  const login = useCallback(
    async (payload: LoginRequest) => {
      const tokens = await authApi.login(payload);
      tokenStore.setTokens(tokens);
      setSessionNotice(null);
      const me = await authApi.me();
      setUser(me);
      queryClient.invalidateQueries();
      return me;
    },
    [queryClient],
  );

  const register = useCallback(async (payload: RegisterRequest) => {
    return authApi.register(payload);
  }, []);

  const logout = useCallback(async () => {
    try {
      if (tokenStore.getAccessToken()) {
        await authApi.logout();
      }
    } catch {
      // Clear local session regardless of server logout failure
    } finally {
      tokenStore.clear();
      setUser(null);
      setSessionNotice(null);
      queryClient.clear();
    }
  }, [queryClient]);

  const hasRole = useCallback(
    (role: string) => Boolean(user?.roles?.includes(role)),
    [user],
  );

  const clearSessionNotice = useCallback(() => setSessionNotice(null), []);

  const value = useMemo<AuthContextValue>(
    () => ({
      user,
      isLoading,
      sessionNotice,
      clearSessionNotice,
      login,
      register,
      logout,
      hasRole,
    }),
    [user, isLoading, sessionNotice, clearSessionNotice, login, register, logout, hasRole],
  );

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export function useAuth(): AuthContextValue {
  const ctx = useContext(AuthContext);
  if (!ctx) throw new Error('useAuth must be used inside AuthProvider');
  return ctx;
}
