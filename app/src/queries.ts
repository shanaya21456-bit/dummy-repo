import { useQuery } from '@tanstack/react-query';
import { api } from '@/api';
import { useAuth } from '@/auth/AuthContext';

/** Query keys in one place so mutations invalidate consistently. */
export const qk = {
  me: ['me'] as const,
  rating: (id: string) => ['rating', id] as const,
  history: (id: string) => ['history', id] as const,
  h2h: (id: string) => ['h2h', id] as const,
  discover: (city: string, eligibleOnly: boolean) => ['discover', city, eligibleOnly] as const,
  session: (id: string) => ['session', id] as const,
  rotation: (id: string) => ['rotation', id] as const,
  myGames: ['myGames'] as const,
  clubs: ['clubs'] as const,
  club: (id: string) => ['club', id] as const,
  requests: (city: string) => ['requests', city] as const,
};

export const useMe = () => {
  const { status } = useAuth();
  return useQuery({ queryKey: qk.me, queryFn: api.me, enabled: status === 'signedIn' });
};
