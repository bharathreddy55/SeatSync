import React, { createContext, useContext, useState, useEffect } from 'react';
import { logoutSession } from '../api';
import { readSession, saveSession, watchSession, type Session } from '../session';

interface User {
  id: number;
  name: string;
  email: string;
  role: string;
}

interface AuthContextType {
  user: User | null;
  login: (userData: Session) => void;
  logout: () => Promise<void>;
  loading: boolean;
}

const AuthContext = createContext<AuthContextType | undefined>(undefined);

export const AuthProvider: React.FC<{ children: React.ReactNode }> = ({ children }) => {
  const [user, setUser] = useState<User | null>(() => profile(readSession()));
  useEffect(() => watchSession(() => setUser(current => {
    const next = profile(readSession());
    return current && next && current.id === next.id && current.name === next.name &&
      current.email === next.email && current.role === next.role ? current : next;
  })), []);

  return (
    <AuthContext.Provider value={{ user, login: saveSession, logout: logoutSession, loading: false }}>
      {children}
    </AuthContext.Provider>
  );
};

function profile(session: Session | null): User | null {
  if (!session) return null;
  const { id, name, email, role } = session;
  return { id, name, email, role };
}

export const useAuth = () => {
  const context = useContext(AuthContext);
  if (context === undefined) {
    throw new Error('useAuth must be used within an AuthProvider');
  }
  return context;
};
