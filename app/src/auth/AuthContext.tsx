import React, { createContext, useCallback, useContext, useEffect, useMemo, useState } from 'react';
import AsyncStorage from '@react-native-async-storage/async-storage';
import { useQueryClient } from '@tanstack/react-query';
import { api, setApiToken } from '@/api';
import { registerForPush } from '@/notifications';

type Status = 'loading' | 'signedOut' | 'signedIn';
interface AuthValue { status: Status; playerId: string | null; signIn(token: string, playerId: string): Promise<void>; signOut(): Promise<void> }

const KEY = 'ratedplay.auth.v1';
const Ctx = createContext<AuthValue | null>(null);

export function AuthProvider({ children }: { children: React.ReactNode }) {
  const qc = useQueryClient();
  const [status, setStatus] = useState<Status>('loading');
  const [playerId, setPlayerId] = useState<string | null>(null);

  useEffect(() => {
    AsyncStorage.getItem(KEY).then((raw) => {
      const saved = raw ? (JSON.parse(raw) as { token: string; playerId: string }) : null;
      if (saved) { setApiToken(saved.token); setPlayerId(saved.playerId); setStatus('signedIn'); registerForPush(api); }
      else setStatus('signedOut');
    }).catch(() => setStatus('signedOut'));
  }, []);

  const signIn = useCallback(async (token: string, id: string) => {
    setApiToken(token);
    await AsyncStorage.setItem(KEY, JSON.stringify({ token, playerId: id })).catch(() => undefined);
    setPlayerId(id);
    setStatus('signedIn');
    registerForPush(api);
  }, []);

  const signOut = useCallback(async () => {
    setApiToken(null);
    await AsyncStorage.removeItem(KEY).catch(() => undefined);
    qc.clear();
    setPlayerId(null);
    setStatus('signedOut');
  }, [qc]);

  const value = useMemo(() => ({ status, playerId, signIn, signOut }), [status, playerId, signIn, signOut]);
  return <Ctx.Provider value={value}>{children}</Ctx.Provider>;
}

export const useAuth = () => {
  const v = useContext(Ctx);
  if (!v) throw new Error('useAuth outside AuthProvider');
  return v;
};
