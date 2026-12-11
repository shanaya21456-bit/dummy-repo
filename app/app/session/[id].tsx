import React, { useRef, useState } from 'react';
import { Text, View } from 'react-native';
import { useLocalSearchParams, useRouter } from 'expo-router';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { api } from '@/api';
import { qk, useMe } from '@/queries';
import { bandByCode } from '@/engine/bands';
import { payForBooking } from '@/payments';
import { Button, Card, Divider, ErrorNote, Field, H1, H2, Loading, P, Row, Screen, Tag } from '@/ui/kit';
import { Avatar } from '@/ui/SessionCardView';
import { dayTime, money, newKey, time } from '@/ui/format';
import { useTheme } from '@/ui/theme';

export default function SessionScreen() {
  const { id } = useLocalSearchParams<{ id: string }>();
  const t = useTheme();
  const router = useRouter();
  const qc = useQueryClient();
  const me = useMe();
  const session = useQuery({ queryKey: qk.session(id), queryFn: () => api.session(id) });
  const code = useQuery({ queryKey: ['checkInCode', id], queryFn: () => api.checkInCode(id), enabled: !!session.data?.isHost });
  const bookingKey = useRef(newKey());
  const [token, setToken] = useState('');
  const [busy, setBusy] = useState<string | null>(null);
  const [error, setError] = useState<unknown>(null);
  const [note, setNote] = useState<string | null>(null);

  if (session.isLoading || !session.data) return session.error ? <Screen><ErrorNote error={session.error} /></Screen> : <Loading />;
  const s = session.data;
  const band = bandByCode(s.band);
  const refresh = () => Promise.all([qc.invalidateQueries({ queryKey: qk.session(id) }), qc.invalidateQueries({ queryKey: qk.myGames }), qc.invalidateQueries({ queryKey: ['discover'] })]);

  const run = async (label: string, fn: () => Promise<unknown>) => {
    setBusy(label); setError(null); setNote(null);
    try { await fn(); await refresh(); } catch (e) { setError(e); } finally { setBusy(null); }
  };

  const book = () => run('book', async () => {
    const res = await api.book(id, bookingKey.current);
    if (res.waitlisted) { setNote("The session is full, so you're on the waitlist. If a seat opens we'll hold it for you for 30 minutes."); return; }
    const paid = await payForBooking(res);
    if (paid.outcome === 'failed' || paid.outcome === 'cancelled') { setNote(paid.message ?? 'Payment was not completed. Your seat is held for 10 minutes.'); return; }
    setNote("You're in. Check in with the code at the venue.");
  });

  const fillAndStart = () => run('demo', async () => { await api.demo!.fillAndStartNow(id); router.push(`/live/${id}`); });

  const status = s.status;
  const booked = s.myBooking && ['CONFIRMED', 'CHECKED_IN', 'PENDING_PAYMENT'].includes(s.myBooking.state);

  return (
    <Screen refreshing={session.isRefetching} onRefresh={() => session.refetch()}>
      <Card tone="band">
        <Text style={{ color: t.skyInk, fontSize: 15, fontWeight: '600' }}>{dayTime(s.startsAt)} – {time(s.endsAt)}</Text>
        <H1 style={{ color: t.skyInk }}>{s.venueName}</H1>
        <Row>
          <Tag label={`${band.code === 'OPEN' ? 'Open' : band.code} · ${band.label} · ${Math.round(s.bandMin)}–${Math.round(Math.min(s.bandMax, 2400))}`} />
          <Tag label={s.mode === 'LADDER' ? 'Ladder: balanced rotation' : 'Climb: re-paired by standings'} />
          {s.clubName ? <Tag label={s.clubName} /> : null}
        </Row>
        <Text style={{ color: t.skyInk, fontSize: 16 }}>{s.courtLabel} · {s.capacity} players · {money(s.priceMinor, s.currency)} · {s.spotsLeft > 0 ? `${s.spotsLeft} spots left` : 'Full'}</Text>
      </Card>

      <H2>Who's playing</H2>
      {s.roster.length ? s.roster.map((r) => (
        <View key={r.playerId}>
          <Row style={{ justifyContent: 'space-between', paddingVertical: 6 }}>
            <Row><Avatar name={r.displayName} size={32} /><P style={{ fontWeight: '600' }}>{r.displayName}{r.playerId === me.data?.playerId ? ' (you)' : ''}</P></Row>
            <Row>{r.provisional ? <Tag label="Provisional" tone="accent" /> : null}<P style={{ fontWeight: '700' }}>{r.rating}</P></Row>
          </Row>
          <Divider />
        </View>
      )) : <P muted>No one yet. Be the first.</P>}

      {s.isHost && ['OPEN', 'FULL'].includes(status) ? (
        <Card>
          <H2>You're hosting</H2>
          <P muted small>Show this check-in code at the venue. Players enter it to lock the roster, then you start the session.</P>
          <Text selectable style={{ fontSize: 34, fontWeight: '800', color: t.ink, letterSpacing: 3 }}>{code.data?.token ?? '…'}</Text>
          <Row>
            <Button title="Start session" onPress={() => run('start', async () => { await api.start(id); router.push(`/live/${id}`); })} loading={busy === 'start'} />
            <Button title="Cancel session" kind="secondary" onPress={() => run('cancelSession', () => api.cancelSession(id))} loading={busy === 'cancelSession'} />
          </Row>
          {api.demo ? <Button title="Demo: fill the court and start now" kind="ghost" onPress={fillAndStart} loading={busy === 'demo'} /> : null}
        </Card>
      ) : null}

      {!s.isHost && ['OPEN', 'FULL'].includes(status) && !booked ? (
        <Card>
          {s.waitlisted ? <P>You're on the waitlist for this session.</P> : s.eligible ? (
            <Button title={s.spotsLeft > 0 ? `Book a seat · ${money(s.priceMinor, s.currency)}` : 'Join the waitlist'} onPress={book} loading={busy === 'book'} />
          ) : <P>This session is outside your band. Sessions accept players up to 50 points either side of the band, using your 90-day peak at the top.</P>}
          <P muted small>Cancel more than 24 hours before for a full refund, 6 to 24 hours for credit. Inside 6 hours there's no refund unless your seat is resold.</P>
        </Card>
      ) : null}

      {booked && ['OPEN', 'FULL'].includes(status) ? (
        <Card>
          <H2>{s.myBooking!.state === 'CHECKED_IN' ? "You're checked in" : "You're booked"}</H2>
          {s.myBooking!.state === 'CONFIRMED' ? (
            <>
              <Field label="Check-in code from the host's screen" value={token} onChangeText={setToken} autoCapitalize="characters" placeholder="RP-XXXXXX" />
              <Button title="Check in" onPress={() => run('checkIn', () => api.checkIn(id, token))} loading={busy === 'checkIn'} />
            </>
          ) : <P muted>Waiting for the host to start the session.</P>}
          {s.myBooking!.state !== 'CHECKED_IN' ? (
            <Button title="Cancel my booking" kind="secondary" loading={busy === 'cancel'}
              onPress={() => run('cancel', async () => { const r = await api.cancelBooking(s.myBooking!.bookingId);
                setNote(r.outcome === 'FULL_REFUND' ? 'Cancelled. Your refund is on its way.' : r.outcome === 'CREDIT' ? 'Cancelled. The seat price is now credit in your wallet.' : 'Cancelled. Inside 6 hours there is no refund unless the seat is resold.'); })} />
          ) : null}
          {api.demo ? <Button title="Demo: fill the court and start now" kind="ghost" onPress={fillAndStart} loading={busy === 'demo'} /> : null}
        </Card>
      ) : null}

      {status === 'IN_PROGRESS' ? <Button title="Open live session" onPress={() => router.push(`/live/${id}`)} /> : null}
      {status === 'COMPLETED' ? <Button title="See rating reveal" onPress={() => router.push(`/reveal/${id}`)} /> : null}
      {status === 'CANCELLED' ? <P muted>This session was cancelled. Anyone who paid gets a full refund.</P> : null}
      {note ? <P style={{ fontWeight: '600' }}>{note}</P> : null}
      <ErrorNote error={error} />
    </Screen>
  );
}
