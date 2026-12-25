import React, { createContext, useContext, useEffect, useState, useCallback } from 'react';
import api from '../api/axios';
import type { User } from '../types';

interface UserContextValue {
  user: User | null;
  loading: boolean;
  refreshUser: () => Promise<void>;
}

const UserContext = createContext<UserContextValue>({
  user: null,
  loading: false,
  refreshUser: async () => {},
});

export const UserProvider: React.FC<{ children: React.ReactNode }> = ({ children }) => {
  const [user, setUser] = useState<User | null>(null);
  const [loading, setLoading] = useState<boolean>(true);

  const refreshUser = useCallback(async () => {
    const hasToken = Boolean(localStorage.getItem('token') || localStorage.getItem('refreshToken'));
    if (!hasToken) {
      setUser(null);
      setLoading(false);
      return;
    }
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
    refreshUser();
  }, [refreshUser]);

  return (
    <UserContext.Provider value={{ user, loading, refreshUser }}>
      {children}
    </UserContext.Provider>
  );
};

export function useCurrentUser(): UserContextValue {
  return useContext(UserContext);
}
