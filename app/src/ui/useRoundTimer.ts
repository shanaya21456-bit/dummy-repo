import { useEffect, useRef, useState } from 'react';
import { Platform } from 'react-native';
import * as Haptics from 'expo-haptics';

export const ROUND_SECONDS = 12 * 60;

/** 12-minute hard cap per game (spec §2.1). Restarts whenever a new round becomes current. */
export function useRoundTimer(roundKey: string | null) {
  const [startedAt, setStartedAt] = useState<number | null>(null);
  const [now, setNow] = useState(Date.now());
  const [running, setRunning] = useState(false);
  const buzzed = useRef(false);

  useEffect(() => { setStartedAt(null); setRunning(false); buzzed.current = false; }, [roundKey]);
  useEffect(() => {
    if (!running) return;
    const iv = setInterval(() => setNow(Date.now()), 500);
    return () => clearInterval(iv);
  }, [running]);

  const remaining = startedAt ? Math.max(0, ROUND_SECONDS - Math.floor((now - startedAt) / 1000)) : ROUND_SECONDS;
  useEffect(() => {
    if (remaining === 0 && running && !buzzed.current) {
      buzzed.current = true;
      setRunning(false);
      if (Platform.OS !== 'web') Haptics.notificationAsync(Haptics.NotificationFeedbackType.Warning).catch(() => undefined);
    }
  }, [remaining, running]);

  return {
    remaining, running, finished: remaining === 0,
    start: () => { setStartedAt(Date.now() - (ROUND_SECONDS - remaining) * 1000); setNow(Date.now()); setRunning(true); },
    pause: () => setRunning(false),
    label: `${Math.floor(remaining / 60)}:${String(remaining % 60).padStart(2, '0')}`,
  };
}
