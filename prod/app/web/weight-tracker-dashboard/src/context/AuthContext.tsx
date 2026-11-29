import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useMemo,
  useRef,
  useState,
  type ReactNode,
} from 'react';
import {
  login as apiLogin,
  logout as apiLogout,
  refreshSession as apiRefreshSession,
  register as apiRegister,
} from '../api/auth';
import {
  configureAuthHandlers,
  isAbortError,
  setAccessToken,
} from '../api/client';
import type { AuthUser, LoginRequest, RegisterRequest } from '../types/api';

export interface AuthContextValue {
  user: AuthUser | null;
  isAuthenticated: boolean;
  isInitializing: boolean;
  login: (payload: LoginRequest) => Promise<AuthUser>;
  register: (payload: RegisterRequest) => Promise<AuthUser>;
  logout: () => Promise<void>;
}

export const AuthContext = createContext<AuthContextValue | null>(null);

export interface AuthProviderProps {
  children: ReactNode;
}

export function AuthProvider({ children }: AuthProviderProps) {
  const [user, setUser] = useState<AuthUser | null>(null);
  const [isInitializing, setIsInitializing] = useState<boolean>(true);
  const isMountedRef = useRef<boolean>(true);

  const clearSession = useCallback(() => {
    setAccessToken(null);
    if (isMountedRef.current) {
      setUser(null);
    }
  }, []);

  const handleSilentRefresh = useCallback(async (): Promise<string | null> => {
    try {
      const response = await apiRefreshSession();
      setAccessToken(response.accessToken);
      if (isMountedRef.current) {
        setUser(response.user);
      }
      return response.accessToken;
    } catch {
      clearSession();
      return null;
    }
  }, [clearSession]);

  useEffect(() => {
    isMountedRef.current = true;
    configureAuthHandlers({
      onRefresh: handleSilentRefresh,
      onAuthFailure: clearSession,
    });

    const controller = new AbortController();

    const initializeSession = async () => {
      try {
        const response = await apiRefreshSession(controller.signal);
        if (controller.signal.aborted || !isMountedRef.current) {
          return;
        }
        setAccessToken(response.accessToken);
        setUser(response.user);
      } catch (error) {
        if (isAbortError(error) || controller.signal.aborted) {
          return;
        }
        setAccessToken(null);
        if (isMountedRef.current) {
          setUser(null);
        }
      } finally {
        if (!controller.signal.aborted && isMountedRef.current) {
          setIsInitializing(false);
        }
      }
    };

    void initializeSession();

    return () => {
      isMountedRef.current = false;
      controller.abort();
      configureAuthHandlers({
        onRefresh: null,
        onAuthFailure: null,
      });
    };
  }, [clearSession, handleSilentRefresh]);

  const login = useCallback(async (payload: LoginRequest): Promise<AuthUser> => {
    const response = await apiLogin(payload);
    setAccessToken(response.accessToken);
    setUser(response.user);
    return response.user;
  }, []);

  const register = useCallback(
    async (payload: RegisterRequest): Promise<AuthUser> => {
      const response = await apiRegister(payload);
      setAccessToken(response.accessToken);
      setUser(response.user);
      return response.user;
    },
    [],
  );

  const logout = useCallback(async (): Promise<void> => {
    try {
      await apiLogout();
    } catch {
      // Clear local session state even if server revocation fails.
    } finally {
      setAccessToken(null);
      setUser(null);
    }
  }, []);

  const value = useMemo<AuthContextValue>(
    () => ({
      user,
      isAuthenticated: user !== null,
      isInitializing,
      login,
      register,
      logout,
    }),
    [user, isInitializing, login, register, logout],
  );

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export function useAuth(): AuthContextValue {
  const context = useContext(AuthContext);
  if (!context) {
    throw new Error('useAuth must be used within an AuthProvider.');
  }
  return context;
}
