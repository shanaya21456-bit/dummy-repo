import React, { useState } from 'react';
import { useLocalSearchParams, useRouter } from 'expo-router';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { api } from '@/api';
import type { SessionMode } from '@/api/types';
import { BANDS, BandCode } from '@/engine/bands';
import { qk, useMe } from '@/queries';
import { Button, Card, Chip, ErrorNote, Field, H1, P, Row, Screen } from '@/ui/kit';
import { at, nextDays, START_HOURS } from '@/ui/when';

export default function HostNew() {
  const { clubId } = useLocalSearchParams<{ clubId?: string }>();
  const router = useRouter();
  const qc = useQueryClient();
  const me = useMe();
  const city = me.data?.city ?? 'London';
  const venues = useQuery({ queryKey: ['venues', city], queryFn: () => api.venues(city) });
  const days = nextDays();
  const [venueId, setVenueId] = useState<string | null>(null);
  const [court, setCourt] = useState('Court 1');
  const [day, setDay] = useState(1);
  const [hour, setHour] = useState(19);
  const [band, setBand] = useState<BandCode>('C');
  const [mode, setMode] = useState<SessionMode>('LADDER');
  const [capacity, setCapacity] = useState(6);
  const [rounds, setRounds] = useState(9);
  const [price, setPrice] = useState('11');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<unknown>(null);
  const [hint, setHint] = useState<string | null>(null);

  const submit = async () => {
    const pounds = Number(price);
    if (!venueId) { setHint('Pick a venue'); return; }
    if (!court.trim()) { setHint('Name the court'); return; }
    if (!Number.isFinite(pounds) || pounds < 0 || pounds > 100) { setHint('Price must be between £0 and £100'); return; }
    setBusy(true); setError(null); setHint(null);
    const start = at(days[day].date, hour);
    try {
      const s = await api.createSession({ venueId, courtLabel: court.trim(), startsAt: start.toISOString(), endsAt: new Date(start.getTime() + 2 * 3_600_000).toISOString(),
        band, mode, capacity, totalRounds: rounds, priceMinor: Math.round(pounds * 100), currency: 'GBP', clubId: clubId ?? null });
      await Promise.all([qc.invalidateQueries({ queryKey: qk.myGames }), clubId ? qc.invalidateQueries({ queryKey: qk.club(clubId) }) : Promise.resolve()]);
      router.replace(`/session/${s.sessionId}`);
    } catch (e) { setError(e); } finally { setBusy(false); }
  };

  return (
    <Screen>
      <H1>{clubId ? 'Host a club session' : 'Host a session'}</H1>
      <P muted>Two hours on one court. The app runs the rotation, scores and ratings, and collects payment.</P>
      <Card>
        <P small muted>Venue</P>
        <Row>{(venues.data ?? []).map((v) => <Chip key={v.id} label={v.name} selected={venueId === v.id} onPress={() => { setVenueId(v.id); setHint(null); }} />)}</Row>
        <Field label="Court" value={court} onChangeText={setCourt} maxLength={20} />
        <P small muted>Day</P>
        <Row>{days.map((d, i) => <Chip key={d.label} label={d.label} selected={day === i} onPress={() => setDay(i)} />)}</Row>
        <P small muted>Start time</P>
        <Row>{START_HOURS.map((h) => <Chip key={h} label={`${h}:00`} selected={hour === h} onPress={() => setHour(h)} />)}</Row>
      </Card>
      <Card>
        <P small muted>Band</P>
        <Row>{BANDS.map((b) => <Chip key={b.code} label={`${b.code === 'OPEN' ? 'Open' : b.code} ${b.label}`} selected={band === b.code} onPress={() => setBand(b.code)} />)}</Row>
        <P small muted>Format</P>
        <Row><Chip label="Ladder (balanced)" selected={mode === 'LADDER'} onPress={() => setMode('LADDER')} /><Chip label="Climb (by standings)" selected={mode === 'CLIMB'} onPress={() => setMode('CLIMB')} /></Row>
        <P small muted>Players on court</P>
        <Row>{[4, 5, 6, 7, 8].map((n) => <Chip key={n} label={String(n)} selected={capacity === n} onPress={() => setCapacity(n)} />)}</Row>
        <P small muted>Rounds</P>
        <Row>{[6, 7, 8, 9, 10, 12].map((n) => <Chip key={n} label={String(n)} selected={rounds === n} onPress={() => setRounds(n)} />)}</Row>
        <P small muted>About {Math.round((rounds * 4 / capacity) * 10) / 10} games each.{capacity === 5 || capacity === 7 ? ' With an odd number some players get one game fewer.' : ''}</P>
        <Field label="Price per seat (£)" value={price} onChangeText={(v) => { setPrice(v); setHint(null); }} keyboardType="decimal-pad" />
      </Card>
      {hint ? <P style={{ color: '#c4362b' }}>{hint}</P> : null}
      <ErrorNote error={error} />
      <Button title="Create session" onPress={submit} loading={busy} />
    </Screen>
  );
}
