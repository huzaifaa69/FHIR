import React, { createContext, useContext, useEffect, useState, useCallback } from 'react';
import api from '../api/axios';
import type { ActuatorInfoResponse, User } from '../types';

const DEFAULT_IDLE_MINUTES = Number(import.meta.env.VITE_IDLE_TIMEOUT_MINUTES) || 15;

interface UserContextValue {
  user: User | null;
  loading: boolean;
  idleTimeoutMinutes: number;
  setAuthenticatedSession: (user: User, idleMinutes?: number) => void;
  logout: () => Promise<void>;
  refreshUser: () => Promise<void>;
}

const UserContext = createContext<UserContextValue>({
  user: null,
  loading: false,
  idleTimeoutMinutes: DEFAULT_IDLE_MINUTES,
  setAuthenticatedSession: () => {},
  logout: async () => {},
  refreshUser: async () => {},
});

export const UserProvider: React.FC<{ children: React.ReactNode }> = ({ children }) => {
  const [user, setUser] = useState<User | null>(null);
  const [loading, setLoading] = useState<boolean>(true);
  const [idleTimeoutMinutes, setIdleTimeoutMinutes] = useState<number>(DEFAULT_IDLE_MINUTES);

  const refreshUser = useCallback(async () => {
    try {
      const response = await api.get<User>('/api/auth/me');
      setUser(response.data);
    } catch {
      setUser(null);
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    let active = true;
    Promise.resolve(api.get<ActuatorInfoResponse>('/actuator/info'))
      .then((res) => {
        const configured = res?.data?.environment?.idleTimeoutMinutes;
        if (active && typeof configured === 'number' && configured >= 1) {
          setIdleTimeoutMinutes(configured);
        }
      })
      .catch(() => {});

    void refreshUser();
    return () => {
      active = false;
    };
  }, [refreshUser]);

  const setAuthenticatedSession = useCallback((nextUser: User, idleMinutes?: number) => {
    setUser(nextUser);
    if (typeof idleMinutes === 'number' && idleMinutes >= 1) {
      setIdleTimeoutMinutes(idleMinutes);
    }
    setLoading(false);
  }, []);

  const logout = useCallback(async () => {
    try {
      await api.post('/api/auth/logout');
    } catch {
      // Always clear client session state even if network call fails
    } finally {
      setUser(null);
      setLoading(false);
    }
  }, []);

  return (
    <UserContext.Provider
      value={{ user, loading, idleTimeoutMinutes, setAuthenticatedSession, logout, refreshUser }}
    >
      {children}
    </UserContext.Provider>
  );
};

export function useCurrentUser(): UserContextValue {
  return useContext(UserContext);
}
