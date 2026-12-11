import React, { useState } from 'react';
import { View } from 'react-native';
import { useRouter } from 'expo-router';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { api } from '@/api';
import type { BandCode } from '@/engine/bands';
import { BANDS } from '@/engine/bands';
import { qk, useMe } from '@/queries';
import { Button, Card, Chip, ErrorNote, H1, H2, P, Row, Screen } from '@/ui/kit';
import { dayTime } from '@/ui/format';
import { at, nextDays, START_HOURS } from '@/ui/when';
import { useTheme } from '@/ui/theme';

/** Spec §4.2 demand aggregation: express interest; the session auto-creates at 4 committed players. */
export default function RequestSession() {
  const t = useTheme();
  const router = useRouter();
  const qc = useQueryClient();
  const me = useMe();
  const city = me.data?.city ?? 'London';
  const rating = useQuery({ queryKey: qk.rating(me.data?.playerId ?? ''), queryFn: () => api.rating(me.data!.playerId), enabled: !!me.data });
  const requests = useQuery({ queryKey: qk.requests(city), queryFn: () => api.sessionRequests(city) });
  const venues = useQuery({ queryKey: ['venues', city], queryFn: () => api.venues(city) });
  const days = nextDays();
  const [venueId, setVenueId] = useState<string | null>(null);
  const [day, setDay] = useState(1);
  const [hour, setHour] = useState(19);
  const [band, setBand] = useState<BandCode | null>(null);
  const [busy, setBusy] = useState<string | null>(null);
  const [error, setError] = useState<unknown>(null);
  const [hint, setHint] = useState<string | null>(null);
  const chosenBand = band ?? rating.data?.band ?? 'C';

  const refresh = () => Promise.all([qc.invalidateQueries({ queryKey: qk.requests(city) }), qc.invalidateQueries({ queryKey: qk.myGames })]);
  const join = async (rid: string) => {
    setBusy(rid); setError(null);
    try { const r = await api.joinSessionRequest(rid); await refresh(); if (r.sessionId) router.replace(`/session/${r.sessionId}`); } catch (e) { setError(e); } finally { setBusy(null); }
  };
  const create = async () => {
    if (!venueId) { setHint('Pick a venue'); return; }
    setBusy('create'); setError(null); setHint(null);
    try { await api.createSessionRequest(venueId, at(days[day].date, hour).toISOString(), chosenBand); await refresh(); setHint("Request posted. We'll tell you when 4 players are in."); }
    catch (e) { setError(e); } finally { setBusy(null); }
  };

  return (
    <Screen>
      <H1>Request a session</H1>
      <P muted>No session at your level when you want? Ask for one. When 4 players commit, it's created and everyone is booked.</P>
      <H2>Open requests near you</H2>
      {(requests.data ?? []).map((r) => (
        <Card key={r.id}>
          <P style={{ fontWeight: '700' }}>{dayTime(r.startsAt)} · {r.venueName}</P>
          <P muted>Band {r.band} · {r.interested} of {r.threshold} players in</P>
          <View style={{ height: 8, borderRadius: 4, backgroundColor: t.line }}><View style={{ height: 8, borderRadius: 4, width: `${Math.min(100, (r.interested / r.threshold) * 100)}%`, backgroundColor: t.accent }} /></View>
          {r.sessionId ? <Button title="It's on: view session" onPress={() => router.push(`/session/${r.sessionId}`)} />
            : r.joined ? <P>You're in. Waiting for {r.threshold - r.interested} more.</P>
            : <Button title="I'm in" onPress={() => join(r.id)} loading={busy === r.id} />}
        </Card>
      ))}
      {!requests.data?.length ? <P muted>No open requests yet. Start one below.</P> : null}

      <Card>
        <H2>New request</H2>
        <P small muted>Venue</P>
        <Row>{(venues.data ?? []).map((v) => <Chip key={v.id} label={v.name} selected={venueId === v.id} onPress={() => { setVenueId(v.id); setHint(null); }} />)}</Row>
        <P small muted>Day</P>
        <Row>{days.map((d, i) => <Chip key={d.label} label={d.label} selected={day === i} onPress={() => setDay(i)} />)}</Row>
        <P small muted>Start time</P>
        <Row>{START_HOURS.map((h) => <Chip key={h} label={`${h}:00`} selected={hour === h} onPress={() => setHour(h)} />)}</Row>
        <P small muted>Band</P>
        <Row>{BANDS.map((b) => <Chip key={b.code} label={`${b.code === 'OPEN' ? 'Open' : b.code} ${b.label}`} selected={chosenBand === b.code} onPress={() => setBand(b.code)} />)}</Row>
        <Button title="Post request" onPress={create} loading={busy === 'create'} />
        {hint ? <P style={{ fontWeight: '600' }}>{hint}</P> : null}
      </Card>
      <ErrorNote error={error} />
    </Screen>
  );
}
